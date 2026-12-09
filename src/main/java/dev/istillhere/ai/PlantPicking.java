/*
 * PlantPicking.java: o JNPC colhe uma planta "com a mão", sem quebrá-la (Fase 3, etapa 6d): frutas
 * doces e frutas brilhantes, que um jogador colhe com o botão direito e a planta fica no lugar.
 *
 * COMO UM JOGADOR: o JNPC "clica com o botão direito" na planta com a mão VAZIA
 * (gameMode.useItemOn, o mesmo método do servidor para um jogador de verdade). Assim valem os claims
 * (evento PlayerInteractEvent.RightClickBlock) e a própria planta decide se tem fruta para dar. Mão
 * vazia de propósito: com farinha de osso na mão o arbusto seria adubado, e com tesoura a ponta da
 * videira pararia de crescer.
 *
 * POR QUE A CAPTURA: o jogo joga as frutas no chão como itens soltos (Block.popResource), sem evento
 * de "quem colheu" (o BlockDropsEvent só vale para blocos quebrados). E o JNPC não pega itens do chão.
 * Então, enquanto o clique acontece, este arquivo fica "de olho": cada item que aparece no mundo
 * junto da planta (evento EntityJoinLevelEvent do NeoForge, disparado quando qualquer entidade entra
 * no mundo) vai direto para a bolsa de expedição, e o item solto é cancelado (nem chega a existir).
 * O que não couber na bolsa cai no chão normalmente: nada se perde.
 *
 * ARMADILHA: a captura só fica ligada DURANTE o clique (um tick, uma planta), e é desligada num
 * finally. Assim nenhum outro item do mundo é capturado por engano.
 *
 * CONEXÕES: chamado pela HarvestWork; onEntityJoinLevel ligado em IStillHere; usa ExpeditionBag.
 */
package dev.istillhere.ai;

import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Colher com o botão direito, mandando as frutas para a bolsa.
 */
public final class PlantPicking {

	/**
	 * Distância (blocos) do centro da planta em que um item que aparece conta como "fruta desta
	 * planta". O jogo solta a fruta a até 0,25 bloco do centro; 1,5 dá folga sem pegar itens de longe.
	 */
	private static final double CAPTURE_DISTANCE = 1.5;

	/** A colheita em andamento (o JNPC e a planta), ou {@code null} fora do clique. */
	private static @Nullable Capture capture;

	/**
	 * Dados da captura ligada.
	 *
	 * @param jnpc   quem está colhendo (a bolsa que recebe)
	 * @param center o centro da planta
	 */
	private record Capture(JnpcPlayer jnpc, Vec3 center) {
	}

	/** Só métodos estáticos: ninguém cria um PlantPicking. */
	private PlantPicking() {
	}

	/**
	 * Colhe a planta com o botão direito e a mão vazia. O JNPC precisa estar ao alcance do braço
	 * (quem chama cuida disso).
	 *
	 * @param jnpc o JNPC
	 * @param pos  a planta
	 * @return {@code true} se a planta mudou (a fruta saiu); {@code false} se o clique não colheu
	 *         (claim, planta sem fruta)
	 */
	public static boolean pick(JnpcPlayer jnpc, BlockPos pos) {
		var before = jnpc.level().getBlockState(pos);
		// O "clique": a face de cima da planta, no centro dela.
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
		ItemStack original = jnpc.getMainHandItem();
		jnpc.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		capture = new Capture(jnpc, Vec3.atCenterOf(pos));
		try {
			jnpc.gameMode.useItemOn(jnpc, jnpc.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
		} finally {
			// Aconteça o que acontecer: a captura desliga e a mão volta ao que era.
			capture = null;
			jnpc.setItemInHand(InteractionHand.MAIN_HAND, original);
		}
		return jnpc.level().getBlockState(pos) != before;
	}

	/**
	 * Evento: uma entidade vai entrar no mundo. Durante a colheita, um item solto junto da planta vai
	 * para a bolsa em vez de cair no chão.
	 *
	 * @param event evento do NeoForge (cancelável: cancelado, o item não aparece)
	 */
	public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
		Capture current = capture;
		if (current == null || !(event.getEntity() instanceof ItemEntity item) || event.getLevel() != current.jnpc().level()
				|| item.position().distanceTo(current.center()) > CAPTURE_DISTANCE) {
			return;
		}
		ItemStack stack = item.getItem().copy();
		ExpeditionBag.insert(current.jnpc(), stack); // insert tira da pilha o que coube
		if (stack.isEmpty()) {
			event.setCanceled(true);
		} else {
			item.setItem(stack); // bolsa cheia: o resto cai no chão, como para um jogador
		}
	}
}
