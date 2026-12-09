/*
 * ExtraWear.java: o desgaste a mais dos itens do JNPC (Fase 5, anti-farm; config balance.extra_wear).
 *
 * REGRA (DESIGN.md, "Anti-farm"): os itens do JNPC gastam 15% a mais que os de um jogador, para que
 * deixar o personagem trabalhando sozinho não saia mais barato que jogar. Vale para ferramentas, armas
 * e armadura. Frações são arredondadas para baixo (decisão do usuário na Fase 5).
 *
 * DOIS CAMINHOS:
 *  - AO VIVO (o JNPC é uma entidade no mundo): todo desgaste de item no jogo passa por
 *    ItemStack.processDurabilityChange, que o ItemStackWearMixin intercepta e manda para live(...).
 *    Como cada golpe ou bloco gasta 1 ponto, "15% de 1" daria sempre zero se arredondássemos golpe a
 *    golpe. Por isso a fração vai sendo somada em cada item (o "acumulador"), e só quando passa de um
 *    ponto inteiro esse ponto é aplicado: 7 blocos x 0,15 = 1,05 → 1 ponto a mais no 7º bloco.
 *  - LONGE (o JNPC é só dados; FarCombat e FarWork aplicam o desgaste de uma vez, na conta):
 *    farAmount(...) já devolve o total arredondado para baixo (29 x 0,15 = 4,35 → 33). Enquanto essa
 *    conta aplica o desgaste, o mixin fica desligado (suppressed), senão o extra seria cobrado duas
 *    vezes quando a conta roda com o JNPC no mundo.
 *
 * ARMADILHAS:
 *  - O acumulador fica só na memória (mapa fraco por item): se o servidor reinicia ou o item vai para
 *    o jogador, a sobra (menos de 1 ponto) se perde. É sempre a favor do jogador, e nunca soma dano a mais.
 *  - O Inquebrável e o modo criativo agem ANTES: o extra é calculado sobre o desgaste que sobrou deles
 *    (ao vivo). Longe, o extra entra antes, e o Inquebrável decide ponto a ponto depois.
 *
 * CONEXÕES: chamado pelo mixin ItemStackWearMixin (ao vivo) e por FarCombat e FarWork (longe).
 */
package dev.istillhere.jnpc;

import dev.istillhere.config.IStillHereConfig;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Calcula e aplica o desgaste a mais dos itens do JNPC.
 */
public final class ExtraWear {

	/**
	 * A fração de ponto ainda não aplicada em cada item do JNPC (ao vivo).
	 *
	 * <p>WeakHashMap: quando um item deixa de existir (quebrou, foi consumido), o Java pode apagá-lo
	 * da memória e a entrada some sozinha. Funciona porque ItemStack não redefine equals: cada pilha
	 * é uma chave diferente, mesmo que duas sejam iguais.
	 */
	private static final Map<ItemStack, Double> PENDING = new WeakHashMap<>();

	/**
	 * Maior que zero enquanto uma conta longe aplica o desgaste: o mixin não soma o extra nesse tempo.
	 * Um contador (e não um sim/não) para continuar certo se uma conta chamar outra. Só a thread do
	 * servidor mexe nele.
	 */
	private static int suppressed;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ExtraWear() {
	}

	/**
	 * A fração configurada (0,15 = 15% a mais).
	 *
	 * @return balance.extra_wear
	 */
	public static double fraction() {
		return IStillHereConfig.BALANCE_EXTRA_WEAR.get();
	}

	/**
	 * AO VIVO: o desgaste final de um uso de item. Chamado pelo ItemStackWearMixin no fim de
	 * ItemStack.processDurabilityChange, com o desgaste que o jogo já calculou (depois do Inquebrável).
	 *
	 * @param owner  quem está usando o item (pode ser nulo)
	 * @param stack  o item
	 * @param amount o desgaste calculado pelo jogo
	 * @return o desgaste a aplicar: o mesmo, para quem não é JNPC; com o extra inteiro acumulado, para o JNPC
	 */
	public static int live(LivingEntity owner, ItemStack stack, int amount) {
		if (!(owner instanceof JnpcPlayer) || suppressed > 0 || amount <= 0) {
			return amount;
		}
		double extra = amount * fraction() + PENDING.getOrDefault(stack, 0.0);
		int whole = (int) Math.floor(extra); // só pontos inteiros; a sobra fica guardada para o próximo uso
		PENDING.put(stack, extra - whole);
		return amount + whole;
	}

