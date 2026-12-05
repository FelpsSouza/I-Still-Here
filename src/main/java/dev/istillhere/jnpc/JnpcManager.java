/*
 * ARQUIVO: JnpcManager.java
 * PAPEL NO MOD: o "cérebro" da Fase 1. Decide quando criar e quando remover um JNPC, e mantém a
 * lista salva (JnpcSavedData) em dia.
 *
 * IDEIA CENTRAL (por que nada duplica): o estado do jogador (inventário, armadura, vida, fome, XP,
 * posição, dimensão...) NUNCA é copiado à mão. Ele viaja pelo arquivo do próprio jogador,
 * world/playerdata/<uuid>.dat, que o jogo já sabe salvar e carregar:
 *   1. O jogador sai -> o jogo salva o .dat -> o JNPC nasce LENDO esse .dat.
 *   2. O dono volta -> o jogo expulsa o JNPC ("logado de outro lugar") -> a saída do JNPC SALVA o
 *      .dat -> o jogo carrega o dono a partir desse .dat (por isso ele volta na posição do JNPC).
 * Em nenhum momento existem duas entidades com o mesmo UUID, então não há duas cópias dos itens.
 *
 * FLUXO DO LOGOUT ATÉ O JNPC APARECER:
 *   onPlayerDisconnect (evento da Fabric) -> guarda um "pedido de criação" em PENDING ->
 *   onServerTick (a cada tick, 20 por segundo) espera o jogador real sumir de vez da lista de
 *   jogadores (só então o .dat está salvo) -> spawn() cria o JnpcPlayer e o coloca no mundo.
 *
 * FASE 2 (tarefas e viagem para casa):
 *   - spawn() lê as tarefas do To Do List que está no inventário do JNPC e, se houver, dá a ele um
 *     JnpcBrain (sem tarefas, o JNPC fica congelado como na Fase 1).
 *   - "Viagem para casa": o JnpcBrain pede (requestTravelHome); no fim do tick o JNPC sai do mundo
 *     com o arquivo do jogador já gravado na base, e a ficha fica na lista com a hora de chegada.
 *     Na hora de chegada (checkArrivals), o JNPC é recriado pelo spawn() normal, já na base.
 *   - Repassa aos JNPCs as trocas de dimensão dos jogadores (para o "seguir" atravessar portais).
 *
 * CONEXÕES: registrado em IStillHere; usa JnpcPlayer, JnpcConnection, JnpcRecord, JnpcSavedData,
 * ToDoListBook e JnpcBrain; chamado pelo IStillHereCommand, pelo JnpcBrain e pelos mixins.
 */
package dev.istillhere.jnpc;

import com.mojang.authlib.GameProfile;
import dev.istillhere.IStillHere;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.mixin.ServerLoginPacketListenerImplAccessor;
import dev.istillhere.task.JnpcTask;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.ServerConnectionListener;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Regras de criação e remoção dos JNPCs. Classe só com métodos estáticos (não se cria objeto dela).
 */
public final class JnpcManager {

	/**
	 * Quantos ticks (1 tick = 1/20 de segundo) esperamos o jogador real sumir da lista de jogadores
	 * antes de desistir de criar o JNPC. Normalmente leva 0 ou 1 tick; 100 ticks = 5 segundos é
	 * uma folga grande. Se estourar, o JNPC não é criado (o jogador não perde nada, só não ganha JNPC).
	 */
	private static final int MAX_WAIT_TICKS_FOR_LOGOUT = 100;

	/**
	 * Pedidos de criação de JNPC aguardando o momento seguro (ver onServerTick).
	 * ConcurrentHashMap: um mapa que aguenta ser mexido por duas threads ao mesmo tempo. Precisamos
	 * disso porque a Fabric pode disparar o evento de desconexão na thread de rede, e não na thread
	 * principal do servidor (a que roda os ticks).
	 */
	private static final Map<UUID, PendingSpawn> PENDING = new ConcurrentHashMap<>();

	/**
	 * UUIDs cujos JNPCs acabaram de ser removidos; usado só para o log de restauração em onPlayerJoin.
	 * Um mapa concorrente usado como "conjunto" (o valor Boolean não importa).
	 */
	private static final Map<UUID, Boolean> RECENTLY_REMOVED = new ConcurrentHashMap<>();

