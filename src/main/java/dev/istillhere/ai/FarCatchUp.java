/*
 * FarCatchUp.java: a colheita e as árvores que a patrulha teria feito longe, aplicadas DE VERDADE quando
 * o JNPC volta ao mundo (Fase 4, etapa 6c).
 *
 * DECISÃO DO USUÁRIO (2026-12-06): longe, a patrulha não quebra nada (os chunks estão descarregados).
 * Quando o JNPC volta ao mundo (um jogador chegou perto), ele "colhe e replanta as árvores no mesmo
 * lugar, sem a necessidade de simular toda a quebra da árvore", em ritmo acelerado para não pesar no
 * chunk que acabou de carregar. A colheita das plantações também é de verdade (o crescimento das
 * plantas fica com o jogo: com o chunk descarregado nada cresce, então só há o que amadureceu enquanto
 * alguém estava por perto).
 *
 * COMO FUNCIONA:
 *  1. O JnpcManager entrega ao cérebro o tempo de trabalho da patrulha longe (FarClock: taskTicks).
 *  2. No primeiro tick da patrulha, este arquivo procura de uma vez, no cubo da patrulha em volta da
 *     base, as plantas prontas (as mesmas regras da HarvestWork) e as árvores naturais (tronco de baixo
 *     sobre solo de árvore (tag jnpc_tree_soil), ligado a folhas naturais).
 *  3. Primeiro as plantas, depois as árvores, da mais perto da base para a mais longe. Cada bloco
 *     custa o tempo de quebra com a ferramenta (a conta do jogo, FarWork.digTicks) e cada planta ou
 *     árvore mais far.walk_seconds_per_block de caminhada. Sem multiplicador: é trabalho de verdade,
 *     nada sai do nada.
 *  4. PLANTAS: no máximo far.blocks_per_tick por tick, pela quebra acelerada do BlockBreaker
 *     (clique esquerdo e gameMode.destroyBlock: claims e o evento de quebra valem; drops na bolsa). O
 *     JNPC NÃO anda até a planta ou a árvore.
 *  5. ÁRVORE (ajuste 6c.5 da Fase 5, decisões do usuário): sai sem quebra animada (startRemoval): os
 *     troncos ligados (inclusive na diagonal) e as folhas naturais da copa dela (as ligadas aos
 *     troncos, folha a folha, sem passar para folhas encostadas no tronco de outra árvore). Antes, a
 *     permissão de todos os blocos (claims); um recusado = a árvore fica de pé. Os itens vão para a
 *     bolsa como se o jogador tivesse colhido a árvore. FILA contra lag: no máximo far.trees_per_tick
 *     árvores inteiras por tick; árvore grande (mais de far.big_tree_blocks blocos) some aos poucos,
 *     far.big_tree_blocks_per_tick blocos por tick. A muda é a que mais caiu dessas folhas e é
 *     plantada no lugar do tronco de baixo pelo clique normal (Planting). Árvore 2x2 precisa de 4
 *     mudas; com menos, não planta (as mudas ficam na bolsa).
 *  6. Para quando acaba o tempo, a lista ou o espaço da bolsa. O resto da patrulha segue normal.
 *
 * Com fome ("sem comida") as árvores ficam de fora, como ao vivo. Na entrada do JOGADOR (o JNPC não volta
 * ao mundo), nada disso acontece: as plantas e as árvores ficam para ele.
 *
 * CONEXÕES: criado pela PatrolBehavior (um por patrulha); usa BlockBreaker.breakInstantly,
 * HarvestWork (regras e replantio), GatherBehavior (árvore natural), Planting e FarWork.digTicks.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.DropClaims;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.FarWork;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.gamerules.GameRules;
import org.jetbrains.annotations.Nullable;

/**
 * Aplica no mundo a colheita e as árvores da patrulha longe.
 */
public class FarCatchUp {

	/** Ticks em um segundo. */
	private static final double TICKS_PER_SECOND = 20.0;

	/** Máximo de troncos de uma árvore (o mesmo limite do GatherBehavior.MAX_TREE_LOGS). */
	private static final int MAX_TREE_LOGS = 256;

