/*
 * ARQUIVO: BlockBreaker.java
 * PAPEL NO MOD: as "mãos" do JNPC: quebram um bloco do jeito que um jogador de verdade quebra.
 *
 * CAMINHO NORMAL DO JOGADOR (regra do CLAUDE.md, para respeitar mods de claim e de log):
 * quando um jogador segura o botão esquerdo, o cliente manda ao servidor "comecei a quebrar"
 * (START_DESTROY_BLOCK) e, quando a rachadura termina, "terminei" (STOP_DESTROY_BLOCK). O servidor
 * trata isso em ServerPlayerGameMode.handleBlockBreakAction, que confere sozinho:
 *  - o alcance do braço (4,5 blocos);
 *  - a proteção do spawn e a borda do mundo (mayInteract);
 *  - o modo aventura (blockActionRestricted);
 *  - os eventos da Fabric (AttackBlockCallback e PlayerBlockBreakEvents), onde mods de claim
 *    costumam recusar a quebra.
 * O JNPC não tem cliente, então esta classe faz o papel dele: manda START, conta o tempo da
 * rachadura com a mesma fórmula do servidor e manda STOP quando ela termina. Fazemos como o mod
 * Carpet, com código próprio.
 *
 * DROPS: START e STOP rodam dentro de ExpeditionBag.runCapturing, então o que cairia no chão
 * (itens e XP) vai para a bolsa de expedição (ver BlockMixin). O desgaste da ferramenta é o do
 * próprio jogo (Inquebrável funciona).
 *
 * FERRAMENTA (decidido na Fase 3):
 *  - usa a melhor ferramenta do inventário para o bloco (a que quebra mais rápido e solta o drop);
 *  - nunca usa uma ferramenta com durabilidade restante menor ou igual a "toolMinDurability"
 *    (config, padrão 10), para nunca quebrar a ferramenta do dono;
 *  - sem ferramenta adequada, só quebra com a mão os blocos da tag "i_still_here:jnpc_hand_breakable"
 *    (troncos e terra e variantes, editável por datapack). Senão, não quebra.
 *
 * CONEXÕES: criado pelo JnpcBrain; usado pelas tarefas de minerar e coletar (etapa 4) e pelo
 * comando /istillhere debug break. Usa ExpeditionBag e IStillHereConfig.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Quebra um bloco por vez, pelo caminho normal do jogador.
 */
public class BlockBreaker {

	/**
	 * Tag de blocos que o JNPC pode quebrar com a mão quando não tem ferramenta melhor.
	 * Arquivo: resources/data/i_still_here/tags/block/jnpc_hand_breakable.json.
	 */
	public static final TagKey<Block> HAND_BREAKABLE = TagKey.create(Registries.BLOCK,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_hand_breakable"));

	/** De quantos em quantos ticks o braço balança enquanto quebra (só visual). */
	private static final int SWING_INTERVAL_TICKS = 4;

	/**
	 * Folga extra de alcance, em blocos, igual à que o servidor aceita do cliente
	 * ({@code isWithinBlockInteractionRange(pos, 1.0)} em handleBlockBreakAction).
	 */
	private static final double REACH_TOLERANCE = 1.0;

	/** "Escolha de ferramenta" que significa "usar a mão" (nenhum espaço do inventário). */
	private static final int HAND = -2;

	/** "Escolha de ferramenta" que significa "não dá para quebrar". */
	private static final int NONE = -1;

	/** Como terminou a última quebra. */
	public enum Outcome {
		/** Ainda quebrando. */
		BUSY,
		/** O bloco foi quebrado (ou sumiu sozinho). */
		DONE,
		/** Não quebrou: longe, protegido, sem ferramenta, recusado por um mod... ver problem(). */
		FAILED
	}

	/** O JNPC. */
	private final JnpcPlayer jnpc;

	/** O bloco sendo quebrado, ou {@code null} se as mãos estão livres. */
	private @Nullable BlockPos target;

	/** Como era o bloco quando a quebra começou (para saber se ele mudou ou sumiu). */
	private @Nullable BlockState targetState;

	/** Ticks desde o START. */
	private int elapsedTicks;

	/** Resultado da última quebra. */
	private Outcome outcome = Outcome.DONE;

	/** Por que a última quebra falhou (em português, para o log e o comando de teste). */
	private String problem = "";

	/**
	 * @param jnpc o JNPC dono das mãos
	 */
	public BlockBreaker(JnpcPlayer jnpc) {
		this.jnpc = jnpc;
	}

	// ------------------------------------------------------------------------------------------
	// Começar, acompanhar e cancelar
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa a quebrar um bloco. Se ele quebrar na hora (ex.: grama alta), já termina aqui.
	 *
	 * @param pos o bloco
	 * @return {@code true} se começou (ou já quebrou); {@code false} se não dá (ver problem())
	 */
	public boolean start(BlockPos pos) {
		this.cancel();
		ServerLevel level = this.jnpc.level();
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			return this.fail("não há bloco ali");
		}
		if (state.getDestroySpeed(level, pos) < 0.0F) {
			return this.fail("bloco inquebrável");
		}
		if (!this.jnpc.isWithinBlockInteractionRange(pos, REACH_TOLERANCE)) {
			return this.fail("fora do alcance do braço");
		}
		int slot = chooseTool(this.jnpc, state);
		if (slot == NONE) {
			return this.fail("sem ferramenta adequada");
		}
		this.equip(slot);
		this.lookAt(pos);

		this.target = pos.immutable();
		this.targetState = state;
		this.elapsedTicks = 0;
		this.outcome = Outcome.BUSY;
		this.problem = "";
		this.sendAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
		this.jnpc.swing(InteractionHand.MAIN_HAND);
		if (level.getBlockState(pos) != state) {
			this.finish(Outcome.DONE); // quebrou na hora (bloco frágil ou ferramenta muito rápida)
		}
		return true;
	}

