/*
 * ARQUIVO: FrozenFoodData.java
 * PAPEL NO MOD: a "barra de fome congelada" do JNPC na Fase 2.
 *
 * Todo jogador tem um objeto FoodData (classe do jogo) que guarda a fome, a saturação e a exaustão,
 * e que a cada tick gasta fome e regenera vida. Na Fase 2 o JNPC anda (patrulha, segue), mas a
 * regra decidida é que ele NÃO gasta comida: o dono precisa voltar com a fome idêntica.
 *
 * COMO FUNCIONA: o JnpcPlayer troca o FoodData padrão por este, no construtor, ANTES de ler o
 * arquivo do jogador. Assim o jogo lê a fome salva para dentro deste objeto, e grava de volta os
 * mesmos números quando o JNPC sai. Os métodos que mudariam a fome sozinhos não fazem nada.
 *
 * CONEXÕES: criado em JnpcPlayer (construtor). TODO(fase3): consumo real de comida por tarefa.
 */
package dev.istillhere.jnpc;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;

/**
 * FoodData que nunca muda sozinho: sem gasto de fome por andar ou pular e sem regeneração de vida
 * pela comida.
 */
public class FrozenFoodData extends FoodData {

	/**
	 * Cria a barra de fome. Os valores iniciais (20 de fome) são trocados logo depois, quando o
	 * jogo lê o arquivo do jogador ({@code readAdditionalSaveData}, herdado de FoodData).
	 */
	public FrozenFoodData() {
		super();
	}

	/**
	 * No jogo normal, roda a cada tick: transforma exaustão em perda de fome e cura vida quando a
	 * barra está cheia. Aqui não faz nada (fome congelada).
	 *
	 * @param player o jogador dono da barra (o JNPC)
	 */
	@Override
	public void tick(ServerPlayer player) {
		// Intencionalmente vazio. TODO(fase3): gastar comida conforme a tarefa.
	}

	/**
	 * No jogo normal, soma "cansaço" (andar, pular, quebrar blocos), que depois vira perda de fome.
	 * Aqui é ignorado, senão a exaustão acumulada seria salva no arquivo do jogador.
	 *
	 * @param amount quanto de exaustão seria somado
	 */
	@Override
	public void addExhaustion(float amount) {
		// Intencionalmente vazio. TODO(fase3): custo de exaustão por tarefa.
	}
}
