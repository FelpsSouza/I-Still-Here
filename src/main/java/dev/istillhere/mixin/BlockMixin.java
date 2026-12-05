/*
 * ARQUIVO: BlockMixin.java
 * PAPEL NO MOD: quando um JNPC quebra um bloco, manda os itens e o XP que cairiam no chão direto para
 * a bolsa de expedição dele.
 *
 * MIXIN: um jeito de "costurar" código nosso dentro de um método do jogo, sem copiar o jogo. A
 * anotação @Inject diz em que método e em que ponto (aqui, no começo: "HEAD") o nosso código roda.
 * "cancellable = true" permite pular o resto do método original (ci.cancel()).
 *
 * POR QUE MIXIN: a Fabric API não tem evento para "um drop de bloco vai aparecer no mundo".
 * No jogo, quebrar um bloco chama Block.dropResources, que calcula a loot table com a ferramenta
 * (Fortuna e Toque Suave funcionam) e chama popResource para cada item, e spawnAfterBreak, que
 * chama popExperience para o XP (minérios). Interceptamos esses dois pontos finais, então a loot
 * table e os encantamentos continuam sendo do próprio jogo.
 *
 * SÓ AGE DURANTE A QUEBRA DE UM JNPC: o resto do tempo ExpeditionBag.capturing() é null e o jogo
 * segue normal para todo mundo. Também respeita a gamerule doTileDrops (BLOCK_DROPS): se ela estiver
 * desligada, o jogo não criaria o drop, então a bolsa também não recebe nada.
 *
 * O QUE NÃO COUBER: se a bolsa estiver cheia, a parte que sobrou cai no chão normalmente.
 *
 * CONEXÕES: lê e grava ExpeditionBag. Listado em i_still_here.mixins.json.
 */
package dev.istillhere.mixin;

import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin na classe {@link Block} (a base de todos os blocos).
 */
@Mixin(Block.class)
public abstract class BlockMixin {

	/**
	 * Antes de um item de drop aparecer no mundo: se um JNPC está quebrando, o item vai para a bolsa.
	 *
	 * <p>O método alvo é o {@code popResource} privado, para onde todos os outros "popResource"
	 * convergem. A pilha recebida é a mesma que viraria o item no chão, então diminuí-la aqui faz
	 * cair só o que não coube na bolsa.
	 *
	 * @param level     o mundo
	 * @param supplier  quem cria o item no chão (não usado aqui)
	 * @param itemStack a pilha do drop
	 * @param ci        controle do Mixin, para cancelar o resto do método
	 */
	@Inject(method = "popResource(Lnet/minecraft/world/level/Level;Ljava/util/function/Supplier;Lnet/minecraft/world/item/ItemStack;)V",
			at = @At("HEAD"), cancellable = true)
	private static void istillhere$captureDrop(Level level, Supplier<ItemEntity> supplier, ItemStack itemStack, CallbackInfo ci) {
		JnpcPlayer jnpc = ExpeditionBag.capturing();
		if (jnpc == null || itemStack.isEmpty() || !(level instanceof ServerLevel serverLevel)
				|| !serverLevel.getGameRules().get(GameRules.BLOCK_DROPS)) {
			return;
		}
		ExpeditionBag.insert(jnpc, itemStack);
		if (itemStack.isEmpty()) {
			ci.cancel(); // coube tudo: nada aparece no chão
		}
	}

	/**
	 * Antes de orbes de XP aparecerem (minérios, por exemplo): se um JNPC está quebrando, o XP vai
	 * para a bolsa (decidido na Fase 3: entregue ao dono no login).
	 *
	 * @param level  o mundo
	 * @param pos    onde o bloco estava
	 * @param amount pontos de XP
	 * @param ci     controle do Mixin
	 */
	@Inject(method = "popExperience", at = @At("HEAD"), cancellable = true)
	private void istillhere$captureExperience(ServerLevel level, BlockPos pos, int amount, CallbackInfo ci) {
		JnpcPlayer jnpc = ExpeditionBag.capturing();
		if (jnpc == null || amount <= 0 || !level.getGameRules().get(GameRules.BLOCK_DROPS)) {
			return;
		}
		ExpeditionBag.addXp(jnpc, amount);
		ci.cancel();
	}
}
