/*
 * DepositBehavior.java: o JNPC leva a bolsa de expedição até o Baú de Expedição: anda até o baú,
 * abre e guarda tudo (ExpeditionChest.deposit). Depois volta ao que estava fazendo.
 *
 * QUANDO ACONTECE (DESIGN.md, "Regras da bolsa e do Baú de Expedição"): quando a bolsa enche no meio
 * de minerar/coletar (depois do depósito, a MESMA tarefa continua, do ponto onde parou), ao terminar
 * cada minerar/coletar (depois, a linha seguinte do livro) e quando a bolsa enche na patrulha (etapa
 * 6c: depois, a mesma patrulha continua). Quem pede é o JnpcBrain.depositThen.
 *
 * FALHAS NO BAÚ (cheio, destruído, recusado por tranca ou claim), com o JNPC já ao alcance dele:
 * decisão do usuário no fechamento da Fase 3, o JNPC guarda o resto em BAÚS TEMPORÁRIOS ao lado do
 * Baú de Expedição (primeiro nos que já existem, depois cria novos, até gather.max_temporary_chests;
 * ver OverflowChests.placeTemporary) e segue como se o depósito tivesse dado certo. O jogador recebe um
 * aviso no próximo login dizendo onde estão.
 *
 * FALHAS SEM SOLUÇÃO (baú em outra dimensão, longe, sem caminho, ou sem lugar para o baú temporário)
 * → o JNPC passa para a linha de falha do livro, e o jogador recebe um aviso no chat no próximo login
 * (OwnerNotices). O que não coube continua na bolsa e é entregue ao jogador no login (BagDelivery).
 *
 * BAÚ LONGE (Fase 4, etapa 7c; decisão do usuário: "viagem de depósito"): na mesma dimensão e a mais
 * de gather.chest_max_distance blocos, o JNPC anda na direção do baú enquanto alguém o vê (até
 * patrol.vanish_timeout segundos); depois guarda a bolsa com o clique normal, com o chunk do baú
 * carregado só naquele instante, e some numa viagem de ida e volta (JnpcBrain.depositTrip): volta ao
 * mesmo lugar depois do tempo de caminhada (patrol.travel_speed). Se o depósito falha, é uma falha
 * comum (sem baús temporários: ele não está ao lado do baú).
 * Baú em OUTRA dimensão: o JNPC não conhece portais; é uma falha comum e a bolsa fica para o login.
 *
 * CONEXÕES: criado pelo JnpcBrain.depositThen; usa ExpeditionChest, OwnerNotices e JnpcNavigator.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.bag.OverflowChests;
import dev.istillhere.bag.OwnerNotices;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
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

	/** Baú longe (etapa 7c): tamanho (blocos) de cada passo pedido ao andar na direção dele. */
	private static final double TRIP_WALK_STEP = 24.0;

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
			// Sem portal conhecido: a bolsa fica para o login (decisão do usuário, etapa 7c).
			this.fail(brain, "o baú está em outra dimensão");
			return;
		}
		int maxDistance = IStillHereConfig.GATHER_CHEST_MAX_DISTANCE.get();
		if (jnpc.position().distanceTo(Vec3.atCenterOf(pos)) > maxDistance) {
			this.ticks++;
			this.depositTrip(brain);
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
	 * Baú longe, na mesma dimensão (etapa 7c): anda na direção dele enquanto um jogador real o vê; depois
	 * guarda a bolsa de longe e some numa viagem de ida e volta.
	 *
	 * <p>ORDEM IMPORTA: o depósito acontece ANTES de sumir, com o JNPC ainda no mundo (o clique normal
	 * precisa da conexão falsa dele). Só um depósito completo vira viagem; um que falha (ou que deixa
	 * itens na bolsa) é uma falha comum, e o JNPC nem sai do lugar.
	 *
	 * @param brain o cérebro
	 */
	private void depositTrip(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		BlockPos pos = this.chest.pos();
		ServerPlayer watcher = brain.nearestRealPlayer();
		if (watcher != null && this.ticks <= IStillHereConfig.PATROL_VANISH_TIMEOUT.get() * 20) {
			// Alguém vê: anda para o baú (passos de TRIP_WALK_STEP blocos) e tenta de novo a cada segundo.
			if (!brain.navigator().isMoving() || this.ticks % 20 == 0) {
				Vec3 here = jnpc.position();
				Vec3 direction = Vec3.atCenterOf(pos).subtract(here);
				direction = new Vec3(direction.x, 0.0, direction.z).normalize();
				brain.navigator().moveTo(BlockPos.containing(here.add(direction.scale(TRIP_WALK_STEP))), APPROACH_ACCURACY, false);
			}
			return;
		}
		brain.navigator().stop();
		if (brain.consumeForcedDepositFailure()) {
			this.fail(brain, "depósito recusado (teste: /istillhere debug depositfail)");
			return;
		}
		// Carrega o chunk do baú só agora (sem ticket: o jogo o descarrega sozinho depois).
		jnpc.level().getChunk(pos);
		ExpeditionChest.Result result = ExpeditionChest.deposit(jnpc, pos, false, brain.reservedSaplings());
		if (result.problem() != null || result.left() > 0) {
			this.fail(brain, result.problem() != null ? result.problem()
					: "o baú encheu; " + result.left() + " itens ficaram na bolsa");
			return;
		}
		double distance = jnpc.position().distanceTo(Vec3.atCenterOf(pos));
		long millis = (long) (2.0 * distance / IStillHereConfig.PATROL_TRAVEL_SPEED.get() * 1000.0);
		IStillHere.LOGGER.info("JNPC of {} deposited {} item(s) in the far expedition chest at {} ({} blocks away)",
				jnpc.getPlainTextName(), result.deposited(), pos.toShortString(), (long) distance);
		brain.endFullBagMode();
		// Volta à mesma tarefa (resumeWith: a mesma linha, recomeçada) ou à linha de sucesso.
		brain.depositTrip(this.resumeWith != null ? brain.taskIndex() : this.successIndex, millis);
	}

	/**
	 * Guarda a bolsa (o JNPC já está ao alcance do baú) e volta ao que estava fazendo.
	 *
	 * @param brain o cérebro
	 */
	private void depositNow(JnpcBrain brain) {
		if (brain.consumeForcedDepositFailure()) {
			// Teste: o Baú de Expedição "recusa"; o resto do caminho (baús temporários) é o de verdade.
			this.storeInTemporaryChests(brain, "depósito recusado (teste: /istillhere debug depositfail)");
			return;
		}
		ExpeditionChest.Result result = ExpeditionChest.deposit(brain.jnpc(), this.chest.pos(), false, brain.reservedSaplings());
		String problem = result.problem();
		if (problem == null) {
			IStillHere.LOGGER.info("JNPC of {} deposited {} item(s) in the expedition chest at {} ({} left in the bag)",
					brain.jnpc().getPlainTextName(), result.deposited(), this.chest.pos().toShortString(), result.left());
			if (result.left() > 0) {
				problem = "o baú encheu";
			}
		}
		if (problem != null) {
			this.storeInTemporaryChests(brain, problem);
			return;
		}
		this.succeed(brain);
	}

	/**
	 * O Baú de Expedição não aceitou tudo (o JNPC está ao alcance dele): guarda o resto nos baús
	 * temporários ao lado (os que já existem primeiro, depois novos, até o limite da config). Se a
	 * bolsa ficar sem itens, segue como sucesso; senão, é uma falha comum.
	 *
	 * @param brain   o cérebro
	 * @param problem por que o Baú de Expedição não aceitou (para o aviso ao jogador)
	 */
	private void storeInTemporaryChests(JnpcBrain brain, String problem) {
		JnpcPlayer jnpc = brain.jnpc();
		BlockPos origin = this.chest.pos();
		List<BlockPos> used = new ArrayList<>();
		// 1) os baús temporários que já existem (ao alcance do braço)
		for (BlockPos pos : OverflowChests.temporaryChestsNear(jnpc.level(), jnpc.getUUID(), origin)) {
			if (!brain.hasUnreservedItems()) {
				break;
			}
			if (jnpc.isWithinBlockInteractionRange(pos, 0.0) && this.depositInTemporary(brain, pos)) {
				used.add(pos);
			}
		}
		// 2) baús novos, até o limite
		int max = IStillHereConfig.GATHER_MAX_TEMPORARY_CHESTS.get();
		while (brain.hasUnreservedItems()
				&& OverflowChests.temporaryChestCount(jnpc.level().getServer(), jnpc.getUUID()) < max) {
			BlockPos pos = OverflowChests.placeTemporary(jnpc, origin);
			if (pos == null || !this.depositInTemporary(brain, pos)) {
				break; // sem lugar (ou o baú novo não abriu: ele some sozinho, vazio)
			}
			used.add(pos);
		}
		if (brain.hasUnreservedItems()) {
			int left = ExpeditionBag.of(jnpc).totalItems();
			boolean atLimit = OverflowChests.temporaryChestCount(jnpc.level().getServer(), jnpc.getUUID()) >= max;
			this.fail(brain, problem + "; " + left + " itens ficaram na bolsa ("
					+ (atLimit ? "os " + max + " baús temporários estão cheios" : "sem lugar para um baú temporário") + ")");
			return;
		}
		String places = used.stream().map(BlockPos::toShortString).distinct().reduce((a, b) -> a + "; " + b).orElse("?");
		IStillHere.LOGGER.info("JNPC of {}: expedition chest at {} failed ({}); bag stored in temporary chest(s) at {}",
				jnpc.getPlainTextName(), origin.toShortString(), problem, places);
		OwnerNotices.add(jnpc, "Seu personagem não conseguiu guardar a bolsa no Baú de Expedição (" + origin.toShortString()
				+ "): " + problem + ". Guardou num baú temporário ao lado (" + places + "); ele some quando ficar vazio.");
		this.succeed(brain);
	}

	/**
	 * Guarda o que der da bolsa num baú temporário.
	 *
	 * @param brain o cérebro
	 * @param pos   o baú temporário
	 * @return {@code true} se algum item entrou
	 */
	private boolean depositInTemporary(JnpcBrain brain, BlockPos pos) {
		JnpcPlayer jnpc = brain.jnpc();
		ExpeditionChest.Result result = ExpeditionChest.deposit(jnpc, pos, true, brain.reservedSaplings());
		IStillHere.LOGGER.info("JNPC of {} deposited {} item(s) in the temporary chest at {} ({} left){}", jnpc.getPlainTextName(),
				result.deposited(), pos.toShortString(), result.left(), result.problem() != null ? ": " + result.problem() : "");
		return result.problem() == null && result.deposited() > 0;
	}

	/**
	 * A bolsa ficou sem itens: volta ao que o JNPC fazia (ou à linha de sucesso).
	 *
	 * @param brain o cérebro
	 */
	private void succeed(JnpcBrain brain) {
		// A bolsa foi guardada: se a patrulha estava no modo bolsa cheia, ele acaba (etapa 6c).
		brain.endFullBagMode();
		if (this.resumeWith != null) {
			brain.resumeBehavior(this.resumeWith);
		} else {
			brain.resumeAt(this.successIndex);
		}
	}

	/**
	 * Não deu para guardar: deixa um aviso para o jogador e passa para a linha de falha do livro.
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
		if (brain.hunger().isStarving()) {
			brain.markStarvingDepositFailed(); // com fome, não tenta de novo (ver PatrolBehavior.checkFullBag)
		}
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
