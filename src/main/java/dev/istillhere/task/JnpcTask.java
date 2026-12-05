/*
 * JnpcTask.java: uma tarefa lida do livro To Do List (uma linha do livro = uma tarefa).
 *
 * As tarefas são só DADOS: dizem o que fazer, não como. Quem executa é o cérebro do JNPC
 * (pacote ai). A ordem na lista é a prioridade (DESIGN.md, "Formato do texto").
 *
 * "sealed interface ... permits": em Java, isso diz que só os tipos listados podem ser tarefas.
 * Assim, um "switch" sobre uma tarefa é obrigado a tratar todos os tipos (o compilador confere).
 *
 * "record": classe curta só de dados; o Java cria sozinho o construtor e os "getters" (radius(), ...).
 *
 * CONEXÕES: criadas pelo TaskParser; guardadas pelo JnpcBrain; descritas no chat pelo ToDoListBook
 * e no /istillhere list.
 */
package dev.istillhere.task;

import dev.istillhere.config.IStillHereConfig;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * Uma tarefa do JNPC: patrulhar ou seguir.
 * TODO(fase3): minerar e coletar.
 */
public sealed interface JnpcTask permits JnpcTask.Patrol, JnpcTask.Follow {

	/**
	 * Texto curto da tarefa para o chat (ex.: "patrulhar 16 ativo").
	 *
	 * @return a descrição em português
	 */
	String describe();

	/**
	 * "patrulhar [raio] [pacifico ou ativo]": andar em volta da base.
	 *
	 * @param radius raio em blocos (já limitado ao máximo da config)
	 * @param mode   modo escrito no livro, ou {@code null} se o livro não disse: nesse caso vale o padrão
	 *               da config NA HORA da patrulha (assim, mudar a config muda os JNPCs que usam o padrão)
	 */
	record Patrol(int radius, @Nullable IStillHereConfig.PatrolMode mode) implements JnpcTask {

		/**
		 * O modo que vale agora: o do livro, ou o padrão da config.
		 *
		 * @return pacífico ou ativo
		 */
		public IStillHereConfig.PatrolMode effectiveMode() {
			return this.mode != null ? this.mode : IStillHereConfig.PATROL_DEFAULT_MODE.get();
		}

		@Override
		public String describe() {
			String modeName = modeName(this.effectiveMode());
			return "patrulhar " + this.radius + " " + (this.mode != null ? modeName : modeName + " (padrão do servidor)");
		}

		/**
		 * Nome do modo em português, como no livro.
		 *
		 * @param mode o modo
		 * @return "pacifico" ou "ativo"
		 */
		public static String modeName(IStillHereConfig.PatrolMode mode) {
			return switch (mode) {
				case PEACEFUL -> "pacifico";
				case ACTIVE -> "ativo";
			};
		}
	}

	/**
	 * "seguir &lt;jogador&gt;": acompanhar, defender e apoiar outro jogador.
	 *
	 * @param targetName nome do jogador como escrito no livro (comparado sem diferença de maiúsculas)
	 */
	record Follow(String targetName) implements JnpcTask {

		@Override
		public String describe() {
			return "seguir " + this.targetName;
		}

		/**
		 * Compara um nome com o alvo, sem diferença de maiúsculas (nomes do Minecraft não diferenciam).
		 *
		 * @param name nome de um jogador
		 * @return {@code true} se é o alvo
		 */
		public boolean isTarget(String name) {
			return this.targetName.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT));
		}
	}
}
