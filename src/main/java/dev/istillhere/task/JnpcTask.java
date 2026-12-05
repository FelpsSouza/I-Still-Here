/*
 * ARQUIVO: JnpcTask.java
 * PAPEL NO MOD: os tipos de tarefa que o JNPC entende: patrulhar e seguir (Fase 2), minerar e
 * coletar (Fase 3).
 *
 * Uma tarefa é só a "ordem" lida do livro (ex.: "patrulhar 16"). Quem executa a ordem é a IA do
 * JNPC (pacote dev.istillhere.ai). A lista de tarefas sai do livro pelo TaskParser, na ordem das
 * linhas: a primeira linha tem a maior prioridade.
 *
 * SEALED INTERFACE: "sealed ... permits" diz ao Java que só existem estes tipos de tarefa. Assim,
 * um "switch" sobre a tarefa avisa no compilador se esquecermos de tratar algum tipo.
 *
 * CONEXÕES: criado por TaskParser; usado por JnpcBrain.
 */
package dev.istillhere.task;

import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * Uma tarefa do To Do List.
 */
public sealed interface JnpcTask permits JnpcTask.Patrol, JnpcTask.Follow, JnpcTask.Gather {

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

	/**
	 * Minerar ou coletar: quebrar os blocos de uma tag em volta da base e guardar o que cair na
	 * bolsa de expedição. As duas palavras fazem a mesma coisa; existem as duas porque soa natural
	 * escrever "minerar ferro" e "coletar madeira".
	 *
	 * @param verb   a palavra usada no livro ("minerar", "coletar"...), só para mostrar de volta
	 * @param target o alvo como foi escrito no livro (apelido ou "#tag"), só para mostrar de volta
	 * @param tag    a tag de blocos a quebrar (já conferida pelo TaskParser)
	 * @param radius raio em blocos em volta da base (já limitado ao máximo da config)
	 */
	record Gather(String verb, String target, TagKey<Block> tag, int radius) implements JnpcTask {
		@Override
		public String describe() {
			return this.verb + " " + this.target + " " + this.radius;
		}
	}
}
