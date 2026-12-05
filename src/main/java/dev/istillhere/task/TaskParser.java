/*
 * ARQUIVO: TaskParser.java
 * PAPEL NO MOD: transforma o texto do livro To Do List numa lista de tarefas (JnpcTask) e numa
 * lista de avisos para o jogador.
 *
 * FORMATO DO TEXTO (decidido na Fase 2):
 *  - Uma tarefa por linha; linhas vazias são ignoradas; a ordem das linhas é a prioridade.
 *  - Palavras em português ou inglês, sem diferença entre maiúsculas e minúsculas:
 *      "patrulhar 16" / "patrol 16"   -> patrulhar num raio de 16 blocos em volta da base
 *      "patrulhar"    / "patrol"      -> raio padrão da config (16)
 *      "seguir Bob"   / "follow Bob"  -> seguir o jogador Bob
 *      "minerar carvão 16" / "mine coal 16"        -> quebrar minérios de carvão num raio de 16
 *      "coletar madeira"   / "collect wood"        -> cortar troncos no raio padrão da config
 *      "minerar #c:ores/iron 20"                   -> alvo direto por tag ("#" na frente)
 *    O alvo de minerar/coletar é um apelido do arquivo de apelidos (TargetAliases) ou uma tag.
 *    Apelidos podem ter mais de uma palavra ("carvalho escuro"); o número, se houver, é a última.
 *  - Linha com erro: é avisada e ignorada; as outras continuam valendo (decisão da Fase 2).
 *  - Raio acima do máximo da config: reduzido ao máximo, com aviso.
 *
 * Esta classe só lê texto: não conhece jogadores nem o mundo. Por isso pode ser usada tanto ao
 * editar o livro (para avisar erros no chat) quanto no nascimento do JNPC (para ler as tarefas).
 *
 * CONEXÕES: chamado por ToDoListBook (edição e leitura); usa IStillHereConfig e TargetAliases.
 */
package dev.istillhere.task;

import dev.istillhere.config.IStillHereConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * Leitor do texto do To Do List.
 */
public final class TaskParser {

	/** Palavras que significam "patrulhar". Para aceitar um sinônimo, acrescente aqui (em minúsculas). */
	private static final Set<String> PATROL_WORDS = Set.of("patrulhar", "patrol");

	/** Palavras que significam "seguir". Para aceitar um sinônimo, acrescente aqui (em minúsculas). */
	private static final Set<String> FOLLOW_WORDS = Set.of("seguir", "follow");

	/**
	 * Palavras que significam "minerar" ou "coletar" (as duas fazem a mesma coisa, ver
	 * JnpcTask.Gather). Para aceitar um sinônimo, acrescente aqui (em minúsculas).
	 */
	private static final Set<String> GATHER_WORDS = Set.of("minerar", "mine", "coletar", "collect");

	/**
	 * Formato de um nome de jogador do Minecraft: de 1 a 16 letras, números ou "_".
	 * Pattern = expressão regular, uma "máscara" de texto.
	 */
	private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

	/** Menor raio aceito, em blocos. Menos que isso o JNPC mal sairia do lugar. */
	private static final int MIN_PATROL_RADIUS = 2;

	/** Menor raio aceito para minerar/coletar, em blocos (o braço alcança uns 4,5 blocos). */
	private static final int MIN_GATHER_RADIUS = 2;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private TaskParser() {
	}

	/**
	 * Resultado da leitura.
	 *
	 * @param tasks    as tarefas válidas, na ordem de prioridade
	 * @param problems avisos para o jogador (já com página e linha), vazios se tudo estiver certo
	 */
	public record Result(List<JnpcTask> tasks, List<String> problems) {
	}

