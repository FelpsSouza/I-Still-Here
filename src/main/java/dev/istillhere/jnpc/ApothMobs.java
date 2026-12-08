/*
 * ApothMobs.java: elites e invasores (chefes) do mod Apotheosis nas lutas longe (Fase 5, itens A4 e A5).
 *
 * O Apotheosis faz alguns monstros nascerem mais fortes:
 *  - ELITES: um monstro comum (ex.: esqueleto) que, com uma chance pequena ao nascer, vira uma versão
 *    reforçada (mais vida, mais dano). Arquivos em data/<ns>/apotheosis/apothic_elites/.
 *  - INVASORES: chefes com nome, equipamento e bônus pela RARIDADE (incomum, rara, épica, mítica).
 *    Cada nascimento natural de monstro tem uma chance de virar um invasor, e essa chance depende do
 *    NÍVEL DE MUNDO do jogador (Haven, Frontier, Ascent, Summit, Pinnacle). Depois de um invasor há
 *    uma espera antes do próximo. Arquivos em data/<ns>/apotheosis/apothic_invaders/, as raridades em
 *    data/<ns>/apotheosis/rarities/ e as chances em data/apotheosis/data_maps/dimension_type/
 *    invader_spawn_rules.json.
 *
 * Longe, o JNPC não tem monstros de verdade em volta (veja FarCombat). Para as lutas esperadas
 * contarem com esses monstros, este arquivo LÊ OS MESMOS ARQUIVOS DE DADOS do Apotheosis (decisão do
 * usuário em 2026-12-07: "seguir" as recomendações) e o FarCombat usa os números:
 *  - cada luta contra um monstro que pode ser elite tem a chance do elite de ser contra ele;
 *  - cada luta tem a chance do nível de mundo do dono de ser contra um invasor (com a espera);
 *  - os bônus (vida, dano, armadura...) entram na cópia do monstro que o FarCombat já cria para medir a
 *    luta, como "modificadores de atributo" (veja {@link #boost});
 *  - o invasor derrotado sorteia também as loot tables "bonus_loot" dele (boss_drops) para a bolsa.
 *
 * SEM DEPENDER DO APOTHEOSIS: nenhuma classe dele é usada. Os arquivos são lidos como JSON comum, e o
 * nível de mundo é lido pelo NOME do attachment ("apotheosis:world_tier"). Sem o mod, não há arquivos
 * nem attachment, e o FarCombat segue igual a antes (só monstros comuns).
 *
 * SIMPLIFICAÇÕES (TODO(fase5) ou depois, anotadas no PROXIMOS_PASSOS): o equipamento com afixos que
 * elites e invasores usam não entra na força deles (montá-lo exige código interno do Apotheosis);
 * entre as condições de nascimento, só a dimensão é conferida (bioma, superfície e tipo de nascimento
 * não); os bônus com faixa (mínimo e máximo) usam a média; efeitos de poção, montaria e encantamentos
 * dos monstros não entram.
 *
 * Quem usa: FarCombat.plan (prepara as variantes) e FarCombat.Plan.fight (sorteia). Registrado em
 * IStillHere (evento AddServerReloadListenersEvent: lido ao abrir o mundo e a cada /reload).
 */
