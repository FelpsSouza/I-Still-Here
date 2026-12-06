/*
 * TreeReplantBehavior.java: depois de cortar uma árvore na patrulha (GatherBehavior no modo árvore),
 * o JNPC quebra as folhas soltas que alcança, para ganhar mudas, e replanta a árvore no lugar do
 * tronco. Depois volta à patrulha.
 *
 * REGRAS (decisões do usuário na Fase 3, etapa 6):
 *  - FOLHAS: só as naturais (persistent=false). Primeiro as "soltas": as que ficaram sem tronco por
 *    perto (distância 7, a mesma em que o jogo as faz cair sozinhas). Se elas não renderem mudas
 *    suficientes (ex.: árvore alta, em que os troncos do topo ficaram fora do alcance e seguram a
 *    copa), as outras folhas naturais em volta dos troncos cortados, só até ter as mudas (assim uma
 *    árvore vizinha perde o mínimo). Só as que o JNPC alcança do chão (até LEAF_MAX_HEIGHT acima da
 *    base). Quebradas com enxada ou com a mão, nunca com tesoura (BlockBreaker), para soltarem mudas.
 *  - TRONCOS ALTOS: os troncos acima do alcance do braço ficam (o JNPC não sobe em blocos, como no
 *    minerar/coletar).
 *  - QUAL MUDA: a que caiu das folhas DESTA árvore (o JNPC compara a bolsa antes e depois de cada
 *    folha). Assim um carvalho é replantado com muda de carvalho, sem lista de árvores no código; e
 *    árvores de outros mods funcionam sozinhas. Sem muda desta árvore, não replanta (só avisa no log).
 *  - ONDE: no lugar do tronco de baixo. Árvore 2x2 (carvalho escuro, pinheiro e selva gigantes)
 *    precisa de 4 mudas: com 4, planta as 4. Com menos, planta 1 num dos cantos (pinheiro e selva
 *    crescem pequenos com 1 muda; o carvalho escuro não cresce com 1, mas a muda fica no lugar).
 *  - COMO UM JOGADOR: planta pelo clique normal (Planting.plantFromBag: claims e eventos valem).
 *
 * LIMITES: a fase das folhas dura no máximo LEAVES_MAX_TICKS (o JNPC não fica preso numa copa
 * difícil); bolsa cheia encerra as folhas e passa ao replantio (que libera espaço).
 *
 * Não é gravado na ficha: depois de um reinício, o JNPC simplesmente volta à patrulha.
 *
 * CONEXÕES: criado pelo GatherBehavior.finish no modo árvore; usa BlockBreaker, BlockReach,
 * JnpcNavigator, ExpeditionBag e Planting; no fim chama JnpcBrain.resumeBehavior(patrulha).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Comportamento "folhas para mudas e replantio" depois de cortar uma árvore na patrulha.
 */
public class TreeReplantBehavior implements JnpcBehavior {

	/**
	 * Espera (ticks) antes de examinar as folhas. Ao sair o último tronco, o jogo recalcula a
	 * "distância até um tronco" das folhas aos poucos (um passo por tick); 10 ticks = 0,5 s bastam
	 * para a copa inteira ficar marcada como solta.
	 */
	private static final int SETTLE_TICKS = 10;

	/**
	 * Até quantos blocos acima da base as folhas são procuradas. Os olhos do JNPC ficam a 1,62 bloco
	 * do chão e o braço alcança 4,5 blocos: de pé logo embaixo, ele chega a uns 6 blocos de altura.
	 * Quem decide de verdade é o teste de alcance (BlockReach.canHit); este número só evita examinar
	 * a copa inteira de uma árvore alta.
	 */
	private static final int LEAF_MAX_HEIGHT = 6;

	/** Até quantos blocos para os lados dos troncos as folhas são procuradas (copas largas: 3). */
	private static final int LEAF_SPREAD = 3;

	/** Tempo máximo (ticks) da fase das folhas. 1200 ticks = 60 s. */
	private static final int LEAVES_MAX_TICKS = 1200;

	/** Tempo máximo (ticks) para chegar a uma folha ou ao lugar da muda. 200 ticks = 10 s. */
	private static final int TARGET_TIMEOUT_TICKS = 200;

	/** Distância (blocos) até o ponto de chegada que o navegador aceita como "chegou". */
	private static final int APPROACH_ACCURACY = 1;

	/** Mudas que uma árvore 2x2 precisa (uma em cada quadrado do tronco). */
	private static final int SQUARE_SAPLINGS = 4;

