/*
 * Planting.java: o JNPC planta um item da bolsa de expedição (semente, muda) num lugar, pelo clique
 * normal do jogador. Usado pela colheita (HarvestWork, replantio das plantações) e pelo replantio
 * das árvores (TreeReplantBehavior).
 *
 * COMO UM JOGADOR: o item sai da bolsa e vai para a mão do JNPC por um instante; o JNPC "clica com
 * o botão direito" na face de cima do solo (gameMode.useItemOn, o mesmo método que o servidor chama
 * para um jogador de verdade). Assim valem os claims, a proteção do spawn e o evento de colocar
 * bloco do NeoForge, e o próprio item decide se pode ser plantado ali (semente só em terra arada,
 * muda só em terra...). Depois a mão volta a ser o que era, e o que sobrou do item volta à bolsa.
 *
 * ARMADILHA (nunca duplicar nem perder itens): o item é tirado da bolsa ANTES do clique e o que
 * sobrar volta DEPOIS, dentro de um finally. Se algo der errado no meio, a mão é restaurada mesmo
 * assim e nada some.
 *
 * CONEXÕES: usa ExpeditionBag (takeOne, insert); chamado por HarvestWork e TreeReplantBehavior.
 */
package dev.istillhere.ai;

import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Plantar um item da bolsa com o clique normal do jogador.
 */
public final class Planting {

	/** Como terminou uma tentativa de plantar. */
	public enum Result {
		/** Plantou (o item saiu da bolsa). */
		PLANTED,
		/** Não havia o item na bolsa. */
		NO_ITEM,
		/** O clique não plantou (lugar ocupado, solo errado, claim): o item voltou à bolsa. */
		REFUSED
	}

	/** Só métodos estáticos: ninguém cria um Planting. */
	private Planting() {
	}

	/**
	 * Planta em {@code pos} (o lugar vazio onde a planta vai ficar) um item da bolsa, clicando na face
	 * de cima do bloco de baixo. O JNPC precisa estar ao alcance do braço (quem chama cuida disso).
	 *
	 * @param jnpc  o JNPC
	 * @param pos   onde a planta vai ficar (precisa estar vazio)
	 * @param which quais itens da bolsa servem (ex.: o mesmo item da semente)
	 * @return o resultado
	 */
	public static Result plantFromBag(JnpcPlayer jnpc, BlockPos pos, Predicate<ItemStack> which) {
		if (!jnpc.level().getBlockState(pos).isAir()) {
			return Result.REFUSED; // algo ocupou o lugar: nem tira o item da bolsa
		}
		ItemStack seed = ExpeditionBag.takeOne(jnpc, which);
		if (seed.isEmpty()) {
			return Result.NO_ITEM;
		}
		BlockPos soil = pos.below();
		// O "clique": a face de cima (UP) do solo, no centro dela.
		BlockHitResult hit = new BlockHitResult(new Vec3(soil.getX() + 0.5, soil.getY() + 1.0, soil.getZ() + 0.5), Direction.UP, soil, false);
		ItemStack original = jnpc.getMainHandItem();
		jnpc.setItemInHand(InteractionHand.MAIN_HAND, seed);
		ItemStack left;
		try {
			jnpc.gameMode.useItemOn(jnpc, jnpc.level(), seed, InteractionHand.MAIN_HAND, hit);
		} finally {
			// Aconteça o que acontecer, a mão volta ao que era; o que sobrou do item volta à bolsa.
			left = jnpc.getMainHandItem();
			jnpc.setItemInHand(InteractionHand.MAIN_HAND, original);
		}
		if (!left.isEmpty()) {
			ExpeditionBag.insert(jnpc, left.copy());
			return Result.REFUSED;
		}
		return Result.PLANTED;
	}
}
