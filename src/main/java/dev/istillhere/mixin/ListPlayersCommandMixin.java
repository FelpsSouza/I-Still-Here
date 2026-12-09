/*
 * ListPlayersCommandMixin.java: o JNPC não aparece no /list do jogo (Fase 5, etapa 6).
 *
 * O /list (e o /list uuids) mostra "Há N de no máximo M jogadores online: nomes". O jogo monta a mensagem
 * no método format da classe ListPlayersCommand, a partir de PlayerList.getPlayers(), que inclui os
 * JNPCs (eles são jogadores falsos). Como o JNPC já não aparece no TAB, também não deve aparecer aqui:
 * para quem olha, o jogador está offline. O operador vê os JNPCs com /istillhere list.
 *
 * POR QUE MIXIN: não há evento do NeoForge para mudar a resposta de um comando do jogo. Trocar o comando
 * inteiro (registrar outro /list) quebraria mods que também mexem nele; aqui só a lista lida é trocada.
 *
 * CONEXÕES: listado em i_still_here.mixins.json; usa JnpcPresence.withoutJnpcs.
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.istillhere.jnpc.JnpcPresence;
import java.util.List;
import net.minecraft.server.commands.ListPlayersCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin no {@link ListPlayersCommand}: a lista e a contagem do /list ficam sem os JNPCs.
 */
@Mixin(ListPlayersCommand.class)
public abstract class ListPlayersCommandMixin {

	/**
	 * Em {@code format}, troca o resultado de {@code playerList.getPlayers()} por uma cópia sem os JNPCs.
	 * O número de jogadores, os nomes e o valor devolvido pelo comando (usado por blocos de comando) saem
	 * todos dessa lista.
	 *
	 * @param playerList a lista de jogadores do servidor
	 * @param original   a chamada original ({@code playerList.getPlayers()})
	 * @return os jogadores reais
	 */
	@WrapOperation(method = "format", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;getPlayers()Ljava/util/List;"))
	private static List<ServerPlayer> istillhere$hideJnpcsFromList(PlayerList playerList, Operation<List<ServerPlayer>> original) {
		return JnpcPresence.withoutJnpcs(original.call(playerList));
	}
}
