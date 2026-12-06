/*
 * HarvestWork.java: a colheita da patrulha (Fase 3, etapa 6). Roda DENTRO da patrulha (pacífica ou
 * ativa) e da patrulha do "sem comida": antes de sortear o próximo ponto, a patrulha pergunta se há
 * algo para colher; se houver, este trabalho assume o tick.
 *
 * O QUE COLHE (tags, mudáveis por datapack; "cultura desconhecida de outro mod é ignorada"):
 *  - i_still_here:jnpc_crops: plantações com a propriedade "age" (idade). Colhe só no valor máximo
 *    (madura) e replanta com a semente da própria colheita, tirada da bolsa;
 *  - i_still_here:jnpc_tall_plants: cana, bambu e cacto. Corta o segundo bloco (o de cima da base) e
 *    deixa a base, que volta a crescer. O resto da planta cai sozinho no tick seguinte: DropClaims
 *    reserva essas posições para os drops irem para a bolsa;
 *  - i_still_here:jnpc_stem_fruits: melão e abóbora, só os que estão presos a um caule (o caule
 *    "preso" aponta para o fruto). Um melão de decoração, sem caule, fica intacto. O caule fica.
 *
 * ORDEM (DESIGN.md, "Prioridade entre ações da patrulha"): a defesa vem antes (o combate roda antes
 * da patrulha, no JnpcBrain); depois colher e replantar; depois patrulhar. Com fome ("sem comida"),
 * primeiro as plantas da tag i_still_here:jnpc_food_plants (as que rendem comida).
 * TODO(fase3): a caça (etapa 7) entra entre o replantio e a patrulha.
 *
 * COMO UM JOGADOR:
 *  - colhe pelo BlockBreaker (caminho normal de quebra: claims e proteção do spawn valem); os drops
 *    vão para a bolsa de expedição pelo BlockDropsEvent;
 *  - replanta pelo clique normal com a semente na mão (gameMode.useItemOn): claims e o evento de
 *    colocar bloco valem. A semente sai da bolsa e vai para a mão por um instante (veja replant);
 *  - não pisoteia a terra arada (onFarmlandTrample).
 *
 * ONDE PROCURA: no cubo do raio da patrulha em volta da base (também para cima e para baixo, como o
 * minerar), aos poucos (SCAN_BLOCKS_PER_TICK por tick), e de novo a cada SCAN_INTERVAL_TICKS.
 *
 * ÁRVORES (etapa 6b): a mesma busca anota os troncos de baixo de árvores naturais (tronco em pé sobre
 * terra, tag minecraft:dirt, ligado a folhas naturais). Quando não há planta para colher, a
 * patrulha pega uma árvore com takeTree e corta (GatherBehavior.forPatrolTree), depois quebra as
 * folhas para mudas e replanta (TreeReplantBehavior). Com fome ("sem comida"), árvores ficam de fora:
 * a prioridade é a comida.
 *
 * BOLSA CHEIA: a colheita para; quem decide o resto (levar ao baú, ou o modo bolsa cheia de 15 min
 * só patrulhando) é a PatrolBehavior.checkFullBag (etapa 6c).
 *
 * CONEXÕES: criado pela PatrolBehavior (um por patrulha); usa BlockReach, BlockBreaker, ExpeditionBag e
 * DropClaims; onFarmlandTrample ligado em IStillHere.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.DropClaims;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Colheita e replantio dentro da patrulha.
 */
public class HarvestWork {

	/** Plantações colhidas maduras e replantadas. Arquivo: data/i_still_here/tags/block/jnpc_crops.json. */
	public static final TagKey<Block> CROPS = tag("jnpc_crops");

	/** Cana, bambu e cacto: corta e deixa a base. Arquivo: .../jnpc_tall_plants.json. */
	public static final TagKey<Block> TALL_PLANTS = tag("jnpc_tall_plants");

	/** Melão e abóbora: quebra o fruto preso ao caule. Arquivo: .../jnpc_stem_fruits.json. */
	public static final TagKey<Block> STEM_FRUITS = tag("jnpc_stem_fruits");

	/** Plantas que rendem comida: colhidas primeiro quando o JNPC está "sem comida". Arquivo: .../jnpc_food_plants.json. */
	public static final TagKey<Block> FOOD_PLANTS = tag("jnpc_food_plants");

