/*
 * BackpackNotice.java: o aviso da mochila nunca aberta (Fase 5, etapa 8; pedido do usuário em 2026-12-07).
 *
 * VALE PARA QUALQUER ITEM COM ARMAZENAMENTO (mochila, cinto de ferramentas...): o aviso não diz
 * "mochila", diz o nome do próprio item (variável %s da mensagem), pedido do usuário em 2026-12-07.
 *
 * O PROBLEMA: algumas mochilas de outros mods (ex.: Sophisticated Backpacks) só criam o armazenamento na
 * primeira vez que o jogador as abre. Antes disso, o JNPC não consegue comer nem guardar nada nelas (ver
 * ContainerFood.isUnopenedContainer). Por isso, quando o jogador pega uma mochila assim, recebe no chat
 * um aviso para abri-la pelo menos uma vez.
 *
 * COMO FUNCIONA: uma vez por segundo, para cada jogador real, conta as mochilas nunca abertas do
 * inventário principal. Se a conta SOBE (pegou uma mochila nova, craftou, recebeu de outro jogador), o
 * aviso sai. A primeira contagem depois do login só guarda o número, sem aviso (o jogador "pegou" a
 * mochila antes, numa sessão anterior). Quem abre a mochila faz a conta descer, sem aviso.
 *
 * DESLIGAR O AVISO: a mensagem é "traduzível" (chave {@link #MESSAGE_KEY}). O cliente do mod tem uma opção
 * (Esc > Mods > I Still Here > Config; ver client/IStillHereClient) que esconde do chat as mensagens com
 * essa chave. O servidor sempre manda; quem decide mostrar é o cliente de cada jogador.
 *
 * CONEXÕES: registrado em IStillHere (tick do jogador e saída do jogador).
 */
package dev.istillhere.bag;

import dev.istillhere.ai.ContainerFood;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Avisa o jogador que pegou uma mochila nunca aberta. Só métodos estáticos.
 */
public final class BackpackNotice {

	/**
	 * Chave de tradução do aviso. O texto fica nos arquivos de idioma do mod
	 * (assets/i_still_here/lang/pt_br.json e en_us.json); o cliente usa a chave para esconder o aviso
	 * quando a opção está desligada. Se mudar, mude nos dois lugares.
	 */
	public static final String MESSAGE_KEY = "i_still_here.notice.unopened_backpack";

	/**
	 * Texto usado se o cliente não tiver a tradução (não deveria acontecer: o mod é obrigatório no
	 * cliente). O %s é o nome da mochila.
	 */
	private static final String FALLBACK_TEXT = "Para o JNPC do I Still Here usar o armazenamento de %s, abra-o pelo menos uma vez.";

	/** De quantos em quantos ticks o inventário é olhado (20 ticks = 1 segundo). */
	private static final int CHECK_INTERVAL_TICKS = 20;

	/** Última contagem de mochilas nunca abertas de cada jogador online (UUID -> quantidade). */
	private static final Map<UUID, Integer> LAST_COUNT = new HashMap<>();

	/** Construtor privado: a classe só tem métodos estáticos. */
	private BackpackNotice() {
	}

	/**
	 * Evento "fim do tick de um jogador": uma vez por segundo, conta as mochilas nunca abertas do jogador
	 * real e avisa se a conta subiu. O JNPC (jogador falso) é ignorado.
	 *
	 * @param event evento do NeoForge (roda no cliente e no servidor; só o servidor interessa)
	 */
	public static void onPlayerTick(PlayerTickEvent.Post event) {
		if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof JnpcPlayer
				|| player.tickCount % CHECK_INTERVAL_TICKS != 0) {
			return;
		}
		List<Integer> slots = ContainerFood.unopenedContainerSlots(player);
		Integer last = LAST_COUNT.put(player.getUUID(), slots.size());
		if (last == null || slots.size() <= last) {
			return; // primeira contagem da sessão, ou nenhuma mochila nova
		}
		// Nomeia o item do último espaço da lista (normalmente a que acabou de chegar; com várias, o
		// aviso vale para todas do mesmo jeito).
		Component name = player.getInventory().getItem(slots.get(slots.size() - 1)).getHoverName();
		MutableComponent message = Component.translatableWithFallback(MESSAGE_KEY, FALLBACK_TEXT, name);
		player.sendSystemMessage(message);
	}

	/**
	 * Evento "jogador saiu": esquece a contagem dele (a próxima sessão começa sem aviso).
	 *
	 * @param event evento do NeoForge
	 */
	public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
		LAST_COUNT.remove(event.getEntity().getUUID());
	}
}
