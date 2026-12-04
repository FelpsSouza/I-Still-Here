/*
 * ARQUIVO: IStillHereConfig.java
 * PAPEL NO MOD: os números que o host do servidor pode ajustar (limites, tempos, distâncias).
 *
 * Princípio do projeto: "tudo que for percentual ou limite deve ser configurável pelo host". Cada
 * campo abaixo tem um valor padrão. Na etapa 8 da Fase 2 este arquivo passa a ser lido de
 * config/i_still_here.json (ver load()).
 *
 * CONEXÕES: lido por TaskParser (raio), pelos comportamentos do JNPC (seguir, viagem) e pelo
 * JnpcManager (viagem para casa).
 */
package dev.istillhere.config;

import java.util.List;

/**
 * Configuração do servidor. Os campos são públicos e simples porque a biblioteca que lê o JSON
 * (Gson) preenche os campos pelo nome: o nome do campo é a chave no arquivo.
 */
public class IStillHereConfig {

	/** A configuração em uso. Começa com os padrões; trocada ao ler o arquivo. */
	private static IStillHereConfig current = new IStillHereConfig();

	/**
	 * Dimensões para onde o JNPC pode seguir alguém (pelo portal do Nether). Qualquer outra
	 * (o End, dimensões de outros mods) faz o JNPC desistir. Padrão: mundo normal e Nether.
	 */
	public List<String> followDimensions = List.of("minecraft:overworld", "minecraft:the_nether");

	/** Raio da patrulha quando a linha do livro não diz o número ("patrulhar"). Em blocos. */
	public int defaultPatrolRadius = 16;

	/** Maior raio de patrulha aceito. Um número maior no livro é reduzido a este, com aviso. */
	public int maxPatrolRadius = 64;

	/** "Seguir" só começa se o alvo estiver a até esta distância do JNPC (blocos, mesma dimensão). */
	public double followStartDistance = 48.0;

	/**
	 * Durante o "seguir", se o alvo ficar mais longe que isto (correu, voou, foi teleportado),
	 * o JNPC desiste. Em blocos.
	 */
	public double followLoseDistance = 64.0;

	/** Tempo máximo para o JNPC chegar ao portal por onde o alvo passou. Em segundos. */
	public int portalTimeoutSeconds = 10;

	/**
	 * Distância (blocos) da base acima da qual o JNPC não anda até ela: faz a "viagem para casa".
	 * Em outra dimensão, sempre viaja.
	 */
	public double homeWalkDistance = 64.0;

	/** Um jogador real a até esta distância (blocos) conta como "por perto" na viagem para casa. */
	public double nearbyPlayerDistance = 48.0;

	/**
	 * Na viagem para casa, se ainda houver alguém por perto depois deste tempo andando, o JNPC
	 * some assim mesmo. Em segundos.
	 */
	public int vanishTimeoutSeconds = 60;

	/**
	 * Velocidade usada para calcular quanto tempo dura a viagem para casa, em blocos por segundo.
	 * 4.317 é a velocidade de um jogador andando (sem correr) no jogo.
	 */
	public double travelSpeedBlocksPerSecond = 4.317;

	/** @return a configuração em uso */
	public static IStillHereConfig get() {
		return current;
	}
}
