/*
 * FarWork.java: o rendimento da tarefa enquanto o JNPC esteve longe (Fase 4, etapa 6).
 *
 * DECISÃO DO USUÁRIO (2026-12-06): minerar/coletar longe é por VALOR ESPERADO. Nenhum bloco é
 * quebrado no mundo. Ao sair do mundo, o WorkScanner anotou na ficha os blocos-alvo da área
 * (WorkProfile). Aqui, quando o tempo longe é aplicado (JNPC voltando ao mundo ou dono entrando; ver
 * FarClock.catchUp), cada bloco "minerado" sai dessa lista e vira:
 *  - os drops da loot table real do bloco, com a ferramenta que o JNPC usaria (Fortuna e Toque Suave
 *    valem; mesma escolha do BlockBreaker), direto na bolsa de expedição;
 *  - o XP do bloco (minérios), pelo mesmo cálculo do evento de drops do NeoForge;
 *  - 1 ponto de desgaste na ferramenta (o Inquebrável vale), como ao quebrar um bloco no mundo.
 *
 * QUANTOS BLOCOS: o tempo que o JNPC passou trabalhando na linha (FarClock.Result.taskTicks: sem o
 * tempo do "sem comida" e do modo bolsa cheia) é gasto bloco a bloco. Cada bloco custa:
 *     (tempo de quebra com a ferramenta + far.walk_seconds_per_block) x far.work_time_multiplier
 * O multiplicador (padrão 3) é o FREIO ANTI-FARM decidido pelo usuário: como os blocos reais continuam
 * no mundo, a próxima sessão longe pode "minerar" os mesmos de novo.
 *
 * QUANDO PARA: acabou o tempo; acabou a lista (a sobra se perde: o tempo longe conta só para a linha
 * atual, decisão B do usuário); a bolsa encheu (o que não coube se perde, como drops no chão longe;
 * TODO(fase4): etapa 7, ida ao baú longe); ou não há mais ferramenta para nenhum bloco da lista (a
 * ferramenta chegou ao limite gather.min_tool_durability, como ao vivo).
 *
 * O QUE FICA DE FORA: efeitos que só existem no mundo (a traça da pedra infestada, a água do gelo
 * quebrado) e os blocos de acesso do veio (o JNPC ao vivo quebra pedra para chegar a um minério
 * escondido; longe, só os blocos-alvo contam).
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.ai.BlockBreaker;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.WorkProfile;
import dev.istillhere.task.JnpcTask;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;

/**
 * Aplica o rendimento longe. Só métodos estáticos.
 */
public final class FarWork {

	/** Ticks em um segundo (o jogo roda 20 ticks por segundo). */
	private static final double TICKS_PER_SECOND = 20.0;

	/**
	 * Divisor do progresso de quebra por tick com a ferramenta certa (30) e sem ela (100). Mesma conta
	 * de BlockBehaviour.getDestroyProgress na 26.1.2: progresso = velocidade / dureza / divisor.
	 */
	private static final float CORRECT_TOOL_DIVISOR = 30.0F;

	/** Ver {@link #CORRECT_TOOL_DIVISOR}. */
	private static final float WRONG_TOOL_DIVISOR = 100.0F;

	/** Só métodos estáticos: ninguém cria um FarWork. */
	private FarWork() {
	}

	/**
	 * O que o rendimento longe deu, para o log.
	 *
	 * @param mined  quantos blocos de cada tipo foram "minerados"
	 * @param items  quantos itens entraram na bolsa
	 * @param xp     quanto XP entrou na bolsa
	 * @param reason por que parou (em inglês, para o log)
	 */
	public record Summary(Map<Identifier, Integer> mined, int items, int xp, String reason) {

		/** @return quantos blocos ao todo */
		public int total() {
			return this.mined.values().stream().mapToInt(Integer::intValue).sum();
		}
	}

