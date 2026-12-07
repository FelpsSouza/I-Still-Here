/*
 * JnpcDeath.java: a morte do JNPC e a punição (Fase 4, etapa 5).
 *
 * REGRAS (decididas pelo usuário em 2026-12-06; ver PROXIMOS_PASSOS.md):
 *  - SEM keepInventory e sem mod de lápide: o JNPC perde de 60% a 80% da bolsa de expedição (itens e
 *    XP) e os itens EQUIPADOS (armadura e mãos) perdem de 75% a 90% da durabilidade que ainda resta;
 *  - COM keepInventory ou mod de lápide: nenhum item se perde, mas TODO item com durabilidade do
 *    inventário perde de 75% a 90% da durabilidade que resta, e o XP da bolsa cai pela metade;
 *  - o desgaste nunca quebra o item (sobra pelo menos 1 de durabilidade);
 *  - o jogador NÃO vê tela de morte: na próxima entrada ele aparece na BASE, com vida e fome cheias
 *    (como um renascimento comum), e lê um aviso de que o JNPC morreu na exploração.
 *
 * POR QUE O JNPC NÃO MORRE "PELO JOGO": se o jogador falso morresse de verdade (ServerPlayer.die), o
 * jogo soltaria o inventário no chão (ou um mod de lápide criaria uma lápide) e o jogador veria a tela de
 * morte. O golpe letal continua sendo anulado (CombatEvents) e este arquivo aplica a punição por conta
 * própria; depois o JNPC sai do servidor e a ficha é apagada.
 *
 * DOIS CAMINHOS LEVAM AQUI:
 *  - ao vivo: um golpe letal (CombatEvents -> JnpcBrain.onLethalHit -> JnpcManager.requestDeath);
 *  - longe: o relógio da simulação acabou em DEATH (FarClock + FarCombat). Se o JNPC reaparece
 *    (jogador perto ou hora do fim), ele passa pelo mesmo requestDeath; se é o jogador que entra, a
 *    FarSimulation chama {@link #punish} e {@link #sendHome} direto no jogador.
 *
 * SEM COBRANÇA DUPLA: a punição muda o inventário e a bolsa do jogador, que são gravados no .dat junto
 * com a marca da sessão longe já aplicada (FAR_CLOCK_APPLIED). Ao vivo, o JNPC sai do servidor no mesmo
 * tick (o .dat é gravado na saída). Num crash antes disso, a punição se perde, mas nada se duplica.
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.OwnerNotices;
import dev.istillhere.config.IStillHereConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.portal.TeleportTransition;
import net.neoforged.fml.ModList;

/**
 * Punição da morte do JNPC. Só métodos estáticos.
 */
public final class JnpcDeath {

