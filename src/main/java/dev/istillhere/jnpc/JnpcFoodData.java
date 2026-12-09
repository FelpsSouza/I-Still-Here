/*
 * JnpcFoodData.java: a barra de fome do JNPC (fome real, desde a Fase 3).
 *
 * FOME NO MINECRAFT: cada jogador tem um FoodData com três números: fome (0 a 20, a barra de
 * coxinhas), saturação (reserva escondida que se gasta antes da fome) e exaustão (um contador que
 * sobe com esforço: correr, pular, lutar, curar-se; a cada 4 pontos, gasta saturação ou fome).
 * A vida volta sozinha só com a fome em 18 ou mais (FoodData.tick, na 26.1.2): é a "regeneração".
 *
 * O QUE ESTA CLASSE MUDA: quase nada. A barra é a do jogo (gasta, regenera, lê e grava no .dat do
 * jogador). A única diferença é o PISO: a fome do JNPC nunca desce abaixo de hunger.starving_level
 * (padrão 6), a regra do "sem comida" (DESIGN.md, "Piso da fome"). Assim o JNPC nunca morre de fome
 * e o jogador volta com a fome em, no mínimo, 6.
 *
 * Na Fase 2 esta classe "congelava" a fome (o JNPC andava sem gastar comida e sem regenerar vida).
 *
 * CONEXÕES: criada no construtor do JnpcPlayer, ANTES de o .dat ser lido; assim a fome e a
 * saturação salvas no arquivo do jogador são carregadas nela. O custo por tarefa e o comer ficam no
 * JnpcHunger (pacote ai), que soma exaustão nesta barra.
 */
package dev.istillhere.jnpc;

import dev.istillhere.config.IStillHereConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;

/**
 * FoodData normal do jogo, com um piso: a fome do JNPC não desce abaixo do "sem comida".
 */
public class JnpcFoodData extends FoodData {

	/** Cria a barra com os valores padrão; o load() do jogador troca pelos valores do .dat. */
	public JnpcFoodData() {
		super();
	}

	/**
	 * Chamado pelo jogo a cada tick do jogador (dentro de {@code doTick()}, que o JnpcPlayer só roda
	 * quando está "acordado"). Faz o mesmo que o jogo (gastar, regenerar vida) e depois aplica o piso.
	 *
	 * <p>O piso é o MENOR entre o valor da config e a fome de antes deste tick: se o jogador saiu com 3
	 * de fome, o piso vira 3 (nunca sobe a fome de graça). Com fome no piso e sem saturação, o jogo
	 * ainda poderia causar dano por fome só com fome 0; como o piso padrão é 6, isso não acontece.
	 *
	 * @param player o jogador jogador da barra (o JNPC)
	 */
	@Override
	public void tick(ServerPlayer player) {
		int before = this.getFoodLevel();
		super.tick(player);
		int floor = Math.min(before, IStillHereConfig.HUNGER_STARVING_LEVEL.get());
		if (this.getFoodLevel() < floor) {
			this.setFoodLevel(floor);
		}
	}
}