	/**
	 * Fica {@code true} enquanto o servidor está desligando. Nessa hora todos os jogadores são
	 * desconectados, mas eles não "saíram": o servidor fechou. Regra decidida (pergunta d):
	 * quem estava online no desligamento NÃO vira JNPC, e os JNPCs que já existiam continuam na
	 * lista para voltar no próximo início. {@code volatile}: garante que todas as threads vejam o
	 * valor mais recente.
	 */
	private static volatile boolean serverStopping;

	/**
	 * Pedidos de "viagem para casa" feitos pelos JNPCs durante o tick, executados no fim do tick
	 * (onServerTick). O valor é o próprio JNPC. Só a thread principal mexe aqui.
	 */
	private static final Map<UUID, JnpcPlayer> TRAVEL_REQUESTS = new java.util.LinkedHashMap<>();

	/**
	 * Pedidos de "sair do servidor por fome" (Fase 3), feitos pelo cérebro durante o tick e
	 * executados no fim do tick, pelo mesmo motivo da viagem para casa. Só a thread principal mexe aqui.
	 */
	private static final Map<UUID, JnpcPlayer> STARVATION_LEAVES = new java.util.LinkedHashMap<>();

	/** De quantos em quantos ticks conferimos se algum JNPC chegou da viagem. 20 ticks = 1 s. */
	private static final int ARRIVAL_CHECK_INTERVAL_TICKS = 20;

	/** Duração mínima da viagem para casa, em milissegundos (1 s), mesmo se a base estiver perto. */
	private static final long MIN_TRAVEL_MILLIS = 1000L;

	/** Construtor privado: a classe só tem métodos estáticos e não deve ser instanciada. */
	private JnpcManager() {
	}

	/**
	 * Pedido de criação de JNPC.
	 *
	 * @param leavingPlayer o objeto do jogador real que saiu; usamos para saber se ele já sumiu da lista
	 * @param record        a ficha do JNPC (perfil e aparência)
	 * @param ticksWaited   quantos ticks já esperamos (um array de 1 posição só para poder somar dentro do record)
	 */
	private record PendingSpawn(ServerPlayer leavingPlayer, JnpcRecord record, int[] ticksWaited) {
	}

	// ------------------------------------------------------------------------------------------
	// Eventos do servidor (registrados em IStillHere.onInitialize)
	// ------------------------------------------------------------------------------------------

	/**
	 * Servidor começando a ligar. Zera o estado em memória: no singleplayer, o mesmo programa pode
	 * abrir vários mundos seguidos e não queremos sobras do mundo anterior.
	 *
	 * @param server o servidor
	 */
	public static void onServerStarting(MinecraftServer server) {
		serverStopping = false;
		PENDING.clear();
		TRAVEL_REQUESTS.clear();
	}

	/**
	 * Servidor terminou de ligar: recria os JNPCs da lista salva (os que estavam ativos no último
	 * desligamento ou crash).
	 *
	 * @param server o servidor
	 */
	public static void onServerStarted(MinecraftServer server) {
		JnpcSavedData data = JnpcSavedData.get(server);
		// Copiamos a lista porque spawn() pode remover fichas inválidas enquanto percorremos.
		List<JnpcRecord> records = List.copyOf(data.all());
		if (records.isEmpty()) {
			return;
		}
		IStillHere.LOGGER.info("Restoring {} JNPC(s) from saved world data", records.size());
		for (JnpcRecord record : records) {
			if (record.isTraveling()) {
				continue; // Ainda viajando: reaparece na hora de chegada (checkArrivals).
			}
			if (!spawn(server, record)) {
				// Sem arquivo do jogador, banido, etc.: a ficha não serve mais. Remover evita JNPC órfão.
				data.remove(record.uuid());
				IStillHere.LOGGER.warn("JNPC of {} could not be restored and was removed from the list", record.name());
			}
		}
		saveNow(server);
	}

