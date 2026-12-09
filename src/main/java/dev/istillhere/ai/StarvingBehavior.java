/*
 * StarvingBehavior.java: o que o JNPC faz quando a comida acaba ("sem comida").
 *
 * REGRAS (DESIGN.md, "Fome e limite de tempo", opções A e B):
 *  1. patrulha em volta da base por hunger.starving_patrol_time (padrão 10 min);
 *  2. fica parado por hunger.starving_idle_time (padrão 2 min);
 *  3. sai do servidor de vez: fala no chat uma frase dramática sobre a fome (sorteada do motivo
 *     "starvation" dos arquivos de falas, JnpcMessages) e é removido. O jogador volta onde o JNPC estava.
 *
 * A patrulha usa o raio e o modo da patrulha que o JNPC estava fazendo; se ele fazia outra coisa
 * (seguir, por exemplo), usa o raio e o modo padrão da config. Na patrulha ativa, a partir da etapa
 * 6, ele ainda busca comida para o jogador (colher, caçar), mas isso NÃO prolonga o tempo offline.
 *
 * O TEMPO NÃO FICA AQUI: o relógio do "sem comida" fica no JnpcHunger (e na ficha do JNPC). Este
 * comportamento pode ser recriado (ex.: o JNPC estava longe, voltou para casa e só então patrulha);
 * guardando o relógio fora, a contagem continua de onde parou.
 *
 * CONEXÕES: criado pelo JnpcBrain quando o JnpcHunger avisa "sem comida"; usa PatrolBehavior para
 * andar; pede a saída com brain.leaveForStarvation().
 */
package dev.istillhere.ai;

import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.task.JnpcTask;
import org.jetbrains.annotations.Nullable;

/**
 * Patrulha, parada e saída por fome.
 */
public class StarvingBehavior implements JnpcBehavior {

	/** A patrulha usada na primeira parte. */
	private final PatrolBehavior patrol;

	/** {@code true} depois que a saída foi pedida (para não pedir duas vezes). */
	private boolean leaving;

	/** Fase atual, atualizada a cada tick: {@code true} patrulhando, {@code false} parado. */
	private boolean patrolling = true;

	/**
	 * @param patrolTask raio e modo da patrulha em volta da base
	 * @param bookHunt   a primeira linha "caçar" do livro, ou {@code null}: com ela, a patrulha caça
	 *                   antes de procurar plantas de comida (etapa 7c, decisão do usuário)
	 */
	public StarvingBehavior(JnpcTask.Patrol patrolTask, @Nullable JnpcTask.Hunt bookHunt) {
		this.patrol = new PatrolBehavior(patrolTask, bookHunt);
	}

	/**
	 * A patrulha interna (o combate da patrulha ativa pergunta raio e modo).
	 *
	 * @return a patrulha
	 */
	public PatrolBehavior patrol() {
		return this.patrol;
	}

	/**
	 * Roda a cada tick enquanto o JNPC está sem comida: patrulha os arredores da base por
	 * hunger.starving_patrol_time minutos, fica parado por hunger.starving_idle_time e então sai do
	 * mundo de vez.
	 *
	 * @param brain o cérebro do JNPC
	 */
	@Override
	public void tick(JnpcBrain brain) {
		if (this.leaving) {
			return;
		}
		double minutes = brain.hunger().starvingMinutes();
		double patrolMinutes = IStillHereConfig.HUNGER_STARVING_PATROL_TIME.get();
		this.patrolling = minutes < patrolMinutes;
		if (this.patrolling) {
			this.patrol.tick(brain);
			return;
		}
		brain.navigator().stop();
		if (minutes >= patrolMinutes + IStillHereConfig.HUNGER_STARVING_IDLE_TIME.get()) {
			this.leaving = true;
			brain.leaveForStarvation();
		}
	}

	/**
	 * Quanto esta atividade cansa (gasta fome).
	 *
	 * @return LIGHT patrulhando, NONE parado
	 */
	@Override
	public Workload workload() {
		// Patrulhando cansa como andar; parado, não. A fome não cai abaixo do piso de qualquer jeito
		// (JnpcFoodData), então isso só gasta a saturação que sobrou.
		return this.patrolling ? Workload.LIGHT : Workload.NONE;
	}

	/**
	 * Texto curto do que o JNPC está fazendo, para o /istillhere list.
	 *
	 * @return a descrição
	 */
	@Override
	public String describe() {
		return this.patrolling ? "sem comida, patrulhando" : "sem comida, parado";
	}
}
