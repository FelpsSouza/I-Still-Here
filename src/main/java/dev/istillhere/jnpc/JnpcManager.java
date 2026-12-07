/*
 * JnpcManager.java: o "gerente" dos JNPCs.
 *
 * Decide QUANDO criar e remover JNPCs e mantém a lista salva (JnpcSavedData) em dia.
 * Os métodos "on..." são chamados pelos eventos do NeoForge, ligados em IStillHere.
 *
 * IDEIA CENTRAL: o estado do jogador (inventário, posição, vida, XP...) nunca é copiado à mão.
 * Ele "viaja" pelo arquivo do jogador (world/playerdata/<uuid>.dat):
 *   - no logout, o jogo grava o .dat; o JNPC nasce LENDO esse arquivo;
 *   - quando o jogador entra, o jogo tira o JNPC pelo caminho de "logado de outro lugar", que GRAVA o
 *     .dat de novo; só então o jogador real é carregado, lendo o arquivo que o JNPC deixou.
 * Como nunca existem duas entidades com o mesmo UUID ao mesmo tempo, não há como duplicar itens.
 *
 * FASE 4: a FarSimulation (chamada daqui a cada 1 s) tira do mundo o JNPC sem jogador real perto e o
 * traz de volta quando alguém chega; nesse meio-tempo ele é "só dados" (a ficha fica na lista).
 *
 * CONEXÕES: usa JnpcPlayer (o JNPC), JnpcConnection (conexão falsa), JnpcRecord/JnpcSavedData
 * (fichas salvas) e o access transformer (META-INF/accesstransformer.cfg) para ler quem está
 * no meio de um login.
 */
package dev.istillhere.jnpc;

import com.mojang.authlib.GameProfile;
import dev.istillhere.IStillHere;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.ai.RaiderAvoidance;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.TravelInfo;
import dev.istillhere.data.PendingReplant;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.task.JnpcTask;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.ServerConnectionListener;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jetbrains.annotations.Nullable;

/**
 * Cria, recria e remove JNPCs. Classe só com métodos estáticos (não se cria objeto dela).
 *
 * <p>Tudo aqui roda na thread principal do servidor (a "Server thread"): os eventos do NeoForge usados
 * disparam nela. Por isso as listas abaixo não precisam de proteção contra acesso simultâneo.
 */
public final class JnpcManager {

	/**
	 * Quantos ticks (20 por segundo) esperar o jogador real sair da lista antes de desistir de criar o
	 * JNPC. Normalmente ele sai no mesmo tick do evento de logout; o limite só evita esperar para
	 * sempre se algo der errado. 100 ticks = 5 segundos.
	 */
	private static final int MAX_WAIT_TICKS_FOR_LOGOUT = 100;

	/**
	 * Pedidos de criação de JNPC esperando o jogador real terminar de sair, por UUID.
	 * LinkedHashMap: processa na ordem em que os jogadores saíram.
	 */
	private static final Map<UUID, PendingSpawn> PENDING = new LinkedHashMap<>();

	/**
	 * UUIDs cujo JNPC acabou de ser removido para o jogador entrar. Serve só para escrever no log, no
	 * login, que o estado veio do JNPC.
	 */
	private static final Map<UUID, Boolean> RECENTLY_REMOVED = new LinkedHashMap<>();

	/**
	 * Duração mínima (milissegundos) de uma viagem para casa, mesmo curtíssima. 1000 = 1 s. Evita que o
	 * JNPC some e reapareça no mesmo instante.
	 */
	private static final long MIN_TRAVEL_MILLIS = 1000L;

	/** De quantos em quantos ticks conferir se alguma viagem terminou (20 = 1 s). */
	private static final int ARRIVAL_CHECK_INTERVAL_TICKS = 20;

	/**
	 * JNPCs que pediram para "viajar para casa" neste tick. O pedido vem do cérebro, no meio do tick
	 * do próprio JNPC; tirar um jogador do mundo bem ali é arriscado (o mundo está percorrendo a lista
	 * de entidades). Por isso a saída fica para o fim do tick do servidor ({@link #onServerTick}).
	 */
	private static final Map<UUID, JnpcPlayer> TRAVEL_REQUESTS = new LinkedHashMap<>();

	/**
	 * Viagens de depósito (Fase 4, etapa 7c) pedidas neste tick: UUID → duração da ida e volta (ms). Um
	 * pedido aqui também está em {@link #TRAVEL_REQUESTS}; a diferença é o destino (o próprio lugar do
	 * JNPC, para onde ele volta depois de guardar a bolsa) e a duração.
	 */
	private static final Map<UUID, Long> DEPOSIT_TRIP_MILLIS = new LinkedHashMap<>();

	/**
	 * Viagens de ida de uma expedição (Fase 5) pedidas neste tick: UUID → destino. Um pedido aqui também
	 * está em {@link #TRAVEL_REQUESTS}; a diferença é o destino (o lugar da expedição, não a base).
	 */
	private static final Map<UUID, GlobalPos> EXPEDITION_TRIPS = new LinkedHashMap<>();

	/**
	 * Pedidos de saída por fome (fim do "sem comida"), executados no fim do tick do servidor, pelo
	 * mesmo motivo da viagem: tirar um jogador do mundo no meio do tick dele é arriscado.
	 */
	private static final Map<UUID, JnpcPlayer> STARVATION_LEAVES = new LinkedHashMap<>();

	/**
	 * Fase 5, etapa 5: JNPCs cuja sessão longe acabou por inatividade (fim INACTIVITY do FarClock).
	 * Voltam ao mundo só para ir embora de vez na próxima checagem (processInactivityLeaves), mesmo que
	 * o relógio ao vivo discorde (por exemplo, o operador mudou balance.inactivity_hours no meio).
	 */
	private static final Set<UUID> INACTIVITY_DUE = new HashSet<>();

	/**
	 * Mortes pedidas neste tick (Fase 4, etapa 5): JNPC -> quem matou (texto). Processadas no fim do
	 * tick, como as saídas por fome (tirar um jogador do mundo no meio de um evento de dano é arriscado).
	 */
	private static final Map<JnpcPlayer, String> DEATHS = new LinkedHashMap<>();

	/**
	 * Pedidos de saída por bolsa cheia sem baú (fim dos patrol.full_bag_patrol_time minutos, etapa
	 * 6c). Mesmo motivo: executados no fim do tick do servidor.
	 */
	private static final Map<UUID, JnpcPlayer> FULL_BAG_LEAVES = new LinkedHashMap<>();

	/** {@code true} do evento "servidor desligando" em diante: ninguém vira JNPC no desligamento. */
	private static boolean serverStopping;

	/** Só métodos estáticos: ninguém cria um JnpcManager. */
	private JnpcManager() {
	}

	/**
	 * Um pedido de criação de JNPC.
	 *
	 * @param leavingPlayer o objeto do jogador real que está saindo (para saber quando ele sumiu da lista)
	 * @param record        a ficha do futuro JNPC
	 * @param ticksWaited   quantos ticks já esperamos (array de 1 posição para poder mudar dentro do record)
	 */
	private record PendingSpawn(ServerPlayer leavingPlayer, JnpcRecord record, int[] ticksWaited) {
	}

	// ------------------------------------------------------------------
	// Eventos do servidor
	// ------------------------------------------------------------------

	/**
	 * Evento "servidor ligando": zera o estado deixado por um servidor anterior.
	 * Importante no cliente: num mundo de um jogador só, o servidor interno liga e desliga várias
	 * vezes sem fechar o jogo, e as variáveis estáticas sobreviveriam entre os mundos.
	 *
	 * @param event evento do NeoForge (não usado além do disparo)
	 */
	public static void onServerStarting(ServerStartingEvent event) {
		serverStopping = false;
		PENDING.clear();
		RECENTLY_REMOVED.clear();
		TRAVEL_REQUESTS.clear();
		DEPOSIT_TRIP_MILLIS.clear();
		EXPEDITION_TRIPS.clear();
		STARVATION_LEAVES.clear();
		FULL_BAG_LEAVES.clear();
		INACTIVITY_DUE.clear();
		FarSimulation.reset();
		RadarExport.reset();
	}

