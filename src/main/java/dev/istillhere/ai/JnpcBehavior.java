/*
 * ARQUIVO: JnpcBehavior.java
 * PAPEL NO MOD: o "contrato" de um comportamento do JNPC. Cada comportamento é a execução de uma
 * tarefa (patrulhar, seguir) ou de uma situação (voltar para casa).
 *
 * O JnpcBrain guarda UM comportamento ativo por vez e chama tick() nele a cada tick. O
 * comportamento decide para onde andar (usando o JnpcNavigator) e, quando termina ou desiste,
 * avisa o cérebro (brain.abandonTask, brain.goHome, brain.resumeAt).
 *
 * CONEXÕES: implementado por PatrolBehavior, FollowBehavior e ReturnHomeBehavior; usado por JnpcBrain.
 */
package dev.istillhere.ai;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Um comportamento do JNPC.
 */
public interface JnpcBehavior {

	/**
	 * Roda a cada tick, antes da física do JNPC.
	 *
	 * @param brain o cérebro dono deste comportamento (dá acesso ao JNPC, ao navegador e à base)
	 */
	void tick(JnpcBrain brain);

	/** @return o estado em palavras, para o /istillhere list (ex.: "patrulhando (raio 16)") */
	String describe();

	/**
	 * Quanto este comportamento cansa o JNPC (custo-base de fome por minuto, ver JnpcHunger).
	 * O padrão é leve, que vale para patrulhar, seguir e voltar para casa; tarefas pesadas
	 * (minerar, coletar) sobrescrevem e devolvem {@link Workload#WORK}.
	 *
	 * @return o peso do comportamento
	 */
	default Workload workload() {
		return Workload.LIGHT;
	}

	/**
	 * Algum jogador real trocou de dimensão. Só o FollowBehavior se interessa.
	 *
	 * @param brain       o cérebro
	 * @param player      o jogador que trocou de dimensão
	 * @param origin      a dimensão de onde saiu
	 * @param destination a dimensão para onde foi
	 */
	default void onPlayerChangedDimension(JnpcBrain brain, ServerPlayer player, ResourceKey<Level> origin, ResourceKey<Level> destination) {
	}

	/**
	 * O próprio JNPC trocou de dimensão (atravessou um portal).
	 *
	 * @param brain o cérebro
	 */
	default void onSelfChangedDimension(JnpcBrain brain) {
	}
}