	/** O que o comportamento está fazendo agora. */
	private enum Phase {
		/** Esperando as folhas ficarem marcadas como soltas (SETTLE_TICKS). */
		SETTLING,
		/** Escolhendo a próxima folha. */
		CHOOSING_LEAF,
		/** Andando até a folha escolhida. */
		WALKING_TO_LEAF,
		/** Quebrando a folha escolhida. */
		BREAKING_LEAF,
		/** Andando até o lugar da muda e plantando. */
		PLANTING
	}

	/** O comportamento a retomar no fim (a patrulha). */
	private final JnpcBehavior returnTo;

	/** Os troncos cortados desta árvore. */
	private final Set<BlockPos> cutLogs;

	/** Onde ficavam os troncos de baixo (os lugares das mudas), em ordem fixa. */
	private final List<BlockPos> bases;

	/** Fase atual. */
	private Phase phase = Phase.SETTLING;

	/** Folhas soltas que ainda podem ser quebradas (conferidas de novo antes do uso). */
	private final List<BlockPos> leaves = new ArrayList<>();

	/**
	 * {@code false} na primeira rodada (só folhas soltas); {@code true} na segunda (qualquer folha
	 * natural em volta dos troncos cortados, até ter as mudas).
	 */
	private boolean anyLeaves;

	/** Folhas que deram errado (inalcançáveis): não são tentadas de novo. */
	private final Set<BlockPos> skippedLeaves = new HashSet<>();

	/** Mudas que caíram das folhas desta árvore, na ordem em que apareceram. */
	private final Set<Item> treeSaplings = new LinkedHashSet<>();

	/** Mudas na bolsa antes da folha atual (para saber qual caiu dela). */
	private Map<Item, Integer> saplingsBefore = Map.of();

	/** A folha escolhida agora, ou {@code null}. */
	private @Nullable BlockPos target;

	/** Ticks desde o começo do comportamento. */
	private int ticks;

	/** Ticks andando até o alvo atual. */
	private int walkTicks;

	/** Quantas folhas o JNPC quebrou (para o /istillhere list). */
	private int leavesBroken;

	/**
	 * Cria o comportamento (só o GatherBehavior.finish cria, no modo árvore).
	 *
	 * @param cutLogs  os troncos cortados (cópia: a lista original pode mudar)
	 * @param returnTo o comportamento a retomar no fim (a patrulha)
	 */
	TreeReplantBehavior(Set<BlockPos> cutLogs, JnpcBehavior returnTo) {
		this.cutLogs = new HashSet<>(cutLogs);
		this.returnTo = returnTo;
		this.bases = findBases(this.cutLogs);
	}

	/**
	 * Acha os lugares das mudas: os troncos cortados mais baixos. Numa árvore comum é um só; numa 2x2,
	 * quatro. Ordem fixa (x, depois z) para o "primeiro canto" ser sempre o mesmo.
	 *
	 * @param cutLogs os troncos cortados
	 * @return os lugares (vazio se nenhum tronco foi cortado)
	 */
	private static List<BlockPos> findBases(Set<BlockPos> cutLogs) {
		int minY = cutLogs.stream().mapToInt(BlockPos::getY).min().orElse(Integer.MAX_VALUE);
		List<BlockPos> lowest = new ArrayList<>();
		for (BlockPos log : cutLogs) {
			if (log.getY() == minY) {
				lowest.add(log);
			}
		}
		lowest.sort(Comparator.<BlockPos>comparingInt(pos -> pos.getX()).thenComparingInt(pos -> pos.getZ()));
		return lowest;
	}

	/**
	 * Diz se os lugares formam o quadrado de uma árvore 2x2.
	 *
	 * @return {@code true} se são 4 posições num quadrado 2x2
	 */
	private boolean isSquare() {
		if (this.bases.size() != SQUARE_SAPLINGS) {
			return false;
		}
		BlockPos first = this.bases.get(0); // o canto de menor x e z (ver findBases)
		Set<BlockPos> expected = Set.of(first, first.east(), first.south(), first.east().south());
		return expected.equals(new HashSet<>(this.bases));
	}

	// ------------------------------------------------------------------------------------------
	// Tick
	// ------------------------------------------------------------------------------------------

