/*
 * ARQUIVO: IStillHereConfig.java
 * PAPEL NO MOD: os números que o host do servidor pode ajustar (limites, tempos, distâncias).
 *
 * Princípio do projeto: "tudo que for percentual ou limite deve ser configurável pelo host". Cada
 * campo abaixo tem um valor padrão. O arquivo fica em config/i_still_here.json (na pasta do
 * servidor) e é lido uma vez, quando o mod carrega (load()). Para mudar um valor: pare o servidor,
 * edite o arquivo e ligue de novo. Se o arquivo não existir, ele é criado com os padrões.
 *
 * JSON: formato de texto com chaves e valores, ex.: { "maxPatrolRadius": 64 }. O JSON puro não
 * aceita comentários, mas o leitor do mod é "tolerante" (lenient) e aceita linhas começando com
 * "//". Desde a Fase 3 o mod grava o arquivo com um comentário em português acima de cada chave
 * (textos em COMMENTS), para o host entender o que muda sem abrir o código. Cuidado: comentários
 * escritos à mão pelo host são substituídos pelos do mod quando o arquivo é regravado.
 *
 * CONEXÕES: lido por TaskParser (raio), pelos comportamentos do JNPC (seguir, viagem, sem comida),
 * pelo JnpcHunger e pela JnpcFoodData (fome) e pelo JnpcManager (viagem para casa, saída por fome).
 */