	/**
	 * Roda a cada tick (chamado pelo cérebro). Enquanto quebra: olha para o bloco, balança o braço
	 * e, quando a rachadura termina, manda o STOP.
	 *
	 * <p>A FÓRMULA DO TEMPO é a mesma do servidor: progresso = velocidade por tick × (ticks + 1).
	 * O servidor aceita o STOP com progresso a partir de 0,7; esperamos chegar a 1,0 para ter
	 * folga. ARMADILHA: se o STOP chegasse com menos de 0,7, o servidor terminaria a quebra sozinho
	 * mais tarde, FORA da captura, e o drop cairia no chão.
	 */
	public void tick() {
		if (this.outcome != Outcome.BUSY || this.target == null || this.targetState == null) {
			return;
		}
		ServerLevel level = this.jnpc.level();
		BlockState now = level.getBlockState(this.target);
		if (now != this.targetState) {
			this.finish(Outcome.DONE); // outro jogador (ou a física) quebrou/trocou o bloco
			return;
		}
		if (!this.jnpc.isWithinBlockInteractionRange(this.target, REACH_TOLERANCE)) {
			this.sendAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
			this.fail("saiu do alcance do braço");
			return;
		}
		this.elapsedTicks++;
		this.lookAt(this.target);
		if (this.elapsedTicks % SWING_INTERVAL_TICKS == 0) {
			this.jnpc.swing(InteractionHand.MAIN_HAND);
		}
		float progress = now.getDestroyProgress(this.jnpc, level, this.target) * (this.elapsedTicks + 1);
		if (progress < 1.0F) {
			return;
		}
		this.sendAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
		if (level.getBlockState(this.target) == this.targetState) {
			// O jogo não quebrou: proteção do spawn, mod de claim, evento cancelado...
			this.fail("a quebra foi recusada (área protegida?)");
		} else {
			this.finish(Outcome.DONE);
		}
	}

	/** Para de quebrar o bloco atual (se houver), avisando o servidor como um jogador faria. */
	public void cancel() {
		if (this.outcome == Outcome.BUSY && this.target != null) {
			this.sendAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
			this.fail("cancelado");
		}
	}

	/** @return {@code true} enquanto está quebrando um bloco */
	public boolean isBusy() {
		return this.outcome == Outcome.BUSY;
	}

	/** @return como terminou a última quebra (BUSY se ainda está quebrando) */
	public Outcome outcome() {
		return this.outcome;
	}

	/** @return por que a última quebra falhou (vazio se não falhou) */
	public String problem() {
		return this.problem;
	}

	/** @return o bloco sendo quebrado (ou o último), ou {@code null} */
	public @Nullable BlockPos target() {
		return this.target;
	}

	// ------------------------------------------------------------------------------------------
	// Ferramenta
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se o JNPC tem com que quebrar este tipo de bloco (ferramenta boa ou a mão). Usado pelas
	 * tarefas para decidir se podem começar, sem quebrar nada.
	 *
	 * @param jnpc  o JNPC
	 * @param state o bloco
	 * @return {@code true} se há ferramenta adequada ou o bloco pode ir com a mão
	 */
	public static boolean canBreak(JnpcPlayer jnpc, BlockState state) {
		return chooseTool(jnpc, state) != NONE;
	}

