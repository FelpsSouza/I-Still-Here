/*
 * FollowBehavior.java: a tarefa "seguir <jogador>" (a parte de andar atrás do alvo e de portais).
 *
 * Regras (DESIGN.md, "Regras de patrulha e seguir"):
 *  - só começa com o alvo online, na mesma dimensão e a até follow.start_distance blocos;
 *  - o alvo atravessa um portal para uma dimensão permitida (follow.dimensions): o JNPC anda até o
 *    mesmo portal, atravessa (com o atraso natural do portal) e continua seguindo. Nada de
 *    teleporte direto para perto do jogador;
 *  - o alvo vai para uma dimensão fora da lista (End, dimensões de mods): o JNPC avisa
 *    "Não posso ir para lá." e volta para casa;
 *  - não chega ao portal no prazo (follow.portal_timeout), ou o alvo some sem portal (/tp, pérola,
 *    morte, logout), ou fica mais longe que follow.lose_distance: desiste ("Estou voltando para casa.");
 *  - desistiu: a tarefa não volta até o jogador relogar (o cérebro passa para a linha seguinte depois
 *    de chegar em casa).
 *
 * PORTAIS DE OUTROS MODS: o mod não procura o portal do Nether pelo nome. Ele usa o bloco por onde o
 * alvo entrou (Entity.portalProcess, público na 26.1.2): qualquer bloco que implemente a interface
 * Portal do jogo serve, desde que a dimensão de destino esteja na lista permitida.
 *
 * A defesa do alvo fica em JnpcCombat e as poções em PotionSupport (rodam antes desta classe).
 * O prazo do "seguir" é a comida: quando ela acaba, o JnpcBrain troca esta tarefa pelo
 * StarvingBehavior (ver JnpcHunger).
 *
 * CONEXÕES: criado pelo JnpcBrain (tryStart); recebe do JnpcManager os avisos de troca de dimensão.
 */
package dev.istillhere.ai;

import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcMessages;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Portal;
import org.jetbrains.annotations.Nullable;

/**
 * Comportamento de seguir um jogador, inclusive por portais.
 */
public class FollowBehavior implements JnpcBehavior {

	/** Distância (blocos) em que o JNPC para perto do alvo, para não ficar "empurrando" o jogador. */
	private static final double KEEP_DISTANCE = 3.0;

	/** Mais longe que isto (blocos), o JNPC corre para alcançar o alvo. */
	private static final double SPRINT_DISTANCE = 8.0;

	/** De quantos em quantos ticks recalcular o caminho até o alvo (o alvo se move). 10 = 0,5 s. */
	private static final int REPATH_INTERVAL_TICKS = 10;

	/**
	 * Limite (ticks) parado dentro do portal esperando a travessia. O portal do Nether leva 80 ticks
	 * (4 s) para um jogador em sobrevivência; 300 (15 s) cobre portais de mods mais lentos.
	 */
	private static final int MAX_TICKS_IN_PORTAL = 300;

	/** Em que parte do "seguir" o JNPC está. */
	private enum State {
		/** Andando atrás do alvo. */
		FOLLOWING,
		/** O alvo atravessou um portal: indo até o mesmo portal. */
		TO_PORTAL,
		/** Parado dentro do portal, esperando a travessia. */
		IN_PORTAL
	}

	/** A tarefa do livro (nome do alvo). */
	private final String targetName;

	/** Estado atual. */
	private State state = State.FOLLOWING;

	/** Bloco do portal por onde o alvo entrou (só nos estados de portal). */
	private @Nullable BlockPos portalEntry;

	/** O bloco de portal (tipo) que o alvo usou, para reconhecer o mesmo portal. */
	private @Nullable Portal portalType;

	/** Ticks desde a última troca de estado. */
	private int stateTicks;

	/**
	 * Cria o "seguir" (use {@link #tryStart}).
	 *
	 * @param targetName nome do alvo
	 */
	private FollowBehavior(String targetName) {
		this.targetName = targetName;
	}

	/**
	 * Tenta começar o "seguir". Só começa com o alvo online, vivo, na mesma dimensão e perto.
	 *
	 * @param brain      o cérebro
	 * @param targetName nome do alvo
	 * @return o comportamento, ou {@code null} se não pode começar agora
	 */
	public static @Nullable FollowBehavior tryStart(JnpcBrain brain, String targetName) {
		ServerPlayer target = findTarget(brain, targetName);
		if (target == null || target.level() != brain.jnpc().level()) {
			return null;
		}
		double maxDistance = IStillHereConfig.FOLLOW_START_DISTANCE.get();
		if (target.distanceToSqr(brain.jnpc()) > maxDistance * maxDistance) {
			return null;
		}
		return new FollowBehavior(targetName);
	}