package dev.istillhere.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import dev.istillhere.IStillHere;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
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

	// ------------------------------------------------------------------------------------------
	// Fase 3: fome
	// ------------------------------------------------------------------------------------------

	/**
	 * Tarefas pesadas (minerar, coletar): quantos minutos para gastar 1 ponto de fome (ou de
	 * saturação, que acaba antes). Padrão 1,5: um bife dura cerca de 30 min. Decidido na Fase 3.
	 */
	public double workMinutesPerHungerPoint = 1.5;

	/**
	 * Tarefas leves (patrulhar, seguir, voltar para casa): minutos por ponto de fome.
	 * Padrão 4: um bife dura cerca de 1h20. Decidido na Fase 3.
	 */
	public double lightMinutesPerHungerPoint = 4.0;

	/**
	 * Fome (0 a 20) em que o JNPC sem comida no inventário entra no "sem comida". Também é o piso:
	 * a fome do JNPC nunca desce abaixo disto. Padrão 6 (abaixo disso um jogador não corre).
	 */
	public int starvingFoodLevel = 6;

	/** Sem comida: minutos patrulhando em volta da base antes de parar. Padrão 10. */
	public double starvingPatrolMinutes = 10.0;

	/** Sem comida: minutos parado depois da patrulha, antes de sair do servidor de vez. Padrão 2. */
	public double starvingIdleMinutes = 2.0;

	/**
	 * Mensagens que o JNPC fala no chat ao sair do servidor por fome (uma sorteada). Lista vazia =
	 * sai em silêncio.
	 */
	public List<String> starvationMessages = defaultStarvationMessages();

	// ------------------------------------------------------------------------------------------
	// Fase 3: bolsa de expedição
	// ------------------------------------------------------------------------------------------

	/**
	 * Quantos espaços (pilhas) cabem na bolsa de expedição. Padrão 27, como um baú. O que não couber
	 * cai no chão onde o JNPC quebrou o bloco.
	 */
	public int bagSlots = 27;

	/**
	 * Raio (blocos) em volta do dono onde o baú de sobra pode aparecer no login, quando a bolsa
	 * não cabe no inventário. Padrão 5. Sem lugar livre no raio, a sobra cai aos pés do dono.
	 */
	public int overflowChestRadius = 5;

	// ------------------------------------------------------------------------------------------
	// Fase 3: quebrar blocos
	// ------------------------------------------------------------------------------------------

	/**
	 * O JNPC não usa uma ferramenta com durabilidade restante menor ou igual a este número, para
	 * nunca quebrar a ferramenta do dono. Padrão 10.
	 */
	public int toolMinDurability = 10;

	// ------------------------------------------------------------------------------------------
	// Fase 3: minerar e coletar
	// ------------------------------------------------------------------------------------------

	/** Raio (blocos, em volta da base) de "minerar"/"coletar" quando a linha do livro não diz o número. */
	public int defaultGatherRadius = 16;

	/**
	 * Maior raio de "minerar"/"coletar" aceito. Um número maior no livro é reduzido a este, com aviso.
	 * Cuidado: o JNPC examina um cubo com este raio (para cima e para baixo também), então dobrar o
	 * raio multiplica por 8 os blocos examinados.
	 */
	public int maxGatherRadius = 32;

	/**
	 * Comentário gravado acima de cada chave no arquivo da config. A chave do mapa é o nome do
	 * campo. Campo novo sem comentário aqui é gravado sem comentário (não quebra nada).
	 */
	private static final Map<String, String> COMMENTS = Map.ofEntries(
			Map.entry("followDimensions", "Dimensões para onde o JNPC segue alguém pelo portal. Outras (End, mods) = \"Não posso ir para lá.\""),
			Map.entry("defaultPatrolRadius", "Raio (blocos) de \"patrulhar\" sem número no livro. Também é o raio da patrulha sem comida."),
			Map.entry("maxPatrolRadius", "Maior raio de patrulha aceito no livro (blocos)."),
			Map.entry("followStartDistance", "\"seguir\" só começa com o alvo a até esta distância (blocos)."),
			Map.entry("followLoseDistance", "Seguindo, se o alvo ficar mais longe que isto (blocos), o JNPC desiste."),
			Map.entry("portalTimeoutSeconds", "Prazo (segundos) para chegar ao portal por onde o alvo passou."),
			Map.entry("homeWalkDistance", "Base até esta distância (blocos): o JNPC vai a pé. Mais longe ou outra dimensão: viagem para casa."),
			Map.entry("nearbyPlayerDistance", "Jogador real a até esta distância (blocos) conta como \"por perto\" na hora de sumir."),
			Map.entry("vanishTimeoutSeconds", "Se ainda houver alguém por perto depois deste tempo (segundos), o JNPC some assim mesmo."),
			Map.entry("travelSpeedBlocksPerSecond", "Velocidade da viagem para casa (blocos por segundo). 4.317 = jogador andando."),
			Map.entry("workMinutesPerHungerPoint", "Minerar e coletar: minutos para gastar 1 ponto de fome. 1.5 = um bife dura uns 30 min."),
			Map.entry("lightMinutesPerHungerPoint", "Patrulhar, seguir e voltar para casa: minutos por ponto de fome. 4 = um bife dura uns 80 min."),
			Map.entry("starvingFoodLevel", "Fome (0 a 20) em que o JNPC sem comida entra no \"sem comida\". A fome nunca desce abaixo disto."),
			Map.entry("starvingPatrolMinutes", "Sem comida: minutos patrulhando em volta da base."),
			Map.entry("starvingIdleMinutes", "Sem comida: minutos parado depois da patrulha, antes de sair do servidor de vez."),
			Map.entry("bagSlots", "Espaços (pilhas) da bolsa de expedição. 27 = um baú."),
			Map.entry("overflowChestRadius", "Raio (blocos) em volta do dono para o baú de sobra no login. Sem lugar livre, a sobra cai aos pés dele."),
			Map.entry("toolMinDurability", "O JNPC para de usar uma ferramenta com esta durabilidade restante ou menos (nunca quebra a do dono)."),
			Map.entry("defaultGatherRadius", "Raio (blocos, em volta da base) de \"minerar\"/\"coletar\" sem número no livro."),
			Map.entry("maxGatherRadius", "Maior raio de \"minerar\"/\"coletar\" aceito no livro (blocos). Raio maior = mais blocos examinados."),
			Map.entry("starvationMessages", "Frases que o JNPC fala no chat ao sair por fome (uma sorteada). Lista vazia = sai calado."));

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
				// Leitor "tolerante": aceita os comentários "//" que o próprio mod grava.
				JsonReader jsonReader = new JsonReader(reader);
				jsonReader.setStrictness(Strictness.LENIENT);
				IStillHereConfig fromFile = GSON.fromJson(jsonReader, IStillHereConfig.class);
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
				writer.write(toCommentedJson(loaded));
			}
		} catch (IOException e) {
			IStillHere.LOGGER.warn("Could not write {}", path, e);
		}
		IStillHere.LOGGER.info("Settings loaded from {}", path);
	}

	/**
	 * Monta o texto do arquivo: o JSON normal, com um comentário "//" acima de cada chave.
	 *
	 * <p>Como funciona: o Gson transforma a config num objeto JSON (chave -> valor, na ordem dos
	 * campos desta classe). Depois cada par é escrito à mão, com o comentário de COMMENTS antes.
	 * Valores de várias linhas (listas) ganham dois espaços a mais de recuo, para ficar alinhado.
	 *
	 * @param config a config a gravar
	 * @return o texto completo do arquivo
	 */
	private static String toCommentedJson(IStillHereConfig config) {
		JsonObject json = GSON.toJsonTree(config).getAsJsonObject();
		StringBuilder text = new StringBuilder("{\n");
		text.append("  // Configuração do mod I Still Here. Pare o servidor, edite e ligue de novo.\n");
		text.append("  // Valores inválidos são corrigidos para o padrão, com aviso no log.\n\n");
		Iterator<Map.Entry<String, JsonElement>> entries = json.entrySet().iterator();
		while (entries.hasNext()) {
			Map.Entry<String, JsonElement> entry = entries.next();
			String comment = COMMENTS.get(entry.getKey());
			if (comment != null) {
				text.append("  // ").append(comment).append('\n');
			}
			String value = GSON.toJson(entry.getValue()).replace("\n", "\n  ");
			text.append("  ").append(GSON.toJson(entry.getKey())).append(": ").append(value);
			text.append(entries.hasNext() ? ",\n\n" : "\n");
		}
		return text.append("}\n").toString();
	}

	/**
	 * Frases padrão da saída por fome (decididas na Fase 3: "mensagens dramáticas").
	 * Um método, e não uma constante, para cada config ganhar a sua própria lista.
	 *
	 * @return a lista padrão
	 */
	private static List<String> defaultStarvationMessages() {
		return List.of(
				"Minha barriga ronca mais alto que um Ghast. Vou embora procurar comida de verdade...",
				"Não aguento mais. Sem comida, sem forças. Adeus, mundo cruel.",
				"Patrulhei a base inteira e não achei nem uma migalha de pão. Estou indo.",
				"Se alguém me encontrar desmaiado, digam que a culpa foi da falta de bife.",
				"Eu comeria até carne podre agora... mas nem isso me deixaram. Até a próxima.",
				"A fome venceu esta batalha. Volto quando meu dono lembrar de mim.",
				"Meu estômago desistiu antes de mim. Fui.",
				"Trabalhei até a última caloria. Agora preciso descansar... bem longe daqui.");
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
		this.workMinutesPerHungerPoint = positive("workMinutesPerHungerPoint", this.workMinutesPerHungerPoint, 1.5);
		this.lightMinutesPerHungerPoint = positive("lightMinutesPerHungerPoint", this.lightMinutesPerHungerPoint, 4.0);
		if (this.starvingFoodLevel < 0 || this.starvingFoodLevel > 20) {
			IStillHere.LOGGER.warn("starvingFoodLevel must be between 0 and 20; using 6");
			this.starvingFoodLevel = 6;
		}
		if (this.starvingPatrolMinutes < 0.0) {
			IStillHere.LOGGER.warn("starvingPatrolMinutes cannot be negative; using 10");
			this.starvingPatrolMinutes = 10.0;
		}
		if (this.starvingIdleMinutes < 0.0) {
			IStillHere.LOGGER.warn("starvingIdleMinutes cannot be negative; using 2");
			this.starvingIdleMinutes = 2.0;
		}
		if (this.bagSlots < 1) {
			IStillHere.LOGGER.warn("bagSlots must be at least 1; using 27");
			this.bagSlots = 27;
		}
		if (this.overflowChestRadius < 1) {
			IStillHere.LOGGER.warn("overflowChestRadius must be at least 1; using 5");
			this.overflowChestRadius = 5;
		}
		if (this.toolMinDurability < 0) {
			IStillHere.LOGGER.warn("toolMinDurability cannot be negative; using 10");
			this.toolMinDurability = 10;
		}
		if (this.maxGatherRadius < 2) {
			IStillHere.LOGGER.warn("maxGatherRadius must be at least 2; using 2");
			this.maxGatherRadius = 2;
		}
		if (this.defaultGatherRadius < 2 || this.defaultGatherRadius > this.maxGatherRadius) {
			int fixed = Math.max(2, Math.min(this.defaultGatherRadius, this.maxGatherRadius));
			IStillHere.LOGGER.warn("defaultGatherRadius must be between 2 and maxGatherRadius; using {}", fixed);
			this.defaultGatherRadius = fixed;
		}
		if (this.starvationMessages == null) {
			this.starvationMessages = defaultStarvationMessages();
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
