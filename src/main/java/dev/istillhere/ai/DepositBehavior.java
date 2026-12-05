/*
 * ARQUIVO: DepositBehavior.java
 * PAPEL NO MOD: o JNPC leva a bolsa de expedição até o Baú de Expedição: anda até o baú, abre e
 * guarda tudo (ExpeditionChest.deposit). Depois volta à lista de tarefas.
 *
 * QUANDO ACONTECE (decidido na Fase 3): ao encher a bolsa no meio de minerar/coletar (depois do
 * depósito, a mesma tarefa continua) e ao terminar uma tarefa de minerar/coletar (depois, a linha
 * seguinte do livro). Quem pede é o JnpcBrain.depositThen.
 *
 * FALHAS (decididas na Fase 3): baú cheio, destruído, recusado (tranca, claim) ou inalcançável →
 * o JNPC passa para a próxima tarefa, e o dono recebe um aviso no chat no próximo login
 * (OwnerNotices). O que não coube continua na bolsa e é entregue ao dono no login (BagDelivery).
 *
 * LIMITES DESTA FASE: o JNPC só vai a pé até um baú na mesma dimensão e a até homeWalkDistance
 * blocos (config). TODO(fase4): baú em outra dimensão ou longe (simulação da caminhada, chunk
 * carregado à força, baú gerado no login).
 *
 * CONEXÕES: criado por JnpcBrain.depositThen; usa ExpeditionChest, OwnerNotices e JnpcNavigator.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.bag.OwnerNotices;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.phys.Vec3;

/**
 * Comportamento "levar a bolsa ao Baú de Expedição".
 */
public class DepositBehavior implements JnpcBehavior {

	/** Distância (blocos) até o baú que o navegador aceita como "chegou". */
	private static final int APPROACH_ACCURACY = 2;

	/** Quantas vezes tenta um caminho novo até o baú antes de desistir. */
	private static final int MAX_PATH_ATTEMPTS = 3;

	/** Tempo máximo (ticks) para chegar ao baú. 1200 ticks = 60 s. */
	private static final int TIMEOUT_TICKS = 1200;

	/** O baú (dimensão e posição), lido do livro. */
	private final GlobalPos chest;

	/** Linha do livro por onde continuar se o depósito der certo. */
	private final int successIndex;

	/** Linha do livro por onde continuar se o depósito falhar. */
	private final int failIndex;

	/** Caminhos tentados até agora. */
	private int pathAttempts;

	/** Ticks desde o começo. */
	private int ticks;

	/**
	 * @param chest        o Baú de Expedição
	 * @param successIndex linha por onde continuar depois de guardar tudo
	 * @param failIndex    linha por onde continuar se não der para guardar
	 */
	DepositBehavior(GlobalPos chest, int successIndex, int failIndex) {
		this.chest = chest;
		this.successIndex = successIndex;
		this.failIndex = failIndex;
	}

	/**
	 * Um tick do depósito (chamado pelo cérebro a cada tick): confere dimensão e distância, anda até
	 * o baú e, ao alcance do braço, guarda a bolsa.
	 *
	 * @param brain o cérebro
	 */
	@Override
	public void tick(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		BlockPos pos = this.chest.pos();
		if (!jnpc.level().dimension().equals(this.chest.dimension())) {
			this.fail(brain, "o baú está em outra dimensão"); // TODO(fase4): levar até lá
			return;
		}
		if (jnpc.position().distanceTo(Vec3.atCenterOf(pos)) > brain.config().homeWalkDistance) {
			this.fail(brain, "o baú está longe demais (mais de " + (int) brain.config().homeWalkDistance + " blocos)"); // TODO(fase4)
			return;
		}
		// Ao alcance do braço: guarda agora (não precisa chegar "colado" no baú).
		if (jnpc.isWithinBlockInteractionRange(pos, 0.0)) {
			brain.navigator().stop();
			this.depositNow(brain);
			return;
		}
		if (++this.ticks > TIMEOUT_TICKS) {
			this.fail(brain, "não consegui chegar ao baú");
			return;
		}
		if (!brain.navigator().isMoving()) {
			// Primeiro caminho, ou o anterior acabou sem chegar perto o bastante: tenta de novo.
			if (this.pathAttempts >= MAX_PATH_ATTEMPTS) {
				this.fail(brain, "não consegui chegar ao baú");
				return;
			}
			this.pathAttempts++;
			brain.navigator().moveTo(pos, APPROACH_ACCURACY, false);
		}
	}

	/**
	 * Guarda a bolsa (o JNPC já está ao alcance do baú) e volta à lista de tarefas.
	 *
	 * @param brain o cérebro
	 */
	private void depositNow(JnpcBrain brain) {
		if (brain.consumeForcedDepositFailure()) {
			this.fail(brain, "depósito recusado (teste: /istillhere debug depositfail)");
			return;
		}
		ExpeditionChest.Result result = ExpeditionChest.deposit(brain.jnpc(), this.chest.pos());
		if (result.problem() != null) {
			this.fail(brain, result.problem());
			return;
		}
		IStillHere.LOGGER.info("JNPC of {} deposited {} item(s) in the expedition chest at {} ({} left in the bag)",
				brain.jnpc().getPlainTextName(), result.deposited(), this.chest.pos().toShortString(), result.left());
		if (result.left() > 0) {
			this.fail(brain, "o baú encheu; " + result.left() + " itens ficaram na bolsa");
			return;
		}
		brain.resumeAt(this.successIndex);
	}

	/**
	 * Não deu para guardar: deixa um aviso para o dono e passa para a linha de falha do livro.
	 *
	 * @param brain  o cérebro
	 * @param reason o motivo, em português
	 */
	private void fail(JnpcBrain brain, String reason) {
		JnpcPlayer jnpc = brain.jnpc();
		IStillHere.LOGGER.info("JNPC of {} could not deposit in the expedition chest at {}: {}", jnpc.getPlainTextName(),
				this.chest.pos().toShortString(), reason);
		OwnerNotices.add(jnpc, "Seu personagem não conseguiu guardar a bolsa no Baú de Expedição (" + this.chest.pos().toShortString()
				+ "): " + reason + ".");
		brain.resumeAt(this.failIndex);
	}

	/** @return o estado em palavras, para o /istillhere list */
	@Override
	public String describe() {
		return "levando a bolsa ao Baú de Expedição (" + this.chest.pos().toShortString() + ")";
	}
}
