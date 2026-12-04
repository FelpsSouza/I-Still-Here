/*
 * ARQUIVO: ClientboundPlayerInfoUpdatePacketMixin.java
 * PAPEL NO MOD: esconde os JNPCs da lista de jogadores (a tela do TAB), mas mantém a skin visível.
 *
 * COMO O JOGO FAZ: para desenhar um jogador, o cliente precisa das "informações de jogador" dele
 * (perfil e skin). O servidor manda isso num pacote, ClientboundPlayerInfoUpdatePacket. Cada entrada
 * do pacote tem um campo "listed" (listado): true = aparece no TAB, false = existe, mas não aparece.
 * Na 1.21.11 o jogo sempre manda listed = true. Aqui trocamos para false quando o jogador é um JNPC.
 *
 * POR QUE NÃO SÓ "allowsListing()": na 1.21.11 esse método só afeta a amostra de nomes na lista de
 * servidores, não o TAB (conferido nos fontes do jogo).
 *
 * POR QUE MIXIN: a Fabric API não tem evento para alterar este pacote. Este mixin só mexe em pacotes
 * criados no servidor a partir de jogadores (os dois construtores abaixo), nunca nos lidos pelo cliente.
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
 * Mixin na classe {@link ClientboundPlayerInfoUpdatePacket}.
 */
@Mixin(ClientboundPlayerInfoUpdatePacket.class)
public abstract class ClientboundPlayerInfoUpdatePacketMixin {

	/**
	 * As entradas do pacote (uma por jogador). O campo original é "final" (não pode ser trocado);
	 * @Mutable libera a troca só para este mixin.
	 */
	@Shadow
	@Final
	@Mutable
	private List<ClientboundPlayerInfoUpdatePacket.Entry> entries;

	/**
	 * Roda no fim (RETURN) do construtor que recebe vários jogadores (usado quando alguém entra e
	 * precisa conhecer todos os jogadores, inclusive os JNPCs).
	 *
	 * @param actions as ações do pacote (adicionar jogador, atualizar "listado", etc.)
	 * @param players os jogadores, na mesma ordem das entradas
	 * @param ci      controle da injeção (não usado)
	 */
	@Inject(method = "<init>(Ljava/util/EnumSet;Ljava/util/Collection;)V", at = @At("RETURN"))
	private void istillhere$unlistJnpcs(EnumSet<ClientboundPlayerInfoUpdatePacket.Action> actions,
			Collection<ServerPlayer> players, CallbackInfo ci) {
		this.istillhere$unlist(List.copyOf(players));
	}

	/**
	 * Roda no fim do construtor que recebe um único jogador.
	 *
	 * @param action a ação do pacote
	 * @param player o jogador
	 * @param ci     controle da injeção (não usado)
	 */
	@Inject(method = "<init>(Lnet/minecraft/network/protocol/game/ClientboundPlayerInfoUpdatePacket$Action;Lnet/minecraft/server/level/ServerPlayer;)V",
			at = @At("RETURN"))
	private void istillhere$unlistJnpc(ClientboundPlayerInfoUpdatePacket.Action action, ServerPlayer player, CallbackInfo ci) {
		this.istillhere$unlist(List.of(player));
	}

	/**
	 * Troca "listed" para false nas entradas que são de JNPCs. O jogo monta as entradas na mesma
	 * ordem da lista de jogadores, então a posição i da lista corresponde à entrada i.
	 *
	 * @param players os jogadores usados para montar o pacote
	 */
	private void istillhere$unlist(List<ServerPlayer> players) {
		if (players.size() != this.entries.size() || players.stream().noneMatch(p -> p instanceof JnpcPlayer)) {
			return; // Nenhum JNPC (caso comum): não mexe em nada.
		}
		List<ClientboundPlayerInfoUpdatePacket.Entry> updated = new ArrayList<>(this.entries.size());
		for (int i = 0; i < this.entries.size(); i++) {
			ClientboundPlayerInfoUpdatePacket.Entry entry = this.entries.get(i);
			if (players.get(i) instanceof JnpcPlayer) {
				// Mesma entrada, só com listed = false (3º campo).
				entry = new ClientboundPlayerInfoUpdatePacket.Entry(entry.profileId(), entry.profile(), false,
						entry.latency(), entry.gameMode(), entry.displayName(), entry.showHat(), entry.listOrder(),
						entry.chatSession());
			}
			updated.add(entry);
		}
		this.entries = List.copyOf(updated);
	}
}