	/**
	 * Escolhe com o que quebrar.
	 *
	 * <p>Regras, na ordem:
	 * <ol>
	 *   <li>Entre os itens do inventário principal (36 espaços), com durabilidade acima do limite,
	 *       que soltam o drop do bloco ("ferramenta certa" quando o bloco exige), pega o mais rápido.
	 *       Só vale se for mais rápido que a mão (velocidade maior que 1).</li>
	 *   <li>Nenhum assim: se o bloco está na tag de "quebrar com a mão" e não exige ferramenta,
	 *       usa a mão.</li>
	 *   <li>Senão, não dá.</li>
	 * </ol>
	 *
	 * @param jnpc  o JNPC
	 * @param state o bloco
	 * @return o espaço do inventário, {@link #HAND} ou {@link #NONE}
	 */
	private static int chooseTool(JnpcPlayer jnpc, BlockState state) {
		Inventory inventory = jnpc.getInventory();
		int best = NONE;
		float bestSpeed = 1.0F; // a velocidade da mão
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || !hasDurabilityLeft(stack)) {
				continue;
			}
			boolean dropsItem = !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
			float speed = stack.getDestroySpeed(state);
			if (dropsItem && speed > bestSpeed) {
				best = slot;
				bestSpeed = speed;
			}
		}
		if (best != NONE) {
			return best;
		}
		if (state.is(HAND_BREAKABLE) && !state.requiresCorrectToolForDrops()) {
			return HAND;
		}
		return NONE;
	}

	/**
	 * @param stack o item
	 * @return {@code true} se o item não gasta durabilidade ou ainda tem mais que o limite da config
	 */
	private static boolean hasDurabilityLeft(ItemStack stack) {
		if (!stack.isDamageableItem()) {
			return true;
		}
		return stack.getMaxDamage() - stack.getDamageValue() > IStillHereConfig.get().toolMinDurability;
	}

	/**
	 * Põe a ferramenta escolhida na mão principal.
	 *
	 * <p>A mão principal é o espaço selecionado da barra de atalhos (hotbar, espaços 0 a 8). Se a
	 * ferramenta já está na hotbar, só troca a seleção. Se está no resto do inventário, troca de
	 * lugar com o item da mão (o dono pode voltar com esses dois itens trocados de lugar).
	 *
	 * <p>Para a MÃO: escolhe um espaço da hotbar vazio ou com um item que não gasta durabilidade
	 * (senão a ferramenta da mão se desgastaria à toa, porque o jogo gasta a ferramenta segurada
	 * em qualquer bloco). Se toda a hotbar tiver ferramentas, quebra com o que está na mão.
	 *
	 * @param slot o espaço escolhido ou {@link #HAND}
	 */
	private void equip(int slot) {
		Inventory inventory = this.jnpc.getInventory();
		if (slot == HAND) {
			if (!inventory.getSelectedItem().isDamageableItem()) {
				return;
			}
			for (int hotbar = 0; hotbar < Inventory.SELECTION_SIZE; hotbar++) {
				if (!inventory.getItem(hotbar).isDamageableItem()) {
					inventory.setSelectedSlot(hotbar);
					return;
				}
			}
			return;
		}
		if (Inventory.isHotbarSlot(slot)) {
			inventory.setSelectedSlot(slot);
			return;
		}
		int selected = inventory.getSelectedSlot();
		ItemStack inHand = inventory.getItem(selected);
		inventory.setItem(selected, inventory.getItem(slot));
		inventory.setItem(slot, inHand);
	}

	// ------------------------------------------------------------------------------------------
	// Detalhes
	// ------------------------------------------------------------------------------------------

	/**
	 * Manda uma ação de quebra ao servidor, como o pacote do cliente faria, com os drops indo para
	 * a bolsa de expedição.
	 *
	 * @param action START, STOP ou ABORT
	 */
	private void sendAction(ServerboundPlayerActionPacket.Action action) {
		BlockPos pos = this.target;
		if (pos == null) {
			return;
		}
		Direction face = Direction.getApproximateNearest(this.jnpc.getEyePosition().subtract(Vec3.atCenterOf(pos)));
		int maxY = this.jnpc.level().getMaxY();
		// O último número é a "sequência" do pacote, usada só para responder ao cliente (não há).
		ExpeditionBag.runCapturing(this.jnpc, () -> this.jnpc.gameMode.handleBlockBreakAction(pos, action, face, maxY, 0));
	}

	/**
	 * Vira o rosto do JNPC para o centro do bloco (só visual: o servidor não exige).
	 *
	 * @param pos o bloco
	 */
	private void lookAt(BlockPos pos) {
		this.jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(pos));
	}

	/**
	 * Termina a quebra atual.
	 *
	 * @param result DONE ou FAILED
	 */
	private void finish(Outcome result) {
		this.outcome = result;
	}

	/**
	 * Marca falha com o motivo.
	 *
	 * @param reason o motivo, em português
	 * @return sempre {@code false} (para usar como "return this.fail(...)" em start)
	 */
	private boolean fail(String reason) {
		this.outcome = Outcome.FAILED;
		this.problem = reason;
		return false;
	}
}
