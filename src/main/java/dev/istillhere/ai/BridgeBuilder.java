/*
 * BridgeBuilder.java: a PONTE do JNPC (Fase 5, pedido do usuário em 2026-12-07). Quando um bloco-alvo
 * fica do outro lado de um buraco ou de um trecho de água e o caminho não chega lá, o JNPC faz o que
 * um jogador faz: anda até a beira, AGACHA (agachado, o jogo não deixa cair da beira) e põe um bloco
 * na frente, clicando na face lateral do bloco embaixo dos pés; dá um passo, põe outro, até o outro
 * lado.
 *
 * REGRAS (decisões do usuário em 2026-12-07):
 *  - Os blocos são os da torre (tag i_still_here:jnpc_pillar_blocks), da bolsa e depois do inventário.
 *  - Ponte feita só para alcançar TRONCOS (árvore do outro lado) é TEMPORÁRIA: fica anotada e é
 *    desmontada depois do trabalho (BridgeCleanupBehavior), e cada bloco volta para onde saiu.
 *  - Ponte para outro bloco (ex.: minério do outro lado de uma ravina) é PERMANENTE: fica no mundo e os
 *    blocos são gastos (inclusive os do inventário; a confirmar com o usuário).
 *  - Tamanho máximo: gather.max_bridge_length (padrão 12; 0 desliga as pontes).
 *  - A ponte é reta, num dos 4 sentidos (norte, sul, leste, oeste), no nível dos pés: como a de um
 *    jogador. Não sobe nem desce.
 *
 * CASOS ANORMAIS (luta, fuga, troca de tarefa): a construção para; os blocos já postos FICAM (o JNPC
 * pode estar em cima deles, e tirá-los o derrubaria). Se a ponte era temporária, ela continua anotada
 * para ser desmontada depois.
 *
 * PONTES GRAVADAS (Fase 5, item B7): as pontes temporárias de pé (as já prontas e a que está sendo
 * feita) ficam no attachment TEMP_BRIDGES (ModAttachments), no mesmo arquivo .dat do inventário, com a
 * origem de cada bloco (bolsa ou inventário). Assim, depois de um crash, de um reinício, da ida para
 * longe ou de um login do dono, o próximo JNPC lê a lista e desmonta as pontes normalmente, e cada
 * bloco volta para onde saiu. POR QUE NO .dat E NÃO NA FICHA: o inventário e a origem dos blocos são
 * salvos juntos (um bloco nunca volta duas vezes nem para o lugar errado), e o codec da ficha já está
 * no limite de 16 campos. ARMADILHA (a mesma da torre): se o servidor cair entre gravar o mundo e
 * gravar o jogador, um bloco pode ficar no mundo e no inventário ao mesmo tempo, ou em nenhum dos dois;
 * o salvamento automático do jogo grava os dois juntos, então isso só acontece num crash no meio dele.
 *
 * CONEXÕES: o JnpcBrain tem uma ponte (bridge()), usada pelo GatherBehavior (fase BRIDGE). Usa
 * PillarClimb (material e devolução) e Planting.clickFace (o clique do jogador: claims e o evento de
 * pôr bloco valem). A desmontagem é do BridgeCleanupBehavior, chamado pela patrulha e pelo fim do
 * "coletar".
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Planejar, construir e desmontar pontes de um JNPC.
 */
public final class BridgeBuilder {

	/** Como está a ponte (resposta do tick). */
	public enum Status {
		/** Ainda andando até a beira ou pondo blocos. */
		WORKING,
		/** Chegou ao outro lado. */
		DONE,
		/** Desistiu (motivo em problem()). */
		FAILED
	}

	/** Estado interno. */
	private enum State {
		/** Sem ponte em construção. */
		IDLE,
		/** Andando até a beira (o começo da ponte). */
		WALKING,
		/** Agachado, pondo blocos e andando por cima deles. */
		BUILDING
	}

	/**
	 * Uma ponte planejada.
	 *
	 * @param start     onde o JNPC fica de pé na beira, antes do primeiro bloco
	 * @param direction o sentido da ponte
	 * @param gap       quantos blocos faltam (o vão)
	 */
	public record Plan(BlockPos start, Direction direction, int gap) {

