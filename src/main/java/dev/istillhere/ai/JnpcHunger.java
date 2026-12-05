/*
 * ARQUIVO: JnpcHunger.java
 * PAPEL NO MOD: a fome do JNPC na Fase 3: cobra o custo de cada tarefa, faz o JNPC comer a comida
 * do inventário e percebe quando ela acabou ("sem comida").
 *
 * REGRAS (decididas na Fase 3, ver DESIGN.md "Fome e limite de tempo"):
 *  - Custo-base por minuto, além dos gastos normais do jogo: tarefas pesadas (minerar, coletar)
 *    1 ponto de fome a cada 1,5 min; leves (patrulhar, seguir) 1 ponto a cada 4 min. Config.
 *  - Come assim que a comida couber inteira na barra (sem desperdício), da que enche menos para a
 *    que enche mais.
 *  - Nunca come os itens da tag "i_still_here:jnpc_inedible" (maçã dourada, carne podre...).
 *  - "Sem comida" = nenhuma comida no inventário e fome menor ou igual a "starvingFoodLevel" (6).
 *    Aí o cérebro troca tudo pelo StarvingBehavior (patrulha, parada e saída do servidor).
 *
 * EXAUSTÃO: é o "cansaço" do jogo. Cada 4,0 de exaustão gasta 1 ponto de saturação ou, sem
 * saturação, 1 ponto de fome. Por isso o custo é cobrado em exaustão: 4,0 por "ponto".
 *
 * CONEXÕES: criado e chamado pelo JnpcBrain (tick); lê a config; usa a JnpcFoodData do JNPC.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Fome, comida e "sem comida" de um JNPC.
 */
public class JnpcHunger {