	/** Nome da propriedade de idade das plantações no jogo (a mesma em trigo, cenoura, verruga...). */
	private static final String AGE_PROPERTY = "age";

	/** Blocos examinados por tick na busca (o mesmo número do minerar, ver GatherBehavior). */
	private static final int SCAN_BLOCKS_PER_TICK = 4096;

	/**
	 * Espera (ticks) entre uma busca e a próxima, quando não sobrou nada para colher. 600 ticks = 30 s:
	 * plantações crescem devagar, e uma busca a cada tick pesaria no servidor.
	 */
	private static final int SCAN_INTERVAL_TICKS = 600;

	/**
	 * Por quanto tempo (ticks) um bloco que deu errado (recusado, inalcançável) não é tentado de novo.
	 * 6000 ticks = 5 min: a patrulha dura muito, e o motivo (um mob no caminho, um claim) pode mudar.
	 */
	private static final int SKIP_TICKS = 6000;

	/** Distância (blocos) até o ponto de chegada que o navegador aceita como "chegou". */
	private static final int APPROACH_ACCURACY = 1;

	/** Tempo máximo (ticks) para chegar a uma planta antes de desistir dela. 400 ticks = 20 s. */
	private static final int TARGET_TIMEOUT_TICKS = 400;

	/** O que o trabalho está fazendo agora. */
	private enum Phase {
		/** Nada a colher agora (a patrulha anda normalmente). */
		IDLE,
		/** Andando até a planta escolhida. */
		WALKING,
		/** Quebrando a planta escolhida. */
		BREAKING
	}

	/** Fase atual. */
	private Phase phase = Phase.IDLE;

	/** Plantas achadas na última busca (conferidas de novo antes do uso). */
	private final List<BlockPos> candidates = new ArrayList<>();

	/** Troncos de baixo de árvores naturais achados na última busca (ver takeTree). */
	private final List<BlockPos> treeBases = new ArrayList<>();

	/** Plantas (e árvores) que deram errado, com o tempo do jogo em que podem ser tentadas de novo. */
	private final Map<BlockPos, Long> skipped = new HashMap<>();

	/** {@code true} enquanto a busca percorre o cubo. */
	private boolean scanning;

	/** Tempo do jogo em que a próxima busca pode começar. */
	private long nextScanAt;

	/** Limites do cubo da busca atual. */
	private int minX, minY, minZ, maxX, maxY, maxZ;

	/** Posição atual do cursor da busca. */
	private int cursorX, cursorY, cursorZ;

	/** A planta escolhida agora, ou {@code null}. */
	private @Nullable BlockPos target;

	/** Como era a planta escolhida quando a quebra começou (para saber a semente do replantio). */
	private @Nullable BlockState targetState;

	/** Ticks andando até a planta atual. */
	private int walkTicks;

	/** Quantas plantas foram colhidas nesta patrulha (para o /istillhere list). */
	private int harvestedCount;