	/** Máximo de folhas quebradas de uma árvore (uma copa grande de carvalho escuro tem umas 200). */
	private static final int MAX_TREE_LEAVES = 400;

	/**
	 * Distância (em passos de folha a folha) até onde a copa é seguida a partir dos troncos. 6 é a
	 * distância em que o jogo ainda considera uma folha "presa" a um tronco (LeavesBlock: até 7).
	 */
	private static final int LEAF_REACH = 6;

	/** Uma planta ou uma árvore a fazer. */
	private record Target(BlockPos pos, boolean tree) {
	}

	/** O que falta fazer, do mais perto da base para o mais longe (null = ainda não procurou). */
	private @Nullable ArrayDeque<Target> targets;

	/** Troncos de baixo da árvore atual (onde plantar). */
	private final List<BlockPos> treeBases = new ArrayList<>();

	/**
	 * Blocos da árvore GRANDE em andamento que ainda faltam sair (folhas primeiro, depois troncos);
	 * vazia = nenhuma árvore grande em andamento. Ver far.big_tree_blocks.
	 * Fica só na memória: se o JNPC sai do mundo no meio, o resto da árvore fica de pé (decisão
	 * confirmada pelo usuário). TODO(fase6): avisar o jogador dessa árvore pela metade no Diário de Expedição.
	 */
	private final ArrayDeque<BlockPos> bigTree = new ArrayDeque<>();

	/** Folhas da árvore em andamento (para contar as mudas que caem delas). */
	private final Set<BlockPos> treeLeaves = new HashSet<>();

	/** Mudas que caíram das folhas da árvore em andamento (item → quantidade). */
	private final Map<Item, Integer> treeSaplings = new HashMap<>();

	/** Contas para o log do fim. */
	private int crops;
	private int trees;
	private int blocks;

	/**
	 * Um tick: faz até far.blocks_per_tick blocos. Chamado pela patrulha antes da colheita normal,
	 * enquanto o cérebro tiver tempo de trabalho longe para gastar.
	 *
	 * @param brain  o cérebro
	 * @param radius o raio da patrulha
	 * @return {@code true} se usou o tick (a patrulha não faz mais nada neste tick)
	 */
	public boolean tick(JnpcBrain brain, int radius) {
		JnpcPlayer jnpc = brain.jnpc();
		// Árvore grande em andamento (já paga e com a permissão conferida): continua sumindo aos poucos,
		// mesmo que o tempo de trabalho longe já tenha acabado. Nada mais acontece neste tick.
		if (!this.bigTree.isEmpty()) {
			this.continueBigTree(jnpc);
			return true;
		}
		if (brain.farCatchUpTicks() <= 0.0) {
			return false;
		}
		HomePoint home = brain.home();
		if (home.level() != jnpc.level()) {
			this.finish(brain, "the base is in another dimension");
			return false;
		}
		if (this.targets == null) {
			this.targets = this.scan(jnpc.level(), home.blockPos(), radius, !brain.hunger().isStarving());
			IStillHere.LOGGER.info("JNPC of {} is catching up its far patrol ({} s of work): {} target(s) in the area",
					jnpc.getPlainTextName(), Math.round(brain.farCatchUpTicks() / TICKS_PER_SECOND), this.targets.size());
		}
		double walk = IStillHereConfig.FAR_WALK_SECONDS_PER_BLOCK.get() * TICKS_PER_SECOND;
		int budget = IStillHereConfig.FAR_BLOCKS_PER_TICK.get();
		int treesLeft = IStillHereConfig.FAR_TREES_PER_TICK.get(); // fila das árvores: no máximo N por tick
		while (budget > 0 && treesLeft > 0) {
			if (ExpeditionBag.of(jnpc).isFull()) {
				this.finish(brain, "bag full");
				return false;
			}
			Target next = this.targets.poll();
			if (next == null) {
				this.finish(brain, "nothing left in the area");
				return budget < IStillHereConfig.FAR_BLOCKS_PER_TICK.get();
			}
			if (brain.farCatchUpTicks() < walk) {
				this.finish(brain, "time over");
				return true;
			}
			brain.spendFarCatchUpTicks(walk); // a caminhada até a planta ou a árvore
			if (next.tree()) {
				if (!this.startTree(brain, next.pos())) {
					this.finish(brain, "time over");
					return true;
				}
				treesLeft--;
				if (!this.bigTree.isEmpty()) {
					return true; // árvore grande: some aos poucos nos próximos ticks, sozinha
				}
			} else if (this.harvest(brain, next.pos())) {
				budget--;
			}
		}
		return true;
	}

