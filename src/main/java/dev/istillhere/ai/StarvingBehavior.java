/*
 * ARQUIVO: StarvingBehavior.java
 * PAPEL NO MOD: o que o JNPC faz quando a comida acaba ("sem comida").
 *
 * REGRAS (decididas na Fase 3):
 *  1. Patrulha em volta da base por "starvingPatrolMinutes" (config, padrão 10 min), só andando
 *     (na Fase 3 ele não colhe nem caça comida).
 *  2. Fica parado por "starvingIdleMinutes" (config, padrão 2 min).
 *  3. Sai do servidor de vez: fala no chat uma mensagem dramática sobre a fome (sorteada da lista
 *     "starvationMessages" da config) e é removido. O dono volta onde o JNPC estava.
 *
 * O TEMPO NÃO FICA AQUI: o relógio do "sem comida" fica no JnpcHunger. Este comportamento pode ser
 * recriado (ex.: o JNPC estava longe e voltou para casa antes de patrulhar); guardando o relógio
 * fora, a contagem continua de onde parou.
 *
 * CONEXÕES: criado pelo JnpcBrain quando JnpcHunger avisa "sem comida"; usa PatrolBehavior para
 * andar; pede a saída com brain.leaveForStarvation().
 */
package dev.istillhere.ai;

/**
 * Patrulha, parada e saída por fome.
 */
public class StarvingBehavior implements JnpcBehavior {

	/** A patrulha usada na primeira parte (raio padrão da config). */
	private final PatrolBehavior patrol;

	/** {@code true} depois que a saída foi pedida (para não pedir duas vezes). */
	private boolean leaving;

	/** Fase atual, atualizada a cada tick: {@code true} patrulhando, {@code false} parado. */
	private boolean isPatrolling = true;

	/**
	 * @param patrolRadius raio da patrulha em volta da base (padrão da config)
	 */
	public StarvingBehavior(int patrolRadius) {
		this.patrol = new PatrolBehavior(patrolRadius);
	}

	@Override
	public void tick(JnpcBrain brain) {
		if (this.leaving) {
			return;
		}
		double minutes = brain.hunger().starvingMinutes();
		double patrolMinutes = brain.config().starvingPatrolMinutes;
		this.isPatrolling = minutes < patrolMinutes;
		if (this.isPatrolling) {
			this.patrol.tick(brain);
			return;
		}
		brain.navigator().stop();
		if (minutes >= patrolMinutes + brain.config().starvingIdleMinutes) {
			this.leaving = true;
			brain.leaveForStarvation();
		}
	}

	@Override
	public Workload workload() {
		// Patrulhando cansa como uma tarefa leve; parado, não. A fome não cai abaixo do piso de
		// qualquer jeito (JnpcFoodData), então isso só importa para a saturação.
		return this.isPatrolling ? Workload.LIGHT : Workload.NONE;
	}

	@Override
	public String describe() {
		return this.isPatrolling ? "sem comida, patrulhando" : "sem comida, parado";
	}
}
