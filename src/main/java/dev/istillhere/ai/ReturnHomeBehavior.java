/*
 * ARQUIVO: ReturnHomeBehavior.java
 * PAPEL NO MOD: "voltar para casa". Usado quando o JNPC desiste de seguir alguém ou quando nasce
 * longe da base com a tarefa de patrulhar.
 *
 * REGRAS (decididas na Fase 2):
 *  - Base perto (mesma dimensão e até homeWalkDistance blocos, padrão 64): o JNPC simplesmente
 *    anda até lá e continua a lista de tarefas.
 *  - Base longe ou em outra dimensão: "viagem para casa". O JNPC anda visivelmente (em direção à
 *    base, ou para longe do jogador mais próximo se a base estiver em outra dimensão) até não
 *    haver jogador real a até nearbyPlayerDistance blocos (padrão 48). Então some e "viaja"
 *    pela simulação preguiçosa: reaparece na base depois de distância ÷ velocidade de caminhada.
 *  - Se depois de vanishTimeoutSeconds (padrão 60 s) ainda houver alguém por perto, ele some
 *    assim mesmo.
 *
 * CONEXÕES: criado pelo JnpcBrain (goHome); pede a viagem com brain.travelHome, que chama o
 * JnpcManager.
 */
package dev.istillhere.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Comportamento de voltar para casa.
 */
public class ReturnHomeBehavior implements JnpcBehavior {

	/** Distância (blocos) da base em que o JNPC já "chegou" quando volta andando. */
	private static final double ARRIVED_DISTANCE = 3.0;

	/** Ao andar para longe ou em direção à base distante, cada trecho de caminho tem este tamanho (blocos). */
	private static final double WALK_STEP = 24.0;

	/** De quantos em quantos ticks o caminho é recalculado. 20 ticks = 1 s. */
	private static final int REPATH_INTERVAL_TICKS = 20;

	/** Quantas falhas seguidas de caminho, voltando a pé para uma base perto, antes de viajar. */
	private static final int MAX_PATH_FAILURES = 5;

	/** Posição da lista de tarefas por onde continuar ao chegar. */
	private final int resumeIndex;

	/** Ticks desde o início da volta. */
	private int ticks;

	/** Falhas seguidas ao calcular o caminho até a base. */
	private int pathFailures;

	/**
	 * @param resumeIndex posição da lista por onde continuar ao chegar
	 */
	public ReturnHomeBehavior(int resumeIndex) {
		this.resumeIndex = resumeIndex;
	}

	@Override
	public void tick(JnpcBrain brain) {
		this.ticks++;
		HomePoint home = brain.home();
		double distance = home.horizontalDistanceTo(brain.jnpc());

		if (distance <= brain.config().homeWalkDistance) {
			this.walkToNearbyHome(brain, home, distance);
		} else {
			this.walkAwayAndVanish(brain, home);
		}
	}

	/**
	 * Base perto: anda até ela e continua as tarefas.
	 *
	 * @param brain    o cérebro
	 * @param home     a base
	 * @param distance distância horizontal até a base
	 */
	private void walkToNearbyHome(JnpcBrain brain, HomePoint home, double distance) {
		if (distance <= ARRIVED_DISTANCE) {
			brain.resumeAt(this.resumeIndex);
			return;
		}
		JnpcNavigator navigator = brain.navigator();
		if (navigator.isMoving() && this.ticks % REPATH_INTERVAL_TICKS != 0) {
			return;
		}
		if (navigator.moveTo(home.blockPos(), 1, false)) {
			this.pathFailures = 0;
		} else if (++this.pathFailures >= MAX_PATH_FAILURES) {
			// Não acha caminho (base cercada, por exemplo): viaja em vez de ficar preso.
			brain.travelHome(this.resumeIndex);
		}
	}

	/**
	 * Base longe: anda até ninguém estar por perto (ou o tempo acabar) e some.
	 *
	 * @param brain o cérebro
	 * @param home  a base
	 */
	private void walkAwayAndVanish(JnpcBrain brain, HomePoint home) {
		ServerPlayer nearest = brain.nearestRealPlayer();
		if (nearest == null || this.ticks > brain.config().vanishTimeoutSeconds * 20) {
			brain.travelHome(this.resumeIndex);
			return;
		}
		JnpcNavigator navigator = brain.navigator();
		if (navigator.isMoving() && this.ticks % REPATH_INTERVAL_TICKS != 0) {
			return;
		}
		Vec3 here = brain.jnpc().position();
		Vec3 direction;
		if (home.level() == brain.jnpc().level()) {
			direction = home.position().subtract(here);          // na direção da base
		} else {
			direction = here.subtract(nearest.position());       // para longe de quem está vendo
		}
		// Só a direção horizontal importa; normalize() deixa o vetor com tamanho 1.
		direction = new Vec3(direction.x, 0.0, direction.z).normalize();
		if (direction.lengthSqr() == 0.0) {
			direction = new Vec3(1.0, 0.0, 0.0); // exatamente em cima do jogador: qualquer direção serve
		}
		BlockPos step = BlockPos.containing(here.add(direction.scale(WALK_STEP)));
		navigator.moveTo(step, 2, false);
	}

	@Override
	public String describe() {
		return "voltando para casa";
	}
}
