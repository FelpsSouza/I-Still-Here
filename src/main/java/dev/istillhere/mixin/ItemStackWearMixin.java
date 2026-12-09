/*
 * ItemStackWearMixin.java: soma o desgaste a mais (Fase 5, anti-farm) aos itens do JNPC ao vivo.
 *
 * Todo desgaste de item no jogo (bloco quebrado, golpe, flecha atirada, dano na armadura, uso de
 * enxada, isqueiro, tesoura...) passa por ItemStack.processDurabilityChange(quantia, mundo, jogador):
 * ali o jogo aplica o Inquebrável, zera o desgaste no modo criativo e devolve quantos pontos o item
 * vai perder. Este mixin pega esse número na saída e, se o jogador for um JNPC, soma o extra (ExtraWear).
 *
 * POR QUE MIXIN (e não eventos): o NeoForge 26.1.2 não tem evento de desgaste de item (conferido na
 * lista de eventos do jar do NeoForge). Interceptar um ponto só cobre também as ferramentas, armas e
 * armaduras de outros mods, que usam o mesmo caminho.
 *
 * MIXIN: código que o Mixin "costura" dentro de uma classe do jogo quando ela carrega. @Inject com
 * At("RETURN") roda logo antes do "return" do método, e o CallbackInfoReturnable deixa trocar o valor
 * devolvido.
 *
 * CONEXÕES: listado em i_still_here.mixins.json; a conta (acumulador, config) fica em ExtraWear.
 */
package dev.istillhere.mixin;

import dev.istillhere.jnpc.ExtraWear;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mixin na classe {@link ItemStack} (uma pilha de itens no inventário).
 */
@Mixin(ItemStack.class)
public abstract class ItemStackWearMixin {

	/**
	 * Troca o desgaste calculado pelo jogo pelo desgaste com o extra do JNPC.
	 *
	 * <p>O método tem duas versões (uma recebe ServerPlayer e chama a outra); o descritor completo
	 * escolhe a que recebe LivingEntity, por onde as duas passam, para o extra não contar duas vezes.
	 *
	 * @param amount o desgaste pedido (antes do Inquebrável)
	 * @param level  o mundo
	 * @param owner  quem usa o item (pode ser nulo)
	 * @param cir    o valor que o método vai devolver (o desgaste final)
	 */
	@Inject(method = "processDurabilityChange(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)I",
			at = @At("RETURN"), cancellable = true)
	private void istillhere$jnpcExtraWear(int amount, ServerLevel level, LivingEntity owner, CallbackInfoReturnable<Integer> cir) {
		int result = cir.getReturnValueI();
		int withExtra = ExtraWear.live(owner, (ItemStack) (Object) this, result);
		if (withExtra != result) {
			cir.setReturnValue(withExtra);
		}
	}
}
