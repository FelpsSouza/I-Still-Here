/*
 * FarSimulation.java: a fronteira perto/longe da simulação preguiçosa (Fase 4, etapa 1).
 *
 * SIMULAÇÃO PREGUIÇOSA: perto de um jogador real, o JNPC é um jogador falso de verdade no mundo, com
 * IA. Longe de todos, ele sai do mundo e vira "só dados" na ficha (JnpcRecord.farPos); quando um
 * jogador real chega perto, ele volta ao mundo. Assim um JNPC sozinho não mantém chunks carregados.
 *
 * POR QUE TIRAR DO MUNDO (conferido nos fontes da 26.1.2): todo jogador no mundo, o JNPC também,
 * ganha do jogo um ticket de carregamento (distância de visão do servidor) e um de simulação
 * (distância de simulação do servidor) em DistanceManager.addPlayer. TICKET: um "pedido" que mantém
 * um chunk carregado (e, no de simulação, com mobs e blocos rodando). Enquanto o JNPC estiver no
 * mundo, esses tickets existem; quando ele sai pelo caminho normal de saída, o jogo os apaga e a área
 * descarrega sozinha.
 *
 * QUEM CONTA COMO "PERTO": um jogador real (não JNPC, não espectador), na mesma dimensão, cujo chunk
 * está a até a distância de simulação do servidor do chunk do JNPC, medida em "distância de
 * tabuleiro" (o maior entre a diferença em X e em Z, em chunks). É a mesma conta do jogo: o ticket de
 * simulação se espalha para os 8 vizinhos de cada chunk (ChunkTracker), e o chunk tem os mobs rodando
 * até essa distância do jogador. Não dá para perguntar ao jogo "este chunk está ativo?", porque o
 * próprio JNPC deixa o chunk dele ativo; por isso a conta é feita à mão, só com jogadores reais.
 *
 * TEMPO PASSADO LONGE (etapa 2): o JNPC volta onde saiu, com a fome calculada pelo FarClock (comida
 * comida, vida, relógios do "sem comida" e da bolsa cheia). Ao sair do mundo, o FarClock também
 * PREVÊ quando a sessão acabaria (fome ou bolsa cheia); nessa hora o JNPC é trazido de volta por um
 * instante, mesmo sem ninguém perto, só para sair pelo caminho normal (frase no chat e saída de vez).
 * O jogador que entra com o JNPC longe recebe o mesmo cálculo (onPlayerLoggedIn).
 * Perigo, lutas e rendimento da tarefa longe: ver FarClock, FarCombat e FarWork (etapas 3 a 6).
 *
 * VIAGEM PARA CASA (etapa 7b): durante a viagem, o JNPC "está" num ponto da linha reta da partida até
 * a base, que anda na velocidade da viagem (travelPoint). Um jogador real a até
 * patrol.nearby_player_distance blocos desse ponto faz o JNPC reaparecer ali, no chão seguro mais
 * perto, e terminar o caminho a pé (ReturnHomeBehavior). Entre dimensões, ele só aparece na base.
 *
 * CONEXÕES: chamada pelo JnpcManager.onServerTick (a cada 1 s); usa JnpcManager.spawn para trazer o
 * JNPC de volta e a conexão falsa (JnpcConnection) para tirá-lo do mundo. Config: área "far".
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.DangerProfile;
import dev.istillhere.data.WorkProfile;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.data.TravelInfo;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Decide quando o JNPC vira "só dados" e quando volta ao mundo. Classe só com métodos estáticos.
 *
 * <p>Tudo roda na thread principal do servidor, no fim do tick (fora do tick das entidades): tirar ou
 * pôr um jogador no mundo no meio do tick dele seria arriscado (o mundo está percorrendo a lista).
 */
public final class FarSimulation {

	/** De quantos em quantos ticks conferir a fronteira (20 = 1 s). */
	static final int CHECK_INTERVAL_TICKS = 20;

	/**
	 * Segundos seguidos sem jogador real perto, por JNPC no mundo (UUID do jogador). Só na memória: depois
	 * de um reinício a contagem recomeça, o que só atrasa a saída em alguns segundos.
	 */
	private static final Map<UUID, Integer> SECONDS_ALONE = new HashMap<>();

