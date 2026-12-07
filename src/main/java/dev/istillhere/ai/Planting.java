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
 * O MESMO CLIQUE PÕE BLOCOS: a torre de blocos (PillarClimb) usa placeFromBag para pôr um bloco da
 * bolsa embaixo dos pés do JNPC, e click (o clique sozinho) para pôr um bloco tirado do inventário.
 *
 * CONEXÕES: usa ExpeditionBag (takeOne, insert); chamado por HarvestWork, TreeReplantBehavior e
 * PillarClimb.
 */
package dev.istillhere.ai;

import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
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
		return clickFromBag(jnpc, pos, which);
	}

	/**
	 * Põe em {@code pos} um BLOCO da bolsa, clicando na face de cima do bloco de baixo (como em
	 * plantFromBag). Diferente de plantar, aceita um lugar com algo que o bloco substitui (grama alta,
	 * neve fina): o próprio jogo troca a planta pelo bloco, como faria para um jogador.
	 *
	 * @param jnpc  o JNPC
	 * @param pos   onde o bloco vai ficar
	 * @param which quais itens da bolsa servem
	 * @return o resultado (PLANTED = o bloco foi posto)
	 */
	public static Result placeFromBag(JnpcPlayer jnpc, BlockPos pos, Predicate<ItemStack> which) {
		BlockState state = jnpc.level().getBlockState(pos);
		if (!state.isAir() && !state.canBeReplaced()) {
			return Result.REFUSED;
		}
		return clickFromBag(jnpc, pos, which);
	}

	/**
	 * O clique em si (comum a plantar e pôr bloco): tira o item da bolsa, põe na mão, clica na face de
	 * cima de {@code pos.below()} e devolve o que sobrou.
	 *
	 * @param jnpc  o JNPC
	 * @param pos   onde a planta ou o bloco vai ficar
	 * @param which quais itens da bolsa servem
	 * @return o resultado
	 */
	private static Result clickFromBag(JnpcPlayer jnpc, BlockPos pos, Predicate<ItemStack> which) {
		ItemStack seed = ExpeditionBag.takeOne(jnpc, which);
		if (seed.isEmpty()) {
			return Result.NO_ITEM;
		}
		ItemStack left = click(jnpc, pos, seed);
		if (!left.isEmpty()) {
			ExpeditionBag.insert(jnpc, left);
			return Result.REFUSED;
		}
		return Result.PLANTED;
	}

	/**
	 * Só o clique: põe o item na mão, clica na face de cima de {@code pos.below()} e devolve a mão ao
	 * que era. Quem chama decide de onde o item veio e para onde vai o que sobrar.
	 *
	 * @param jnpc o JNPC
	 * @param pos  onde a planta ou o bloco vai ficar
	 * @param seed o item (quantidade 1)
	 * @return o que sobrou do item: vazio se foi posto; o próprio item se o clique foi recusado
	 */
	public static ItemStack click(JnpcPlayer jnpc, BlockPos pos, ItemStack seed) {
		return clickFace(jnpc, pos.below(), Direction.UP, seed);
	}

	/**
	 * O clique numa FACE qualquer de um bloco (a ponte clica na face lateral do bloco de baixo dos pés,
	 * como o jogador agachado na beira). O bloco novo, se o jogo aceitar, fica no vizinho daquela face.
	 *
	 * @param jnpc    o JNPC
	 * @param clicked o bloco clicado (já existe)
	 * @param face    a face clicada
	 * @param seed    o item (quantidade 1)
	 * @return o que sobrou do item: vazio se foi posto; o próprio item se o clique foi recusado
	 */
	public static ItemStack clickFace(JnpcPlayer jnpc, BlockPos clicked, Direction face, ItemStack seed) {
		BlockPos soil = clicked;
		// O "clique": o centro da face escolhida (centro do bloco + meio bloco na direção da face).
		Vec3 center = Vec3.atCenterOf(soil).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		BlockHitResult hit = new BlockHitResult(center, face, soil, false);
		ItemStack original = jnpc.getMainHandItem();
		jnpc.setItemInHand(InteractionHand.MAIN_HAND, seed);
		ItemStack left;
		try {
			jnpc.gameMode.useItemOn(jnpc, jnpc.level(), seed, InteractionHand.MAIN_HAND, hit);
		} finally {
			// Aconteça o que acontecer, a mão volta ao que era; o que sobrou do item vai para quem chamou.
			left = jnpc.getMainHandItem();
			jnpc.setItemInHand(InteractionHand.MAIN_HAND, original);
		}
		return left.isEmpty() ? ItemStack.EMPTY : left.copy();
	}
}
