/*
 * ARQUIVO: BagDelivery.java
 * PAPEL NO MOD: entrega a bolsa de expedição ao dono quando ele entra no servidor.
 *
 * REGRAS (decididas na Fase 3):
 *  - Os itens da bolsa vão para o inventário do dono.
 *  - O que não couber vai para o baú de sobra (OverflowChests), perto dele.
 *  - O XP guardado é somado ao XP do dono.
 *  - A bolsa fica vazia (o attachment é apagado).
 *  - Os avisos que o JNPC deixou (OwnerNotices, ex.: depósito recusado) aparecem no chat.
 *
 * POR QUE NO LOGIN E NÃO NA SAÍDA DO JNPC: quando o JNPC sai, o .dat é gravado com a bolsa dentro.
 * O jogador real lê esse mesmo .dat ao entrar, então a bolsa chega até ele sem cópia nenhuma. Só aí
 * ela é "aberta". Assim, mesmo uma saída por fome ou um crash não perde nada.
 *
 * ORDEM E ARMADILHA: inventário e bolsa ficam no mesmo .dat; o baú de sobra fica no chunk. Os dois
 * são gravados juntos na gravação automática do servidor, então não forçamos gravação aqui.
 *
 * CONEXÕES: chamado pelo evento JOIN registrado em IStillHere (só para jogadores reais); usa
 * ExpeditionBag, OverflowChests e OwnerNotices.
 */
package dev.istillhere.bag;

import dev.istillhere.IStillHere;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Entrega da bolsa no login.
 */
public final class BagDelivery {

	/** Construtor privado: a classe só tem métodos estáticos. */
	private BagDelivery() {
	}

	/**
	 * Entrega a bolsa do jogador, se houver. Chamado quando um jogador REAL entra no servidor.
	 *
	 * @param player o jogador que entrou
	 */
	public static void onPlayerJoin(ServerPlayer player) {
		// Avisos primeiro: valem mesmo quando a bolsa está vazia (ex.: tudo foi para o baú, mas um
		// depósito anterior tinha sido recusado).
		for (String notice : OwnerNotices.takeAll(player)) {
			player.sendSystemMessage(Component.literal(notice).withStyle(style -> style.withColor(0xFFAA00)));
		}
		ExpeditionBag bag = ExpeditionBag.of(player);
		if (bag.isEmpty()) {
			return;
		}
		// Esvazia a bolsa ANTES de entregar: se algo der errado no meio, o item já está no
		// inventário ou no baú, nunca nos dois lugares.
		ExpeditionBag.set(player, ExpeditionBag.EMPTY);

		List<ItemStack> leftovers = new ArrayList<>();
		for (ItemStack stack : bag.items()) {
			ItemStack copy = stack.copy();
			player.getInventory().add(copy); // diminui "copy" até o que não coube
			if (!copy.isEmpty()) {
				leftovers.add(copy);
			}
		}
		if (bag.xp() > 0) {
			player.giveExperiencePoints(bag.xp());
		}

		player.sendSystemMessage(Component.literal("Bolsa de expedição: " + bag.totalItems() + " itens e "
				+ bag.xp() + " de XP entregues."));
		if (!leftovers.isEmpty()) {
			List<BlockPos> chests = OverflowChests.place(player, leftovers);
			if (chests.isEmpty()) {
				player.sendSystemMessage(Component.literal("O inventário encheu e não havia lugar para um baú: o resto caiu aos seus pés."));
			} else {
				player.sendSystemMessage(Component.literal("O inventário encheu: o resto está num baú perto de você, em "
						+ chests.getFirst().toShortString() + ". Ele some quando ficar vazio."));
			}
		}
		IStillHere.LOGGER.info("Delivered expedition bag to {}: {} items ({} stacks did not fit), {} XP",
				player.getPlainTextName(), bag.totalItems(), leftovers.size(), bag.xp());
	}
}
