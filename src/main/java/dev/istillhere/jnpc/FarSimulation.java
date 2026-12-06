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
 * O dono que entra com o JNPC longe recebe o mesmo cálculo (onPlayerLoggedIn).
 * TODO(fase4): etapas 3 em diante, posição e resultado das tarefas calculados.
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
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
	 * Segundos seguidos sem jogador real perto, por JNPC no mundo (UUID do dono). Só na memória: depois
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
				continue; // dimensão que não existe mais (mod removido): a ficha fica até o dono entrar
			}
			if (hasRealPlayerNear(level, ChunkPos.containing(pos.pos()), simulationDistance)) {
				comeBack(server, data, record, "a real player came near");
			} else if (record.farEndsAt() > 0L && server.overworld().getGameTime() >= record.farEndsAt()) {
				// Hora prevista do fim: volta por um instante para sair pelo caminho normal.
				IStillHere.LOGGER.info("JNPC of {} reached the predicted end of its far session; coming back to leave", record.name());
				comeBack(server, data, record, "to leave at the end of its far session");
			}
		}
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
			// voltando e saindo em ciclo. Ele volta quando alguém chegar perto ou o dono entrar.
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
	 * ele saiu. Se o dono estiver online ou no meio de um login, não faz nada: o login dele apaga a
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
	 * Evento "jogador entrou" (prioridade ALTA): o dono entrou com o JNPC longe. Aplica nele o tempo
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
					// Etapa 5: o JNPC morreu longe antes de o dono entrar. Punição no próprio dono, vida e
					// fome cheias e ele vai para a base (decisão do usuário: "renasce" na base, sem tela de
					// morte). O aviso é mostrado logo depois, pelo login da bolsa (prioridade normal).
					JnpcDeath.punish(player, JnpcDeath.killerName(result.fights().killer()));
					JnpcDeath.reviveLikeRespawn(player);
					JnpcDeath.sendHome(player);
				});
	}

	/**
	 * Esquece a contagem de um JNPC (ele saiu do mundo por outro motivo).
	 *
	 * @param uuid UUID do dono
	 */
	static void forget(UUID uuid) {
		SECONDS_ALONE.remove(uuid);
	}
}
