/*
 * ARQUIVO: FollowBehavior.java
 * PAPEL NO MOD: a tarefa "seguir <jogador>": o JNPC anda atrás do jogador como um companheiro,
 * inclusive atravessando o portal do Nether atrás dele.
 *
 * REGRAS (decididas na Fase 2):
 *  - Só começa se o alvo for um jogador real, online, vivo, na mesma dimensão e a até
 *    followStartDistance blocos (config, padrão 48). Senão, o cérebro passa para a próxima linha.
 *  - Alvo atravessa um portal do Nether para uma dimensão permitida (config followDimensions):
 *    o JNPC anda até o MESMO portal (sem teleporte direto), espera o atraso natural do portal e
 *    continua seguindo do outro lado.
 *  - Desiste (e avisa o alvo) quando:
 *      * o alvo vai para o End ou para uma dimensão fora da lista: "Não posso ir para lá.";
 *      * o alvo troca de dimensão sem portal do Nether (/tp, morte...): "Estou voltando para casa.";
 *      * o alvo fica longe demais (followLoseDistance, padrão 64: correu, voou, /tp, pérola);
 *      * o JNPC não chega ao portal em portalTimeoutSeconds (padrão 10 s);
 *      * o alvo morre ou sai do servidor (sem mensagem: ele não está lá para ler).
 *  - Depois de desistir, o JNPC volta para casa e segue a próxima linha do livro.
 *
 * ESTADOS: FOLLOWING (seguindo), TO_PORTAL (indo ao portal), IN_PORTAL (parado dentro do portal,
 * esperando o jogo fazer a travessia).
 *
 * CONEXÕES: criado pelo JnpcBrain; recebe eventos de troca de dimensão via JnpcBrain
 * (registrados no JnpcManager).
 */
package dev.istillhere.ai;

import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Portal;
import org.jetbrains.annotations.Nullable;

/**
 * Comportamento de seguir um jogador.
 */
public class FollowBehavior implements JnpcBehavior {

	/** Distância (blocos) que o JNPC tenta manter do alvo. Mais perto que isso, ele para e olha. */
	private static final double KEEP_DISTANCE = 3.0;

	/** Acima desta distância (blocos) o JNPC corre para alcançar o alvo. */
	private static final double SPRINT_DISTANCE = 8.0;

	/** De quantos em quantos ticks o caminho até o alvo é recalculado (o alvo se mexe). 10 = 0,5 s. */
	private static final int REPATH_INTERVAL_TICKS = 10;

	/**
	 * Tempo máximo (ticks) parado dentro do portal esperando a travessia. O atraso normal de um
	 * jogador no modo sobrevivência é 80 ticks (4 s); 300 ticks (15 s) cobre gamerules diferentes.
	 * Se passar disso (portal desligado, por exemplo), o JNPC desiste.
	 */
	private static final int MAX_TICKS_IN_PORTAL = 300;

	/** Mensagem quando o alvo vai para uma dimensão proibida. */
	private static final String CANNOT_GO_MESSAGE = "Não posso ir para lá.";

	/** Mensagem nas outras desistências. */
	private static final String GOING_HOME_MESSAGE = "Estou voltando para casa.";

	/** Os estados do seguir (ver explicação no topo do arquivo). */
	private enum State { FOLLOWING, TO_PORTAL, IN_PORTAL }

	/** Nome do alvo, como escrito no livro. */
	private final String targetName;

	/** Estado atual. */
	private State state = State.FOLLOWING;

	/** Bloco do portal por onde o alvo entrou (só nos estados de portal). */
	private @Nullable BlockPos portalEntry;

	/** Contador de ticks do estado atual (para o prazo do portal e para recalcular o caminho). */
	private int stateTicks;

	/**
	 * @param targetName nome do jogador a seguir
	 */
	private FollowBehavior(String targetName) {
		this.targetName = targetName;
	}