	/**
	 * TAG: uma lista com nome, definida em arquivo JSON de datapack, que agrupa itens ou blocos.
	 * Esta é a lista de comidas que o JNPC nunca come. O arquivo está em
	 * resources/data/i_still_here/tags/item/jnpc_inedible.json; um datapack do servidor pode
	 * acrescentar ou tirar itens sem recompilar o mod.
	 */
	public static final TagKey<Item> INEDIBLE = TagKey.create(Registries.ITEM,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_inedible"));

	/** De quantos em quantos ticks o JNPC olha o inventário para comer. 20 ticks = 1 s. */
	private static final int EAT_CHECK_INTERVAL_TICKS = 20;

	/** Ticks em um minuto (o jogo roda 20 ticks por segundo). */
	private static final double TICKS_PER_MINUTE = 20.0 * 60.0;

	/** O JNPC. */
	private final JnpcPlayer jnpc;

	/**
	 * Multiplicador de teste (comando /istillhere debug speed): acelera o gasto de fome e os tempos
	 * do "sem comida". 1 = normal. Não é salvo: volta a 1 quando o JNPC é recriado.
	 */
	private double speed = 1.0;

	/** {@code true} depois que a comida acabou. Não volta a {@code false}: o JNPC não acha comida. */
	private boolean starving;

	/** Ticks (já multiplicados pela velocidade de teste) desde que a comida acabou. */
	private double starvingTicks;

	/** Contador para checar a comida a cada {@link #EAT_CHECK_INTERVAL_TICKS}. */
	private int ticksUntilCheck;

	/**
	 * @param jnpc o JNPC
	 */
	public JnpcHunger(JnpcPlayer jnpc) {
		this.jnpc = jnpc;
	}

	/**
	 * Roda a cada tick em que o JNPC está ativo, antes do comportamento.
	 *
	 * <p>Ordem: primeiro cobra o custo da tarefa atual; depois, a cada segundo, tenta comer e vê se
	 * a comida acabou. A exaustão cobrada aqui só vira perda de fome dentro do {@code doTick()}
	 * (JnpcFoodData), que roda logo depois do cérebro.
	 *
	 * @param brain o cérebro (para saber o peso do comportamento e avisar o "sem comida")
	 */
	public void tick(JnpcBrain brain) {
		IStillHereConfig config = IStillHereConfig.get();
		double minutesPerPoint = switch (brain.workload()) {
			case NONE -> 0.0;
			case LIGHT -> config.lightMinutesPerHungerPoint;
			case WORK -> config.workMinutesPerHungerPoint;
		};
		if (minutesPerPoint > 0.0) {
			float exhaustion = (float) (FoodConstants.EXHAUSTION_DROP / (minutesPerPoint * TICKS_PER_MINUTE) * this.speed);
			this.jnpc.getFoodData().addExhaustion(exhaustion);
		}

		if (this.starving) {
			this.starvingTicks += this.speed;
			return;
		}
		if (--this.ticksUntilCheck > 0) {
			return;
		}
		this.ticksUntilCheck = EAT_CHECK_INTERVAL_TICKS;
		int slot = this.findCheapestFood();
		FoodData food = this.jnpc.getFoodData();
		if (slot >= 0) {
			this.tryEat(slot);
		} else if (food.getFoodLevel() <= config.starvingFoodLevel) {
			this.startStarving(brain);
		}
	}

	/**
	 * Procura no inventário a comida que enche MENOS a barra (menor "nutrition").
	 *
	 * @return o índice do espaço do inventário, ou -1 se não há comida que o JNPC aceite
	 */
	private int findCheapestFood() {
		Inventory inventory = this.jnpc.getInventory();
		int bestSlot = -1;
		int bestNutrition = Integer.MAX_VALUE;
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!isEdible(stack)) {
				continue;
			}
			int nutrition = stack.get(DataComponents.FOOD).nutrition();
			if (nutrition < bestNutrition) {
				bestNutrition = nutrition;
				bestSlot = slot;
			}
		}
		return bestSlot;
	}

	/**
	 * Diz se o JNPC aceita comer este item.
	 *
	 * <p>COMPONENTES: desde a 1.20.5 os itens guardam suas propriedades em "componentes" (dados
	 * com nome). Um item é comida se tem o componente FOOD (quanto enche) e o CONSUMABLE (como é
	 * consumido). Comidas de outros mods seguem a mesma regra, sem lista fixa no código.
	 * Comida que não enche nada (nutrition 0) é ignorada, senão o JNPC comeria sem parar.
	 *
	 * @param stack o item
	 * @return {@code true} se é comida, enche algo e não está na tag de exclusão
	 */
	public static boolean isEdible(ItemStack stack) {
		if (stack.isEmpty() || stack.is(INEDIBLE) || !stack.has(DataComponents.CONSUMABLE)) {
			return false;
		}
		FoodProperties food = stack.get(DataComponents.FOOD);
		return food != null && food.nutrition() > 0;
	}

	/**
	 * Come a comida do espaço indicado, se ela couber inteira na barra.
	 *
	 * <p>Usa o mesmo método que o jogo usa quando um jogador termina de comer
	 * ({@code finishUsingItem}): soma fome e saturação, aplica os efeitos da comida, toca o som e
	 * gasta 1 unidade. Se sobrar um recipiente (a tigela do ensopado), ele é devolvido no mesmo
	 * espaço, como acontece com o jogador.
	 *
	 * @param slot o espaço do inventário
	 */
	private void tryEat(int slot) {
		Inventory inventory = this.jnpc.getInventory();
		ItemStack stack = inventory.getItem(slot);
		int room = FoodConstants.MAX_FOOD - this.jnpc.getFoodData().getFoodLevel();
		if (stack.get(DataComponents.FOOD).nutrition() > room) {
			return; // ainda não cabe inteira: espera a fome cair mais (sem desperdício)
		}
		String name = stack.getHoverName().getString();
		ItemStack result = stack.finishUsingItem(this.jnpc.level(), this.jnpc);
		if (result != stack) {
			inventory.setItem(slot, result);
		}
		IStillHere.LOGGER.info("JNPC of {} ate {} (hunger now {})", this.jnpc.getPlainTextName(), name,
				this.jnpc.getFoodData().getFoodLevel());
	}

	/**
	 * Marca "sem comida" e avisa o cérebro, que troca a tarefa pelo StarvingBehavior.
	 *
	 * @param brain o cérebro
	 */
	public void startStarving(JnpcBrain brain) {
		if (this.starving) {
			return;
		}
		this.starving = true;
		this.starvingTicks = 0.0;
		IStillHere.LOGGER.info("JNPC of {} has no food left (hunger {})", this.jnpc.getPlainTextName(),
				this.jnpc.getFoodData().getFoodLevel());
		brain.onStarving();
	}

	/** @return {@code true} se a comida acabou */
	public boolean isStarving() {
		return this.starving;
	}

	/** @return minutos (na velocidade de teste) desde que a comida acabou */
	public double starvingMinutes() {
		return this.starvingTicks / TICKS_PER_MINUTE;
	}

	/** @return o multiplicador de teste (1 = normal) */
	public double speed() {
		return this.speed;
	}

	/**
	 * Muda o multiplicador de teste (comando /istillhere debug speed).
	 *
	 * @param speed o novo multiplicador (maior que zero)
	 */
	public void setSpeed(double speed) {
		this.speed = speed;
	}
}
