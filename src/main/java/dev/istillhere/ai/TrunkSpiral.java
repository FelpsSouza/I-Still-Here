/*
 * TrunkSpiral.java: a ESCADA CARACOL do JNPC em troncos 2x2 altos (Fase 5, antes da etapa 4; pedido
 * do usuário). As árvores grandes do vanilla (pinheiro gigante, selva gigante) têm tronco de 2x2
 * blocos e 20 a 30 de altura: do chão e com a torre de blocos (até 8), o JNPC não alcançava o topo e
 * os troncos de cima ficavam flutuando.
 *
 * COMO UM JOGADOR FAZ (e o JNPC copia): entra no tronco e sobe em caracol, usando o próprio tronco
 * como escada. As 4 colunas do tronco são numeradas em roda (0, 1, 2, 3; cada uma encosta na
 * seguinte). Parado na coluna c com os pés na altura f, o degrau seguinte é o bloco da coluna c+1 na
 * altura f: o JNPC abre o espaço acima da própria cabeça (c, f+2) e o espaço do corpo na coluna
 * seguinte (c+1, f+1 e f+2), e pula para lá. Depois de 4 degraus ele deu uma volta e subiu 4 blocos.
 * Nenhum bloco da bolsa é gasto.
 *
 *     vista de cima          um degrau (de lado)
 *     +---+---+              f+2:  [ar]  [ar]   <- abertos antes do pulo
 *     | 0 | 1 |              f+1:  [ar]  [ar]
 *     +---+---+              f  :  JNPC [log]   <- o degrau
 *     | 3 | 2 |              f-1:  [log] [log]
 *     +---+---+                     c    c+1
 *
 * NO TOPO (o degrau seguinte não é mais tronco), começa a DESCIDA: em cada altura, o JNPC quebra todo
 * tronco ao alcance que esteja na altura dos pés ou acima (as 4 colunas e os galhos da árvore que o
 * jogador indicar), e desce um degrau para a coluna anterior. Os degraus de baixo ficam até ele passar
 * por eles. No chão, o tronco inteiro saiu. Ele nunca quebra o bloco em que pisa
 * (BlockReach.canHitSafely).
 *
 * QUANDO SERVE (plan): tronco 2x2 natural com pelo menos gather.spiral_min_height andares inteiros, com um lugar
 * de pé do lado de fora, no pé de uma das colunas (a "entrada"). Fora disso o jogador usa o caminho de
 * sempre (do chão e a torre de blocos de reserva).
 *
 * CASOS ANORMAIS (luta, troca de tarefa, saída do mundo, bolsa cheia, bloco recusado): a escada para
 * e, se o JNPC está dentro do tronco acima do chão, ele é posto na entrada, no chão (como a torre de
 * blocos põe o JNPC no pé da torre). A árvore em corte fica gravada (TreeCut) e o corte é retomado
 * depois; ao subir de novo, os degraus já abertos são reaproveitados (mesma coluna de entrada).
 * Depois de um crash, o JNPC renasce onde estava; se for dentro do tronco, a escada continua dali.
 *
 * CONEXÕES: o JnpcBrain tem UMA escada (spiral()), usada pelo GatherBehavior (modo árvore e
 * "coletar"). Usa BlockBreaker (quebra normal: claims e logs valem), BlockReach e o JnpcNavigator
 * (andar até a entrada e virar o rosto).
 */
package dev.istillhere.ai;

import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayDeque;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A escada caracol de um JNPC: planejar, entrar no tronco, subir, cortar e descer.
 */
public final class TrunkSpiral {

	/** Maior tronco examinado (andares). Mais que isso não é árvore do vanilla nem de mod comum. */
	private static final int MAX_HEIGHT = 64;

	/** Deslocamento x de cada coluna, na ordem da roda (0 → 1 → 2 → 3 → 0): cada uma encosta na seguinte. */
	private static final int[] DX = {0, 1, 1, 0};

	/** Deslocamento z de cada coluna, na mesma ordem de DX. */
	private static final int[] DZ = {0, 0, 1, 1};

	/** Tempo máximo (ticks) para andar até a entrada. 400 ticks = 20 s. */
	private static final int WALK_TIMEOUT_TICKS = 400;

	/** Tempo máximo (ticks) para passar de uma coluna a outra (um pulo leva uns 12). */
	private static final int MOVE_TIMEOUT_TICKS = 60;

