/*
 * DepositBehavior.java: o JNPC leva a bolsa de expedição até o Baú de Expedição: anda até o baú,
 * abre e guarda tudo (ExpeditionChest.deposit). Depois volta ao que estava fazendo.
 *
 * QUANDO ACONTECE (DESIGN.md, "Regras da bolsa e do Baú de Expedição"): quando a bolsa enche no meio
 * de minerar/coletar (depois do depósito, a MESMA tarefa continua, do ponto onde parou), ao terminar
 * cada minerar/coletar (depois, a linha seguinte do livro) e quando a bolsa enche na patrulha (etapa
 * 6c: depois, a mesma patrulha continua). Quem pede é o JnpcBrain.depositThen.
 *
 * FALHAS: baú cheio, destruído, recusado (tranca, claim) ou fora de alcance → o JNPC passa para a
 * próxima tarefa, e o dono recebe um aviso no chat no próximo login (OwnerNotices). O que não coube
 * continua na bolsa e é entregue ao dono no login (BagDelivery).
 *
 * LIMITES DESTA FASE: só a pé, na mesma dimensão e a até gather.chest_max_distance blocos (64).
 * TODO(fase4): baú em outra dimensão ou longe (simulação da caminhada, chunk carregado à força).
 *
 * CONEXÕES: criado pelo JnpcBrain.depositThen; usa ExpeditionChest, OwnerNotices e JnpcNavigator.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.bag.OwnerNotices;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Comportamento "levar a bolsa ao Baú de Expedição".
 */
public class DepositBehavior implements JnpcBehavior {

	/** Distância (blocos) até o baú que o navegador aceita como "chegou". */
	private static final int APPROACH_ACCURACY = 2;

	/** Quantas vezes tenta um caminho novo até o baú antes de desistir. */
	private static final int MAX_PATH_ATTEMPTS = 3;

	/**
	 * Tempo máximo (ticks) para chegar ao baú. 1200 ticks = 60 s: a 64 blocos, andando, o JNPC
	 * chega em cerca de 15 s; o resto é folga para desvios.
	 */
	private static final int TIMEOUT_TICKS = 1200;

	/** O baú (dimensão e posição), lido do livro. */
	private final GlobalPos chest;

	/**
	 * O comportamento a retomar depois de um depósito que deu certo (ex.: o mesmo minerar, que
	 * continua de onde parou), ou {@code null} para recomeçar o livro na linha successIndex.
	 */
	private final @Nullable JnpcBehavior resumeWith;

	/** Linha do livro por onde continuar se o depósito der certo (e resumeWith for nulo). */
	private final int successIndex;

	/** Linha do livro por onde continuar se o depósito falhar. */
	private final int failIndex;

	/** Caminhos tentados até agora. */
	private int pathAttempts;

	/** Ticks desde o começo. */
	private int ticks;

	/**
	 * Cria o comportamento (só o JnpcBrain.depositThen cria).
	 *
	 * @param chest        o Baú de Expedição
	 * @param resumeWith   comportamento a retomar se der certo, ou {@code null}
	 * @param successIndex linha por onde continuar depois de guardar tudo (se resumeWith for nulo)
	 * @param failIndex    linha por onde continuar se não der para guardar
	 */
	DepositBehavior(GlobalPos chest, @Nullable JnpcBehavior resumeWith, int successIndex, int failIndex) {
		this.chest = chest;
		this.resumeWith = resumeWith;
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
		int maxDistance = IStillHereConfig.GATHER_CHEST_MAX_DISTANCE.get();
		if (jnpc.position().distanceTo(Vec3.atCenterOf(pos)) > maxDistance) {
			this.fail(brain, "o baú está longe demais (mais de " + maxDistance + " blocos)"); // TODO(fase4)
			return;
		}
		// Ao alcance do braço: guarda agora (não precisa chegar "colado" no baú). O 0.0 é a folga
		// além do alcance normal do jogador (4,5 blocos).
		if (jnpc.isWithinBlockInteractionRange(pos, 0.0)) {
			brain.navigator().stop();
			this.depositNow(brain);
			return;
		}
		if (++this.ticks > TIMEOUT_TICKS) {
			this.fail(brain, "não consegui chegar ao baú a tempo");
			return;
		}
		if (!brain.navigator().isMoving()) {
			// Primeiro caminho, ou o anterior acabou (ou travou) sem chegar perto o bastante: tenta de novo.
			if (this.pathAttempts >= MAX_PATH_ATTEMPTS) {
				this.fail(brain, "não achei caminho até o baú");
				return;
			}
			this.pathAttempts++;
			brain.navigator().moveTo(pos, APPROACH_ACCURACY, false);
		}
	}

	/**
	 * Guarda a bolsa (o JNPC já está ao alcance do baú) e volta ao que estava fazendo.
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
		// A bolsa foi guardada: se a patrulha estava no modo bolsa cheia, ele acaba (etapa 6c).
		brain.endFullBagMode();
		if (this.resumeWith != null) {
			brain.resumeBehavior(this.resumeWith);
		} else {
			brain.resumeAt(this.successIndex);
		}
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
		OwnerNotices.add(jnpc, "Seu personagem não conseguiu guardar a bolsa no Baú de Expedição ("
				+ this.chest.pos().toShortString() + "): " + reason + ".");
		brain.resumeAt(this.failIndex);
	}

	/**
	 * Texto para o /istillhere list.
	 *
	 * @return o estado em palavras
	 */
	@Override
	public String describe() {
		return "levando a bolsa ao Baú de Expedição (" + this.chest.pos().toShortString() + ")";
	}
}
