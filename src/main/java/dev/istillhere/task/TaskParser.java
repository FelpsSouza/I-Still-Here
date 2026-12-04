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
 *  - Linha com erro: é avisada e ignorada; as outras continuam valendo (decisão da Fase 2).
 *  - Raio acima do máximo da config: reduzido ao máximo, com aviso.
 *
 * Esta classe só lê texto: não conhece jogadores nem o mundo. Por isso pode ser usada tanto ao
 * editar o livro (para avisar erros no chat) quanto no nascimento do JNPC (para ler as tarefas).
 *
 * CONEXÕES: chamado por ToDoListBook (edição e leitura); usa IStillHereConfig.
 */
package dev.istillhere.task;

import dev.istillhere.config.IStillHereConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Leitor do texto do To Do List.
 */
public final class TaskParser {

	/** Palavras que significam "patrulhar". Para aceitar um sinônimo, acrescente aqui (em minúsculas). */
	private static final Set<String> PATROL_WORDS = Set.of("patrulhar", "patrol");

	/** Palavras que significam "seguir". Para aceitar um sinônimo, acrescente aqui (em minúsculas). */
	private static final Set<String> FOLLOW_WORDS = Set.of("seguir", "follow");

	/**
	 * Formato de um nome de jogador do Minecraft: de 1 a 16 letras, números ou "_".
	 * Pattern = expressão regular, uma "máscara" de texto.
	 */
	private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

	/** Menor raio aceito, em blocos. Menos que isso o JNPC mal sairia do lugar. */
	private static final int MIN_PATROL_RADIUS = 2;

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
				} else {
					problems.add(where + ": tarefa desconhecida \"" + words[0] + "\". Use \"patrulhar <raio>\" ou \"seguir <jogador>\".");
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
}
