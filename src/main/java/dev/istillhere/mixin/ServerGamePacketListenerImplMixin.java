/*
 * ServerGamePacketListenerImplMixin.java: esconde a mensagem "saiu do jogo" quando quem sai é um JNPC.
 *
 * ServerGamePacketListenerImpl é a classe do jogo que cuida da conexão de um jogador já dentro do
 * mundo. Quando a conexão cai, o método removePlayerFromWorld anuncia a saída no chat e tira o
 * jogador do mundo. Não há evento do NeoForge para impedir o anúncio, por isso o mixin
 * (ver a explicação de mixin em PlayerListMixin).
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin no {@link ServerGamePacketListenerImpl}: JNPCs saem sem aviso no chat (regra do DESIGN.md).
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {

	/** {@code @Shadow}: dá acesso ao campo {@code player} da classe original (o jogador desta conexão). */
	@Shadow
	public ServerPlayer player;

	/**
	 * Pula o anúncio "saiu do jogo" quando o jogador desta conexão é um JNPC.
	 * O resto da saída (gravar o .dat, tirar do mundo) continua normal.
	 *
	 * @param playerList a lista de jogadores
	 * @param message    a mensagem de saída
	 * @param overlay    se iria para a barra de ação
	 * @return {@code true} = manda a mensagem; {@code false} = não manda
	 */
	@WrapWithCondition(method = "removePlayerFromWorld", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private boolean istillhere$hideJnpcLeaveMessage(PlayerList playerList, Component message, boolean overlay) {
		return !(this.player instanceof JnpcPlayer);
	}
}
