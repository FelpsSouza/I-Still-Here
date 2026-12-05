/*
 * ClientboundPlayerInfoUpdatePacketMixin.java: esconde os JNPCs da lista do TAB, mantendo a skin.
 *
 * O pacote ClientboundPlayerInfoUpdatePacket diz aos clientes quem são os jogadores (nome, skin,
 * modo de jogo, ping) e se cada um aparece no TAB (campo "listed"). O cliente PRECISA receber o
 * jogador nesse pacote para desenhar a skin dele; o que o mod muda é só o "listed".
 *
 * Por que mixin: na 26.1.2 o jogo sempre manda "listed = true" (conferido em
 * ClientboundPlayerInfoUpdatePacket.Entry); o evento TabListNameFormat do NeoForge só troca o nome
 * exibido, não esconde ninguém. (Explicação de mixin em PlayerListMixin.)
 */
package dev.istillhere.mixin;

import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin no pacote de informações de jogadores: entradas de JNPC saem com {@code listed = false}.
 *
 * <p>O pacote é montado pelos dois construtores abaixo (um para vários jogadores, um para um só).
 * O mixin roda no fim de cada construtor ({@code @At("RETURN")}) e troca as entradas dos JNPCs.
 */
@Mixin(ClientboundPlayerInfoUpdatePacket.class)
public abstract class ClientboundPlayerInfoUpdatePacketMixin {

	/**
	 * A lista de entradas do pacote. {@code @Final @Mutable}: o campo é final no jogo; o mixin
	 * permite trocá-lo, só dentro do construtor.
	 */
	@Shadow
	@Final
	@Mutable
	private List<ClientboundPlayerInfoUpdatePacket.Entry> entries;

	/**
	 * Fim do construtor de vários jogadores.
	 *
	 * @param actions o que o pacote atualiza (adicionar, listar, ping...)
	 * @param players os jogadores, na mesma ordem das entradas
	 * @param ci      controle do mixin (não usado)
	 */
	@Inject(method = "<init>(Ljava/util/EnumSet;Ljava/util/Collection;)V", at = @At("RETURN"))
	private void istillhere$unlistJnpcs(EnumSet<ClientboundPlayerInfoUpdatePacket.Action> actions,
			Collection<ServerPlayer> players, CallbackInfo ci) {
		this.istillhere$unlist(List.copyOf(players));
	}

	/**
	 * Fim do construtor de um jogador só.
	 *
	 * @param action o que o pacote atualiza
	 * @param player o jogador
	 * @param ci     controle do mixin (não usado)
	 */
	@Inject(method = "<init>(Lnet/minecraft/network/protocol/game/ClientboundPlayerInfoUpdatePacket$Action;Lnet/minecraft/server/level/ServerPlayer;)V",
			at = @At("RETURN"))
	private void istillhere$unlistJnpc(ClientboundPlayerInfoUpdatePacket.Action action, ServerPlayer player, CallbackInfo ci) {
		this.istillhere$unlist(List.of(player));
	}

	/**
	 * Troca, nas entradas dos JNPCs, {@code listed} para {@code false}. As outras entradas ficam iguais.
	 *
	 * <p>Armadilha: a correspondência jogador ↔ entrada é pela posição na lista. Se os tamanhos não
	 * baterem (outro mod mudou o pacote), o método não mexe em nada, por segurança.
	 *
	 * @param players jogadores do pacote, na ordem das entradas
	 */
	private void istillhere$unlist(List<ServerPlayer> players) {
		if (players.size() != this.entries.size() || players.stream().noneMatch(p -> p instanceof JnpcPlayer)) {
			return; // Nenhum JNPC (caso comum): não mexe em nada.
		}
		List<ClientboundPlayerInfoUpdatePacket.Entry> updated = new ArrayList<>(this.entries.size());
		for (int i = 0; i < this.entries.size(); i++) {
			ClientboundPlayerInfoUpdatePacket.Entry entry = this.entries.get(i);
			if (players.get(i) instanceof JnpcPlayer) {
				entry = new ClientboundPlayerInfoUpdatePacket.Entry(entry.profileId(), entry.profile(), false,
						entry.latency(), entry.gameMode(), entry.displayName(), entry.showHat(), entry.listOrder(),
						entry.chatSession());
			}
			updated.add(entry);
		}
		this.entries = List.copyOf(updated);
	}
}