	/** Distância (blocos) do centro da coluna que já conta como "chegou" ao passar de coluna. */
	private static final double ARRIVED_DISTANCE = 0.3;

	/** Quantos blocos acima dos pés o JNPC procura tronco para cortar em cada altura (o braço alcança ~4,5). */
	private static final int CLEAR_ABOVE = 5;

	/**
	 * Um plano de escada.
	 *
	 * @param corner a coluna 0 no andar de baixo do tronco (o menor x e z do 2x2, na altura y0)
	 * @param start  a coluna por onde o JNPC entra (0 a 3)
	 * @param entry  onde ficam os pés do lado de fora, encostado na coluna de entrada
	 * @param height andares inteiros do tronco (as 4 colunas de tronco)
	 */
	public record Plan(BlockPos corner, int start, BlockPos entry, int height) {
	}

	/** O que a escada está fazendo. */
	private enum State {
		/** Sem escada. */
		IDLE,
		/** Andando até a entrada. */
		WALKING,
		/** Quebrando os blocos da fila (abrindo a entrada, o próximo degrau ou cortando na descida). */
		BREAKING,
		/** Passando de uma coluna para outra (entrando, subindo um degrau ou descendo). */
		MOVING,
		/** Parado numa coluna: decide o próximo passo. */
		STANDING
	}

	/** O que {@link #tick()} responde ao jogador. */
	public enum Status {
		/** Trabalhando: o jogador espera. */
		WORKING,
		/** Acabou: o JNPC está no chão, no pé do tronco. */
		DONE,
		/** Parou antes (ver problem()); o JNPC já está no chão. */
		FAILED
	}

	/** O cérebro jogador desta escada. */
	private final JnpcBrain brain;

	/** Estado atual. */
	private State state = State.IDLE;

	/** O comportamento que está usando a escada (ou {@code null}). */
	private @Nullable JnpcBehavior owner;

	/** O plano atual. */
	private @Nullable Plan plan;

	/** {@code true} depois que o topo foi alcançado: agora o JNPC corta e desce. */
	private boolean descending;

	/** A coluna (0 a 3) em que o JNPC está, quando dentro do tronco; -1 = do lado de fora. */
	private int column = -1;

	/** A altura dos pés do JNPC (y do bloco em que ele está), quando dentro do tronco. */
	private int feet;

	/** Blocos a quebrar antes do próximo movimento (na ordem). */
	private final ArrayDeque<BlockPos> queue = new ArrayDeque<>();

	/** {@code true} enquanto o BlockBreaker quebra o primeiro bloco da fila. */
	private boolean breaking;

	/** {@code true} se o bloco sendo quebrado é tronco (só troncos são avisados ao jogador). */
	private boolean breakingLog;

	/** Para onde o JNPC está passando (o lugar dos pés), no estado MOVING. */
	private @Nullable BlockPos moveTarget;

	/** A coluna de destino do movimento (-1 = nenhuma). */
	private int moveColumn = -1;

	/** Ticks andando ou passando de coluna. */
	private int ticks;

	/**
	 * Quantas vezes seguidas o degrau atual (subida) não deu certo. Na primeira, o JNPC tenta de novo;
	 * na segunda, trata ali como o topo e começa a cortar na descida (no teste, um pulo no alto do
	 * tronco falhou uma vez e deu certo na seguinte).
	 */
	private int stepFailures;

	/** Quantos blocos de tronco a escada quebrou (para o log). */
	private int logsBroken;

	/**
	 * Máximo de folhas que a escada quebra para destapar UM galho escondido (ver hiddenBranch). Mais que
	 * isso, o galho fica: abrir um túnel na copa custa tempo e ferramenta. A ponta de um galho da selva
	 * gigante pede 1 ou 2.
	 */
	private static final int MAX_LEAVES_PER_HIDDEN_BRANCH = 3;

	/** Galhos escondidos que já ganharam uma tentativa nesta escada (cada um só uma, para não repetir). */
	private final java.util.Set<BlockPos> hiddenTried = new java.util.HashSet<>();

	/** Diz se um bloco é galho da árvore, para ser cortado de dentro (além das 4 colunas). */
	private Predicate<BlockPos> branchTest = pos -> false;

