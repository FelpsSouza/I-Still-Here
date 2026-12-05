/*
 * ARQUIVO: Workload.java
 * PAPEL NO MOD: o "peso" de um comportamento do JNPC, que decide quanta fome ele gasta por minuto.
 *
 * Por que existe: no jogo, andar só gasta fome para quem tem cliente conectado (o cálculo vem do
 * pacote de movimento do cliente). O JNPC não tem cliente, então o mod cobra um custo-base por
 * minuto, conforme o tipo de tarefa (decidido na Fase 3). Os valores ficam na config:
 * "workMinutesPerHungerPoint" e "lightMinutesPerHungerPoint".
 *
 * CONEXÕES: cada JnpcBehavior diz o seu peso (workload()); JnpcHunger lê e cobra a fome.
 */
package dev.istillhere.ai;

/**
 * Quanto um comportamento cansa o JNPC.
 */
public enum Workload {
	/** Parado: sem custo-base (só os gastos normais do jogo, como regenerar vida). */
	NONE,
	/** Leve: patrulhar, seguir, voltar para casa. Padrão: 1 ponto de fome a cada 4 min. */
	LIGHT,
	/** Pesado: minerar e coletar (Fase 3, etapa 4). Padrão: 1 ponto de fome a cada 1,5 min. */
	WORK
}
