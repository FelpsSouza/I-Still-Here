/*
 * PlayerListMixin.java: ajustes na lista de jogadores do servidor (classe PlayerList do jogo).
 *
 * MIXIN: um jeito de "costurar" código do mod dentro de um método do próprio Minecraft, na hora em que
 * o jogo é carregado. Só é usado quando não há evento do NeoForge para o caso (regra do projeto).
 * Os mixins do mod estão listados em src/main/resources/i_still_here.mixins.json, que é declarado no
 * neoforge.mods.toml; um mixin que não estiver lá é ignorado.
 *
 * Por que mixin aqui: o NeoForge 26.1.2 não tem evento para mudar a conta do limite de jogadores
 * nem para esconder a mensagem de entrada (conferido nos fontes do NeoForge).
 *
 * CONEXÕES: usa JnpcPlayer (para reconhecer um JNPC) e JnpcManager.countJnpcs.
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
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
 * Mixin na {@link PlayerList}: JNPCs não ocupam vaga e não anunciam a entrada.
 *
 * <p>Usa anotações do MixinExtras (biblioteca que já vem com o NeoForge): {@code @WrapOperation}
 * "embrulha" uma chamada do jogo para mudar o resultado; {@code @WrapWithCondition} decide se uma
 * chamada do jogo acontece ou não. São mais seguras que trocar o método inteiro, porque convivem
 * com outros mods que mexem no mesmo método.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {

	/**
	 * Regra do DESIGN.md: o JNPC não ocupa vaga no limite de jogadores (senão o jogador poderia ficar
	 * preso do lado de fora com o servidor "cheio" de JNPCs).
	 *
	 * <p>Em {@code canPlayerLogin}, o jogo compara {@code players.size()} com o máximo. Aqui o tamanho
	 * devolvido desconta os JNPCs.
	 *
	 * @param players  a lista de jogadores (inclui os JNPCs)
	 * @param original a chamada original ({@code players.size()})
	 * @return quantidade de jogadores reais
	 */
	@WrapOperation(method = "canPlayerLogin", at = @At(value = "INVOKE", target = "Ljava/util/List;size()I"))
	private int istillhere$ignoreJnpcsInPlayerLimit(List<?> players, Operation<Integer> original) {
		return original.call(players) - JnpcManager.countJnpcs(players);
	}

	/**
	 * Regra do DESIGN.md: o JNPC não gera "entrou no jogo" no chat.
	 *
	 * <p>Em {@code placeNewPlayer}, o jogo chama {@code broadcastSystemMessage} com a mensagem amarela
	 * de entrada. Para um JNPC, essa chamada é pulada.
	 *
	 * @param playerList a lista (o objeto onde o método é chamado)
	 * @param message    a mensagem de entrada
	 * @param overlay    se a mensagem iria para a barra de ação (sempre false aqui)
	 * @param player     o jogador que está entrando (parâmetro do placeNewPlayer, capturado com @Local)
	 * @return {@code true} = manda a mensagem; {@code false} = não manda
	 */
	@WrapWithCondition(method = "placeNewPlayer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private boolean istillhere$hideJnpcJoinMessage(PlayerList playerList, Component message, boolean overlay,
			@Local(argsOnly = true) ServerPlayer player) {
		return !(player instanceof JnpcPlayer);
	}
}
