/*
 * BlockBreaker.java: as "mãos" do JNPC. Quebra um bloco por vez, pelo MESMO caminho que o servidor
 * usa quando um jogador de verdade segura o botão esquerdo do mouse.
 *
 * POR QUE O CAMINHO NORMAL (DESIGN.md, "Quebra" e "Proteção de terreno"): o cliente de um jogador
 * manda ao servidor três avisos: "comecei a quebrar" (START_DESTROY_BLOCK), "terminei"
 * (STOP_DESTROY_BLOCK) e "desisti" (ABORT_DESTROY_BLOCK). O servidor trata cada um em
 * ServerPlayerGameMode.handleBlockBreakAction. O JNPC chama esse mesmo método. Assim valem, sem
 * código extra:
 *  - o evento PlayerInteractEvent.LeftClickBlock do NeoForge (mods de claim recusam aqui);
 *  - a proteção do spawn, a borda do mundo e o modo aventura;
 *  - o evento BreakBlockEvent do NeoForge (mods de claim e de log de blocos);
 *  - a loot table real com a ferramenta (Fortuna, Toque Suave) e o desgaste real da ferramenta;
 *  - o evento BlockDropsEvent, que manda os drops e o XP para a bolsa (ExpeditionBag).
 *
 * TEMPO DE QUEBRA: o servidor só aceita o "terminei" se já passou tempo suficiente (progresso ≥ 0,7,
 * pela velocidade da ferramenta). O JNPC espera o progresso chegar a 1,0 antes de mandar o STOP,
 * como um jogador segurando o botão. No ar ou debaixo d'água é mais lento, como para um jogador.
 *
 * RITMO DO JNPC (Fase 5, etapa 4): o progresso de cada tick é dividido pelo multiplicador do WorkPace
 * (eficiência de 70% e rendimento decrescente). Só deixa a quebra MAIS LENTA, então o servidor sempre
 * aceita o STOP. Blocos que quebram na hora (progresso ≥ 1 já no START, como plantações) continuam
 * instantâneos: o servidor os quebra antes de o JNPC poder esperar.
 *
 * MODS QUE QUEBRAM VÁRIOS BLOCOS (tipo Tree Capitator) OU EXIGEM VÁRIOS GOLPES: depois do STOP, o
 * JNPC confere o bloco de novo. Se ele mudou ou sumiu, conta como quebrado; se continua igual, a
 * quebra foi recusada.
 *
 * FOLHAGEM (decisão do usuário na Fase 3): folhas e blocos de fungo do Nether que a tarefa NÃO pediu
 * (abrir caminho até um tronco, ganhar mudas) são quebrados só com enxada ou com a mão, nunca com
 * tesoura nem Toque Suave, para caírem mudas e não o bloco de folhas (ver chooseTool).
 *
 * CONEXÕES: criado pelo JnpcBrain (um por JNPC); as tarefas de minerar e coletar (etapa 4) e a
 * colheita da patrulha (etapa 6) chamam start() e olham outcome(); o comando /istillhere debug break
 * testa um bloco só.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.jnpc.WorkPace;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

/**
 * Quebra um bloco por vez, pelo caminho normal do jogador.
 */
public class BlockBreaker {

	/**
	 * Tag de blocos que o JNPC pode quebrar com a mão quando não tem ferramenta melhor (DESIGN.md:
	 * "troncos e terra (e variantes) podem ser quebrados com a mão"; as folhas entram porque o JNPC
	 * pode abrir caminho por folhas naturais até um tronco, ver GatherBehavior). Arquivo:
	 * resources/data/i_still_here/tags/block/jnpc_hand_breakable.json; o host muda por datapack.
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

	/**
	 * Progresso em que o JNPC manda o "terminei". O servidor aceita a partir de 0,7; esperar 1,0 dá
	 * folga. ARMADILHA: com menos de 0,7 o servidor guardaria uma "quebra atrasada" e a terminaria
	 * sozinho depois, sem o JNPC saber.
	 */
	private static final float FINISH_PROGRESS = 1.0F;

	/** "Escolha de ferramenta" que significa "usar a mão" (nenhum espaço do inventário). */
	private static final int HAND = -2;

	/** "Escolha de ferramenta" que significa "não dá para quebrar". */
	private static final int NONE = -1;

