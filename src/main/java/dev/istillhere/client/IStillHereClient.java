/*
 * IStillHereClient.java: a entrada do mod SÓ NO CLIENTE (o jogo do jogador, não o servidor).
 *
 * O NeoForge cria esta classe só quando o mod roda num cliente (dist = Dist.CLIENT); num servidor
 * dedicado ela nem é carregada. Por isso aqui pode haver código que usa classes que só existem no
 * cliente (telas, chat). O núcleo do mod continua em IStillHere, que roda nos dois lados.
 *
 * O QUE FAZ HOJE (pedido do usuário em 2026-12-07, adiantado da Fase 7 em tamanho mínimo):
 *  - registra a config do CLIENTE (IStillHereClientConfig: arquivo config/i_still_here-client.toml);
 *  - liga a tela de config pronta do NeoForge: Esc > Mods > I Still Here > Config;
 *  - esconde do chat o aviso da mochila nunca aberta (BackpackNotice) quando a opção está desligada.
 */
package dev.istillhere.client;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.BackpackNotice;
import dev.istillhere.jnpc.ExpeditionPlaces;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Entrada do mod no cliente. O mesmo id de mod da classe principal; o NeoForge cria as duas no
 * cliente (primeiro a comum, depois esta).
 */
@Mod(value = IStillHere.MOD_ID, dist = Dist.CLIENT)
public final class IStillHereClient {

	/**
	 * Chamado pelo NeoForge uma vez, ao carregar o mod no cliente.
	 *
	 * @param modContainer dados do mod (onde a config e a tela de config são registradas)
	 */
	public IStillHereClient(ModContainer modContainer) {
		modContainer.registerConfig(ModConfig.Type.CLIENT, IStillHereClientConfig.SPEC);
		// "Extension point" é um gancho que o NeoForge oferece ao mod. Este diz qual tela abrir no botão
		// Config da lista de mods; ConfigurationScreen é a tela pronta do NeoForge, que monta os botões a
		// partir das configs registradas (a do cliente sempre; a do servidor só quando dá para editá-la).
		modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
		NeoForge.EVENT_BUS.addListener(IStillHereClient::onSystemChat);
	}

	/**
	 * Evento do cliente "chegou uma mensagem do sistema no chat". Se for o aviso da mochila nunca aberta
	 * ou o de região desbloqueada para expedições, e o jogador desligou esse aviso, cancela o evento: a
	 * mensagem não aparece.
	 *
	 * <p>A mensagem é reconhecida pela chave de tradução (BackpackNotice.MESSAGE_KEY), não pelo texto,
	 * que muda com o idioma do jogo.
	 *
	 * @param event evento do NeoForge
	 */
	private static void onSystemChat(ClientChatReceivedEvent.System event) {
		if (!(event.getMessage().getContents() instanceof TranslatableContents contents)) {
			return;
		}
		boolean hiddenBackpack = !IStillHereClientConfig.SHOW_BACKPACK_NOTICE.get() && contents.getKey().equals(BackpackNotice.MESSAGE_KEY);
		// Aviso de região desbloqueada para expedições (ExpeditionPlaces), com a opção própria.
		boolean hiddenUnlock = !IStillHereClientConfig.SHOW_EXPEDITION_UNLOCK.get()
				&& contents.getKey().equals(ExpeditionPlaces.UNLOCK_MESSAGE_KEY);
		if (hiddenBackpack || hiddenUnlock) {
			event.setCanceled(true);
		}
	}
}