		/** @return o lugar dos pés no outro lado, logo depois do vão */
		public BlockPos landing() {
			return this.start.relative(this.direction, this.gap + 1);
		}
	}

	/**
	 * Uma ponte temporária já feita, esperando a desmontagem.
	 *
	 * @param dimension     a dimensão
	 * @param start         a beira de onde ela saiu (o JNPC desmonta dali)
	 * @param blocks        os blocos postos, na ordem
	 * @param fromInventory para cada bloco, se ele saiu do inventário (senão, da bolsa)
	 */
	public record Built(ResourceKey<Level> dimension, BlockPos start, List<BlockPos> blocks, List<Boolean> fromInventory) {

		/**
		 * Codec: "receita" para gravar a ponte no .dat (attachment TEMP_BRIDGES) e ler de volta.
		 */
		public static final Codec<Built> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(Built::dimension),
				BlockPos.CODEC.fieldOf("start").forGetter(Built::start),
				BlockPos.CODEC.listOf().fieldOf("blocks").forGetter(Built::blocks),
				Codec.BOOL.listOf().fieldOf("from_inventory").forGetter(Built::fromInventory)
		).apply(instance, Built::new));
	}

	/**
	 * Quantos blocos de chão firme o plano anda em linha reta, a partir de onde o JNPC está, procurando
	 * a beira (o caminho pode ter falhado sem o JNPC sair do lugar).
	 */
	private static final int MAX_WALK_TO_EDGE = 16;

	/** Tempo máximo (ticks) para chegar à beira, ou para dar um passo na ponte (20 s / 5 s). */
	private static final int WALK_TIMEOUT_TICKS = 400;
	private static final int STEP_TIMEOUT_TICKS = 100;

	/** O cérebro dono desta ponte. */
	private final JnpcBrain brain;

	/** Estado atual. */
	private State state = State.IDLE;

	/** O comportamento que pediu a ponte (só ele a usa; se mudar, a construção para). */
	private @Nullable JnpcBehavior owner;

	/** O bloco-alvo do outro lado (para o plano ser refeito na beira). */
	private @Nullable BlockPos goal;

	/** O plano atual (refeito ao chegar à beira). */
	private @Nullable Plan plan;

	/** {@code true} = ponte temporária (para troncos). */
	private boolean temporary;

	/** Blocos postos nesta ponte, na ordem, e a origem de cada um. */
	private final List<BlockPos> placed = new ArrayList<>();
	private final List<Boolean> placedFromInventory = new ArrayList<>();

	/** Ticks no estado ou no passo atual (para os limites de tempo). */
	private int ticks;

	/** Motivo da última falha (para o log de quem chamou). */
	private String problem = "";

	/** Pontes temporárias esperando a desmontagem. */
	private final List<Built> pending = new ArrayList<>();

	/**
	 * {@code true} depois de ler as pontes gravadas no .dat (TEMP_BRIDGES). A leitura é feita na
	 * primeira consulta, e não no construtor, porque o cérebro pode ser criado antes de o JNPC ter os
	 * dados do arquivo.
	 */
	private boolean loaded;

	/**
	 * Cria a ponte de um JNPC (uma por cérebro).
	 *
	 * @param brain o cérebro
	 */
	public BridgeBuilder(JnpcBrain brain) {
		this.brain = brain;
	}

	/** @return o tamanho máximo da ponte (config gather.max_bridge_length; 0 = sem pontes) */
	public static int maxLength() {
		return IStillHereConfig.GATHER_MAX_BRIDGE_LENGTH.get();
	}

	// ------------------------------------------------------------------------------------------
	// Planejar
	// ------------------------------------------------------------------------------------------

	/**
	 * Procura uma ponte reta da beira {@code start} em direção ao alvo: primeiro no sentido do eixo em
	 * que o alvo está mais longe, depois no outro. A ponte precisa: começar com o JNPC em pé (bloco firme
	 * embaixo); ter o caminho livre na altura do corpo (2 blocos); cruzar só vão (ar, água, plantas,
	 * nunca lava); terminar em chão firme; ter no máximo gather.max_bridge_length blocos e caber no
	 * material que o JNPC tem; e deixar o JNPC mais perto do alvo.
	 *
	 * @param jnpc  o JNPC (para o material)
	 * @param start a beira (lugar dos pés)
	 * @param goal  o bloco-alvo do outro lado
	 * @return o plano, ou {@code null} se não há ponte possível
	 */
	public static @Nullable Plan plan(JnpcPlayer jnpc, BlockPos start, BlockPos goal) {
		ServerLevel level = jnpc.level();
		int max = Math.min(maxLength(), PillarClimb.materialCount(jnpc));
		if (max <= 0) {
			lastPlanProblem = "sem blocos de ponte (tag jnpc_pillar_blocks) ou pontes desligadas";
			return null;
		}
		if (!isSolidFloor(level, start.below())) {
			lastPlanProblem = "a beira " + start.toShortString() + " não tem chão firme";
			return null;
		}
		int dx = goal.getX() - start.getX();
		int dz = goal.getZ() - start.getZ();
		Direction alongX = dx >= 0 ? Direction.EAST : Direction.WEST;
		Direction alongZ = dz >= 0 ? Direction.SOUTH : Direction.NORTH;
		List<Direction> directions = new ArrayList<>();
		if (Math.abs(dx) >= Math.abs(dz)) {
			directions.add(alongX);
			if (dz != 0) {
				directions.add(alongZ);
			}
		} else {
			directions.add(alongZ);
			if (dx != 0) {
				directions.add(alongX);
			}
		}
		StringBuilder problems = new StringBuilder();
		for (Direction direction : directions) {
			Plan plan = planAlong(level, start, direction, max);
			if (plan != null && plan.landing().distSqr(goal) < start.distSqr(goal)) {
				return plan;
			}
			problems.append(problems.isEmpty() ? "" : "; ").append(direction.getName()).append(": ")
					.append(plan == null ? lastPlanProblem : "não chega mais perto do alvo");
		}
		lastPlanProblem = problems.toString();
		return null;
	}

	/**
	 * Por que o último {@link #plan} devolveu {@code null}, em português (só para o log). Estático porque
	 * plan é estático; o servidor roda os JNPCs numa linha só, então não há mistura entre eles.
	 */
	private static String lastPlanProblem = "";

	/**
	 * O motivo da última recusa de {@link #plan} (para o log de quem chamou).
	 *
	 * @return o motivo, em português
	 */
	public static String lastPlanProblem() {
		return lastPlanProblem;
	}

	/**
	 * Uma ponte reta num sentido (ver plan). Primeiro anda sobre o chão firme até a beira (no máximo
	 * MAX_WALK_TO_EDGE blocos); dali conta o vão até o chão do outro lado.
	 *
	 * @param level     o mundo
	 * @param start     onde o JNPC está (em pé)
	 * @param direction o sentido
	 * @param max       blocos disponíveis (já limitado pela config)
	 * @return o plano, ou {@code null}
	 */
	private static @Nullable Plan planAlong(ServerLevel level, BlockPos from, Direction direction, int max) {
		// Até a beira: enquanto o próximo passo tem chão firme e o corpo cabe, a beira avança.
		BlockPos start = from;
		for (int walked = 0; walked < MAX_WALK_TO_EDGE; walked++) {
			BlockPos ahead = start.relative(direction);
			if (!fits(level, ahead) || !isSolidFloor(level, ahead.below())) {
				break;
			}
			start = ahead;
		}
		for (int step = 1; step <= max + 1; step++) {
			BlockPos feet = start.relative(direction, step);
			if (!fits(level, feet)) {
				lastPlanProblem = "o corpo não passa em " + feet.toShortString(); // parede, ou chunk descarregado
				return null;
			}
			BlockPos floor = feet.below();
			if (isSolidFloor(level, floor)) {
				// Chão do outro lado. Logo no primeiro passo = não há vão neste sentido.
				if (step == 1) {
					lastPlanProblem = "não há vão depois de " + start.toShortString();
					return null;
				}
				return new Plan(start.immutable(), direction, step - 1);
			}
			BlockState floorState = BlockReach.loadedState(level, floor);
			if (floorState == null || floorState.getFluidState().is(FluidTags.LAVA)
					|| !(floorState.isAir() || floorState.canBeReplaced())) {
				lastPlanProblem = "embaixo de " + feet.toShortString() + " não é chão nem vão"; // lava, folhas, cerca...
				return null;
			}
		}
		lastPlanProblem = "o vão passa de " + max + " bloco(s)"; // maior que a config ou que o material
		return null;
	}

	/**
	 * Diz se o corpo do JNPC (2 blocos de altura) cabe com os pés neste lugar.
	 *
	 * @param level o mundo
	 * @param feet  o lugar dos pés
	 * @return {@code true} se os dois lugares estão livres (e carregados)
	 */
	private static boolean fits(ServerLevel level, BlockPos feet) {
		BlockState feetState = BlockReach.loadedState(level, feet);
		BlockState headState = BlockReach.loadedState(level, feet.above());
		return feetState != null && headState != null && PillarClimb.isFree(level, feet, feetState)
				&& PillarClimb.isFree(level, feet.above(), headState);
	}

	/**
	 * Diz se um bloco serve de chão para ficar de pé: firme por cima, sem ser folha (folhas soltas
	 * somem sozinhas).
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return {@code true} se é chão
	 */
	private static boolean isSolidFloor(ServerLevel level, BlockPos pos) {
		BlockState state = BlockReach.loadedState(level, pos);
		return state != null && !state.is(BlockTags.LEAVES) && state.isFaceSturdy(level, pos, Direction.UP);
	}

	// ------------------------------------------------------------------------------------------
	// Construir
	// ------------------------------------------------------------------------------------------

	/** @return {@code true} se uma ponte está em construção */
	public boolean isActive() {
		return this.state != State.IDLE;
	}

	/** @return quem pediu a ponte atual (ou {@code null}) */
	public @Nullable JnpcBehavior owner() {
		return this.owner;
	}

	/** @return o motivo da última falha */
	public String problem() {
		return this.problem;
	}

	/**
	 * Começa uma ponte: o JNPC anda até a beira e, lá, refaz o plano e constrói.
	 *
	 * @param plan      o plano (feito com a beira onde o caminho parou)
	 * @param goal      o bloco-alvo do outro lado
	 * @param temporary {@code true} para ponte de troncos (desmontada depois)
	 * @param owner     o comportamento que pediu
	 * @return {@code false} se não deu para começar (já há ponte, sem caminho até a beira)
	 */
	public boolean begin(Plan plan, BlockPos goal, boolean temporary, JnpcBehavior owner) {
		if (this.state != State.IDLE) {
			return false;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		if (!jnpc.blockPosition().equals(plan.start()) && !this.brain.navigator().moveTo(plan.start(), 0, false)) {
			this.problem = "sem caminho até a beira " + plan.start().toShortString();
			return false;
		}
		this.owner = owner;
		this.goal = goal.immutable();
		this.plan = plan;
		this.temporary = temporary;
		this.placed.clear();
		this.placedFromInventory.clear();
		this.ticks = 0;
		this.problem = "";
		this.state = State.WALKING;
		IStillHere.LOGGER.info("JNPC of {} building a {} {}-block bridge from {} going {} to reach {}", jnpc.getPlainTextName(),
				temporary ? "temporary" : "permanent", plan.gap(), plan.start().toShortString(), plan.direction().getName(),
				goal.toShortString());
		return true;
	}

	/**
	 * Roda a cada tick enquanto a ponte está ativa (chamado pelo dono).
	 *
	 * @return o andamento
	 */
	public Status tick() {
		return switch (this.state) {
			case IDLE -> Status.FAILED;
			case WALKING -> this.tickWalking();
			case BUILDING -> this.tickBuilding();
		};
	}

	/**
	 * Andando até a beira. Ao chegar (em pé, parado), refaz o plano dali: o mundo pode ter mudado.
	 *
	 * @return o andamento
	 */
	private Status tickWalking() {
		JnpcPlayer jnpc = this.brain.jnpc();
		Plan current = this.plan;
		if (current == null || this.goal == null) {
			return this.fail("sem plano");
		}
		if (jnpc.blockPosition().equals(current.start()) && jnpc.onGround()) {
			Plan fresh = plan(jnpc, current.start(), this.goal);
			if (fresh == null) {
				return this.fail("a ponte não serve mais (o vão mudou ou acabou o material)");
			}
			this.plan = fresh;
			this.state = State.BUILDING;
			this.ticks = 0;
			return Status.WORKING;
		}
		if (++this.ticks > WALK_TIMEOUT_TICKS || (!this.brain.navigator().isMoving()
				&& !this.brain.navigator().moveTo(current.start(), 0, false))) {
			return this.fail("não chegou à beira " + current.start().toShortString());
		}
		return Status.WORKING;
	}

	/**
	 * Agachado na ponte: em pé no último bloco (ou na beira), põe o próximo; depois anda para cima dele.
	 * Com o vão fechado, anda até o outro lado.
	 *
	 * @return o andamento
	 */
	private Status tickBuilding() {
		JnpcPlayer jnpc = this.brain.jnpc();
		Plan current = this.plan;
		if (current == null) {
			return this.fail("sem plano");
		}
		// Agachado: o jogo não deixa o jogador agachado cair de uma beira (vale para o JNPC também).
		jnpc.setShiftKeyDown(true);
		int done = this.placed.size();
		// Onde o JNPC deveria estar agora: em cima do último bloco posto (ou na beira, no começo); com o
		// vão fechado, no outro lado.
		BlockPos stand = done >= current.gap() ? current.landing() : current.start().relative(current.direction(), done);
		boolean standing = jnpc.blockPosition().equals(stand) && jnpc.onGround();
		if (!standing) {
			if (++this.ticks > STEP_TIMEOUT_TICKS) {
				return this.fail("não conseguiu dar o passo até " + stand.toShortString());
			}
			if (!this.brain.navigator().isMoving()) {
				this.brain.navigator().moveTo(stand, 0, false);
			}
			return Status.WORKING;
		}
		this.ticks = 0;
		if (done >= current.gap()) {
			this.finishBuilding();
			return Status.DONE;
		}
		// Põe o próximo bloco: no vão à frente, um bloco abaixo dos pés, clicando na face lateral do
		// bloco onde o JNPC está pisando.
		BlockPos under = stand.below();
		BlockPos next = under.relative(current.direction());
		BlockState there = jnpc.level().getBlockState(next);
		if (!there.isAir() && !there.canBeReplaced()) {
			// Alguém (ou a água virando gelo...) já fechou o vão aqui: o plano não vale mais.
			return this.fail("o vão em " + next.toShortString() + " já não está livre");
		}
		PillarClimb.Taken taken = PillarClimb.takeMaterial(jnpc);
		if (taken == null) {
			return this.fail("acabaram os blocos de ponte");
		}
		ItemStack left = Planting.clickFace(jnpc, under, current.direction(), taken.stack());
		if (!left.isEmpty() || jnpc.level().getBlockState(next).isAir()) {
			PillarClimb.giveBack(jnpc, left, taken.fromInventory());
			return this.fail("o bloco foi recusado em " + next.toShortString() + " (área protegida?)");
		}
		this.placed.add(next);
		this.placedFromInventory.add(taken.fromInventory());
		if (this.temporary) {
			this.save(); // a ponte em construção já vai para o .dat (crash no meio dela)
		}
		return Status.WORKING;
	}

	/** Chegou ao outro lado: anota a ponte (temporária) e volta ao estado sem ponte. */
	private void finishBuilding() {
		JnpcPlayer jnpc = this.brain.jnpc();
		IStillHere.LOGGER.info("JNPC of {} crossed a {} bridge of {} block(s)", jnpc.getPlainTextName(),
				this.temporary ? "temporary" : "permanent", this.placed.size());
		this.keepPlaced();
		this.reset();
	}

	/**
	 * A construção parou (luta, fuga, troca de tarefa). Os blocos já postos ficam (ver o cabeçalho).
	 *
	 * @param reason o motivo, para o log
	 */
	public void stop(String reason) {
		if (this.state == State.IDLE) {
			return;
		}
		IStillHere.LOGGER.info("JNPC of {} stopped the bridge after {} block(s): {}", this.brain.jnpc().getPlainTextName(),
				this.placed.size(), reason);
		this.keepPlaced();
		this.reset();
	}

	/**
	 * A ponte falhou: os blocos já postos ficam (o JNPC pode estar em cima deles).
	 *
	 * @param reason o motivo
	 * @return FAILED
	 */
	private Status fail(String reason) {
		this.problem = reason;
		IStillHere.LOGGER.info("JNPC of {} bridge failed after {} block(s): {}", this.brain.jnpc().getPlainTextName(),
				this.placed.size(), reason);
		this.keepPlaced();
		this.reset();
		return Status.FAILED;
	}

	/** Ponte temporária com blocos postos: anota para a desmontagem. Permanente: os blocos ficam no mundo. */
	private void keepPlaced() {
		if (this.temporary && !this.placed.isEmpty() && this.plan != null) {
			this.load();
			this.pending.add(new Built(this.brain.jnpc().level().dimension(), this.plan.start(),
					List.copyOf(this.placed), List.copyOf(this.placedFromInventory)));
		}
	}

	/** Volta ao estado sem ponte (sem mexer nos blocos) e solta o "agachar". */
	private void reset() {
		this.brain.jnpc().setShiftKeyDown(false);
		this.state = State.IDLE;
		this.owner = null;
		this.goal = null;
		this.plan = null;
		boolean hadTemporaryBlocks = this.temporary && !this.placed.isEmpty();
		this.placed.clear();
		this.placedFromInventory.clear();
		if (hadTemporaryBlocks) {
			this.save(); // a ponte em construção virou uma da lista (keepPlaced) ou acabou
		}
	}

	// ------------------------------------------------------------------------------------------
	// Desmontar (pontes temporárias)
	// ------------------------------------------------------------------------------------------

	/**
	 * A beira da próxima ponte temporária a desmontar, na dimensão do JNPC.
	 *
	 * @return a beira, ou {@code null} se não há nenhuma
	 */
	public @Nullable BlockPos nextRemovalStart() {
		Built built = this.nextBuilt();
		return built == null ? null : built.start();
	}

	/**
	 * A próxima ponte temporária a desmontar, na dimensão do JNPC.
	 *
	 * @return a ponte, ou {@code null}
	 */
	private @Nullable Built nextBuilt() {
		this.load();
		ResourceKey<Level> dimension = this.brain.jnpc().level().dimension();
		for (Built built : this.pending) {
			if (built.dimension() == dimension) {
				return built;
			}
		}
		return null;
	}

	/**
	 * Qual bloco da ponte sai agora: o MAIS LONGE da beira que ainda é um bloco de ponte. Um bloco que
	 * sumiu ou foi trocado por outra coisa (alguém mexeu) é pulado e fica como está.
	 *
	 * @param level o mundo
	 * @param built a ponte
	 * @return o índice em built.blocks(), ou -1 se não sobrou nada para tirar
	 */
	private static int lastStanding(ServerLevel level, Built built) {
		for (int i = built.blocks().size() - 1; i >= 0; i--) {
			BlockState state = level.getBlockState(built.blocks().get(i));
			if (!state.isAir() && new ItemStack(state.getBlock().asItem()).is(PillarClimb.PILLAR_BLOCKS)) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * Onde o JNPC deve ficar (lugar dos pés) para tirar o próximo bloco da ponte atual: em cima do
	 * bloco ANTERIOR (o vizinho do lado da beira) ou, para o primeiro bloco, na própria beira. Assim
	 * ele desmonta como um jogador: vem do outro lado e recua, tirando o bloco que acabou de deixar, e
	 * NUNCA tira o bloco em que está pisando (bug achado no teste de 2026-12-07: a ponte inteira sumia
	 * com o JNPC em cima, e ele caía).
	 *
	 * <p>Uma ponte sem mais nada para tirar sai da lista aqui (e a próxima é consultada).
	 *
	 * @return o lugar dos pés, ou {@code null} se não há ponte para desmontar
	 */
	public @Nullable BlockPos nextRemovalStand() {
		ServerLevel level = this.brain.jnpc().level();
		for (Built built = this.nextBuilt(); built != null; built = this.nextBuilt()) {
			int index = lastStanding(level, built);
			if (index < 0) {
				this.pending.remove(built);
				this.save();
				IStillHere.LOGGER.info("JNPC of {} took down the temporary bridge at {}", this.brain.jnpc().getPlainTextName(),
						built.start().toShortString());
				continue;
			}
			return index == 0 ? built.start() : built.blocks().get(index - 1).above();
		}
		return null;
	}

	/**
	 * Tira UM bloco da ponte atual (o mais longe da beira), sem animação, e devolve o item para onde
	 * saiu (bolsa ou inventário). Chamado pelo BridgeCleanupBehavior com o JNPC já parado e agachado
	 * em {@link #nextRemovalStand()}.
	 *
	 * <p>ARMADILHA: confere de novo que o centro do JNPC não está em cima do bloco. A caixa de colisão
	 * dele (0,6 de largura) pode passar um pouco por cima do bloco vizinho, mas isso não o derruba:
	 * agachado, o jogo o segura na beira do bloco em que o centro está.
	 *
	 * @return {@code true} se um bloco saiu
	 */
	public boolean removeNext() {
		JnpcPlayer jnpc = this.brain.jnpc();
		ServerLevel level = jnpc.level();
		Built built = this.nextBuilt();
		if (built == null) {
			return false;
		}
		int index = lastStanding(level, built);
		if (index < 0) {
			return false;
		}
		BlockPos pos = built.blocks().get(index);
		if (jnpc.blockPosition().below().equals(pos)) {
			return false; // pisando nele (não deveria acontecer: o comportamento o põe no bloco anterior)
		}
		BlockState state = level.getBlockState(pos);
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		PillarClimb.giveBack(jnpc, new ItemStack(state.getBlock().asItem()), built.fromInventory().get(index));
		// A lista no .dat não muda: a desmontagem relê o mundo, e o bloco tirado agora (ar) é pulado. A
		// ponte sai da lista quando não sobra nenhum bloco dela (nextRemovalStand).
		return true;
	}

	/**
	 * Lê as pontes gravadas no .dat (attachment TEMP_BRIDGES) uma vez, juntando-as à lista da memória.
	 */
	private void load() {
		if (this.loaded) {
			return;
		}
		this.loaded = true;
		List<Built> saved = this.brain.jnpc().getData(ModAttachments.TEMP_BRIDGES);
		if (!saved.isEmpty()) {
			this.pending.addAll(0, saved);
			IStillHere.LOGGER.info("JNPC of {} has {} temporary bridge(s) left from before to take down",
					this.brain.jnpc().getPlainTextName(), saved.size());
		}
	}

	/**
	 * Grava no .dat as pontes temporárias de pé: as da lista e a que está sendo feita (se temporária).
	 * Lista vazia não é gravada (o attachment some do arquivo).
	 */
	private void save() {
		this.load(); // nunca gravar por cima de uma lista que ainda não foi lida
		List<Built> all = new ArrayList<>(this.pending);
		if (this.temporary && !this.placed.isEmpty() && this.plan != null) {
			all.add(new Built(this.brain.jnpc().level().dimension(), this.plan.start(),
					List.copyOf(this.placed), List.copyOf(this.placedFromInventory)));
		}
		this.brain.jnpc().setData(ModAttachments.TEMP_BRIDGES, List.copyOf(all));
	}

	/**
	 * Solta o "agachar" do JNPC (fim ou interrupção da desmontagem).
	 */
	public void releaseCrouch() {
		this.brain.jnpc().setShiftKeyDown(false);
	}

	/**
	 * Desiste de desmontar a ponte desta beira (o JNPC não conseguiu chegar lá): ela fica no mundo.
	 *
	 * @param start a beira
	 */
	public void keepAt(BlockPos start) {
		ResourceKey<Level> dimension = this.brain.jnpc().level().dimension();
		this.load();
		if (this.pending.removeIf(built -> built.dimension() == dimension && built.start().equals(start))) {
			this.save();
			IStillHere.LOGGER.info("JNPC of {} could not reach the temporary bridge at {}: it stays in the world",
					this.brain.jnpc().getPlainTextName(), start.toShortString());
		}
	}
}