	/**
	 * Cria o comportamento se o alvo estiver disponível agora (regras no topo do arquivo).
	 *
	 * @param brain      o cérebro
	 * @param targetName nome do alvo
	 * @return o comportamento, ou {@code null} se a tarefa não pode começar
	 */
	public static @Nullable FollowBehavior tryStart(JnpcBrain brain, String targetName) {
		ServerPlayer target = findTarget(brain, targetName);
		if (target == null || target.level() != brain.jnpc().level()) {
			return null;
		}
		double maxDistance = brain.config().followStartDistance;
		if (target.distanceToSqr(brain.jnpc()) > maxDistance * maxDistance) {
			return null;
		}
		return new FollowBehavior(targetName);
	}

	/**
	 * Procura o alvo entre os jogadores online. JNPCs não contam: só se segue jogador de verdade.
	 *
	 * @param brain      o cérebro
	 * @param targetName nome do alvo
	 * @return o jogador vivo, ou {@code null}
	 */
	private static @Nullable ServerPlayer findTarget(JnpcBrain brain, String targetName) {
		ServerPlayer player = brain.jnpc().level().getServer().getPlayerList().getPlayerByName(targetName);
		if (player == null || player instanceof JnpcPlayer || player.isRemoved() || !player.isAlive() || player.isSpectator()) {
			return null;
		}
		return player;
	}

	@Override
	public void tick(JnpcBrain brain) {
		ServerPlayer target = findTarget(brain, this.targetName);
		if (target == null) {
			// Saiu do servidor, morreu ou virou espectador: desiste em silêncio.
			brain.abandonTask();
			return;
		}
		this.stateTicks++;
		switch (this.state) {
			case FOLLOWING -> this.tickFollowing(brain, target);
			case TO_PORTAL -> this.tickToPortal(brain, target);
			case IN_PORTAL -> this.tickInPortal(brain, target);
		}
	}

	/**
	 * Seguindo normalmente, na mesma dimensão.
	 *
	 * @param brain  o cérebro
	 * @param target o alvo
	 */
	private void tickFollowing(JnpcBrain brain, ServerPlayer target) {
		JnpcNavigator navigator = brain.navigator();
		if (target.level() != brain.jnpc().level()) {
			// Trocou de dimensão sem passarmos pelo evento de portal (não deveria acontecer): desiste.
			this.giveUp(brain, target, GOING_HOME_MESSAGE);
			return;
		}
		double distance = Math.sqrt(target.distanceToSqr(brain.jnpc()));
		if (distance > brain.config().followLoseDistance) {
			this.giveUp(brain, target, GOING_HOME_MESSAGE);
			return;
		}
		if (distance <= KEEP_DISTANCE) {
			navigator.stop();
			navigator.lookAt(target);
			return;
		}
		// Recalcula de tempos em tempos, ou logo se parou (chegou ou ficou preso).
		if (!navigator.isMoving() || this.stateTicks % REPATH_INTERVAL_TICKS == 0) {
			// Precisão 2: chegar a até 2 blocos do alvo já basta (não "empurrar" o jogador).
			navigator.moveTo(target.blockPosition(), 2, distance > SPRINT_DISTANCE);
		}
	}