	/**
	 * Colhe uma planta pronta: as frutas com o botão direito; o resto quebrado (cana, bambu e cacto
	 * com a coluna de cima reservada para a bolsa) e as plantações replantadas.
	 *
	 * @param brain o cérebro
	 * @param pos   a planta
	 * @return {@code true} se colheu
	 */
	private boolean harvest(JnpcBrain brain, BlockPos pos) {
		JnpcPlayer jnpc = brain.jnpc();
		ServerLevel level = jnpc.level();
		BlockState state = level.getBlockState(pos);
		if (!HarvestWork.isReady(level, pos, state)) {
			return false; // mudou desde a busca
		}
		if (state.is(HarvestWork.PICKABLE_PLANTS)) {
			if (PlantPicking.pick(jnpc, pos)) {
				this.crops++;
				return true;
			}
			return false;
		}
		if (state.is(HarvestWork.TALL_PLANTS)) {
			DropClaims.claimColumn(jnpc, pos);
		}
		if (!this.breakPaid(brain, pos)) {
			return false;
		}
		this.crops++;
		if (state.is(HarvestWork.CROPS)) {
			HarvestWork.replantCrop(jnpc, pos, state);
		}
		return true;
	}

	/**
	 * Quebra um bloco pagando o tempo de quebra (se ainda houver tempo).
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 * @return {@code true} se quebrou
	 */
	private boolean breakPaid(JnpcBrain brain, BlockPos pos) {
		JnpcPlayer jnpc = brain.jnpc();
		ServerLevel level = jnpc.level();
		BlockState state = level.getBlockState(pos);
		ItemStack tool = BlockBreaker.toolFor(jnpc, state, false);
		double dig = tool == null ? -1.0 : FarWork.digTicks(jnpc, level, pos, state, tool);
		if (dig < 0.0 || brain.farCatchUpTicks() < dig) {
			brain.spendFarCatchUpTicks(Math.max(0.0, dig)); // sem tempo para este: o que sobrou acaba aqui
			return false;
		}
		brain.spendFarCatchUpTicks(dig);
		if (!BlockBreaker.breakInstantly(jnpc, pos, false)) {
			return false; // recusado (claim, evento cancelado) ou sem ferramenta
		}
		this.blocks++;
		return true;
	}