	/** Avisado a cada tronco quebrado (o jogador conta e anota os troncos cortados). */
	private Consumer<BlockPos> onBroken = pos -> {
	};

	/** Por que a última escada parou antes (para o log do jogador). */
	private String problem = "";

	/**
	 * Cria a escada (vazia) de um cérebro. Chamado uma vez, pelo construtor do JnpcBrain.
	 *
	 * @param brain o cérebro
	 */
	TrunkSpiral(JnpcBrain brain) {
		this.brain = brain;
	}

	// ------------------------------------------------------------------------------------------
	// Planejar
	// ------------------------------------------------------------------------------------------

	/**
	 * Procura um tronco 2x2 alto que contém este bloco de tronco e um lugar de entrada no pé dele.
	 *
	 * @param level o mundo
	 * @param log   um bloco de tronco (qualquer altura do tronco)
	 * @param start a coluna de entrada preferida (de uma escada já começada) ou -1 para qualquer uma
	 * @return o plano, ou {@code null} se não é um tronco 2x2 alto ou não há por onde entrar
	 */
	public static @Nullable Plan plan(ServerLevel level, BlockPos log, int start) {
		// Os 4 quadrados 2x2 que podem conter o bloco: ele pode ser qualquer uma das 4 colunas.
		for (int ox = -1; ox <= 0; ox++) {
			for (int oz = -1; oz <= 0; oz++) {
				BlockPos corner = log.offset(ox, 0, oz);
				if (!isFullFloor(level, corner)) {
					continue;
				}
				// Desce até o andar de baixo do tronco (o último com as 4 colunas de tronco).
				BlockPos base = corner;
				while (base.getY() > level.getMinY() && isFullFloor(level, base.below())) {
					base = base.below();
				}
				int height = 0;
				while (height < MAX_HEIGHT && isFullFloor(level, base.above(height))) {
					height++;
				}
				Plan plan = withEntry(level, base, height, start);
				if (plan != null) {
					return plan;
				}
			}
		}
		return null;
	}

	/**
	 * Um plano a partir de um tronco já começado (gravado em TreeCut): o canto e a coluna de entrada
	 * são os da escada original, e a altura não é conferida (os degraus já abertos quebram os andares).
	 *
	 * @param level  o mundo
	 * @param corner o canto gravado
	 * @param start  a coluna de entrada gravada
	 * @return o plano, ou {@code null} se a entrada não serve mais
	 */
	public static @Nullable Plan resume(ServerLevel level, BlockPos corner, int start) {
		BlockPos entry = entryFor(level, corner, start);
		return entry == null ? null : new Plan(corner.immutable(), start, entry, IStillHereConfig.GATHER_SPIRAL_MIN_HEIGHT.get());
	}

	/**
	 * Completa o plano com uma entrada (preferindo a coluna pedida), se o tronco é alto o bastante.
	 *
	 * @param level  o mundo
	 * @param corner a coluna 0 no andar de baixo
	 * @param height andares inteiros
	 * @param start  coluna preferida ou -1
	 * @return o plano, ou {@code null}
	 */
	private static @Nullable Plan withEntry(ServerLevel level, BlockPos corner, int height, int start) {
		if (height < IStillHereConfig.GATHER_SPIRAL_MIN_HEIGHT.get()) {
			return null;
		}
		for (int i = 0; i < 4; i++) {
			int column = start >= 0 ? (start + i) % 4 : i;
			BlockPos entry = entryFor(level, corner, column);
			if (entry != null) {
				return new Plan(corner.immutable(), column, entry, height);
			}
		}
		return null;
	}

