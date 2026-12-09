/*
 * CombatEquipment.java: escolhe e coloca na mão o equipamento de combate do JNPC (melhor arma corpo a
 * corpo, arco ou besta, escudo).
 *
 * Regras (DESIGN.md, "Seguir: defesa do alvo", linha "Armas e escudo"): na Fase 2, melhor arma corpo a
 * corpo e escudo; arco ou besta só contra creepers.
 *
 * ORIENTADO A DADOS: nenhuma arma é reconhecida pelo nome. A "melhor" arma é calculada pelos
 * atributos que o próprio item declara (dano e velocidade de ataque), do mesmo jeito que a dica do
 * item mostra no jogo. Espadas, machados e armas de outros mods entram sem configuração.
 *
 * CONEXÕES: usado por JnpcCombat. Mexe só no inventário do próprio JNPC (o do jogador): nunca cria nem
 * apaga itens, só troca de lugar (o jogador volta com o mesmo conteúdo, talvez em outra posição).
 */
package dev.istillhere.ai;

import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.IStillHere;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * Ajudantes de equipamento de combate. Só métodos estáticos.
 */
public final class CombatEquipment {

	/** Número de espaços do inventário principal (barra de atalho + mochila), sem armadura e mão secundária. */
	private static final int MAIN_INVENTORY_SIZE = Inventory.INVENTORY_SIZE;

	/** Valor de "não achou" nas buscas por posição do inventário. */
	public static final int NOT_FOUND = -1;

	/**
	 * Tag de encantamentos (data/i_still_here/tags/enchantment/jnpc_avoided_weapon_enchantments.json):
	 * uma arma com um deles só é usada pelo JNPC quando ele está SEGUINDO um jogador (Fase 5, decisão do
	 * usuário de 2026-12-07). Começa com o Conhecimento das Eras do Apothic Enchanting, que troca os
	 * drops do mob por bolinhas de XP: na patrulha, na caça e longe, isso tiraria os itens da bolsa (e,
	 * longe, criaria as bolinhas onde o dono está). No seguir, o jogador está junto e pega o XP.
	 * O host pode acrescentar outros encantamentos por datapack.
	 */
	public static final TagKey<Enchantment> AVOIDED_WEAPON_ENCHANTMENTS = TagKey.create(Registries.ENCHANTMENT,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_avoided_weapon_enchantments"));

	/** Classe só de métodos estáticos: ninguém cria um objeto dela. */
	private CombatEquipment() {
	}

	/**
	 * Diz se um item pode ser usado sem risco de quebrar: arma com gather.min_tool_durability (10)
	 * ou menos de durabilidade restante não é usada, para o JNPC não quebrar a espada do jogador. É a
	 * mesma regra (e a mesma chave da config) das ferramentas, em BlockBreaker.
	 *
	 * @param stack o item
	 * @return {@code true} se não tem durabilidade ou ainda tem mais que o mínimo
	 */
	private static boolean hasDurabilityLeft(ItemStack stack) {
		return BlockBreaker.hasDurabilityLeft(stack);
	}

	/**
	 * "Nota" de um item como arma corpo a corpo: dano por golpe vezes golpes por segundo (o dano por
	 * segundo, já que o JNPC só bate com a barra de ataque cheia).
	 *
	 * <p>ATRIBUTOS: números de uma entidade (vida máxima, dano, velocidade de ataque...). Um item pode
	 * trazer "modificadores" que somam ou multiplicam esses números enquanto está na mão. O método
	 * {@code compute} aplica os modificadores do item ao valor base do jogador.
	 *
	 * @param jnpc  o JNPC (dá os valores base de dano e velocidade)
	 * @param stack o item
	 * @return a nota (maior = melhor)
	 */
	private static double meleeScore(ServerPlayer jnpc, ItemStack stack) {
		ItemAttributeModifiers modifiers = stack.getAttributeModifiers();
		double damage = modifiers.compute(Attributes.ATTACK_DAMAGE, jnpc.getAttributeBaseValue(Attributes.ATTACK_DAMAGE), EquipmentSlot.MAINHAND);
		double speed = modifiers.compute(Attributes.ATTACK_SPEED, jnpc.getAttributeBaseValue(Attributes.ATTACK_SPEED), EquipmentSlot.MAINHAND);
		return damage * speed;
	}

	/**
	 * Procura a melhor arma corpo a corpo do inventário principal.
	 *
	 * <p>Recebe um ServerPlayer (e não só o JnpcPlayer) porque o combate esperado da Fase 4 (FarCombat)
	 * também roda sobre o jogador real, no login, com o mesmo inventário.
	 *
	 * <p>Armas com encantamento da tag {@link #AVOIDED_WEAPON_ENCHANTMENTS} ficam de fora, a não ser
	 * que o JNPC esteja seguindo um jogador (longe, nunca está: o cálculo roda sobre o jogador real).
	 *
	 * @param jnpc o JNPC (ou o jogador, no cálculo do tempo longe)
	 * @return a posição no inventário, ou {@link #NOT_FOUND} se nada é melhor que a mão vazia
	 */
	public static int bestMeleeSlot(ServerPlayer jnpc) {
		Inventory inventory = jnpc.getInventory();
		double best = meleeScore(jnpc, ItemStack.EMPTY); // a mão vazia é a referência
		int bestSlot = NOT_FOUND;
		boolean following = isFollowing(jnpc);
		for (int slot = 0; slot < MAIN_INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || !hasDurabilityLeft(stack) || (!following && isAvoided(stack))) {
				continue;
			}
			double score = meleeScore(jnpc, stack);
			if (score > best) {
				best = score;
				bestSlot = slot;
			}
		}
		// Empate com o item que já está na mão: fica com ele (evita trocar de item à toa).
		int selected = inventory.getSelectedSlot();
		if (bestSlot != NOT_FOUND && bestSlot != selected && hasDurabilityLeft(inventory.getItem(selected))
				&& (following || !isAvoided(inventory.getItem(selected)))
				&& meleeScore(jnpc, inventory.getItem(selected)) >= best) {
			return selected;
		}
		return bestSlot;
	}

