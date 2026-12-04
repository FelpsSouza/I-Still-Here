/*
 * ARQUIVO: JnpcTask.java
 * PAPEL NO MOD: os tipos de tarefa que o JNPC entende na Fase 2: patrulhar e seguir.
 *
 * Uma tarefa é só a "ordem" lida do livro (ex.: "patrulhar 16"). Quem executa a ordem é a IA do
 * JNPC (pacote dev.istillhere.ai). A lista de tarefas sai do livro pelo TaskParser, na ordem das
 * linhas: a primeira linha tem a maior prioridade.
 *
 * SEALED INTERFACE: "sealed ... permits" diz ao Java que só existem estes tipos de tarefa. Assim,
 * um "switch" sobre a tarefa avisa no compilador se esquecermos de tratar algum tipo.
 *
 * CONEXÕES: criado por TaskParser; usado por JnpcBrain. TODO(fase3): minerar e coletar.
 */
package dev.istillhere.task;

/**
 * Uma tarefa do To Do List.
 */
public sealed interface JnpcTask permits JnpcTask.Patrol, JnpcTask.Follow {

	/** @return a tarefa escrita do jeito que aparece no chat e no /istillhere list */
	String describe();

	/**
	 * Patrulhar: andar por pontos aleatórios em volta da base.
	 *
	 * @param radius raio em blocos em volta da base (já limitado ao máximo da config)
	 */
	record Patrol(int radius) implements JnpcTask {
		@Override
		public String describe() {
			return "patrulhar " + this.radius;
		}
	}

	/**
	 * Seguir um jogador como companheiro.
	 *
	 * @param targetName o nome do jogador a seguir, como foi escrito no livro
	 */
	record Follow(String targetName) implements JnpcTask {
		@Override
		public String describe() {
			return "seguir " + this.targetName;
		}
	}
}
