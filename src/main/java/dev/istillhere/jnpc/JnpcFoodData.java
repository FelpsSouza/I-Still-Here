/*
 * ARQUIVO: JnpcFoodData.java
 * PAPEL NO MOD: a barra de fome do JNPC a partir da Fase 3. Substitui a FrozenFoodData da Fase 2.
 *
 * Todo jogador tem um objeto FoodData (classe do jogo) que guarda a fome (0 a 20), a saturação e
 * a exaustão. A cada tick, a exaustão acumulada vira perda de saturação e depois de fome
 * (4,0 de exaustão = 1 ponto), e a barra cheia regenera vida. Na Fase 3 o JNPC gasta comida de
 * verdade, então esta classe deixa o jogo fazer tudo isso normalmente, com UMA diferença:
 *
 * PISO DE FOME (decidido na Fase 3): a fome nunca desce abaixo de "starvingFoodLevel" (config,
 * padrão 6), para o dono não voltar morrendo de fome. Se o dono já deslogou com menos que isso,
 * a fome fica onde estava (o piso nunca DÁ comida, só impede de perder mais).
 *
 * COMO FUNCIONA: o JnpcPlayer troca o FoodData padrão por este no construtor, ANTES de ler o
 * arquivo do jogador. Assim o jogo lê a fome salva para dentro deste objeto e grava de volta os
 * números atualizados quando o JNPC sai.
 *
 * CONEXÕES: criado em JnpcPlayer (construtor). O gasto por tarefa e o "comer" ficam em JnpcHunger.
 */
package dev.istillhere.jnpc;

import dev.istillhere.config.IStillHereConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;

/**
 * FoodData normal do jogo, mas com um piso: a fome do JNPC não cai abaixo de
 * {@code starvingFoodLevel} (config).
 */
public class JnpcFoodData extends FoodData {

	/**
	 * Cria a barra de fome. Os valores iniciais (20 de fome) são trocados logo depois, quando o
	 * jogo lê o arquivo do jogador ({@code readAdditionalSaveData}, herdado de FoodData).
	 */
	public JnpcFoodData() {
		super();
	}

	/**
	 * Roda a cada tick em que o JNPC está ativo (chamado pelo jogo dentro de {@code doTick()}).
	 * Faz o mesmo que o jogo e depois aplica o piso.
	 *
	 * <p>O piso é o MENOR entre o valor da config e a fome de antes deste tick: se o dono saiu
	 * com 3 de fome, o piso vira 3 (nunca sobe a fome de graça).
	 *
	 * @param player o jogador dono da barra (o JNPC)
	 */
	@Override
	public void tick(ServerPlayer player) {
		int before = this.getFoodLevel();
		super.tick(player);
		int floor = Math.min(before, IStillHereConfig.get().starvingFoodLevel);
		if (this.getFoodLevel() < floor) {
			this.setFoodLevel(floor);
		}
	}
}
