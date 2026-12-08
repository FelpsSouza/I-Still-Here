/*
 * FarEvents.java: dispara, no cálculo do tempo longe, os mesmos eventos do NeoForge que o jogo
 * dispararia se o JNPC quebrasse o bloco ou derrotasse o monstro de verdade (Fase 5, decisão do
 * usuário de 2026-12-07 sobre o Apothic Enchanting: "aplicar efeitos para todos os casos").
 *
 * POR QUE: longe, nada acontece no mundo (FarWork e FarCombat sorteiam as loot tables direto). Só que
 * vários encantamentos de mods não estão nas loot tables: eles agem nos EVENTOS que o jogo dispara ao
 * quebrar um bloco ou matar um mob. Exemplos do Apothic Enchanting (lidos com javap, 2026-12-07):
 *  - Fervor do Minerador (miners_fervor): muda a velocidade de mineração no PlayerEvent.BreakSpeed,
 *    lendo a ferramenta da MÃO PRINCIPAL;
 *  - Dádiva da Terra (earths_boon): acrescenta gemas/minérios aos drops no BlockDropsEvent, lendo a
 *    ferramenta do próprio evento;
 *  - Catador (scavenger): no LivingDropsEvent, sorteia a loot table do mob mais uma vez, lendo a arma
 *    da MÃO PRINCIPAL (getWeaponItem);
 *  - gemas do Apotheosis que caem de monstros mortos por jogadores (também no LivingDropsEvent).
 * Disparando os eventos aqui, esses efeitos valem longe também, sem o I Still Here conhecer cada mod.
 *
 * EVENTO (lembrete): um aviso publicado no "event bus" do NeoForge; cada mod inscrito recebe o
 * objeto do evento e pode ler ou mudar o que está nele (a lista de drops, a velocidade...).
 *
 * MÃO PRINCIPAL: longe, quem "trabalha" é o próprio jogador real (no login; ver FarClock), que pode
 * estar segurando qualquer coisa. Como os mods leem a mão principal, a ferramenta ou a arma é posta
 * na mão SÓ durante o evento (troca de lugar com o item da mão) e volta ao lugar no fim, no mesmo
 * tick (bloco finally: volta mesmo se um mod der erro). Nada é criado nem some: é uma troca de
 * posições dentro do inventário.
 *
 * ARMADILHAS:
 *  - Os ItemEntity dos drops são criados mas NUNCA entram no mundo: depois do evento, os itens que
 *    sobraram na lista vão para a bolsa (quem chamou decide) e as entidades são descartadas.
 *  - Os tratadores do próprio I Still Here (ExpeditionBag.onBlockDrops e onLivingDrops) só agem
 *    quando quem quebrou ou matou é um JnpcPlayer. Longe, é o jogador real: eles não pegam nada aqui,
 *    e não há como o mesmo item entrar duas vezes na bolsa.
 *  - Mods que mandam os drops direto para o inventário do jogador (coleta automática) vão fazer isso
 *    longe também: os itens vão para o inventário, não para a bolsa (aviso no README).
 *  - Efeitos que criam coisas no mundo (ex.: o Conhecimento das Eras, que troca os drops por bolinhas
 *    de XP no lugar do jogador) apareceriam onde o jogador está. Por isso o JNPC evita a espada com
 *    esse encantamento fora do seguir (tag jnpc_avoided_weapon_enchantments; ver CombatEquipment).
 *
 * CONEXÕES: usado por FarWork (blocos longe e o tempo de quebra, digTicks), FarCombat (drops dos
 * monstros e animais derrotados longe, tiros extras da besta) e FarCatchUp (por digTicks).
 * TODO(revisão): conferir a cada atualização do Apothic Enchanting se os efeitos continuam nos
 * mesmos eventos (lista em ANALISE_APOTHIC_ENCHANTING.md).
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ConditionalEffect;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.effects.EnchantmentValueEffect;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import org.apache.commons.lang3.mutable.MutableFloat;

/**
 * Os eventos do NeoForge disparados no cálculo do tempo longe. Só métodos estáticos.
 */
public final class FarEvents {
	/**
	 * Por quantos ticks o mob "lembra" que foi machucado pelo jogador (o mesmo número que o jogo usa
	 * em LivingEntity ao levar dano de um jogador). Sem isso, drops "só se morto por jogador" e o
	 * sorteio extra do Catador não contariam.
	 */
	private static final int PLAYER_HURT_MEMORY_TICKS = 100;

