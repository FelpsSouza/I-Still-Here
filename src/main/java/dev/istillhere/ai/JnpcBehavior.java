/*
 * JnpcBehavior.java: o "contrato" de um comportamento do JNPC (patrulhar, seguir, minerar, caçar,
 * guardar a bolsa, voltar para casa...).
 *
 * INTERFACE: em Java, uma interface lista métodos que uma classe promete ter. O cérebro (JnpcBrain)
 * só conhece esta interface; cada comportamento a implementa do seu jeito. Assim o cérebro não
 * precisa saber os detalhes de cada tarefa.
 *
 * CONEXÕES: implementada por PatrolBehavior, FollowBehavior, GatherBehavior, HuntBehavior,
 * DepositBehavior, TreeReplantBehavior, ReturnHomeBehavior e StarvingBehavior;
 * chamada pelo JnpcBrain a cada tick; o JnpcHunger lê o workload() para cobrar a fome.
 */
package dev.istillhere.ai;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Um comportamento ativo do JNPC.
 */
public interface JnpcBehavior {

	/**
	 * Roda a cada tick, ANTES do navegador e da física: decide o que fazer neste tick (pedir um
	 * caminho, parar, trocar de tarefa pelo cérebro...).
	 *
	 * @param brain o cérebro do JNPC (dá acesso ao JNPC, ao navegador e à base)
	 */
	void tick(JnpcBrain brain);

	/**
	 * Texto curto para o /istillhere list (ex.: "patrulhando (raio 16, pacífico)").
	 *
	 * @return a descrição em português
	 */
	String describe();

	/**
	 * Quanto este comportamento cansa o JNPC (decide o custo de fome por minuto, ver Workload).
	 * Por padrão, {@link Workload#LIGHT}: patrulhar, seguir e voltar para casa são "só andar".
	 * Comportamentos pesados (minerar, coletar) e o parado do "sem comida" mudam isso.
	 *
	 * @return o peso da atividade
	 */
	default Workload workload() {
		return Workload.LIGHT;
	}

	/**
	 * Avisado quando QUALQUER jogador real troca de dimensão (portal, comando). Usado pelo "seguir".
	 * Por padrão não faz nada.
	 *
	 * @param brain       o cérebro deste JNPC
	 * @param player      quem trocou de dimensão
	 * @param origin      de onde saiu
	 * @param destination para onde foi
	 */
	default void onPlayerChangedDimension(JnpcBrain brain, ServerPlayer player, ResourceKey<Level> origin, ResourceKey<Level> destination) {
	}

	/**
	 * Avisado quando o PRÓPRIO JNPC troca de dimensão (atravessou um portal). Por padrão não faz nada.
	 *
	 * @param brain o cérebro deste JNPC
	 */
	default void onSelfChangedDimension(JnpcBrain brain) {
	}

	/**
	 * O comportamento que este vai retomar quando acabar, se ele é um "trabalho de dentro" de outro
	 * (ex.: o corte de árvore e o replantio da patrulha voltam para a patrulha). Por padrão, nenhum.
	 *
	 * <p>Usado por JnpcBrain.currentPatrol: durante o corte de árvore, o JNPC continua "patrulhando"
	 * para as regras da patrulha (modo pacífico ou ativo, raio). Sem isso, o corte não sabia que a
	 * patrulha era pacífica e o JNPC lutava em vez de fugir (visto no teste de 2026-12-07).
	 *
	 * @return o comportamento a retomar, ou {@code null}
	 */
	default @Nullable JnpcBehavior resumesTo() {
		return null;
	}
}
