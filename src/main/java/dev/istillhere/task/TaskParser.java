/*
 * TaskParser.java: lê o texto do livro To Do List e o transforma em tarefas.
 *
 * Regras (DESIGN.md, "Livro To Do List"):
 *  - uma tarefa por linha, em qualquer página; linhas vazias são ignoradas;
 *  - palavras em português ou inglês, sem diferença de maiúsculas e de acentos;
 *  - a ordem das linhas é a prioridade;
 *  - linha com erro: avisada e ignorada; as outras valem;
 *  - raio da patrulha opcional (padrão da config); acima do máximo é reduzido, com aviso;
 *  - modo da patrulha opcional (pacifico ou ativo; peaceful ou active); sem ele, vale o padrão da config;
 *  - minerar/coletar: alvo por apelido (TargetAliases) ou por tag com "#"; raio opcional no fim;
 *  - caçar: alvo opcional por apelido (HuntTargetAliases), tipo de entidade ou tag com "#"; raio
 *    opcional no fim (mesmo padrão e máximo do minerar/coletar).
 *
 * Exemplos válidos: "patrulhar", "patrulhar 16", "patrulhar ativo", "patrulhar 16 pacifico",
 * "patrol 20 active", "seguir Bob", "follow Bob", "minerar carvão 16", "coletar madeira",
 * "coletar carvalho escuro 20", "mine #c:ores/iron 16", "caçar", "caçar vaca 16", "hunt 20".
 *
 * CONEXÕES: usado pelo ToDoListBook (ao fechar o livro, para avisar erros; e ao criar o JNPC,
 * para ler as tarefas). Lê limites do IStillHereConfig e os apelidos do TargetAliases.
 */
package dev.istillhere.task;

import dev.istillhere.ai.HuntRules;
import dev.istillhere.config.IStillHereConfig;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Conversor de texto do livro em lista de tarefas.
 */
public final class TaskParser {

	/** Palavras que começam uma linha de patrulha (já sem acento e em minúsculas). */
	private static final Set<String> PATROL_WORDS = Set.of("patrulhar", "patrol");

	/** Palavras que começam uma linha de "seguir". */
	private static final Set<String> FOLLOW_WORDS = Set.of("seguir", "follow");

	/**
	 * Palavras que começam uma linha de minerar/coletar (as duas fazem a mesma coisa, ver
	 * JnpcTask.Gather). Para aceitar um sinônimo, acrescente aqui (sem acento, em minúsculas).
	 */
	private static final Set<String> GATHER_WORDS = Set.of("minerar", "mine", "coletar", "collect");

	/** Palavras que começam uma linha de caçar (já sem acento: "caçar" vira "cacar"). */
	private static final Set<String> HUNT_WORDS = Set.of("cacar", "hunt");

	/** Palavras do modo pacífico da patrulha. */
	/** Palavras que iniciam a tarefa "expedição" (sem acento, como o normalize deixa). */
	private static final Set<String> EXPEDITION_WORDS = Set.of("expedicao", "expedition");

	/**
	 * Palavras do alvo que querem dizer "terras desconhecidas" (sem acento). "areas desconhecidas" e
	 * "terras desconhecidas" também valem: a primeira palavra é ignorada quando a segunda está aqui.
	 */
	private static final Set<String> UNKNOWN_WORDS = Set.of("desconhecida", "desconhecidas", "unknown");

	/** Primeiras palavras aceitas antes de "desconhecida(s)" (ex.: "areas desconhecidas"). */
	private static final Set<String> UNKNOWN_PREFIXES = Set.of("area", "areas", "terra", "terras", "lands", "land");

	private static final Set<String> PEACEFUL_WORDS = Set.of("pacifico", "peaceful");

	/** Palavras do modo ativo da patrulha. */
	private static final Set<String> ACTIVE_WORDS = Set.of("ativo", "active");

	/** Formato de um nome de jogador do Minecraft: 1 a 16 letras, números ou "_". */
	private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

	/** Construtor privado: a classe só tem métodos estáticos. */
	private TaskParser() {
	}

	/**
	 * Resultado da leitura: as tarefas válidas, em ordem, e os avisos para o jogador.
	 *
	 * @param tasks    tarefas válidas, na ordem do livro
	 * @param problems avisos em português, já com página e linha
	 */
	public record Result(List<JnpcTask> tasks, List<String> problems) {
	}