	/**
	 * O tipo de efeito de encantamento do Crescendo (Apothic Enchanting): quantos tiros extras uma
	 * carga da besta dá. Lido pelo ID, sem depender do mod: sem ele instalado, o registro não tem esse
	 * ID e o número de tiros extras é zero.
	 */
	private static final Identifier CRESCENDO_EFFECT = Identifier.fromNamespaceAndPath("apothic_enchanting", "crescendo");

	private FarEvents() {
	}

	/**
	 * Roda uma ação com um item do inventário na mão principal e põe tudo de volta no fim.
	 *
	 * <p>Como funciona: acha o item no inventário pela IDENTIDADE (o mesmo objeto, não um igual) e
	 * troca de lugar com o que está na mão. Item vazio = mão vazia (o item da mão sai para um lado
	 * enquanto a ação roda). Item que não está no inventário (ex.: já gasto): a ação roda sem troca.
	 *
	 * @param player o jogador (o JNPC ou o dono, no login)
	 * @param item   o item que deve estar na mão
	 * @param action a ação
	 * @param <T>    o tipo do resultado
	 * @return o resultado da ação
	 */
	public static <T> T withMainHand(ServerPlayer player, ItemStack item, Supplier<T> action) {
		Inventory inventory = player.getInventory();
		int selected = inventory.getSelectedSlot();
		ItemStack inHand = inventory.getItem(selected);
		if (inHand == item) {
			return action.get(); // já está na mão
		}
		int slot = -1;
		if (!item.isEmpty()) {
			for (int i = 0; i < inventory.getContainerSize(); i++) {
				if (inventory.getItem(i) == item) {
					slot = i;
					break;
				}
			}
			if (slot < 0) {
				return action.get(); // não está no inventário: nada a trocar
			}
		}
		// A troca: o item vai para a mão; o da mão vai para o lugar dele (ou fica guardado aqui, com
		// a mão vazia). Sempre desfeita no finally, mesmo com erro de um mod no meio.
		inventory.setItem(selected, item);
		if (slot >= 0) {
			inventory.setItem(slot, inHand);
		}
		try {
			return action.get();
		} finally {
			// Os objetos não mudam de identidade durante o evento; se um mod mexeu no inventário, a
			// devolução usa o que está em cada posição agora, para não apagar nada.
			ItemStack nowInHand = inventory.getItem(selected);
			if (slot >= 0) {
				ItemStack nowInSlot = inventory.getItem(slot);
				inventory.setItem(slot, nowInHand);
				inventory.setItem(selected, nowInSlot);
			} else if (nowInHand.isEmpty()) {
				inventory.setItem(selected, inHand);
			} else if (!inventory.add(inHand)) {
				// Um mod pôs algo na mão vazia e o inventário encheu: o item original cai aos pés
				// do jogador, nunca some.
				player.drop(inHand, false);
			}
		}
	}

	/**
	 * A velocidade de mineração depois do evento PlayerEvent.BreakSpeed (onde o Fervor do Minerador
	 * e outros mods mudam a velocidade), com a ferramenta na mão principal.
	 *
	 * @param player   quem quebra
	 * @param state    o bloco
	 * @param pos      a posição (de mentira, longe: a do jogador)
	 * @param tool     a ferramenta
	 * @param original a velocidade calculada sem o evento
	 * @return a nova velocidade, ou um número negativo se algum mod proibiu quebrar o bloco
	 */
	public static float breakSpeed(ServerPlayer player, BlockState state, BlockPos pos, ItemStack tool, float original) {
		return withMainHand(player, tool, () -> EventHooks.getBreakSpeed(player, state, original, pos));
	}

	/**
	 * O resultado de um bloco "quebrado" longe, depois do BlockDropsEvent.
	 *
	 * @param items os itens que sobraram na lista do evento (os mods podem ter tirado ou posto itens)
	 * @param xp    o XP do bloco depois do evento (0 se o evento foi cancelado)
	 */
	public record BlockResult(List<ItemStack> items, int xp) {
	}

