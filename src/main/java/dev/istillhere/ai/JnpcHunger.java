/*
 * JnpcHunger.java: a fome do JNPC. Cobra o custo da atividade atual, faz o JNPC comer a comida do
 * inventário e percebe quando ela acabou ("sem comida").
 *
 * REGRAS (DESIGN.md, "Fome e limite de tempo"):
 *  - custo-base por minuto, além dos gastos normais do jogo: atividade pesada (minerar, coletar,
 *    lutar, colher, caçar) 1 ponto de fome a cada 1,5 min; só andando (patrulhar, seguir, voltar
 *    para casa) 1 ponto a cada 4 min; parado, nada. Config: hunger.work_cost e hunger.walk_cost;
 *  - come da comida que enche MENOS para a que enche MAIS, assim que ela couber inteira na barra
 *    (sem desperdício);
 *  - EXCEÇÃO (decidida no início da Fase 3 em NeoForge): ferido, o JNPC come mesmo desperdiçando um
 *    pouco, até a fome chegar a 18. É com 18 ou mais que o jogo devolve a vida aos poucos; sem isso,
 *    o JNPC com vida baixa ficava preso recuando (pendência da Fase 2);
 *  - SÓ COME EM SEGURANÇA (pedido do usuário em 2026-12-07): fugindo, lutando ou atacado há pouco
 *    (JnpcBrain.isInDanger), espera o perigo passar, a menos que a vida esteja abaixo de
 *    hunger.danger_eat_health (padrão 12 = 6 corações). Aí come para a regeneração voltar e sobreviver.
 *    VIDA ACIMA DE 20 (decisão do usuário em 2026-12-07): o valor da config vale para a vida normal
 *    (20); com corações extras de mods, ele cresce na mesma proporção (ver dangerEatHealth);
 *  - SPICE OF LIFE (Carrot Edition) e outros mods que contam as comidas: o JNPC come chamando direto
 *    o efeito da comida (finishUsingItem), sem o evento LivingEntityUseItemEvent.Finish, que só o
 *    "terminar de usar o item" segurando o botão dispara. Por isso esses mods NÃO veem o que o JNPC
 *    come, como decidido pelo usuário (2026-12-07: a comida do JNPC não entra no diário de comidas);
 *  - MOCHILAS (opção B, Fase 5, etapa 8): sem comida solta no inventário, come a de dentro de itens com
 *    inventário (mochilas de outros mods; ver ContainerFood). "Sem comida" só quando não há nenhuma;
 *  - nunca come os itens da tag i_still_here:jnpc_inedible (maçã dourada, carne podre...);
 *  - "sem comida" = nenhuma comida aceita no inventário e fome até hunger.starving_level (6). Aí o
 *    cérebro troca a tarefa pelo StarvingBehavior (patrulha, parada e saída do servidor).
 *
 * EXAUSTÃO: é o "cansaço" do jogo. Cada 4,0 de exaustão gasta 1 ponto de saturação ou, sem
 * saturação, 1 ponto de fome. Por isso o custo é cobrado em exaustão: 4,0 por "ponto".
 *
 * RELÓGIO DO "SEM COMIDA": conta os ticks desde que a comida acabou e é gravado na ficha do JNPC
 * (JnpcRecord.starvingTicks) a cada segundo. Assim um reinício do servidor, ou a recriação do JNPC
 * depois de uma viagem para casa, continua a contagem de onde parou (decidido na Fase 3 em NeoForge).
 *
 * CONEXÕES: criado e chamado pelo JnpcBrain (tick); lê a config; soma exaustão na JnpcFoodData do
 * JNPC; grava o relógio pelo JnpcManager; o comando /istillhere debug muda a velocidade e a fome.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.jnpc.JnpcManager;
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

	/** De quantos em quantos ticks o JNPC olha o inventário para comer (20 ticks = 1 s). */
	private static final int EAT_CHECK_INTERVAL_TICKS = 20;

	/**
	 * Vida máxima normal de um jogador (10 corações). Os limites de vida da config que são pontos (não
	 * porcentagens), como hunger.danger_eat_health, foram pensados para ela e crescem na mesma proporção
	 * quando a vida máxima é maior (corações extras de mods).
	 */
	private static final float VANILLA_MAX_HEALTH = 20.0F;

	/** Ticks em um minuto (o jogo roda 20 ticks por segundo). */
	private static final double TICKS_PER_MINUTE = 20.0 * 60.0;

	/** Valor do relógio que quer dizer "não está sem comida" (o mesmo da ficha do JNPC). */
	public static final double NOT_STARVING = JnpcRecord.NOT_STARVING;

	/** O JNPC. */
	private final JnpcPlayer jnpc;

	/**
	 * Multiplicador de teste (comando /istillhere debug speed): acelera o gasto de fome e o relógio
	 * do "sem comida". 1 = normal. Não é salvo: volta a 1 quando o JNPC é recriado.
	 */
	private double speed = 1.0;

	/**
	 * Ticks (já multiplicados pela velocidade de teste) desde que a comida acabou, ou
	 * {@link #NOT_STARVING}. Depois que a comida acaba, não volta: o relógio não recomeça nem se o
	 * JNPC achar comida (DESIGN.md: "o relógio de 10 min não recomeça se o JNPC achar comida").
	 */
	private double starvingTicks = NOT_STARVING;

	/** Contador para checar a comida a cada {@link #EAT_CHECK_INTERVAL_TICKS}. */
	private int ticksUntilCheck;

	/**
	 * Cria a fome de um JNPC. Começa "com comida"; o JnpcManager chama {@link #restoreStarving} se a
	 * ficha disser outra coisa.
	 *
	 * @param jnpc o JNPC
	 */
	public JnpcHunger(JnpcPlayer jnpc) {
		this.jnpc = jnpc;
	}

	/**
	 * Roda a cada tick em que o JNPC está acordado, antes do comportamento.
	 *
	 * <p>Ordem: primeiro cobra o custo da atividade; depois, a cada segundo, tenta comer e vê se a
	 * comida acabou. ARMADILHA: a exaustão cobrada aqui só vira perda de fome dentro do
	 * {@code doTick()} (JnpcFoodData), que roda logo depois do cérebro, no mesmo tick.
	 *
	 * @param brain o cérebro (para saber o peso da atividade e avisar o "sem comida")
	 */
	public void tick(JnpcBrain brain) {
		double minutesPerPoint = switch (brain.workload()) {
			case NONE -> 0.0;
			case LIGHT -> IStillHereConfig.HUNGER_WALK_COST.get();
			case HUNT_WAIT -> IStillHereConfig.HUNGER_HUNT_WAIT_COST.get();
			case WORK -> IStillHereConfig.HUNGER_WORK_COST.get();
		};
		if (minutesPerPoint > 0.0) {
			// 4,0 de exaustão = 1 ponto; espalhado por todos os ticks do intervalo configurado.
			float exhaustion = (float) (FoodConstants.EXHAUSTION_DROP / (minutesPerPoint * TICKS_PER_MINUTE) * this.speed);
			this.jnpc.getFoodData().addExhaustion(exhaustion);
		}

		if (this.isStarving()) {
			this.starvingTicks += this.speed;
		}
		if (--this.ticksUntilCheck > 0) {
			return;
		}
		this.ticksUntilCheck = EAT_CHECK_INTERVAL_TICKS;
		if (this.isStarving()) {
			// Uma vez por segundo, grava o relógio na ficha (para reinícios).
			JnpcManager.saveStarvingTicks(this.jnpc, this.starvingTicks);
		}
		int slot = this.findCheapestFood();
		// Só procura nas mochilas quando o inventário não tem comida solta (ela vem primeiro).
		ContainerFood.Entry packed = slot >= 0 ? null : ContainerFood.cheapest(this.jnpc);
		if (slot >= 0 || packed != null) {
			// Em perigo, comer espera (o tempo de comer é tempo sem fugir nem lutar), salvo com a vida baixa.
			if (brain.isInDanger() && this.jnpc.getHealth() >= dangerEatHealth(this.jnpc)) {
				return;
			}
			if (slot >= 0) {
				this.tryEat(slot);
			} else {
				this.tryEatPacked(packed);
			}
		} else if (!this.isStarving() && this.jnpc.getFoodData().getFoodLevel() <= IStillHereConfig.HUNGER_STARVING_LEVEL.get()) {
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
	 * <p>COMPONENTES: os itens guardam suas propriedades em "componentes" (dados com nome). Um item
	 * é comida se tem o componente FOOD (quanto enche) e o CONSUMABLE (como é consumido). Comidas de
	 * outros mods seguem a mesma regra, sem lista fixa no código. Comida que não enche nada
	 * (nutrition 0) é ignorada, senão o JNPC comeria sem parar.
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
	 * A vida abaixo da qual o JNPC come mesmo em perigo, já ajustada à vida máxima dele.
	 *
	 * <p>A config (hunger.danger_eat_health, padrão 12 = 6 corações) vale para a vida normal de 20.
	 * Com corações extras (Baubley Heart Canisters, Apotheosis...), o limite sobe na mesma proporção
	 * (decisão do usuário em 2026-12-07: "proporcionalmente de 6 e 20"). Ex.: vida máxima 40 = come em
	 * perigo abaixo de 24 (12 corações). Com vida máxima menor que 20, o limite desce do mesmo jeito.
	 *
	 * @param jnpc o JNPC
	 * @return o limite, em pontos de vida
	 */
	public static float dangerEatHealth(JnpcPlayer jnpc) {
		return (float) (IStillHereConfig.HUNGER_DANGER_EAT_HEALTH.get() * jnpc.getMaxHealth() / VANILLA_MAX_HEALTH);
	}

	/**
	 * Come a comida do espaço indicado, se for a hora (ver as regras no topo do arquivo).
	 *
	 * <p>Usa o mesmo método que o jogo usa quando um jogador termina de comer
	 * ({@code finishUsingItem}): soma fome e saturação, aplica os efeitos da comida, toca o som e
	 * gasta 1 unidade. Se sobrar um recipiente (a tigela do ensopado), ele volta no mesmo espaço,
	 * como acontece com o jogador.
	 *
	 * @param slot o espaço do inventário
	 */
	private void tryEat(int slot) {
		Inventory inventory = this.jnpc.getInventory();
		ItemStack stack = inventory.getItem(slot);
		FoodData food = this.jnpc.getFoodData();
		int room = FoodConstants.MAX_FOOD - food.getFoodLevel();
		boolean fits = stack.get(DataComponents.FOOD).nutrition() <= room;
		// Ferido e abaixo de 18 (FoodConstants.HEAL_LEVEL): come mesmo que sobre um pouco, para a
		// regeneração do jogo voltar a funcionar.
		boolean needsToHeal = this.jnpc.isHurt() && food.getFoodLevel() < FoodConstants.HEAL_LEVEL;
		if (!fits && !needsToHeal) {
			return; // ainda não cabe inteira: espera a fome cair mais (sem desperdício)
		}
		String name = stack.getHoverName().getString();
		ItemStack result = stack.finishUsingItem(this.jnpc.level(), this.jnpc);
		if (result != stack) {
			inventory.setItem(slot, result);
		}
		IStillHere.LOGGER.info("JNPC of {} ate {} (hunger now {}{})", this.jnpc.getPlainTextName(), name,
				food.getFoodLevel(), fits ? "" : ", eaten early to heal");
		dev.istillhere.jnpc.ActivityLog.add(this.jnpc.getUUID(), "eat:" + name, "comeu " + name);
	}

	/**
	 * Como {@link #tryEat}, para uma comida de dentro de uma mochila (ContainerFood): tira uma unidade da
	 * mochila e a come pelo mesmo método do jogo. O recipiente que sobra (a tigela do ensopado) vai para
	 * o inventário ou, sem espaço, para o chão aos pés do JNPC.
	 *
	 * @param entry a comida
	 */
	private void tryEatPacked(ContainerFood.Entry entry) {
		FoodData food = this.jnpc.getFoodData();
		boolean fits = entry.food().nutrition() <= FoodConstants.MAX_FOOD - food.getFoodLevel();
		boolean needsToHeal = this.jnpc.isHurt() && food.getFoodLevel() < FoodConstants.HEAL_LEVEL;
		if (!fits && !needsToHeal) {
			return;
		}
		ItemStack one = ContainerFood.takeOne(this.jnpc, entry.inventorySlot(), entry.index(), entry.resource());
		if (one.isEmpty()) {
			return; // a mochila mudou: tenta de novo no próximo segundo
		}
		String name = one.getHoverName().getString();
		ItemStack leftover = one.finishUsingItem(this.jnpc.level(), this.jnpc);
		if (!leftover.isEmpty() && !this.jnpc.getInventory().add(leftover)) {
			this.jnpc.drop(leftover, false);
		}
		IStillHere.LOGGER.info("JNPC of {} ate {} from a container item in slot {} (hunger now {}{})", this.jnpc.getPlainTextName(),
				name, entry.inventorySlot(), food.getFoodLevel(), fits ? "" : ", eaten early to heal");
		dev.istillhere.jnpc.ActivityLog.add(this.jnpc.getUUID(), "eat:" + name, "comeu " + name + " (de dentro de uma mochila)");
	}

	/**
	 * Marca "sem comida" e avisa o cérebro, que troca a tarefa pelo StarvingBehavior.
	 * Também usado pelo comando /istillhere debug starve.
	 *
	 * @param brain o cérebro
	 */
	public void startStarving(JnpcBrain brain) {
		if (this.isStarving()) {
			return;
		}
		this.starvingTicks = 0.0;
		JnpcManager.saveStarvingTicks(this.jnpc, this.starvingTicks);
		IStillHere.LOGGER.info("JNPC of {} has no food left (hunger {})", this.jnpc.getPlainTextName(),
				this.jnpc.getFoodData().getFoodLevel());
		brain.onStarving();
	}

	/**
	 * Retoma o relógio do "sem comida" gravado na ficha. Chamado pelo JnpcManager ao recriar o JNPC
	 * (reinício ou fim de viagem), ANTES de o cérebro escolher a tarefa.
	 *
	 * @param ticks o valor da ficha ({@link #NOT_STARVING} = com comida)
	 */
	public void restoreStarving(double ticks) {
		this.starvingTicks = ticks;
	}

	/** @return {@code true} se a comida acabou */
	public boolean isStarving() {
		return this.starvingTicks >= 0.0;
	}

	/** @return minutos (na velocidade de teste) desde que a comida acabou; 0 se ainda há comida */
	public double starvingMinutes() {
		return Math.max(0.0, this.starvingTicks) / TICKS_PER_MINUTE;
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

	/**
	 * Texto curto para o /istillhere list.
	 *
	 * @return ex.: "fome 14" ou "fome 6, sem comida há 3 min"
	 */
	public String describe() {
		String text = "fome " + this.jnpc.getFoodData().getFoodLevel();
		if (this.isStarving()) {
			text += ", sem comida há " + (long) this.starvingMinutes() + " min";
		}
		return text;
	}
}