	/**
	 * Começa uma árvore: monta a lista de troncos (busca em largura, inclusive na diagonal) e depois a
	 * das folhas naturais da copa (ver o cabeçalho). A árvore inteira é paga AGORA (soma do tempo de
	 * quebra de todos os blocos): assim ela nunca fica pela metade, sem replantio, por falta de tempo.
	 *
	 * @param brain o cérebro (o tempo de trabalho longe)
	 * @param base  o tronco de baixo
	 * @return {@code false} se não há tempo para a árvore inteira (o trabalho acaba)
	 */
	private boolean startTree(JnpcBrain brain, BlockPos base) {
		JnpcPlayer jnpc = brain.jnpc();
		ServerLevel level = jnpc.level();
		if (!level.getBlockState(base).is(BlockTags.LOGS)) {
			return true; // já cortada (outra árvore misturada): segue para a próxima
		}
		Set<BlockPos> logs = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		logs.add(base);
		queue.add(base);
		while (!queue.isEmpty() && logs.size() < MAX_TREE_LOGS) {
			BlockPos log = queue.poll();
			for (BlockPos near : BlockPos.betweenClosed(log.offset(-1, -1, -1), log.offset(1, 1, 1))) {
				BlockState state = BlockReach.loadedState(level, near);
				if (state != null && state.is(BlockTags.LOGS) && !logs.contains(near)) {
					BlockPos copy = near.immutable(); // betweenClosed reaproveita o mesmo objeto
					logs.add(copy);
					queue.add(copy);
				}
			}
		}
		// Folhas da copa: a partir das encostadas nos troncos, folha a folha (só nas 6 faces), até
		// LEAF_REACH passos. Uma folha encostada num tronco que NÃO é desta árvore é de outra árvore em
		// pé: não é quebrada nem seguida.
		Set<BlockPos> leaves = new HashSet<>();
		ArrayDeque<BlockPos> leafQueue = new ArrayDeque<>();
		Map<BlockPos, Integer> steps = new HashMap<>();
		for (BlockPos log : logs) {
			for (Direction direction : Direction.values()) {
				BlockPos side = log.relative(direction);
				if (this.isOwnLeaf(level, side, logs) && leaves.add(side)) {
					leafQueue.add(side);
					steps.put(side, 1);
				}
			}
		}
		while (!leafQueue.isEmpty() && leaves.size() < MAX_TREE_LEAVES) {
			BlockPos leaf = leafQueue.poll();
			int step = steps.get(leaf);
			if (step >= LEAF_REACH) {
				continue;
			}
			for (Direction direction : Direction.values()) {
				BlockPos side = leaf.relative(direction);
				if (!leaves.contains(side) && this.isOwnLeaf(level, side, logs)) {
					leaves.add(side);
					leafQueue.add(side);
					steps.put(side, step + 1);
				}
			}
		}
		// Troncos de baixo para cima (o primeiro é a base, usada no log); as folhas vêm depois dos troncos.
		List<BlockPos> logList = new ArrayList<>(logs);
		logList.sort(Comparator.comparingInt(BlockPos::getY));
		int baseY = logList.get(0).getY();
		this.treeBases.clear();
		for (BlockPos log : logList) {
			BlockState below = BlockReach.loadedState(level, log.below());
			if (log.getY() == baseY && below != null && below.is(HarvestWork.TREE_SOIL)) {
				this.treeBases.add(log);
			}
		}
		double cost = 0.0;
		List<BlockPos> all = new ArrayList<>(logList);
		all.addAll(leaves);
		for (BlockPos pos : all) {
			BlockState state = level.getBlockState(pos);
			ItemStack tool = BlockBreaker.toolFor(jnpc, state, false);
			double dig = tool == null ? -1.0 : FarWork.digTicks(jnpc, level, pos, state, tool);
			cost += Math.max(0.0, dig); // sem ferramenta para um bloco: ele não sai e não custa
		}
		if (brain.farCatchUpTicks() < cost) {
			return false;
		}
		brain.spendFarCatchUpTicks(cost);
		// O tempo é gasto mesmo se a árvore for recusada (o JNPC "foi até lá e tentou").
		if (this.startRemoval(jnpc, logList, leaves)) {
			this.trees++;
		}
		return true;
	}

	/**
	 * Continua uma árvore grande: tira até far.big_tree_blocks_per_tick blocos e, quando ela acaba,
	 * planta a muda.
	 *
	 * @param jnpc o JNPC
	 */
	private void continueBigTree(JnpcPlayer jnpc) {
		int budget = IStillHereConfig.FAR_BIG_TREE_BLOCKS_PER_TICK.get();
		while (budget-- > 0 && !this.bigTree.isEmpty()) {
			this.removeTreeBlock(jnpc, this.bigTree.poll());
		}
		if (this.bigTree.isEmpty()) {
			this.plantTree(jnpc, this.treeSaplings);
		}
	}