	/**
	 * "Escolha de ferramenta" que significa "há uma ferramenta boa dentro de um cinto" (ToolContainers).
	 * Só aparece nas perguntas que não mudam nada (canBreak); quem vai quebrar pega a ferramenta
	 * emprestada e recebe o espaço do inventário onde ela ficou.
	 */
	private static final int IN_BELT = -3;

	/** Como terminou a última quebra. */
	public enum Outcome {
		/** Ainda quebrando. */
		BUSY,
		/** O bloco foi quebrado (ou sumiu sozinho). */
		DONE,
		/** Não quebrou: longe, protegido, sem ferramenta, recusado por um mod... ver problem(). */
		FAILED,
		/**
		 * Interrompido de fora (luta, fuga, troca de tarefa). Separado de FAILED porque o bloco não
		 * tem culpa: a tarefa pode tentar de novo depois.
		 */
		CANCELLED
	}

	/** O JNPC. */
	private final JnpcPlayer jnpc;

	/** O bloco sendo quebrado (ou o último), ou {@code null} se nunca quebrou nada. */
	private @Nullable BlockPos target;

	/** Como era o bloco quando a quebra começou (para saber se ele mudou ou sumiu). */
	private @Nullable BlockState targetState;

	/** Ticks desde o START. */
	private int elapsedTicks;

	/** Multiplicador do tempo deste bloco (WorkPace), fixado no começo da quebra. */
	private double timeMultiplier = 1.0;

	/** Resultado da última quebra. */
	private Outcome outcome = Outcome.DONE;

	/** Por que a última quebra falhou (em português, para o log e o comando de teste). */
	private String problem = "";

	/**
	 * Cria as "mãos" de um JNPC (sem quebrar nada).
	 *
	 * @param jnpc o JNPC
	 */
	public BlockBreaker(JnpcPlayer jnpc) {
		this.jnpc = jnpc;
	}

	// ------------------------------------------------------------------------------------------
	// Começar, acompanhar e cancelar
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa a quebrar um bloco que NÃO é um alvo pedido como "folhas" (folhas quebradas só para
	 * abrir caminho ou para ganhar mudas). Igual a {@code start(pos, false)}.
	 *
	 * @param pos o bloco
	 * @return {@code true} se começou (ou já quebrou); {@code false} se não dá (ver problem())
	 */
	public boolean start(BlockPos pos) {
		return this.start(pos, false);
	}

	/**
	 * Começa a quebrar um bloco. Se ele quebrar na hora (ex.: grama alta), já termina aqui.
	 *
	 * @param pos        o bloco
	 * @param keepLeaves {@code true} só quando a tarefa pediu explicitamente folhas ou blocos de
	 *                   fungo do Nether: aí a tesoura e o Toque Suave valem (ver chooseTool)
	 * @return {@code true} se começou (ou já quebrou); {@code false} se não dá (ver problem())
	 */
	public boolean start(BlockPos pos, boolean keepLeaves) {
		this.cancel();
		ServerLevel level = this.jnpc.level();
		BlockState state = level.getBlockState(pos);
		this.target = pos.immutable();
		if (state.isAir()) {
			return this.fail("não há bloco ali");
		}
		if (state.getDestroySpeed(level, pos) < 0.0F) {
			return this.fail("bloco inquebrável");
		}
		if (!this.jnpc.isWithinBlockInteractionRange(pos, REACH_TOLERANCE)) {
			return this.fail("fora do alcance do braço");
		}
		int slot = chooseTool(this.jnpc, state, keepLeaves);
		if (slot == NONE) {
			return this.fail("sem ferramenta adequada");
		}
		this.equip(slot);
		this.lookAt(pos);

		this.targetState = state;
		this.elapsedTicks = 0;
		// Eficiência de 70% e cansaço da sessão (WorkPace); o relógio é o da Overworld, como o da sessão.
		this.timeMultiplier = WorkPace.blockTimeMultiplier(
				WorkPace.sessionTicks(this.jnpc, this.jnpc.level().getServer().overworld().getGameTime()));
		this.outcome = Outcome.BUSY;
		this.problem = "";
		this.sendAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
		this.jnpc.swing(InteractionHand.MAIN_HAND);
		if (level.getBlockState(pos) != state) {
			this.outcome = Outcome.DONE; // quebrou na hora (bloco frágil ou ferramenta muito rápida)
		}
		return true;
	}