	/**
	 * Servidor começando a desligar (antes de desconectar os jogadores). Liga a regra do desligamento.
	 *
	 * @param server o servidor
	 */
	public static void onServerStopping(MinecraftServer server) {
		serverStopping = true;
		PENDING.clear();
		TRAVEL_REQUESTS.clear();
	}

	/**
	 * Um jogador saiu do servidor (evento DISCONNECT da Fabric API).
	 *
	 * <p>ARMADILHA: a Fabric dispara este evento ANTES de o jogo salvar o .dat e tirar o jogador
	 * da lista, e às vezes fora da thread principal. Se criássemos o JNPC aqui, ele leria um .dat
	 * velho (itens duplicados ou perdidos). Por isso só anotamos o pedido; quem cria é onServerTick.
	 *
	 * @param handler o "ouvinte" de pacotes do jogador que saiu (contém o jogador)
	 * @param server  o servidor
	 */
	public static void onPlayerDisconnect(ServerGamePacketListenerImpl handler, MinecraftServer server) {
		ServerPlayer player = handler.player;
		if (player instanceof JnpcPlayer) {
			return; // Um JNPC saindo não gera outro JNPC.
		}
		if (serverStopping) {
			IStillHere.LOGGER.info("{} disconnected during server shutdown; no JNPC created", player.getPlainTextName());
			return;
		}
		PENDING.put(player.getUUID(), new PendingSpawn(player, JnpcRecord.fromPlayer(player), new int[]{0}));
	}

	/**
	 * Um jogador entrou no mundo (evento JOIN da Fabric API). Só usado para o log de restauração:
	 * se o JNPC dele acabou de ser removido, o estado que ele carregou é o do JNPC.
	 *
	 * @param handler o ouvinte de pacotes do jogador que entrou
	 * @param server  o servidor
	 */
	public static void onPlayerJoin(ServerGamePacketListenerImpl handler, MinecraftServer server) {
		ServerPlayer player = handler.player;
		if (player instanceof JnpcPlayer) {
			return;
		}
		if (RECENTLY_REMOVED.remove(player.getUUID()) != null) {
			IStillHere.LOGGER.info("{} logged in: state restored from their JNPC (at {} in {})",
					player.getPlainTextName(), player.blockPosition().toShortString(), player.level().dimension().identifier());
		}
		// O dono entrou enquanto o JNPC viajava para casa: o arquivo dele já foi gravado na base
		// (regra da Fase 2: "aparece na base"). A viagem é cancelada apagando a ficha.
		JnpcSavedData data = JnpcSavedData.get(server);
		Optional<JnpcRecord> record = data.get(player.getUUID());
		if (record.isPresent() && record.get().isTraveling()) {
			data.remove(player.getUUID());
			saveNow(server);
			IStillHere.LOGGER.info("{} logged in while their JNPC was traveling home; they appear at their base ({} in {})",
					player.getPlainTextName(), player.blockPosition().toShortString(), player.level().dimension().identifier());
		}
	}

	/**
	 * Roda no fim de cada tick do servidor (20 vezes por segundo, na thread principal).
	 * Cria os JNPCs pedidos assim que for seguro.
	 *
	 * @param server o servidor
	 */
	public static void onServerTick(MinecraftServer server) {
		processTravelRequests(server);
		processStarvationLeaves(server);
		if (server.getTickCount() % ARRIVAL_CHECK_INTERVAL_TICKS == 0) {
			checkArrivals(server);
		}
		if (PENDING.isEmpty()) {
			return;
		}
		PlayerList playerList = server.getPlayerList();
		Iterator<Map.Entry<UUID, PendingSpawn>> iterator = PENDING.entrySet().iterator();
		while (iterator.hasNext()) {
			PendingSpawn pending = iterator.next().getValue();
			UUID uuid = pending.record().uuid();
			ServerPlayer online = playerList.getPlayer(uuid);

			// 1) O jogador real ainda está na lista: o jogo ainda não terminou a saída (nem salvou o .dat).
			if (online == pending.leavingPlayer()) {
				if (++pending.ticksWaited()[0] > MAX_WAIT_TICKS_FOR_LOGOUT) {
					iterator.remove();
					IStillHere.LOGGER.warn("Gave up creating JNPC for {}: player was not removed in time", pending.record().name());
				}
				continue;
			}
			iterator.remove();

			// 2) Outro objeto com o mesmo UUID: o jogador já voltou (ou já existe um JNPC). Não criar.
			if (online != null) {
				IStillHere.LOGGER.info("{} is back before their JNPC was created; skipping", pending.record().name());
				continue;
			}
			// 3) O jogador está no meio de um novo login. Criar o JNPC agora atrapalharia esse login.
			if (isLoggingIn(server, uuid)) {
				IStillHere.LOGGER.info("{} is logging in again; skipping JNPC creation", pending.record().name());
				continue;
			}
			// 4) Caminho normal: registrar na lista salva e criar o JNPC.
			// ORDEM: a ficha entra na lista ANTES do spawn, porque o cérebro do JNPC grava nela a linha
			// do To Do List logo ao nascer (saveTaskIndex). Se o spawn falhar, a ficha sai de novo.
			JnpcSavedData data = JnpcSavedData.get(server);
			data.put(pending.record());
			if (!spawn(server, pending.record())) {
				data.remove(uuid);
			}
			saveNow(server);
		}
	}

