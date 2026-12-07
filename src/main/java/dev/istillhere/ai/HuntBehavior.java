/*
 * HuntBehavior.java: a tarefa "caçar [alvo] [raio]" do livro (Fase 3, etapa 7c).
 *
 * O QUE FAZ: em volta da base, caça os animais do alvo (ou qualquer animal caçável, sem alvo) com as
 * mesmas regras e o mesmo intervalo da caça da patrulha: o HuntWork escolhe o animal (HuntRules:
 * protegidos, cercado, população mínima) e o combate caça. A carne, o couro e o XP vão para a bolsa
 * de expedição (ExpeditionBag.onLivingDrops). Vale qualquer que seja o modo da patrulha: a tarefa é
 * um pedido explícito do jogador.
 *
 * ENQUANTO ESPERA o intervalo da caça consciente (patrol.hunt_interval), o JNPC passeia em volta da
 * base, dentro do raio da caça, sem colher nada, gastando menos comida (hunger.hunt_wait_cost;
 * decisão do usuário no fechamento da Fase 3). O intervalo é gravado na ficha e sobrevive a um
 * reinício do servidor (JnpcBrain.startHuntInterval).
 *
 * ANIMAL QUE ESCAPA: fica de lado por 1 minuto; depois de 3 fugas, é ignorado até a tarefa acabar
 * (HuntWork).
 *
 * QUANDO ACABA (decisões do usuário na Fase 3):
 *  - nada mais para caçar (EMPTY_SCANS_TO_FINISH buscas seguidas sem nenhum animal do alvo que
 *    ainda possa ser caçado, contando os deixados de lado depois de escapar; ver HuntWork): leva a
 *    bolsa ao Baú de Expedição e segue para a PRÓXIMA linha do livro;
 *  - bolsa cheia: leva ao baú e CONTINUA caçando (sem baú, ou se o depósito falhar, segue para a
 *    próxima linha: sem espaço na bolsa não dá para caçar).
 *
 * CONEXÕES: criado pelo JnpcBrain a partir de uma tarefa JnpcTask.Hunt; usa HuntWork e
 * JnpcBrain.depositThen.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.task.JnpcTask;
import net.minecraft.util.Mth;

/**
 * Comportamento da tarefa "caçar".
 */
public class HuntBehavior implements JnpcBehavior {

	/**
	 * Quantas buscas seguidas sem nenhum animal (uma por segundo) para dar a tarefa por encerrada.
	 * Mais de uma, para um animal que passou um instante fora do raio não encerrar a tarefa à toa.
	 */
	private static final int EMPTY_SCANS_TO_FINISH = 3;


	/** A linha do livro (alvo e raio). */
	private final JnpcTask.Hunt task;

	/** A caça (escolha do animal, intervalo, contagem). */
	private final HuntWork hunt;

	/** Ticks de pausa no ponto atual do passeio de espera. */
	private int pauseTicks;

	/** {@code true} enquanto espera o intervalo da caça (para o gasto de comida e o /istillhere list). */
	private boolean waiting;

	/**
	 * Cria a tarefa.
	 *
	 * @param task a linha do livro
	 */
	public HuntBehavior(JnpcTask.Hunt task) {
		this.task = task;
		this.hunt = new HuntWork(task.filter());
	}

	/**
	 * Roda a cada tick enquanto esta é a tarefa do JNPC: volta para casa se se afastou demais,
	 * guarda a bolsa cheia, procura o próximo animal (respeitando o intervalo da caça) e termina a
	 * tarefa depois de várias buscas seguidas sem animal do alvo.
	 *
	 * @param brain o cérebro do JNPC
	 */
	@Override
	public void tick(JnpcBrain brain) {
		HomePoint home = brain.home();
		if (home.horizontalDistanceTo(brain.jnpc()) > IStillHereConfig.PATROL_HOME_WALK_DISTANCE.get()) {
			// Longe demais (ou noutra dimensão): volta para casa e depois retoma esta mesma linha.
			brain.goHome(brain.taskIndex());
			return;
		}
		// Bolsa cheia: guarda e continua esta mesma caça (o depósito devolve o controle a "this").
		// ARMADILHA: só depois de o HuntWork conferir a última caça (isHunting falso), senão o animal
		// recém-caçado não seria contado.
		if (!this.hunt.isHunting() && ExpeditionBag.of(brain.jnpc()).isFull()) {
			IStillHere.LOGGER.info("JNPC of {}: expedition bag is full while hunting", brain.jnpc().getPlainTextName());
			brain.depositThen(this, brain.taskIndex(), brain.taskIndex() + 1);
			return;
		}
		this.waiting = !brain.isHuntReady();
		if (this.hunt.tick(brain, this.task.radius())) {
			this.pauseTicks = 0;
			return; // o combate assume a partir do próximo tick
		}
		if (this.hunt.emptyScans() >= EMPTY_SCANS_TO_FINISH) {
			IStillHere.LOGGER.info("JNPC of {} finished \"{}\" after {} animal(s): nothing left to hunt", brain.jnpc().getPlainTextName(),
					this.task.describe(), this.hunt.huntedCount());
			brain.depositThen(null, brain.taskIndex() + 1, brain.taskIndex() + 1);
			return;
		}
		// Esperando o intervalo ou a próxima busca: passeia em volta da base, dentro do raio da caça,
		// com pausas como na patrulha (sem colher: este comportamento não tem colheita).
		if (brain.navigator().isMoving()) {
			return;
		}
		if (this.pauseTicks > 0) {
			this.pauseTicks--;
			return;
		}
		this.pauseTicks = Mth.nextInt(brain.jnpc().getRandom(), PatrolBehavior.MIN_PAUSE_TICKS, PatrolBehavior.MAX_PAUSE_TICKS);
		PatrolBehavior.walkToRandomPoint(brain, home, this.task.radius());
	}

	/**
	 * O peso da atividade para a fome: esperando o intervalo da caça, o gasto reduzido
	 * (Workload.HUNT_WAIT); procurando animal, o de andar. A perseguição em si é uma luta, que o
	 * cérebro já cobra como trabalho pesado.
	 *
	 * @return o peso
	 */
	@Override
	public Workload workload() {
		return this.waiting ? Workload.HUNT_WAIT : Workload.LIGHT;
	}

	/**
	 * Texto curto do que o JNPC está fazendo, para o /istillhere list.
	 *
	 * @return a descrição (alvo, raio, quantos caçou e se espera o intervalo)
	 */
	@Override
	public String describe() {
		String target = this.task.target().isEmpty() ? "animais" : this.task.target();
		String hunted = this.hunt.huntedCount() > 0 ? ", " + this.hunt.huntedCount() + " caçados" : "";
		String wait = this.waiting ? ", esperando o intervalo" : "";
		return "caçando " + target + " (raio " + this.task.radius() + hunted + wait + ")";
	}
}
