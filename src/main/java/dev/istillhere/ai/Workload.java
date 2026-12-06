/*
 * Workload.java: o "peso" do que o JNPC está fazendo, que decide quanta fome ele gasta por minuto.
 *
 * POR QUE EXISTE: no jogo, andar só gasta fome para quem tem cliente conectado (a conta vem do
 * pacote de movimento que o cliente manda, em ServerPlayer.checkMovementStatistics). O JNPC não tem
 * cliente, então o mod cobra um custo-base por minuto, conforme o tipo de atividade (DESIGN.md,
 * "Custo por tarefa"). Os valores ficam na config, área "hunger": work_cost e walk_cost.
 *
 * CONEXÕES: cada JnpcBehavior diz o seu peso (workload()); o JnpcBrain junta com o combate; o
 * JnpcHunger lê e cobra a fome.
 */
package dev.istillhere.ai;

/**
 * Quanto uma atividade cansa o JNPC.
 */
public enum Workload {
	/** Parado: sem custo-base (só os gastos normais do jogo, como regenerar vida). */
	NONE,
	/** Leve: patrulhar, seguir, voltar para casa, fugir (só andando). Padrão: 1 ponto de fome a cada 4 min. */
	LIGHT,
	/**
	 * Leve reduzido: andando em volta da base esperando o intervalo da caça consciente (tarefa
	 * "caçar"; decisão do usuário no fechamento da Fase 3). Padrão: 1 ponto de fome a cada 8 min
	 * (hunger.hunt_wait_cost).
	 */
	HUNT_WAIT,
	/** Pesado: minerar, coletar, lutar, colher e caçar. Padrão: 1 ponto de fome a cada 1,5 min. */
	WORK
}