	// ------------------------------------------------------------------------------------------
	// Criação e remoção
	// ------------------------------------------------------------------------------------------

	/**
	 * Cria o JNPC de um jogador e o coloca no mundo, a partir do arquivo .dat do jogador.
	 * Imita o que o próprio jogo faz quando alguém entra (classe PrepareSpawnTask do Minecraft).
	 *
	 * <p>Precisa rodar na thread principal do servidor.
	 *
	 * @param server o servidor
	 * @param record a ficha do JNPC
	 * @return {@code true} se o JNPC foi criado; {@code false} se não foi possível (o motivo vai para o log)
	 */
	static boolean spawn(MinecraftServer server, JnpcRecord record) {
		PlayerList playerList = server.getPlayerList();
		NameAndId nameAndId = new NameAndId(record.profile());

		if (playerList.getPlayer(record.uuid()) != null) {
			IStillHere.LOGGER.warn("Not creating JNPC for {}: a player with this UUID is already in the world", record.name());
			return false;
		}
		// Jogador banido ou fora da whitelist não deixa um personagem no mundo.
		if (playerList.getBans().isBanned(nameAndId) || !playerList.isWhiteListed(nameAndId)) {
			IStillHere.LOGGER.info("Not creating JNPC for {}: player is banned or not whitelisted", record.name());
			return false;
		}
		// Lê o arquivo do jogador. Sem arquivo, não há estado para representar.
		Optional<CompoundTag> savedTag = playerList.loadPlayerData(nameAndId);
		if (savedTag.isEmpty()) {
			IStillHere.LOGGER.warn("Not creating JNPC for {}: no player data file found", record.name());
			return false;
		}

		// ProblemReporter: coleta avisos de leitura (ex.: item de um mod removido) e os escreve no log.
		// O "try (...)" garante que ele seja fechado (e os avisos impressos) mesmo se algo der errado.
		try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(IStillHere.LOGGER)) {
			// ValueInput: um "leitor" do NBT do jogador, que o próprio jogo usa para carregar entidades.
			ValueInput input = TagValueInput.create(reporter, server.registryAccess(), savedTag.get());

			// A dimensão e a posição são lidas antes de criar o jogador, porque o construtor já pede a dimensão.
			ServerPlayer.SavedPosition savedPosition = input.read(ServerPlayer.SavedPosition.MAP_CODEC)
					.orElse(ServerPlayer.SavedPosition.EMPTY);
			ServerLevel level = savedPosition.dimension().map(server::getLevel).orElse(null);
			if (level == null || savedPosition.position().isEmpty()) {
				IStillHere.LOGGER.warn("Not creating JNPC for {}: saved position or dimension is missing", record.name());
				return false;
			}
			Vec3 position = savedPosition.position().get();
			Vec2 rotation = savedPosition.rotation().orElse(Vec2.ZERO);

			// Garante que o chunk onde o JNPC vai aparecer esteja carregado (leitura síncrona: espera o disco).
			level.getChunk(BlockPos.containing(position));

			JnpcPlayer jnpc = new JnpcPlayer(server, level, record.profile(), record.clientInformation());
			// load(): copia TUDO do .dat para o JNPC (inventário, armadura, mãos, vida, fome, XP, efeitos...).
			jnpc.load(input);
			jnpc.snapTo(position, rotation.x, rotation.y);

			// placeNewPlayer: a mesma "porta de entrada" de qualquer jogador. Avisa os outros jogadores
			// (eles passam a ver o JNPC com skin e equipamento) e coloca o JNPC na dimensão.
			// CommonListenerCookie: dados da conexão (perfil, latência 0, configurações, não veio de transferência).
			playerList.placeNewPlayer(new JnpcConnection(), jnpc,
					new CommonListenerCookie(record.profile(), 0, jnpc.clientInformation(), false));

			// Igual ao jogo: pérolas do Ender em voo e a montaria (cavalo, barco...) ficam guardadas no .dat.
			// Se não as recriássemos, a próxima gravação do .dat (na saída do JNPC) as apagaria: o jogador perderia o cavalo.
			jnpc.loadAndSpawnEnderPearls(input);
			jnpc.loadAndSpawnParentVehicle(input);

			// Fase 2: as tarefas vêm do To Do List que está no inventário (já carregado acima).
			// Sem livro do próprio dono, ou sem tarefa válida: sem cérebro = JNPC congelado (Fase 1).
			List<JnpcTask> tasks = ToDoListBook.readTasks(jnpc);
			if (!tasks.isEmpty()) {
				JnpcBrain brain = new JnpcBrain(jnpc, tasks);
				brain.initTaskIndex(record.taskIndex());
				jnpc.setBrain(brain);
				IStillHere.LOGGER.info("JNPC of {} has {} task(s): {}", record.name(), tasks.size(),
						tasks.stream().map(JnpcTask::describe).toList());
				brain.resumeAt(record.taskIndex());
			} else {
				IStillHere.LOGGER.info("JNPC of {} has no To Do List tasks; it stays still", record.name());
			}

			IStillHere.LOGGER.info("JNPC created for {} at {} in {}",
					record.name(), jnpc.blockPosition().toShortString(), level.dimension().identifier());
			return true;
		}
	}

	/**
	 * Remove o JNPC de um jogador com segurança (usado pelo /istillhere clear).
	 *
	 * <p>Usa o mesmo caminho de "expulsar jogador" do jogo: a saída salva o .dat com o estado do
	 * JNPC, então o dono o recebe de volta no próximo login. Se a ficha existir mas o JNPC não
	 * estiver no mundo (ficha órfã), só apaga a ficha.
	 *
	 * @param server o servidor
	 * @param uuid   UUID do dono
	 * @param reason motivo, que aparece no log
	 * @return {@code true} se havia JNPC ou ficha para remover
	 */
	public static boolean remove(MinecraftServer server, UUID uuid, Component reason) {
		ServerPlayer online = server.getPlayerList().getPlayer(uuid);
		if (online instanceof JnpcPlayer jnpc) {
			// disconnect -> JnpcConnection.handleDisconnection -> salva o .dat -> onJnpcRemoved atualiza a lista.
			jnpc.connection.disconnect(reason);
			return true;
		}
		JnpcSavedData data = JnpcSavedData.get(server);
		if (data.remove(uuid).isPresent()) {
			saveNow(server);
			IStillHere.LOGGER.info("Removed stale JNPC entry {} (no JNPC was in the world)", uuid);
			return true;
		}
		return false;
	}

	/**
	 * Chamado pela JnpcConnection depois que o JNPC saiu do mundo e o .dat já foi salvo.
	 *
	 * @param jnpc   o JNPC que saiu
	 * @param reason o motivo da saída
	 */
	static void onJnpcRemoved(JnpcPlayer jnpc, Component reason) {
		MinecraftServer server = jnpc.level().getServer();
		if (jnpc.isTravelingHome()) {
			// Viagem para casa: a ficha continua na lista (com a hora de chegada) para recriar o JNPC.
			saveNow(server);
			IStillHere.LOGGER.info("JNPC of {} left the world traveling home; its player data now points to the base",
					jnpc.getPlainTextName());
			return;
		}
		if (serverStopping) {
			// Desligamento: mantém a ficha para recriar o JNPC no próximo início.
			IStillHere.LOGGER.info("JNPC of {} saved for server shutdown; it will be restored on next start", jnpc.getPlainTextName());
			return;
		}
		JnpcSavedData.get(server).remove(jnpc.getUUID());
		saveNow(server);
		RECENTLY_REMOVED.put(jnpc.getUUID(), Boolean.TRUE);
		IStillHere.LOGGER.info("JNPC of {} removed ({}); its state was saved to the player's data file",
				jnpc.getPlainTextName(), reason.getString());
	}

	// ------------------------------------------------------------------------------------------
	// Fase 2: tarefas, viagem para casa e portais
	// ------------------------------------------------------------------------------------------

	/**
	 * Grava na ficha do JNPC a linha do To Do List em que ele está. Chamado pelo JnpcBrain sempre
	 * que a linha muda, para que reinícios e a viagem para casa continuem do mesmo ponto.
	 *
	 * @param jnpc  o JNPC
	 * @param index a linha (0 = primeira)
	 */
	public static void saveTaskIndex(JnpcPlayer jnpc, int index) {
		MinecraftServer server = jnpc.level().getServer();
		JnpcSavedData data = JnpcSavedData.get(server);
		data.get(jnpc.getUUID()).ifPresent(record -> {
			data.put(record.withTaskIndex(index));
			saveNow(server);
		});
	}

	/**
	 * Pedido de viagem para casa, feito pelo JnpcBrain no meio do tick do JNPC. A saída do mundo
	 * fica para o fim do tick do servidor: tirar uma entidade do mundo enquanto o próprio mundo a
	 * está atualizando é pedir problema.
	 *
	 * @param jnpc        o JNPC
	 * @param resumeIndex linha do To Do List por onde continuar ao chegar (já gravada na ficha)
	 */
	public static void requestTravelHome(JnpcPlayer jnpc, int resumeIndex) {
		TRAVEL_REQUESTS.put(jnpc.getUUID(), jnpc);
	}

	/**
	 * Executa os pedidos de viagem: calcula a base e a hora de chegada, grava a ficha e tira o JNPC
	 * do mundo com o arquivo do jogador já apontando para a base.
	 *
	 * @param server o servidor
	 */
	private static void processTravelRequests(MinecraftServer server) {
		if (TRAVEL_REQUESTS.isEmpty()) {
			return;
		}
		List<JnpcPlayer> requests = List.copyOf(TRAVEL_REQUESTS.values());
		TRAVEL_REQUESTS.clear();
		JnpcSavedData data = JnpcSavedData.get(server);
		for (JnpcPlayer jnpc : requests) {
			Optional<JnpcRecord> record = data.get(jnpc.getUUID());
			if (jnpc.isRemoved() || record.isEmpty()) {
				continue; // o dono entrou neste mesmo tick, ou a ficha foi apagada
			}
			HomePoint home = HomePoint.of(jnpc);
			double distance = travelDistance(jnpc, home);
			long millis = Math.max(MIN_TRAVEL_MILLIS,
					(long) (distance / IStillHereConfig.get().travelSpeedBlocksPerSecond * 1000.0));
			data.put(record.get().withArrivalAt(System.currentTimeMillis() + millis));
			saveNow(server);

			// A montaria (cavalo, barco) fica onde está; senão ela seria gravada junto e "viajaria" também.
			jnpc.stopRiding();
			jnpc.setTravelDestination(home);
			IStillHere.LOGGER.info("JNPC of {} is traveling home: {} blocks, arrives in {} s", jnpc.getPlainTextName(),
					Math.round(distance), millis / 1000L);
			// Mesmo caminho de saída da Fase 1: salva o .dat (com a base, ver JnpcPlayer.saveWithoutId) e
			// tira o JNPC do mundo. onJnpcRemoved mantém a ficha por causa do isTravelingHome().
			jnpc.connection.disconnect(Component.literal("Viajando para casa"));
		}
	}

	/**
	 * Pede a saída do JNPC por fome (fim do StarvingBehavior). Executada no fim do tick.
	 *
	 * @param jnpc o JNPC
	 */
	public static void requestStarvationLeave(JnpcPlayer jnpc) {
		STARVATION_LEAVES.put(jnpc.getUUID(), jnpc);
	}

	/**
	 * Executa as saídas por fome: o JNPC fala no chat uma mensagem sorteada da config
	 * ("starvationMessages"), para todos os jogadores online, e sai pelo mesmo caminho do
	 * /istillhere clear. A ficha é apagada: o JNPC não volta, e o dono entra onde ele estava.
	 *
	 * @param server o servidor
	 */
	private static void processStarvationLeaves(MinecraftServer server) {
		if (STARVATION_LEAVES.isEmpty()) {
			return;
		}
		List<JnpcPlayer> requests = List.copyOf(STARVATION_LEAVES.values());
		STARVATION_LEAVES.clear();
		List<String> messages = IStillHereConfig.get().starvationMessages;
		for (JnpcPlayer jnpc : requests) {
			if (jnpc.isRemoved()) {
				continue; // o dono entrou neste mesmo tick
			}
			if (!messages.isEmpty()) {
				String message = messages.get(jnpc.getRandom().nextInt(messages.size()));
				// "false" = mensagem de chat comum (não a barra acima do inventário).
				server.getPlayerList().broadcastSystemMessage(
						Component.literal("<" + jnpc.getPlainTextName() + "> " + message), false);
			}
			IStillHere.LOGGER.info("JNPC of {} is leaving the server: out of food", jnpc.getPlainTextName());
			remove(server, jnpc.getUUID(), Component.literal("Saiu do servidor por falta de comida"));
		}
	}

	/**
	 * Distância "a pé" do JNPC até a base, levando em conta a escala do Nether (1 bloco no Nether
	 * = 8 blocos no mundo normal).
	 *
	 * <p>Como funciona: cada dimensão tem uma "escala de coordenadas" (coordinateScale: 1 no mundo
	 * normal, 8 no Nether). Convertendo as duas posições para a escala do mundo normal, a distância
	 * entre elas é a de quem anda pelo mundo normal. Se uma das pontas estiver no Nether, o caminho
	 * mais curto é por lá, então dividimos pela maior escala.
	 *
	 * @param jnpc o JNPC
	 * @param home a base
	 * @return a distância horizontal, em blocos andados
	 */
	private static double travelDistance(JnpcPlayer jnpc, HomePoint home) {
		double fromScale = jnpc.level().dimensionType().coordinateScale();
		double toScale = home.level().dimensionType().coordinateScale();
		Vec3 from = jnpc.position().multiply(fromScale, 0.0, fromScale);
		Vec3 to = home.position().multiply(toScale, 0.0, toScale);
		return from.distanceTo(to) / Math.max(fromScale, toScale);
	}

	/**
	 * Recria os JNPCs que chegaram da viagem para casa (hora de chegada já passou).
	 *
	 * @param server o servidor
	 */
	private static void checkArrivals(MinecraftServer server) {
		JnpcSavedData data = JnpcSavedData.get(server);
		long now = System.currentTimeMillis();
		for (JnpcRecord record : List.copyOf(data.all())) {
			if (!record.isTraveling() || record.arrivalAtMillis() > now) {
				continue;
			}
			// O dono está online ou entrando: não recria (onPlayerJoin apaga a ficha).
			if (server.getPlayerList().getPlayer(record.uuid()) != null || isLoggingIn(server, record.uuid())) {
				continue;
			}
			JnpcRecord arrived = record.withArrivalAt(0L);
			data.put(arrived);
			if (spawn(server, arrived)) {
				IStillHere.LOGGER.info("JNPC of {} arrived home", record.name());
			} else {
				data.remove(record.uuid());
				IStillHere.LOGGER.warn("JNPC of {} could not reappear at home and was removed from the list", record.name());
			}
			saveNow(server);
		}
	}

	/**
	 * Um jogador (real ou JNPC) trocou de dimensão. Evento AFTER_PLAYER_CHANGE_WORLD da Fabric API.
	 *
	 * <ul>
	 *   <li>Se for um JNPC: confirma a troca (ver abaixo) e avisa o cérebro dele.</li>
	 *   <li>Se for um jogador real: avisa todos os JNPCs, para o "seguir" ir atrás pelo portal.</li>
	 * </ul>
	 *
	 * <p>ARMADILHA: ao trocar de dimensão, o jogo liga "isChangingDimension" e espera o CLIENTE
	 * confirmar que carregou o mundo novo. O JNPC não tem cliente; sem esta confirmação ele ficaria
	 * para sempre "trocando de dimensão" (o Carpet faz o mesmo).
	 *
	 * @param player      quem trocou
	 * @param origin      o mundo de onde saiu
	 * @param destination o mundo para onde foi
	 */
	public static void onPlayerChangedWorld(ServerPlayer player, ServerLevel origin, ServerLevel destination) {
		if (player instanceof JnpcPlayer jnpc) {
			jnpc.hasChangedDimension();
			if (jnpc.brain() != null) {
				jnpc.brain().onSelfChangedDimension();
			}
			return;
		}
		for (ServerPlayer other : player.level().getServer().getPlayerList().getPlayers()) {
			if (other instanceof JnpcPlayer jnpc && jnpc.brain() != null) {
				jnpc.brain().onPlayerChangedDimension(player, origin.dimension(), destination.dimension());
			}
		}
	}

	// ------------------------------------------------------------------------------------------
	// Utilitários
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se há uma conexão de rede deste UUID no meio do login (antes de entrar no mundo).
	 *
	 * <p>Uma conexão nova passa por fases: "login" (autenticação), "configuração" (troca de dados de
	 * registro e mods) e só então "jogo". Se o JNPC aparecer enquanto o dono está no login ou na
	 * configuração, o jogo recusa a entrada do dono por "login duplicado". Esta checagem evita isso.
	 *
	 * @param server o servidor
	 * @param uuid   UUID do jogador
	 * @return {@code true} se o jogador está entrando agora
	 */
	private static boolean isLoggingIn(MinecraftServer server, UUID uuid) {
		ServerConnectionListener connectionListener = server.getConnection();
		if (connectionListener == null) {
			return false;
		}
		List<Connection> connections = connectionListener.getConnections();
		// A lista é "sincronizada": para percorrê-la com segurança é preciso travá-la (synchronized),
		// porque a thread de rede pode adicionar conexões ao mesmo tempo.
		synchronized (connections) {
			for (Connection connection : connections) {
				PacketListener listener = connection.getPacketListener();
				GameProfile profile = null;
				if (listener instanceof ServerLoginPacketListenerImpl login) {
					// Campo privado do jogo, lido através de um mixin "accessor" (ver ServerLoginPacketListenerImplAccessor).
					profile = ((ServerLoginPacketListenerImplAccessor) login).istillhere$getAuthenticatedProfile();
				} else if (listener instanceof ServerConfigurationPacketListenerImpl configuration) {
					profile = configuration.getOwner();
				}
				if (profile != null && uuid.equals(profile.id())) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Pede ao jogo para gravar agora os dados salvos que mudaram (inclui nossa lista).
	 * Reduz a janela de perda em caso de crash. A gravação em disco acontece em segundo plano.
	 * Durante o desligamento não precisa: o próprio jogo grava tudo ao fechar.
	 *
	 * @param server o servidor
	 */
	private static void saveNow(MinecraftServer server) {
		if (!serverStopping) {
			server.overworld().getDataStorage().scheduleSave();
		}
	}

	/**
	 * Conta quantos jogadores de uma lista são JNPCs. Usado pelo PlayerListMixin para que os JNPCs
	 * não ocupem vagas no limite de jogadores do servidor.
	 *
	 * @param players lista de jogadores do servidor
	 * @return quantos deles são JNPCs
	 */
	public static int countJnpcs(List<?> players) {
		int count = 0;
		for (Object player : players) {
			if (player instanceof JnpcPlayer) {
				count++;
			}
		}
		return count;
	}
}