	/**
	 * Indo até o portal por onde o alvo passou.
	 *
	 * @param brain  o cérebro
	 * @param target o alvo (já do outro lado)
	 */
	private void tickToPortal(JnpcBrain brain, ServerPlayer target) {
		if (target.level() == brain.jnpc().level()) {
			// O alvo voltou pelo portal antes de o JNPC atravessar: volta a segui-lo normalmente.
			this.enterState(State.FOLLOWING);
			return;
		}
		if (this.stateTicks > brain.config().portalTimeoutSeconds * 20) {
			this.giveUp(brain, target, GOING_HOME_MESSAGE);
			return;
		}
		// isInsidePortalThisTick: o jogo marca isso quando a entidade encosta num bloco de portal.
		PortalProcessor portal = brain.jnpc().portalProcess;
		if (portal != null && portal.isInsidePortalThisTick() && portal.isSamePortal((Portal) Blocks.NETHER_PORTAL)) {
			this.enterState(State.IN_PORTAL);
			brain.navigator().stop(); // fica parado dentro do portal até o jogo fazer a travessia
			return;
		}
		JnpcNavigator navigator = brain.navigator();
		if (!navigator.isMoving() || this.stateTicks % REPATH_INTERVAL_TICKS == 0) {
			// Precisão 0: precisa pisar dentro do bloco do portal.
			navigator.moveTo(this.portalEntry, 0, true);
		}
	}

	/**
	 * Parado dentro do portal, esperando a travessia (ver onSelfChangedDimension).
	 *
	 * @param brain  o cérebro
	 * @param target o alvo
	 */
	private void tickInPortal(JnpcBrain brain, ServerPlayer target) {
		if (this.stateTicks > MAX_TICKS_IN_PORTAL) {
			this.giveUp(brain, target, GOING_HOME_MESSAGE);
			return;
		}
		PortalProcessor portal = brain.jnpc().portalProcess;
		if (portal == null || !portal.isInsidePortalThisTick()) {
			// Foi empurrado para fora do portal: tenta entrar de novo (o prazo do portal recomeça a contar).
			this.enterState(State.TO_PORTAL);
		}
	}

	@Override
	public void onPlayerChangedDimension(JnpcBrain brain, ServerPlayer player, ResourceKey<Level> origin, ResourceKey<Level> destination) {
		if (this.state != State.FOLLOWING || !player.getName().getString().equalsIgnoreCase(this.targetName)
				|| origin != brain.jnpc().level().dimension()) {
			return;
		}
		// O alvo foi para uma dimensão que não está na lista permitida (o End, dimensões de mods).
		if (!brain.config().followDimensions.contains(destination.identifier().toString())) {
			this.giveUp(brain, player, CANNOT_GO_MESSAGE);
			return;
		}
		// Atravessou um portal do Nether? O portalProcess do alvo ainda guarda o bloco de entrada.
		PortalProcessor portal = player.portalProcess;
		if (portal == null || !portal.isSamePortal((Portal) Blocks.NETHER_PORTAL)) {
			// Sem portal (/tp, morte e renascimento em outra dimensão...): desiste.
			this.giveUp(brain, player, GOING_HOME_MESSAGE);
			return;
		}
		this.portalEntry = portal.getEntryPosition();
		this.enterState(State.TO_PORTAL);
		brain.navigator().stop();
	}

	@Override
	public void onSelfChangedDimension(JnpcBrain brain) {
		// Atravessou o portal: volta a seguir. Se o alvo não estiver mais por perto, tickFollowing
		// desiste sozinho (distância ou dimensão diferente).
		this.portalEntry = null;
		this.enterState(State.FOLLOWING);
	}

	/**
	 * Desiste de seguir: avisa o alvo e pede ao cérebro para voltar para casa.
	 *
	 * @param brain   o cérebro
	 * @param target  o alvo (recebe a mensagem)
	 * @param message a "fala" do JNPC
	 */
	private void giveUp(JnpcBrain brain, ServerPlayer target, String message) {
		brain.sayTo(target, message);
		brain.abandonTask();
	}

	/**
	 * Troca de estado e zera o contador.
	 *
	 * @param newState o novo estado
	 */
	private void enterState(State newState) {
		this.state = newState;
		this.stateTicks = 0;
	}

	@Override
	public String describe() {
		return switch (this.state) {
			case FOLLOWING -> "seguindo " + this.targetName;
			case TO_PORTAL -> "indo ao portal atrás de " + this.targetName;
			case IN_PORTAL -> "atravessando o portal atrás de " + this.targetName;
		};
	}
}
