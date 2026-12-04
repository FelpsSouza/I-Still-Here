/*
 * ARQUIVO: ServerGamePacketListenerImplMixin.java
 * PAPEL NO MOD: quando um JNPC sai do mundo (porque o dono voltou, por /istillhere clear ou no
 * desligamento), não mostra no chat "<nome> saiu do jogo". Para quem está jogando, o dono nunca
 * "saiu" de novo: ele só voltou a controlar o personagem.
 *
 * ServerGamePacketListenerImpl é a classe que trata os pacotes de um jogador durante o jogo; o
 * método removePlayerFromWorld é a rotina de saída, que manda a mensagem e tira o jogador do mundo.
 *
 * POR QUE MIXIN: não há evento da Fabric API para cancelar a mensagem de saída.
 * Ver também PlayerListMixin (mensagem de entrada).
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin na classe {@link ServerGamePacketListenerImpl}.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {

	/**
	 * @Shadow: "este campo já existe na classe original; deixe-me usá-lo daqui". É o jogador dono
	 * desta conexão.
	 */
	@Shadow
	public ServerPlayer player;

	/**
	 * Só deixa a mensagem de saída ir para o chat se quem está saindo NÃO for um JNPC.
	 *
	 * @param playerList a PlayerList (onde a mensagem seria enviada)
	 * @param message    a mensagem "<nome> saiu do jogo"
	 * @param overlay    se iria para a barra de ação
	 * @return {@code true} para mandar, {@code false} para cancelar
	 */
	@WrapWithCondition(method = "removePlayerFromWorld", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private boolean istillhere$hideJnpcLeaveMessage(PlayerList playerList, Component message, boolean overlay) {
		return !(this.player instanceof JnpcPlayer);
	}
}