	/**
	 * Ajuste 6c.5 (Fase 5, decisões do usuário): tira a árvore e põe na bolsa o que ela daria, "como
	 * se o jogador tivesse colhido a árvore". Para não pesar no servidor, as árvores entram numa FILA:
	 * no máximo far.trees_per_tick árvores saem inteiras por tick; uma árvore GRANDE (mais de
	 * far.big_tree_blocks blocos, como o carvalho escuro gigante ou árvores de mods) some aos poucos,
	 * far.big_tree_blocks_per_tick blocos por tick, sozinha.
	 *
	 * <p>ORDEM:
	 *  1. Permissão de TODOS os blocos antes de tirar algum: clique esquerdo e evento de quebra
	 *     (BlockBreaker.clickAllowed e breakAllowed; mods de claim). Um bloco recusado = a árvore inteira
	 *     fica de pé (nunca uma árvore pela metade, sem replantio).
	 *  2. FOLHAS PRIMEIRO, depois os troncos: numa árvore que some aos poucos, folhas sem tronco
	 *     começariam a cair sozinhas (o jogo as faz apodrecer) e soltariam itens no chão.
	 *  3. Cada bloco: removeTreeBlock. No fim, a muda (plantTree).
	 *
	 * @param jnpc   o JNPC
	 * @param logs   os troncos (de baixo para cima)
	 * @param leaves as folhas naturais da copa
	 * @return {@code true} se a árvore começou a sair
	 */
	private boolean startRemoval(JnpcPlayer jnpc, List<BlockPos> logs, Set<BlockPos> leaves) {
		ServerLevel level = jnpc.level();
		List<BlockPos> all = new ArrayList<>(leaves);
		all.addAll(logs.reversed()); // troncos de cima para baixo: a árvore "encolhe" do topo
		// 1. Permissão de todos os blocos.
		for (BlockPos pos : all) {
			if (level.getBlockState(pos).isAir()) {
				continue;
			}
			if (!BlockBreaker.clickAllowed(jnpc, pos) || !BlockBreaker.breakAllowed(jnpc, pos, false)) {
				IStillHere.LOGGER.info("JNPC of {} may not break {} of the tree at {}; the whole tree stays",
						jnpc.getPlainTextName(), pos.toShortString(), logs.get(0).toShortString());
				return false;
			}
		}
		this.treeLeaves.clear();
		this.treeLeaves.addAll(leaves);
		this.treeSaplings.clear();
		if (all.size() > IStillHereConfig.FAR_BIG_TREE_BLOCKS.get()) {
			// Árvore grande: entra na fila e some aos poucos (continueBigTree, nos próximos ticks).
			this.bigTree.addAll(all);
			IStillHere.LOGGER.info("JNPC of {} is removing a big tree ({} blocks) at {} gradually",
					jnpc.getPlainTextName(), all.size(), logs.get(0).toShortString());
			return true;
		}
		for (BlockPos pos : all) {
			this.removeTreeBlock(jnpc, pos);
		}
		this.plantTree(jnpc, this.treeSaplings);
		return true;
	}

