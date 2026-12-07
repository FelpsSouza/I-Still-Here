/*
 * SleepStatusMixin.java: o JNPC não conta na porcentagem de jogadores dormindo (Fase 5, etapa 6).
 *
 * SONO NO JOGO: a noite só passa quando uma porcentagem dos jogadores do mundo está dormindo (gamerule
 * playersSleepingPercentage, padrão 100%). Quem faz a conta é a classe SleepStatus: no método update, ela
 * conta os jogadores "ativos" (todos menos os espectadores) e os que estão dormindo. O JNPC nunca dorme;
 * contado como ativo, ele impediria os outros de pular a noite (e os Phantoms viriam para eles).
 *
 * POR QUE MIXIN: o NeoForge 26.1.2 tem eventos para "pode dormir?" e "pode continuar dormindo?", mas não
 * para tirar alguém da contagem (conferido nos fontes do NeoForge).
 *
 * CONEXÕES: listado em i_still_here.mixins.json; usa JnpcPlayer para reconhecer o JNPC. Ver também
 * JnpcPresence, que reúne as regras em que o JNPC "não está presente".
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin na {@link SleepStatus}: para a conta do sono, o JNPC é tratado como um espectador (fora da conta).
 */
@Mixin(SleepStatus.class)
public abstract class SleepStatusMixin {

	/**
	 * Em {@code update}, o jogo pergunta {@code player.isSpectator()} para cada jogador e só conta quem
	 * não é espectador. Aqui a resposta é "sim" também para o JNPC, só dentro dessa conta: o JNPC continua
	 * sendo um jogador normal (em sobrevivência) para todo o resto do jogo.
	 *
	 * @param player   o jogador da vez
	 * @param original a chamada original ({@code player.isSpectator()})
	 * @return {@code true} se o jogador fica fora da conta do sono
	 */
	@WrapOperation(method = "update", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerPlayer;isSpectator()Z"))
	private boolean istillhere$skipJnpcsInSleepCount(ServerPlayer player, Operation<Boolean> original) {
		return player instanceof JnpcPlayer || original.call(player);
	}
}