	/**
	 * Um lugar de pé do lado de fora do tronco, encostado na coluna pedida, na altura do andar de baixo:
	 * pés e cabeça livres e chão firme (não folha) embaixo.
	 *
	 * @param level  o mundo
	 * @param corner a coluna 0 no andar de baixo
	 * @param column a coluna
	 * @return os pés, ou {@code null} se nenhum lado serve
	 */
	private static @Nullable BlockPos entryFor(ServerLevel level, BlockPos corner, int column) {
		BlockPos cell = cell(corner, column, corner.getY());
		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos outside = cell.relative(side);
			if (isInside(corner, outside)) {
				continue; // a outra coluna do tronco, não o lado de fora
			}
			BlockState feetState = BlockReach.loadedState(level, outside);
			BlockState headState = BlockReach.loadedState(level, outside.above());
			BlockState floorState = BlockReach.loadedState(level, outside.below());
			if (feetState == null || headState == null || floorState == null) {
				continue;
			}
			if (BlockReach.isOpen(level, outside, feetState) && BlockReach.isOpen(level, outside.above(), headState)
					&& !floorState.is(BlockTags.LEAVES) && floorState.isFaceSturdy(level, outside.below(), Direction.UP)) {
				return outside.immutable();
			}
		}
		return null;
	}

	/**
	 * Diz se as 4 colunas do 2x2 com este canto são tronco nesta altura.
	 *
	 * @param level  o mundo
	 * @param corner o canto (coluna 0), na altura a testar
	 * @return {@code true} se é um andar inteiro de tronco
	 */
	private static boolean isFullFloor(ServerLevel level, BlockPos corner) {
		for (int i = 0; i < 4; i++) {
			BlockState state = BlockReach.loadedState(level, corner.offset(DX[i], 0, DZ[i]));
			if (state == null || !state.is(BlockTags.LOGS)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * O bloco de uma coluna numa altura.
	 *
	 * @param corner o canto (coluna 0)
	 * @param column a coluna (0 a 3)
	 * @param y      a altura
	 * @return a posição
	 */
	private static BlockPos cell(BlockPos corner, int column, int y) {
		return new BlockPos(corner.getX() + DX[column], y, corner.getZ() + DZ[column]);
	}

	/**
	 * Diz se uma posição está dentro do 2x2 (qualquer altura).
	 *
	 * @param corner o canto
	 * @param pos    a posição
	 * @return {@code true} se x e z caem numa das 4 colunas
	 */
	static boolean isInside(BlockPos corner, BlockPos pos) {
		int dx = pos.getX() - corner.getX();
		int dz = pos.getZ() - corner.getZ();
		return dx >= 0 && dx <= 1 && dz >= 0 && dz <= 1;
	}

	/**
	 * A coluna (0 a 3) de uma posição dentro do 2x2.
	 *
	 * @param corner o canto
	 * @param pos    a posição (dentro do 2x2)
	 * @return o número da coluna
	 */
	private static int columnOf(BlockPos corner, BlockPos pos) {
		int dx = pos.getX() - corner.getX();
		int dz = pos.getZ() - corner.getZ();
		for (int i = 0; i < 4; i++) {
			if (DX[i] == dx && DZ[i] == dz) {
				return i;
			}
		}
		return -1;
	}

	// ------------------------------------------------------------------------------------------
	// Usar
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa a escada. Se o JNPC já está dentro do tronco (depois de um crash), continua dali; senão,
	 * anda até a entrada.
	 *
	 * @param plan       o plano
	 * @param owner      o comportamento que usa a escada
	 * @param branchTest diz se um bloco é galho desta árvore (cortado de dentro, quando alcança)
	 * @param onBroken   avisado a cada tronco quebrado
	 * @return {@code false} se nem dá para começar (já há escada, sem caminho)
	 */
	public boolean begin(Plan plan, JnpcBehavior owner, Predicate<BlockPos> branchTest, Consumer<BlockPos> onBroken) {
		if (this.state != State.IDLE) {
			return false;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		this.plan = plan;
		this.owner = owner;
		this.branchTest = branchTest;
		this.onBroken = onBroken;
		this.descending = false;
		this.queue.clear();
		this.breaking = false;
		this.logsBroken = 0;
		this.stepFailures = 0;
		this.hiddenTried.clear();
		this.ticks = 0;
		this.problem = "";
		BlockPos at = jnpc.blockPosition();
		if (isInside(plan.corner(), at) && at.getY() >= plan.corner().getY()) {
			// Já dentro do tronco (renasceu ali depois de um crash): continua subindo dali.
			this.column = columnOf(plan.corner(), at);
			this.feet = at.getY();
			this.state = State.STANDING;
		} else if (at.equals(plan.entry())) {
			this.openEntry();
		} else if (this.brain.navigator().moveTo(plan.entry(), 0, false)) {
			this.column = -1;
			this.state = State.WALKING;
		} else {
			this.reset();
			this.problem = "sem caminho até a entrada " + plan.entry().toShortString();
			return false;
		}
		IStillHere.LOGGER.info("JNPC of {} is climbing a 2x2 trunk ({} floor(s)) in a spiral from {}", jnpc.getPlainTextName(),
				plan.height(), plan.entry().toShortString());
		return true;
	}

	/**
	 * Um tick da escada. O jogador chama a cada tick enquanto a usa.
	 *
	 * @return o que está acontecendo
	 */
	public Status tick() {
		if (this.plan == null) {
			return Status.DONE;
		}
		return switch (this.state) {
			case IDLE -> Status.DONE;
			case WALKING -> this.tickWalking();
			case BREAKING -> this.tickBreaking();
			case MOVING -> this.tickMoving();
			case STANDING -> this.decide();
		};
	}

	/** @return {@code true} se há uma escada em uso */
	public boolean isActive() {
		return this.state != State.IDLE;
	}

	/** @return o comportamento que está usando a escada, ou {@code null} */
	public @Nullable JnpcBehavior owner() {
		return this.owner;
	}

	/** @return por que a última escada parou antes */
	public String problem() {
		return this.problem;
	}

	/**
	 * Andando até a entrada.
	 *
	 * @return WORKING ou FAILED
	 */
	private Status tickWalking() {
		JnpcPlayer jnpc = this.brain.jnpc();
		this.ticks++;
		if (jnpc.blockPosition().equals(this.plan.entry()) && jnpc.onGround()) {
			this.brain.navigator().stop();
			this.openEntry();
			return Status.WORKING;
		}
		if (!this.brain.navigator().isMoving() || this.ticks > WALK_TIMEOUT_TICKS) {
			this.brain.navigator().stop();
			return this.fail("não chegou à entrada " + this.plan.entry().toShortString());
		}
		return Status.WORKING;
	}

	/** Na entrada: abre a coluna de entrada (pés, cabeça e o espaço do primeiro pulo) e entra. */
	private void openEntry() {
		Plan current = this.plan;
		int y0 = current.corner().getY();
		this.column = -1;
		this.feet = y0;
		for (int dy = 0; dy <= 2; dy++) {
			this.addToQueue(cell(current.corner(), current.start(), y0 + dy));
		}
		this.moveColumn = current.start();
		this.moveTarget = cell(current.corner(), current.start(), y0);
		this.state = State.BREAKING;
	}

	/**
	 * Parado numa coluna: escolhe o próximo passo (subir um degrau, cortar ao alcance ou descer).
	 *
	 * @return WORKING, DONE ou FAILED
	 */
	private Status decide() {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (ExpeditionBag.of(jnpc).isFull()) {
			return this.fail("bolsa cheia");
		}
		Plan current = this.plan;
		BlockPos corner = current.corner();
		ServerLevel level = jnpc.level();
		if (!this.descending) {
			int next = (this.column + 1) % 4;
			BlockPos step = cell(corner, next, this.feet);
			BlockState stepState = level.getBlockState(step);
			boolean canClimb = stepState.is(BlockTags.LOGS);
			// Os 3 espaços do pulo: acima da própria cabeça e o corpo na coluna seguinte.
			BlockPos[] space = {cell(corner, this.column, this.feet + 2), cell(corner, next, this.feet + 1), cell(corner, next, this.feet + 2)};
			for (BlockPos pos : space) {
				BlockState state = level.getBlockState(pos);
				if (!BlockReach.isOpen(level, pos, state) && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES)) {
					canClimb = false; // outro bloco no caminho (não é árvore): para de subir aqui
				}
			}
			if (canClimb) {
				for (BlockPos pos : space) {
					this.addToQueue(pos);
				}
				this.moveColumn = next;
				this.moveTarget = cell(corner, next, this.feet + 1);
				this.state = State.BREAKING;
				return Status.WORKING;
			}
			// Topo: daqui para baixo, corta e desce.
			this.descending = true;
			IStillHere.LOGGER.info("JNPC of {} reached the top of the trunk at y {}: cutting on the way down", jnpc.getPlainTextName(), this.feet);
		}
		// Descendo: o tronco mais perto ao alcance, na altura dos pés ou acima; sem nenhum à vista, um
		// galho ao alcance escondido atrás de folhas (as folhas entram na fila antes dele).
		BlockPos cut = this.nearestReachableLog();
		if (cut == null) {
			cut = this.hiddenBranch();
		}
		if (cut != null) {
			this.addToQueue(cut);
			this.moveTarget = null;
			this.state = State.BREAKING;
			return Status.WORKING;
		}
		if (this.feet <= corner.getY()) {
			return this.finish();
		}
		// Desce um degrau: a coluna anterior, um bloco abaixo (os pés e a cabeça dela já foram abertos na subida).
		int previous = (this.column + 3) % 4;
		BlockPos below = cell(corner, previous, this.feet - 1);
		if (!BlockReach.isOpen(level, below, level.getBlockState(below))) {
			this.addToQueue(below); // fechado por algum motivo: abre (fica do lado, não embaixo dos pés)
		}
		this.moveColumn = previous;
		this.moveTarget = below;
		this.state = this.queue.isEmpty() ? State.MOVING : State.BREAKING;
		this.ticks = 0;
		return Status.WORKING;
	}

	/**
	 * O tronco mais perto que o JNPC alcança e vê daqui, na altura dos pés ou acima: das 4 colunas
	 * (até CLEAR_ABOVE acima) e dos galhos da árvore (branchTest). Nunca o bloco embaixo dos pés.
	 *
	 * @return o bloco, ou {@code null} se nada ao alcance
	 */
	private @Nullable BlockPos nearestReachableLog() {
		JnpcPlayer jnpc = this.brain.jnpc();
		ServerLevel level = jnpc.level();
		BlockPos corner = this.plan.corner();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		for (int dx = -IStillHereConfig.GATHER_SPIRAL_BRANCH_RADIUS.get(); dx <= 1 + IStillHereConfig.GATHER_SPIRAL_BRANCH_RADIUS.get(); dx++) {
			for (int dz = -IStillHereConfig.GATHER_SPIRAL_BRANCH_RADIUS.get(); dz <= 1 + IStillHereConfig.GATHER_SPIRAL_BRANCH_RADIUS.get(); dz++) {
				for (int y = this.feet; y <= this.feet + CLEAR_ABOVE; y++) {
					BlockPos pos = new BlockPos(corner.getX() + dx, y, corner.getZ() + dz);
					boolean trunk = isInside(corner, pos);
					if (!trunk && !this.branchTest.test(pos)) {
						continue;
					}
					if (!level.getBlockState(pos).is(BlockTags.LOGS) || !BlockReach.canHitSafely(jnpc, pos)) {
						continue;
					}
					double distance = pos.distToCenterSqr(jnpc.getEyePosition());
					if (distance < bestDistance) {
						bestDistance = distance;
						best = pos;
					}
				}
			}
		}
		return best;
	}

	/**
	 * Um galho da árvore ao alcance do braço, mas escondido atrás de folhas (pedido do usuário em
	 * 2026-12-07, depois do teste da árvore gigante da selva: a ponta de um galho, coberta de folhas
	 * nos 6 lados, ficava para trás, invisível de dentro do tronco). Põe na fila as folhas que tapam a
	 * visão (GatherBehavior.leavesHiding), no máximo MAX_LEAVES_PER_HIDDEN_BRANCH, e devolve o galho,
	 * que entra na fila depois delas. Cada galho ganha uma tentativa só.
	 *
	 * @return o galho, ou {@code null} se não há galho escondido que dê para destapar daqui
	 */
	private @Nullable BlockPos hiddenBranch() {
		JnpcPlayer jnpc = this.brain.jnpc();
		ServerLevel level = jnpc.level();
		BlockPos corner = this.plan.corner();
		int radius = IStillHereConfig.GATHER_SPIRAL_BRANCH_RADIUS.get();
		BlockPos best = null;
		java.util.List<BlockPos> bestLeaves = null;
		double bestDistance = Double.MAX_VALUE;
		for (int dx = -radius; dx <= 1 + radius; dx++) {
			for (int dz = -radius; dz <= 1 + radius; dz++) {
				for (int y = this.feet; y <= this.feet + CLEAR_ABOVE; y++) {
					BlockPos pos = new BlockPos(corner.getX() + dx, y, corner.getZ() + dz);
					if (isInside(corner, pos) || this.hiddenTried.contains(pos) || !level.getBlockState(pos).is(BlockTags.LOGS)
							|| !jnpc.isWithinBlockInteractionRange(pos, 0.0) || !this.branchTest.test(pos)) {
						continue;
					}
					double distance = pos.distToCenterSqr(jnpc.getEyePosition());
					if (distance >= bestDistance) {
						continue;
					}
					java.util.List<BlockPos> leaves = GatherBehavior.leavesHiding(jnpc, pos);
					if (leaves != null && leaves.size() <= MAX_LEAVES_PER_HIDDEN_BRANCH) {
						best = pos.immutable();
						bestLeaves = leaves;
						bestDistance = distance;
					}
				}
			}
		}
		if (best == null) {
			return null;
		}
		this.hiddenTried.add(best);
		for (BlockPos leaf : bestLeaves) {
			this.addToQueue(leaf);
		}
		IStillHere.LOGGER.info("JNPC of {} clearing {} leaf block(s) to reach a hidden branch at {}", jnpc.getPlainTextName(),
				bestLeaves.size(), best.toShortString());
		return best;
	}

	/**
	 * Quebrando a fila: um bloco por vez (pula os já abertos). Fila vazia → move (se há destino) ou
	 * volta a decidir.
	 *
	 * @return WORKING ou FAILED
	 */
	private Status tickBreaking() {
		JnpcPlayer jnpc = this.brain.jnpc();
		BlockBreaker breaker = this.brain.breaker();
		if (this.breaking) {
			if (breaker.isBusy()) {
				return Status.WORKING;
			}
			this.breaking = false;
			BlockPos done = this.queue.poll();
			if (breaker.outcome() != BlockBreaker.Outcome.DONE) {
				return this.fail("não quebrou " + (done != null ? done.toShortString() : "?") + ": " + breaker.problem());
			}
			if (done != null && this.breakingLog) {
				this.onBroken.accept(done);
			}
		}
		ServerLevel level = jnpc.level();
		while (!this.queue.isEmpty()) {
			BlockPos pos = this.queue.peek();
			BlockState state = level.getBlockState(pos);
			if (BlockReach.isOpen(level, pos, state)) {
				this.queue.poll(); // já aberto (escada começada antes, ou caiu sozinho)
				continue;
			}
			this.breakingLog = state.is(BlockTags.LOGS);
			if (this.breakingLog) {
				this.logsBroken++;
			}
			if (!breaker.start(pos)) {
				return this.fail("não começou a quebrar " + pos.toShortString() + ": " + breaker.problem());
			}
			this.breaking = true;
			return Status.WORKING;
		}
		if (this.moveTarget != null) {
			this.state = State.MOVING;
			this.ticks = 0;
		} else {
			this.state = State.STANDING;
		}
		return Status.WORKING;
	}

	/**
	 * Passando para a coluna de destino: vira o rosto, "aperta W" e, se o destino é mais alto, o pulo.
	 * Chegou (no chão, perto do centro) → centraliza e decide de novo.
	 *
	 * @return WORKING ou FAILED
	 */
	private Status tickMoving() {
		JnpcPlayer jnpc = this.brain.jnpc();
		BlockPos target = this.moveTarget;
		if (target == null) {
			this.state = State.STANDING;
			return Status.WORKING;
		}
		this.ticks++;
		Vec3 center = Vec3.atBottomCenterOf(target);
		double dx = center.x - jnpc.getX();
		double dz = center.z - jnpc.getZ();
		boolean arrived = jnpc.blockPosition().equals(target) && jnpc.onGround() && dx * dx + dz * dz < ARRIVED_DISTANCE * ARRIVED_DISTANCE;
		if (arrived) {
			this.stopKeys();
			// Centraliza na coluna (ajuste de menos de meio bloco), como a torre de blocos.
			jnpc.snapTo(center.x, jnpc.getY(), center.z);
			jnpc.setDeltaMovement(Vec3.ZERO);
			this.column = this.moveColumn;
			this.feet = target.getY();
			this.stepFailures = 0;
			this.moveTarget = null;
			this.state = State.STANDING;
			return Status.WORKING;
		}
		if (this.ticks > MOVE_TIMEOUT_TICKS) {
			// Subindo e ainda de pé na própria coluna: o degrau não deu certo, mas o JNPC está seguro.
			// Tenta de novo uma vez; na segunda, corta dali para baixo (em vez de largar o tronco pela metade).
			BlockPos own = this.column >= 0 ? cell(this.plan.corner(), this.column, this.feet) : null;
			if (!this.descending && own != null && jnpc.blockPosition().equals(own) && jnpc.onGround()) {
				this.stopKeys();
				this.stepFailures++;
				if (this.stepFailures >= 2) {
					this.descending = true;
					IStillHere.LOGGER.info("JNPC of {} could not step up to {} twice: cutting down from y {}", jnpc.getPlainTextName(),
							target.toShortString(), this.feet);
					this.moveTarget = null;
					this.state = State.STANDING;
				} else {
					this.ticks = 0; // mesmo destino, outra tentativa
				}
				return Status.WORKING;
			}
			return this.fail("não conseguiu passar para " + target.toShortString());
		}
		this.brain.navigator().face(dx, dz);
		// Perto do centro, solta o "W" para não passar do ponto (a coluna tem só 1 bloco de largura).
		jnpc.zza = dx * dx + dz * dz > ARRIVED_DISTANCE * ARRIVED_DISTANCE ? 1.0F : 0.0F;
		jnpc.xxa = 0.0F;
		jnpc.setJumping(jnpc.getY() < target.getY() - 0.01);
		return Status.WORKING;
	}

	/**
	 * A fila ganha um bloco (sem repetir).
	 *
	 * @param pos o bloco
	 */
	private void addToQueue(BlockPos pos) {
		if (!this.queue.contains(pos)) {
			this.queue.add(pos.immutable());
		}
	}

	/** Solta as "teclas" (andar e pular). */
	private void stopKeys() {
		JnpcPlayer jnpc = this.brain.jnpc();
		jnpc.zza = 0.0F;
		jnpc.xxa = 0.0F;
		jnpc.setJumping(false);
	}

	/**
	 * A escada acabou: o JNPC está no chão, no pé do tronco.
	 *
	 * @return DONE
	 */
	private Status finish() {
		IStillHere.LOGGER.info("JNPC of {} finished the spiral: {} log(s) cut from inside the trunk", this.brain.jnpc().getPlainTextName(),
				this.logsBroken);
		this.reset();
		return Status.DONE;
	}

	/**
	 * A escada parou antes: anota o motivo e põe o JNPC no chão.
	 *
	 * @param reason o motivo
	 * @return FAILED
	 */
	private Status fail(String reason) {
		this.problem = reason;
		IStillHere.LOGGER.info("JNPC of {} stopped the spiral ({} log(s) cut): {}", this.brain.jnpc().getPlainTextName(), this.logsBroken, reason);
		this.dropToEntry();
		this.reset();
		return Status.FAILED;
	}

	/**
	 * Para a escada NA HORA (casos anormais: luta, troca de tarefa, saída do mundo, troca de
	 * dimensão). Não faz nada sem escada.
	 *
	 * @param reason o motivo, para o log
	 */
	public void abort(String reason) {
		if (this.state == State.IDLE) {
			return;
		}
		IStillHere.LOGGER.info("JNPC of {} spiral stopped ({} log(s) cut): {}", this.brain.jnpc().getPlainTextName(), this.logsBroken, reason);
		this.brain.navigator().stop();
		this.dropToEntry();
		this.reset();
	}

	/**
	 * Se o JNPC está dentro do tronco acima do chão, põe-no na entrada, parado e sem altura de queda
	 * (cair de 20 blocos seria a morte do JNPC). snapTo e não teleportTo: o teleporte do jogador
	 * espera a confirmação de um cliente, que o JNPC não tem.
	 */
	private void dropToEntry() {
		JnpcPlayer jnpc = this.brain.jnpc();
		Plan current = this.plan;
		this.stopKeys();
		if (current == null) {
			return;
		}
		BlockPos at = jnpc.blockPosition();
		if (isInside(current.corner(), at) && jnpc.getY() > current.corner().getY() + 0.5) {
			BlockPos entry = current.entry();
			jnpc.snapTo(entry.getX() + 0.5, entry.getY(), entry.getZ() + 0.5);
			jnpc.setDeltaMovement(Vec3.ZERO);
			jnpc.resetFallDistance();
		}
	}

	/** Volta ao estado "sem escada". */
	private void reset() {
		this.brain.breaker().cancel();
		this.queue.clear();
		this.breaking = false;
		this.state = State.IDLE;
		this.owner = null;
		this.plan = null;
		this.column = -1;
		this.moveTarget = null;
		this.branchTest = pos -> false;
		this.onBroken = pos -> {
		};
	}
}