	/**
	 * Evento "servidor ligado" (mundo pronto, antes de qualquer jogador entrar): retoma os JNPCs da
	 * lista salva. Cobre o reinício normal e o crash: em ambos, o .dat de cada jogador tem o último
	 * estado gravado do JNPC.
	 *
	 * <p>Fase 4: num desligamento normal, os JNPCs que estavam no mundo já viraram "só dados" (ver
	 * {@link #onServerStopping}) e nada nasce agora: eles voltam quando um jogador real chegar perto
	 * (FarSimulation). Uma ficha ainda "no mundo" aqui quer dizer que o servidor CAIU: o JNPC nasce
	 * (o que também desfaz uma torre de blocos que tenha sobrado) e, sem ninguém perto, vira "só dados"
	 * alguns segundos depois, já com o fim previsto.
	 *
	 * @param event evento do NeoForge, com o servidor
	 */
	public static void onServerStarted(ServerStartedEvent event) {
		MinecraftServer server = event.getServer();
		JnpcSavedData data = JnpcSavedData.get(server);
		List<JnpcRecord> records = List.copyOf(data.all());
		if (records.isEmpty()) {
			return;
		}
		IStillHere.LOGGER.info("Restoring {} JNPC(s) from saved world data", records.size());
		for (JnpcRecord record : records) {
			if (record.isTraveling() || record.isFar()) {
				continue; // na estrada (checkArrivals) ou já só dados (FarSimulation): nada a fazer agora
			}
			if (!spawn(server, record)) {
				data.remove(record.uuid());
				IStillHere.LOGGER.warn("JNPC of {} could not be restored and was removed from the list", record.name());
			}
		}
		saveNow(server);
	}

	/**
	 * Evento "servidor desligando". Dispara antes de o jogo gravar e tirar todos os jogadores.
	 * Regra do DESIGN.md: quem está online no desligamento não vira JNPC; os JNPCs já ativos
	 * continuam na lista salva e voltam no próximo início.
	 *
	 * @param event evento do NeoForge (não usado além do disparo)
	 */
	public static void onServerStopping(ServerStoppingEvent event) {
		serverStopping = true;
		saveLiveJnpcsAsFar(event.getServer());
		PENDING.clear();
		TRAVEL_REQUESTS.clear();
		DEPOSIT_TRIP_MILLIS.clear();
		EXPEDITION_TRIPS.clear();
		// Um JNPC que ia sair por fome no desligamento fica na lista e volta no próximo início, com o
		// relógio gravado: sai logo depois. O mesmo vale para a saída por bolsa cheia.
		STARVATION_LEAVES.clear();
		FULL_BAG_LEAVES.clear();
		INACTIVITY_DUE.clear();
	}