	/**
	 * Procura o alvo entre os jogadores online. JNPCs, espectadores e mortos não contam.
	 *
	 * @param brain      o cérebro
	 * @param targetName nome do alvo (sem diferença de maiúsculas)
	 * @return o jogador, ou {@code null}
	 */
	private static @Nullable ServerPlayer findTarget(JnpcBrain brain, String targetName) {
		ServerPlayer player = brain.jnpc().level().getServer().getPlayerList().getPlayerByName(targetName);
		if (player == null || player instanceof JnpcPlayer || player.isRemoved() || !player.isAlive() || player.isSpectator()) {
			return null;
		}
		return player;
	}

	/**
	 * O jogador seguido, se continua válido (usado também pelo combate e pelas poções).
	 *
	 * @param brain o cérebro
	 * @return o alvo, ou {@code null}
	 */
	public @Nullable ServerPlayer target(JnpcBrain brain) {
		return findTarget(brain, this.targetName);
	}

	/**
	 * Roda a cada tick enquanto esta é a tarefa do JNPC: acha o alvo pelo nome e passa para o
	 * passo do estado atual (seguindo, indo ao portal ou atravessando). Sem alvo no servidor, desiste.
	 *
	 * @param brain o cérebro do JNPC
	 */
	@Override
	public void tick(JnpcBrain brain) {
		ServerPlayer target = findTarget(brain, this.targetName);
		if (target == null) {
			// Saiu do servidor, morreu ou virou espectador: desiste em silêncio (não há a quem avisar).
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
	 * Andando atrás do alvo.
	 *
	 * @param brain  o cérebro
	 * @param target o alvo
	 */
	private void tickFollowing(JnpcBrain brain, ServerPlayer target) {
		JnpcNavigator navigator = brain.navigator();
		if (target.level() != brain.jnpc().level()) {
			// Trocou de dimensão sem passar pelo aviso de portal (não deveria acontecer): desiste.
			this.giveUp(brain, target, JnpcMessages.FOLLOW_GOING_HOME);
			return;
		}
		double distance = Math.sqrt(target.distanceToSqr(brain.jnpc()));
		if (distance > IStillHereConfig.FOLLOW_LOSE_DISTANCE.get()) {
			// /tp, pérola do Ender, cavalo rápido, elytra...
			this.giveUp(brain, target, JnpcMessages.FOLLOW_GOING_HOME);
			return;
		}
		if (distance <= KEEP_DISTANCE) {
			navigator.stop();
			navigator.lookAt(target);
			return;
		}
		// Recalcula de tempos em tempos, ou logo se parou (chegou ou ficou preso).
		if (!navigator.isMoving() || this.stateTicks % REPATH_INTERVAL_TICKS == 0) {
			// Precisão 2: chegar a até 2 blocos do alvo já basta.
			navigator.moveTo(target.blockPosition(), 2, distance > SPRINT_DISTANCE);
		}
	}

	/**
	 * Indo até o portal por onde o alvo entrou.
	 *
	 * @param brain  o cérebro
	 * @param target o alvo
	 */
	private void tickToPortal(JnpcBrain brain, ServerPlayer target) {
		if (target.level() == brain.jnpc().level()) {
			// O alvo voltou pelo portal antes de o JNPC atravessar: volta a segui-lo normalmente.
			this.enterState(State.FOLLOWING);
			return;
		}
		if (this.stateTicks > IStillHereConfig.FOLLOW_PORTAL_TIMEOUT.get() * 20) {
			this.giveUp(brain, target, JnpcMessages.FOLLOW_GOING_HOME);
			return;
		}
		// isInsidePortalThisTick: o jogo marca isso quando a entidade encosta num bloco de portal.
		PortalProcessor portal = brain.jnpc().portalProcess;
		if (portal != null && portal.isInsidePortalThisTick() && this.portalType != null && portal.isSamePortal(this.portalType)) {
			this.enterState(State.IN_PORTAL);
			brain.navigator().stop(); // fica parado dentro do portal até o jogo fazer a travessia
			return;
		}
		JnpcNavigator navigator = brain.navigator();
		if (this.portalEntry != null && (!navigator.isMoving() || this.stateTicks % REPATH_INTERVAL_TICKS == 0)) {
			// Precisão 0: precisa pisar dentro do bloco do portal.
			navigator.moveTo(this.portalEntry, 0, true);
		}
	}

	/**
	 * Parado dentro do portal, esperando a travessia (o jogo a faz sozinho depois do atraso).
	 *
	 * @param brain  o cérebro
	 * @param target o alvo
	 */
	private void tickInPortal(JnpcBrain brain, ServerPlayer target) {
		if (this.stateTicks > MAX_TICKS_IN_PORTAL) {
			this.giveUp(brain, target, JnpcMessages.FOLLOW_GOING_HOME);
			return;
		}
		PortalProcessor portal = brain.jnpc().portalProcess;
		if (portal == null || !portal.isInsidePortalThisTick()) {
			// Foi empurrado para fora do portal: tenta entrar de novo (o prazo recomeça a contar).
			this.enterState(State.TO_PORTAL);
		}
	}

	/**
	 * Chamado pelo JnpcBrain quando um jogador real troca de dimensão. Se for o alvo e ele saiu
	 * daqui, o JNPC vai atrás pelo portal (só para as dimensões da lista follow.dimensions) ou desiste.
	 *
	 * @param brain       o cérebro do JNPC
	 * @param player      o jogador que trocou de dimensão
	 * @param origin      a dimensão de onde ele saiu
	 * @param destination a dimensão para onde ele foi
	 */
	@Override
	public void onPlayerChangedDimension(JnpcBrain brain, ServerPlayer player, ResourceKey<Level> origin, ResourceKey<Level> destination) {
		if (this.state != State.FOLLOWING || !player.getName().getString().equalsIgnoreCase(this.targetName)
				|| origin != brain.jnpc().level().dimension()) {
			return;
		}
		// O alvo foi para uma dimensão que não está na lista permitida (o End, dimensões de mods).
		if (!IStillHereConfig.FOLLOW_DIMENSIONS.get().contains(destination.identifier().toString())) {
			this.giveUp(brain, player, JnpcMessages.FOLLOW_CANNOT_GO);
			return;
		}
		// Atravessou um portal? O portalProcess do alvo ainda guarda o bloco de entrada. O bloco
		// precisa ser um portal de verdade (interface Portal), no mundo de onde o alvo saiu.
		// O jogo liga a "espera de portal" (portal cooldown) logo antes de fazer a travessia; um /tp
		// não liga. Assim um portalProcess antigo, que ainda não expirou, não engana a checagem.
		PortalProcessor portal = player.portalProcess;
		if (portal == null || !player.isOnPortalCooldown()) {
			// Sem portal (/tp, morte e renascimento noutra dimensão...): desiste.
			this.giveUp(brain, player, JnpcMessages.FOLLOW_GOING_HOME);
			return;
		}
		BlockPos entry = portal.getEntryPosition();
		if (!(brain.jnpc().level().getBlockState(entry).getBlock() instanceof Portal portalBlock) || !portal.isSamePortal(portalBlock)) {
			this.giveUp(brain, player, JnpcMessages.FOLLOW_GOING_HOME);
			return;
		}
		this.portalEntry = entry;
		this.portalType = portalBlock;
		this.enterState(State.TO_PORTAL);
		brain.navigator().stop();
	}

	/**
	 * Chamado pelo JnpcBrain quando o próprio JNPC troca de dimensão (atravessou o portal):
	 * volta a seguir o alvo do outro lado.
	 *
	 * @param brain o cérebro do JNPC
	 */
	@Override
	public void onSelfChangedDimension(JnpcBrain brain) {
		// Atravessou o portal: volta a seguir. Se o alvo não estiver mais por perto, tickFollowing
		// desiste sozinho (distância ou dimensão diferente).
		this.portalEntry = null;
		this.portalType = null;
		this.enterState(State.FOLLOWING);
	}

	/**
	 * Desiste: avisa o alvo e volta para casa (a tarefa só volta quando o jogador relogar).
	 *
	 * @param brain   o cérebro
	 * @param target  o alvo, que recebe a fala
	 * @param messageKey o motivo da fala (constante de JnpcMessages); a frase é sorteada
	 */
	private void giveUp(JnpcBrain brain, ServerPlayer target, String messageKey) {
		String message = JnpcMessages.pick(messageKey, brain.jnpc().getRandom(), brain.jnpc().getPlainTextName());
		if (message != null) {
			brain.sayTo(target, message); // motivo sem frases nos arquivos de falas: desiste calado
		}
		brain.abandonTask();
	}

	/**
	 * Troca de estado e zera o contador de ticks.
	 *
	 * @param newState o estado novo
	 */
	private void enterState(State newState) {
		this.state = newState;
		this.stateTicks = 0;
	}

	/**
	 * Texto curto do que o JNPC está fazendo, para o /istillhere list.
	 *
	 * @return a descrição
	 */
	@Override
	public String describe() {
		return switch (this.state) {
			case FOLLOWING -> "seguindo " + this.targetName;
			case TO_PORTAL -> "indo ao portal atrás de " + this.targetName;
			case IN_PORTAL -> "atravessando o portal atrás de " + this.targetName;
		};
	}
}