	/**
	 * Diz se o JNPC está seguindo um jogador agora (o único caso em que as armas da tag
	 * {@link #AVOIDED_WEAPON_ENCHANTMENTS} valem). O jogador real (cálculo longe, no login) nunca está.
	 *
	 * @param jnpc o JNPC (ou o jogador)
	 * @return {@code true} se o comportamento atual é o seguir
	 */
	private static boolean isFollowing(ServerPlayer jnpc) {
		return jnpc instanceof JnpcPlayer fake && fake.brain() != null && fake.brain().behavior() instanceof FollowBehavior;
	}

	/**
	 * Diz se a arma tem um encantamento da tag {@link #AVOIDED_WEAPON_ENCHANTMENTS}.
	 *
	 * @param stack a arma
	 * @return {@code true} se o JNPC deve evitá-la fora do seguir
	 */
	public static boolean isAvoided(ItemStack stack) {
		return EnchantmentHelper.hasTag(stack, AVOIDED_WEAPON_ENCHANTMENTS);
	}

	/**
	 * Procura um arco ou uma besta que possa atirar agora (com munição, ou besta já carregada).
	 * BowItem e CrossbowItem são as classes do jogo; arcos e bestas de outros mods costumam
	 * estendê-las e entram aqui também.
	 *
	 * @param jnpc o JNPC
	 * @return a posição no inventário, ou {@link #NOT_FOUND}
	 */
	public static int rangedSlot(ServerPlayer jnpc) {
		Inventory inventory = jnpc.getInventory();
		for (int slot = 0; slot < MAIN_INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!isRangedWeapon(stack) || !hasDurabilityLeft(stack)) {
				continue;
			}
			// getProjectile: a flecha que o jogo usaria com esta arma (vazio = sem munição).
			if (!jnpc.getProjectile(stack).isEmpty() || CrossbowItem.isCharged(stack)) {
				return slot;
			}
		}
		return NOT_FOUND;
	}

	/**
	 * Diz se o item é arco ou besta.
	 *
	 * @param stack o item
	 * @return {@code true} para arco ou besta
	 */
	public static boolean isRangedWeapon(ItemStack stack) {
		return stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem;
	}

	/**
	 * Diz se o JNPC tem um escudo na mão secundária. "Escudo" é qualquer item com o componente de
	 * dados BLOCKS_ATTACKS (o jeito da 26.1.2 de dizer "este item bloqueia golpes"), inclusive
	 * escudos de outros mods. O mod não tira itens de outros lugares para pôr na mão secundária.
	 *
	 * @param jnpc o JNPC
	 * @return {@code true} se há escudo na mão secundária
	 */
	public static boolean hasShield(JnpcPlayer jnpc) {
		ItemStack offhand = jnpc.getOffhandItem();
		return offhand.has(DataComponents.BLOCKS_ATTACKS) && hasDurabilityLeft(offhand);
	}

	/**
	 * Tira da mão uma arma que o JNPC deve evitar ({@link #AVOIDED_WEAPON_ENCHANTMENTS}) quando não há
	 * arma melhor para pôr no lugar (sem isso, o JNPC "de mão vazia" bateria com a arma que estava na
	 * mão). Escolhe outra posição da barra de atalho: de preferência vazia, senão a primeira com um item
	 * que não seja evitado. Nada muda se ele está seguindo um jogador.
	 *
	 * @param jnpc o JNPC
	 */
	public static void putAwayAvoided(JnpcPlayer jnpc) {
		Inventory inventory = jnpc.getInventory();
		if (isFollowing(jnpc) || !isAvoided(inventory.getSelectedItem())) {
			return;
		}
		int fallback = NOT_FOUND;
		for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				inventory.setSelectedSlot(slot);
				return;
			}
			if (fallback == NOT_FOUND && !isAvoided(stack)) {
				fallback = slot;
			}
		}
		if (fallback != NOT_FOUND) {
			inventory.setSelectedSlot(fallback);
		}
	}

	/**
	 * Coloca na mão principal o item de uma posição do inventário.
	 *
	 * <p>Na barra de atalho: só muda a posição selecionada (como apertar 1 a 9). Na mochila: usa o
	 * mesmo método do jogo para o "pegar bloco" do modo criativo ({@code pickSlot}), que TROCA o item
	 * com um espaço da barra de atalho. Nada é criado nem perdido.
	 *
	 * @param jnpc o JNPC
	 * @param slot a posição (0 a 35)
	 */
	public static void equip(JnpcPlayer jnpc, int slot) {
		Inventory inventory = jnpc.getInventory();
		if (slot == inventory.getSelectedSlot()) {
			return;
		}
		if (Inventory.isHotbarSlot(slot)) {
			inventory.setSelectedSlot(slot);
		} else {
			inventory.pickSlot(slot);
		}
	}
}
