/*
 * PatrolBehavior.java: a tarefa "patrulhar [raio] [pacifico ou ativo]".
 *
 * O JNPC escolhe pontos aleatórios dentro de um círculo em volta da base, anda até cada um, para um
 * pouco e escolhe outro. Se estiver fora do círculo (acabou de nascer longe, foi empurrado), primeiro
 * volta para dentro. Se estiver muito longe da base (ou noutra dimensão), pede ao cérebro a volta
 * para casa.
 *
 * MODOS (DESIGN.md, "Seguir, patrulha e pillagers"):
 *  - pacífico: só ataca para se defender;
 *  - ativo: também ataca mobs hostis dentro do raio.
 * O combate fica em JnpcCombat, que roda antes desta classe e a pausa enquanto há um inimigo.
 *
 * COLHEITA (Fase 3, etapa 6): nos dois modos, antes de sortear o próximo ponto, a patrulha dá o tick
 * ao HarvestWork (colher e replantar dentro do raio). Sem nada para colher, a patrulha segue normal.
 * Ordem do DESIGN.md: defesa (combate, antes desta classe) → colher → replantar → patrulhar.
 * ÁRVORES (etapa 6b): sem planta pronta, a patrulha corta uma árvore natural da área por vez
 * (GatherBehavior.forPatrolTree), quebra as folhas soltas para mudas e replanta (TreeReplantBehavior);
 * depois volta a esta mesma patrulha. Não na patrulha do "sem comida".
 * BOLSA CHEIA (etapa 6c): a patrulha leva a bolsa ao Baú de Expedição e continua. Sem baú (ou se o
 * depósito falhar), entra no modo bolsa cheia do JnpcBrain: só patrulha, sem colher nem cortar
 * árvores, por patrol.full_bag_patrol_time minutos, e depois sai do servidor (ver checkFullBag).
 * CAÇA (etapa 7b): só na patrulha ativa e com espaço na bolsa, o HuntWork escolhe um animal e o
 * combate caça. Sem fome: colher → árvores → caçar → andar. Com fome (decisão do usuário): plantas de
 * comida (e frutas) → caçar → o resto da colheita → andar. Com fome E uma linha "caçar" no livro
 * (etapa 7c, decisão do usuário): essa caça vem primeiro de tudo, em qualquer modo.
 *
 * CONEXÕES: criado pelo JnpcBrain a partir de uma tarefa JnpcTask.Patrol (e pelo StarvingBehavior);
 * usa o JnpcNavigator, o HarvestWork e o HuntWork; cria GatherBehavior (modo árvore).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.PendingReplant;
import dev.istillhere.task.HuntTarget;
import dev.istillhere.task.JnpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;

/**
 * Comportamento de patrulha em volta da base.
 */
public class PatrolBehavior implements JnpcBehavior {

	/**
	 * Pausa mínima (ticks) em cada ponto da patrulha, lida da config patrol.pause_min_seconds (padrão
	 * 2 s). Também usada na espera da tarefa "caçar" (HuntBehavior).
	 *
	 * @return a pausa mínima em ticks
	 */
	static int minPauseTicks() {
		return IStillHereConfig.ticks(IStillHereConfig.PATROL_PAUSE_MIN_SECONDS);
	}

	/**
	 * Pausa máxima (ticks) em cada ponto, da config patrol.pause_max_seconds (padrão 6 s). Nunca menor
	 * que a mínima: se o host puser a máxima abaixo da mínima, vale a mínima.
	 *
	 * @return a pausa máxima em ticks
	 */
	static int maxPauseTicks() {
		return Math.max(minPauseTicks(), IStillHereConfig.ticks(IStillHereConfig.PATROL_PAUSE_MAX_SECONDS));
	}

	/**
	 * Folga (blocos) além do raio antes de o JNPC "voltar para dentro". Sem folga, o arredondamento
	 * da posição faria o JNPC voltar à toa ao chegar num ponto da borda.
	 */
	private static final int RADIUS_TOLERANCE = 3;

	/** A que distância (blocos) de um ponto ele já conta como "chegou". */
	private static final int POINT_ACCURACY = 1;

	/** Quantos pontos sortear antes de desistir neste tick (ponto dentro de água funda, de parede...). */
	private static final int POINT_ATTEMPTS = 5;

	/** A tarefa do livro (raio e modo). */
	private final JnpcTask.Patrol task;

	/** Ticks de pausa que faltam no ponto atual. */
	private int pauseTicks;

	/** {@code true} enquanto está voltando para dentro do círculo. */
	private boolean returningInside;

