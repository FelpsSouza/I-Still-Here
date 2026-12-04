/*
 * ARQUIVO: PlayerAdvancementsMixin.java
 * PAPEL NO MOD: impede o JNPC de ganhar conquistas (advancements) em nome do dono.
 *
 * POR QUE (decidido na Fase 2): as conquistas são do jogador, não do personagem que age sozinho.
 * Sem este bloqueio, o JNPC que seguisse alguém pelo portal ganharia "We Need to Go Deeper" e o
 * chat anunciaria "Alice has made the advancement..." com a Alice offline.
 *
 * COMO O JOGO FAZ: cada jogador tem um objeto PlayerAdvancements. Quando um critério é cumprido
 * (entrar no Nether, craftar algo...), o jogo chama award(conquista, critério), que marca o
 * progresso, salva em world/advancements/<uuid>.json e anuncia no chat quando a conquista completa.
 * Cancelamos award logo no começo quando o dono do objeto é um JNPC: nada é marcado nem anunciado.
 * O progresso que o dono já tinha continua intacto (o JNPC só deixa de somar).
 *
 * POR QUE MIXIN: a Fabric API não tem evento para cancelar uma conquista.
 *
 * CONEXÕES: usa JnpcPlayer só para o "instanceof".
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

	/** O jogador dono deste progresso (campo do jogo, acessado com @Shadow). */
	@Shadow
	private ServerPlayer player;

	/**
	 * Roda no começo (HEAD) de award. "cancellable = true" deixa o mixin encerrar o método antes
	 * do código do jogo; setReturnValue(false) = "nenhum critério foi concedido".
	 *
	 * @param advancement a conquista
	 * @param criterion   o nome do critério cumprido
	 * @param cir         controle da injeção (usado para cancelar e devolver false)
	 */
	@Inject(method = "award", at = @At("HEAD"), cancellable = true)
	private void istillhere$noAdvancementsForJnpc(AdvancementHolder advancement, String criterion,
			CallbackInfoReturnable<Boolean> cir) {
		if (this.player instanceof JnpcPlayer) {
			cir.setReturnValue(false);
		}
	}
}
