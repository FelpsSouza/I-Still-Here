/*
 * JnpcFoodData.java: a barra de fome do JNPC, congelada na Fase 2.
 *
 * FOME NO MINECRAFT: cada jogador tem um FoodData com três números: fome (0 a 20, a barra de
 * coxinhas), saturação (reserva escondida que se gasta antes da fome) e exaustão (um contador que
 * sobe com esforço: correr, pular, lutar, curar-se; a cada 4 pontos, gasta saturação ou fome).
 *
 * POR QUE CONGELADA: a decisão da Fase 2 (DESIGN.md, "Fome na Fase 2") é que o JNPC ande sem gastar
 * comida, para o dono voltar com a mesma fome. A fome real, com custo por tarefa, vem na Fase 3.
 *
 * Efeito colateral aceito: sem o tick da fome, o JNPC também não regenera vida sozinho
 * (a regeneração natural do jogo depende da fome). Depois de levar dano, ele só se cura com poções
 * ou efeitos. TODO(fase3): trocar por uma barra de fome real (regeneração volta junto).
 *
 * CONEXÕES: criada no construtor do JnpcPlayer, ANTES de o .dat ser lido; assim a fome e a
 * saturação salvas no arquivo do dono são carregadas nela e gravadas de volta sem mudança.
 */
package dev.istillhere.jnpc;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;

/**
 * FoodData que não muda sozinha: nem gasta, nem cura, nem causa dano por fome.
 *
 * <p>Ler e gravar (fome e saturação do .dat) continua funcionando: só o "passar do tempo" é desligado.
 */
public class JnpcFoodData extends FoodData {

	/** Cria a barra com os valores padrão; o load() do jogador troca pelos valores do .dat. */
	public JnpcFoodData() {
		super();
	}

	/**
	 * Chamado pelo jogo a cada tick do jogador (dentro de doTick). Na Fase 2 não faz nada: a fome não
	 * desce, a saturação não é gasta e não há cura nem dano por fome.
	 *
	 * @param player o JNPC
	 */
	@Override
	public void tick(ServerPlayer player) {
		// TODO(fase3): fome real com custo por tarefa (ver DESIGN.md, "Fome e limite de tempo").
	}

	/**
	 * Chamado quando o jogador se esforça (anda, pula, ataca, leva dano). Ignorado na Fase 2, para a
	 * exaustão acumulada não "estourar" de uma vez quando a fome real for ligada.
	 *
	 * @param amount quanto esforço seria somado
	 */
	@Override
	public void addExhaustion(float amount) {
	}
}
