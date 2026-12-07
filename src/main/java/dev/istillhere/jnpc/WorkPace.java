/*
 * WorkPace.java: o ritmo de trabalho do JNPC (Fase 5, etapa 4, anti-farm).
 *
 * DUAS REGRAS (decisões do usuário para a Fase 5):
 *  1. EFICIÊNCIA DE 70% (balance.efficiency): o JNPC quebra blocos a 70% da velocidade de um jogador
 *     com a mesma ferramenta. A ferramenta (nível, Eficiência, Pressa) continua contando; só o
 *     resultado é multiplicado. Ao vivo, o BlockBreaker avança a rachadura mais devagar; longe, o
 *     FarWork cobra mais tempo por bloco. Soma com o freio longe (far.work_time_multiplier).
 *  2. RENDIMENTO DECRESCENTE (balance.fatigue_*): a cada 3 h de JNPC funcionando, cada bloco ou animal
 *     leva 15% mais tempo, até um piso (balance.min_performance). Vale para quebrar blocos e para o
 *     intervalo entre animais caçados, ao vivo e longe.
 *
 * O RELÓGIO: "JNPC funcionando" = tempo de jogo da Overworld desde que a sessão começou. Esse relógio
 * só anda com o servidor ligado (como o relógio da Fase 4), então o tempo com o servidor desligado não
 * conta. O começo da sessão fica no attachment WORK_SESSION_START (no .dat do jogador): marcado quando
 * o JNPC nasce depois do logout, mantido nas idas para longe e nos reinícios, apagado no login do jogador.
 *
 * A CONTA (exemplo com os padrões):
 *     degraus = parte inteira de (horas de sessão / 3)
 *     multiplicador do cansaço = mínimo(1 + 0,15 x degraus, 1 / 0,4)
 *     tempo por bloco = tempo do jogador / 0,7 x multiplicador do cansaço
 * Com 7 h de sessão: 2 degraus → 1,3; o bloco leva 1,3 / 0,7 = 1,86x o tempo de um jogador.
 *
 * INATIVIDADE (etapa 5): a mesma sessão decide quando o JNPC vai embora de vez (balance.inactivity_hours,
 * padrão 24 h): ao vivo pelo JnpcManager, longe pelo FarClock (fim INACTIVITY). O tempo na fila não
 * conta, porque a sessão só começa quando o JNPC nasce.
 *
 * CONEXÕES: JnpcManager marca e apaga o começo da sessão; BlockBreaker (ao vivo), JnpcBrain (intervalo
 * da caça ao vivo) e FarWork (longe) pedem os multiplicadores; o /istillhere list mostra o ritmo.
 */
package dev.istillhere.jnpc;

import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.ModAttachments;
import net.minecraft.server.level.ServerPlayer;

/**
 * Contas do ritmo de trabalho (só métodos estáticos).
 */
public final class WorkPace {

	/** Ticks de jogo por hora (20 por segundo x 3600). */
	private static final double TICKS_PER_HOUR = 20.0 * 3600.0;

	/** Só métodos estáticos: ninguém cria um WorkPace. */
	private WorkPace() {
	}

	/**
	 * Marca o começo da sessão, se ainda não há um (o JNPC acabou de nascer depois do logout). Chamado
	 * pelo JnpcManager ao criar o JNPC; numa volta do "longe" ou depois de um reinício o começo já
	 * existe e fica.
	 *
	 * @param jnpc o JNPC
	 * @param now  o relógio do mundo agora (Overworld)
	 */
	public static void startSessionIfNew(ServerPlayer jnpc, long now) {
		if (jnpc.getData(ModAttachments.WORK_SESSION_START.get()) == 0L) {
			// ARMADILHA: 0 quer dizer "sem sessão"; num mundo recém-criado o relógio pode valer 0.
			jnpc.setData(ModAttachments.WORK_SESSION_START.get(), Math.max(1L, now));
		}
	}

	/**
	 * Apaga o começo da sessão (o jogador entrou: a próxima saída começa uma sessão nova).
	 *
	 * @param player o jogador
	 */
	public static void endSession(ServerPlayer player) {
		player.removeData(ModAttachments.WORK_SESSION_START.get());
	}

	/**
	 * Ticks de JNPC funcionando até um instante.
	 *
	 * @param player quem tem a sessão (o JNPC ou, no login, o jogador)
	 * @param at     o instante, no relógio do mundo
	 * @return os ticks (0 sem sessão)
	 */
	public static long sessionTicks(ServerPlayer player, long at) {
		long start = player.getData(ModAttachments.WORK_SESSION_START.get());
		return start == 0L ? 0L : Math.max(0L, at - start);
	}

	/**
	 * O multiplicador do cansaço (rendimento decrescente) depois de tantos ticks de sessão.
	 *
	 * @param sessionTicks ticks de JNPC funcionando
	 * @return 1 no começo; cresce a cada degrau, até 1 / balance.min_performance
	 */
	public static double fatigueMultiplier(long sessionTicks) {
		double stepTicks = IStillHereConfig.BALANCE_FATIGUE_STEP_HOURS.get() * TICKS_PER_HOUR;
		long steps = (long) Math.floor(sessionTicks / stepTicks);
		double multiplier = 1.0 + IStillHereConfig.BALANCE_FATIGUE_PER_STEP.get() * steps;
		return Math.min(multiplier, 1.0 / IStillHereConfig.BALANCE_MIN_PERFORMANCE.get());
	}

	/**
	 * Multiplicador do TEMPO para quebrar um bloco: eficiência de 70% e cansaço juntos.
	 *
	 * @param sessionTicks ticks de JNPC funcionando
	 * @return o multiplicador (1,43 no começo da sessão, com os padrões)
	 */
	public static double blockTimeMultiplier(long sessionTicks) {
		return fatigueMultiplier(sessionTicks) / IStillHereConfig.BALANCE_EFFICIENCY.get();
	}

	/**
	 * Quantos ticks de sessão o JNPC ainda tem antes de ir embora por inatividade (Fase 5, etapa 5:
	 * balance.inactivity_hours, padrão 24 h de servidor ligado).
	 *
	 * @param sessionTicks ticks de JNPC funcionando
	 * @return os ticks que faltam (0 = já passou), ou {@link Long#MAX_VALUE} com a regra desligada
	 */
	public static long ticksUntilInactivity(long sessionTicks) {
		double hours = IStillHereConfig.BALANCE_INACTIVITY_HOURS.get();
		if (hours <= 0.0) {
			return Long.MAX_VALUE;
		}
		return Math.max(0L, (long) (hours * TICKS_PER_HOUR) - sessionTicks);
	}

	/**
	 * Ritmo atual em porcentagem de um jogador, para o /istillhere list (ex.: 70 no começo da sessão).
	 *
	 * @param player o JNPC
	 * @param now    o relógio do mundo agora
	 * @return a porcentagem, arredondada
	 */
	public static int percentOfPlayer(ServerPlayer player, long now) {
		return (int) Math.round(100.0 / blockTimeMultiplier(sessionTicks(player, now)));
	}
}
