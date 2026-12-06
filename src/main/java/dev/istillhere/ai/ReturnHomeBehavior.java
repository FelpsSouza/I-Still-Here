/*
 * ReturnHomeBehavior.java: o JNPC volta para a base e, ao chegar, retoma o livro.
 *
 * Regras (DESIGN.md, "Regras de patrulha e seguir"):
 *  - base perto (até patrol.home_walk_distance blocos, mesma dimensão): vai a pé;
 *  - base longe ou noutra dimensão: anda visivelmente até não haver jogador real por perto
 *    (patrol.nearby_player_distance), some e "viaja" pela simulação preguiçosa; reaparece na base.
 *    Se depois de patrol.vanish_timeout segundos ainda houver alguém perto, some assim mesmo.
 *
 * "Sumir e viajar" é pedido ao cérebro (travelHome), que passa o pedido ao JnpcManager.
 *
 * A PÉ (Fase 4, etapa 7b): quando um jogador encontra o JNPC no meio da viagem (FarSimulation), ele
 * reaparece no caminho e anda até a base visível, sem o prazo do vanish_timeout. Se ninguém mais estiver
 * perto, volta a viajar dali.
 *
 * CONEXÕES: criado pelo JnpcBrain.goHome; usa o JnpcNavigator.
 */
package dev.istillhere.ai;

import dev.istillhere.config.IStillHereConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Comportamento de volta para a base.
 */
public class ReturnHomeBehavior implements JnpcBehavior {

	/** A que distância (blocos) da base ele já conta como "chegou". */
	private static final double ARRIVED_DISTANCE = 3.0;

	/** Ao andar para longe dos jogadores (antes de sumir), a distância (blocos) de cada passo pedido. */
	private static final double WALK_STEP = 24.0;

	/** De quantos em quantos ticks recalcular o caminho (20 = 1 s). */
	private static final int REPATH_INTERVAL_TICKS = 20;

	/** Quantas tentativas seguidas sem caminho até a base antes de desistir de andar e viajar. */
	private static final int MAX_PATH_FAILURES = 5;

	/** Linha do livro a retomar ao chegar. */
	private final int resumeIndex;

	/** Ticks desde o começo da volta. */
	private int ticks;

	/** Tentativas seguidas sem achar caminho até a base. */
	private int pathFailures;

	/** Terminando a viagem a pé (etapa 7b): sem o prazo do vanish_timeout. */
	private final boolean onFoot;

	/**
	 * Cria a volta para casa.
	 *
	 * @param resumeIndex linha do livro a retomar ao chegar
	 */
	public ReturnHomeBehavior(int resumeIndex) {
		this(resumeIndex, false);
	}

	/**
	 * Cria a volta para casa, escolhendo se ela termina a pé (etapa 7b).
	 *
	 * @param resumeIndex linha do livro a retomar ao chegar
	 * @param onFoot      {@code true} = não some pelo prazo enquanto houver um jogador perto
	 */
	public ReturnHomeBehavior(int resumeIndex, boolean onFoot) {
		this.resumeIndex = resumeIndex;
		this.onFoot = onFoot;
	}

	/**
	 * Roda a cada tick enquanto o JNPC volta para a base: anda até ela se estiver perto; se
	 * estiver longe, anda na direção dela e some (vira viagem) quando ninguém mais o vê ou depois de
	 * patrol.vanish_timeout (esse prazo não vale a pé, no fim de uma viagem encontrada no caminho).
	 *
	 * @param brain o cérebro do JNPC
	 */
	@Override
	public void tick(JnpcBrain brain) {
		this.ticks++;
		HomePoint home = brain.home();
		double distance = home.horizontalDistanceTo(brain.jnpc());
		if (distance <= IStillHereConfig.PATROL_HOME_WALK_DISTANCE.get()) {
			this.walkToNearbyHome(brain, home, distance);
		} else {
			this.walkAwayAndVanish(brain, home);
		}
	}

	/**
	 * Base perto: anda até ela. Sem caminho várias vezes seguidas (base cercada), viaja.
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
			brain.travelHome(this.resumeIndex);
		}
	}

	/**
	 * Base longe: anda para longe de quem está vendo e some quando não houver ninguém por perto
	 * (ou quando o prazo acabar).
	 *
	 * @param brain o cérebro
	 * @param home  a base
	 */
	private void walkAwayAndVanish(JnpcBrain brain, HomePoint home) {
		ServerPlayer nearest = brain.nearestRealPlayer();
		// A pé (etapa 7b) não há prazo: quem o encontrou o vê andar até a base.
		if (nearest == null || (!this.onFoot && this.ticks > IStillHereConfig.PATROL_VANISH_TIMEOUT.get() * 20)) {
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

	/**
	 * Texto curto do que o JNPC está fazendo, para o /istillhere list.
	 *
	 * @return a descrição
	 */
	@Override
	public String describe() {
		return "voltando para casa";
	}
}