package dev.istillhere.jnpc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * Leitor dos dados de elites e invasores do Apotheosis e as contas que o FarCombat usa.
 *
 * <p>"Reload listener" (leitor de recarga): uma classe que o jogo chama para ler arquivos de datapack
 * ao abrir o mundo e a cada /reload. Aqui é um {@link SimplePreparableReloadListener}: {@link #prepare}
 * lê os arquivos (numa thread separada) e {@link #apply} troca os dados prontos de uma vez.
 */
public final class ApothMobs extends SimplePreparableReloadListener<ApothMobs.Data> {

	/** Nome deste leitor no NeoForge (aparece no log se algo der errado). */
	public static final Identifier ID = Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "apotheosis_mobs");

	/** Pasta dos elites dentro de data/&lt;namespace&gt;/ (formato do Apotheosis 26.1.2-9.0.3). */
	private static final String ELITES_FOLDER = "apotheosis/apothic_elites";

	/** Pasta dos invasores. */
	private static final String INVADERS_FOLDER = "apotheosis/apothic_invaders";

	/** Pasta das raridades (pesos de cada raridade por nível de mundo). */
	private static final String RARITIES_FOLDER = "apotheosis/rarities";

	/**
	 * O "data map" das chances de invasor por tipo de dimensão. Data map: um arquivo do NeoForge que
	 * prende valores extras a cada item de um registro (aqui, a cada tipo de dimensão). Mods e datapacks
	 * podem ter várias cópias dele; são lidas em ordem e as de cima substituem as de baixo.
	 */
	private static final Identifier SPAWN_RULES = Identifier.fromNamespaceAndPath("apotheosis",
			"data_maps/dimension_type/invader_spawn_rules.json");

	/** O attachment (dado extra preso ao jogador) com o nível de mundo dele, pelo nome. */
	private static final Identifier WORLD_TIER = Identifier.fromNamespaceAndPath("apotheosis", "world_tier");

	/** Chave dos pesos que valem para qualquer nível de mundo (forma curta dos arquivos). */
	private static final String ANY_TIER = "*";

	/** Nível de mundo de quem nunca escolheu um (o primeiro, o padrão do Apotheosis). */
	public static final String DEFAULT_TIER = "haven";

	/**
	 * Espera padrão entre dois invasores, em ticks (3600 = 3 minutos): o valor padrão de "Boss Spawn
	 * Cooldown" no config do Apotheosis. Usado se o config dele não puder ser lido.
	 */
	private static final int DEFAULT_COOLDOWN_TICKS = 3600;

	/** O arquivo de config do Apotheosis (dentro da pasta config do servidor) e a linha da espera. */
	private static final String APOTH_CONFIG = "apotheosis/apotheosis.cfg";

	/** A linha "I:"Boss Spawn Cooldown"=3600" do config do Apotheosis (formato de config do Placebo). */
	private static final Pattern COOLDOWN_LINE = Pattern.compile("\"Boss Spawn Cooldown\"\\s*=\\s*(\\d+)");

	/** Prefixo dos IDs dos modificadores que este arquivo põe na cópia do monstro. */
	private static final String BOOST_ID_PREFIX = "apotheosis_boost_";

	/** Os dados atuais. "volatile": trocados inteiros na thread de recarga, lidos na do servidor. */
	private static volatile Data data = Data.EMPTY;

	/**
	 * Um bônus de atributo, como no arquivo do Apotheosis.
	 *
	 * @param attribute o ID do atributo (ex.: minecraft:max_health)
	 * @param amount    o valor (a média, se o arquivo traz mínimo e máximo)
	 * @param operation como somar (valor fixo, porcentagem da base ou do total)
	 */
	public record Modifier(Identifier attribute, double amount, AttributeModifier.Operation operation) {
	}

	/**
	 * Um elite.
	 *
	 * @param id         o arquivo (para o log)
	 * @param name       o nome mostrado (ou o ID)
	 * @param entities   os tipos de monstro que podem virar este elite ("minecraft:zombie" ou uma tag "#...")
	 * @param chance     chance de virar elite a cada nascimento (success_chance)
	 * @param dimensions dimensões permitidas (vazio = todas)
	 * @param weights    peso de escolha por nível de mundo (nível ausente ou 0 = não aparece; "*" = todos)
	 * @param modifiers  os bônus
	 */
	public record Elite(Identifier id, String name, Set<String> entities, double chance, Set<Identifier> dimensions,
			Map<String, Integer> weights, List<Modifier> modifiers) {
	}

	/**
	 * Um invasor.
	 *
	 * @param id         o arquivo
	 * @param entity     o tipo de monstro
	 * @param dimensions dimensões permitidas (vazio = todas)
	 * @param weights    peso de escolha por nível de mundo
	 * @param stats      bônus por raridade (ID da raridade → bônus)
	 * @param bonusLoot  loot tables extras sorteadas quando ele é derrotado
	 */
	public record Invader(Identifier id, Identifier entity, Set<Identifier> dimensions, Map<String, Integer> weights,
			Map<Identifier, List<Modifier>> stats, List<Identifier> bonusLoot) {
	}

	/**
	 * Uma raridade do Apotheosis.
	 *
	 * @param id        o ID (ex.: apotheosis:rare)
	 * @param sortIndex a ordem (maior = mais rara)
	 * @param weights   peso por nível de mundo
	 */
	public record Rarity(Identifier id, int sortIndex, Map<String, Integer> weights) {
	}

	/**
	 * Regra de invasores de um tipo de dimensão.
	 *
	 * @param chances  chance de invasor por nascimento, por nível de mundo
	 * @param cooldown espera entre invasores em ticks (-1 = a do config do Apotheosis)
	 */
	public record SpawnRule(Map<String, Double> chances, int cooldown) {
	}

	/**
	 * Tudo o que foi lido.
	 *
	 * @param elites         os elites
	 * @param invaders       os invasores
	 * @param rarities       as raridades, da mais comum para a mais rara
	 * @param rules          tipo de dimensão → regra de invasores
	 * @param configCooldown a espera do config do Apotheosis, em ticks
	 */
	public record Data(List<Elite> elites, List<Invader> invaders, List<Rarity> rarities, Map<Identifier, SpawnRule> rules,
			int configCooldown) {
		/** Nada lido (sem o Apotheosis). */
		static final Data EMPTY = new Data(List.of(), List.of(), List.of(), Map.of(), DEFAULT_COOLDOWN_TICKS);

		/** @return {@code true} se não há elite nem invasor */
		boolean isEmpty() {
			return this.elites.isEmpty() && this.invaders.isEmpty();
		}
	}

	/**
	 * Uma opção de sorteio já pronta para o FarCombat: um elite ou um invasor numa raridade.
	 *
	 * @param label     nome para o log ("elite Undead Knight", "invasor minecraft:zombie (apotheosis:rare)")
	 * @param entity    o tipo de monstro
	 * @param weight    peso no sorteio entre as opções do mesmo grupo
	 * @param modifiers os bônus a pôr na cópia do monstro
	 * @param bonusLoot loot tables extras (só invasores)
	 */
	public record Variant(String label, Identifier entity, double weight, List<Modifier> modifiers, List<Identifier> bonusLoot) {
	}

	/** Cria o leitor. Chamado a cada recarga. */
	private ApothMobs() {
	}

	/**
	 * Evento do NeoForge "inscreva os seus leitores de dados": ao abrir o mundo e a cada /reload.
	 *
	 * @param event o evento
	 */
	public static void onAddReloadListeners(AddServerReloadListenersEvent event) {
		event.addListener(ID, new ApothMobs());
	}

	// ------------------------------------------------------------------------------------------
	// Leitura
	// ------------------------------------------------------------------------------------------

	/**
	 * Lê os arquivos (thread de recarga). Arquivos com erro são pulados com um aviso no log; os de
	 * outros namespaces nas mesmas pastas (datapacks do modpack) também entram, como no Apotheosis.
	 *
	 * @param manager  acesso aos arquivos dos datapacks
	 * @param profiler medidor de desempenho do jogo (não usado)
	 * @return os dados lidos
	 */
	@Override
	protected Data prepare(ResourceManager manager, ProfilerFiller profiler) {
		// "Conditional ops": entende o campo "neoforge:conditions" (ex.: "só se o mod X estiver
		// carregado"); arquivos com condição falsa são pulados, como o NeoForge faz com os do Apotheosis.
		DynamicOps<JsonElement> ops = this.makeConditionalOps(JsonOps.INSTANCE);
		List<Elite> elites = new ArrayList<>();
		for (Map.Entry<Identifier, JsonElement> file : scan(manager, ELITES_FOLDER, ops).entrySet()) {
			try {
				elites.add(parseElite(file.getKey(), file.getValue().getAsJsonObject()));
			} catch (RuntimeException e) {
				IStillHere.LOGGER.warn("Could not read the Apotheosis elite {}: {}", file.getKey(), e.toString());
			}
		}
		List<Invader> invaders = new ArrayList<>();
		for (Map.Entry<Identifier, JsonElement> file : scan(manager, INVADERS_FOLDER, ops).entrySet()) {
			try {
				invaders.add(parseInvader(file.getKey(), file.getValue().getAsJsonObject()));
			} catch (RuntimeException e) {
				IStillHere.LOGGER.warn("Could not read the Apotheosis invader {}: {}", file.getKey(), e.toString());
			}
		}
		List<Rarity> rarities = new ArrayList<>();
		for (Map.Entry<Identifier, JsonElement> file : scan(manager, RARITIES_FOLDER, ops).entrySet()) {
			try {
				JsonObject json = file.getValue().getAsJsonObject();
				rarities.add(new Rarity(file.getKey(), json.has("sort_index") ? json.get("sort_index").getAsInt() : 0,
						tierWeights(json.getAsJsonObject("weights"))));
			} catch (RuntimeException e) {
				IStillHere.LOGGER.warn("Could not read the Apotheosis rarity {}: {}", file.getKey(), e.toString());
			}
		}
		rarities.sort(Comparator.comparingInt(Rarity::sortIndex));
		return new Data(List.copyOf(elites), List.copyOf(invaders), List.copyOf(rarities), readRules(manager, ops), readConfigCooldown());
	}

	/**
	 * Troca os dados pelos recém-lidos (thread do servidor) e escreve um resumo no log.
	 *
	 * @param prepared o que {@link #prepare} leu
	 * @param manager  não usado
	 * @param profiler não usado
	 */
	@Override
	protected void apply(Data prepared, ResourceManager manager, ProfilerFiller profiler) {
		data = prepared;
		if (!prepared.isEmpty()) {
			IStillHere.LOGGER.info("Loaded Apotheosis far-fight data: {} elite(s), {} invader(s), {} rarities, {} dimension rule(s), cooldown {} ticks",
					prepared.elites().size(), prepared.invaders().size(), prepared.rarities().size(), prepared.rules().size(),
					prepared.configCooldown());
		}
	}

	/**
	 * Lê todos os JSON de uma pasta, em todos os namespaces, respeitando as condições do NeoForge.
	 *
	 * @param manager acesso aos arquivos
	 * @param folder  a pasta
	 * @param ops     o leitor de JSON com condições
	 * @return arquivo (namespace:caminho sem a pasta) → JSON
	 */
	private static Map<Identifier, JsonElement> scan(ResourceManager manager, String folder, DynamicOps<JsonElement> ops) {
		Map<Identifier, JsonElement> result = new HashMap<>();
		// O mesmo método que o jogo usa para as pastas de datapack (pula arquivos com condição falsa).
		SimpleJsonResourceReloadListener.scanDirectory(manager, FileToIdConverter.json(folder), ops, ExtraCodecs.JSON, result);
		return result;
	}

	/**
	 * Lê um elite.
	 *
	 * @param id   o arquivo
	 * @param json o conteúdo
	 * @return o elite
	 */
	private static Elite parseElite(Identifier id, JsonObject json) {
		// "entities" pode ser uma lista ou um texto só; cada texto é um tipo ou uma tag ("#...").
		Set<String> entities = new HashSet<>();
		JsonElement list = json.get("entities");
		if (list.isJsonArray()) {
			list.getAsJsonArray().forEach(e -> entities.add(e.getAsString()));
		} else {
			entities.add(list.getAsString());
		}
		JsonObject basic = json.getAsJsonObject("basic_data");
		// O nome pode ser um texto ou um "componente de texto" ({"translate": ...}); para o log basta o ID
		// nesse caso.
		String name = basic != null && basic.has("name") && basic.get("name").isJsonPrimitive() ? basic.get("name").getAsString() : id.toString();
		return new Elite(id, name, Set.copyOf(entities), json.get("success_chance").getAsDouble(), dimensions(basic),
				basic != null ? tierWeights(basic.getAsJsonObject("weights")) : Map.of(),
				modifiers(json.getAsJsonObject("stats")));
	}

	/**
	 * Lê um invasor.
	 *
	 * @param id   o arquivo
	 * @param json o conteúdo
	 * @return o invasor
	 */
	private static Invader parseInvader(Identifier id, JsonObject json) {
		JsonObject basic = json.getAsJsonObject("basic_data");
		Map<Identifier, List<Modifier>> stats = new HashMap<>();
		for (Map.Entry<String, JsonElement> rarity : json.getAsJsonObject("stats").entrySet()) {
			stats.put(Identifier.parse(rarity.getKey()), modifiers(rarity.getValue().getAsJsonObject()));
		}
		List<Identifier> bonusLoot = new ArrayList<>();
		if (basic != null && basic.has("bonus_loot")) {
			basic.getAsJsonArray("bonus_loot").forEach(e -> bonusLoot.add(Identifier.parse(e.getAsString())));
		}
		return new Invader(id, Identifier.parse(json.get("entity").getAsString()), dimensions(basic),
				basic != null ? tierWeights(basic.getAsJsonObject("weights")) : Map.of(), Map.copyOf(stats), List.copyOf(bonusLoot));
	}

	/**
	 * Lê as dimensões permitidas ("constraints.dimensions").
	 *
	 * @param basic o bloco "basic_data" (ou {@code null})
	 * @return as dimensões (vazio = todas)
	 */
	private static Set<Identifier> dimensions(@Nullable JsonObject basic) {
		Set<Identifier> result = new HashSet<>();
		if (basic != null && basic.has("constraints")) {
			JsonObject constraints = basic.getAsJsonObject("constraints");
			if (constraints.has("dimensions")) {
				constraints.getAsJsonArray("dimensions").forEach(e -> result.add(Identifier.parse(e.getAsString())));
			}
		}
		return Set.copyOf(result);
	}

	/**
	 * Lê os pesos por nível de mundo ({"frontier": {"weight": 50, ...}, ...}).
	 *
	 * @param weights o bloco (ou {@code null})
	 * @return nível → peso
	 */
	private static Map<String, Integer> tierWeights(@Nullable JsonObject weights) {
		Map<String, Integer> result = new HashMap<>();
		if (weights != null && weights.has("weight") && weights.get("weight").isJsonPrimitive()) {
			// Forma curta: um peso só, que vale para todos os níveis ({"weight": 100, "quality": 0.1}).
			result.put(ANY_TIER, weights.get("weight").getAsInt());
		} else if (weights != null) {
			for (Map.Entry<String, JsonElement> tier : weights.entrySet()) {
				JsonObject entry = tier.getValue().getAsJsonObject();
				result.put(tier.getKey(), entry.has("weight") ? entry.get("weight").getAsInt() : 0);
			}
		}
		return Map.copyOf(result);
	}

	/**
	 * O peso de um nível de mundo: o do nível, ou o peso único (forma curta), ou 0.
	 *
	 * @param weights os pesos lidos
	 * @param tier    o nível
	 * @return o peso
	 */
	private static int weight(Map<String, Integer> weights, String tier) {
		Integer value = weights.get(tier);
		return value != null ? value : weights.getOrDefault(ANY_TIER, 0);
	}

	/**
	 * Lê os bônus de atributo ("attribute_modifiers") de um bloco de estatísticas.
	 *
	 * @param stats o bloco
	 * @return os bônus (os de operação desconhecida são pulados)
	 */
	private static List<Modifier> modifiers(@Nullable JsonObject stats) {
		List<Modifier> result = new ArrayList<>();
		if (stats == null || !stats.has("attribute_modifiers")) {
			return List.of();
		}
		for (JsonElement element : stats.getAsJsonArray("attribute_modifiers")) {
			JsonObject modifier = element.getAsJsonObject();
			AttributeModifier.Operation operation = operation(modifier.get("operation").getAsString());
			if (operation != null) {
				result.add(new Modifier(Identifier.parse(modifier.get("attribute").getAsString()), average(modifier.get("value")), operation));
			}
		}
		return List.copyOf(result);
	}

	/**
	 * Converte o nome da operação ("add_value"...) na do jogo.
	 *
	 * @param name o nome no arquivo
	 * @return a operação, ou {@code null} se desconhecida
	 */
	private static AttributeModifier.@Nullable Operation operation(String name) {
		for (AttributeModifier.Operation operation : AttributeModifier.Operation.values()) {
			if (operation.getSerializedName().equals(name)) {
				return operation;
			}
		}
		return null;
	}

	/**
	 * Um valor do arquivo: um número, ou {"min": a, "max": b}, que vira a média (valor esperado, a mesma
	 * ideia das outras contas longe).
	 *
	 * @param value o valor
	 * @return o número
	 */
	private static double average(JsonElement value) {
		if (value.isJsonObject()) {
			JsonObject range = value.getAsJsonObject();
			double min = range.get("min").getAsDouble();
			double max = range.has("max") ? range.get("max").getAsDouble() : min;
			return (min + max) / 2.0;
		}
		return value.getAsDouble();
	}

	/**
	 * Lê o data map das chances de invasor, juntando as cópias de todos os datapacks na ordem (a de cima
	 * substitui o valor da de baixo; "replace": true apaga o que veio antes). Entradas com condição
	 * falsa (ex.: Twilight Forest sem o mod) são puladas.
	 *
	 * @param manager acesso aos arquivos
	 * @param ops     o leitor de JSON com condições
	 * @return tipo de dimensão → regra
	 */
	private static Map<Identifier, SpawnRule> readRules(ResourceManager manager, DynamicOps<JsonElement> ops) {
		Map<Identifier, SpawnRule> rules = new HashMap<>();
		for (Resource resource : manager.getResourceStack(SPAWN_RULES)) {
			try (Reader reader = resource.openAsReader()) {
				JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
				if (json.has("replace") && json.get("replace").getAsBoolean()) {
					rules.clear();
				}
				if (!json.has("values")) {
					continue;
				}
				for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("values").entrySet()) {
					JsonObject value = entry.getValue().getAsJsonObject();
					if (!ICondition.conditionsMatched(ops, value)) {
						continue;
					}
					// Forma longa do data map: {"value": {...}, "replace": ...}.
					if (value.has("value") && value.get("value").isJsonObject()) {
						value = value.getAsJsonObject("value");
					}
					Map<String, Double> chances = new HashMap<>();
					for (Map.Entry<String, JsonElement> tier : value.getAsJsonObject("spawn_chances").entrySet()) {
						chances.put(tier.getKey(), tier.getValue().getAsDouble());
					}
					int cooldown = value.has("cooldown") ? value.get("cooldown").getAsInt() : -1;
					rules.put(Identifier.parse(entry.getKey()), new SpawnRule(Map.copyOf(chances), cooldown));
				}
			} catch (IOException | RuntimeException e) {
				IStillHere.LOGGER.warn("Could not read the Apotheosis invader spawn rules from {}: {}", resource.sourcePackId(), e.toString());
			}
		}
		return Map.copyOf(rules);
	}

	/**
	 * Lê a espera entre invasores do config do Apotheosis (config/apotheosis/apotheosis.cfg, linha
	 * "Boss Spawn Cooldown"). Sem o arquivo ou sem a linha, vale {@link #DEFAULT_COOLDOWN_TICKS}.
	 *
	 * @return a espera em ticks
	 */
	private static int readConfigCooldown() {
		Path file = FMLPaths.CONFIGDIR.get().resolve(APOTH_CONFIG);
		try {
			if (Files.isRegularFile(file)) {
				Matcher matcher = COOLDOWN_LINE.matcher(Files.readString(file));
				if (matcher.find()) {
					return Integer.parseInt(matcher.group(1));
				}
			}
		} catch (IOException | RuntimeException e) {
			IStillHere.LOGGER.warn("Could not read the Apotheosis boss cooldown from {}: {}", file, e.toString());
		}
		return DEFAULT_COOLDOWN_TICKS;
	}

	// ------------------------------------------------------------------------------------------
	// Contas para o FarCombat
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se elites e invasores entram nas lutas longe: o Apotheosis tem dados carregados, o host não
	 * desligou (risk.apotheosis_mobs) e o multiplicador de chance é maior que zero.
	 *
	 * @return {@code true} se entram
	 */
	public static boolean active() {
		return !data.isEmpty() && IStillHereConfig.RISK_APOTHEOSIS_MOBS.get()
				&& IStillHereConfig.RISK_APOTHEOSIS_CHANCE_MULTIPLIER.get() > 0.0;
	}

	/**
	 * O nível de mundo de um jogador (ou do JNPC, que carrega os mesmos dados do dono), lido pelo nome
	 * do attachment do Apotheosis. O valor é um "enum" do Apotheosis; como ele implementa
	 * {@link StringRepresentable} (interface do jogo "tem um nome em texto"), o nome sai sem usar a
	 * classe dele.
	 *
	 * @param player o jogador ou o JNPC
	 * @return o nível ("haven", "frontier"...); {@link #DEFAULT_TIER} sem o Apotheosis ou sem escolha
	 */
	public static String tier(ServerPlayer player) {
		AttachmentType<?> type = NeoForgeRegistries.ATTACHMENT_TYPES.getValue(WORLD_TIER);
		if (type == null) {
			return DEFAULT_TIER;
		}
		// getExistingDataOrNull: lê sem criar o dado (getData criaria um vazio no jogador).
		Object value = player.getExistingDataOrNull(type);
		if (value instanceof StringRepresentable named) {
			return named.getSerializedName();
		}
		return value != null ? value.toString().toLowerCase(java.util.Locale.ROOT) : DEFAULT_TIER;
	}

	/**
	 * Diz se um elite vale para este tipo de monstro (pelo ID ou por uma tag da lista).
	 *
	 * @param elite  o elite
	 * @param entity o tipo de monstro
	 * @return {@code true} se vale
	 */
	private static boolean matches(Elite elite, Identifier entity) {
		for (String value : elite.entities()) {
			if (value.startsWith("#")) {
				TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, Identifier.parse(value.substring(1)));
				if (BuiltInRegistries.ENTITY_TYPE.getOptional(entity).map(type -> type.builtInRegistryHolder().is(tag)).orElse(false)) {
					return true;
				}
			} else if (Identifier.parse(value).equals(entity)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Os elites em que um monstro pode virar, nesta dimensão e neste nível de mundo, com o peso de
	 * escolha de cada um. O FarCombat sorteia um pelo peso e depois a chance dele (como o Apotheosis:
	 * escolhe um elite possível e tenta a chance dele).
	 *
	 * @param entity o tipo de monstro
	 * @param level  a dimensão
	 * @param tier   o nível de mundo
	 * @return as opções (vazio = nenhum); o peso já vem multiplicado pela chance (veja {@link #eliteChance})
	 */
	public static List<Variant> elitesFor(Identifier entity, ServerLevel level, String tier) {
		List<Variant> result = new ArrayList<>();
		Identifier dimension = level.dimension().identifier();
		for (Elite elite : data.elites()) {
			int weight = weight(elite.weights(), tier);
			if (weight > 0 && matches(elite, entity) && (elite.dimensions().isEmpty() || elite.dimensions().contains(dimension))) {
				result.add(new Variant("elite " + elite.name(), entity, weight * elite.chance(), elite.modifiers(), List.of()));
			}
		}
		return result;
	}

	/**
	 * A chance de uma luta contra este monstro ser contra um elite: a média ponderada das chances dos
	 * elites possíveis (peso x chance / soma dos pesos), vezes risk.apotheosis_chance_multiplier.
	 *
	 * @param entity o tipo de monstro (para os pesos sem chance)
	 * @param level  a dimensão
	 * @param tier   o nível de mundo
	 * @return a chance (0 a 1)
	 */
	public static double eliteChance(Identifier entity, ServerLevel level, String tier) {
		double weights = 0.0;
		double weighted = 0.0;
		Identifier dimension = level.dimension().identifier();
		for (Elite elite : data.elites()) {
			int weight = weight(elite.weights(), tier);
			if (weight > 0 && matches(elite, entity) && (elite.dimensions().isEmpty() || elite.dimensions().contains(dimension))) {
				weights += weight;
				weighted += weight * elite.chance();
			}
		}
		return weights <= 0.0 ? 0.0 : Math.min(1.0, weighted / weights * IStillHereConfig.RISK_APOTHEOSIS_CHANCE_MULTIPLIER.get());
	}

	/**
	 * A regra de invasores da dimensão (pelo tipo de dimensão dela).
	 *
	 * @param level a dimensão
	 * @return a regra, ou {@code null} se a dimensão não tem invasores
	 */
	private static @Nullable SpawnRule rule(ServerLevel level) {
		return level.dimensionTypeRegistration().unwrapKey().map(key -> data.rules().get(key.identifier())).orElse(null);
	}

	/**
	 * A chance de uma luta ser contra um invasor (chance do nível de mundo na dimensão, vezes
	 * risk.apotheosis_chance_multiplier).
	 *
	 * @param level a dimensão
	 * @param tier  o nível de mundo
	 * @return a chance (0 a 1)
	 */
	public static double invaderChance(ServerLevel level, String tier) {
		SpawnRule rule = rule(level);
		if (rule == null) {
			return 0.0;
		}
		return Math.min(1.0, rule.chances().getOrDefault(tier, 0.0) * IStillHereConfig.RISK_APOTHEOSIS_CHANCE_MULTIPLIER.get());
	}

	/**
	 * A espera entre dois invasores na dimensão: a do data map, se houver, senão a do config do
	 * Apotheosis.
	 *
	 * @param level a dimensão
	 * @return a espera em ticks
	 */
	public static int invaderCooldown(ServerLevel level) {
		SpawnRule rule = rule(level);
		return rule != null && rule.cooldown() >= 0 ? rule.cooldown() : data.configCooldown();
	}

	/**
	 * Os invasores possíveis nesta dimensão e neste nível, já abertos por raridade: cada opção tem o
	 * peso do invasor x a chance da raridade no nível. A raridade que o invasor não tem nos arquivos
	 * vira a mais próxima que ele tem (o Apotheosis "prende" a raridade entre a menor e a maior dele).
	 *
	 * @param level a dimensão
	 * @param tier  o nível de mundo
	 * @return as opções (vazio = nenhum)
	 */
	public static List<Variant> invadersFor(ServerLevel level, String tier) {
		List<Variant> result = new ArrayList<>();
		Identifier dimension = level.dimension().identifier();
		double rarityTotal = 0.0;
		for (Rarity rarity : data.rarities()) {
			rarityTotal += weight(rarity.weights(), tier);
		}
		if (rarityTotal <= 0.0) {
			return result;
		}
		for (Invader invader : data.invaders()) {
			int weight = weight(invader.weights(), tier);
			if (weight <= 0 || invader.stats().isEmpty() || !(invader.dimensions().isEmpty() || invader.dimensions().contains(dimension))) {
				continue;
			}
			// Junta as raridades do nível que caem na mesma raridade do invasor (depois de "prender").
			Map<Identifier, Double> shares = new HashMap<>();
			for (Rarity rarity : data.rarities()) {
				int rarityWeight = weight(rarity.weights(), tier);
				if (rarityWeight > 0) {
					shares.merge(clamp(invader, rarity), rarityWeight / rarityTotal, Double::sum);
				}
			}
			for (Map.Entry<Identifier, Double> share : shares.entrySet()) {
				result.add(new Variant("invader " + invader.entity() + " (" + share.getKey() + ")", invader.entity(),
						weight * share.getValue(), invader.stats().get(share.getKey()), invader.bonusLoot()));
			}
		}
		return result;
	}

	/**
	 * A raridade que o invasor usa quando o sorteio dá {@code rarity}: ela mesma se o invasor a tem;
	 * senão a mais próxima na ordem (a menor dele, se a sorteada for mais comum; a maior, se mais rara).
	 *
	 * @param invader o invasor
	 * @param rarity  a raridade sorteada
	 * @return a raridade que ele tem
	 */
	private static Identifier clamp(Invader invader, Rarity rarity) {
		if (invader.stats().containsKey(rarity.id())) {
			return rarity.id();
		}
		Rarity best = null;
		for (Rarity candidate : data.rarities()) {
			if (!invader.stats().containsKey(candidate.id())) {
				continue;
			}
			if (best == null || Math.abs(candidate.sortIndex() - rarity.sortIndex()) < Math.abs(best.sortIndex() - rarity.sortIndex())) {
				best = candidate;
			}
		}
		// best nunca é null aqui: quem chama já conferiu que o invasor tem estatísticas.
		return best != null ? best.id() : invader.stats().keySet().iterator().next();
	}

	/**
	 * Sorteia uma opção pelo peso.
	 *
	 * @param options as opções (não vazia)
	 * @param random  o sorteio da sessão
	 * @return a escolhida
	 */
	public static Variant pick(List<Variant> options, RandomSource random) {
		double total = 0.0;
		for (Variant option : options) {
			total += option.weight();
		}
		double roll = random.nextDouble() * total;
		for (Variant option : options) {
			roll -= option.weight();
			if (roll < 0.0) {
				return option;
			}
		}
		return options.get(options.size() - 1);
	}

	/**
	 * Põe os bônus na cópia de um monstro (a que o FarCombat cria só para medir a luta; ela nunca entra
	 * no mundo). Cada bônus vira um modificador "transitório" (não é salvo). Atributos que o monstro não
	 * tem ou que não existem (mod removido) são pulados. A vida é posta no máximo novo, como o
	 * Apotheosis faz ao criar o monstro.
	 *
	 * @param mob       a cópia do monstro
	 * @param modifiers os bônus
	 */
	public static void boost(LivingEntity mob, List<Modifier> modifiers) {
		int index = 0;
		for (Modifier modifier : modifiers) {
			Holder<Attribute> attribute = BuiltInRegistries.ATTRIBUTE.get(modifier.attribute()).orElse(null);
			AttributeInstance instance = attribute == null ? null : mob.getAttribute(attribute);
			if (instance == null) {
				continue;
			}
			instance.addTransientModifier(new AttributeModifier(
					Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, BOOST_ID_PREFIX + index++), modifier.amount(), modifier.operation()));
		}
		mob.setHealth(mob.getMaxHealth());
	}
}