	/**
	 * Cria a tag a partir do nome (namespace do mod).
	 *
	 * @param path o nome do arquivo da tag, sem ".json"
	 * @return a tag
	 */
	private static TagKey<Block> tag(String path) {
		return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, path));
	}

	// ------------------------------------------------------------------------------------------
	// Tick
	// ------------------------------------------------------------------------------------------

	/**
	 * Um tick da colheita (chamado pela patrulha antes de sortear um ponto).
	 *
	 * @param brain  o cérebro
	 * @param radius o raio da patrulha (o cubo da busca)
	 * @return {@code true} se a colheita usou este tick (a patrulha não anda); {@code false} se não
	 *         há nada a colher agora
	 */
	public boolean tick(JnpcBrain brain, int radius) {
		JnpcPlayer jnpc = brain.jnpc();
		if (ExpeditionBag.of(jnpc).isFull()) {
			// A patrulha cuida do resto (PatrolBehavior.checkFullBag).
			this.reset(brain);
			return false;
		}
		return switch (this.phase) {
			case BREAKING -> {
				this.tickBreaking(brain);
				yield true;
			}
			case WALKING -> {
				this.tickWalking(brain);
				yield true;
			}
			case IDLE -> this.tickIdle(brain, radius);
		};
	}

	/**
	 * Sem planta escolhida: continua a busca, escolhe a próxima planta ou devolve o tick à patrulha.
	 *
	 * @param brain  o cérebro
	 * @param radius o raio da patrulha
	 * @return {@code true} se usou o tick
	 */
	private boolean tickIdle(JnpcBrain brain, int radius) {
		ServerLevel level = brain.jnpc().level();
		if (this.scanning) {
			this.continueScan(brain);
			// A busca é feita "de fundo": a patrulha continua andando enquanto ela não termina.
			return false;
		}
		BlockPos next = this.takeBest(brain);
		if (next != null) {
			this.goTo(brain, next);
			return true;
		}
		if (level.getGameTime() >= this.nextScanAt) {
			this.startScan(brain, radius);
		}
		return false;
	}

	/**
	 * Andando: quebra ao alcançar; desiste se a planta mudou, se o caminho acabou ou se demorou demais.
	 *
	 * @param brain o cérebro
	 */
	private void tickWalking(JnpcBrain brain) {
		BlockPos pos = this.target;
		JnpcNavigator navigator = brain.navigator();
		if (pos == null || !this.isTarget(brain, pos)) {
			// A planta mudou no caminho (outro jogador colheu, ou ela foi pisada).
			navigator.stop();
			this.phase = Phase.IDLE;
			return;
		}
		JnpcPlayer jnpc = brain.jnpc();
		if (BlockReach.canHit(jnpc, pos)) {
			navigator.stop();
			this.startBreaking(brain, pos);
			return;
		}
		this.walkTicks++;
		if (!navigator.isMoving() || this.walkTicks > TARGET_TIMEOUT_TICKS) {
			navigator.stop();
			this.skip(brain, pos, navigator.isMoving() ? "demorou demais para chegar" : "o caminho acabou antes de chegar");
			this.phase = Phase.IDLE;
		}
	}

	/**
	 * Quebrando: espera o BlockBreaker e, se a planta saiu, replanta (plantações).
	 *
	 * @param brain o cérebro
	 */
	private void tickBreaking(JnpcBrain brain) {
		BlockBreaker breaker = brain.breaker();
		if (breaker.isBusy() || this.target == null) {
			return;
		}
		BlockPos done = this.target;
		BlockState before = this.targetState;
		this.target = null;
		this.targetState = null;
		this.phase = Phase.IDLE;
		switch (breaker.outcome()) {
			case DONE -> {
				this.harvestedCount++;
				if (before != null && before.is(CROPS)) {
					this.replant(brain, done, before);
				}
			}
			// Uma luta ou fuga interrompeu: a planta volta para a lista.
			case CANCELLED -> this.candidates.add(done);
			default -> this.skip(brain, done, "não quebrou: " + breaker.problem());
		}
	}

	// ------------------------------------------------------------------------------------------
	// Escolher, andar, quebrar, replantar
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa a ir até uma planta: quebra na hora se já alcança; senão, anda até perto dela.
	 *
	 * @param brain o cérebro
	 * @param pos   a planta
	 */
	private void goTo(JnpcBrain brain, BlockPos pos) {
		JnpcPlayer jnpc = brain.jnpc();
		if (BlockReach.canHit(jnpc, pos)) {
			this.startBreaking(brain, pos);
			return;
		}
		BlockPos standNear = BlockReach.approachPoint(jnpc.level(), pos);
		if (standNear == null) {
			this.skip(brain, pos, "nenhuma face aberta para chegar perto");
			return;
		}
		if (!brain.navigator().moveTo(standNear, APPROACH_ACCURACY, false)) {
			this.skip(brain, pos, "sem caminho até " + standNear.toShortString());
			return;
		}
		this.target = pos;
		this.walkTicks = 0;
		this.phase = Phase.WALKING;
	}

	/**
	 * Começa a quebrar a planta. Para cana, bambu e cacto, reserva antes a coluna de cima (que cai
	 * sozinha) para os drops irem para a bolsa.
	 *
	 * @param brain o cérebro
	 * @param pos   a planta
	 */
	private void startBreaking(JnpcBrain brain, BlockPos pos) {
		ServerLevel level = brain.jnpc().level();
		BlockState state = level.getBlockState(pos);
		if (state.is(TALL_PLANTS)) {
			DropClaims.claimColumn(brain.jnpc(), pos);
		}
		this.target = pos;
		this.targetState = state;
		this.phase = Phase.BREAKING;
		// Se start() falhar (ou a planta quebrar na hora, o normal com a mão), tickBreaking trata
		// no próximo tick, porque o BlockBreaker não fica "ocupado".
		brain.breaker().start(pos);
	}

	/**
	 * Replanta uma plantação colhida com a semente da própria colheita, tirada da bolsa.
	 *
	 * <p>QUAL SEMENTE: o item que o próprio bloco diz ser "o dele" (o mesmo do botão do meio do mouse,
	 * getCloneItemStack): semente de trigo para o trigo, cenoura para a cenoura, verruga para a
	 * verruga. Funciona com plantações de outros mods sem lista no código.
	 *
	 * <p>COMO UM JOGADOR (Planting.plantFromBag): a semente vai para a mão principal, o JNPC clica no topo do solo
	 * (gameMode.useItemOn: claims e o evento de colocar bloco valem) e a mão volta ao que era. Tudo no
	 * mesmo tick, sem gravação no meio: a semente nunca fica em dois lugares. Se não foi plantada
	 * (solo errado, claim), ela volta para a bolsa.
	 *
	 * @param brain o cérebro
	 * @param pos   onde estava a plantação
	 * @param crop  como ela era antes de colhida
	 */
	private void replant(JnpcBrain brain, BlockPos pos, BlockState crop) {
		JnpcPlayer jnpc = brain.jnpc();
		ServerLevel level = jnpc.level();
		if (!level.getBlockState(pos).isAir()) {
			return; // algo ocupou o lugar (ou a colheita não tirou a planta)
		}
		ItemStack wanted = crop.getCloneItemStack(pos, level, false, jnpc);
		if (wanted.isEmpty()) {
			return;
		}
		switch (Planting.plantFromBag(jnpc, pos, stack -> ItemStack.isSameItem(stack, wanted))) {
			case NO_ITEM -> IStillHere.LOGGER.info("JNPC of {} harvested {} at {} but has no {} to replant", jnpc.getPlainTextName(),
					crop.getBlock().getName().getString(), pos.toShortString(), wanted.getHoverName().getString());
			case REFUSED -> IStillHere.LOGGER.info("JNPC of {} could not replant at {} (refused or invalid soil)",
					jnpc.getPlainTextName(), pos.toShortString());
			case PLANTED -> {
			}
		}
	}

	/**
	 * Anota uma planta que deu errado: ela não é tentada de novo por SKIP_TICKS. O motivo vai para o
	 * log do servidor.
	 *
	 * @param brain  o cérebro
	 * @param pos    a planta
	 * @param reason o motivo, em português
	 */
	private void skip(JnpcBrain brain, BlockPos pos, String reason) {
		this.skipped.put(pos, brain.jnpc().level().getGameTime() + SKIP_TICKS);
		IStillHere.LOGGER.info("JNPC of {} skipped plant at {} during patrol: {}", brain.jnpc().getPlainTextName(),
				pos.toShortString(), reason);
	}

	/**
	 * Para a colheita em andamento (chamado pela patrulha quando a bolsa enche).
	 *
	 * @param brain o cérebro
	 */
	public void stop(JnpcBrain brain) {
		this.reset(brain);
	}

	/**
	 * Larga o que estava fazendo (bolsa cheia, troca de tarefa). A busca recomeça do zero depois.
	 *
	 * @param brain o cérebro
	 */
	private void reset(JnpcBrain brain) {
		if (this.phase == Phase.WALKING) {
			brain.navigator().stop();
		}
		this.phase = Phase.IDLE;
		this.target = null;
		this.targetState = null;
		this.scanning = false;
		this.candidates.clear();
	}

	// ------------------------------------------------------------------------------------------
	// Busca
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa uma busca nova no cubo do raio em volta da base.
	 *
	 * @param brain  o cérebro
	 * @param radius o raio da patrulha
	 */
	private void startScan(JnpcBrain brain, int radius) {
		BlockPos center = brain.home().blockPos();
		ServerLevel level = brain.jnpc().level();
		long now = level.getGameTime();
		this.minX = center.getX() - radius;
		this.maxX = center.getX() + radius;
		this.minZ = center.getZ() - radius;
		this.maxZ = center.getZ() + radius;
		this.minY = Math.max(level.getMinY(), center.getY() - radius);
		this.maxY = Math.min(level.getMaxY(), center.getY() + radius);
		this.cursorX = this.minX;
		this.cursorY = this.minY;
		this.cursorZ = this.minZ;
		this.candidates.clear();
		this.treeBases.clear();
		this.skipped.values().removeIf(until -> until <= now);
		this.scanning = true;
		this.nextScanAt = now + SCAN_INTERVAL_TICKS;
	}

	/**
	 * Examina mais um pedaço do cubo (x, depois z, depois y).
	 *
	 * @param brain o cérebro
	 */
	private void continueScan(JnpcBrain brain) {
		ServerLevel level = brain.jnpc().level();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int examined = 0; examined < SCAN_BLOCKS_PER_TICK; examined++) {
			if (this.cursorY > this.maxY) {
				this.scanning = false;
				return;
			}
			pos.set(this.cursorX, this.cursorY, this.cursorZ);
			BlockState state = BlockReach.loadedState(level, pos);
			// Primeiro o teste barato (as tags); o completo só para quem passou.
			if (state != null && (state.is(CROPS) || state.is(TALL_PLANTS) || state.is(STEM_FRUITS))
					&& this.isTarget(brain, pos)) {
				this.candidates.add(pos.immutable());
			} else if (state != null && state.is(BlockTags.LOGS) && this.isTreeBase(level, pos)) {
				this.treeBases.add(pos.immutable());
			}
			if (++this.cursorX > this.maxX) {
				this.cursorX = this.minX;
				if (++this.cursorZ > this.maxZ) {
					this.cursorZ = this.minZ;
					this.cursorY++;
				}
			}
		}
	}

	/**
	 * Tira da lista a melhor planta: com fome, a mais próxima entre as que rendem comida; senão (ou se
	 * não houver nenhuma assim), a mais próxima de todas. Só devolve o que ainda vale.
	 *
	 * @param brain o cérebro
	 * @return a planta, ou {@code null} se a lista acabou
	 */
	private @Nullable BlockPos takeBest(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		boolean foodFirst = brain.hunger().isStarving();
		while (!this.candidates.isEmpty()) {
			int bestIndex = -1;
			double bestDistance = Double.MAX_VALUE;
			boolean bestIsFood = false;
			for (int i = 0; i < this.candidates.size(); i++) {
				BlockPos pos = this.candidates.get(i);
				boolean food = foodFirst && jnpc.level().getBlockState(pos).is(FOOD_PLANTS);
				double distance = pos.distToCenterSqr(jnpc.position());
				// Comida ganha de não comida; entre iguais, a mais perto.
				if (bestIndex < 0 || (food && !bestIsFood) || (food == bestIsFood && distance < bestDistance)) {
					bestIndex = i;
					bestDistance = distance;
					bestIsFood = food;
				}
			}
			BlockPos best = this.candidates.remove(bestIndex);
			if (this.isTarget(brain, best)) {
				return best;
			}
		}
		return null;
	}

	/**
	 * Entrega à patrulha a árvore natural mais próxima para cortar, se houver. A árvore entregue fica
	 * "anotada" por SKIP_TICKS: se o corte não der certo, ela não é entregue de novo logo em seguida.
	 *
	 * @param brain o cérebro
	 * @return o tronco de baixo da árvore, ou {@code null} (nenhuma, com fome ou com a bolsa cheia)
	 */
	public @Nullable BlockPos takeTree(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		if (brain.hunger().isStarving() || ExpeditionBag.of(jnpc).isFull()) {
			return null;
		}
		ServerLevel level = jnpc.level();
		while (!this.treeBases.isEmpty()) {
			BlockPos nearest = this.treeBases.get(0);
			for (BlockPos base : this.treeBases) {
				if (base.distToCenterSqr(jnpc.position()) < nearest.distToCenterSqr(jnpc.position())) {
					nearest = base;
				}
			}
			this.treeBases.remove(nearest);
			if (this.isTreeBase(level, nearest)) {
				this.skipped.put(nearest, level.getGameTime() + SKIP_TICKS);
				return nearest;
			}
		}
		return null;
	}

	/**
	 * Diz se uma posição é o tronco de baixo de uma árvore natural: tronco (tag minecraft:logs) em pé
	 * sobre terra (tag minecraft:dirt: grama, terra, lama, podzol...), não anotado há pouco, e ligado a
	 * folhas naturais (GatherBehavior.isNaturalTree). O teste barato vem antes do caro.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @return {@code true} se é
	 */
	private boolean isTreeBase(ServerLevel level, BlockPos pos) {
		BlockState state = BlockReach.loadedState(level, pos);
		BlockState below = BlockReach.loadedState(level, pos.below());
		if (state == null || below == null || !state.is(BlockTags.LOGS) || !below.is(BlockTags.DIRT)) {
			return false;
		}
		if (this.skipped.getOrDefault(pos, 0L) > level.getGameTime()) {
			return false;
		}
		return GatherBehavior.isNaturalTree(level, pos);
	}

	// ------------------------------------------------------------------------------------------
	// Regras de uma planta
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se uma posição é uma planta para colher agora: está numa das tags e pronta (ver isReady), não
	 * deu errado há pouco, tem uma face aberta e o JNPC tem com que quebrá-la.
	 *
	 * @param brain o cérebro
	 * @param pos   a posição
	 * @return {@code true} se vale
	 */
	private boolean isTarget(JnpcBrain brain, BlockPos pos) {
		ServerLevel level = brain.jnpc().level();
		BlockState state = BlockReach.loadedState(level, pos);
		if (state == null || this.skipped.getOrDefault(pos, 0L) > level.getGameTime()) {
			return false;
		}
		return isReady(level, pos, state) && BlockReach.hasOpenFace(level, pos) && BlockBreaker.canBreak(brain.jnpc(), state);
	}

	/**
	 * Diz se a planta está pronta para colher.
	 *
	 * <ul>
	 *   <li>plantação: idade no máximo (sem a propriedade "age", não é reconhecida: ignorada);</li>
	 *   <li>cana, bambu, cacto: é o segundo bloco (o de baixo é a mesma planta e o de baixo dele não);</li>
	 *   <li>melão, abóbora: algum caule preso ao lado aponta para ele.</li>
	 * </ul>
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @param state o bloco
	 * @return {@code true} se está pronta
	 */
	static boolean isReady(ServerLevel level, BlockPos pos, BlockState state) {
		if (state.is(CROPS)) {
			return isMaxAge(state);
		}
		if (state.is(TALL_PLANTS)) {
			BlockState below = BlockReach.loadedState(level, pos.below());
			BlockState twoBelow = BlockReach.loadedState(level, pos.below(2));
			return below != null && twoBelow != null && below.is(state.getBlock()) && !twoBelow.is(state.getBlock());
		}
		if (state.is(STEM_FRUITS)) {
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockState neighbor = BlockReach.loadedState(level, pos.relative(side));
				// O caule fica do lado "side" do fruto e aponta de volta para ele (o lado oposto).
				if (neighbor != null && neighbor.getBlock() instanceof AttachedStemBlock
						&& neighbor.getValue(AttachedStemBlock.FACING) == side.getOpposite()) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Diz se uma plantação está madura: a propriedade "age" está no maior valor possível. Vale para
	 * trigo (0 a 7), beterraba e verruga (0 a 3) e plantações de outros mods que seguem o mesmo padrão.
	 *
	 * @param state o bloco
	 * @return {@code true} se madura; {@code false} também se o bloco não tem "age"
	 */
	private static boolean isMaxAge(BlockState state) {
		for (Property<?> property : state.getProperties()) {
			if (property instanceof IntegerProperty age && AGE_PROPERTY.equals(property.getName())) {
				int max = age.getPossibleValues().stream().mapToInt(Integer::intValue).max().orElse(0);
				return state.getValue(age) >= max;
			}
		}
		return false;
	}

	// ------------------------------------------------------------------------------------------
	// Informações e eventos
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se a colheita está ocupada (andando até uma planta ou quebrando).
	 *
	 * @return {@code true} se está trabalhando
	 */
	public boolean isWorking() {
		return this.phase != Phase.IDLE;
	}

	/**
	 * Quantas plantas foram colhidas nesta patrulha.
	 *
	 * @return o número
	 */
	public int harvestedCount() {
		return this.harvestedCount;
	}

	/**
	 * Evento do NeoForge "uma entidade vai pisotear terra arada" (cair ou pular sobre ela). Para o
	 * JNPC, cancela: ele anda pelas plantações sem estragá-las (um jogador cuidadoso também não pula
	 * nelas).
	 *
	 * @param event o evento
	 */
	public static void onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
		if (event.getEntity() instanceof JnpcPlayer) {
			event.setCanceled(true);
		}
	}
}