	/** Resposta de checkFullBag: o que a patrulha faz neste tick. */
	private enum FullBag {
		/** Bolsa com espaço: colher, cortar árvores e patrulhar normalmente. */
		OK,
		/** Modo bolsa cheia: só patrulhar. */
		ONLY_PATROL,
		/** O cérebro trocou para o depósito: este tick acabou. */
		HANDED_OFF
	}

	/** A colheita e o replantio dentro do raio (um por patrulha). */
	private final HarvestWork harvest = new HarvestWork();

	/**
	 * A colheita e as árvores da patrulha longe, aplicadas de verdade na volta ao mundo (Fase 4, etapa
	 * 6c). Só trabalha enquanto o cérebro tiver tempo de trabalho longe para gastar.
	 */
	private final FarCatchUp farCatchUp = new FarCatchUp();

	/** A caça dentro do raio (só na patrulha ativa). */
	private final HuntWork hunt = new HuntWork(HuntTarget.ANY);

	/**
	 * Só na patrulha do "sem comida": a caça da linha "caçar" do livro, que vem ANTES das plantas de
	 * comida (decisão do usuário), em qualquer modo. {@code null} sem essa linha.
	 */
	private final @Nullable HuntWork bookHunt;

	/** Raio da linha "caçar" do livro (só com bookHunt). */
	private final int bookHuntRadius;

	/**
	 * Cria a patrulha.
	 *
	 * @param task a linha do livro (raio já limitado ao máximo da config)
	 */
	public PatrolBehavior(JnpcTask.Patrol task) {
		this(task, null);
	}

	/**
	 * Cria a patrulha do "sem comida" (StarvingBehavior), com a linha "caçar" do livro, se houver.
	 *
	 * @param task     raio e modo
	 * @param bookHunt a primeira linha "caçar" do livro, ou {@code null}
	 */
	public PatrolBehavior(JnpcTask.Patrol task, @Nullable JnpcTask.Hunt bookHunt) {
		this.task = task;
		this.bookHunt = bookHunt != null ? new HuntWork(bookHunt.filter()) : null;
		this.bookHuntRadius = bookHunt != null ? bookHunt.radius() : 0;
	}

	/**
	 * O modo que vale agora (o do livro, ou o padrão da config).
	 *
	 * @return pacífico ou ativo
	 */
	public IStillHereConfig.PatrolMode mode() {
		return this.task.effectiveMode();
	}

	/**
	 * O raio da patrulha (já limitado ao máximo da config). Usado também pelo combate da patrulha ativa.
	 *
	 * @return o raio em blocos
	 */
	public int radius() {
		return this.task.radius();
	}

