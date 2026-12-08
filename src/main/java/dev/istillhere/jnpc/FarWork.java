/*
 * FarWork.java: o rendimento da tarefa enquanto o JNPC esteve longe (Fase 4, etapa 6).
 *
 * DECISÃO DO USUÁRIO (2026-12-06): minerar/coletar longe é por VALOR ESPERADO. Nenhum bloco é
 * quebrado no mundo. Ao sair do mundo, o WorkScanner anotou na ficha os blocos-alvo da área
 * (WorkProfile). Aqui, quando o tempo longe é aplicado (JNPC voltando ao mundo ou jogador entrando; ver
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
 * no mundo, a próxima sessão longe pode "minerar" os mesmos de novo. O tempo de quebra também passa
 * pelo ritmo do JNPC (WorkPace, Fase 5, etapa 4: eficiência de 70% e rendimento decrescente), contado
 * no instante de cada bloco: (horas da sessão até a saída para longe) + (trabalho já gasto).
 *
 * BOLSA CHEIA (etapa 7c): o JNPC "vai" ao Baú de Expedição (FarDeposit): a ida e volta sai do tempo
 * de trabalho, a bolsa é guardada de verdade e o trabalho continua. O que não coube na bolsa no
 * último bloco entra nela depois do depósito.
 *
 * QUANDO PARA: acabou o tempo; acabou a lista (a sobra se perde: o tempo longe conta só para a linha
 * atual, decisão B do usuário); a bolsa encheu e não deu para guardar (sem baú, baú em outra dimensão,
 * recusado ou cheio: o que não coube se perde, como drops no chão longe); ou não há mais ferramenta
 * para nenhum bloco da lista (a ferramenta chegou ao limite gather.min_tool_durability, como ao vivo).
 *
 * CAÇA (etapa 6b; decisão do usuário: só valor esperado): na linha "caçar" e na patrulha ativa, a cada
 * patrol.hunt_interval x far.hunt_interval_multiplier minutos de trabalho (o freio anti-farm: os
 * animais reais continuam vivos), um animal sai da lista anotada pelo WorkScanner e vira:
 *  - um sorteio da loot table real dele, como se o JNPC o tivesse derrotado (a Pilhagem da arma vale);
 *  - o XP dele na bolsa;
 *  - o desgaste da arma pelos golpes necessários (a mesma conta das lutas esperadas, FarCombat), nunca
 *    abaixo do limite gather.min_tool_durability.
 * A primeira caça respeita o intervalo que já corria ao sair do mundo (ficha: huntReadyAt). Na volta
 * ao mundo, o intervalo da caça ao vivo continua de onde a conta longe parou (continueHuntInterval,
 * ajuste 6b.4 da Fase 5). Com a bolsa cheia, a sobra do animal entra na bolsa depois do depósito
 * (ajuste 7c.6 da Fase 5).
 *
 * O QUE FICA DE FORA: efeitos que só existem no mundo (a traça da pedra infestada, a água do gelo
 * quebrado) e os blocos de acesso do veio (o JNPC ao vivo quebra pedra para chegar a um minério
 * escondido; longe, só os blocos-alvo contam).
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.ai.BlockBreaker;
import dev.istillhere.ai.CombatEquipment;
import dev.istillhere.ai.ToolContainers;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.data.WorkProfile;
import dev.istillhere.task.JnpcTask;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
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
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.jetbrains.annotations.Nullable;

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

	/** Motivo de parada "nenhuma ferramenta serve mais" (todas chegaram ao limite de durabilidade). */
	private static final String NO_TOOL = "no usable tool left";

	/**
	 * O que o rendimento longe deu, para o log.
	 *
	 * @param mined  quantos blocos (ou animais, na caça) de cada tipo foram "minerados" (caçados)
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
	 * Gasta o tempo de trabalho longe na anotação da ficha: blocos (minerar/coletar) ou animais
	 * (caçar, patrulha ativa).
	 *
	 * @param player    quem recebe (o JNPC que voltou ou o jogador que entrou; os dois têm o mesmo inventário)
	 * @param record    a ficha da sessão longe (com a anotação {@link JnpcRecord#work()})
	 * @param taskTicks ticks que o JNPC passou trabalhando na linha (FarClock)
	 * @return o resumo, ou {@code null} se não havia nada a fazer
	 */
	public static @Nullable Summary apply(ServerPlayer player, JnpcRecord record, long taskTicks) {
		WorkProfile work = record.work();
		if (work.line() < 0) {
			return null; // nada anotado (tarefa que não rende longe)
		}
		if (taskTicks <= 0L) {
			IStillHere.LOGGER.info("Far work of {}: no working time in this session", player.getPlainTextName());
			return null;
		}
		// O livro pode ter mudado entre a saída e agora (o jogador não mexe nele longe, mas um operador
		// pode). Só vale se a linha anotada ainda for do mesmo tipo.
		List<JnpcTask> tasks = ToDoListBook.readTasksQuietly(player);
		if (work.line() >= tasks.size()) {
			IStillHere.LOGGER.info("Far work of {}: line {} is no longer in the book", player.getPlainTextName(), work.line());
			return null;
		}
		JnpcTask task = tasks.get(work.line());
		if (task instanceof JnpcTask.Expedition) {
			return applyExpedition(player, record, work, taskTicks);
		}
		if (task instanceof JnpcTask.Gather && !work.blocks().isEmpty()) {
			return applyBlocks(player, record, work, taskTicks);
		}
		if ((task instanceof JnpcTask.Hunt || task instanceof JnpcTask.Patrol) && !work.animals().isEmpty()) {
			return applyHunts(player, record, work, taskTicks);
		}
		// Patrulha sem animal anotado (pacífica, ou nenhum animal na área): normal, nada a dizer. A
		// colheita e as árvores dela são feitas de verdade na volta ao mundo (FarCatchUp, etapa 6c).
		if (!(task instanceof JnpcTask.Patrol)) {
			IStillHere.LOGGER.info("Far work of {}: line {} changed in the book or has nothing to do ({})", player.getPlainTextName(),
					work.line(), task.describe());
		}
		return null;
	}

	/**
	 * Expedição longe (Fase 5): o JNPC trabalha no lugar como numa patrulha ativa que também minera e
	 * corta. No MESMO tempo de trabalho: os blocos da foto do lugar (bloco a bloco, como o minerar), a
	 * caça (um animal a cada intervalo, como a patrulha ativa) e, uma vez, os baús fechados da estrutura
	 * (cada baú sorteia a loot table dele; a recompensa do lugar arredondada é o número de sorteios). Os
	 * baús só rendem de novo depois de expedition.loot_cooldown_hours (ExpeditionPlaces.markLootUsed).
	 *
	 * @param player    quem recebe
	 * @param record    a ficha
	 * @param work      a anotação da expedição
	 * @param taskTicks ticks de trabalho
	 * @return o resumo (somado)
	 */
	private static Summary applyExpedition(ServerPlayer player, JnpcRecord record, WorkProfile work, long taskTicks) {
		Map<Identifier, Integer> done = new LinkedHashMap<>();
		int items = 0;
		int xp = 0;
		List<String> reasons = new ArrayList<>();
		if (!work.blocks().isEmpty()) {
			Summary blocks = applyBlocks(player, record, work, taskTicks);
			blocks.mined().forEach((id, count) -> done.merge(id, count, Integer::sum));
			items += blocks.items();
			xp += blocks.xp();
			reasons.add("blocks: " + blocks.reason());
		}
		if (!work.animals().isEmpty()) {
			Summary hunts = applyHunts(player, record, work, taskTicks);
			hunts.mined().forEach((id, count) -> done.merge(id, count, Integer::sum));
			items += hunts.items();
			xp += hunts.xp();
			reasons.add("hunt: " + hunts.reason());
		}
		if (!work.chests().isEmpty()) {
			int rolls = Math.max(1, Math.round(work.reward()));
			int chestItems = 0;
			for (WorkProfile.LootCount chest : work.chests()) {
				chestItems += rollChest(player, record, chest.table(), chest.count() * rolls);
				done.merge(chest.table(), chest.count(), Integer::sum);
			}
			items += chestItems;
			ExpeditionPlaces.markLootUsed(player);
			reasons.add("chests: " + chestItems + " item(s) in " + rolls + " roll(s) each");
		}
		Summary summary = new Summary(done, items, xp, reasons.isEmpty() ? "nothing to do in this place" : String.join("; ", reasons));
		IStillHere.LOGGER.info("Far expedition of {}: {} -> {} item(s) and {} XP in the bag ({}); difficulty x{}, reward x{}",
				player.getPlainTextName(), done, items, xp, summary.reason(), work.difficulty(), work.reward());
		return summary;
	}

	/**
	 * Sorteia a loot table de um baú de estrutura e põe o resultado na bolsa (o que não couber vai ao
	 * Baú de Expedição pela ida e volta longe, como nos blocos; sem baú, se perde).
	 *
	 * <p>Os parâmetros são os do jogo ao abrir um baú de estrutura (RandomizableContainer.unpackLootTable):
	 * o lugar e quem abriu, com a sorte dele.
	 *
	 * @param player quem recebe
	 * @param record a ficha (depósito)
	 * @param table  o ID da loot table
	 * @param rolls  quantos sorteios
	 * @return quantos itens entraram na bolsa (ou no baú)
	 */
	private static int rollChest(ServerPlayer player, JnpcRecord record, Identifier table, int rolls) {
		ServerLevel level = player.level();
		LootTable loot = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, table));
		if (loot == LootTable.EMPTY) {
			return 0; // loot table de um mod removido
		}
		int items = 0;
		for (int i = 0; i < rolls; i++) {
			LootParams params = new LootParams.Builder(level)
					.withParameter(LootContextParams.ORIGIN, player.position())
					.withParameter(LootContextParams.THIS_ENTITY, player)
					.withLuck(player.getLuck())
					.create(LootContextParamSets.CHEST);
			List<ItemStack> overflow = new ArrayList<>();
			for (ItemStack drop : loot.getRandomItems(params)) {
				int count = drop.getCount();
				ExpeditionBag.insert(player, drop);
				items += count - drop.getCount();
				if (!drop.isEmpty()) {
					overflow.add(drop);
				}
			}
			if (!overflow.isEmpty()) {
				int before = overflow.stream().mapToInt(ItemStack::getCount).sum();
				if (FarDeposit.depositAndInsert(player, record, overflow) == FarDeposit.NOT_DEPOSITED) {
					break; // bolsa cheia e sem baú: o resto se perde, como drops no chão longe
				}
				items += before - overflow.stream().mapToInt(ItemStack::getCount).sum();
			}
		}
		return items;
	}

	/**
	 * Faz o minerar/coletar longe ({@link #mineBlocks}) e, no fim, devolve aos cintos de ferramentas
	 * (ToolBelt) as ferramentas que a conta tirou deles (BlockBreaker.toolFor pega emprestado, como ao
	 * vivo; ver ToolContainers).
	 *
	 * @param player    quem recebe (o JNPC ou o jogador que entrou)
	 * @param record    a ficha
	 * @param work      o trabalho
	 * @param taskTicks o tempo de trabalho
	 * @return o resumo
	 */
	private static Summary applyBlocks(ServerPlayer player, JnpcRecord record, WorkProfile work, long taskTicks) {
		try {
			return mineBlocks(player, record, work, taskTicks);
		} finally {
			ToolContainers.returnBorrowed(player);
		}
	}

	/**
	 * Minerar/coletar longe: gasta o tempo bloco a bloco (ver o cabeçalho).
	 *
	 * @param player    quem recebe
	 * @param record    a ficha (para o depósito: mudas reservadas)
	 * @param work      a anotação (com os blocos)
	 * @param taskTicks ticks de trabalho
	 * @return o resumo
	 */
	private static Summary mineBlocks(ServerPlayer player, JnpcRecord record, WorkProfile work, long taskTicks) {
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition(); // só para a loot table (ORIGIN) e o sorteio do XP
		RandomSource random = player.getRandom();
		// Expedição (Fase 5): a recompensa do lugar encurta o tempo por bloco (mais perigo, mais
		// recompensa). Nas outras tarefas, reward = 1.
		double multiplier = IStillHereConfig.FAR_WORK_TIME_MULTIPLIER.get() / Math.max(0.01, work.reward());
		// Ticks de sessão quando o JNPC saiu do mundo; o trabalho longe soma a partir daí (WorkPace).
		long sessionAtFar = WorkPace.sessionTicks(player, record.farSince());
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
		// Pontos normais gastos em cada ferramenta. IdentityHashMap: a chave é o próprio item, não um igual.
		Map<ItemStack, Integer> toolPoints = new IdentityHashMap<>();
		int items = 0;
		int xp = 0;
		double budget = taskTicks;
		int deposits = 0;
		String reason = "time over";
		while (true) {
			int remaining = left.stream().mapToInt(Integer::intValue).sum();
			if (remaining <= 0) {
				// Sem ferramenta para os tipos que sobraram, o motivo continua sendo a ferramenta.
				if (!reason.equals(NO_TOOL)) {
					reason = "no target left in the area";
				}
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
				reason = NO_TOOL;
				continue;
			}
			double pace = WorkPace.blockTimeMultiplier(sessionAtFar + (long) (taskTicks - budget));
			double cost = (digTicks * pace + walkTicks) * multiplier;
			if (budget < cost) {
				reason = "time over";
				break;
			}
			budget -= cost;
			left.set(index, left.get(index) - 1);

			// Drops pela loot table do bloco, como Block.getDrops ao quebrar (com quem quebrou e a ferramenta).
			List<ItemStack> overflow = new ArrayList<>();
			if (blockDrops) {
				// O BlockDropsEvent é disparado como ao quebrar de verdade (FarEvents): encantamentos de
				// mods que agem nele (ex.: Dádiva da Terra do Apothic Enchanting) valem longe também.
				FarEvents.BlockResult result = FarEvents.blockDrops(player, level, pos, state,
						Block.getDrops(state, level, pos, null, player, tool), tool);
				for (ItemStack drop : result.items()) {
					int count = drop.getCount();
					ExpeditionBag.insert(player, drop); // diminui "drop" no que coube
					items += count - drop.getCount();
					if (!drop.isEmpty()) {
						overflow.add(drop); // não coube: espera o depósito
					}
				}
				// XP: o do evento (XP do bloco + efeitos de encantamento, calculado pelo NeoForge).
				ExpeditionBag.addXp(player, result.xp());
				xp += result.xp();
			}
			// Desgaste: 1 ponto por bloco com dureza maior que zero (como Item.mineBlock das ferramentas).
			// Aos poucos, para a ferramenta parar no limite da config; o extra do JNPC entra no fim, sobre
			// o total (1 ponto x 15% arredondado para baixo daria sempre zero).
			if (!tool.isEmpty() && tool.isDamageableItem() && state.getDestroySpeed(level, pos) != 0.0F) {
				ExtraWear.hurtFarRaw(tool, 1, level, player);
				toolPoints.merge(tool, 1, Integer::sum);
			}
			mined.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()), 1, Integer::sum);
			if (!overflow.isEmpty()) {
				// Bolsa cheia (etapa 7c): ida ao Baú de Expedição; sem ela, para aqui.
				int before = overflow.stream().mapToInt(ItemStack::getCount).sum();
				long trip = FarDeposit.depositAndInsert(player, record, overflow); // a sobra entra na bolsa
				if (trip == FarDeposit.NOT_DEPOSITED) {
					reason = "bag full";
					break;
				}
				budget -= trip;
				deposits++;
				items += before - overflow.stream().mapToInt(ItemStack::getCount).sum(); // o resto (baú cheio) se perde
			}
		}
		if (deposits > 0) {
			reason += ", after " + deposits + " trip(s) to the expedition chest";
		}
		// O desgaste a mais do JNPC (balance.extra_wear) sobre o total de cada ferramenta.
		for (Map.Entry<ItemStack, Integer> used : toolPoints.entrySet()) {
			int extra = ExtraWear.applyFarExtra(used.getKey(), used.getValue(), level, player);
			if (extra > 0) {
				IStillHere.LOGGER.info("Far work of {}: {} wore {} point(s) + {} extra", player.getPlainTextName(),
						used.getKey().getHoverName().getString(), used.getValue(), extra);
			}
		}
		Summary summary = new Summary(mined, items, xp, reason);
		IStillHere.LOGGER.info("Far work of {}: {} block(s) {} -> {} item(s) and {} XP in the bag; stopped: {}",
				player.getPlainTextName(), summary.total(), mined, items, xp, reason);
		return summary;
	}

	/**
	 * Caça longe: um animal da lista a cada intervalo de trabalho (ver o cabeçalho).
	 *
	 * @param player    quem recebe
	 * @param record    a ficha (huntReadyAt e farSince: o intervalo que já corria)
	 * @param work      a anotação (com os animais)
	 * @param taskTicks ticks de trabalho
	 * @return o resumo
	 */
	private static Summary applyHunts(ServerPlayer player, JnpcRecord record, WorkProfile work, long taskTicks) {
		RandomSource random = player.getRandom();
		// Expedição (Fase 5): a recompensa do lugar encurta o intervalo (nas outras tarefas, reward = 1).
		long interval = Math.max((long) IStillHereConfig.ticks(IStillHereConfig.HUNT_FAR_MIN_INTERVAL_SECONDS), (long) (IStillHereConfig.PATROL_HUNT_INTERVAL.get() * 1200.0
				* IStillHereConfig.FAR_HUNT_INTERVAL_MULTIPLIER.get() / Math.max(0.01, work.reward())));
		// A primeira caça: quando acabar o intervalo que já corria ao sair (huntReadyAt é um tick do
		// relógio do mundo; farSince também). 0 = já podia caçar ao sair.
		long next = record.huntReadyAt() > record.farSince() ? record.huntReadyAt() - record.farSince() : 0L;
		long sessionAtFar = WorkPace.sessionTicks(player, record.farSince());

		List<Identifier> ids = new ArrayList<>();
		List<Integer> left = new ArrayList<>();
		for (WorkProfile.AnimalCount entry : work.animals()) {
			ids.add(entry.animal());
			left.add(entry.count());
		}
		Map<Identifier, Integer> hunted = new LinkedHashMap<>();
		int deposits = 0;
		int items = 0;
		int xp = 0;
		String reason = "time over";
		while (true) {
			int remaining = left.stream().mapToInt(Integer::intValue).sum();
			if (remaining <= 0) {
				reason = "no animal left in the area";
				break;
			}
			if (next > taskTicks) {
				reason = "time over";
				break;
			}
			// Sorteia a espécie pelo tamanho do grupo (a mais numerosa aparece mais).
			int pick = random.nextInt(remaining);
			int index = 0;
			while (pick >= left.get(index)) {
				pick -= left.get(index);
				index++;
			}
			Identifier id = ids.get(index);
			FarCombat.Foe foe = FarCombat.huntFoe(player, id);
			if (foe == null) {
				left.set(index, 0); // espécie de um mod removido, ou nenhuma arma consegue ferir
				continue;
			}
			left.set(index, left.get(index) - 1);
			// Rendimento decrescente (WorkPace): o intervalo até o próximo animal cresce com o cansaço.
			next += (long) (interval * WorkPace.fatigueMultiplier(sessionAtFar + next));
			wearWeapon(player, foe.attacks());
			List<ItemStack> overflow = new ArrayList<>();
			int[] loot = FarCombat.rollLoot(player, id, 1, overflow);
			items += loot[0];
			ExpeditionBag.addXp(player, foe.xp());
			xp += Math.max(0, foe.xp());
			hunted.merge(id, 1, Integer::sum);
			if (!overflow.isEmpty()) {
				// Bolsa cheia (etapa 7c): ida ao Baú de Expedição, que adia a próxima caça; sem ela, para
				// aqui (o que não coube neste animal se perde, como drops no chão longe).
				int before = overflow.stream().mapToInt(ItemStack::getCount).sum();
				long trip = FarDeposit.depositAndInsert(player, record, overflow);
				if (trip == FarDeposit.NOT_DEPOSITED) {
					reason = "bag full";
					break;
				}
				next += trip;
				deposits++;
				// Ajuste 7c.6 (Fase 5): a sobra deste animal entra na bolsa depois do depósito, como no
				// minerar (com quantas idas ao baú forem precisas). Só se perde o que o baú não aceitar.
				items += before - overflow.stream().mapToInt(ItemStack::getCount).sum();
			}
		}
		if (deposits > 0) {
			reason += ", after " + deposits + " trip(s) to the expedition chest";
		}
		if (!hunted.isEmpty()) {
			continueHuntInterval(player, next - taskTicks, interval);
		}
		Summary summary = new Summary(hunted, items, xp, reason);
		IStillHere.LOGGER.info("Far hunt of {}: {} animal(s) {} -> {} item(s) and {} XP in the bag; stopped: {}",
				player.getPlainTextName(), summary.total(), hunted, items, xp, reason);
		return summary;
	}

	/**
	 * Ajuste 6b.4 (Fase 5): o intervalo da caça AO VIVO continua de onde a conta longe parou. Antes, o
	 * JNPC que voltava ao mundo depois de caçar longe podia caçar na hora, porque a ficha ainda tinha o
	 * intervalo de antes da saída.
	 *
	 * <p>Longe, o intervalo é patrol.hunt_interval x far.hunt_interval_multiplier (o freio anti-farm); ao
	 * vivo, só patrol.hunt_interval. Por isso o que se leva adiante é a FRAÇÃO que faltava do intervalo
	 * longe: faltando 1/3 do intervalo longe, falta 1/3 do intervalo ao vivo. Ex.: hunt_interval 2 min,
	 * multiplicador 3 (intervalo longe de 6 min) e faltando 2 min de trabalho → faltam 40 s ao vivo.
	 *
	 * <p>Grava na ficha (hunt_ready_at, relógio do mundo); o JnpcManager lê a ficha DEPOIS do cálculo
	 * longe ao criar o JNPC. No login do jogador a ficha é apagada logo depois, então não faz diferença.
	 *
	 * @param player       quem recebeu a caça (o JNPC ou o jogador; o mesmo UUID da ficha)
	 * @param remaining    ticks de trabalho que faltavam para a próxima caça longe (negativo = nenhum)
	 * @param farInterval  o intervalo longe, em ticks
	 */
	private static void continueHuntInterval(ServerPlayer player, long remaining, long farInterval) {
		MinecraftServer server = player.level().getServer();
		long now = server.overworld().getGameTime();
		double fraction = Math.clamp((double) remaining / farInterval, 0.0, 1.0);
		long liveWait = (long) (fraction * IStillHereConfig.PATROL_HUNT_INTERVAL.get() * 1200.0);
		long readyAt = now + liveWait;
		JnpcSavedData data = JnpcSavedData.get(server);
		data.get(player.getUUID()).ifPresent(current -> data.put(current.withHuntReadyAt(readyAt)));
		IStillHere.LOGGER.info("Far hunt of {}: live hunt interval continues, next hunt in {} s", player.getPlainTextName(), liveWait / 20L);
	}

	/**
	 * Gasta a arma de perto que a caça usaria (a mesma escolha do combate), golpe a golpe, sem passar do
	 * limite gather.min_tool_durability (ao vivo, o JNPC para de usar a arma nesse ponto).
	 *
	 * @param player  o jogador
	 * @param attacks golpes dados
	 */
	private static void wearWeapon(ServerPlayer player, int attacks) {
		int slot = CombatEquipment.bestMeleeSlot(player);
		if (slot == CombatEquipment.NOT_FOUND || attacks <= 0) {
			return;
		}
		ItemStack weapon = player.getInventory().getItem(slot);
		if (weapon.isDamageableItem() && BlockBreaker.hasDurabilityLeft(weapon)) {
			int allowed = weapon.getMaxDamage() - weapon.getDamageValue() - IStillHereConfig.GATHER_MIN_TOOL_DURABILITY.get();
			// Com o desgaste a mais do JNPC (balance.extra_wear); hurtAndBreak aplica o Inquebrável.
			ExtraWear.hurtFar(weapon, attacks, allowed, player.level(), player);
		}
	}

	/**
	 * Ticks para quebrar um bloco com uma ferramenta, pela conta do jogo (Player.getDestroySpeed e
	 * BlockBehaviour.getDestroyProgress da 26.1.2): velocidade da ferramenta, mais a Eficiência (que na
	 * 26.1 é um atributo dado pelo encantamento), dividida pela dureza do bloco e por 30 (ferramenta
	 * certa) ou 100.
	 *
	 * <p>Fica de fora o que depende do momento (efeitos de Pressa e Fadiga, estar na água ou no ar):
	 * longe o JNPC é tratado como de pé no chão, sem efeitos. Entra, sim, o evento de velocidade de
	 * mineração do NeoForge (FarEvents.breakSpeed), onde mods como o Apothic Enchanting (Fervor do
	 * Minerador) mudam a velocidade: a ferramenta vai para a mão principal só durante o evento.
	 *
	 * @param player o jogador (o "ferramenta certa" do NeoForge e o evento de velocidade)
	 * @param level  o mundo
	 * @param pos    uma posição qualquer (a dureza de alguns blocos de mods depende dela)
	 * @param state  o bloco
	 * @param tool   a ferramenta ({@link ItemStack#EMPTY} = a mão)
	 * @return os ticks, ou -1 se o bloco é inquebrável
	 */
	public static double digTicks(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, ItemStack tool) {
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
		// O evento de velocidade de mineração (PlayerEvent.BreakSpeed), como Player.getDestroySpeed faz:
		// o Fervor do Minerador do Apothic Enchanting e outros mods mudam a velocidade aqui.
		speed = FarEvents.breakSpeed(player, state, pos, tool, speed);
		if (speed <= 0.0F) {
			return -1.0; // um mod proibiu quebrar (ou zerou a velocidade): conta como inquebrável
		}
		boolean correct = !state.requiresCorrectToolForDrops() || (!tool.isEmpty() && tool.isCorrectToolForDrops(state));
		float progress = speed / hardness / (correct ? CORRECT_TOOL_DIVISOR : WRONG_TOOL_DIVISOR);
		return Math.ceil(1.0 / progress);
	}
}