	/** Só métodos estáticos: ninguém cria uma FarSimulation. */
	private FarSimulation() {
	}

	/** Zera a memória (servidor ligando; ver JnpcManager.onServerStarting). */
	static void reset() {
		SECONDS_ALONE.clear();
	}

	/**
	 * Confere a fronteira perto/longe de todos os JNPCs. Chamado pelo JnpcManager a cada
	 * {@link #CHECK_INTERVAL_TICKS} ticks.
	 *
	 * <p>Ordem: primeiro os JNPCs no mundo (quem ficou sozinho sai), depois as fichas "longe" (quem
	 * tem jogador perto volta). Um JNPC que acabou de sair neste tick não volta no mesmo tick, porque
	 * a saída só termina depois (a conexão falsa agenda a saída), e a ficha dele só vira "longe" agora.
	 *
	 * @param server o servidor
	 */
	static void tick(MinecraftServer server) {
		JnpcSavedData data = JnpcSavedData.get(server);
		int simulationDistance = server.getPlayerList().getSimulationDistance();
		int vanishDelay = IStillHereConfig.FAR_VANISH_DELAY.get();

		// 1. JNPCs no mundo. Cópia da lista: a saída mexe na lista de jogadores.
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			if (!(player instanceof JnpcPlayer jnpc) || jnpc.isRemoved() || jnpc.keepsRecordOnLeave()) {
				continue;
			}
			JnpcRecord record = data.get(jnpc.getUUID()).orElse(null);
			if (record == null || record.isTraveling()) {
				continue; // sem ficha (não deveria acontecer) ou já saindo para viajar
			}
			if (hasRealPlayerNear(jnpc.level(), jnpc.chunkPosition(), simulationDistance)) {
				SECONDS_ALONE.remove(jnpc.getUUID());
				continue;
			}
			int alone = SECONDS_ALONE.merge(jnpc.getUUID(), 1, Integer::sum);
			if (alone >= vanishDelay) {
				SECONDS_ALONE.remove(jnpc.getUUID());
				goFar(server, data, jnpc, record);
			}
		}

		// 2. Fichas "longe": volta quem tem jogador real perto.
		for (JnpcRecord record : List.copyOf(data.all())) {
			if (!record.isFar()) {
				continue;
			}
			GlobalPos pos = record.farPos().orElseThrow();
			ServerLevel level = server.getLevel(pos.dimension());
			if (level == null) {
				continue; // dimensão que não existe mais (mod removido): a ficha fica até o jogador entrar
			}
			if (hasRealPlayerNear(level, ChunkPos.containing(pos.pos()), simulationDistance)) {
				comeBack(server, data, record, "a real player came near");
			} else if (record.farEndsAt() > 0L && server.overworld().getGameTime() >= record.farEndsAt()) {
				// Hora prevista do fim: volta por um instante para sair pelo caminho normal.
				IStillHere.LOGGER.info("JNPC of {} reached the predicted end of its far session; coming back to leave", record.name());
				comeBack(server, data, record, "to leave at the end of its far session");
			}
		}