	/**
	 * Tira um bloco da árvore em andamento: a ferramenta que o JNPC usaria vai para a mão; os drops da
	 * loot table real do bloco com essa ferramenta (Block.getDrops: modificadores de loot de outros mods
	 * valem) vão para a bolsa (o que não couber cai no chão no lugar do bloco, como os drops de caça ao
	 * vivo), mais o XP, o desgaste da ferramenta (ItemStack.mineBlock, o mesmo do jogo) e a estatística
	 * "minerado" do jogador; depois o bloco vira ar (ou a água que tinha, se estava alagado).
	 *
	 * <p>Não passa: o BlockDropsEvent (mods que mexem nos drops por esse evento, como ímãs, não veem a
	 * árvore) e a animação de quebra.
	 *
	 * @param jnpc o JNPC
	 * @param pos  o bloco
	 */
	private void removeTreeBlock(JnpcPlayer jnpc, BlockPos pos) {
		ServerLevel level = jnpc.level();
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			return; // já saiu (outro mod, ou uma folha que caiu)
		}
		ItemStack tool = BlockBreaker.equipToolFor(jnpc, state, false);
		if (tool == null) {
			return; // sem com que quebrar este bloco: ele fica (não deveria acontecer: troncos e folhas vão na mão)
		}
		boolean isLeaf = this.treeLeaves.contains(pos);
		boolean canHarvest = !state.requiresCorrectToolForDrops() || (!tool.isEmpty() && tool.isCorrectToolForDrops(state));
		BlockEntity blockEntity = level.getBlockEntity(pos);
		if (level.getGameRules().get(GameRules.BLOCK_DROPS) && canHarvest) {
			// A ferramenta ANTES do desgaste, como no jogo (destroyBlock usa uma cópia de antes).
			for (ItemStack drop : Block.getDrops(state, level, pos, blockEntity, jnpc, tool.copy())) {
				if (isLeaf && drop.is(ItemTags.SAPLINGS)) {
					this.treeSaplings.merge(drop.getItem(), drop.getCount(), Integer::sum);
				}
				ExpeditionBag.insert(jnpc, drop); // diminui "drop" no que coube
				if (!drop.isEmpty()) {
					Block.popResource(level, pos, drop); // bolsa cheia: cai no chão
				}
			}
			ExpeditionBag.addXp(jnpc, EnchantmentHelper.processBlockExperience(level, tool,
					state.getExpDrop(level, pos, blockEntity, jnpc, tool)));
		}
		if (!tool.isEmpty()) {
			tool.mineBlock(level, state, pos, jnpc); // desgaste pelas regras do item (o Inquebrável vale)
		}
		// Como no caminho normal da quebra. Desde 2026-12-07 o JNPC não soma estatísticas
		// (JnpcPlayer.awardStat está vazio); a chamada fica para o caso de essa regra mudar.
		jnpc.awardStat(Stats.BLOCK_MINED.get(state.getBlock()));
		level.removeBlock(pos, false);
		this.blocks++;
	}

	/**
	 * Diz se uma posição é uma folha natural que pode ser desta árvore: folha natural e sem tronco de
	 * OUTRA árvore encostado.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @param logs  os troncos desta árvore
	 * @return {@code true} se é
	 */
	private boolean isOwnLeaf(ServerLevel level, BlockPos pos, Set<BlockPos> logs) {
		BlockState state = BlockReach.loadedState(level, pos);
		if (state == null || !GatherBehavior.isNaturalLeaves(state)) {
			return false;
		}
		for (Direction direction : Direction.values()) {
			BlockPos side = pos.relative(direction);
			BlockState near = BlockReach.loadedState(level, side);
			if (near != null && near.is(BlockTags.LOGS) && !logs.contains(side)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Planta a árvore cortada: a muda que mais caiu das folhas, no lugar dos troncos de baixo (2x2
	 * precisa de 4). A muda sai da bolsa (onde os drops acabaram de entrar).
	 *
	 * @param jnpc     o JNPC
	 * @param saplings mudas que caíram das folhas desta árvore (item → quantidade)
	 */
	private void plantTree(JnpcPlayer jnpc, Map<Item, Integer> saplings) {
		Map<Item, Integer> after = countSaplings(jnpc);
		Item best = null;
		int bestGain = 0;
		for (Map.Entry<Item, Integer> entry : saplings.entrySet()) {
			int gain = entry.getValue();
			if (gain > bestGain) {
				best = entry.getKey();
				bestGain = gain;
			}
		}
		if (best == null || this.treeBases.isEmpty()) {
			IStillHere.LOGGER.info("JNPC of {} cut a tree while catching up but got no sapling from it", jnpc.getPlainTextName());
			return;
		}
		Item sapling = best;
		int needed = this.treeBases.size() >= 4 ? 4 : 1;
		if (after.getOrDefault(sapling, 0) < needed) {
			IStillHere.LOGGER.info("JNPC of {} cut a 2x2 tree while catching up but has only {} sapling(s); not replanted",
					jnpc.getPlainTextName(), after.getOrDefault(sapling, 0));
			return;
		}
		for (int i = 0; i < needed; i++) {
			Planting.plantFromBag(jnpc, this.treeBases.get(i), stack -> stack.is(sapling));
		}
	}

	/**
	 * Conta as mudas (tag minecraft:saplings) na bolsa.
	 *
	 * @param jnpc o JNPC
	 * @return muda → quantidade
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

	/**
	 * Procura de uma vez as plantas prontas e as árvores naturais no cubo da patrulha (só chunks
	 * carregados; seções sem nenhum bloco interessante são puladas).
	 *
	 * @param level  o mundo
	 * @param center a base
	 * @param radius o raio da patrulha
	 * @param withTrees {@code false} com fome (árvores ficam de fora)
	 * @return plantas primeiro, depois árvores, cada grupo da mais perto da base para a mais longe
	 */
	private ArrayDeque<Target> scan(ServerLevel level, BlockPos center, int radius, boolean withTrees) {
		List<Target> plants = new ArrayList<>();
		List<Target> trees = new ArrayList<>();
		int minY = Math.max(level.getMinY(), center.getY() - radius);
		int maxY = Math.min(level.getMaxY(), center.getY() + radius);
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int chunkX = (center.getX() - radius) >> 4; chunkX <= (center.getX() + radius) >> 4; chunkX++) {
			for (int chunkZ = (center.getZ() - radius) >> 4; chunkZ <= (center.getZ() + radius) >> 4; chunkZ++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
				if (chunk == null) {
					continue;
				}
				for (int sectionY = level.getSectionIndex(minY); sectionY <= level.getSectionIndex(maxY); sectionY++) {
					LevelChunkSection section = chunk.getSection(sectionY);
					if (section.hasOnlyAir() || !section.maybeHas(state -> isInteresting(state, withTrees))) {
						continue;
					}
					int baseY = level.getSectionYFromSectionIndex(sectionY) << 4;
					for (int y = Math.max(minY, baseY); y <= Math.min(maxY, baseY + 15); y++) {
						for (int x = Math.max(center.getX() - radius, chunkX << 4); x <= Math.min(center.getX() + radius, (chunkX << 4) + 15); x++) {
							for (int z = Math.max(center.getZ() - radius, chunkZ << 4); z <= Math.min(center.getZ() + radius, (chunkZ << 4) + 15); z++) {
								cursor.set(x, y, z);
								BlockState state = chunk.getBlockState(cursor);
								if (!isInteresting(state, withTrees)) {
									continue;
								}
								BlockPos pos = cursor.immutable();
								if (state.is(BlockTags.LOGS)) {
									BlockState below = BlockReach.loadedState(level, pos.below());
									if (below != null && below.is(HarvestWork.TREE_SOIL) && GatherBehavior.isNaturalTree(level, pos)) {
										trees.add(new Target(pos, true));
									}
								} else if (HarvestWork.isReady(level, pos, state)) {
									plants.add(new Target(pos, false));
								}
							}
						}
					}
				}
			}
		}
		Comparator<Target> nearest = Comparator.comparingDouble(target -> target.pos().distSqr(center));
		plants.sort(nearest);
		trees.sort(nearest);
		ArrayDeque<Target> result = new ArrayDeque<>(plants);
		result.addAll(trees);
		return result;
	}

	/**
	 * Diz se um bloco pode ser uma planta das tags da colheita ou um tronco.
	 *
	 * @param state     o bloco
	 * @param withTrees {@code true} para contar troncos
	 * @return {@code true} se interessa
	 */
	private static boolean isInteresting(BlockState state, boolean withTrees) {
		return state.is(HarvestWork.CROPS) || state.is(HarvestWork.TALL_PLANTS) || state.is(HarvestWork.STEM_FRUITS)
				|| state.is(HarvestWork.EXTRA_PLANTS) || state.is(HarvestWork.PICKABLE_PLANTS) || (withTrees && state.is(BlockTags.LOGS));
	}

	/**
	 * Acaba: zera o tempo que sobrou (decisão B do usuário: a sobra se perde) e escreve no log.
	 *
	 * @param brain  o cérebro
	 * @param reason por que acabou (em inglês, para o log)
	 */
	private void finish(JnpcBrain brain, String reason) {
		brain.spendFarCatchUpTicks(brain.farCatchUpTicks());
		IStillHere.LOGGER.info("JNPC of {} caught up its far patrol: {} plant(s), {} tree(s), {} block(s) broken; stopped: {}",
				brain.jnpc().getPlainTextName(), this.crops, this.trees, this.blocks, reason);
	}
}
