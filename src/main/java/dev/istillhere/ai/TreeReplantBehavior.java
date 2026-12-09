/*
 * TreeReplantBehavior.java: depois de cortar uma árvore na patrulha (GatherBehavior no modo árvore),
 * o JNPC quebra as folhas soltas que alcança, para ganhar mudas, e replanta a árvore no lugar do
 * tronco. Depois volta à patrulha.
 *
 * REGRAS (decisões do usuário na Fase 3, etapa 6, e no fechamento da Fase 3):
 *  - FOLHAS: só as naturais (persistent=false) e "soltas": as que ficaram sem tronco por perto
 *    (distância 7, a mesma em que o jogo as faz cair sozinhas). Folhas de árvores vizinhas em pé
 *    nunca são quebradas para ganhar mudas. Primeiro as que o JNPC alcança do chão; depois, as mais
 *    altas, de cima de UMA torre de blocos (PillarClimb, etapa 9e, até a altura de torre dos troncos,
 *    gather.max_tree_pillar_height). A busca vai até gather.leaf_max_height + a torre comum acima da
 *    base, ou até leaf_spread acima do tronco mais alto, o que for mais alto (copa das árvores altas). Quebradas com enxada ou com a mão, nunca com tesoura (BlockBreaker).
 *  - SEM MUDA: se as folhas soltas não derem nenhuma muda desta árvore, o replantio é pulado.
 *  - TRONCOS ALTOS: já foram cortados antes, pelo GatherBehavior, de cima de uma torre de blocos.
 *  - QUAL MUDA: a que caiu das folhas DESTA árvore (o JNPC compara a bolsa antes e depois de cada
 *    folha). Se caíram mudas de mais de uma espécie (folhas soltas de uma árvore vizinha já cortada
 *    no meio da copa), vale a muda do TIPO DE FOLHA mais quebrado: o da copa desta árvore. Assim um carvalho é replantado com muda de carvalho, sem lista de árvores no código; e
 *    árvores de outros mods funcionam sozinhas. Sem muda desta árvore, não replanta (só avisa no log).
 *  - ONDE: no lugar do tronco de baixo. Árvore 2x2 (carvalho escuro, pinheiro e selva gigantes)
 *    precisa de 4 mudas: com 4, planta as 4. Com menos, NÃO planta: reserva o replantio
 *    (PendingReplant, gravado na ficha) e guarda as mudas na bolsa (o depósito não as leva). Quando a
 *    bolsa tiver 4 mudas dessa espécie, a patrulha volta e planta (construtor com PendingReplant).
 *  - SÓ AS FOLHAS NECESSÁRIAS (Fase 5, pedido do usuário): numa árvore 2x2, assim que a bolsa tem as
 *    4 mudas desta árvore, o JNPC para de quebrar folhas e planta. Sem mudas suficientes e sem mais
 *    folhas ao alcance, ignora o resto da copa (as folhas somem sozinhas).
 *  - PINHEIRO GIGANTE NUNCA (Fase 5, pedido do usuário): o 2x2 de muda de pinheiro cresce como
 *    pinheiro gigante, que espalha podzol no chão em volta. Mudas da tag de item
 *    i_still_here:jnpc_no_square_replant nunca são plantadas em 2x2 (nem reservadas): o JNPC junta as
 *    4 mudas (vão para a bolsa) e volta à patrulha. O pinheiro comum 1x1 continua sendo replantado.
 *  - COMO UM JOGADOR: planta pelo clique normal (Planting.plantFromBag: claims e eventos valem).
 *
 * LIMITES: a fase das folhas dura no máximo gather.leaves_max_seconds (o JNPC não fica preso numa copa
 * difícil); bolsa cheia encerra as folhas e passa ao replantio (que libera espaço).
 *
 * Não é gravado na ficha: depois de um reinício, o JNPC simplesmente volta à patrulha.
 *
 * CONEXÕES: criado pelo GatherBehavior.finish no modo árvore; usa BlockBreaker, BlockReach,
 * JnpcNavigator, ExpeditionBag, Planting e PillarClimb; no fim chama JnpcBrain.resumeBehavior(patrulha).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.PendingReplant;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Comportamento "folhas para mudas e replantio" depois de cortar uma árvore na patrulha.
 */