	/**
	 * Gasta o tempo de trabalho longe na lista de blocos da ficha.
	 *
	 * @param player    quem recebe (o JNPC que voltou ou o dono que entrou; os dois têm o mesmo inventário)
	 * @param record    a ficha da sessão longe (com a anotação {@link JnpcRecord#work()})
	 * @param taskTicks ticks que o JNPC passou trabalhando na linha (FarClock)
	 * @return o resumo, ou {@code null} se não havia nada a fazer
	 */
	public static Summary apply(ServerPlayer player, JnpcRecord record, long taskTicks) {
		WorkProfile work = record.work();
		if (work.line() < 0 || work.blocks().isEmpty() || taskTicks <= 0L) {
			return null;
		}
		// O livro pode ter mudado entre a saída e agora (o dono não mexe nele longe, mas um operador
		// pode). Só vale se a linha anotada ainda for um minerar/coletar.
		List<JnpcTask> tasks = ToDoListBook.readTasksQuietly(player);
		if (work.line() >= tasks.size() || !(tasks.get(work.line()) instanceof JnpcTask.Gather)) {
			return null;
		}
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition(); // só para a loot table (ORIGIN) e o sorteio do XP
		RandomSource random = player.getRandom();
		double multiplier = IStillHereConfig.FAR_WORK_TIME_MULTIPLIER.get();
		double walkTicks = IStillHereConfig.FAR_WALK_SECONDS_PER_BLOCK.get() * TICKS_PER_SECOND;
		boolean blockDrops = level.getGameRules().get(GameRules.BLOCK_DROPS);

		// Cópia da lista que vai diminuindo. Blocos de mods removidos (ID desconhecido) ficam de fora.
		List<BlockState> states = new ArrayList<>();
		List<Integer> left = new ArrayList<>();
		for (WorkProfile.BlockCount entry : work.blocks()) {
			BuiltInRegistries.BLOCK.getOptional(entry.block()).ifPresent(block -> {
				states.add(block.defaultBlockState());
				left.add(entry.count());
			});
		}

		Map<Identifier, Integer> mined = new LinkedHashMap<>();
		int items = 0;
		int xp = 0;
		double budget = taskTicks;
		String reason = "time over";
		while (true) {
			int remaining = left.stream().mapToInt(Integer::intValue).sum();
			if (remaining <= 0) {
				reason = "no target left in the area";
				break;
			}
			// Sorteia o tipo de bloco pelo tamanho da pilha: num veio de 30 carvões e 2 diamantes, o
			// carvão sai antes na maioria das vezes, como o JNPC que pega o bloco mais perto.
			int pick = random.nextInt(remaining);
			int index = 0;
			while (pick >= left.get(index)) {
				pick -= left.get(index);
				index++;
			}
			BlockState state = states.get(index);
			ItemStack tool = BlockBreaker.toolFor(player, state, true);
			double digTicks = tool == null ? -1.0 : digTicks(player, level, pos, state, tool);
			if (digTicks < 0.0) {
				// Sem ferramenta (ou a ferramenta chegou ao limite) ou bloco inquebrável: este tipo sai da conta.
				left.set(index, 0);
				reason = "no usable tool left";
				continue;
			}
			double cost = (digTicks + walkTicks) * multiplier;
			if (budget < cost) {
				reason = "time over";
				break;
			}
			budget -= cost;
			left.set(index, left.get(index) - 1);

			// Drops pela loot table do bloco, como Block.getDrops ao quebrar (com quem quebrou e a ferramenta).
			boolean bagFull = false;
			if (blockDrops) {
				for (ItemStack drop : Block.getDrops(state, level, pos, null, player, tool)) {
					int count = drop.getCount();
					ExpeditionBag.insert(player, drop); // diminui "drop" no que coube
					items += count - drop.getCount();
					bagFull |= !drop.isEmpty();
				}
				// XP: o mesmo cálculo do BlockDropsEvent do NeoForge (XP do bloco + efeitos de encantamento).
				int blockXp = EnchantmentHelper.processBlockExperience(level, tool, state.getExpDrop(level, pos, null, player, tool));
				ExpeditionBag.addXp(player, blockXp);
				xp += Math.max(0, blockXp);
			}
			// Desgaste: 1 ponto por bloco com dureza maior que zero (como Item.mineBlock das ferramentas).
			if (!tool.isEmpty() && tool.isDamageableItem() && state.getDestroySpeed(level, pos) != 0.0F) {
				tool.hurtAndBreak(1, level, player, item -> {
				});
			}
			mined.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()), 1, Integer::sum);
			if (bagFull) {
				reason = "bag full"; // TODO(fase4): etapa 7 (levar ao Baú de Expedição longe)
				break;
			}
		}
		Summary summary = new Summary(mined, items, xp, reason);
		IStillHere.LOGGER.info("Far work of {}: {} block(s) {} -> {} item(s) and {} XP in the bag; stopped: {}",
				player.getPlainTextName(), summary.total(), mined, items, xp, reason);
		return summary;
	}

	/**
	 * Ticks para quebrar um bloco com uma ferramenta, pela conta do jogo (Player.getDestroySpeed e
	 * BlockBehaviour.getDestroyProgress da 26.1.2): velocidade da ferramenta, mais a Eficiência (que na
	 * 26.1 é um atributo dado pelo encantamento), dividida pela dureza do bloco e por 30 (ferramenta
	 * certa) ou 100.
	 *
	 * <p>Fica de fora o que depende do momento (efeitos de Pressa e Fadiga, estar na água ou no ar):
	 * longe o JNPC é tratado como de pé no chão, sem efeitos.
	 *
	 * @param player o jogador (só para o "ferramenta certa" do NeoForge)
	 * @param level  o mundo
	 * @param pos    uma posição qualquer (a dureza de alguns blocos de mods depende dela)
	 * @param state  o bloco
	 * @param tool   a ferramenta ({@link ItemStack#EMPTY} = a mão)
	 * @return os ticks, ou -1 se o bloco é inquebrável
	 */
	private static double digTicks(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, ItemStack tool) {
		float hardness = state.getDestroySpeed(level, pos);
		if (hardness < 0.0F) {
			return -1.0; // inquebrável (ex.: rocha-mãe)
		}
		if (hardness == 0.0F) {
			return 1.0; // quebra na hora (ex.: grama alta)
		}
		float speed = tool.isEmpty() ? 1.0F : tool.getDestroySpeed(state);
		if (speed > 1.0F) {
			// Eficiência: soma os modificadores de "eficiência de mineração" que os encantamentos da
			// ferramenta dariam na mão principal (só os de somar, que é como a Eficiência funciona).
			float[] bonus = {0.0F};
			EnchantmentHelper.forEachModifier(tool, EquipmentSlot.MAINHAND, (attribute, modifier) -> {
				if (attribute.is(Attributes.MINING_EFFICIENCY) && modifier.operation() == AttributeModifier.Operation.ADD_VALUE) {
					bonus[0] += (float) modifier.amount();
				}
			});
			speed += bonus[0];
		}
		boolean correct = !state.requiresCorrectToolForDrops() || (!tool.isEmpty() && tool.isCorrectToolForDrops(state));
		float progress = speed / hardness / (correct ? CORRECT_TOOL_DIVISOR : WRONG_TOOL_DIVISOR);
		return Math.ceil(1.0 / progress);
	}
}
