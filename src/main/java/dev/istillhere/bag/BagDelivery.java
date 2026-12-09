/*
 * BagDelivery.java: entrega a bolsa de expedição ao jogador quando ele entra no servidor.
 *
 * REGRAS (decididas na Fase 3):
 *  - os itens da bolsa vão para o inventário do jogador;
 *  - o que não couber vai para o baú de sobra (OverflowChests), perto dele;
 *  - o XP guardado é somado ao XP do jogador;
 *  - a bolsa fica vazia (o attachment é apagado);
 *  - antes da bolsa, os avisos que o JNPC deixou (OwnerNotices: baú cheio, recusado, sem baú...)
 *    aparecem no chat e são apagados, mesmo que a bolsa esteja vazia.
 *
 * POR QUE NO LOGIN E NÃO NA SAÍDA DO JNPC: quando o JNPC sai, o .dat é gravado com a bolsa dentro.
 * O jogador real lê esse mesmo .dat ao entrar, então a bolsa chega até ele sem cópia nenhuma. Só aí
 * ela é "aberta". Assim, mesmo uma saída por fome ou um crash não perde nada.
 *
 * ORDEM E ARMADILHA: inventário e bolsa ficam no mesmo .dat; o baú de sobra fica no chunk. Os dois
 * são gravados juntos na gravação automática do servidor, então não forçamos gravação aqui.
 *
 * CONEXÕES: ligado ao PlayerLoggedInEvent em IStillHere (só age em jogadores reais); usa
 * OwnerNotices, ExpeditionBag e OverflowChests.
 */
package dev.istillhere.bag;

import dev.istillhere.IStillHere;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Entrega da bolsa no login.
 */
public final class BagDelivery {

	/** Cor amarela (formato 0xRRGGBB) dos avisos do JNPC no chat, para não se perderem entre as mensagens. */
	private static final int NOTICE_COLOR = 0xFFFF55;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private BagDelivery() {
	}

	/**
	 * Evento "jogador entrou". Para um jogador real, entrega a bolsa (o JNPC também "entra" no
	 * servidor quando nasce, mas ele guarda a bolsa: é ignorado).
	 *
	 * @param event o evento do NeoForge
	 */
	public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
		if (event.getEntity() instanceof ServerPlayer player && !(player instanceof JnpcPlayer)) {
			showNotices(player);
			deliver(player);
		}
	}

	/**
	 * Mostra no chat os avisos que o JNPC deixou e os apaga.
	 *
	 * @param player o jogador real que entrou
	 */
	public static void showNotices(ServerPlayer player) {
		for (String notice : OwnerNotices.takeAll(player)) {
			player.sendSystemMessage(Component.literal(notice).withStyle(style -> style.withColor(NOTICE_COLOR)));
		}
	}

	/**
	 * Entrega a bolsa do jogador, se houver.
	 *
	 * @param player o jogador real que entrou
	 */
	public static void deliver(ServerPlayer player) {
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