	/**
	 * Um tick (chamado pelo cérebro): confere a distância da base e roda a fase atual.
	 *
	 * @param brain o cérebro
	 */
	@Override
	public void tick(JnpcBrain brain) {
		if (brain.home().horizontalDistanceTo(brain.jnpc()) > IStillHereConfig.PATROL_HOME_WALK_DISTANCE.get()) {
			brain.goHome(brain.taskIndex()); // longe demais: volta para casa e retoma a linha da patrulha
			return;
		}
		this.ticks++;
		switch (this.phase) {
			case SETTLING -> {
				if (this.ticks >= SETTLE_TICKS) {
					this.findLeaves(brain.jnpc().level());
					this.phase = Phase.CHOOSING_LEAF;
				}
			}
			case CHOOSING_LEAF -> this.chooseLeaf(brain);
			case WALKING_TO_LEAF -> this.walkToLeaf(brain);
			case BREAKING_LEAF -> this.breakLeaf(brain);
			case PLANTING -> this.tickPlanting(brain);
		}
	}

	// ------------------------------------------------------------------------------------------
	// Folhas
	// ------------------------------------------------------------------------------------------

	/**
	 * Acha as folhas soltas em volta dos troncos cortados, até LEAF_MAX_HEIGHT acima da base.
	 *
	 * @param level o mundo
	 */
	private void findLeaves(ServerLevel level) {
		this.leaves.clear();
		if (this.cutLogs.isEmpty()) {
			return;
		}
		int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		int baseY = this.bases.get(0).getY();
		for (BlockPos log : this.cutLogs) {
			minX = Math.min(minX, log.getX());
			maxX = Math.max(maxX, log.getX());
			minZ = Math.min(minZ, log.getZ());
			maxZ = Math.max(maxZ, log.getZ());
		}
		for (BlockPos pos : BlockPos.betweenClosed(minX - LEAF_SPREAD, baseY, minZ - LEAF_SPREAD,
				maxX + LEAF_SPREAD, baseY + LEAF_MAX_HEIGHT, maxZ + LEAF_SPREAD)) {
			BlockState state = BlockReach.loadedState(level, pos);
			if (state != null && this.isWantedLeaf(state)) {
				this.leaves.add(pos.immutable()); // betweenClosed reaproveita o mesmo objeto
			}
		}
		IStillHere.LOGGER.info("Tree replant: {} {} leaf block(s) found around the cut logs", this.leaves.size(),
				this.anyLeaves ? "natural" : "loose");
	}

	/**
	 * Diz se uma folha entra na rodada atual: na primeira, só as soltas; na segunda, qualquer folha
	 * natural.
	 *
	 * @param state o bloco
	 * @return {@code true} se entra
	 */
	private boolean isWantedLeaf(BlockState state) {
		return this.anyLeaves ? GatherBehavior.isNaturalLeaves(state) : isLooseLeaf(state);
	}

	/**
	 * Diz se um bloco é uma folha natural solta (sem tronco a até 6 blocos: o jogo a faria cair
	 * sozinha). Folhas de uma árvore vizinha em pé têm distância menor e ficam.
	 *
	 * @param state o bloco
	 * @return {@code true} se é folha natural solta
	 */
	private static boolean isLooseLeaf(BlockState state) {
		return GatherBehavior.isNaturalLeaves(state) && state.hasProperty(LeavesBlock.DISTANCE)
				&& state.getValue(LeavesBlock.DISTANCE) >= LeavesBlock.DECAY_DISTANCE;
	}