	/**
	 * Desligamento (Fase 4, etapa 2): cada JNPC no mundo vira "só dados" onde está, com o fim previsto
	 * pelo FarClock. Ninguém estará online quando o servidor ligar de novo, então eles começam longe
	 * (sem nascer à toa). O relógio do mundo para com o servidor desligado: o tempo longe recomeça a
	 * contar de onde parou. A ficha é mudada AGORA, antes de o jogo tirar os jogadores e gravar tudo.
	 *
	 * @param server o servidor
	 */
	private static void saveLiveJnpcsAsFar(MinecraftServer server) {
		JnpcSavedData data = JnpcSavedData.get(server);
		long now = server.overworld().getGameTime();
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			if (!(player instanceof JnpcPlayer jnpc) || jnpc.keepsRecordOnLeave()) {
				continue;
			}
			Optional<JnpcRecord> record = data.get(jnpc.getUUID());
			if (record.isEmpty() || record.get().isTraveling()) {
				continue;
			}
			// Perigo da área (etapa 3) e rendimento possível (etapa 6), como em FarSimulation.goFar.
			JnpcRecord far = record.get().withFar(GlobalPos.of(jnpc.level().dimension(), jnpc.blockPosition()), now)
					.withDanger(DangerScanner.scan(jnpc, record.get().taskIndex()))
					.withWork(WorkScanner.scan(jnpc, record.get().taskIndex()));
			data.put(far.withFarEndsAt(FarClock.predictEnd(jnpc, far, now)));
			IStillHere.LOGGER.info("JNPC of {} saved as data for server shutdown; danger: {}; work: {}", jnpc.getPlainTextName(), far.danger().summary(),
					far.work().summary());
		}
	}

	/**
	 * Diz se a linha anotada para o trabalho longe (WorkProfile.line) é uma patrulha: só ela tem colheita
	 * e árvores aplicadas de verdade na volta ao mundo (etapa 6c).
	 *
	 * @param jnpc o JNPC (o livro)
	 * @param line a linha anotada, ou -1
	 * @return {@code true} se é patrulhar
	 */
	private static boolean isPatrolLine(JnpcPlayer jnpc, int line) {
		List<JnpcTask> tasks = ToDoListBook.readTasksQuietly(jnpc);
		return line >= 0 && line < tasks.size() && tasks.get(line) instanceof JnpcTask.Patrol;
	}

	/**
	 * Evento "jogador saiu". Anota um pedido de criação de JNPC; a criação em si fica para o fim do tick.
	 *
	 * <p><b>Por que não criar aqui (ordem de execução):</b> no NeoForge este evento dispara no COMEÇO de
	 * {@code PlayerList.remove}, ANTES de o jogo gravar o .dat do jogador e ANTES de tirá-lo da lista.
	 * Criar o JNPC agora leria um .dat velho e colocaria duas entidades com o mesmo UUID no mundo.
	 * Por isso o pedido espera até {@link #onServerTick}, quando o jogador real já sumiu.
	 *
	 * @param event evento do NeoForge, com o jogador que saiu
	 */
	public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof JnpcPlayer) {
			return; // Um JNPC saindo não gera outro JNPC.
		}
		if (serverStopping) {
			IStillHere.LOGGER.info("{} disconnected during server shutdown; no JNPC created", player.getPlainTextName());
			return;
		}
		// Quem sai na tela de morte (sem ter clicado em "Renascer") continua morto no .dat. Um JNPC
		// criado assim nasceria com vida 0, caído. O jogador volta à tela de morte no próximo login, como
		// no jogo normal.
		if (player.isDeadOrDying()) {
			IStillHere.LOGGER.info("{} disconnected while dead; no JNPC created", player.getPlainTextName());
			return;
		}
		// Fase 5 (decisão do usuário em 2026-12-07): quem sai no criativo ou no espectador não vira JNPC.
		// No criativo o JNPC seria invencível, sem fome, sem desgaste e sem drops (bolsa vazia), e longe a
		// conta o trataria como sobrevivência; o inventário do criativo também viraria farm. O espectador
		// não pode fazer tarefa nenhuma.
		if (player.isCreative() || player.isSpectator()) {
			IStillHere.LOGGER.info("{} disconnected in {} mode; no JNPC created", player.getPlainTextName(),
					player.gameMode().getName());
			return;
		}
		PENDING.put(player.getUUID(), new PendingSpawn(player, JnpcRecord.fromPlayer(player), new int[]{0}));
	}

	/**
	 * Evento "jogador entrou" (fim do {@code placeNewPlayer}). Só registra no log quando o estado veio
	 * de um JNPC; a troca em si já foi feita pelo jogo (ver {@link #onJnpcRemoved}).
	 *
	 * @param event evento do NeoForge, com o jogador que entrou
	 */
	public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof JnpcPlayer) {
			return; // O próprio JNPC também "entra" pelo placeNewPlayer; ignorado.
		}
		// A árvore que o JNPC cortava (TreeCut, Fase 5) fica para o jogador: a anotação some do .dat.
		player.removeData(ModAttachments.TREE_CUT.get());
		// Fase 5, etapa 5: entrar no servidor tira o jogador da fila de JNPCs. Ele recebe um aviso, para
		// entender por que o personagem não fez nada enquanto ele esteve fora.
		JnpcSavedData.get(player.level().getServer()).dequeue(player.getUUID()).ifPresent(queued -> {
			IStillHere.LOGGER.info("{} logged in while waiting in the JNPC queue; removed from the queue", player.getPlainTextName());
			player.sendSystemMessage(Component.literal("Enquanto você esteve fora, o servidor já tinha o máximo de JNPCs: "
					+ "seu personagem ficou esperando na fila e não fez nenhuma tarefa."));
		});
		// A sessão de trabalho acaba (WorkPace): a próxima saída começa sem cansaço. ORDEM: depois do
		// cálculo longe (FarSimulation.onPlayerLoggedIn, prioridade HIGH), que ainda usa o começo da sessão.
		WorkPace.endSession(player);
		ActivityLog.clear(player.getUUID()); // o JNPC acabou: o próximo começa com o log do radar limpo
		if (RECENTLY_REMOVED.remove(player.getUUID()) != null) {
			IStillHere.LOGGER.info("{} logged in: state restored from their JNPC (at {} in {})",
					player.getPlainTextName(), player.blockPosition().toShortString(), player.level().dimension().identifier());
		}
		// O jogador entrou enquanto o JNPC viajava ou era "só dados": não há JNPC no mundo para o jogo
		// tirar, então só falta apagar a ficha. O .dat já diz onde o jogador aparece: na base (viagem,
		// ver JnpcPlayer.saveWithoutId) ou onde o JNPC saiu do mundo (longe).
		JnpcSavedData data = JnpcSavedData.get(player.level().getServer());
		Optional<JnpcRecord> record = data.get(player.getUUID());
		if (record.isPresent() && (record.get().isTraveling() || record.get().isFar())) {
			boolean traveling = record.get().isTraveling();
			data.remove(player.getUUID());
			saveNow(player.level().getServer());
			IStillHere.LOGGER.info(traveling
					? "{} logged in while their JNPC was traveling home; they start at their base"
					: "{} logged in while their JNPC was far from players (data only); they start where it left the world",
					player.getPlainTextName());
		}
	}

	/**
	 * Evento "um jogador trocou de dimensão" (portal, comando, morte no End...). Dispara no fim de
	 * {@code ServerPlayer.teleport}, já na dimensão nova.
	 *
	 * <ul>
	 *   <li>se quem trocou é um JNPC: avisa o jogo de que a troca terminou (um cliente real mandaria
	 *       esse aviso; sem ele o jogo trata o jogador como "em trânsito", imune a dano e com algumas
	 *       contas desligadas) e avisa o cérebro dele;</li>
	 *   <li>se é um jogador real: avisa o cérebro de todos os JNPCs (o "seguir" usa isso para ir atrás
	 *       do alvo pelo mesmo portal).</li>
	 * </ul>
	 *
	 * @param event evento do NeoForge, com o jogador e as dimensões de origem e destino
	 */
	public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer player)) {
			return;
		}
		if (player instanceof JnpcPlayer jnpc) {
			jnpc.hasChangedDimension();
			if (jnpc.brain() != null) {
				jnpc.brain().onSelfChangedDimension();
			}
			return;
		}
		ResourceKey<Level> from = event.getFrom();
		ResourceKey<Level> to = event.getTo();
		// Cópia da lista: um cérebro pode tirar o JNPC do mundo enquanto percorremos.
		for (ServerPlayer other : List.copyOf(player.level().getServer().getPlayerList().getPlayers())) {
			if (other instanceof JnpcPlayer jnpc && jnpc.brain() != null) {
				jnpc.brain().onPlayerChangedDimension(player, from, to);
			}
		}
	}

	/**
	 * Evento "fim do tick do servidor" (20 vezes por segundo). Processa os pedidos de criação.
	 *
	 * <p>Para cada pedido:
	 * <ul>
	 *   <li>o jogador real ainda está na lista: espera mais um tick (até o limite);</li>
	 *   <li>já existe outro jogador com o mesmo UUID (o jogador voltou): cancela;</li>
	 *   <li>o jogador está no meio de um novo login: cancela (regra "login no meio da criação");</li>
	 *   <li>senão: grava a ficha e cria o JNPC.</li>
	 * </ul>
	 *
	 * @param event evento do NeoForge, com o servidor
	 */
	public static void onServerTick(ServerTickEvent.Post event) {
		MinecraftServer server = event.getServer();
		processTravelRequests(server);
		processStarvationLeaves(server);
		processDeaths(server);
		processFullBagLeaves(server);
		if (server.getTickCount() % ARRIVAL_CHECK_INTERVAL_TICKS == 0) {
			checkArrivals(server);
		}
		if (!serverStopping && server.getTickCount() % FarSimulation.CHECK_INTERVAL_TICKS == 0) {
			FarSimulation.tick(server);
		}
		// Fase 5, etapa 5: uma vez por segundo, a inatividade dos JNPCs no mundo e a fila.
		if (!serverStopping && server.getTickCount() % ARRIVAL_CHECK_INTERVAL_TICKS == 0) {
			processInactivityLeaves(server);
			processQueue(server);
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

			if (online == pending.leavingPlayer()) {
				if (++pending.ticksWaited()[0] > MAX_WAIT_TICKS_FOR_LOGOUT) {
					iterator.remove();
					IStillHere.LOGGER.warn("Gave up creating JNPC for {}: player was not removed in time", pending.record().name());
				}
				continue;
			}
			iterator.remove();

			if (online != null) {
				IStillHere.LOGGER.info("{} is back before their JNPC was created; skipping", pending.record().name());
				continue;
			}
			if (isLoggingIn(server, uuid)) {
				IStillHere.LOGGER.info("{} is logging in again; skipping JNPC creation", pending.record().name());
				continue;
			}
			JnpcSavedData data = JnpcSavedData.get(server);
			// Fase 5, etapa 5: limite de JNPCs cheio → fila (o personagem fica parado no .dat, sem comer
			// nem trabalhar, até abrir uma vaga; ver processQueue).
			int max = IStillHereConfig.BALANCE_MAX_JNPCS.get();
			if (data.all().size() >= max) {
				int position = data.enqueue(pending.record());
				IStillHere.LOGGER.info("JNPC limit reached ({} of {}): {} is waiting in the JNPC queue (position {})",
						data.all().size(), max, pending.record().name(), position);
				saveNow(server);
				continue;
			}
			data.put(pending.record());
			if (!spawn(server, pending.record())) {
				data.remove(uuid);
			}
			saveNow(server);
		}
	}

	// ------------------------------------------------------------------
	// Criar e remover
	// ------------------------------------------------------------------

	/**
	 * Cria um JNPC no mundo a partir da ficha, lendo o .dat do jogador. Segue os mesmos passos do
	 * login normal do jogo (classe {@code PrepareSpawnTask} da 26.1.2), trocando a conexão real pela
	 * {@link JnpcConnection}.
	 *
	 * <p>Ordem (importa):
	 * <ol>
	 *   <li>conferências: ninguém com o mesmo UUID no mundo, jogador não banido e na whitelist, .dat existe;</li>
	 *   <li>lê dimensão e posição do .dat e carrega o chunk;</li>
	 *   <li>cria o JnpcPlayer e chama {@code load}: copia inventário, armadura, vida, XP etc. do .dat;</li>
	 *   <li>dispara o evento {@code PlayerEvent.LoadFromFile}, como o login normal do NeoForge faz, para
	 *       que outros mods carreguem os dados extras deles no JNPC;</li>
	 *   <li>{@code placeNewPlayer}: entra no mundo pela "porta normal"; os outros jogadores passam a vê-lo;</li>
	 *   <li>só depois de estar no mundo: pérolas do End e montaria, como no login normal.</li>
	 * </ol>
	 *
	 * @param server servidor
	 * @param record ficha do JNPC
	 * @return {@code true} se o JNPC foi criado; {@code false} se alguma conferência falhou (motivo no log)
	 */
	static boolean spawn(MinecraftServer server, JnpcRecord record) {
		return spawn(server, record, null);
	}

	/**
	 * Igual a {@link #spawn(MinecraftServer, JnpcRecord)}, aplicando antes o tempo passado longe
	 * (Fase 4, etapa 2; ver FarClock): a comida comida sai do inventário e fome, vida e relógios
	 * ("sem comida", bolsa cheia) chegam calculados. Se a sessão acabou longe, o cérebro recebe os
	 * relógios já vencidos e o JNPC sai pelo caminho normal no primeiro segundo.
	 *
	 * @param server    servidor
	 * @param record    ficha do JNPC (já "no mundo")
	 * @param farRecord a ficha da sessão longe que está acabando, ou {@code null} se não havia sessão
	 * @return {@code true} se o JNPC foi criado
	 */
	static boolean spawn(MinecraftServer server, JnpcRecord record, @Nullable JnpcRecord farRecord) {
		return spawn(server, record, farRecord, null);
	}

	/**
	 * Igual a {@link #spawn(MinecraftServer, JnpcRecord, JnpcRecord)}, pondo o JNPC num lugar escolhido
	 * (na mesma dimensão do .dat) em vez da posição gravada. Usado quando um jogador encontra o JNPC no
	 * meio da viagem para casa (etapa 7b): o .dat diz "na base", mas ele aparece no caminho.
	 *
	 * @param server    servidor
	 * @param record    ficha do JNPC (já "no mundo")
	 * @param farRecord a ficha da sessão longe que está acabando, ou {@code null}
	 * @param at        onde pôr o JNPC, ou {@code null} para a posição do .dat
	 * @return {@code true} se o JNPC foi criado
	 */
	static boolean spawn(MinecraftServer server, JnpcRecord record, @Nullable JnpcRecord farRecord, @Nullable Vec3 at) {
		PlayerList playerList = server.getPlayerList();
		NameAndId nameAndId = new NameAndId(record.profile());

		if (playerList.getPlayer(record.uuid()) != null) {
			IStillHere.LOGGER.warn("Not creating JNPC for {}: a player with this UUID is already in the world", record.name());
			return false;
		}
		if (playerList.getBans().isBanned(nameAndId) || !playerList.isWhiteListed(nameAndId)) {
			IStillHere.LOGGER.info("Not creating JNPC for {}: player is banned or not whitelisted", record.name());
			return false;
		}
		Optional<CompoundTag> savedTag = playerList.loadPlayerData(nameAndId);
		if (savedTag.isEmpty()) {
			IStillHere.LOGGER.warn("Not creating JNPC for {}: no player data file found", record.name());
			return false;
		}

		// ProblemReporter: coleta avisos de leitura do NBT e os escreve no log ao fechar (try-with-resources).
		try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(IStillHere.LOGGER)) {
			// ValueInput: "leitor" do NBT do jogador, com acesso aos registros do jogo (itens, encantamentos...).
			ValueInput input = TagValueInput.create(reporter, server.registryAccess(), savedTag.get());

			ServerPlayer.SavedPosition savedPosition = input.read(ServerPlayer.SavedPosition.MAP_CODEC)
					.orElse(ServerPlayer.SavedPosition.EMPTY);
			ServerLevel level = savedPosition.dimension().map(server::getLevel).orElse(null);
			if (level == null || savedPosition.position().isEmpty()) {
				IStillHere.LOGGER.warn("Not creating JNPC for {}: saved position or dimension is missing", record.name());
				return false;
			}
			Vec3 position = at != null ? at : savedPosition.position().get();
			Vec2 rotation = savedPosition.rotation().orElse(Vec2.ZERO);

			// Garante o chunk carregado antes de colocar o JNPC (ele não pode "cair" num chunk vazio).
			level.getChunk(BlockPos.containing(position));

			JnpcPlayer jnpc = new JnpcPlayer(server, level, record.profile(), record.clientInformation());
			jnpc.load(input);
			// Segunda proteção contra JNPC morto (ex.: ficha antiga de um jogador que saiu morto, antes
			// desta checagem existir). Devolver false apaga a ficha; o .dat do jogador não é tocado.
			if (jnpc.isDeadOrDying()) {
				IStillHere.LOGGER.warn("Not creating JNPC for {}: the saved player is dead", record.name());
				return false;
			}
			// Mesma regra do logout (criativo ou espectador não vira JNPC), conferida também aqui para as
			// fichas que já existiam (reinício do servidor, fila, volta do "longe") e para um operador que
			// tenha trocado o modo de jogo do JNPC. Devolver false apaga a ficha; o .dat não é tocado.
			if (jnpc.isCreative() || jnpc.isSpectator()) {
				IStillHere.LOGGER.info("Not creating JNPC for {}: the saved player is in {} mode", record.name(),
						jnpc.gameMode().getName());
				return false;
			}
			NeoForge.EVENT_BUS.post(new PlayerEvent.LoadFromFile(jnpc, playerList.getPlayerIo().getPlayerDir(), jnpc.getStringUUID()));
			// Expedição (Fase 5): o lugar das terras desconhecidas foi sorteado sem conhecer o terreno (a
			// altura é só um palpite). Nascendo ali, o JNPC precisa de um chão seguro, senão nasceria dentro
			// da pedra ou no ar.
			if (ExpeditionPlaces.state(jnpc).isPresent()) {
				position = FarSimulation.groundForExpedition(level, position);
			}
			jnpc.snapTo(position, rotation.x, rotation.y);
			// Fase 5, etapa 4: começo da sessão de trabalho (rendimento decrescente). Só no nascimento
			// depois do logout; voltando do longe ou de um reinício, o começo gravado no .dat continua.
			WorkPace.startSessionIfNew(jnpc, server.overworld().getGameTime());

			// Fase 4: tempo passado longe. ORDEM IMPORTA: depois do load (precisa do inventário e da fome
			// do .dat) e da posição (um recipiente sem espaço cai aos pés dele), e ANTES do cérebro, que
			// recebe os relógios calculados.
			double starvingTicks = record.starvingTicks();
			double fullBagTicks = record.fullBagTicks();
			// Etapa 5: se a sessão longe acabou em morte, o JNPC entra no mundo normalmente (o resto deste
			// método) e a morte é processada no fim do tick, pelo mesmo caminho da morte ao vivo.
			String farKiller = null;
			// Etapa 6c: tempo de trabalho da patrulha longe, aplicado de verdade pela patrulha (FarCatchUp).
			long farPatrolTicks = 0L;
			if (farRecord != null) {
				Optional<FarClock.Result> caught = FarClock.catchUp(jnpc, farRecord, server.overworld().getGameTime());
				if (caught.isPresent() && caught.get().end() == FarClock.End.NONE && isPatrolLine(jnpc, farRecord.work().line())) {
					farPatrolTicks = caught.get().taskTicks();
				}
				if (caught.isPresent() && caught.get().end() == FarClock.End.INACTIVITY) {
					INACTIVITY_DUE.add(jnpc.getUUID());
				}
				if (caught.isPresent() && caught.get().end() == FarClock.End.DEATH) {
					farKiller = JnpcDeath.killerName(caught.get().fights().killer());
				}
				// Expedição (Fase 5): o trabalho desta sessão soma ao total; acabado, a linha da expedição
				// manda o JNPC para casa (ExpeditionBehavior, no resumeAt abaixo).
				caught.ifPresent(result -> ExpeditionPlaces.addWork(jnpc, result.taskTicks(), result.end() == FarClock.End.EXPEDITION_DONE));
				if (caught.isPresent()) {
					starvingTicks = caught.get().starvingTicks();
					fullBagTicks = caught.get().fullBagTicks();
					JnpcSavedData data = JnpcSavedData.get(server);
					double newStarving = starvingTicks;
					double newFullBag = fullBagTicks;
					data.get(record.uuid()).ifPresent(current -> data.put(current.withStarvingTicks(newStarving).withFullBagTicks(newFullBag)));
				}
			}


			// Cookie: dados da conexão que o login passaria adiante. NEOFORGE combina com a conexão falsa,
			// que se apresenta como um cliente NeoForge completo (ver JnpcConnection).
			CommonListenerCookie cookie = new CommonListenerCookie(record.profile(), 0, jnpc.clientInformation(), false,
					ConnectionType.NEOFORGE);
			playerList.placeNewPlayer(new JnpcConnection(), jnpc, cookie);
			// Na 26.1.2 o servidor espera o cliente avisar "terminei de carregar o mundo" (ou 60 ticks)
			// antes de aceitar pacotes dele e de deixá-lo levar dano. O JNPC não tem cliente: o aviso é
			// dado aqui mesmo, logo depois de a conexão existir (placeNewPlayer a cria).
			jnpc.connection.markClientLoaded();

			jnpc.loadAndSpawnEnderPearls(input);
			jnpc.loadAndSpawnParentVehicle(input);

			// Cérebro: as tarefas vêm do livro To Do List que está no inventário (o do jogador no logout).
			// Retoma a linha gravada na ficha (0 num JNPC novo; outra depois de um reinício).
			List<JnpcTask> tasks = ToDoListBook.readTasks(jnpc);
			JnpcBrain brain = new JnpcBrain(jnpc, tasks);
			brain.initTaskIndex(record.taskIndex());
			// ORDEM IMPORTA: o relógio do "sem comida" volta ANTES de resumeAt, que olha se o JNPC
			// está sem comida para escolher entre a tarefa do livro e o StarvingBehavior.
			brain.hunger().restoreStarving(starvingTicks);
			// O relógio da bolsa cheia também volta antes: a patrulha olha esse modo no primeiro tick.
			brain.restoreFullBagTicks(fullBagTicks);
			// Replantios 2x2 reservados: voltam antes do primeiro depósito, que não pode levar as mudas.
			brain.restorePendingReplants(record.pendingReplants());
			// O intervalo da caça continua de onde parou (o relógio do mundo também foi gravado). Lido da
			// ficha ATUAL, não de "record": a caça longe (FarWork, dentro do catchUp acima) pode ter
			// gravado um intervalo novo (ajuste 6b.4 da Fase 5).
			long huntReadyAt = JnpcSavedData.get(server).get(record.uuid()).map(JnpcRecord::huntReadyAt).orElse(record.huntReadyAt());
			brain.restoreHuntReadyAt(huntReadyAt);
			brain.setFarCatchUpTicks(farPatrolTicks);
			jnpc.setBrain(brain);
			// Torre de blocos que sobrou de um crash (etapa 9e): desfeita agora, com o JNPC já no mundo
			// (os blocos voltam para a bolsa e o JNPC desce para a base da torre).
			brain.pillar().undoAfterCrash(record.pillarBlocks());
			if (!tasks.isEmpty()) {
				brain.resumeAt(record.taskIndex());
			}

			IStillHere.LOGGER.info("JNPC created for {} at {} in {}",
					record.name(), jnpc.blockPosition().toShortString(), level.dimension().identifier());
			if (farKiller != null) {
				requestDeath(jnpc, farKiller);
			}
			return true;
		}
	}

	/**
	 * Grava na ficha a tarefa atual do JNPC. Chamado pelo cérebro a cada troca de tarefa, para um
	 * reinício do servidor retomar a mesma linha do livro.
	 *
	 * @param jnpc  o JNPC
	 * @param index número da linha do livro (a partir de 0)
	 */
	public static void saveTaskIndex(JnpcPlayer jnpc, int index) {
		if (jnpc.keepsRecordOnLeave()) {
			return; // a ficha já foi gravada antes da saída (viagem ou "longe"); nada mais muda até a volta
		}
		MinecraftServer server = jnpc.level().getServer();
		JnpcSavedData data = JnpcSavedData.get(server);
		data.get(jnpc.getUUID()).ifPresent(record -> data.put(record.withTaskIndex(index)));
	}

	// ------------------------------------------------------------------
	// Fome (Fase 3): relógio do "sem comida" e saída de vez
	// ------------------------------------------------------------------

	/**
	 * Grava na ficha o relógio do "sem comida" (chamado pelo JnpcHunger a cada segundo enquanto o
	 * JNPC está sem comida). Só muda a memória; o arquivo é gravado na próxima gravação automática.
	 *
	 * @param jnpc  o JNPC
	 * @param ticks ticks desde que a comida acabou
	 */
	public static void saveStarvingTicks(JnpcPlayer jnpc, double ticks) {
		if (jnpc.keepsRecordOnLeave()) {
			return; // a ficha já foi gravada antes da saída (viagem ou "longe")
		}
		JnpcSavedData data = JnpcSavedData.get(jnpc.level().getServer());
		data.get(jnpc.getUUID()).ifPresent(record -> data.put(record.withStarvingTicks(ticks)));
	}

	/**
	 * Pede a saída de vez do JNPC por fome (fim do StarvingBehavior). Executada no fim do tick.
	 *
	 * @param jnpc o JNPC
	 */
	public static void requestStarvationLeave(JnpcPlayer jnpc) {
		STARVATION_LEAVES.put(jnpc.getUUID(), jnpc);
	}

	/**
	 * Pede a morte do JNPC (golpe letal ao vivo, ou sessão longe que acabou em morte). Executada no fim
	 * do tick por {@link #processDeaths}.
	 *
	 * @param jnpc   o JNPC
	 * @param killer quem matou, em texto (para o aviso ao jogador)
	 */
	public static void requestDeath(JnpcPlayer jnpc, String killer) {
		DEATHS.putIfAbsent(jnpc, killer);
	}

	/**
	 * Executa as mortes: aplica a punição (JnpcDeath.punish), "renasce" o JNPC com vida e fome cheias,
	 * marca a base como posição no .dat e tira o JNPC do servidor. A ficha é apagada (onJnpcRemoved):
	 * o jogador, ao entrar, aparece na base, sem tela de morte, e lê o aviso.
	 *
	 * @param server o servidor
	 */
	private static void processDeaths(MinecraftServer server) {
		if (DEATHS.isEmpty()) {
			return;
		}
		Map<JnpcPlayer, String> requests = new LinkedHashMap<>(DEATHS);
		DEATHS.clear();
		for (Map.Entry<JnpcPlayer, String> death : requests.entrySet()) {
			JnpcPlayer jnpc = death.getKey();
			if (jnpc.isRemoved()) {
				continue; // o jogador entrou neste mesmo tick: o JNPC já saiu (sem punição; ver PROXIMOS_PASSOS)
			}
			// ORDEM IMPORTA: a base é calculada antes de mexer no jogador, e a punição vem antes da saída
			// (a saída grava o .dat com tudo já aplicado).
			HomePoint home = HomePoint.of(jnpc);
			JnpcDeath.punish(jnpc, death.getValue(), JnpcDeath.graveModLoaded());
			// Com mod de lápide, o JNPC morre de verdade aqui (depois do desgaste, antes da saída) e o mod
			// cria a lápide onde ele está. Sem mod de lápide, não faz nada.
			JnpcDeath.buryInGrave(jnpc);
			JnpcDeath.reviveLikeRespawn(jnpc);
			jnpc.markDead(home);
			remove(server, jnpc.getUUID(), Component.literal("Morreu na exploração"));
		}
	}

	/**
	 * Fase 5, etapa 5: o JNPC no mundo que passou de balance.inactivity_hours de sessão (servidor
	 * ligado, desde o logout; ver WorkPace) diz uma fala do motivo "inactivity" e vai embora de vez, pelo
	 * mesmo caminho da saída por fome. A vaga libera o primeiro da fila. Longe, quem acaba a sessão é o
	 * FarClock (fim INACTIVITY): o JNPC volta na hora prevista e esta checagem o tira do mundo.
	 *
	 * @param server o servidor
	 */
	private static void processInactivityLeaves(MinecraftServer server) {
		long now = server.overworld().getGameTime();
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			if (!(player instanceof JnpcPlayer jnpc) || jnpc.isRemoved()) {
				continue;
			}
			// remove() do Set dá true se a sessão longe já tinha acabado por inatividade (ver INACTIVITY_DUE).
			boolean farEnded = INACTIVITY_DUE.remove(jnpc.getUUID());
			if (!farEnded && WorkPace.ticksUntilInactivity(WorkPace.sessionTicks(jnpc, now)) > 0L) {
				continue;
			}
			sayToEveryone(server, jnpc, JnpcMessages.INACTIVITY);
			IStillHere.LOGGER.info("JNPC of {} is leaving the server: {} h of session without the player",
					jnpc.getPlainTextName(), IStillHereConfig.BALANCE_INACTIVITY_HOURS.get());
			remove(server, jnpc.getUUID(), Component.literal("Saiu do servidor depois de muito tempo sem o jogador"));
		}
	}

	/**
	 * Fase 5, etapa 5: enquanto houver vaga (menos JNPCs que balance.max_jnpcs), o primeiro da fila vira
	 * JNPC, com a ficha do logout, lendo o .dat como num logout normal, e vai para perto da cama (base). Quem está online (entrou de novo)
	 * só sai da fila. Chamado uma vez por segundo.
	 *
	 * @param server o servidor
	 */
	private static void processQueue(MinecraftServer server) {
		JnpcSavedData data = JnpcSavedData.get(server);
		int max = IStillHereConfig.BALANCE_MAX_JNPCS.get();
		while (data.all().size() < max) {
			Optional<JnpcRecord> first = data.firstInQueue();
			if (first.isEmpty()) {
				return;
			}
			JnpcRecord record = first.get();
			data.dequeue(record.uuid());
			if (server.getPlayerList().getPlayer(record.uuid()) != null || isLoggingIn(server, record.uuid())) {
				continue; // voltou ao servidor (o login já o tiraria da fila; aqui só por segurança)
			}
			IStillHere.LOGGER.info("A JNPC slot is free: {} leaves the JNPC queue and becomes a JNPC", record.name());
			data.put(record);
			if (!spawn(server, record)) {
				data.remove(record.uuid());
			} else if (server.getPlayerList().getPlayer(record.uuid()) instanceof JnpcPlayer jnpc) {
				// Decisão do usuário (2026-12-07): quem sai da fila nasce perto da cama, não onde deslogou.
				// O JNPC nasce primeiro no lugar do logout (o spawn lê o .dat) e logo é levado à base pelo
				// mesmo caminho do renascimento do jogo (JnpcDeath.sendHome): com cama, o jogo escolhe um
				// lugar livre encostado nela (até 1 bloco); com âncora, perto dela; sem nenhuma, o spawn do
				// mundo. O teleporte também troca de dimensão se a cama estiver em outra.
				JnpcDeath.sendHome(jnpc);
				IStillHere.LOGGER.info("JNPC of {} left the queue at its base: {} in {}", record.name(),
						jnpc.blockPosition().toShortString(), jnpc.level().dimension().identifier());
			}
			saveNow(server);
		}
	}

	/**
	 * Executa as saídas por fome: o JNPC fala no chat uma frase sorteada do motivo "starvation" dos
	 * arquivos de falas (JnpcMessages), para todos os jogadores online, e sai pelo mesmo caminho do
	 * /istillhere clear. A ficha é apagada: o JNPC não volta, e o jogador entra onde ele estava.
	 *
	 * @param server o servidor
	 */
	private static void processStarvationLeaves(MinecraftServer server) {
		if (STARVATION_LEAVES.isEmpty()) {
			return;
		}
		List<JnpcPlayer> requests = List.copyOf(STARVATION_LEAVES.values());
		STARVATION_LEAVES.clear();
		for (JnpcPlayer jnpc : requests) {
			if (jnpc.isRemoved()) {
				continue; // o jogador entrou neste mesmo tick
			}
			sayToEveryone(server, jnpc, JnpcMessages.STARVATION);
			IStillHere.LOGGER.info("JNPC of {} is leaving the server: out of food", jnpc.getPlainTextName());
			remove(server, jnpc.getUUID(), Component.literal("Saiu do servidor por falta de comida"));
		}
	}

	// ------------------------------------------------------------------
	// Bolsa cheia sem baú (Fase 3, etapa 6c): relógio e saída de vez
	// ------------------------------------------------------------------

	/**
	 * Grava na ficha o relógio da bolsa cheia (chamado pelo JnpcBrain a cada segundo nesse modo, e ao
	 * entrar e sair dele). Só muda a memória; o arquivo é gravado na próxima gravação automática.
	 *
	 * @param jnpc  o JNPC
	 * @param ticks ticks patrulhando com a bolsa cheia, ou JnpcRecord.NOT_FULL_BAG
	 */
	public static void saveFullBagTicks(JnpcPlayer jnpc, double ticks) {
		if (jnpc.keepsRecordOnLeave()) {
			return; // a ficha já foi gravada antes da saída (viagem ou "longe")
		}
		JnpcSavedData data = JnpcSavedData.get(jnpc.level().getServer());
		data.get(jnpc.getUUID()).ifPresent(record -> data.put(record.withFullBagTicks(ticks)));
	}

	/**
	 * Grava na ficha os replantios 2x2 reservados (chamado pelo JnpcBrain quando a lista muda). Só
	 * muda a memória; o arquivo é gravado na próxima gravação automática.
	 *
	 * @param jnpc    o JNPC
	 * @param pending a lista atual
	 */
	public static void savePendingReplants(JnpcPlayer jnpc, List<PendingReplant> pending) {
		if (jnpc.keepsRecordOnLeave()) {
			return; // a ficha já foi gravada antes da saída (viagem ou "longe")
		}
		JnpcSavedData data = JnpcSavedData.get(jnpc.level().getServer());
		data.get(jnpc.getUUID()).ifPresent(record -> data.put(record.withPendingReplants(pending)));
	}

	/**
	 * Grava na ficha o fim do intervalo da caça (chamado pelo JnpcBrain a cada animal caçado), para um
	 * reinício do servidor não zerar o intervalo.
	 *
	 * @param jnpc    o JNPC
	 * @param readyAt tick do jogo a partir do qual pode caçar de novo
	 */
	public static void saveHuntReadyAt(JnpcPlayer jnpc, long readyAt) {
		if (jnpc.keepsRecordOnLeave()) {
			return; // a ficha já foi gravada antes da saída (viagem ou "longe")
		}
		JnpcSavedData data = JnpcSavedData.get(jnpc.level().getServer());
		data.get(jnpc.getUUID()).ifPresent(record -> data.put(record.withHuntReadyAt(readyAt)));
	}

	/**
	 * Grava na ficha os blocos da torre que o JNPC está usando (chamado pelo PillarClimb a cada bloco
	 * posto ou tirado). Serve só para um crash: ao renascer, o JNPC desfaz a torre que ficou no mundo.
	 * Numa saída normal a torre já foi desfeita antes (JnpcConnection.handleDisconnection).
	 *
	 * @param jnpc   o JNPC
	 * @param blocks os blocos da torre (vazia = sem torre)
	 */
	public static void savePillarBlocks(JnpcPlayer jnpc, List<GlobalPos> blocks) {
		JnpcSavedData data = JnpcSavedData.get(jnpc.level().getServer());
		data.get(jnpc.getUUID()).ifPresent(record -> data.put(record.withPillarBlocks(blocks)));
	}

	/**
	 * Pede a saída de vez do JNPC por bolsa cheia sem baú. Executada no fim do tick.
	 *
	 * @param jnpc o JNPC
	 */
	public static void requestFullBagLeave(JnpcPlayer jnpc) {
		FULL_BAG_LEAVES.put(jnpc.getUUID(), jnpc);
	}

	/**
	 * Executa as saídas por bolsa cheia: o JNPC fala no chat de todos uma frase sorteada do motivo
	 * "full_bag_leave" dos arquivos de falas (decisão do usuário: como fala do JNPC, não em amarelo) e
	 * sai pelo mesmo caminho do /istillhere clear. A bolsa e os avisos ficam no
	 * arquivo do jogador e são entregues no próximo login (BagDelivery).
	 *
	 * @param server o servidor
	 */
	private static void processFullBagLeaves(MinecraftServer server) {
		if (FULL_BAG_LEAVES.isEmpty()) {
			return;
		}
		List<JnpcPlayer> requests = List.copyOf(FULL_BAG_LEAVES.values());
		FULL_BAG_LEAVES.clear();
		for (JnpcPlayer jnpc : requests) {
			if (jnpc.isRemoved()) {
				continue; // o jogador entrou neste mesmo tick
			}
			sayToEveryone(server, jnpc, JnpcMessages.FULL_BAG_LEAVE);
			IStillHere.LOGGER.info("JNPC of {} is leaving the server: expedition bag full with nowhere to store it",
					jnpc.getPlainTextName());
			remove(server, jnpc.getUUID(), Component.literal("Saiu do servidor com a bolsa cheia"));
		}
	}

	/**
	 * O JNPC "fala" no chat de todos os jogadores online uma frase sorteada de um motivo, no formato de
	 * chat de um jogador ("&lt;Alice&gt; frase"). Motivo sem frases: fica calado.
	 *
	 * @param server o servidor
	 * @param jnpc   quem fala
	 * @param key    o motivo (constante de JnpcMessages)
	 */
	private static void sayToEveryone(MinecraftServer server, JnpcPlayer jnpc, String key) {
		String message = JnpcMessages.pick(key, jnpc.getRandom(), jnpc.getPlainTextName());
		if (message != null) {
			// "false" = mensagem de chat comum (não a barra acima do inventário).
			server.getPlayerList().broadcastSystemMessage(Component.literal("<" + jnpc.getPlainTextName() + "> " + message), false);
		}
	}

	// ------------------------------------------------------------------
	// Viagem para casa (o mínimo da simulação preguiçosa)
	// ------------------------------------------------------------------

	/**
	 * Pede que o JNPC some do mundo e "viaje" até a base. Chamado pelo cérebro; a saída de verdade
	 * acontece no fim do tick ({@link #processTravelRequests}).
	 *
	 * @param jnpc o JNPC
	 */
	public static void requestTravelHome(JnpcPlayer jnpc) {
		TRAVEL_REQUESTS.put(jnpc.getUUID(), jnpc);
	}

	/**
	 * Pede uma "viagem de depósito" (Fase 4, etapa 7c; decisão do usuário): o JNPC já guardou a bolsa no
	 * Baú de Expedição longe; agora some e volta ao MESMO lugar depois do tempo de ida e volta. Usa o
	 * mesmo caminho da viagem para casa (ficha "viajando", fome de andar, risco depois de
	 * far.travel_safe_minutes), mas sem ponto de partida na ficha: no meio do caminho ele está no baú,
	 * e não pode ser encontrado (etapa 7b).
	 *
	 * @param jnpc   o JNPC
	 * @param millis duração da ida e volta, em milissegundos
	 */
	public static void requestDepositTrip(JnpcPlayer jnpc, long millis) {
		DEPOSIT_TRIP_MILLIS.put(jnpc.getUUID(), millis);
		TRAVEL_REQUESTS.put(jnpc.getUUID(), jnpc);
	}

	/**
	 * Pede a viagem de ida de uma expedição (Fase 5): o JNPC some e "viaja" pela conta até o lugar. É a
	 * mesma viagem da volta para casa (ficha "viajando", fome de andar, risco depois de
	 * far.travel_safe_minutes), com o lugar como destino. Ninguém o encontra no caminho (sem ponto de
	 * partida na ficha): a ida não tem a volta a pé da etapa 7b.
	 *
	 * @param jnpc        o JNPC
	 * @param destination o lugar da expedição
	 */
	public static void requestExpedition(JnpcPlayer jnpc, GlobalPos destination) {
		EXPEDITION_TRIPS.put(jnpc.getUUID(), destination);
		TRAVEL_REQUESTS.put(jnpc.getUUID(), jnpc);
	}

	/**
	 * Faz as viagens pedidas neste tick.
	 *
	 * <p>Ordem (importa):
	 * <ol>
	 *   <li>calcula a base e quanto tempo a viagem leva (distância dividida pela velocidade da config);</li>
	 *   <li>grava na ficha a hora da chegada ANTES de tirar o JNPC: se o servidor cair logo depois, o
	 *       reinício já sabe que ele está viajando;</li>
	 *   <li>desce da montaria (senão a montaria iria junto no .dat);</li>
	 *   <li>marca o destino no JNPC (muda a posição gravada no .dat) e o tira do mundo pelo caminho
	 *       normal de saída, que grava o .dat.</li>
	 * </ol>
	 * Etapa 7 da Fase 4: a sessão longe começa na PARTIDA (farSince = agora) e a ficha guarda a viagem
	 * (TravelInfo: de onde, quando e quanto dura). O FarClock cobra a fome de andar durante a viagem e só
	 * sorteia lutas depois de far.travel_safe_minutes.
	 *
	 * @param server servidor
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
			Long depositMillis = DEPOSIT_TRIP_MILLIS.remove(jnpc.getUUID());
			GlobalPos expedition = EXPEDITION_TRIPS.remove(jnpc.getUUID());
			if (jnpc.isRemoved() || record.isEmpty()) {
				continue; // já saiu (jogador entrou, /istillhere clear...)
			}
			if (expedition != null) {
				ServerLevel destinationLevel = server.getLevel(expedition.dimension());
				if (destinationLevel != null) {
					HomePoint destination = new HomePoint(destinationLevel, Vec3.atBottomCenterOf(expedition.pos()), jnpc.getYRot());
					double speed = IStillHereConfig.PATROL_TRAVEL_SPEED.get(); // blocos por segundo
					long millis = Math.max(MIN_TRAVEL_MILLIS, (long) (travelDistance(jnpc, destination) / speed * 1000.0));
					startTrip(server, data, jnpc, record.get(), destination, millis, false);
					continue;
				}
				// Dimensão do lugar removida (mod tirado): a expedição vira uma volta para casa comum.
			}
			if (depositMillis != null) {
				// Viagem de depósito (etapa 7c): destino = o próprio lugar; sem partida (não é encontrável).
				startTrip(server, data, jnpc, record.get(), new HomePoint(jnpc.level(), jnpc.position(), jnpc.getYRot()),
						Math.max(MIN_TRAVEL_MILLIS, depositMillis), false);
				continue;
			}
			HomePoint home = HomePoint.of(jnpc);
			// Com Mau Presságio e a base numa vila: o destino vira o ponto mais perto fora da vila
			// (DESIGN.md: "se a base fica numa vila, ele espera fora dela").
			if (jnpc.hasEffect(MobEffects.BAD_OMEN) && home.level().isVillage(home.blockPos())) {
				BlockPos outside = RaiderAvoidance.outsideVillage(home.level(), home.blockPos());
				if (outside != null) {
					home = new HomePoint(home.level(), Vec3.atBottomCenterOf(outside), home.yaw());
				}
			}
			double distance = travelDistance(jnpc, home);
			double speed = IStillHereConfig.PATROL_TRAVEL_SPEED.get(); // blocos por segundo
			long millis = Math.max(MIN_TRAVEL_MILLIS, (long) (distance / speed * 1000.0));
			startTrip(server, data, jnpc, record.get(), home, millis, true);
		}
	}

	/**
	 * Começa uma viagem: grava a ficha "viajando" e tira o JNPC do mundo (ver a ordem em
	 * {@link #processTravelRequests}).
	 *
	 * @param server    servidor
	 * @param data      a lista de fichas
	 * @param jnpc      o JNPC
	 * @param record    a ficha atual dele
	 * @param home      o destino (a base, ou o próprio lugar numa viagem de depósito)
	 * @param millis    duração, em milissegundos
	 * @param meetable  {@code true} = guarda o ponto de partida, e o JNPC pode ser encontrado no
	 *                  caminho (etapa 7b); {@code false} na viagem de depósito
	 */
	private static void startTrip(MinecraftServer server, JnpcSavedData data, JnpcPlayer jnpc, JnpcRecord record, HomePoint home,
			long millis, boolean meetable) {
		// A base também vira o "lugar" da ficha (farPos): é onde o JNPC estará ao chegar, e é ali
		// que checkArrivals e a FarSimulation procuram jogadores por perto.
		GlobalPos homePos = GlobalPos.of(home.level().dimension(), home.blockPos());
		// A sessão longe começa agora, na partida (etapa 7): a viagem gasta fome (FarClock). 50 ms = 1 tick.
		long now = System.currentTimeMillis();
		long departureTick = server.overworld().getGameTime();
		TravelInfo travel = new TravelInfo(now + millis, now,
				meetable ? Optional.of(GlobalPos.of(jnpc.level().dimension(), jnpc.blockPosition())) : Optional.empty(), millis / 50L);
		// Perigo da área (etapa 3) e rendimento possível (etapa 6): a área da tarefa fica em volta da
		// base, que pode estar descarregada agora (o JNPC está longe dela). Aí o perigo sai
		// "desconhecido" (terras desconhecidas, etapa 4) e a lista de blocos sai vazia (nada rende
		// longe nesta sessão; a próxima saída, já na base, anota de novo).
		JnpcRecord traveling = record.withTravel(travel).withFar(homePos, departureTick)
				.withDanger(DangerScanner.scan(jnpc, record.taskIndex()))
				.withWork(WorkScanner.scan(jnpc, record.taskIndex()));
		data.put(traveling.withFarEndsAt(FarClock.predictEnd(jnpc, traveling, departureTick)));
		saveNow(server);
		jnpc.stopRiding();
		jnpc.setTravelDestination(home);
		if (meetable) {
			IStillHere.LOGGER.info("JNPC of {} is traveling home ({} blocks, {} s)",
					jnpc.getPlainTextName(), (long) travelDistance(jnpc, home), millis / 1000L);
		} else if (ExpeditionPlaces.state(jnpc).filter(state -> state.phase() == dev.istillhere.data.ExpeditionState.Phase.GOING).isPresent()) {
			IStillHere.LOGGER.info("JNPC of {} is traveling to its expedition place ({} blocks, {} s)",
					jnpc.getPlainTextName(), (long) travelDistance(jnpc, home), millis / 1000L);
		} else {
			IStillHere.LOGGER.info("JNPC of {} is traveling to its expedition chest and back ({} s)", jnpc.getPlainTextName(), millis / 1000L);
		}
		// Log do radar (ActivityLog): para onde e quanto tempo.
		ActivityLog.add(jnpc.getUUID(), "trip:" + departureTick, String.format(java.util.Locale.ROOT, "viajando para %s (%d blocos, %d s)",
				meetable ? "casa" : ExpeditionPlaces.state(jnpc).filter(state -> state.phase() == dev.istillhere.data.ExpeditionState.Phase.GOING)
						.isPresent() ? "o lugar da expedição" : "o Baú de Expedição e de volta",
				(long) travelDistance(jnpc, home), millis / 1000L));
		// Texto neutro: a mesma saída serve para a volta para casa, a ida da expedição e a viagem de depósito.
		jnpc.connection.disconnect(Component.literal("Viajando"));
	}

	/**
	 * Distância da viagem: em linha reta, na horizontal. Entre dimensões, a posição do JNPC é
	 * convertida para a escala da dimensão da base (1 bloco no Nether vale 8 no Overworld, pela
	 * "coordinate_scale" de cada dimensão), como faz um portal.
	 *
	 * @param jnpc o JNPC
	 * @param home a base
	 * @return a distância em blocos da dimensão da base
	 */
	private static double travelDistance(JnpcPlayer jnpc, HomePoint home) {
		double scale = DimensionType.getTeleportationScale(jnpc.level().dimensionType(), home.level().dimensionType());
		double dx = jnpc.getX() * scale - home.position().x;
		double dz = jnpc.getZ() * scale - home.position().z;
		return Math.sqrt(dx * dx + dz * dz);
	}

	/**
	 * Confere as viagens que terminaram e faz o JNPC reaparecer na base (lendo o .dat, que já diz
	 * "na base"). Se o jogador está online ou entrando, não faz nada: o login dele encerra a viagem.
	 *
	 * <p>Fase 4: se nenhum jogador real está perto da base na chegada, o JNPC não nasce: a ficha vira
	 * "só dados" na base (a FarSimulation o traz quando alguém chegar perto).
	 *
	 * @param server servidor
	 */
	private static void checkArrivals(MinecraftServer server) {
		JnpcSavedData data = JnpcSavedData.get(server);
		long now = System.currentTimeMillis();
		for (JnpcRecord record : List.copyOf(data.all())) {
			if (!record.isTraveling() || record.arrivalAtMillis() > now) {
				continue;
			}
			if (server.getPlayerList().getPlayer(record.uuid()) != null || isLoggingIn(server, record.uuid())) {
				continue;
			}
			// A viagem acabou, mas a duração dela fica na ficha (TravelInfo.arrived): a sessão longe, que
			// começou na partida, continua, e o FarClock ainda cobra a fome da viagem.
			JnpcRecord arrived = record.withTravel(record.travel().arrived());
			Optional<GlobalPos> home = record.farPos();
			ServerLevel homeLevel = home.map(pos -> server.getLevel(pos.dimension())).orElse(null);
			if (home.isPresent() && homeLevel != null && !FarSimulation.hasRealPlayerNear(homeLevel,
					ChunkPos.containing(home.get().pos()), server.getPlayerList().getSimulationDistance())) {
				// farSince NÃO muda: a sessão continua a mesma (etapa 7).
				data.put(arrived);
				saveNow(server);
				IStillHere.LOGGER.info("JNPC of {} arrived (home or expedition place) with no real player nearby: it stays as data", record.name());
				continue;
			}
			// Ficha antiga (viagem começada antes da Fase 4, sem farPos) ou jogador perto: nasce na base.
			// A sessão da viagem (fome do caminho) é aplicada no spawn, pelo FarClock, com a ficha "arrived".
			JnpcRecord session = arrived.farPos().isPresent() ? arrived : null;
			arrived = arrived.withoutFar();
			data.put(arrived);
			if (spawn(server, arrived, session)) {
				IStillHere.LOGGER.info("JNPC of {} arrived (home or expedition place)", record.name());
			} else {
				data.remove(record.uuid());
			}
			saveNow(server);
		}
	}

	/**
	 * Remove o JNPC de um jogador (usado pelo /istillhere clear).
	 * Se o JNPC está no mundo, sai pelo caminho normal (grava o .dat); se só existe a ficha, apaga a ficha.
	 *
	 * @param server servidor
	 * @param uuid   UUID do jogador
	 * @param reason motivo (aparece no log)
	 * @return {@code true} se havia algo para remover
	 */
	public static boolean remove(MinecraftServer server, UUID uuid, Component reason) {
		ServerPlayer online = server.getPlayerList().getPlayer(uuid);
		if (online instanceof JnpcPlayer jnpc) {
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
	 * Chamado pela {@link JnpcConnection} depois que o JNPC saiu do mundo e o .dat foi gravado.
	 *
	 * <p>No desligamento, a ficha fica na lista (o JNPC volta no próximo início). Nos outros casos (jogador
	 * entrou, /istillhere clear) a ficha é apagada.
	 *
	 * @param jnpc   o JNPC que saiu
	 * @param reason motivo da saída
	 */
	static void onJnpcRemoved(JnpcPlayer jnpc, Component reason) {
		MinecraftServer server = jnpc.level().getServer();
		FarSimulation.forget(jnpc.getUUID());
		if (jnpc.isTravelingHome()) {
			// Saiu para viajar: a ficha fica (com a hora da chegada) e o JNPC volta em checkArrivals.
			IStillHere.LOGGER.info("JNPC of {} left the world to travel", jnpc.getPlainTextName());
			return;
		}
		if (jnpc.isLeavingForFar()) {
			// Virou "só dados" (Fase 4): a ficha fica (com o lugar) e o JNPC volta pela FarSimulation.
			IStillHere.LOGGER.info("JNPC of {} left the world: it is now data only", jnpc.getPlainTextName());
			ActivityLog.add(jnpc.getUUID(), "far-start", "saiu do mundo: nenhum jogador perto, agora é só dados (simulação longe)");
			return;
		}
		if (serverStopping) {
			IStillHere.LOGGER.info("JNPC of {} saved for server shutdown; it will be restored on next start", jnpc.getPlainTextName());
			return;
		}
		JnpcSavedData.get(server).remove(jnpc.getUUID());
		saveNow(server);
		RECENTLY_REMOVED.put(jnpc.getUUID(), Boolean.TRUE);
		IStillHere.LOGGER.info("JNPC of {} removed ({}); its state was saved to the player's data file",
				jnpc.getPlainTextName(), reason.getString());
	}

	// ------------------------------------------------------------------
	// Ajudantes
	// ------------------------------------------------------------------

	/**
	 * Diz se alguém com este UUID está no meio de um login (antes de entrar no mundo).
	 *
	 * <p>O login tem fases: "login" (autenticação) e "configuração" (o servidor manda dados e prepara
	 * o lugar onde o jogador vai aparecer). Nas duas, o jogador ainda não está na lista. Se o JNPC fosse
	 * criado agora, o jogador real apareceria logo depois com o mesmo UUID (duplicação).
	 *
	 * <p>Na fase de login, o perfil fica num campo privado do jogo ({@code authenticatedProfile}).
	 * O access transformer do mod (META-INF/accesstransformer.cfg) o torna público para esta leitura.
	 *
	 * @param server servidor
	 * @param uuid   UUID procurado
	 * @return {@code true} se há uma conexão logando com esse UUID
	 */
	static boolean isLoggingIn(MinecraftServer server, UUID uuid) {
		ServerConnectionListener connectionListener = server.getConnection();
		if (connectionListener == null) {
			return false;
		}
		List<Connection> connections = connectionListener.getConnections();
		// A lista é sincronizada (a rede também mexe nela): percorrer só com o "cadeado" dela.
		synchronized (connections) {
			for (Connection connection : connections) {
				PacketListener listener = connection.getPacketListener();
				GameProfile profile = null;
				if (listener instanceof ServerLoginPacketListenerImpl login) {
					profile = login.authenticatedProfile;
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
	 * Conta quantos JNPCs há numa lista de jogadores. Usado pelo PlayerListMixin para tirar os JNPCs
	 * da conta do limite de jogadores.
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

	/**
	 * Pede ao jogo para gravar já os saved data marcados como alterados (inclui a lista de JNPCs),
	 * sem esperar a gravação automática. Assim um crash logo depois não perde a ficha.
	 * Não faz nada no desligamento: o jogo grava tudo sozinho no fim.
	 *
	 * @param server servidor
	 */
	static void saveNow(MinecraftServer server) {
		if (!serverStopping) {
			server.getDataStorage().scheduleSave();
		}
	}
}
