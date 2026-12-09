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
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Uma tarefa do JNPC: patrulhar, seguir, minerar, coletar, caçar ou expedição.
 */
public sealed interface JnpcTask permits JnpcTask.Patrol, JnpcTask.Follow, JnpcTask.Gather, JnpcTask.Hunt, JnpcTask.Expedition {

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

		/**
		 * A linha como o JNPC a entendeu, para mostrar de volta ao jogador.
		 *
		 * @return por exemplo "patrulhar 16 ativo"
		 */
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

		/**
		 * A linha como o JNPC a entendeu, para mostrar de volta ao jogador.
		 *
		 * @return por exemplo "seguir Bob"
		 */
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

	/**
	 * "minerar &lt;alvo&gt; [raio]" ou "coletar &lt;alvo&gt; [raio]": quebrar os blocos de uma tag
	 * em volta da base e guardar o que cair na bolsa de expedição. As duas palavras fazem a mesma
	 * coisa; existem as duas porque soa natural escrever "minerar ferro" e "coletar madeira".
	 *
	 * @param verb   a palavra usada no livro ("minerar", "coletar"...), só para mostrar de volta
	 * @param target o alvo como foi escrito no livro (apelido ou "#tag"), só para mostrar de volta
	 * @param tag    a tag de blocos a quebrar (já conferida pelo TaskParser)
	 * @param radius raio em blocos em volta da base (já limitado ao máximo da config)
	 */
	record Gather(String verb, String target, TagKey<Block> tag, int radius) implements JnpcTask {

		/**
		 * A linha como o JNPC a entendeu, para mostrar de volta ao jogador.
		 *
		 * @return por exemplo "minerar ferro 16"
		 */
		@Override
		public String describe() {
			return this.verb + " " + this.target + " " + this.radius;
		}

		/**
		 * Diz se a palavra do livro foi "minerar" (ou "mine"), para o /istillhere list dizer
		 * "minerando" ou "coletando".
		 *
		 * @return {@code true} para minerar
		 */
		public boolean isMining() {
			String word = this.verb.toLowerCase(Locale.ROOT);
			return word.equals("minerar") || word.equals("mine");
		}
	}

	/**
	 * "caçar [alvo] [raio]" (Fase 3, etapa 7c): caçar animais em volta da base e guardar a carne, o
	 * couro e o XP na bolsa de expedição. Sem alvo, qualquer animal caçável.
	 *
	 * @param verb   a palavra usada no livro ("caçar" ou "hunt"), só para mostrar de volta
	 * @param target o alvo como foi escrito no livro, ou "" se a linha não tinha alvo
	 * @param filter quais animais procurar (já conferido pelo TaskParser)
	 * @param radius raio em blocos em volta da base (já limitado ao máximo da config)
	 */
	record Hunt(String verb, String target, HuntTarget filter, int radius) implements JnpcTask {

		/**
		 * A linha como o JNPC a entendeu, para mostrar de volta ao jogador.
		 *
		 * @return por exemplo "caçar vaca 12"
		 */
		@Override
		public String describe() {
			return this.verb + (this.target.isEmpty() ? "" : " " + this.target) + " " + this.radius;
		}
	}
	/**
	 * "expedição &lt;bioma|estrutura|desconhecida&gt;" (Fase 5, pedido do usuário em 2026-12-07): o JNPC
	 * vira só dados, viaja pela conta até um lugar que o jogador real já pisou, trabalha lá por
	 * expedition.work_minutes (rendimento por valor esperado) e volta para a base.
	 *
	 * <p>O alvo é só o texto: biomas e estruturas são registros "dinâmicos" (vêm dos dados do mundo e dos
	 * datapacks), que o TaskParser não enxerga. Quem confere se o jogador desbloqueou o lugar é o
	 * ToDoListBook, ao editar o livro (e troca a linha por "expedição desconhecida" se não), e o
	 * ExpeditionBehavior, na hora de sair.
	 *
	 * @param verb   a palavra usada no livro ("expedição" ou "expedition"), só para mostrar de volta
	 * @param target o lugar em minúsculas, com "_" no lugar dos espaços (ex.: "minecraft:plains", "dark_forest"),
	 *               ou "" para as terras desconhecidas
	 */
	record Expedition(String verb, String target) implements JnpcTask {

		/** @return {@code true} se é uma expedição às terras desconhecidas */
		public boolean isUnknown() {
			return this.target.isEmpty();
		}

		@Override
		public String describe() {
			return this.verb + " " + (this.isUnknown() ? "desconhecida" : this.target);
		}
	}
}
