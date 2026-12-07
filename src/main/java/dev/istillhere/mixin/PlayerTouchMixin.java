/*
 * PlayerTouchMixin.java: o JNPC não pega nada do chão (itens, orbes de XP, flechas, tridentes).
 *
 * Regra do DESIGN.md ("Itens e XP do chão"): o jogador precisa voltar com o inventário e o XP
 * idênticos. Um jogador "pega" coisas quando encosta nelas: a cada tick, Player.aiStep procura as
 * entidades encostadas e chama Player.touch(entidade), que chama entidade.playerTouch(jogador).
 * Cada tipo de entidade decide ali o que fazer (o item vai para o inventário, o orbe dá XP, a flecha
 * cravada volta para o inventário).
 *
 * POR QUE MIXIN (e não eventos): o NeoForge tem eventos para itens (ItemEntityPickupEvent) e para XP
 * (PlayerXpEvent.PickupXp), mas nenhum para flechas e tridentes. Como o mixin é necessário de qualquer
 * jeito, ele bloqueia tudo num lugar só, inclusive entidades "pegáveis" de outros mods, que os
 * eventos não cobririam.
 *
 * CONEXÕES: listado em i_still_here.mixins.json; usa JnpcPlayer para reconhecer o JNPC. O JnpcXpOrbs
 * completa a regra: as orbes nem voam até o JNPC.
 * O que o JNPC quebra não passa pelo chão: vai direto para a bolsa de expedição (ExpeditionBag.onBlockDrops).
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin na classe {@link Player} (a base de todo jogador, inclusive o JNPC).
 */
@Mixin(Player.class)
public abstract class PlayerTouchMixin {

	/**
	 * Decide se a chamada {@code entity.playerTouch(this)} dentro de {@code Player.touch} acontece.
	 * Para o JNPC, não acontece: ele encosta no item, mas o item fica no chão.
	 *
	 * @param entity a entidade encostada (item, orbe, flecha...)
	 * @param player o jogador que encostou (o próprio {@code this})
	 * @return {@code true} para deixar o jogo seguir (jogador real); {@code false} para o JNPC
	 */
	@WrapWithCondition(method = "touch", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/Entity;playerTouch(Lnet/minecraft/world/entity/player/Player;)V"))
	private boolean istillhere$jnpcDoesNotPickUp(Entity entity, Player player) {
		return !((Object) this instanceof JnpcPlayer);
	}
}