public class TreeReplantBehavior implements JnpcBehavior {

	/**
	 * Tag de ITEM com as mudas que nunca são plantadas em 2x2 (data/i_still_here/tags/item/
	 * jnpc_no_square_replant.json; padrão: muda de pinheiro, porque o pinheiro gigante espalha podzol).
	 * O host pode pôr mudas de outros mods aqui por datapack.
	 */
	public static final TagKey<Item> NO_SQUARE_REPLANT = TagKey.create(Registries.ITEM,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_no_square_replant"));

	/**
	 * Espera (ticks) antes de examinar as folhas. Ao sair o último tronco, o jogo recalcula a
	 * "distância até um tronco" das folhas aos poucos (um passo por tick); 10 ticks = 0,5 s bastam
	 * para a copa inteira ficar marcada como solta.
	 */
	private static final int SETTLE_TICKS = 10;

	/** Tempo máximo (ticks) para chegar a uma folha ou ao lugar da muda. 200 ticks = 10 s. */
	private static final int TARGET_TIMEOUT_TICKS = 200;

	/** Distância (blocos) até o ponto de chegada que o navegador aceita como "chegou". */
	private static final int APPROACH_ACCURACY = 1;

	/**
	 * Folha mais alta (blocos acima da base da árvore) que o JNPC ainda tenta alcançar do chão. As mais
	 * altas vão direto para a torre, sem tentar andar até elas. Achado nos testes das árvores de mods
	 * (2026-12-08): numa copa alta (kapok) o JNPC gastava os 60 s de gather.leaves_max_seconds tentando
	 * andar até folhas fora de alcance e nunca chegava à torre. 5 = os olhos (1,6) + o alcance do braço
	 * (cerca de 4,5), arredondado para baixo.
	 */
	private static final int GROUND_LEAF_HEIGHT = 5;

	/** Mudas que uma árvore 2x2 precisa (uma em cada quadrado do tronco). */
	private static final int SQUARE_SAPLINGS = PendingReplant.SQUARE_SAPLINGS;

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
		/** Usando a torre de blocos para as folhas altas (indo, subindo, quebrando ou descendo). */
		PILLAR,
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
	 * O replantio reservado que este comportamento está fazendo (só no modo "voltar para plantar"),
	 * ou {@code null} depois de cortar uma árvore.
	 */
	private final @Nullable PendingReplant pending;

	/** Folhas que deram errado (inalcançáveis): não são tentadas de novo. */
	private final Set<BlockPos> skippedLeaves = new HashSet<>();

	/** Mudas que caíram das folhas desta árvore, na ordem em que apareceram. */
	private final Set<Item> treeSaplings = new LinkedHashSet<>();

	/** Quantas folhas de cada tipo (bloco) o JNPC quebrou nesta árvore. */
	private final Map<Block, Integer> leafCounts = new HashMap<>();

	/** De que tipo de folha caiu cada muda (a primeira vez que ela apareceu). */
	private final Map<Item, Block> saplingSource = new HashMap<>();

	/** O tipo da folha sendo quebrada agora. */
	private @Nullable Block leafBlock;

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

	/** Todas as folhas soltas achadas no começo (a torre procura entre elas). */
	private final List<BlockPos> allLeaves = new ArrayList<>();

	/** {@code true} depois que a torre de blocos foi tentada (uma só por árvore). */
	private boolean pillarUsed;

	/** Folhas que deram errado lá de cima da torre (não são tentadas de novo). */
	private final Set<BlockPos> pillarBadLeaves = new HashSet<>();

	/**
	 * A patrulha a retomar no fim do replantio (ver JnpcBehavior.resumesTo).
	 *
	 * @return a patrulha
	 */
	@Override
	public JnpcBehavior resumesTo() {
		return this.returnTo;
	}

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
		this.pending = null;
	}