	/**
	 * Dispara o BlockDropsEvent para um bloco "quebrado" longe, como CommonHooks.handleBlockDrops faz ao
	 * quebrar de verdade, mas sem pôr nada no mundo.
	 *
	 * @param player quem quebrou
	 * @param level  a dimensão
	 * @param pos    a posição (de mentira: a do jogador)
	 * @param state  o bloco
	 * @param drops  os drops da loot table (Block.getDrops)
	 * @param tool   a ferramenta
	 * @return os itens e o XP; vazio se algum mod cancelou o evento (o jogo também não solta nada)
	 */
	public static BlockResult blockDrops(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, List<ItemStack> drops,
			ItemStack tool) {
		List<ItemEntity> entities = new ArrayList<>();
		for (ItemStack drop : drops) {
			// A entidade só carrega o item durante o evento; nunca é adicionada ao mundo.
			entities.add(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, drop));
		}
		// O construtor do evento já calcula o XP do bloco (com os encantamentos), como o jogo.
		BlockDropsEvent event = new BlockDropsEvent(level, pos, state, null, entities, player, tool);
		withMainHand(player, tool, () -> NeoForge.EVENT_BUS.post(event));
		if (event.isCanceled()) {
			return new BlockResult(List.of(), 0);
		}
		return new BlockResult(itemsOf(event.getDrops()), Math.max(0, event.getDroppedExperience()));
	}

	/**
	 * Dispara o LivingDropsEvent para um mob derrotado longe, como LivingEntity.dropAllDeathLoot faz,
	 * mas sem pôr nada no mundo. O mob é a cópia que nunca entra no mundo (FarCombat.createMob).
	 *
	 * <p>Chame de dentro de {@link #withMainHand} com a arma, para os mods (Catador) lerem a arma certa.
	 *
	 * @param player quem derrotou
	 * @param mob    a cópia do mob
	 * @param source a causa da morte (ataque do jogador)
	 * @param drops  os drops sorteados da loot table
	 * @return os itens que sobraram na lista; vazio se algum mod cancelou o evento
	 */
	public static List<ItemStack> livingDrops(ServerPlayer player, LivingEntity mob, DamageSource source, List<ItemStack> drops) {
		mob.setLastHurtByPlayer(player, PLAYER_HURT_MEMORY_TICKS);
		List<ItemEntity> entities = new ArrayList<>();
		for (ItemStack drop : drops) {
			entities.add(new ItemEntity(mob.level(), mob.getX(), mob.getY(), mob.getZ(), drop));
		}
		if (CommonHooks.onLivingDrops(mob, source, entities, true)) {
			return List.of(); // cancelado: o jogo também não soltaria nada
		}
		return itemsOf(entities);
	}

	/**
	 * Os itens de uma lista de entidades de item (as pilhas vazias ficam de fora).
	 *
	 * @param entities as entidades
	 * @return os itens
	 */
	private static List<ItemStack> itemsOf(java.util.Collection<ItemEntity> entities) {
		List<ItemStack> items = new ArrayList<>();
		for (ItemEntity entity : entities) {
			if (!entity.getItem().isEmpty()) {
				items.add(entity.getItem());
			}
		}
		return items;
	}

	/**
	 * Quantos tiros extras uma carga da besta dá com o Crescendo (Apothic Enchanting), pela mesma conta
	 * do mod (CrescendoHooks.prepareCrescendoShots: começa em 0 e cada encantamento com o efeito soma).
	 *
	 * @param level  a dimensão
	 * @param weapon a besta
	 * @return os tiros extras (0 sem o mod ou sem o encantamento)
	 */
	@SuppressWarnings("unchecked")
	public static int crescendoShots(ServerLevel level, ItemStack weapon) {
		DataComponentType<?> type = BuiltInRegistries.ENCHANTMENT_EFFECT_COMPONENT_TYPE.getValue(CRESCENDO_EFFECT);
		if (type == null) {
			return 0;
		}
		DataComponentType<List<ConditionalEffect<EnchantmentValueEffect>>> effect =
				(DataComponentType<List<ConditionalEffect<EnchantmentValueEffect>>>) type;
		MutableFloat shots = new MutableFloat();
		try {
			EnchantmentHelper.runIterationOnItem(weapon, (Holder<Enchantment> enchantment, int enchantLevel) ->
					enchantment.value().modifyItemFilteredCount(effect, level, enchantLevel, weapon, shots));
		} catch (RuntimeException e) {
			// Tipo de efeito diferente do esperado (o mod mudou): sem tiros extras.
			IStillHere.LOGGER.warn("Could not read Crescendo shots: {}", e.toString());
			return 0;
		}
		return Math.max(0, shots.intValue());
	}
}