	/** As partes do corpo que contam como "equipadas" (armadura e as duas mãos). */
	private static final EquipmentSlot[] EQUIPPED = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
			EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};

	/** Construtor privado: a classe só tem métodos estáticos. */
	private JnpcDeath() {
	}

	/**
	 * Diz se a morte "guarda os itens": gamerule keepInventory ligada ou algum mod de lápide da lista
	 * risk.grave_mods carregado (prioridade do DESIGN.md: lápide > keepInventory > padrão; as duas dão
	 * a mesma regra agora).
	 *
	 * @param player o jogador (mundo e gamerules)
	 * @return {@code true} se os itens não se perdem
	 */
	public static boolean keepsItems(ServerPlayer player) {
		if (player.level().getGameRules().get(GameRules.KEEP_INVENTORY)) {
			return true;
		}
		for (String modId : IStillHereConfig.RISK_GRAVE_MODS.get()) {
			if (ModList.get().isLoaded(modId)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Aplica a punição da morte no jogador (o JNPC ao vivo, o JNPC que acabou de reaparecer ou o jogador
	 * que entrou) e deixa o aviso para o jogador.
	 *
	 * @param player o jogador
	 * @param killer quem matou, já em texto (ex.: "Zombie"), para o aviso e o log
	 */
	public static void punish(ServerPlayer player, String killer) {
		RandomSource random = player.getRandom();
		boolean keep = keepsItems(player);
		double wearMin = IStillHereConfig.RISK_DEATH_WEAR_MIN.get();
		double wearMax = Math.max(wearMin, IStillHereConfig.RISK_DEATH_WEAR_MAX.get());
		int worn = 0;
		String bagText;
		if (keep) {
			// Todo item com durabilidade do inventário (inclui armadura e mão secundária: na 26.1.2 o
			// Inventory também cobre os espaços de equipamento).
			Inventory inventory = player.getInventory();
			for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
				worn += wear(inventory.getItem(slot), wearMin + random.nextDouble() * (wearMax - wearMin)) ? 1 : 0;
			}
			ExpeditionBag bag = ExpeditionBag.of(player);
			int xp = (int) Math.floor(bag.xp() * IStillHereConfig.RISK_DEATH_KEEP_XP_FACTOR.get());
			ExpeditionBag.set(player, new ExpeditionBag(bag.items(), xp));
			bagText = "a bolsa ficou inteira, mas o XP dela caiu de " + bag.xp() + " para " + xp;
		} else {
			for (EquipmentSlot slot : EQUIPPED) {
				worn += wear(player.getItemBySlot(slot), wearMin + random.nextDouble() * (wearMax - wearMin)) ? 1 : 0;
			}
			double lossMin = IStillHereConfig.RISK_DEATH_BAG_LOSS_MIN.get();
			double loss = lossMin + random.nextDouble() * (Math.max(lossMin, IStillHereConfig.RISK_DEATH_BAG_LOSS_MAX.get()) - lossMin);
			bagText = loseBag(player, loss, random);
		}
		String reason = keep ? "keepInventory ou lápide" : "sem keepInventory";
		IStillHere.LOGGER.info("JNPC of {} died (killed by {}; {}): {} item(s) worn, {}", player.getPlainTextName(), killer, reason, worn, bagText);
		OwnerNotices.add(player, "Seu JNPC morreu na exploração (morto por " + killer + "). " + capitalize(bagText) + "; "
				+ worn + " item(ns) perderam durabilidade.");
	}

	/**
	 * Tira uma fração da bolsa: de cada pilha, essa fração dos itens (arredondada por sorteio, para
	 * pilhas pequenas também perderem às vezes), e a mesma fração do XP.
	 *
	 * @param player o jogador da bolsa
	 * @param loss   fração perdida (0,6 a 0,8)
	 * @param random sorteio
	 * @return texto do que aconteceu, para o aviso
	 */
	private static String loseBag(ServerPlayer player, double loss, RandomSource random) {
		ExpeditionBag bag = ExpeditionBag.of(player);
		List<ItemStack> kept = new ArrayList<>();
		int before = 0;
		int after = 0;
		for (ItemStack stack : bag.items()) {
			before += stack.getCount();
			double lost = stack.getCount() * loss;
			int lostCount = (int) Math.floor(lost) + (random.nextDouble() < lost - Math.floor(lost) ? 1 : 0);
			ItemStack copy = stack.copy();
			copy.shrink(lostCount);
			if (!copy.isEmpty()) {
				after += copy.getCount();
				kept.add(copy);
			}
		}
		int xp = (int) Math.floor(bag.xp() * (1.0 - loss));
		ExpeditionBag.set(player, new ExpeditionBag(kept, xp));
		return String.format(java.util.Locale.ROOT, "a bolsa perdeu %d%% (itens %d -> %d, XP %d -> %d)",
				Math.round(loss * 100.0), before, after, bag.xp(), xp);
	}

	/**
	 * Gasta uma fração da durabilidade que ainda resta num item, sem quebrá-lo (sobra pelo menos 1).
	 * Usa setDamageValue direto: é uma punição, não um uso, então o encantamento Inquebrável não ajuda.
	 *
	 * @param stack    o item (itens sem durabilidade são ignorados)
	 * @param fraction fração da durabilidade restante a gastar (0,75 a 0,9)
	 * @return {@code true} se o item perdeu durabilidade
	 */
	static boolean wear(ItemStack stack, double fraction) {
		if (stack.isEmpty() || !stack.isDamageableItem()) {
			return false;
		}
		int max = stack.getMaxDamage();
		int remaining = max - stack.getDamageValue();
		int newRemaining = Math.max(1, remaining - Mth.floor(remaining * fraction));
		if (newRemaining >= remaining) {
			return false;
		}
		stack.setDamageValue(max - newRemaining);
		return true;
	}

	/**
	 * "Renasce" o jogador sem morrer: vida, fome e saturação cheias, sem efeitos, sem fogo e sem queda.
	 * O que um renascimento comum daria (o efeito Mau Presságio também sai, sem raid na volta).
	 *
	 * @param player o jogador
	 */
	public static void reviveLikeRespawn(ServerPlayer player) {
		player.removeAllEffects();
		player.setHealth(player.getMaxHealth());
		player.getFoodData().setFoodLevel(FoodConstants.MAX_FOOD);
		player.getFoodData().setSaturation(FoodConstants.START_SATURATION);
		player.getFoodData().exhaustionLevel = 0.0F;
		player.clearFire();
		player.resetFallDistance();
		player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
	}

	/**
	 * Leva o JOGADOR (que acabou de entrar) para a base, como um renascimento. Usado quando ele entra e o
	 * JNPC tinha morrido longe (ele apareceria onde o JNPC saiu do mundo).
	 *
	 * @param player o jogador
	 */
	public static void sendHome(ServerPlayer player) {
		HomePoint home = HomePoint.of(player);
		player.teleport(new TeleportTransition(home.level(), home.position(), net.minecraft.world.phys.Vec3.ZERO, home.yaw(), 0.0F,
				TeleportTransition.DO_NOTHING));
	}

	/**
	 * Nome de um monstro a partir do ID (ex.: minecraft:zombie -> "Zombie"), para o aviso. Usa o nome
	 * do tipo de entidade no idioma do servidor; um ID de mod removido aparece como está.
	 *
	 * @param id o ID do tipo de entidade, ou {@code null}
	 * @return o nome
	 */
	public static String killerName(net.minecraft.resources.@org.jetbrains.annotations.Nullable Identifier id) {
		if (id == null) {
			return "um perigo desconhecido";
		}
		return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(id)
				.map(type -> type.getDescription().getString()).orElse(id.toString());
	}

	/**
	 * Primeira letra maiúscula (o texto da bolsa vira começo de frase no aviso).
	 *
	 * @param text o texto
	 * @return o texto com a primeira letra maiúscula
	 */
	private static String capitalize(String text) {
		return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}
}