	/**
	 * Lê as páginas do livro.
	 *
	 * @param pages     o texto de cada página, na ordem do livro
	 * @param ownerName nome do dono do livro, para recusar "seguir" a si mesmo; pode ser {@code null}
	 * @return as tarefas válidas e os avisos
	 */
	public static Result parse(List<String> pages, String ownerName) {
		List<JnpcTask> tasks = new ArrayList<>();
		List<String> problems = new ArrayList<>();
		IStillHereConfig config = IStillHereConfig.get();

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
				// "\\s+": um ou mais espaços. Locale.ROOT: minúsculas iguais em qualquer idioma do sistema.
				String[] words = line.split("\\s+");
				String keyword = words[0].toLowerCase(Locale.ROOT);

				if (PATROL_WORDS.contains(keyword)) {
					parsePatrol(words, where, config, tasks, problems);
				} else if (FOLLOW_WORDS.contains(keyword)) {
					parseFollow(words, where, ownerName, tasks, problems);
				} else if (GATHER_WORDS.contains(keyword)) {
					parseGather(words, where, config, tasks, problems);
				} else {
					problems.add(where + ": tarefa desconhecida \"" + words[0] + "\". Use \"patrulhar <raio>\", \"seguir <jogador>\", "
							+ "\"minerar <alvo> <raio>\" ou \"coletar <alvo> <raio>\".");
				}
			}
		}
		return new Result(List.copyOf(tasks), List.copyOf(problems));
	}

	/**
	 * Lê uma linha de patrulha ("patrulhar" ou "patrulhar 16").
	 *
	 * @param words    as palavras da linha (a primeira é a palavra-chave)
	 * @param where    página e linha, para os avisos
	 * @param config   a config (raio padrão e máximo)
	 * @param tasks    lista onde a tarefa válida é acrescentada
	 * @param problems lista onde os avisos são acrescentados
	 */
	private static void parsePatrol(String[] words, String where, IStillHereConfig config,
			List<JnpcTask> tasks, List<String> problems) {
		if (words.length > 2) {
			problems.add(where + ": use \"patrulhar <raio>\", com um número só.");
			return;
		}
		int radius = config.defaultPatrolRadius;
		if (words.length == 2) {
			try {
				radius = Integer.parseInt(words[1]);
			} catch (NumberFormatException e) {
				// Não era um número inteiro (ex.: "patrulhar dez").
				problems.add(where + ": \"" + words[1] + "\" não é um número de blocos.");
				return;
			}
		}
		if (radius < MIN_PATROL_RADIUS) {
			problems.add(where + ": o raio mínimo é " + MIN_PATROL_RADIUS + " blocos.");
			return;
		}
		if (radius > config.maxPatrolRadius) {
			problems.add(where + ": raio " + radius + " é maior que o máximo do servidor; usando " + config.maxPatrolRadius + ".");
			radius = config.maxPatrolRadius;
		}
		tasks.add(new JnpcTask.Patrol(radius));
	}

	/**
	 * Lê uma linha de seguir ("seguir Bob").
	 *
	 * <p>Não dá para saber aqui se o jogador existe (ele pode estar offline). O nome só é conferido
	 * pelo formato; quem procura o jogador é a IA do JNPC, na hora de seguir.
	 *
	 * @param words     as palavras da linha
	 * @param where     página e linha, para os avisos
	 * @param ownerName nome do dono do livro (pode ser {@code null})
	 * @param tasks     lista onde a tarefa válida é acrescentada
	 * @param problems  lista onde os avisos são acrescentados
	 */
	private static void parseFollow(String[] words, String where, String ownerName,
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
			problems.add(where + ": o JNPC não pode seguir o próprio dono.");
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
	 * <p>ARMADILHA: a tag precisa existir no servidor. Uma tag escrita errado ("#c:ore/iron") não
	 * dá erro no jogo, só fica vazia; por isso conferimos aqui e avisamos o jogador.
	 *
	 * @param words    as palavras da linha (a primeira é a palavra-chave)
	 * @param where    página e linha, para os avisos
	 * @param config   a config (raio padrão e máximo)
	 * @param tasks    lista onde a tarefa válida é acrescentada
	 * @param problems lista onde os avisos são acrescentados
	 */
	private static void parseGather(String[] words, String where, IStillHereConfig config,
			List<JnpcTask> tasks, List<String> problems) {
		String verb = words[0].toLowerCase(Locale.ROOT);
		int end = words.length; // o alvo vai de words[1] até words[end - 1]
		int radius = config.defaultGatherRadius;
		if (words.length >= 3 && words[words.length - 1].matches("-?\\d+")) {
			try {
				radius = Integer.parseInt(words[words.length - 1]);
			} catch (NumberFormatException e) {
				// Só acontece com um número grande demais para um int (ex.: 99999999999).
				problems.add(where + ": o raio \"" + words[words.length - 1] + "\" é grande demais.");
				return;
			}
			end--;
		}
		if (end < 2) {
			problems.add(where + ": use \"" + verb + " <alvo> <raio>\", ex.: \"" + verb + " carvão 16\".");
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
				problems.add(where + ": alvo desconhecido \"" + target + "\". Use um apelido (ex.: carvão, ferro, madeira) ou uma tag com #.");
				return;
			}
		}
		// BuiltInRegistries.BLOCK.get(tag): a lista de blocos da tag, se a tag existe no servidor.
		if (BuiltInRegistries.BLOCK.get(tag).isEmpty()) {
			problems.add(where + ": a tag #" + tag.location() + " não existe neste servidor.");
			return;
		}
		if (radius < MIN_GATHER_RADIUS) {
			problems.add(where + ": o raio mínimo é " + MIN_GATHER_RADIUS + " blocos.");
			return;
		}
		if (radius > config.maxGatherRadius) {
			problems.add(where + ": raio " + radius + " é maior que o máximo do servidor; usando " + config.maxGatherRadius + ".");
			radius = config.maxGatherRadius;
		}
		tasks.add(new JnpcTask.Gather(verb, target, tag, radius));
	}
}