	/**
	 * Roda a cada tick enquanto esta é a tarefa do JNPC: volta para casa se se afastou demais,
	 * volta para dentro do círculo da patrulha e, lá dentro, escolhe o que fazer (colher, cortar
	 * árvores, caçar ou andar até o próximo ponto).
	 *
	 * @param brain o cérebro do JNPC
	 */
	@Override
	public void tick(JnpcBrain brain) {
		HomePoint home = brain.home();
		double distance = home.horizontalDistanceTo(brain.jnpc());
		if (distance > IStillHereConfig.PATROL_HOME_WALK_DISTANCE.get()) {
			// Longe demais (ou noutra dimensão): volta para casa e depois retoma esta mesma tarefa.
			brain.goHome(brain.taskIndex());
			return;
		}

		JnpcNavigator navigator = brain.navigator();
		int radius = this.task.radius();
		if (distance > radius + RADIUS_TOLERANCE) {
			// A base está numa área a evitar (pillager visto ali há pouco, ou vila com Mau Presságio):
			// espera do lado de fora em vez de voltar para dentro do círculo.
			if (brain.raiders().isAvoided(home.blockPos())) {
				navigator.stop();
				this.returningInside = false;
				return;
			}
			if (!this.returningInside || !navigator.isMoving()) {
				this.returningInside = navigator.moveTo(home.blockPos(), POINT_ACCURACY, false);
			}
			return;
		}
		this.returningInside = false;

		// Pontes temporárias (feitas para alcançar troncos, BridgeBuilder): desmonta antes do resto, com
		// o corte e o replantio já terminados. Só a patrulha comum: a do "sem comida" não troca de
		// comportamento (sairia do "sem comida").
		if (brain.behavior() == this && brain.bridge().nextRemovalStart() != null) {
			brain.resumeBehavior(new BridgeCleanupBehavior(this, done -> done.resumeBehavior(this)));
			return;
		}

		FullBag fullBag = this.checkFullBag(brain);
		if (fullBag == FullBag.HANDED_OFF) {
			return;
		}
		// Com fome, a ordem do usuário: plantas de comida e frutas, depois a caça, depois o resto. Se o
		// livro tem uma linha "caçar", essa caça vem antes de tudo (e vale em qualquer modo).
		boolean starving = brain.hunger().isStarving();
		// Fase 4, etapa 6c: o trabalho da patrulha longe vem primeiro, na volta ao mundo (rápido: no
		// máximo far.blocks_per_tick blocos por tick, até o tempo de trabalho longe acabar).
		if (fullBag == FullBag.OK && this.farCatchUp.tick(brain, radius)) {
			this.pauseTicks = 0;
			return;
		}
		if (fullBag == FullBag.OK && starving && this.bookHunt != null && this.bookHunt.tick(brain, this.bookHuntRadius)) {
			this.pauseTicks = 0;
			return;
		}
		if (fullBag == FullBag.OK && starving && (this.harvest.tick(brain, radius, true) || this.tickHunt(brain, radius))) {
			this.pauseTicks = 0;
			return;
		}
		// Colher e replantar vêm antes de andar a esmo. Se a colheita usou o tick, a pausa do ponto
		// recomeça depois (o JNPC não fica parado à toa ao terminar uma planta).
		if (fullBag == FullBag.OK && this.harvest.tick(brain, radius)) {
			this.pauseTicks = 0;
			return;
		}
		// Um replantio 2x2 reservado que já tem as 4 mudas na bolsa: volta e planta (a ordem do
		// usuário: colher, depois replantar). Não com fome: trocar de comportamento tiraria do "sem comida".
		PendingReplant ready = fullBag == FullBag.OK && !starving ? brain.readyPendingReplant() : null;
		if (ready != null) {
			brain.resumeBehavior(new TreeReplantBehavior(ready, this));
			return;
		}
		// Sem planta pronta: uma árvore natural na área? Corta (GatherBehavior no modo árvore), quebra
		// as folhas para mudas e replanta (TreeReplantBehavior); no fim, volta a ESTA patrulha.
		// Só a patrulha comum: a do "sem comida" (StarvingBehavior) não corta árvores (takeTree devolve
		// null com fome), porque trocar de comportamento a tiraria do "sem comida".
		// Antes de uma árvore nova: a que ficou pela metade (o JNPC saiu do mundo no meio do corte, ou a
		// bolsa encheu), anotada em TreeCut. Decisão do usuário: "terminar na volta".
		if (fullBag == FullBag.OK && !starving) {
			GatherBehavior unfinished = GatherBehavior.forUnfinishedTree(brain, radius, this);
			if (unfinished != null) {
				brain.resumeBehavior(unfinished);
				return;
			}
		}
		BlockPos tree = fullBag == FullBag.OK ? this.harvest.takeTree(brain) : null;
		if (tree != null) {
			GatherBehavior cutting = GatherBehavior.forPatrolTree(brain, tree, radius, this);
			if (cutting != null) {
				brain.resumeBehavior(cutting);
				return;
			}
		}
		// Sem planta nem árvore: um animal para caçar (com fome, já foi tentado lá em cima).
		if (fullBag == FullBag.OK && !starving && this.tickHunt(brain, radius)) {
			this.pauseTicks = 0;
			return;
		}
		if (navigator.isMoving()) {
			return; // ainda indo ao ponto atual
		}
		if (this.pauseTicks > 0) {
			this.pauseTicks--;
			return;
		}
		this.pauseTicks = Mth.nextInt(brain.jnpc().getRandom(), minPauseTicks(), maxPauseTicks());
		walkToRandomPoint(brain, home, radius);
	}

