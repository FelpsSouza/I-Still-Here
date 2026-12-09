/*
 * PlayerAdvancementsMixin.java: o JNPC não ganha conquistas (advancements) em nome do jogador.
 *
 * Regra do DESIGN.md ("Conquistas"): o progresso que o jogador já tinha fica intacto, mas nada novo é
 * ganho enquanto ele está offline, e nenhum anúncio aparece no chat (ex.: "Alice has made the
 * advancement [We Need to Go Deeper]" ao seguir alguém pelo portal).
 *
 * CONQUISTA: cada conquista tem "critérios" (ex.: "entrar no Nether"). O jogo chama
 * PlayerAdvancements.award(conquista, critério) quando um critério é cumprido; é ali que ele grava o
 * progresso e, se a conquista ficou completa, anuncia no chat e dá a recompensa.
 *
 * POR QUE MIXIN: o NeoForge 26.1.2 tem AdvancementEvent.AdvancementEarnEvent e AdvancementProgressEvent,
 * mas eles só AVISAM depois que o progresso foi gravado; não dá para cancelar por eles.
 *
 * CONEXÕES: listado em i_still_here.mixins.json; usa JnpcPlayer para reconhecer o JNPC.
 */
package dev.istillhere.mixin;

import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mixin na classe {@link PlayerAdvancements} (o progresso de conquistas de um jogador).
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsMixin {

	/**
	 * O jogador jogador deste progresso. {@code @Shadow} = "este campo já existe na classe do jogo; só
	 * quero lê-lo daqui".
	 */
	@Shadow
	private ServerPlayer player;

	/**
	 * Roda no começo de {@code award}. Para o JNPC, devolve {@code false} ("nada mudou") e o método
	 * do jogo para ali: nada é gravado, nada é anunciado.
	 *
	 * <p>Observação: {@code /advancement grant} num JNPC ainda responde "Granted", porque o comando
	 * conta antes de o jogo aplicar; mesmo assim nada é gravado.
	 *
	 * @param holder    a conquista
	 * @param criterion o critério cumprido
	 * @param cir       permite trocar o valor devolvido e encerrar o método
	 */
	@Inject(method = "award", at = @At("HEAD"), cancellable = true)
	private void istillhere$noAdvancementsForJnpc(AdvancementHolder holder, String criterion, CallbackInfoReturnable<Boolean> cir) {
		if (this.player instanceof JnpcPlayer) {
			cir.setReturnValue(false);
		}
	}
}