	/**
	 * Lê todas as páginas do livro.
	 *
	 * @param pages     texto de cada página
	 * @param ownerName nome do jogador (para recusar "seguir" a si mesmo); pode ser {@code null}
	 * @return as tarefas e os avisos
	 */
	public static Result parse(List<String> pages, @Nullable String ownerName) {
		List<JnpcTask> tasks = new ArrayList<>();
		List<String> problems = new ArrayList<>();

		for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
			// split("\\R"): quebra o texto em linhas, aceitando qualquer tipo de "enter".
			String[] lines = pages.get(pageIndex).split("\\R");
			for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
				String line = lines[lineIndex].trim();
				if (line.isEmpty()) {
					continue;
				}
				// Página e linha contadas a partir de 1, como o jogador vê.
				String where = "página " + (pageIndex + 1) + ", linha " + (lineIndex + 1);
				// "\\s+": um ou mais espaços.
				String[] words = line.split("\\s+");
				String keyword = normalize(words[0]);

				if (PATROL_WORDS.contains(keyword)) {
					parsePatrol(words, where, tasks, problems);
				} else if (FOLLOW_WORDS.contains(keyword)) {
					parseFollow(words, where, ownerName, tasks, problems);
				} else if (GATHER_WORDS.contains(keyword)) {
					parseGather(words, where, tasks, problems);
				} else if (HUNT_WORDS.contains(keyword)) {
					parseHunt(words, where, tasks, problems);
				} else if (EXPEDITION_WORDS.contains(keyword)) {
					tasks.add(parseExpedition(words));
				} else {
					problems.add(where + ": tarefa desconhecida \"" + words[0]
							+ "\". Use \"patrulhar [raio] [pacifico|ativo]\", \"seguir <jogador>\", "
							+ "\"minerar <alvo> [raio]\", \"coletar <alvo> [raio]\", \"caçar [alvo] [raio]\" ou \"expedição <bioma|estrutura|desconhecida>\".");
				}
			}
		}
		return new Result(List.copyOf(tasks), List.copyOf(problems));
	}

	/**
	 * Lê "patrulhar [raio] [modo]". O raio e o modo são opcionais e podem vir em qualquer ordem.
	 *
	 * @param words    palavras da linha (a primeira é "patrulhar")
	 * @param where    "página X, linha Y", para os avisos
	 * @param tasks    lista onde a tarefa válida é acrescentada
	 * @param problems lista onde os avisos são acrescentados
	 */
	private static void parsePatrol(String[] words, String where, List<JnpcTask> tasks, List<String> problems) {
		if (words.length > 3) {
			problems.add(where + ": use \"patrulhar [raio] [pacifico|ativo]\".");
			return;
		}
		Integer radius = null;
		IStillHereConfig.PatrolMode mode = null;
		for (int i = 1; i < words.length; i++) {
			String word = normalize(words[i]);
			if (PEACEFUL_WORDS.contains(word) && mode == null) {
				mode = IStillHereConfig.PatrolMode.PEACEFUL;
			} else if (ACTIVE_WORDS.contains(word) && mode == null) {
				mode = IStillHereConfig.PatrolMode.ACTIVE;
			} else if (word.matches("\\d{1,6}") && radius == null) {
				// Até 6 dígitos: cabe num int sem estourar; valores grandes são reduzidos abaixo.
				radius = Integer.parseInt(word);
			} else {
				problems.add(where + ": \"" + words[i] + "\" não é um raio (número) nem um modo (pacifico ou ativo).");
				return;
			}
		}
		int maxRadius = IStillHereConfig.PATROL_MAX_RADIUS.get();
		int finalRadius = radius != null ? radius : IStillHereConfig.patrolDefaultRadius();
		if (finalRadius < IStillHereConfig.PATROL_MIN_RADIUS.get()) {
			problems.add(where + ": o raio mínimo é " + IStillHereConfig.PATROL_MIN_RADIUS.get() + " blocos.");
			return;
		}
		if (finalRadius > maxRadius) {
			problems.add(where + ": raio " + finalRadius + " é maior que o máximo do servidor; usando " + maxRadius + ".");
			finalRadius = maxRadius;
		}
		tasks.add(new JnpcTask.Patrol(finalRadius, mode));
	}

	/**
	 * Lê "seguir &lt;jogador&gt;".
	 *
	 * @param words     palavras da linha
	 * @param where     "página X, linha Y"
	 * @param ownerName nome do jogador, ou {@code null}
	 * @param tasks     lista de tarefas
	 * @param problems  lista de avisos
	 */
	private static void parseFollow(String[] words, String where, @Nullable String ownerName,
			List<JnpcTask> tasks, List<String> problems) {
		if (words.length != 2) {
			problems.add(where + ": use \"seguir <jogador>\", com o nome de um jogador.");
			return;
		}
		String target = words[1];
		if (!PLAYER_NAME.matcher(target).matches()) {
			problems.add(where + ": \"" + target + "\" não é um nome de jogador válido.");
			return;
		}
		if (ownerName != null && target.equalsIgnoreCase(ownerName)) {
			problems.add(where + ": o JNPC não pode seguir a si mesmo (ele é o próprio personagem do jogador).");
			return;
		}
		tasks.add(new JnpcTask.Follow(target));
	}

	/**
	 * Lê uma linha de minerar/coletar ("minerar carvão", "coletar carvalho escuro 20",
	 * "minerar #c:ores/iron 16").
	 *
	 * <p>Se a última palavra for um número, ela é o raio; o resto (depois da palavra-chave) é o alvo.
	 * O alvo com "#" é uma tag direta; sem "#", é procurado no arquivo de apelidos.
	 *
	 * <p>ARMADILHA: a tag precisa existir no servidor. Uma tag escrita errado ("#c:ore/iron") não dá
	 * erro no jogo, só fica vazia; por isso conferimos aqui e avisamos o jogador.
	 *
	 * @param words    as palavras da linha (a primeira é a palavra-chave)
	 * @param where    página e linha, para os avisos
	 * @param tasks    lista onde a tarefa válida é acrescentada
	 * @param problems lista onde os avisos são acrescentados
	 */
	private static void parseGather(String[] words, String where, List<JnpcTask> tasks, List<String> problems) {
		String verb = words[0].toLowerCase(Locale.ROOT);
		int end = words.length; // o alvo vai de words[1] até words[end - 1]
		Integer radius = null;
		if (words.length >= 3 && words[words.length - 1].matches("\\d{1,6}")) {
			// Até 6 dígitos: cabe num int sem estourar; valores grandes são reduzidos abaixo.
			radius = Integer.parseInt(words[words.length - 1]);
			end--;
		}
		if (end < 2) {
			problems.add(where + ": use \"" + verb + " <alvo> [raio]\", ex.: \"" + verb + " carvão 16\".");
			return;
		}
		String target = String.join(" ", List.of(words).subList(1, end));

		TagKey<Block> tag;
		if (target.startsWith("#")) {
			tag = TargetAliases.parseTag(target);
			if (tag == null) {
				problems.add(where + ": \"" + target + "\" não é um nome de tag válido (ex.: #c:ores/iron).");
				return;
			}
		} else {
			tag = TargetAliases.find(target);
			if (tag == null) {
				problems.add(where + ": alvo desconhecido \"" + target
						+ "\". Use um apelido (ex.: carvão, ferro, madeira) ou uma tag com # (ex.: #c:ores/iron).");
				return;
			}
		}
		// BuiltInRegistries.BLOCK.get(tag): a lista de blocos da tag, se a tag existe no servidor.
		if (BuiltInRegistries.BLOCK.get(tag).isEmpty()) {
			problems.add(where + ": a tag #" + tag.location() + " não existe neste servidor.");
			return;
		}
		int maxRadius = IStillHereConfig.GATHER_MAX_RADIUS.get();
		int finalRadius = radius != null ? radius : IStillHereConfig.gatherDefaultRadius();
		if (finalRadius < IStillHereConfig.GATHER_MIN_RADIUS.get()) {
			problems.add(where + ": o raio mínimo é " + IStillHereConfig.GATHER_MIN_RADIUS.get() + " blocos.");
			return;
		}
		if (finalRadius > maxRadius) {
			problems.add(where + ": raio " + finalRadius + " é maior que o máximo do servidor; usando " + maxRadius + ".");
			finalRadius = maxRadius;
		}
		tasks.add(new JnpcTask.Gather(verb, target, tag, finalRadius));
	}

	/**
	 * Lê uma linha de caçar ("caçar", "caçar 16", "caçar vaca", "caçar porcos 20", "hunt #c:animals").
	 *
	 * <p>Se a última palavra for um número, ela é o raio; o resto (depois da palavra-chave), se houver,
	 * é o alvo: um apelido do arquivo jnpc_hunt_targets, ou direto um tipo de entidade
	 * ("minecraft:cow") ou uma tag com "#".
	 *
	 * <p>ARMADILHA: uma espécie fora da tag i_still_here:jnpc_huntable nunca seria caçada (HuntRules),
	 * então a linha é recusada já aqui, com aviso, em vez de o JNPC ficar procurando à toa. Para uma
	 * tag, só conferimos que ela existe: os animais dela que não forem caçáveis são ignorados na hora.
	 *
	 * <p>PATRULHA PACÍFICA ANTES (decisão do usuário no fechamento da Fase 3): a patrulha pacífica não
	 * caça. Um "caçar" escrito DEPOIS de uma linha "patrulhar" pacífica é recusado com aviso; escrito
	 * antes, vale (a ordem das linhas é a prioridade). O modo considerado é o que vale agora (o do
	 * livro ou, sem a palavra de modo, o padrão da config). Recusada aqui, a linha também não entra
	 * na caça do "sem comida" (JnpcBrain.firstHuntTask só vê as tarefas válidas).
	 *
	 * @param words    as palavras da linha (a primeira é a palavra-chave)
	 * @param where    página e linha, para os avisos
	 * @param tasks    lista onde a tarefa válida é acrescentada
	 * @param problems lista onde os avisos são acrescentados
	 */
	private static void parseHunt(String[] words, String where, List<JnpcTask> tasks, List<String> problems) {
		String verb = words[0].toLowerCase(Locale.ROOT);
		int end = words.length; // o alvo vai de words[1] até words[end - 1] (pode ser vazio)
		Integer radius = null;
		if (words.length >= 2 && words[words.length - 1].matches("\\d{1,6}")) {
			radius = Integer.parseInt(words[words.length - 1]);
			end--;
		}
		String target = end > 1 ? String.join(" ", List.of(words).subList(1, end)) : "";
		HuntTarget filter = HuntTarget.ANY;
		if (!target.isEmpty()) {
			// Apelido primeiro; sem apelido, o texto pode ser um tipo de entidade ou uma tag escritos direto.
			String text = target.startsWith("#") ? target : HuntTargetAliases.find(target);
			if (text == null) {
				text = target;
			}
			filter = huntTarget(text);
			if (filter == null) {
				problems.add(where + ": alvo desconhecido \"" + target
						+ "\". Use um animal (ex.: vaca, porco, galinha), uma tag com # ou nada (qualquer animal caçável).");
				return;
			}
			// Aviso próprio para os mobs que não podem ser caçados por enquanto (tag jnpc_hunt_unavailable,
			// padrão: Phantom). Vem antes da conferência geral, para o jogador saber que não é erro de escrita.
			if (filter.type() != null && filter.type().builtInRegistryHolder().is(HuntRules.HUNT_UNAVAILABLE)) {
				problems.add(where + ": não é possível caçar " + filter.type().getDescription().getString() + " no momento.");
				return;
			}
			if (filter.type() != null && !filter.type().builtInRegistryHolder().is(HuntRules.HUNTABLE)) {
				problems.add(where + ": \"" + target + "\" não está na lista de animais caçáveis do servidor (tag i_still_here:jnpc_huntable).");
				return;
			}
		}
		int maxRadius = IStillHereConfig.GATHER_MAX_RADIUS.get();
		int finalRadius = radius != null ? radius : IStillHereConfig.gatherDefaultRadius();
		if (finalRadius < IStillHereConfig.GATHER_MIN_RADIUS.get()) {
			problems.add(where + ": o raio mínimo é " + IStillHereConfig.GATHER_MIN_RADIUS.get() + " blocos.");
			return;
		}
		if (finalRadius > maxRadius) {
			problems.add(where + ": raio " + finalRadius + " é maior que o máximo do servidor; usando " + maxRadius + ".");
			finalRadius = maxRadius;
		}
		boolean afterPeacefulPatrol = tasks.stream().anyMatch(task -> task instanceof JnpcTask.Patrol patrol
				&& patrol.effectiveMode() == IStillHereConfig.PatrolMode.PEACEFUL);
		if (afterPeacefulPatrol) {
			problems.add(where + ": \"" + verb + "\" vem depois de uma patrulha pacífica, que não caça. "
					+ "Ponha esta linha antes do \"patrulhar\" ou use a patrulha ativa.");
			return;
		}
		tasks.add(new JnpcTask.Hunt(verb, target, filter, finalRadius));
	}

	/**
	 * Lê uma linha "expedição &lt;lugar&gt;". Nunca recusa: sem lugar, ou com "desconhecida(s)", é uma
	 * expedição às terras desconhecidas. Se o lugar existe e foi desbloqueado, quem confere é o
	 * ToDoListBook (precisa do jogador e dos registros do mundo).
	 *
	 * @param words as palavras da linha (a primeira é "expedição")
	 * @return a tarefa
	 */
	static JnpcTask.Expedition parseExpedition(String[] words) {
		String verb = words[0].toLowerCase(Locale.ROOT);
		return new JnpcTask.Expedition(verb, expeditionTarget(words));
	}

	/**
	 * O alvo de uma linha de expedição, no formato guardado na tarefa: minúsculas, sem acento, com "_"
	 * entre as palavras ("floresta escura" vira "floresta_escura"; "minecraft:dark_forest" fica igual).
	 *
	 * @param words as palavras da linha
	 * @return o alvo, ou "" para as terras desconhecidas
	 */
	public static String expeditionTarget(String[] words) {
		if (words.length < 2) {
			return "";
		}
		String last = normalize(words[words.length - 1]);
		if (UNKNOWN_WORDS.contains(last) && (words.length == 2 || (words.length == 3 && UNKNOWN_PREFIXES.contains(normalize(words[1]))))) {
			return "";
		}
		StringBuilder target = new StringBuilder();
		for (int i = 1; i < words.length; i++) {
			if (i > 1) {
				target.append('_');
			}
			target.append(normalize(words[i]));
		}
		return target.toString();
	}

	/**
	 * Diz se uma linha do livro é uma expedição (para o ToDoListBook trocar o alvo de uma linha).
	 *
	 * @param line a linha
	 * @return {@code true} se a primeira palavra é "expedição" ou "expedition"
	 */
	public static boolean isExpeditionLine(String line) {
		String[] words = line.trim().split("\\s+");
		return words.length > 0 && EXPEDITION_WORDS.contains(normalize(words[0]));
	}

	/**
	 * Converte o texto de um alvo de caça ("#tag" ou "namespace:tipo") num HuntTarget, conferindo
	 * se a tag ou o tipo existem neste servidor.
	 *
	 * @param text o texto
	 * @return o alvo, ou {@code null} se o nome é inválido ou não existe
	 */
	private static @Nullable HuntTarget huntTarget(String text) {
		boolean isTag = text.startsWith("#");
		Identifier id = Identifier.tryParse(isTag ? text.substring(1) : text);
		if (id == null) {
			return null;
		}
		if (isTag) {
			TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, id);
			// get(tag): a lista de tipos da tag, se ela existe no servidor.
			return BuiltInRegistries.ENTITY_TYPE.get(tag).isPresent() ? new HuntTarget(tag, null) : null;
		}
		// getOptional: o tipo com esse nome, se existe (sem cair no tipo padrão do registro).
		return BuiltInRegistries.ENTITY_TYPE.getOptional(id).map(type -> new HuntTarget(null, type)).orElse(null);
	}

	/**
	 * Deixa uma palavra em minúsculas e sem acentos ("Pacífico" vira "pacifico").
	 *
	 * @param word palavra do livro
	 * @return palavra normalizada
	 */
	private static String normalize(String word) {
		// NFD separa a letra do acento; a regex \p{M} apaga os acentos soltos.
		// Locale.ROOT: minúsculas iguais em qualquer idioma do sistema.
		return Normalizer.normalize(word, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
	}
}