	/**
	 * Roda a cada tick (chamado pelo cérebro). Enquanto quebra: olha para o bloco, balança o braço
	 * e, quando a rachadura termina, manda o STOP.
	 *
	 * <p>A FÓRMULA DO TEMPO é a mesma do servidor: progresso = velocidade por tick × (ticks + 1).
	 * A velocidade por tick ({@code getDestroyProgress}) já leva em conta a ferramenta, os
	 * encantamentos, os efeitos (Pressa, Fadiga), a água e estar no chão.
	 */
	public void tick() {
		if (this.outcome != Outcome.BUSY || this.target == null || this.targetState == null) {
			return;
		}
		ServerLevel level = this.jnpc.level();
		BlockState now = level.getBlockState(this.target);
		if (now != this.targetState) {
			this.outcome = Outcome.DONE; // outro jogador (ou a física) quebrou/trocou o bloco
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
		float progress = (float) (now.getDestroyProgress(this.jnpc, level, this.target) * (this.elapsedTicks + 1) / this.timeMultiplier);
		if (progress < FINISH_PROGRESS) {
			return;
		}
		this.sendAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
		if (level.getBlockState(this.target) == this.targetState) {
			// O jogo não quebrou: proteção do spawn, mod de claim, evento cancelado...
			this.fail("a quebra foi recusada (área protegida?)");
		} else {
			this.outcome = Outcome.DONE;
		}
	}

	/** Para de quebrar o bloco atual (se houver), avisando o servidor como um jogador faria. */
	public void cancel() {
		if (this.outcome == Outcome.BUSY && this.target != null) {
			this.sendAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
			this.outcome = Outcome.CANCELLED;
			this.problem = "cancelado";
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
	public static boolean canBreak(ServerPlayer jnpc, BlockState state) {
		return chooseTool(jnpc, state, false, false) != NONE;
	}

	/**
	 * Igual a {@link #canBreak(ServerPlayer, BlockState)}, para um bloco que a tarefa pediu
	 * explicitamente (folhas pedidas valem com tesoura e Toque Suave).
	 *
	 * @param jnpc       o JNPC
	 * @param state      o bloco
	 * @param keepLeaves {@code true} se o bloco é o alvo pedido pela tarefa
	 * @return {@code true} se há ferramenta adequada ou o bloco pode ir com a mão
	 */
	public static boolean canBreak(ServerPlayer jnpc, BlockState state, boolean keepLeaves) {
		return chooseTool(jnpc, state, keepLeaves, false) != NONE;
	}

	/**
	 * Diz com que item do inventário o jogador quebraria este tipo de bloco, pelas mesmas regras de
	 * {@link #chooseTool} (Fase 4, etapa 6: o minerar longe por valor esperado usa a mesma ferramenta
	 * que o JNPC usaria no mundo, para a loot table e o desgaste baterem).
	 *
	 * <p>Aceita qualquer jogador (ServerPlayer): longe, a conta roda também no JOGADOR que acabou de
	 * entrar, com o mesmo inventário do JNPC.
	 *
	 * @param player     o jogador (o JNPC ou o jogador)
	 * @param state      o bloco
	 * @param keepLeaves {@code true} se o bloco é o alvo pedido pela tarefa
	 * @return a pilha DE VERDADE do inventário (mudá-la muda o inventário), {@link ItemStack#EMPTY}
	 *         para a mão, ou {@code null} se não há com que quebrar
	 */
	public static @Nullable ItemStack toolFor(ServerPlayer player, BlockState state, boolean keepLeaves) {
		int slot = chooseTool(player, state, keepLeaves);
		if (slot == NONE) {
			return null;
		}
		return slot == HAND ? ItemStack.EMPTY : player.getInventory().getItem(slot);
	}

	/**
	 * Diz se um bloco é "folhagem": folhas (tag minecraft:leaves) ou blocos de fungo do Nether (tag
	 * minecraft:wart_blocks). São os blocos em que a tesoura e o Toque Suave mudam o drop (caem como
	 * bloco, sem muda).
	 *
	 * @param state o bloco
	 * @return {@code true} se é folhagem
	 */
	public static boolean isFoliage(BlockState state) {
		return state.is(BlockTags.LEAVES) || state.is(BlockTags.WART_BLOCKS);
	}

	/**
	 * Diz se um item serve para quebrar folhagem que NÃO foi pedida (decisão do usuário na Fase 3:
	 * "nunca usar tesoura em folhas"; só enxada ou a mão). Vale só enxada (tag minecraft:hoes) sem
	 * Toque Suave: com tesoura ou Toque Suave as folhas cairiam como bloco, e o JNPC só pode guardar
	 * folhas quando a tarefa pede.
	 *
	 * @param stack o item
	 * @return {@code true} se pode
	 */
	private static boolean isFoliageTool(ItemStack stack) {
		if (!stack.is(ItemTags.HOES) || stack.is(Tags.Items.TOOLS_SHEAR)) {
			return false;
		}
		// Encantamentos do item (componente de dados "enchantments"); cada chave é um "Holder", a
		// referência ao encantamento registrado. is(SILK_TOUCH) compara pelo nome, sem ID fixo no código.
		for (Holder<Enchantment> enchantment : stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).keySet()) {
			if (enchantment.is(Enchantments.SILK_TOUCH)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Escolhe com o que quebrar.
	 *
	 * <p>Regras, na ordem:
	 * <ol>
	 *   <li>entre os itens do inventário principal (36 espaços), com durabilidade acima do limite
	 *       (gather.min_tool_durability), que soltam o drop do bloco ("ferramenta certa" quando o
	 *       bloco exige), pega o mais rápido. Só vale se for mais rápido que a mão (velocidade 1);</li>
	 *   <li>nenhum assim: se o bloco está na tag de "quebrar com a mão" e não exige ferramenta,
	 *       usa a mão;</li>
	 *   <li>senão, não dá (DESIGN.md: "sem ferramenta adequada a tarefa não começa").</li>
	 * </ol>
	 * Folhagem não pedida (keepLeaves falso): na regra 1 só entram enxadas sem Toque Suave (ver
	 * isFoliageTool); a tesoura nunca.
	 *
	 * @param jnpc       o JNPC
	 * @param state      o bloco
	 * @param keepLeaves {@code true} se o bloco é o alvo pedido pela tarefa
	 * @return o espaço do inventário, {@link #HAND} ou {@link #NONE}
	 */
	private static int chooseTool(ServerPlayer jnpc, BlockState state, boolean keepLeaves) {
		return chooseTool(jnpc, state, keepLeaves, true);
	}

	/**
	 * Igual a {@link #chooseTool(ServerPlayer, BlockState, boolean)}, dizendo se pode tirar uma
	 * ferramenta de um cinto (ToolContainers).
	 *
	 * <p>CINTOS (Fase 5, decisão do usuário em 2026-12-07): depois das ferramentas soltas, olha as de
	 * dentro dos cintos de ferramentas (tag jnpc_tool_containers), com as mesmas regras. Se uma delas for
	 * mais rápida, ela vence: com {@code borrow}, sai do cinto para um espaço vazio do inventário e esse
	 * espaço é a resposta (ela volta ao cinto depois, ver ToolContainers.returnBorrowed); sem
	 * {@code borrow} (só perguntando), a resposta é {@link #IN_BELT}.
	 *
	 * @param jnpc       o JNPC
	 * @param state      o bloco
	 * @param keepLeaves {@code true} se o bloco é o alvo pedido pela tarefa
	 * @param borrow     {@code true} se pode tirar a ferramenta do cinto (quem vai quebrar de verdade)
	 * @return o espaço do inventário, {@link #HAND}, {@link #IN_BELT} ou {@link #NONE}
	 */
	private static int chooseTool(ServerPlayer jnpc, BlockState state, boolean keepLeaves, boolean borrow) {
		boolean onlyFoliageTools = !keepLeaves && isFoliage(state);
		Inventory inventory = jnpc.getInventory();
		int best = NONE;
		float bestSpeed = 1.0F; // a velocidade da mão
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || !hasDurabilityLeft(stack) || (onlyFoliageTools && !isFoliageTool(stack))) {
				continue;
			}
			boolean dropsItem = !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
			float speed = stack.getDestroySpeed(state);
			if (dropsItem && speed > bestSpeed) {
				best = slot;
				bestSpeed = speed;
			}
		}
		// As mesmas regras das ferramentas soltas, para as de dentro dos cintos.
		ToolContainers.Candidate inBelt = ToolContainers.best(jnpc,
				stack -> hasDurabilityLeft(stack) && (!onlyFoliageTools || isFoliageTool(stack))
						&& (!state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state)),
				stack -> stack.getDestroySpeed(state), bestSpeed);
		if (inBelt != null) {
			if (!borrow) {
				// Só conta se der para tirar: sem espaço vazio no inventário, a ferramenta do cinto não
				// sai, e a tarefa ficaria pulando bloco por bloco com "sem ferramenta adequada".
				if (ToolContainers.canBorrow(jnpc)) {
					return IN_BELT;
				}
			} else {
				int borrowed = ToolContainers.borrow(jnpc, inBelt);
				if (borrowed >= 0) {
					return borrowed;
				}
			}
			// Inventário cheio (ou o cinto mudou): segue com as ferramentas soltas.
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
	 * Diz se um item pode ser usado sem risco de quebrar. Vale para ferramentas (aqui) e armas
	 * (CombatEquipment): a mesma chave da config, gather.min_tool_durability.
	 *
	 * @param stack o item
	 * @return {@code true} se o item não gasta durabilidade ou ainda tem mais que o limite da config
	 */
	public static boolean hasDurabilityLeft(ItemStack stack) {
		if (!stack.isDamageableItem()) {
			return true;
		}
		return stack.getMaxDamage() - stack.getDamageValue() > IStillHereConfig.GATHER_MIN_TOOL_DURABILITY.get();
	}

	/**
	 * Põe a ferramenta escolhida na mão principal.
	 *
	 * <p>A mão principal é o espaço selecionado da barra de atalhos (hotbar, espaços 0 a 8). Se a
	 * ferramenta já está na hotbar, só troca a seleção. Se está no resto do inventário, troca de
	 * lugar com o item da mão (o jogador pode voltar com esses dois itens trocados de lugar).
	 *
	 * <p>Para a MÃO: escolhe um espaço da hotbar vazio ou com um item que não gasta durabilidade
	 * (senão a ferramenta da mão se desgastaria à toa, porque o jogo gasta a ferramenta segurada em
	 * qualquer bloco). Se toda a hotbar tiver ferramentas, quebra com o que está na mão.
	 *
	 * @param slot o espaço escolhido ou {@link #HAND}
	 */
	private void equip(int slot) {
		equip(this.jnpc, slot);
	}

	/**
	 * Igual a {@link #equip(int)}, para qualquer JNPC (usado pela quebra acelerada, breakInstantly).
	 *
	 * @param jnpc o JNPC
	 * @param slot o espaço escolhido ou {@link #HAND}
	 */
	private static void equip(JnpcPlayer jnpc, int slot) {
		Inventory inventory = jnpc.getInventory();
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
	// Quebra acelerada (Fase 4, etapa 6c)
	// ------------------------------------------------------------------------------------------

	/**
	 * Quebra um bloco NA HORA, sem esperar a rachadura e sem conferir o alcance do braço. Usado só na
	 * volta do JNPC ao mundo, para aplicar de uma vez o trabalho da patrulha longe (FarCatchUp: colheita
	 * e árvores; decisão do usuário: "sem simular toda a quebra, em ritmo acelerado").
	 *
	 * <p>CAMINHO: a mesma ferramenta de start() (chooseTool), posta na mão, e
	 * {@code gameMode.destroyBlock}: é o passo final do caminho normal (handleBlockBreakAction o chama
	 * quando o jogador termina de quebrar). Valem o evento BreakBlockEvent do NeoForge (mods de claim e
	 * de log), a loot table com a ferramenta, o desgaste e o BlockDropsEvent (drops na bolsa). Desde a
	 * Fase 5 o evento de clique esquerdo (LeftClickBlock) também é perguntado antes ({@link #clickAllowed}),
	 * para os mods de claim que só olham o clique. NÃO passa o tempo de quebra.
	 *
	 * @param jnpc       o JNPC
	 * @param pos        o bloco
	 * @param keepLeaves {@code true} só se a tarefa pediu folhas (ver chooseTool)
	 * @return {@code true} se o bloco saiu (ou mudou)
	 */
	public static boolean breakInstantly(JnpcPlayer jnpc, BlockPos pos, boolean keepLeaves) {
		ServerLevel level = jnpc.level();
		BlockState state = level.getBlockState(pos);
		if (state.isAir() || state.getDestroySpeed(level, pos) < 0.0F) {
			return false;
		}
		int slot = chooseTool(jnpc, state, keepLeaves);
		if (slot == NONE) {
			return false;
		}
		equip(jnpc, slot);
		jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(pos));
		// Fase 5: o clique esquerdo também é perguntado (mods de claim que só olham o clique recusam aqui).
		if (!clickAllowed(jnpc, pos)) {
			return false;
		}
		jnpc.gameMode.destroyBlock(pos);
		return level.getBlockState(pos) != state;
	}

	/**
	 * Pergunta ao jogo e aos outros mods se o JNPC pode começar a quebrar um bloco, sem quebrar nada:
	 * a proteção do spawn e a borda do mundo (mayInteract) e o evento de clique esquerdo do NeoForge
	 * (PlayerInteractEvent.LeftClickBlock, o primeiro que um jogador dispara ao bater num bloco; mods de
	 * claim como o FTB Chunks o cancelam fora da área permitida). Fase 5, ajuste 6c.5.
	 *
	 * <p>"EVENTO" (lembrando): um aviso publicado no event bus do NeoForge; qualquer mod pode escutá-lo
	 * e cancelá-lo. Cancelado = recusado.
	 *
	 * @param jnpc o JNPC
	 * @param pos  o bloco
	 * @return {@code true} se ninguém recusou
	 */
	public static boolean clickAllowed(JnpcPlayer jnpc, BlockPos pos) {
		if (!jnpc.level().mayInteract(jnpc, pos)) {
			return false;
		}
		// A face não importa para a permissão; UP é a de um bloco visto de cima.
		return !CommonHooks.onLeftClickBlock(jnpc, pos, Direction.UP, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK).isCanceled();
	}

	/**
	 * Pergunta pelo EVENTO DE QUEBRA (BreakBlockEvent do NeoForge, o mesmo que gameMode.destroyBlock
	 * dispara) se o JNPC pode quebrar um bloco, sem quebrá-lo. Põe na mão a ferramenta escolhida antes,
	 * porque o evento olha o item da mão (ex.: modo aventura e "pode quebrar"). Usado pela remoção da
	 * árvore inteira (FarCatchUp, ajuste 6c.5), que pergunta por todos os blocos ANTES de tirar algum.
	 *
	 * <p>ARMADILHA: mods de log escutam este evento e podem anotar a quebra já aqui. Se outro bloco da
	 * mesma árvore for recusado depois, a árvore fica de pé e o log terá anotado quebras que não houve.
	 * Raro (um claim costuma cobrir a árvore inteira ou nada dela).
	 *
	 * @param jnpc       o JNPC
	 * @param pos        o bloco
	 * @param keepLeaves ver {@link #chooseTool}
	 * @return {@code true} se ninguém recusou (e há ferramenta para o bloco)
	 */
	public static boolean breakAllowed(JnpcPlayer jnpc, BlockPos pos, boolean keepLeaves) {
		ServerLevel level = jnpc.level();
		BlockState state = level.getBlockState(pos);
		int slot = chooseTool(jnpc, state, keepLeaves);
		if (slot == NONE) {
			return false;
		}
		equip(jnpc, slot);
		return !CommonHooks.fireBlockBreak(level, jnpc.gameMode.getGameModeForPlayer(), jnpc, pos, state).isCanceled();
	}

	/**
	 * Põe na mão principal a ferramenta com que o JNPC quebraria o bloco (mesmas regras de
	 * {@link #chooseTool}) e a devolve.
	 *
	 * @param jnpc       o JNPC
	 * @param state      o bloco
	 * @param keepLeaves ver {@link #chooseTool}
	 * @return o item da mão depois da troca ({@link ItemStack#EMPTY} = mão vazia), ou {@code null} se não
	 *         há com que quebrar
	 */
	public static @Nullable ItemStack equipToolFor(JnpcPlayer jnpc, BlockState state, boolean keepLeaves) {
		int slot = chooseTool(jnpc, state, keepLeaves);
		if (slot == NONE) {
			return null;
		}
		equip(jnpc, slot);
		return jnpc.getMainHandItem();
	}

	// ------------------------------------------------------------------------------------------
	// Detalhes
	// ------------------------------------------------------------------------------------------

	/**
	 * Manda uma ação de quebra ao servidor, como o pacote do cliente faria.
	 *
	 * @param action START, STOP ou ABORT
	 */
	private void sendAction(ServerboundPlayerActionPacket.Action action) {
		BlockPos pos = this.target;
		if (pos == null) {
			return;
		}
		// A face do bloco virada para os olhos do JNPC (o cliente manda a face clicada).
		Vec3 toEyes = this.jnpc.getEyePosition().subtract(Vec3.atCenterOf(pos));
		Direction face = Direction.getApproximateNearest(toEyes.x, toEyes.y, toEyes.z);
		int maxY = this.jnpc.level().getMaxY();
		// O último número é a "sequência" do pacote, usada só para responder ao cliente (não há).
		this.jnpc.gameMode.handleBlockBreakAction(pos, action, face, maxY, 0);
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
