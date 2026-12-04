/*
 * ARQUIVO: PlayerMixin.java
 * PAPEL NO MOD: impede o JNPC de "encostar e pegar" coisas do chão: itens, orbes de XP e flechas.
 *
 * POR QUE: a partir da Fase 2 o JNPC anda (patrulha, segue). Um jogador que anda pega tudo o que
 * encosta. Se o JNPC pegasse itens ou XP, o dono voltaria com o inventário e o XP diferentes, o que
 * quebra o critério da fase ("volta com inventário, XP e fome idênticos"). Na Fase 3 a coleta terá
 * regra própria (a "bolsa de expedição", separada do inventário original).
 *
 * COMO O JOGO FAZ: em Player.aiStep() o jogo procura as entidades encostadas no jogador e chama
 * touch(entidade), que chama entidade.playerTouch(jogador). É dentro de playerTouch que o item vai
 * para o inventário (ItemEntity) ou o XP é somado (ExperienceOrb).
 *
 * POR QUE MIXIN: o método touch é privado (não dá para sobrescrever no JnpcPlayer) e a Fabric API
 * não tem evento para "jogador vai pegar um item".
 *
 * CONEXÕES: usa JnpcPlayer só para o "instanceof". TODO(fase3): coleta pela bolsa de expedição.
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin na classe {@link Player} (a base de todos os jogadores, reais ou falsos).
 */
@Mixin(Player.class)
public abstract class PlayerMixin {

	/**
	 * Só deixa o "toque" acontecer se o jogador não for um JNPC.
	 *
	 * <p>{@code (Object) this}: dentro de um mixin, "this" é o objeto do jogo (aqui, um Player).
	 * O cast para Object é o jeito de o compilador aceitar o "instanceof JnpcPlayer".
	 *
	 * @param entity a entidade tocada (item no chão, orbe de XP, flecha...)
	 * @param player o jogador que tocou (o próprio this)
	 * @return {@code true} para deixar o jogo seguir normalmente; {@code false} para ignorar o toque
	 */
	@WrapWithCondition(method = "touch", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/Entity;playerTouch(Lnet/minecraft/world/entity/player/Player;)V"))
	private boolean istillhere$jnpcDoesNotPickUp(Entity entity, Player player) {
		return !((Object) this instanceof JnpcPlayer);
	}
}