		// 3. Viagens para casa (etapa 7b): um jogador real perto do ponto onde o JNPC estaria no caminho
		// faz ele reaparecer ali e terminar a viagem a pé.
		long nowMillis = System.currentTimeMillis();
		double nearby = IStillHereConfig.PATROL_NEARBY_PLAYER_DISTANCE.get();
		for (JnpcRecord record : List.copyOf(data.all())) {
			if (!record.isTraveling()) {
				continue;
			}
			ServerLevel level = server.getLevel(record.farPos().map(GlobalPos::dimension).orElse(null));
			Vec3 point = level == null ? null : travelPoint(record, nowMillis);
			// Primeiro um teste barato, só na horizontal; o teste de verdade (em 3D, do chão achado) fica
			// no meetOnTheWay.
			if (point != null && hasRealPlayerWithin(level, point, nearby, true)) {
				meetOnTheWay(server, data, record, level, point, nearby);
			}
		}
	}

	/**
	 * Onde o JNPC estaria agora no caminho da viagem para casa (etapa 7b): numa linha reta da partida
	 * até a base, andando na velocidade da viagem. Como a duração foi calculada com essa mesma
	 * velocidade, a fração do tempo passado é a fração do caminho feito.
	 *
	 * @param record    a ficha de uma viagem em curso
	 * @param nowMillis agora (relógio do computador, o mesmo da hora da chegada)
	 * @return o ponto (a altura também vai em linha reta, só como palpite para achar o chão), ou
	 *         {@code null} se a viagem é entre dimensões (aí ele só aparece na base) ou a ficha é antiga
	 *         (sem o lugar da partida)
	 */
	static @Nullable Vec3 travelPoint(JnpcRecord record, long nowMillis) {
		TravelInfo travel = record.travel();
		GlobalPos home = record.farPos().orElse(null);
		GlobalPos from = travel.from().orElse(null);
		if (home == null || from == null || travel.departedAtMillis() <= 0L || !from.dimension().equals(home.dimension())) {
			return null;
		}
		long total = travel.arrivalAtMillis() - travel.departedAtMillis();
		double done = total <= 0L ? 1.0 : Math.clamp((nowMillis - travel.departedAtMillis()) / (double) total, 0.0, 1.0);
		Vec3 start = Vec3.atBottomCenterOf(from.pos());
		Vec3 end = Vec3.atBottomCenterOf(home.pos());
		// lerp = "interpolação linear": o ponto a uma fração do caminho entre start e end.
		return start.lerp(end, done);
	}

	/**
	 * Diz se há um jogador real (não JNPC, não espectador) a até {@code distance} blocos de um ponto.
	 *
	 * <p>POR QUE ESTA RÉGUA E NÃO A DA SIMULAÇÃO: a viagem começa quando nenhum jogador real está a até
	 * patrol.nearby_player_distance blocos (ReturnHomeBehavior, com JnpcBrain.nearestRealPlayer, em 3D).
	 * Se a volta usasse outra régua (a maior, da simulação, ou só a horizontal), o JNPC reapareceria e
	 * sumiria de novo a cada segundo, num vaivém (visto no teste: jogador 40 blocos acima, num morro).
	 *
	 * @param level          a dimensão
	 * @param point          o ponto
	 * @param distance       a distância em blocos
	 * @param horizontalOnly {@code true} = ignora a altura (pré-teste, quando a altura é só um palpite)
	 * @return {@code true} se há alguém perto
	 */
	private static boolean hasRealPlayerWithin(ServerLevel level, Vec3 point, double distance, boolean horizontalOnly) {
		for (ServerPlayer player : level.players()) {
			if (player instanceof JnpcPlayer || player.isSpectator()) {
				continue;
			}
			double dx = player.getX() - point.x;
			double dy = horizontalOnly ? 0.0 : player.getY() - point.y;
			double dz = player.getZ() - point.z;
			if (dx * dx + dy * dy + dz * dz <= distance * distance) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Folga (blocos) entre a distância que faz o JNPC reaparecer no caminho e a que o faz sumir de novo
	 * (patrol.nearby_player_distance). Sem folga, um jogador parado bem no limite poderia fazer o JNPC
	 * aparecer e sumir em sequência.
	 */
	private static final double MEET_MARGIN = 4.0;

	/**
	 * Faz o JNPC reaparecer no meio da viagem para casa (etapa 7b) e terminar o caminho a pé, visível.
	 *
	 * <p>ORDEM IMPORTA: acha o chão ANTES de mexer na ficha (sem chão seguro, a viagem segue como
	 * estava); depois a ficha volta a "no mundo" e o spawn aplica a sessão (a fome do caminho feito até
	 * aqui, pelo FarClock) e põe o JNPC no chão achado, em vez da base que o .dat diz.
	 *
	 * @param server o servidor
	 * @param data   a lista de fichas
	 * @param record a ficha da viagem
	 * @param level  a dimensão da viagem
	 * @param point  onde ele estaria agora no caminho
	 * @param nearby patrol.nearby_player_distance (a régua do "tem alguém perto")
	 */
	private static void meetOnTheWay(MinecraftServer server, JnpcSavedData data, JnpcRecord record, ServerLevel level, Vec3 point,
			double nearby) {
		if (server.getPlayerList().getPlayer(record.uuid()) != null || JnpcManager.isLoggingIn(server, record.uuid())) {
			return;
		}
		BlockPos ground = safeGround(level, BlockPos.containing(point));
		if (ground == null) {
			return; // nenhum chão seguro em volta: continua viajando (tenta de novo no próximo segundo)
		}
		// O teste de verdade: em 3D, do chão achado, com a folga (o jogador pode estar num morro ou numa
		// caverna, longe na altura).
		if (!hasRealPlayerWithin(level, Vec3.atBottomCenterOf(ground), nearby - MEET_MARGIN, false)) {
			return;
		}
		JnpcRecord back = record.withoutFar();
		data.put(back);
		if (JnpcManager.spawn(server, back, record, Vec3.atBottomCenterOf(ground))) {
			if (server.getPlayerList().getPlayer(record.uuid()) instanceof JnpcPlayer jnpc && jnpc.brain() != null) {
				// Termina a viagem a pé: anda para a base e não some por prazo enquanto houver alguém perto.
				jnpc.brain().goHomeOnFoot(record.taskIndex());
			}
			IStillHere.LOGGER.info("JNPC of {} was met on its way home: it reappears at {} and walks the rest",
					record.name(), ground.toShortString());
		} else {
			data.remove(record.uuid());
		}
		JnpcManager.saveNow(server);
	}

	/** Até quantos blocos (na horizontal) do ponto da viagem procurar chão seguro. */
	private static final int SAFE_GROUND_RADIUS = 8;

	/** Numa dimensão com teto (Nether), até quantos blocos acima e abaixo da altura-palpite procurar. */
	private static final int SAFE_GROUND_VERTICAL = 24;

	/**
	 * Procura o chão seguro mais perto de um ponto, em anéis cada vez maiores (só em chunks já
	 * carregados: um jogador real está perto, então os chunks em volta estão).
	 *
	 * <p>Sem teto (mundo normal): o chão de cada coluna é o do heightmap (o bloco mais alto onde se pode
	 * ficar de pé, ignorando folhas). Com teto (Nether): o heightmap daria o teto de bedrock, então a
	 * busca sobe e desce em volta da altura-palpite.
	 *
	 * @param level  a dimensão
	 * @param center o ponto (a altura é só um palpite)
	 * @return os pés do JNPC no chão achado, ou {@code null}
	 */
	private static @Nullable BlockPos safeGround(ServerLevel level, BlockPos center) {
		boolean ceiling = level.dimensionType().hasCeiling();
		for (int r = 0; r <= SAFE_GROUND_RADIUS; r++) {
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
						continue; // só a borda do anel (o miolo já foi visto)
					}
					int x = center.getX() + dx;
					int z = center.getZ() + dz;
					if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
						continue; // chunk não carregado: não carrega aqui
					}
					if (!ceiling) {
						BlockPos feet = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
						if (isSafeFeet(level, feet)) {
							return feet;
						}
						continue;
					}
					for (int dy = 0; dy <= SAFE_GROUND_VERTICAL; dy++) {
						BlockPos down = new BlockPos(x, center.getY() - dy, z);
						if (isSafeFeet(level, down)) {
							return down;
						}
						BlockPos up = new BlockPos(x, center.getY() + dy, z);
						if (dy > 0 && isSafeFeet(level, up)) {
							return up;
						}
					}
				}
			}
		}
		return null;
	}

	/**
	 * Chão para o JNPC nascer no lugar de uma expedição (Fase 5): o próprio ponto, se for seguro (o lugar
	 * que o jogador pisou costuma ser); senão o chão seguro mais perto (o das terras desconhecidas foi
	 * sorteado sem conhecer o terreno). Sem chão achado, fica o ponto (o mesmo que antes).
	 *
	 * <p>Chamado pelo JnpcManager.spawn, depois de o chunk do ponto ser carregado.
	 *
	 * @param level    a dimensão
	 * @param position o ponto gravado no .dat
	 * @return onde nascer
	 */
	static Vec3 groundForExpedition(ServerLevel level, Vec3 position) {
		BlockPos feet = BlockPos.containing(position);
		if (isSafeFeet(level, feet)) {
			return position;
		}
		BlockPos ground = safeGround(level, feet);
		return ground == null ? position : Vec3.atBottomCenterOf(ground);
	}

	/**
	 * Diz se dá para ficar de pé com os pés neste bloco: chão firme embaixo, pés e cabeça sem colisão e
	 * sem líquido. Limitação: não olha blocos que machucam por cima (ex.: bloco de magma).
	 *
	 * @param level a dimensão
	 * @param feet  o bloco dos pés
	 * @return {@code true} se é seguro
	 */
	private static boolean isSafeFeet(ServerLevel level, BlockPos feet) {
		BlockPos below = feet.below();
		BlockPos head = feet.above();
		if (!level.isInsideBuildHeight(below.getY()) || !level.isInsideBuildHeight(head.getY())) {
			return false;
		}
		return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
				&& level.getBlockState(feet).getCollisionShape(level, feet).isEmpty() && level.getFluidState(feet).isEmpty()
				&& level.getBlockState(head).getCollisionShape(level, head).isEmpty() && level.getFluidState(head).isEmpty();
	}

	/**
	 * Tira o JNPC do mundo e o deixa como "só dados", onde ele está.
	 *
	 * <p>ORDEM IMPORTA:
	 * <ol>
	 *   <li>grava a ficha como "longe" ANTES de sair: se o servidor cair logo depois, o reinício já sabe
	 *       que ele é só dados e onde está;</li>
	 *   <li>marca o JNPC (o JnpcManager mantém a ficha quando ele sair);</li>
	 *   <li>sai pelo caminho normal: a torre de blocos é desfeita, o .dat é gravado com a posição de
	 *       verdade e os tickets de chunk dele somem. A montaria vai junto, como num logout normal
	 *       (o .dat guarda o "veículo" e ele volta com o JNPC).</li>
	 * </ol>
	 * Ninguém vê a saída: não há jogador real perto, e a mensagem de saída já é escondida por mixin.
	 *
	 * @param server o servidor
	 * @param data   a lista de fichas
	 * @param jnpc   o JNPC
	 * @param record a ficha atual dele
	 */
	private static void goFar(MinecraftServer server, JnpcSavedData data, JnpcPlayer jnpc, JnpcRecord record) {
		GlobalPos pos = GlobalPos.of(jnpc.level().dimension(), jnpc.blockPosition());
		long now = server.overworld().getGameTime();
		// Perigo da área (etapa 3): olhado agora, enquanto os chunks em volta do JNPC estão carregados.
		DangerProfile danger = DangerScanner.scan(jnpc, record.taskIndex());
		IStillHere.LOGGER.info("Danger around the JNPC of {}: {}", jnpc.getPlainTextName(), danger.summary());
		// Rendimento possível da tarefa (etapa 6): os blocos-alvo da área, anotados pelo mesmo motivo.
		WorkProfile work = WorkScanner.scan(jnpc, record.taskIndex());
		IStillHere.LOGGER.info("Far work of the JNPC of {}: {}", jnpc.getPlainTextName(), work.summary());
		JnpcRecord far = record.withFar(pos, now).withDanger(danger).withWork(work);
		long endsAt = FarClock.predictEnd(jnpc, far, now);
		if (endsAt > 0L && endsAt <= now) {
			// O fim já passou e o JNPC não saiu (não deveria acontecer): sem previsão, para ele não ficar
			// voltando e saindo em ciclo. Ele volta quando alguém chegar perto ou o jogador entrar.
			IStillHere.LOGGER.warn("JNPC of {}: its far session should already have ended; no end predicted", jnpc.getPlainTextName());
			endsAt = 0L;
		}
		data.put(far.withFarEndsAt(endsAt));
		JnpcManager.saveNow(server);
		jnpc.markLeavingForFar();
		IStillHere.LOGGER.info("JNPC of {} has no real player nearby: leaving the world as data at {} in {} ({})",
				jnpc.getPlainTextName(), pos.pos().toShortString(), pos.dimension().identifier(),
				endsAt > 0L ? "predicted end in " + (endsAt - now) / 1200L + " min" : "no end predicted");
		jnpc.connection.disconnect(Component.literal("Longe dos jogadores"));
	}

	/**
	 * Traz o JNPC de volta ao mundo (um jogador real chegou perto). Nasce lendo o .dat, que diz onde
	 * ele saiu. Se o jogador estiver online ou no meio de um login, não faz nada: o login dele apaga a
	 * ficha (JnpcManager.onPlayerLoggedIn).
	 *
	 * @param server o servidor
	 * @param data   a lista de fichas
	 * @param record a ficha "longe"
	 * @param why    motivo da volta, para o log
	 */
	private static void comeBack(MinecraftServer server, JnpcSavedData data, JnpcRecord record, String why) {
		if (server.getPlayerList().getPlayer(record.uuid()) != null || JnpcManager.isLoggingIn(server, record.uuid())) {
			return;
		}
		// O tempo passado longe é aplicado dentro do spawn (FarClock.catchUp), com a ficha da sessão.
		JnpcRecord back = record.withoutFar();
		data.put(back);
		if (JnpcManager.spawn(server, back, record)) {
			IStillHere.LOGGER.info("JNPC of {} is back in the world: {}", record.name(), why);
		} else {
			data.remove(record.uuid());
		}
		JnpcManager.saveNow(server);
	}

	/**
	 * Diz se há um jogador real perto de um chunk, na régua da simulação do servidor.
	 *
	 * @param level              a dimensão do chunk
	 * @param chunk              o chunk
	 * @param simulationDistance distância de simulação do servidor (em chunks)
	 * @return {@code true} se algum jogador real (não JNPC, não espectador) da mesma dimensão está a até
	 *         essa distância de tabuleiro
	 */
	static boolean hasRealPlayerNear(ServerLevel level, ChunkPos chunk, int simulationDistance) {
		for (ServerPlayer player : level.players()) {
			// Espectador não conta, como nos outros "há alguém perto?" do mod (nearestRealPlayer).
			if (player instanceof JnpcPlayer || player.isSpectator()) {
				continue;
			}
			if (player.chunkPosition().getChessboardDistance(chunk) <= simulationDistance) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Evento "jogador entrou" (prioridade ALTA): o jogador entrou com o JNPC longe. Aplica nele o tempo
	 * passado longe (FarClock), como teria acontecido com o JNPC: a comida comida sai do inventário,
	 * fome e vida chegam calculadas. A ficha é apagada depois, pelo JnpcManager.onPlayerLoggedIn.
	 *
	 * <p>ORDEM IMPORTA (por isso a prioridade alta): roda ANTES da entrega da bolsa de expedição
	 * (BagDelivery), senão a conta poderia "comer" comida que veio da bolsa e que o JNPC nunca teve no
	 * inventário durante a sessão.
	 *
	 * @param event evento de login do NeoForge
	 */
	public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof JnpcPlayer) {
			return;
		}
		MinecraftServer server = player.level().getServer();
		JnpcSavedData.get(server).get(player.getUUID())
				// Longe OU viajando para casa (etapa 7: a viagem também gasta fome; a ficha de uma viagem
				// tem farPos, a base, e a sessão começou na partida).
				.filter(record -> record.farPos().isPresent())
				.flatMap(record -> FarClock.catchUp(player, record, server.overworld().getGameTime()))
				.filter(result -> result.end() == FarClock.End.DEATH)
				.ifPresent(result -> {
					// Etapa 5: o JNPC morreu longe antes de o jogador entrar. Punição no próprio jogador, vida e
					// fome cheias e ele vai para a base (decisão do usuário: "renasce" na base, sem tela de
					// morte). O aviso é mostrado logo depois, pelo login da bolsa (prioridade normal).
					// LÁPIDE: este caminho é raro (normalmente o JNPC volta ao mundo na hora prevista da morte e
					// morre lá, com lápide, pelo JnpcManager.processDeaths). Aqui quem está no servidor é o
					// jogador real, que não pode morrer sem ver a tela de morte; por isso vale a regra "guarda os
					// itens" (desgaste e metade do XP da bolsa), sem lápide. Ver PROXIMOS_PASSOS.md.
					JnpcDeath.punish(player, JnpcDeath.killerName(result.fights().killer()));
					JnpcDeath.reviveLikeRespawn(player);
					JnpcDeath.sendHome(player);
				});
		// Expedição em curso (Fase 5): ela acaba e o jogador vai para a base (o .dat dele diz "no lugar da
		// expedição"). Depois do cálculo acima, que já aplicou o tempo longe.
		ExpeditionPlaces.onOwnerLogin(player);
	}

	/**
	 * Esquece a contagem de um JNPC (ele saiu do mundo por outro motivo).
	 *
	 * @param uuid UUID do jogador
	 */
	static void forget(UUID uuid) {
		SECONDS_ALONE.remove(uuid);
	}
}