	/**
	 * LONGE: o desgaste total de uma conta, com o extra arredondado para baixo.
	 *
	 * @param amount o desgaste normal somado (golpes, tiros, blocos)
	 * @return amount + piso(amount x fração)
	 */
	public static int farAmount(int amount) {
		return amount + extraFor(amount);
	}

	/**
	 * LONGE: só o extra de um desgaste somado, arredondado para baixo.
	 *
	 * @param amount o desgaste normal somado
	 * @return piso(amount x fração), ou 0 se não houve desgaste
	 */
	public static int extraFor(int amount) {
		return amount <= 0 ? 0 : (int) Math.floor(amount * fraction());
	}

	/**
	 * LONGE: aplica pontos de desgaste SEM o extra e sem o mixin somar nada. Usado quando a conta gasta
	 * o item aos poucos (1 ponto por bloco no minerar longe, para a ferramenta parar no limite) e soma
	 * o extra uma vez só no fim, com {@link #applyFarExtra}.
	 *
	 * @param stack  o item
	 * @param points pontos a tirar
	 * @param level  o mundo
	 * @param player quem usa o item
	 */
	public static void hurtFarRaw(ItemStack stack, int points, ServerLevel level, ServerPlayer player) {
		if (points <= 0 || stack.isEmpty()) {
			return;
		}
		suppressed++;
		try {
			stack.hurtAndBreak(points, level, player, item -> {
			});
		} finally {
			suppressed--;
		}
	}

	/**
	 * LONGE: no fim de uma conta que gastou o item aos poucos, aplica o extra do total, sem passar do
	 * limite de durabilidade da config (gather.min_tool_durability).
	 *
	 * @param stack  o item
	 * @param normal os pontos normais gastos na conta
	 * @param level  o mundo
	 * @param player quem usa o item
	 * @return os pontos extra pedidos (antes do Inquebrável), para o registro
	 */
	public static int applyFarExtra(ItemStack stack, int normal, ServerLevel level, ServerPlayer player) {
		if (stack.isEmpty() || !stack.isDamageableItem()) {
			return 0;
		}
		int allowed = stack.getMaxDamage() - stack.getDamageValue() - IStillHereConfig.GATHER_MIN_TOOL_DURABILITY.get();
		int extra = Math.min(extraFor(normal), Math.max(0, allowed));
		hurtFarRaw(stack, extra, level, player);
		return extra;
	}

	/**
	 * LONGE: aplica numa arma ou ferramenta o desgaste de uma conta, com o extra e respeitando o limite
	 * de durabilidade que a conta permite (gather.min_tool_durability).
	 *
	 * @param stack  o item
	 * @param amount o desgaste normal somado
	 * @param cap    o máximo de pontos que a conta pode tirar (o extra não passa disso)
	 * @param level  o mundo
	 * @param player o jogador (o JNPC ou o jogador, conforme quem recebe a conta)
	 */
	public static void hurtFar(ItemStack stack, int amount, int cap, ServerLevel level, ServerPlayer player) {
		// hurtAndBreak (dentro de hurtFarRaw) aplica o Inquebrável, ponto a ponto, e dispara os eventos do jogo.
		hurtFarRaw(stack, Math.min(farAmount(amount), Math.max(0, cap)), level, player);
	}

	/**
	 * LONGE: aplica numa peça de armadura vestida o desgaste de uma conta, com o extra.
	 *
	 * @param stack  a peça
	 * @param amount o desgaste normal somado
	 * @param player quem veste
	 * @param slot   o encaixe da peça (para o som e a mensagem de quebra do jogo)
	 */
	public static void hurtFarArmor(ItemStack stack, int amount, ServerPlayer player, EquipmentSlot slot) {
		int wear = farAmount(amount);
		if (wear <= 0) {
			return;
		}
		suppressed++;
		try {
			stack.hurtAndBreak(wear, player, slot);
		} finally {
			suppressed--; // finally: religa o mixin mesmo se algo der erro no meio
		}
	}
}