	/**
	 * Sorteia um ponto no círculo em volta da base e começa a andar até ele (até POINT_ATTEMPTS
	 * sorteios). Usado pela patrulha e pela espera da tarefa "caçar" (HuntBehavior).
	 *
	 * @param brain  o cérebro
	 * @param home   a base (centro)
	 * @param radius o raio
	 * @return {@code true} se começou a andar
	 */
	static boolean walkToRandomPoint(JnpcBrain brain, HomePoint home, int radius) {
		RandomSource random = brain.jnpc().getRandom();
		for (int attempt = 0; attempt < POINT_ATTEMPTS; attempt++) {
			BlockPos point = randomPoint(home, random, radius);
			// Ponto perto de onde um pillager foi visto, ou numa vila com Mau Presságio: sorteia outro.
			if (!brain.raiders().isAvoided(point) && brain.navigator().moveTo(point, POINT_ACCURACY, false)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Um tick da caça, só na patrulha ativa (a pacífica só ataca para se defender).
	 *
	 * @param brain  o cérebro
	 * @param radius o raio da patrulha
	 * @return {@code true} se começou uma caça
	 */
	private boolean tickHunt(JnpcBrain brain, int radius) {
		return this.mode() == IStillHereConfig.PatrolMode.ACTIVE && this.hunt.tick(brain, radius);
	}

	/**
	 * Sorteia um ponto dentro do círculo da patrulha.
	 *
	 * <p>A raiz quadrada no sorteio da distância espalha os pontos por igual na área do círculo; sem
	 * ela, a maioria cairia perto do centro.
	 *
	 * @param home   a base (centro)
	 * @param random o sorteador do JNPC
	 * @param radius o raio
	 * @return o bloco sorteado (mesma altura da base; o caminho acha o chão)
	 */
	private static BlockPos randomPoint(HomePoint home, RandomSource random, int radius) {
		double distance = Math.sqrt(random.nextDouble()) * radius;
		double angle = random.nextDouble() * Math.PI * 2.0;
		BlockPos center = home.blockPos();
		return center.offset((int) Math.round(Math.cos(angle) * distance), 0, (int) Math.round(Math.sin(angle) * distance));
	}

	/**
	 * Bolsa cheia na patrulha (etapa 6c), nesta ordem:
	 * <ol>
	 *   <li>sem comida: nada aqui (o relógio da fome manda; a colheita já para sozinha com a bolsa
	 *       cheia);</li>
	 *   <li>já no modo bolsa cheia: avança o relógio (que pede a saída no fim) e só patrulha;</li>
	 *   <li>a bolsa acabou de encher: entra no modo ANTES de tentar guardar. Com baú, pede o depósito
	 *       (depois dele, esta mesma patrulha continua e o modo acaba); se o depósito falhar, a
	 *       patrulha recomeça já no modo e não tenta de novo. Sem baú, avisa o jogador e só patrulha.</li>
	 * </ol>
	 *
	 * @param brain o cérebro
	 * @return o que fazer neste tick
	 */
	private FullBag checkFullBag(JnpcBrain brain) {
		if (brain.hunger().isStarving()) {
			return this.checkFullBagStarving(brain);
		}
		if (brain.isFullBagMode()) {
			brain.tickFullBagMode();
			return FullBag.ONLY_PATROL;
		}
		if (!ExpeditionBag.of(brain.jnpc()).isFull()) {
			return FullBag.OK;
		}
		this.harvest.stop(brain);
		brain.startFullBagMode();
		if (ToDoListBook.findExpeditionChest(brain.jnpc()).isEmpty()) {
			brain.noticeFullBagWithoutChest();
			return FullBag.ONLY_PATROL;
		}
		// Linha de sucesso e de falha: a desta mesma patrulha (só usada se o depósito falhar).
		brain.depositThen(this, brain.taskIndex(), brain.taskIndex());
		return FullBag.HANDED_OFF;
	}

	/**
	 * Bolsa cheia na patrulha do "sem comida" (decisão do usuário no fechamento da Fase 3): primeiro
	 * esvazia a bolsa (Baú de Expedição ou baús temporários) e depois volta a buscar comida. O modo
	 * bolsa cheia (15 min e saída) não começa: o relógio da fome já encerra o dia do JNPC. Se o
	 * depósito falhar, não tenta de novo e só patrulha (sem espaço, não colhe nem caça).
	 *
	 * <p>ARMADILHA: o depósito precisa voltar ao StarvingBehavior (que embrulha esta patrulha), não a
	 * esta patrulha sozinha; por isso o comportamento a retomar é o atual do cérebro.
	 *
	 * @param brain o cérebro
	 * @return o que a patrulha faz neste tick
	 */
	private FullBag checkFullBagStarving(JnpcBrain brain) {
		if (!ExpeditionBag.of(brain.jnpc()).isFull() || brain.starvingDepositFailed()
				|| ToDoListBook.findExpeditionChest(brain.jnpc()).isEmpty()) {
			return FullBag.OK;
		}
		this.harvest.stop(brain);
		IStillHere.LOGGER.info("JNPC of {}: expedition bag is full while starving; storing it before looking for food",
				brain.jnpc().getPlainTextName());
		brain.depositThen(brain.behavior(), brain.taskIndex(), brain.taskIndex());
		return FullBag.HANDED_OFF;
	}

	/**
	 * Texto curto do que o JNPC está fazendo, para o /istillhere list.
	 *
	 * @return a descrição
	 */
	@Override
	public String describe() {
		String harvested = this.harvest.harvestedCount() > 0 ? ", " + this.harvest.harvestedCount() + " colhidas" : "";
		String hunted = this.hunt.huntedCount() > 0 ? ", " + this.hunt.huntedCount() + " caçados" : "";
		return "patrulhando (raio " + this.task.radius() + ", " + JnpcTask.Patrol.modeName(this.mode()) + harvested + hunted + ")";
	}
}
