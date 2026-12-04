/*
 * ARQUIVO: PlayerListMixin.java
 * PAPEL NO MOD: dois ajustes na PlayerList (a classe do jogo que guarda a lista de jogadores online):
 *   1. Os JNPCs não ocupam vagas no limite de jogadores (max-players do server.properties).
 *   2. Quando um JNPC aparece, não sai no chat "<nome> entrou no jogo".
 *
 * MIXIN (relembrando): código "enxertado" dentro de um método do Minecraft. Usamos os injetores da
 * biblioteca MixinExtras (já vem junto com o Fabric Loader), que são os mais seguros porque
 * combinam bem com outros mods mexendo no mesmo lugar:
 *   - @WrapOperation: "embrulha" uma chamada do método original; podemos mudar o resultado dela.
 *   - @WrapWithCondition: só deixa uma chamada acontecer se a nossa condição devolver true.
 *
 * POR QUE MIXIN (e não evento): a Fabric API não tem evento para "contar jogadores no limite" nem
 * para "cancelar a mensagem de entrada".
 *
 * POR QUE O AJUSTE 1 É OBRIGATÓRIO: o jogo checa "servidor cheio?" ANTES de expulsar a cópia
 * antiga de um jogador. Se o servidor enchesse de JNPCs, o dono não conseguiria entrar para
 * recuperar o próprio personagem.
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin na classe {@link PlayerList}.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {

	/**
	 * Dentro de {@code canPlayerLogin}, o jogo faz {@code this.players.size() >= maxPlayers}.
	 * Aqui trocamos o {@code size()} por "tamanho menos a quantidade de JNPCs".
	 *
	 * @param players  a lista de jogadores online (inclui JNPCs)
	 * @param original a chamada original de size(), que ainda podemos executar
	 * @return quantos jogadores REAIS estão online
	 */
	@WrapOperation(method = "canPlayerLogin", at = @At(value = "INVOKE", target = "Ljava/util/List;size()I"))
	private int istillhere$ignoreJnpcsInPlayerLimit(List<?> players, Operation<Integer> original) {
		return original.call(players) - JnpcManager.countJnpcs(players);
	}

	/**
	 * Dentro de {@code placeNewPlayer}, o jogo anuncia no chat que o jogador entrou. Se quem está
	 * entrando é um JNPC, a mensagem é cancelada (o chat já mostrou "<nome> saiu do jogo" quando o
	 * jogador real saiu, e logo em seguida "entrou" confundiria todo mundo).
	 *
	 * @param playerList a PlayerList (o objeto onde o método é chamado)
	 * @param message    a mensagem que seria enviada
	 * @param overlay    se a mensagem iria para a barra de ação em vez do chat
	 * @param player     o jogador que está entrando (parâmetro do próprio placeNewPlayer, capturado com @Local)
	 * @return {@code true} para mandar a mensagem, {@code false} para cancelar
	 */
	@WrapWithCondition(method = "placeNewPlayer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private boolean istillhere$hideJnpcJoinMessage(PlayerList playerList, Component message, boolean overlay,
			@Local(argsOnly = true) ServerPlayer player) {
		return !(player instanceof JnpcPlayer);
	}
}