	/**
	 * Escolhe a folha mais próxima que ainda vale; sem folhas (ou sem tempo, ou com a bolsa cheia),
	 * passa ao replantio.
	 *
	 * @param brain o cérebro
	 */
	private void chooseLeaf(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		if (this.ticks > LEAVES_MAX_TICKS || ExpeditionBag.of(jnpc).isFull()) {
			this.startPlanting(brain);
			return;
		}
		BlockPos next = null;
		while (next == null && !this.leaves.isEmpty()) {
			BlockPos nearest = this.leaves.stream().min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(jnpc.position()))).get();
			this.leaves.remove(nearest);
			if (this.isLeafValid(jnpc, nearest)) {
				next = nearest;
			}
		}
		if (next == null) {
			// Acabaram as folhas da rodada. Faltam mudas? Segunda rodada: as outras folhas naturais.
			if (!this.anyLeaves && !this.hasEnoughSaplings(jnpc)) {
				this.anyLeaves = true;
				this.findLeaves(jnpc.level());
				return;
			}
			this.startPlanting(brain);
			return;
		}
		if (this.anyLeaves && this.hasEnoughSaplings(jnpc)) {
			this.startPlanting(brain); // segunda rodada: só até ter as mudas
			return;
		}
		this.target = next;
		this.walkTicks = 0;
		if (BlockReach.canHit(jnpc, next)) {
			this.startBreakingLeaf(brain, next);
			return;
		}
		BlockPos standNear = BlockReach.approachPoint(jnpc.level(), next);
		if (standNear == null || !brain.navigator().moveTo(standNear, APPROACH_ACCURACY, false)) {
			this.skippedLeaves.add(next);
			this.target = null;
			return; // tenta a próxima no tick seguinte
		}
		this.phase = Phase.WALKING_TO_LEAF;
	}

	/**
	 * Diz se uma folha ainda vale: continua uma folha solta, tem face aberta e não deu errado antes.
	 *
	 * @param jnpc o JNPC
	 * @param pos  a folha
	 * @return {@code true} se vale
	 */
	private boolean isLeafValid(JnpcPlayer jnpc, BlockPos pos) {
		BlockState state = BlockReach.loadedState(jnpc.level(), pos);
		return state != null && !this.skippedLeaves.contains(pos) && this.isWantedLeaf(state)
				&& BlockReach.hasOpenFace(jnpc.level(), pos) && BlockBreaker.canBreak(jnpc, state);
	}

	/**
	 * Andando até a folha: quebra ao alcançar; desiste se ela sumiu, se o caminho acabou ou se demorou.
	 *
	 * @param brain o cérebro
	 */
	private void walkToLeaf(JnpcBrain brain) {
		BlockPos pos = this.target;
		JnpcNavigator navigator = brain.navigator();
		JnpcPlayer jnpc = brain.jnpc();
		if (pos == null || !this.isLeafValid(jnpc, pos)) {
			navigator.stop(); // a folha caiu sozinha (ou outro jogador a quebrou)
			this.phase = Phase.CHOOSING_LEAF;
			return;
		}
		if (BlockReach.canHit(jnpc, pos)) {
			navigator.stop();
			this.startBreakingLeaf(brain, pos);
			return;
		}
		if (!navigator.isMoving() || ++this.walkTicks > TARGET_TIMEOUT_TICKS) {
			navigator.stop();
			this.skippedLeaves.add(pos);
			this.phase = Phase.CHOOSING_LEAF;
		}
	}

	/**
	 * Começa a quebrar uma folha, anotando antes as mudas da bolsa (para saber qual muda ela soltou).
	 *
	 * @param brain o cérebro
	 * @param pos   a folha
	 */
	private void startBreakingLeaf(JnpcBrain brain, BlockPos pos) {
		this.saplingsBefore = countSaplings(brain.jnpc());
		this.target = pos;
		this.phase = Phase.BREAKING_LEAF;
		// start(pos) = folha NÃO pedida: só enxada ou mão, nunca tesoura (ver BlockBreaker.chooseTool).
		brain.breaker().start(pos);
	}

	/**
	 * Quebrando a folha: espera o BlockBreaker; se quebrou, vê quais mudas apareceram na bolsa.
	 *
	 * @param brain o cérebro
	 */
	private void breakLeaf(JnpcBrain brain) {
		BlockBreaker breaker = brain.breaker();
		if (breaker.isBusy() || this.target == null) {
			return;
		}
		BlockPos done = this.target;
		this.target = null;
		this.phase = Phase.CHOOSING_LEAF;
		switch (breaker.outcome()) {
			case DONE -> {
				this.leavesBroken++;
				// Os drops já estão na bolsa: o BlockDropsEvent roda durante a quebra, no mesmo tick.
				Map<Item, Integer> after = countSaplings(brain.jnpc());
				for (Map.Entry<Item, Integer> entry : after.entrySet()) {
					if (entry.getValue() > this.saplingsBefore.getOrDefault(entry.getKey(), 0)) {
						this.treeSaplings.add(entry.getKey());
					}
				}
			}
			case CANCELLED -> this.leaves.add(done); // uma luta interrompeu: tenta de novo depois
			default -> this.skippedLeaves.add(done);
		}
	}

	/**
	 * Conta as mudas (tag minecraft:saplings) que estão na bolsa, por item.
	 *
	 * @param jnpc o JNPC
	 * @return item → quantidade
	 */
	private static Map<Item, Integer> countSaplings(JnpcPlayer jnpc) {
		Map<Item, Integer> counts = new HashMap<>();
		for (ItemStack stack : ExpeditionBag.of(jnpc).items()) {
			if (stack.is(ItemTags.SAPLINGS)) {
				counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
			}
		}
		return counts;
	}

	// ------------------------------------------------------------------------------------------
	// Replantio
	// ------------------------------------------------------------------------------------------

	/**
	 * Passa ao replantio: anda até o lugar do tronco (ou volta à patrulha se não há o que plantar).
	 *
	 * @param brain o cérebro
	 */
	private void startPlanting(JnpcBrain brain) {
		brain.navigator().stop();
		if (this.bases.isEmpty() || this.chooseSapling(brain.jnpc()) == null) {
			IStillHere.LOGGER.info("JNPC of {} broke {} leaf block(s) but has no sapling from this tree to replant",
					brain.jnpc().getPlainTextName(), this.leavesBroken);
			this.finish(brain);
			return;
		}
		this.walkTicks = 0;
		this.phase = Phase.PLANTING;
		brain.navigator().moveTo(this.bases.get(0), APPROACH_ACCURACY, false);
	}

	/**
	 * Escolhe a muda: a primeira que caiu desta árvore e ainda está na bolsa.
	 *
	 * @param jnpc o JNPC
	 * @return o item da muda, ou {@code null} se não há
	 */
	private @Nullable Item chooseSapling(JnpcPlayer jnpc) {
		Map<Item, Integer> inBag = countSaplings(jnpc);
		for (Item sapling : this.treeSaplings) {
			if (inBag.getOrDefault(sapling, 0) > 0) {
				return sapling;
			}
		}
		return null;
	}

	/**
	 * Diz se a bolsa já tem mudas desta árvore suficientes para o replantio (4 numa árvore 2x2, 1 nas
	 * outras).
	 *
	 * @param jnpc o JNPC
	 * @return {@code true} se tem
	 */
	private boolean hasEnoughSaplings(JnpcPlayer jnpc) {
		int needed = this.isSquare() ? SQUARE_SAPLINGS : 1;
		Map<Item, Integer> inBag = countSaplings(jnpc);
		for (Item sapling : this.treeSaplings) {
			if (inBag.getOrDefault(sapling, 0) >= needed) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Andando até o lugar da muda: ao alcance do braço, planta; se demorar demais, desiste.
	 *
	 * @param brain o cérebro
	 */
	private void tickPlanting(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		BlockPos first = this.bases.get(0);
		if (!jnpc.isWithinBlockInteractionRange(first.below(), 0.0)) {
			if (++this.walkTicks > TARGET_TIMEOUT_TICKS) {
				IStillHere.LOGGER.info("JNPC of {} could not reach {} to replant the tree", jnpc.getPlainTextName(), first.toShortString());
				this.finish(brain);
			} else if (!brain.navigator().isMoving()) {
				brain.navigator().moveTo(first, APPROACH_ACCURACY, false);
			}
			return;
		}
		brain.navigator().stop();
		Item sapling = this.chooseSapling(jnpc);
		if (sapling != null) {
			int have = countSaplings(jnpc).getOrDefault(sapling, 0);
			// 2x2 com 4 mudas: as 4. Senão: 1, no primeiro canto (ou no único tronco).
			List<BlockPos> spots = this.isSquare() && have >= SQUARE_SAPLINGS ? this.bases : List.of(first);
			int planted = 0;
			for (BlockPos spot : spots) {
				if (Planting.plantFromBag(jnpc, spot, stack -> stack.is(sapling)) == Planting.Result.PLANTED) {
					planted++;
				}
			}
			IStillHere.LOGGER.info("JNPC of {} replanted {} {} at {} ({} leaf block(s) broken)", jnpc.getPlainTextName(), planted,
					new ItemStack(sapling).getHoverName().getString(), first.toShortString(), this.leavesBroken);
		}
		this.finish(brain);
	}

	/**
	 * Volta à patrulha.
	 *
	 * @param brain o cérebro
	 */
	private void finish(JnpcBrain brain) {
		brain.resumeBehavior(this.returnTo);
	}

	// ------------------------------------------------------------------------------------------
	// Informações
	// ------------------------------------------------------------------------------------------

	/**
	 * Quebrar folhas e plantar cansam como trabalho (ver JnpcHunger).
	 *
	 * @return {@link Workload#WORK}
	 */
	@Override
	public Workload workload() {
		return Workload.WORK;
	}

	/**
	 * Texto para o /istillhere list.
	 *
	 * @return a descrição
	 */
	@Override
	public String describe() {
		String doing = this.phase == Phase.PLANTING ? "replantando a árvore" : "quebrando folhas para ganhar mudas";
		return doing + " (" + this.leavesBroken + " folhas)";
	}
}