	/**
	 * Cria o comportamento no modo "voltar para plantar" um replantio 2x2 reservado (a bolsa já tem as
	 * 4 mudas). Começa direto no replantio, sem folhas. Chamado pela patrulha.
	 *
	 * @param pending  o replantio reservado
	 * @param returnTo o comportamento a retomar no fim (a patrulha)
	 */
	TreeReplantBehavior(PendingReplant pending, JnpcBehavior returnTo) {
		this.cutLogs = new HashSet<>(pending.spots());
		this.returnTo = returnTo;
		this.bases = findBases(this.cutLogs);
		this.pending = pending;
		this.treeSaplings.add(pending.sapling());
		this.phase = Phase.PLANTING;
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
			case PILLAR -> this.tickPillar(brain);
			case PLANTING -> this.tickPlanting(brain);
		}
	}

	// ------------------------------------------------------------------------------------------
	// Folhas
	// ------------------------------------------------------------------------------------------

	/**
	 * Acha as folhas soltas em volta dos troncos cortados: até gather.leaf_max_height + a torre comum acima
	 * da base, ou até leaf_spread acima do tronco cortado mais alto (o que for mais alto).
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
		int maxLogY = baseY;
		for (BlockPos log : this.cutLogs) {
			minX = Math.min(minX, log.getX());
			maxX = Math.max(maxX, log.getX());
			minZ = Math.min(minZ, log.getZ());
			maxZ = Math.max(maxZ, log.getZ());
			maxLogY = Math.max(maxLogY, log.getY());
		}
		int spread = IStillHereConfig.GATHER_LEAF_SPREAD.get();
		// Topo da busca: o mais alto entre (a) a regra antiga, base + leaf_max_height + torre comum, e
		// (b) o tronco cortado mais alto + leaf_spread (a copa fica em volta e acima dos últimos troncos).
		// Achado nos testes das árvores de mods (2026-12-08): só com (a), a copa das árvores altas ficava
		// acima da busca e o JNPC achava que não havia folhas, com muitas ainda à vista.
		int top = Math.max(baseY + IStillHereConfig.GATHER_LEAF_MAX_HEIGHT.get() + PillarClimb.maxHeight(), maxLogY + spread);
		for (BlockPos pos : BlockPos.betweenClosed(minX - spread, baseY, minZ - spread, maxX + spread, top, maxZ + spread)) {
			BlockState state = BlockReach.loadedState(level, pos);
			if (state != null && isLooseLeaf(level, pos, state)) {
				this.leaves.add(pos.immutable()); // betweenClosed reaproveita o mesmo objeto
			}
		}
		this.allLeaves.addAll(this.leaves);
		IStillHere.LOGGER.info("Tree replant: {} loose leaf block(s) found around the cut logs", this.leaves.size());
	}

	/**
	 * Diz se um bloco é uma folha natural solta. Folha comum (com a propriedade "distance"): sem tronco
	 * a até 6 blocos, o jogo a faria cair sozinha; folhas de uma árvore vizinha em pé têm distância
	 * menor e ficam. Folha de mod que não seca (sem "distance", ex.: Joshua Leaves do Regions
	 * Unexplored): solta se não há tronco encostado nela (nem na diagonal), porque essas folhas ficam
	 * grudadas nos troncos da própria árvore.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @param state o bloco
	 * @return {@code true} se é folha natural solta
	 */
	private static boolean isLooseLeaf(ServerLevel level, BlockPos pos, BlockState state) {
		if (!GatherBehavior.isNaturalLeaves(state)) {
			return false;
		}
		if (state.hasProperty(LeavesBlock.DISTANCE)) {
			return state.getValue(LeavesBlock.DISTANCE) >= LeavesBlock.DECAY_DISTANCE;
		}
		for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
			BlockState nearState = BlockReach.loadedState(level, near);
			if (nearState != null && nearState.is(BlockTags.LOGS)) {
				return false; // ainda presa a um tronco (de outra árvore em pé)
			}
		}
		return true;
	}

	/**
	 * Escolhe a folha mais próxima que ainda vale; sem folhas (ou sem tempo, ou com a bolsa cheia),
	 * passa ao replantio.
	 *
	 * @param brain o cérebro
	 */
	private void chooseLeaf(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		if (this.ticks > IStillHereConfig.ticks(IStillHereConfig.GATHER_LEAVES_MAX_SECONDS) || ExpeditionBag.of(jnpc).isFull()) {
			this.startPlanting(brain);
			return;
		}
		// Árvore 2x2 com as 4 mudas já na bolsa: chega de folhas (pedido do usuário: só as necessárias).
		if (this.isSquare() && this.hasEnoughSaplings(jnpc)) {
			this.startPlanting(brain);
			return;
		}
		BlockPos next = null;
		while (next == null && !this.leaves.isEmpty()) {
			BlockPos nearest = this.leaves.stream().min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(jnpc.position()))).get();
			this.leaves.remove(nearest);
			if (!this.isLeafValid(jnpc, nearest)) {
				continue;
			}
			if (nearest.getY() > this.bases.get(0).getY() + GROUND_LEAF_HEIGHT) {
				// Alta demais para o chão: fica para a torre (tryStartPillar usa skippedLeaves).
				this.skippedLeaves.add(nearest);
				continue;
			}
			next = nearest;
		}
		if (next == null) {
			// Acabaram as folhas que dá para alcançar do chão: uma torre para as mais altas, se ajudar.
			if (!this.pillarUsed && this.tryStartPillar(brain)) {
				return;
			}
			this.startPlanting(brain); // acabaram as folhas soltas
			return;
		}
		this.target = next;
		this.walkTicks = 0;
		if (BlockReach.canHitSafely(jnpc, next)) {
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
		return state != null && !this.skippedLeaves.contains(pos) && isLooseLeaf(jnpc.level(), pos, state)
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
		if (BlockReach.canHitSafely(jnpc, pos)) {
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
		this.leafBlock = brain.jnpc().level().getBlockState(pos).getBlock();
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
		// De cima da torre, o resultado volta para tickPillar (que escolhe a próxima folha de lá).
		boolean onPillar = brain.pillar().isActive() && brain.pillar().owner() == this;
		this.phase = onPillar ? Phase.PILLAR : Phase.CHOOSING_LEAF;
		if (onPillar && breaker.outcome() != BlockBreaker.Outcome.DONE) {
			this.pillarBadLeaves.add(done);
			return;
		}
		switch (breaker.outcome()) {
			case DONE -> {
				this.leavesBroken++;
				if (this.leafBlock != null) {
					this.leafCounts.merge(this.leafBlock, 1, Integer::sum);
				}
				// Os drops já estão na bolsa: o BlockDropsEvent roda durante a quebra, no mesmo tick.
				Map<Item, Integer> after = countSaplings(brain.jnpc());
				for (Map.Entry<Item, Integer> entry : after.entrySet()) {
					if (entry.getValue() > this.saplingsBefore.getOrDefault(entry.getKey(), 0)) {
						this.treeSaplings.add(entry.getKey());
						if (this.leafBlock != null) {
							this.saplingSource.putIfAbsent(entry.getKey(), this.leafBlock);
						}
					}
				}
			}
			case CANCELLED -> this.leaves.add(done); // uma luta interrompeu: tenta de novo depois
			default -> this.skippedLeaves.add(done);
		}
	}

	/**
	 * Tenta começar a torre de blocos (uma por árvore) para a folha solta mais baixa que o JNPC não
	 * alcançou do chão e que uma torre alcançaria.
	 *
	 * @param brain o cérebro
	 * @return {@code true} se a torre começou (a fase passa a ser PILLAR)
	 */
	private boolean tryStartPillar(JnpcBrain brain) {
		this.pillarUsed = true;
		JnpcPlayer jnpc = brain.jnpc();
		if (this.ticks > IStillHereConfig.ticks(IStillHereConfig.GATHER_LEAVES_MAX_SECONDS) || ExpeditionBag.of(jnpc).isFull() || PillarClimb.maxTreeHeight() <= 0) {
			return false;
		}
		List<BlockPos> high = new ArrayList<>();
		for (BlockPos pos : this.skippedLeaves) {
			BlockState state = BlockReach.loadedState(jnpc.level(), pos);
			if (state != null && isLooseLeaf(jnpc.level(), pos, state)) {
				high.add(pos);
			}
		}
		high.sort(Comparator.comparingInt(BlockPos::getY));
		for (BlockPos leaf : high) {
			// Folhas: precisa vê-las do topo (o JNPC não abre caminho em outras folhas para ganhar mudas).
			// A torre pode subir até a altura de troncos (gather.max_tree_pillar_height), para alcançar a
			// copa das árvores altas, que ficou acima da altura comum (gather.max_pillar_height).
			for (PillarClimb.Plan plan : PillarClimb.plansFor(jnpc, leaf, true, PillarClimb.maxTreeHeight())) {
				if (brain.pillar().begin(plan, this)) {
					this.phase = Phase.PILLAR;
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Um tick com a torre: espera ela ficar pronta; no topo, quebra a folha solta mais perto que
	 * alcança, ou sobe mais, ou desce. Depois de descer, volta à escolha normal (que passa ao
	 * replantio, porque a torre só é usada uma vez).
	 *
	 * @param brain o cérebro
	 */
	private void tickPillar(JnpcBrain brain) {
		PillarClimb pillar = brain.pillar();
		switch (pillar.tick()) {
			case WORKING -> {
			}
			case FAILED, DONE -> this.phase = Phase.CHOOSING_LEAF;
			case READY -> {
				JnpcPlayer jnpc = brain.jnpc();
				if (this.ticks > IStillHereConfig.ticks(IStillHereConfig.GATHER_LEAVES_MAX_SECONDS) || ExpeditionBag.of(jnpc).isFull()) {
					pillar.descend();
					return;
				}
				BlockPos best = null;
				int higher = 0;
				for (BlockPos pos : this.allLeaves) {
					BlockState state = BlockReach.loadedState(jnpc.level(), pos);
					if (state == null || !isLooseLeaf(jnpc.level(), pos, state) || this.pillarBadLeaves.contains(pos) || !BlockBreaker.canBreak(jnpc, state)) {
						continue;
					}
					if (BlockReach.canHitSafely(jnpc, pos)) {
						if (best == null || pos.distToCenterSqr(jnpc.getEyePosition()) < best.distToCenterSqr(jnpc.getEyePosition())) {
							best = pos;
						}
					} else {
						int height = pillar.heightToReach(pos);
						if (height > 0 && (higher == 0 || height < higher)) {
							higher = height;
						}
					}
				}
				if (best != null) {
					this.startBreakingLeaf(brain, best);
				} else if (higher > 0) {
					pillar.raiseTo(higher);
				} else {
					pillar.descend();
				}
			}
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
		Item sapling = this.chooseSapling(brain.jnpc());
		if (this.bases.isEmpty() || sapling == null) {
			IStillHere.LOGGER.info("JNPC of {} broke {} leaf block(s) but has no sapling from this tree: replant skipped",
					brain.jnpc().getPlainTextName(), this.leavesBroken);
			this.finish(brain);
			return;
		}
		if (this.isSquare() && new ItemStack(sapling).is(NO_SQUARE_REPLANT)) {
			// Pinheiro gigante (ou outra muda da tag): nunca planta nem reserva; as mudas ficam na bolsa.
			IStillHere.LOGGER.info("JNPC of {} kept {} {} from a 2x2 tree at {}: this tree is never replanted (tag {})",
					brain.jnpc().getPlainTextName(), countSaplings(brain.jnpc()).getOrDefault(sapling, 0),
					new ItemStack(sapling).getHoverName().getString(), this.bases.get(0).toShortString(), "i_still_here:jnpc_no_square_replant");
			this.finish(brain);
			return;
		}
		if (this.isSquare() && !this.hasEnoughSaplings(brain.jnpc())) {
			// 2x2 sem as 4 mudas: reserva o lugar e guarda as mudas até juntar 4 (decisão do usuário).
			brain.addPendingReplant(new PendingReplant(List.copyOf(this.bases), sapling));
			IStillHere.LOGGER.info("JNPC of {} has {} {} for a 2x2 tree at {}: replant reserved until it has {}",
					brain.jnpc().getPlainTextName(), countSaplings(brain.jnpc()).getOrDefault(sapling, 0),
					new ItemStack(sapling).getHoverName().getString(), this.bases.get(0).toShortString(), SQUARE_SAPLINGS);
			this.finish(brain);
			return;
		}
		this.walkTicks = 0;
		this.phase = Phase.PLANTING;
		brain.navigator().moveTo(this.bases.get(0), APPROACH_ACCURACY, false);
	}

	/**
	 * As mudas desta árvore, da mais provável para a menos: primeiro a do tipo de folha mais quebrado
	 * (a copa desta árvore), depois as outras na ordem em que caíram.
	 *
	 * @return as mudas em ordem de preferência
	 */
	private List<Item> saplingsByPreference() {
		List<Item> ordered = new ArrayList<>(this.treeSaplings);
		// sort é "estável": empate mantém a ordem em que caíram.
		ordered.sort(Comparator.comparingInt((Item sapling) -> {
			Block source = this.saplingSource.get(sapling);
			return source != null ? this.leafCounts.getOrDefault(source, 0) : 0;
		}).reversed());
		return ordered;
	}

	/**
	 * Escolhe a muda: a preferida (ver saplingsByPreference) que ainda está na bolsa.
	 *
	 * @param jnpc o JNPC
	 * @return o item da muda, ou {@code null} se não há
	 */
	private @Nullable Item chooseSapling(JnpcPlayer jnpc) {
		Map<Item, Integer> inBag = countSaplings(jnpc);
		for (Item sapling : this.saplingsByPreference()) {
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
		// Só a muda escolhida conta: uma 2x2 de carvalho escuro não vira 2x2 de outra espécie.
		Item sapling = this.chooseSapling(jnpc);
		int needed = this.isSquare() ? SQUARE_SAPLINGS : 1;
		return sapling != null && countSaplings(jnpc).getOrDefault(sapling, 0) >= needed;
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
		if (this.pending != null) {
			// Feito ou não (o lugar pode ter sido ocupado), a reserva acaba: não tenta para sempre.
			brain.removePendingReplant(this.pending);
		}
		int have = sapling != null ? countSaplings(jnpc).getOrDefault(sapling, 0) : 0;
		boolean forbidden = this.isSquare() && sapling != null && new ItemStack(sapling).is(NO_SQUARE_REPLANT);
		if (sapling != null && !forbidden && (!this.isSquare() || have >= SQUARE_SAPLINGS)) {
			// 2x2: as 4 mudas. Árvore comum: 1, no lugar do tronco.
			List<BlockPos> spots = this.isSquare() ? this.bases : List.of(first);
			int planted = 0;
			for (BlockPos spot : spots) {
				if (Planting.plantFromBag(jnpc, spot, stack -> stack.is(sapling)) == Planting.Result.PLANTED) {
					planted++;
				}
			}
			if (planted == 0) {
				// Nenhuma pegou: o chão recusou a muda (ex.: muda de mod que só nasce num solo da própria
				// dimensão). As mudas continuam na bolsa; nada se perde.
				IStillHere.LOGGER.info("JNPC of {} could not plant {} at {}: the ground refused it ({} leaf block(s) broken)",
						jnpc.getPlainTextName(), new ItemStack(sapling).getHoverName().getString(), first.toShortString(), this.leavesBroken);
			} else {
				IStillHere.LOGGER.info("JNPC of {} replanted {} {} at {} ({} leaf block(s) broken)", jnpc.getPlainTextName(), planted,
						new ItemStack(sapling).getHoverName().getString(), first.toShortString(), this.leavesBroken);
			}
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
		String doing = this.pending != null ? "voltando para replantar uma árvore 2x2"
				: this.phase == Phase.PLANTING ? "replantando a árvore"
				: this.phase == Phase.PILLAR ? "quebrando folhas para ganhar mudas, numa torre de blocos"
				: "quebrando folhas para ganhar mudas";
		return doing + " (" + this.leavesBroken + " folhas)";
	}
}
