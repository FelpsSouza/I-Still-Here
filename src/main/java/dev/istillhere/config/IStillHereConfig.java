/*
 * ARQUIVO: IStillHereConfig.java
 * PAPEL NO MOD: os números que o host do servidor pode ajustar (limites, tempos, distâncias).
 *
 * Princípio do projeto: "tudo que for percentual ou limite deve ser configurável pelo host". Cada
 * campo abaixo tem um valor padrão. O arquivo fica em config/i_still_here.json (na pasta do
 * servidor) e é lido uma vez, quando o mod carrega (load()). Para mudar um valor: pare o servidor,
 * edite o arquivo e ligue de novo. Se o arquivo não existir, ele é criado com os padrões.
 *
 * JSON: formato de texto com chaves e valores, ex.: { "maxPatrolRadius": 64 }. Não aceita
 * comentários; a explicação de cada chave está aqui e no GUIA_DO_CODIGO.md.
 *
 * CONEXÕES: lido por TaskParser (raio), pelos comportamentos do JNPC (seguir, viagem) e pelo
 * JnpcManager (viagem para casa).
 */
package dev.istillhere.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.istillhere.IStillHere;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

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

	/** Nome do arquivo dentro da pasta config/. */
	private static final String FILE_NAME = IStillHere.MOD_ID + ".json";

	/**
	 * Gson: biblioteca do Google (já vem com o Minecraft) que converte objetos Java em JSON e de
	 * volta. setPrettyPrinting = grava com quebras de linha, fácil de ler e editar.
	 */
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** @return a configuração em uso */
	public static IStillHereConfig get() {
		return current;
	}

	/**
	 * Lê config/i_still_here.json. Chamado uma vez em IStillHere.onInitialize.
	 *
	 * <p>O que pode dar errado e o que acontece:
	 * <ul>
	 *   <li>Arquivo não existe: usa os padrões e cria o arquivo com eles.</li>
	 *   <li>JSON quebrado (vírgula sobrando, aspas...): avisa no log e usa os padrões. O arquivo NÃO
	 *       é sobrescrito, para o host poder corrigir o que escreveu.</li>
	 *   <li>Chave faltando: aquele campo fica com o padrão. Depois da leitura o arquivo é regravado
	 *       com todas as chaves, para o host ver as que faltavam.</li>
	 *   <li>Valor fora do razoável (negativo, zero): corrigido em sanitize(), com aviso no log.</li>
	 * </ul>
	 */
	public static void load() {
		Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
		IStillHereConfig loaded = new IStillHereConfig();
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				IStillHereConfig fromFile = GSON.fromJson(reader, IStillHereConfig.class);
				if (fromFile != null) {
					loaded = fromFile;
				}
			} catch (IOException | JsonParseException e) {
				IStillHere.LOGGER.error("Could not read {}; using default settings", path, e);
				current = new IStillHereConfig();
				return;
			}
		}
		loaded.sanitize();
		current = loaded;
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(loaded, writer);
			}
		} catch (IOException e) {
			IStillHere.LOGGER.warn("Could not write {}", path, e);
		}
		IStillHere.LOGGER.info("Settings loaded from {}", path);
	}

	/**
	 * Corrige valores impossíveis para que o mod nunca quebre por causa da config.
	 * Cada correção vira um aviso no log.
	 */
	private void sanitize() {
		if (this.followDimensions == null) {
			this.followDimensions = List.of("minecraft:overworld", "minecraft:the_nether");
		}
		if (this.maxPatrolRadius < 2) {
			IStillHere.LOGGER.warn("maxPatrolRadius must be at least 2; using 2");
			this.maxPatrolRadius = 2;
		}
		if (this.defaultPatrolRadius < 2 || this.defaultPatrolRadius > this.maxPatrolRadius) {
			int fixed = Math.max(2, Math.min(this.defaultPatrolRadius, this.maxPatrolRadius));
			IStillHere.LOGGER.warn("defaultPatrolRadius must be between 2 and maxPatrolRadius; using {}", fixed);
			this.defaultPatrolRadius = fixed;
		}
		this.followStartDistance = positive("followStartDistance", this.followStartDistance, 48.0);
		this.followLoseDistance = positive("followLoseDistance", this.followLoseDistance, 64.0);
		this.homeWalkDistance = positive("homeWalkDistance", this.homeWalkDistance, 64.0);
		this.nearbyPlayerDistance = positive("nearbyPlayerDistance", this.nearbyPlayerDistance, 48.0);
		this.travelSpeedBlocksPerSecond = positive("travelSpeedBlocksPerSecond", this.travelSpeedBlocksPerSecond, 4.317);
		if (this.portalTimeoutSeconds < 1) {
			IStillHere.LOGGER.warn("portalTimeoutSeconds must be at least 1; using 10");
			this.portalTimeoutSeconds = 10;
		}
		if (this.vanishTimeoutSeconds < 0) {
			IStillHere.LOGGER.warn("vanishTimeoutSeconds cannot be negative; using 60");
			this.vanishTimeoutSeconds = 60;
		}
	}

	/**
	 * @param name     nome da chave (para o aviso)
	 * @param value    valor lido
	 * @param fallback valor padrão
	 * @return o valor, se for maior que zero; senão o padrão (com aviso no log)
	 */
	private static double positive(String name, double value, double fallback) {
		if (value > 0.0) {
			return value;
		}
		IStillHere.LOGGER.warn("{} must be greater than zero; using {}", name, fallback);
		return fallback;
	}
}
