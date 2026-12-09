/*
 * JnpcCombat.java: o combate do JNPC. Fica "por cima" da tarefa atual: enquanto há um inimigo, o
 * combate controla o JNPC e a tarefa (seguir, patrulhar, voltar para casa) espera.
 *
 * QUANDO O JNPC LUTA (DESIGN.md, "Seguir: defesa do alvo" e "Patrulha ativa"):
 *  - autodefesa, em qualquer tarefa (inclusive parado): um mob hostil o machucou. Na patrulha
 *    pacífica (Fase 5), só contra quem atacou primeiro; dos outros monstros ele foge (RaiderAvoidance);
 *  - seguir: um mob hostil machucou o jogador seguido (com o JNPC a até follow.defend_range blocos
 *    dele), ou o jogador seguido está atacando um mob hostil (follow.assist_attack);
 *  - patrulha ativa: um mob hostil (invasor) dentro do raio da patrulha;
 *  - caça (Fase 3, etapa 7b): o HuntWork escolhe um animal e chama startHunt. Qualquer outra luta
 *    (autodefesa, invasor) passa na frente da caça.
 *
 * COMO LUTA:
 *  - de longe (Fase 4, etapa 8): com arco ou besta e munição, atira quando o inimigo está a mais de
 *    combat.ranged_min_distance (5) blocos, até combat.ranged_max_distance, com linha de visão e sem ninguém que
 *    não seja inimigo no caminho do tiro (jogador, aldeão, animal: isClearShot). Mais perto, espada;
 *  - corpo a corpo com a melhor arma do inventário, só com a barra de ataque cheia (golpe completo);
 *  - escudo na mão secundária: levantado enquanto espera a barra encher, abaixado para bater;
 *  - creeper: nunca corpo a corpo. Com arco ou besta e munição, atira de longe; sem, se afasta;
 *  - vida abaixo de follow.retreat_health por cento: para de atacar e se afasta (para trás do alvo
 *    seguido, ou para longe do inimigo).
 *
 * QUANDO DESISTE: o inimigo morre ou some; o alvo seguido fica mais longe que follow.chase_limit; o
 * invasor sai do raio da patrulha; o agressor (autodefesa) fica a mais de 16 blocos; ou 10 s sem
 * conseguir acertar nada. Na caça: o animal sai do raio, a vida do JNPC fica baixa ou 10 s sem acertar.
 *
 * O dano que o JNPC leva e o "golpe que mataria" ficam em CombatEvents.
 * A morte de verdade (Fase 4, etapa 5) é tratada por CombatEvents e JnpcDeath.
 * Desgaste das armas: 15% maior que o de um jogador (Fase 5, anti-farm), aplicado em ExtraWear pelo ItemStackWearMixin.
 *
 * CONEXÕES: criado pelo JnpcBrain (um por JNPC); usa CombatTargets, CombatEquipment e o navegador.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Combate de um JNPC.
 */
public class JnpcCombat {

	/** Por que o JNPC está lutando (muda as regras de desistência). */
	private enum Reason {
		/** Um mob o machucou. */
		SELF_DEFENSE,
		/** Um mob machucou o jogador seguido. */
		DEFEND_TARGET,
		/** O jogador seguido está atacando este mob. */
		ASSIST,
		/** Invasor dentro do raio da patrulha ativa. */
		INVADER,
		/** Animal escolhido pelo HuntWork (caça). */
		HUNT,
		/** Um jogador o atacou e a chance de vencê-lo é boa (PlayerThreat, 2026-12-08). */
		PLAYER
	}

	/**
	 * Um golpe no alvo seguido (ou dado por ele) só conta se aconteceu nos últimos 40 ticks (2 s).
	 * O jogo guarda o último agressor por até 5 s; sem esse limite o JNPC reagiria a golpes velhos.
	 */
	private static final int REACT_WINDOW_TICKS = 40;

	/** De quantos em quantos ticks recalcular o caminho até o inimigo (10 = 0,5 s). */
	private static final int REPATH_INTERVAL_TICKS = 10;

	/** De quantos em quantos ticks a patrulha ativa procura invasores (20 = 1 s). */
	private static final int INVADER_SCAN_INTERVAL_TICKS = 20;

	/** Folga (blocos) além do raio da patrulha antes de largar um invasor que fugiu. */
	private static final int INVADER_RADIUS_TOLERANCE = 4;

	/** Mais longe que isto (blocos) do inimigo, o JNPC corre para alcançá-lo. */
	private static final double SPRINT_DISTANCE = 6.0;

	/**
	 * Folga (blocos) em volta das entidades no teste do caminho do tiro: a flecha sobe e desce um pouco
	 * (arco), e um jogador andando pode entrar na frente durante o voo.
	 */
	private static final double CLEAR_SHOT_MARGIN = 0.5;

	/** Ticks puxando o arco para o tiro mais forte (BowItem.getPowerForTime chega a 1 em 20 ticks). */
	private static final int BOW_FULL_DRAW_TICKS = 20;

	/** Velocidade da flecha com o arco todo puxado (blocos por tick), usada para mirar. */
	private static final double ARROW_SPEED = 3.0;

	/** Gravidade da flecha (blocos por tick ao quadrado), usada para mirar um pouco acima do alvo. */
	private static final double ARROW_GRAVITY = 0.05;

	/** Tamanho (blocos) de cada passo de fuga, quando o JNPC se afasta de um inimigo. */
	/**
	 * Tag de mobs contra os quais o JNPC prefere arco ou besta (pedido do usuário em 2026-12-08): blaze
	 * (voa e atira fogo), esqueleto wither (o golpe dele causa o efeito Wither) e ghast. Com arma de longe
	 * e munição, ele se afasta até combat.ranged_min_distance e atira; sem, luta normalmente.
	 * Arquivo: data/i_still_here/tags/entity_type/jnpc_ranged_priority.json.
	 */
	public static final TagKey<EntityType<?>> RANGED_PRIORITY = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_ranged_priority"));

	/**
	 * Tag de mobs que veem e atacam o jogador de muito longe (ghast e blaze). Exceção à visão normal (o
	 * raio da patrulha) (pedido do usuário em 2026-12-08): o JNPC os nota até
	 * combat.long_sight_distance e ataca primeiro (patrulha ativa), tentando chegar perto para atirar com
	 * mais precisão; se não há caminho, atira em parábola.
	 * Arquivo: data/i_still_here/tags/entity_type/jnpc_long_sight_targets.json.
	 */
	public static final TagKey<EntityType<?>> LONG_SIGHT_TARGETS = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_long_sight_targets"));

	/**
	 * Tag dos mobs que o JNPC ataca correndo até eles, sempre de perto (pedido do usuário em 2026-12-08,
	 * opção 1 para a cocatriz do Ice and Fire): o olhar da cocatriz fere de longe, sem um "atacante" que
	 * a autodefesa reconheça, e só funciona a mais de 5 blocos. Quando um mob da tag tem o JNPC como alvo
	 * (combat.rush_distance), vira autodefesa: correr até ele e espada, nunca arco.
	 * Arquivo: data/i_still_here/tags/entity_type/jnpc_rush_targets.json.
	 */
	public static final TagKey<EntityType<?>> RUSH_TARGETS = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_rush_targets"));

	/**
	 * Quanto tempo (ticks) o JNPC desiste de correr atrás de um inimigo que ele percebeu que não vai
	 * alcançar, antes de tentar de novo (100 = 5 s). Nesse tempo ele fica parado atirando em parábola.
	 */
	private static final int UNREACHABLE_TICKS = 100;

	/**
	 * De quantos em quantos ticks conferir se a perseguição está dando certo (40 = 2 s): se o inimigo
	 * ficou mais longe do que estava, ele é mais rápido e o JNPC "percebe que não vai alcançar".
	 */
	private static final int CHASE_CHECK_TICKS = 40;

	/** Velocidade da flecha da besta (blocos por tick; CrossbowItem usa 3,15 para flechas). */
	private static final double CROSSBOW_ARROW_SPEED = 3.15;

	/** Inércia da flecha no ar: a cada tick a velocidade é multiplicada por isto (AbstractArrow, 0,99). */
	private static final double ARROW_INERTIA = 0.99;

	/** Ângulos (graus) que a mira em parábola tenta, do mais baixo ao mais alto. */
	private static final double MIN_PITCH = -45.0;
	private static final double MAX_PITCH = 45.0;

	/** Altura (blocos acima dos pés) do meio das pernas do homem do Fim, para onde o JNPC mira o golpe. */
	private static final double ENDERMAN_LEG_HEIGHT = 0.8;

	/** Quantos ticks de voo a simulação da flecha olha no máximo (5 s). */
	private static final int MAX_FLIGHT_TICKS = 100;

	/** A que distância (blocos) uma bola de fogo de ghast é sorteada para ser rebatida. */
	private static final double FIREBALL_WATCH_DISTANCE = 8.0;

	/** Quantas bolas de fogo sorteadas guardar antes de limpar a lista. */
	private static final int MAX_FIREBALLS_REMEMBERED = 64;

	private static final double FLEE_STEP = 8.0;

	/** Na retirada com vida baixa, quantos blocos atrás do alvo seguido o JNPC fica. */
	private static final double RETREAT_BEHIND_DISTANCE = 3.0;

	/** O cérebro jogador deste combate. */
	private final JnpcBrain brain;

	/** O inimigo atual, ou {@code null} se não está lutando. */
	private @Nullable LivingEntity target;

	/** Por que está lutando contra o inimigo atual. */
	private Reason reason = Reason.SELF_DEFENSE;

	/** Na caça: o raio (blocos, em volta da base) de onde o animal não pode sair. */
	private int huntRadius;

	/** Ticks desde o começo do combate atual. */
	private int ticks;

	/** Ticks desde o último golpe ou tiro (para desistir de inimigos inalcançáveis). */
	private int ticksWithoutHit;
	/**
	 * Quantos ticks seguidos a barra de ataque está cheia (pedido do usuário em 2026-12-08). O golpe só
	 * sai depois de {@code combat.melee_extra_delay_seconds} com a barra cheia: com a barra sozinha, o
	 * JNPC batia no ritmo máximo da arma, rápido demais. Volta a zero quando a barra esvazia (o golpe a
	 * esvazia).
	 */
	private int barFullTicks;
	/**
	 * Contra creeper no corpo a corpo (pedido do usuário em 2026-12-08): {@code true} depois de um golpe,
	 * enquanto o JNPC recua correndo para fora do alcance da explosão. Volta a {@code false} quando ele
	 * está longe o bastante, e o ciclo "chega, bate, recua" recomeça.
	 */
	private boolean creeperRetreat;
	/**
	 * Tick do jogo (getGameTime) a partir do qual o JNPC pode começar a puxar o arco ou carregar a besta
	 * de novo (pedido do usuário em 2026-12-08: sem a espera, ele era uma "metralhadora de flechas").
	 * Marcado a cada flecha que sai, com combat.ranged_shot_cooldown_seconds.
	 */
	private long nextShotTick;
	/**
	 * Bolas de fogo de ghast já sorteadas (pelo UUID): {@code true} = o JNPC vai rebatê-la. Cada bola é
	 * sorteada uma vez só (combat.fireball_deflect_chance), para a chance valer por bola e não por tick.
	 * Limpo quando passa de {@link #MAX_FIREBALLS_REMEMBERED}.
	 */
	private final Map<UUID, Boolean> fireballRolls = new HashMap<>();
	/**
	 * Contra homem do Fim: {@code true} = o próximo golpe é mirado nas pernas (sorteado no começo da luta
	 * e depois de cada golpe, com combat.enderman_leg_aim_chance). Só muda para onde o JNPC olha.
	 */
	private boolean aimLegs;

	/**
	 * Até que tick (tempo do jogo) o inimigo atual conta como "inalcançável": sem caminho até ele, ou ele
	 * se afastava mais rápido do que o JNPC corria. Nesse tempo, com arco, o JNPC atira em parábola
	 * parado em vez de correr atrás. Zerado a cada inimigo novo.
	 */
	private long unreachableUntil;

	/** Distância até o inimigo na última conferência da perseguição ({@link #CHASE_CHECK_TICKS}). */
	private double lastChaseDistance = Double.MAX_VALUE;

	/**
	 * Inimigos dos quais o JNPC desistiu de vez: saíram do limite da perseguição e do alcance do tiro em
	 * parábola (pedido do usuário em 2026-12-08: "parar perseguição por definitivo"). A patrulha não os
	 * escolhe de novo; só voltam a ser inimigos se atacarem o JNPC (autodefesa). Limpo quando passa de
	 * {@link #MAX_ABANDONED_REMEMBERED}.
	 */
	private final java.util.Set<UUID> abandoned = new java.util.HashSet<>();

	/** Quantos inimigos abandonados lembrar no máximo (só para a lista não crescer sem fim). */
	private static final int MAX_ABANDONED_REMEMBERED = 64;

	/**
	 * Conta os combates: aumenta 1 cada vez que o JNPC sai de "sem inimigo" para "lutando". As poções
	 * usam esse número para jogar os buffs só uma vez por combate.
	 */
	private int fightNumber;

	/**
	 * Cria o combate de um JNPC.
	 *
	 * @param brain o cérebro
	 */
	public JnpcCombat(JnpcBrain brain) {
		this.brain = brain;
	}

	/**
	 * Diz se o JNPC está lutando.
	 *
	 * @return {@code true} se há um inimigo
	 */
	public boolean isActive() {
		return this.target != null;
	}

	/**
	 * Diz se o JNPC está lutando contra um inimigo (sem contar a caça de um animal).
	 *
	 * @return {@code true} se há um inimigo que não é caça
	 */
	public boolean isFighting() {
		return this.target != null && this.reason != Reason.HUNT;
	}

	/**
	 * Texto para o /istillhere list.
	 *
	 * @return ex.: "lutando contra Zumbi", ou {@code null} se não está lutando
	 */
	public @Nullable String describe() {
		if (this.target == null) {
			return null;
		}
		if (this.reason == Reason.HUNT) {
			return "caçando " + this.target.getName().getString();
		}
		return (this.isLowHealth() ? "recuando de " : "lutando contra ") + this.target.getName().getString();
	}

	/**
	 * Diz se o JNPC está livre para começar uma caça: sem luta e sem vida baixa.
	 *
	 * @return {@code true} se pode caçar
	 */
	public boolean canStartHunt() {
		return this.target == null && !this.isLowHealth();
	}

	/**
	 * Começa a caçar um animal (chamado pelo HuntWork, que já conferiu as regras do HuntRules). A
	 * partir do próximo tick o combate controla o JNPC, como numa luta: aproxima, bate com a barra de
	 * ataque cheia (sem escudo, para não andar devagar atrás do bicho que foge).
	 *
	 * @param prey   o animal
	 * @param radius o raio em volta da base de onde o animal não pode sair (senão, desiste)
	 * @return {@code true} se a caça começou; {@code false} se o JNPC já estava lutando
	 */
	public boolean startHunt(LivingEntity prey, int radius) {
		if (!this.canStartHunt()) {
			return false;
		}
		this.huntRadius = radius;
		this.setTarget(prey, Reason.HUNT);
		return true;
	}

	/**
	 * Avisado (por CombatEvents) quando o JNPC leva dano de alguém. Se for um alvo permitido, vira o
	 * inimigo atual: a autodefesa vem antes de qualquer outra luta.
	 *
	 * @param attacker quem causou o dano (o atirador, no caso de flechas)
	 */
	public void onHurtBy(LivingEntity attacker) {
		if (!CombatTargets.isSelfDefenseTarget(attacker, this.brain.jnpc()) || attacker == this.target) {
			return;
		}
		if (this.brain.raiders().shouldFlee(attacker) && !this.brain.raiders().isCornered()) {
			return; // pillager, ou monstro na patrulha pacífica: foge em vez de lutar (RaiderAvoidance), salvo se encurralado
		}
		if (this.target == null || this.reason != Reason.SELF_DEFENSE) {
			this.setTarget(attacker, Reason.SELF_DEFENSE);
		}
	}

	/**
	 * O número do combate atual (ver o campo {@code fightNumber}).
	 *
	 * @return o número
	 */
	public int fightNumber() {
		return this.fightNumber;
	}

	/**
	 * Solta escudo ou arco em uso, sem atirar. Usado pelas poções antes de um arremesso.
	 */
	public void releaseHands() {
		this.stopUsingItem();
	}

	/**
	 * Para de lutar (o JNPC vai sair do mundo, ou a tarefa mudou).
	 */
	public void clear() {
		if (this.target != null) {
			this.target = null;
			this.brain.navigator().stop();
		}
		this.stopUsingItem();
	}

	/**
	 * Roda a cada tick, ANTES do comportamento da tarefa.
	 *
	 * @return {@code true} se o combate controlou o JNPC neste tick (a tarefa não roda)
	 */
	public boolean tick() {
		this.deflectFireballs();
		this.acquireTarget();
		if (this.target != null && !this.isStillValid(this.target)) {
			IStillHere.LOGGER.debug("JNPC of {} stopped fighting {}", this.brain.jnpc().getPlainTextName(), this.target.getName().getString());
			this.clear();
		}
		if (this.target == null) {
			return false;
		}
		this.ticks++;
		this.ticksWithoutHit++;
		if (this.isLowHealth()) {
			this.retreat(this.target);
		} else if (CombatTargets.isCreeper(this.target)) {
			this.fightCreeper((Creeper) this.target);
		} else if (this.target.is(RUSH_TARGETS)) {
			this.fightMelee(this.target); // cocatriz: sempre de perto (de longe o olhar dela fere)
		} else if (this.canShoot(this.target) || this.shouldLongShot(this.target)) {
			this.fightRanged(this.target);
		} else if (this.shouldKeepRange(this.target)) {
			this.moveAwayFrom(this.target); // mob de arco primeiro, perto demais: recua para atirar
		} else {
			this.fightMelee(this.target);
		}
		return true;
	}

	// ------------------------------------------------------------------------------------------
	// Escolha e validade do inimigo
	// ------------------------------------------------------------------------------------------

	/**
	 * Troca o inimigo atual.
	 *
	 * @param newTarget o inimigo
	 * @param newReason por que lutar
	 */
	private void setTarget(LivingEntity newTarget, Reason newReason) {
		if (this.target == null) {
			this.fightNumber++;
		}
		this.target = newTarget;
		this.reason = newReason;
		this.ticks = 0;
		this.ticksWithoutHit = 0;
		this.creeperRetreat = false;
		this.unreachableUntil = 0L;
		this.lastChaseDistance = Double.MAX_VALUE;
		this.rollLegAim();
		IStillHere.LOGGER.debug("JNPC of {} is fighting {} ({})", this.brain.jnpc().getPlainTextName(), newTarget.getName().getString(), newReason);
	}

	/**
	 * Procura um inimigo novo conforme a tarefa atual (a autodefesa chega por {@link #onHurtBy}).
	 * Só procura quando não está lutando: o inimigo atual não é trocado no meio da luta. Com vida
	 * baixa, não procura briga nova (só a autodefesa, que chega por {@link #onHurtBy}, e mesmo ela
	 * vira retirada).
	 */
	private void acquireTarget() {
		// Caçando, ainda procura inimigos: um invasor passa na frente da caça.
		if ((this.target != null && this.reason != Reason.HUNT) || this.isLowHealth()) {
			return;
		}
		if (this.brain.jnpc().tickCount % INVADER_SCAN_INTERVAL_TICKS == 0 && this.acquireCreeperThreat()) {
			return; // creeper vindo para cima: vem antes de tudo, em qualquer tarefa
		}
		if (this.brain.jnpc().tickCount % INVADER_SCAN_INTERVAL_TICKS == 0 && this.acquireRushThreat()) {
			return; // cocatriz (e outros da tag) mirando o JNPC: correr até ela
		}
		JnpcBehavior behavior = this.brain.behavior();
		if (behavior instanceof FollowBehavior follow) {
			this.acquireFollowTarget(follow);
		} else if (this.brain.currentPatrol() instanceof PatrolBehavior patrol && patrol.mode() == IStillHereConfig.PatrolMode.ACTIVE
				&& this.brain.jnpc().tickCount % INVADER_SCAN_INTERVAL_TICKS == 0) {
			this.acquireInvader(patrol);
		}
	}

	/**
	 * Creeper vindo para cima do JNPC (o alvo do creeper é ele), a menos de combat.creeper_safe_distance:
	 * vira o inimigo atual, como autodefesa, em qualquer tarefa (pedido do usuário em 2026-12-08). Antes,
	 * sem arco, um creeper nunca virava alvo: o JNPC continuava trabalhando e o creeper explodia ao lado
	 * dele. Na patrulha pacífica (e nos mobs de quem ele foge) fica de fora: ali quem cuida é a fuga.
	 *
	 * @return {@code true} se achou um creeper e o pôs como inimigo
	 */
	private boolean acquireCreeperThreat() {
		JnpcPlayer jnpc = this.brain.jnpc();
		double safe = IStillHereConfig.COMBAT_CREEPER_SAFE_DISTANCE.get();
		List<Creeper> creepers = jnpc.level().getEntitiesOfClass(Creeper.class, jnpc.getBoundingBox().inflate(safe), creeper ->
				creeper.getTarget() == jnpc && CombatTargets.isValidTarget(creeper) && jnpc.distanceTo(creeper) < safe
						&& !this.brain.raiders().shouldFlee(creeper));
		return creepers.stream()
				.min(Comparator.comparingDouble(jnpc::distanceToSqr))
				.map(creeper -> {
					this.setTarget(creeper, Reason.SELF_DEFENSE);
					return true;
				})
				.orElse(false);
	}

	/**
	 * Mob da tag {@link #RUSH_TARGETS} que tem o JNPC como alvo, a até combat.rush_distance e à vista:
	 * vira o inimigo atual, como autodefesa, em qualquer tarefa. Na patrulha pacífica (e nos mobs de quem
	 * ele foge) fica de fora: ali quem cuida é a fuga.
	 *
	 * @return {@code true} se achou um e o pôs como inimigo
	 */
	private boolean acquireRushThreat() {
		JnpcPlayer jnpc = this.brain.jnpc();
		double range = IStillHereConfig.COMBAT_RUSH_DISTANCE.get();
		return jnpc.level().getEntitiesOfClass(Mob.class, jnpc.getBoundingBox().inflate(range), mob ->
						mob.is(RUSH_TARGETS) && mob.isAlive() && mob.getTarget() == jnpc
								&& jnpc.distanceToSqr(mob) <= range * range && jnpc.hasLineOfSight(mob)
								&& !this.brain.raiders().shouldFlee(mob))
				.stream()
				.min(Comparator.comparingDouble(jnpc::distanceToSqr))
				.map(mob -> {
					this.setTarget(mob, Reason.SELF_DEFENSE);
					return true;
				})
				.orElse(false);
	}

	/**
	 * Um jogador o atacou e a chance de vencê-lo é boa ({@link PlayerThreat}): ele vira o inimigo atual.
	 * Passa na frente de qualquer luta, menos de outra autodefesa ou de outro jogador.
	 *
	 * @param player o jogador
	 */
	public void defendAgainstPlayer(net.minecraft.world.entity.player.Player player) {
		if (this.target == player) {
			return;
		}
		if (this.target == null || (this.reason != Reason.SELF_DEFENSE && this.reason != Reason.PLAYER)
				|| this.brain.raiders().isCornered()) {
			this.setTarget(player, Reason.PLAYER);
		}
	}

	/**
	 * Larga a luta contra este jogador, se for ele o inimigo atual (a chance caiu e o JNPC vai fugir).
	 *
	 * @param player o jogador
	 */
	public void dropPlayer(net.minecraft.world.entity.player.Player player) {
		if (this.target == player) {
			this.clear();
		}
	}

	/**
	 * Seguir: defende o alvo de quem o machucou, ou ajuda no ataque dele.
	 *
	 * <p>O jogo já anota, em cada entidade, quem a machucou por último e quem ela machucou por último,
	 * com o tick em que aconteceu. O mod só lê essas anotações (nada da IA do lobo é copiado).
	 *
	 * @param follow o comportamento de seguir
	 */
	private void acquireFollowTarget(FollowBehavior follow) {
		JnpcPlayer jnpc = this.brain.jnpc();
		ServerPlayer player = follow.target(this.brain);
		if (player == null || player.level() != jnpc.level()) {
			return;
		}
		double defendRange = IStillHereConfig.FOLLOW_DEFEND_RANGE.get();
		if (jnpc.distanceToSqr(player) > defendRange * defendRange) {
			return; // longe demais: o "seguir" primeiro aproxima o JNPC do alvo
		}
		LivingEntity attacker = player.getLastHurtByMob();
		if (player.tickCount - player.getLastHurtByMobTimestamp() <= REACT_WINDOW_TICKS && CombatTargets.isInitiativeTarget(attacker)) {
			this.setTarget(attacker, Reason.DEFEND_TARGET);
			return;
		}
		LivingEntity victim = player.getLastHurtMob();
		if (IStillHereConfig.FOLLOW_ASSIST_ATTACK.get() && player.tickCount - player.getLastHurtMobTimestamp() <= REACT_WINDOW_TICKS
				&& CombatTargets.isInitiativeTarget(victim)) {
			this.setTarget(victim, Reason.ASSIST);
		}
	}

	/**
	 * Patrulha ativa: procura o invasor mais perto dentro do raio, que o JNPC consiga ver.
	 * Creepers também entram, com ou sem arma de longe: sem arco, ele os enfrenta com "bate e recua"
	 * (ver fightCreeper; antes de 2026-12-08 eram ignorados sem arco e explodiam do lado dele).
	 *
	 * @param patrol o comportamento de patrulha
	 */
	private void acquireInvader(PatrolBehavior patrol) {
		JnpcPlayer jnpc = this.brain.jnpc();
		HomePoint home = this.brain.home();
		if (home.level() != jnpc.level()) {
			return;
		}
		int radius = patrol.radius();
		AABB area = new AABB(home.blockPos()).inflate(radius, IStillHereConfig.COMBAT_INVADER_VERTICAL_RANGE.get(), radius);
		List<LivingEntity> candidates = jnpc.level().getEntitiesOfClass(LivingEntity.class, area, entity ->
				CombatTargets.isInvader(entity, jnpc)
						&& home.horizontalDistanceTo(entity) <= radius
						&& !this.abandoned.contains(entity.getUUID())
						&& jnpc.hasLineOfSight(entity));
		LivingEntity invader = candidates.stream().min(Comparator.comparingDouble(jnpc::distanceToSqr)).orElse(null);
		if (invader == null) {
			invader = this.findLongSightTarget(); // ghast ou blaze de longe: exceção à visão curta
		}
		if (invader != null) {
			this.setTarget(invader, Reason.INVADER);
		}
	}

	/**
	 * Procura um mob da tag {@link #LONG_SIGHT_TARGETS} (ghast, blaze) a até combat.long_sight_distance,
	 * à vista. Esses mobs veem e atacam o jogador de muito longe, por isso o JNPC ataca primeiro, sem
	 * esperar ser provocado (pedido do usuário em 2026-12-08). Não depende do raio da patrulha.
	 *
	 * @return o mais perto, ou {@code null}
	 */
	private @Nullable LivingEntity findLongSightTarget() {
		JnpcPlayer jnpc = this.brain.jnpc();
		double sight = IStillHereConfig.COMBAT_LONG_SIGHT_DISTANCE.get();
		return jnpc.level().getEntitiesOfClass(LivingEntity.class, jnpc.getBoundingBox().inflate(sight), entity ->
						entity.is(LONG_SIGHT_TARGETS) && CombatTargets.isValidTarget(entity)
								&& jnpc.distanceToSqr(entity) <= sight * sight && jnpc.hasLineOfSight(entity)
								&& !this.abandoned.contains(entity.getUUID())
								&& !this.brain.raiders().shouldFlee(entity))
				.stream()
				.min(Comparator.comparingDouble(jnpc::distanceToSqr))
				.orElse(null);
	}

	/**
	 * Confere se ainda vale a pena lutar contra o inimigo atual.
	 *
	 * @param enemy o inimigo atual
	 * @return {@code false} para desistir
	 */
	private boolean isStillValid(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (this.reason == Reason.HUNT) {
			// Animal: as regras de CombatTargets (só hostis) não valem aqui. Com vida baixa, larga a caça
			// em vez de "recuar" de uma vaca.
			return enemy.isAlive() && !enemy.isRemoved() && enemy.level() == jnpc.level() && this.ticksWithoutHit <= IStillHereConfig.ticks(IStillHereConfig.COMBAT_GIVE_UP_SECONDS)
					&& !this.isLowHealth() && this.brain.home().horizontalDistanceTo(enemy) <= this.huntRadius + INVADER_RADIUS_TOLERANCE;
		}
		if (this.reason == Reason.PLAYER) {
			// Jogador: as regras de CombatTargets (que nunca aceitam jogadores) não valem aqui. A luta acaba
			// se ele sair do jogo, virar espectador ou criativo, for para longe ou não levar dano por um tempo.
			boolean playing = !(enemy instanceof net.minecraft.world.entity.player.Player player)
					|| (!player.isSpectator() && !player.getAbilities().invulnerable);
			return enemy.isAlive() && !enemy.isRemoved() && enemy.level() == jnpc.level() && playing
					&& this.ticksWithoutHit <= IStillHereConfig.ticks(IStillHereConfig.COMBAT_GIVE_UP_SECONDS)
					&& this.isWithinPursuit(enemy);
		}
		// Autodefesa aceita também neutros e golems que estão atrás do JNPC (isSelfDefenseTarget); quando
		// o mob se acalma (larga o JNPC como alvo), a luta acaba.
		boolean allowed = this.reason == Reason.SELF_DEFENSE ? CombatTargets.isSelfDefenseTarget(enemy, jnpc) : CombatTargets.isValidTarget(enemy);
		// Cocatriz (tag RUSH_TARGETS): ela troca de alvo a toda hora (o alvo fica vazio e volta, visto no
		// teste). Depois de começar a correr até ela, a luta continua mesmo sem ela mirá-lo agora, desde que
		// não seja de ninguém (domesticada).
		if (!allowed && this.reason == Reason.SELF_DEFENSE && enemy.is(RUSH_TARGETS) && enemy.isAlive()) {
			allowed = !(enemy instanceof net.minecraft.world.entity.OwnableEntity ownable && ownable.getOwnerReference() != null);
		}
		if (!allowed || enemy.level() != jnpc.level() || this.ticksWithoutHit > IStillHereConfig.ticks(IStillHereConfig.COMBAT_GIVE_UP_SECONDS)) {
			return false;
		}
		if (this.brain.raiders().shouldFlee(enemy) && !this.brain.raiders().isCornered()) {
			return false; // o encurralamento acabou (ou é um monstro a evitar na patrulha pacífica): volta a fugir
		}
		return switch (this.reason) {
			// Provocado (autodefesa) ou atacando um invasor: as faixas da perseguição (isWithinPursuit).
			case SELF_DEFENSE -> this.isWithinPursuit(enemy);
			case DEFEND_TARGET, ASSIST -> {
				// Só enquanto ainda está seguindo e não se afastou demais do alvo seguido.
				ServerPlayer player = this.brain.behavior() instanceof FollowBehavior follow ? follow.target(this.brain) : null;
				double limit = IStillHereConfig.FOLLOW_CHASE_LIMIT.get();
				yield player != null && player.level() == jnpc.level() && jnpc.distanceToSqr(player) <= limit * limit;
			}
			case INVADER -> this.brain.currentPatrol() instanceof PatrolBehavior && this.isWithinPursuit(enemy);
			case HUNT, PLAYER -> true; // já tratados acima
		};
	}

	/**
	 * Diz se a vida do JNPC está abaixo do limite de retirada (follow.retreat_health, em %).
	 *
	 * @return {@code true} com vida baixa
	 */
	private boolean isLowHealth() {
		JnpcPlayer jnpc = this.brain.jnpc();
		return jnpc.getHealth() * 100.0F < jnpc.getMaxHealth() * IStillHereConfig.FOLLOW_RETREAT_HEALTH.get();
	}

	// ------------------------------------------------------------------------------------------
	// Lutar
	// ------------------------------------------------------------------------------------------

	/**
	 * A espera a mais depois da barra de ataque cheia, em ticks ({@code combat.melee_extra_delay_seconds}
	 * x 20). Também usada pela conta longe ({@code FarCombat}), para as duas darem o mesmo ritmo.
	 *
	 * @return os ticks de espera (0 = sem espera)
	 */
	public static int extraDelayTicks() {
		return (int) Math.round(IStillHereConfig.COMBAT_MELEE_EXTRA_DELAY_SECONDS.get() * 20.0);
	}

	/**
	 * Corpo a corpo: aproxima, levanta o escudo enquanto a barra de ataque enche e bate com ela cheia.
	 *
	 * @param enemy o inimigo
	 */
	private void fightMelee(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		JnpcNavigator navigator = this.brain.navigator();
		if (jnpc.isUsingItem() && jnpc.getUsedItemHand() == InteractionHand.MAIN_HAND) {
			jnpc.stopUsingItem(); // estava puxando um arco (creeper anterior): solta sem atirar
		}
		int weapon = CombatEquipment.bestMeleeSlot(jnpc);
		if (weapon != CombatEquipment.NOT_FOUND) {
			CombatEquipment.equip(jnpc, weapon);
		} else {
			CombatEquipment.putAwayAvoided(jnpc); // sem arma: não bater com a espada evitada (Fase 5)
		}
		double distance = jnpc.distanceTo(enemy);

		// Na caça o escudo fica abaixado: segurar o escudo deixa o JNPC lento, e o animal foge.
		boolean shieldAllowed = this.reason != Reason.HUNT;
		// isWithinEntityInteractionRange: o mesmo teste de alcance que o jogo faz com um jogador real.
		if (!jnpc.isWithinEntityInteractionRange(enemy, 0.0)) {
			boolean pathFound = true;
			if (!navigator.isMoving() || this.ticks % REPATH_INTERVAL_TICKS == 0) {
				// Correr + pular é só da fuga do ciclope por enquanto (decisão do usuário em 2026-12-08); a
				// cocatriz é alcançada só correndo.
				pathFound = navigator.moveTo(enemy.blockPosition(), 1, distance > SPRINT_DISTANCE);
			}
			if (this.reason != Reason.HUNT) {
				this.notePursuit(enemy, pathFound); // percebe se não vai alcançá-lo (tiro em parábola)
			}
			this.setShield(shieldAllowed && distance < IStillHereConfig.COMBAT_SHIELD_RAISE_DISTANCE.get());
			return;
		}
		navigator.stop();
		this.lookAtForHit(enemy);
		if (this.updateAttackBar() && jnpc.hasLineOfSight(enemy)) {
			this.setShield(false);
			this.hit(enemy);
			this.rollLegAim();
		} else {
			this.setShield(shieldAllowed);
		}
	}

	/**
	 * A espera depois de cada flecha, em ticks ({@code combat.ranged_shot_cooldown_seconds} x 20).
	 * Também usada pela conta longe ({@code FarCombat}).
	 *
	 * @return os ticks de espera (0 = sem espera)
	 */
	public static int shotCooldownTicks() {
		return (int) Math.round(IStillHereConfig.COMBAT_RANGED_SHOT_COOLDOWN_SECONDS.get() * 20.0);
	}

	/**
	 * Conta mais um tick da barra de ataque e diz se o golpe já pode sair. Chamar uma vez por tick de
	 * luta corpo a corpo.
	 *
	 * <p>getAttackStrengthScale: a "barra de ataque" (1 = cheia). Bater antes disso dá pouco dano. Depois
	 * de cheia, ainda espera combat.melee_extra_delay_seconds (ver barFullTicks).
	 *
	 * @return {@code true} se a barra está cheia há tempo suficiente
	 */
	private boolean updateAttackBar() {
		this.barFullTicks = this.brain.jnpc().getAttackStrengthScale(0.5F) >= 1.0F ? this.barFullTicks + 1 : 0;
		return this.barFullTicks > extraDelayTicks();
	}

	/**
	 * Dá um golpe corpo a corpo no inimigo, com a animação do braço.
	 *
	 * @param enemy o inimigo (já ao alcance)
	 */
	private void hit(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		// attack: o mesmo método que o jogo chama quando um jogador real clica num mob. Passa pelos
		// eventos do NeoForge (AttackEntityEvent), então mods de proteção podem impedir o golpe.
		float before = enemy.getHealth() + enemy.getAbsorptionAmount();
		jnpc.attack(enemy);
		jnpc.swing(InteractionHand.MAIN_HAND); // animação do braço para quem estiver vendo
		// Só conta como acerto o golpe que tirou vida. ARMADILHA: um golpe sem efeito (alvo
		// invulnerável, golpe cancelado por um mod de proteção) zerava o relógio e o JNPC batia para
		// sempre; agora ele desiste depois de combat.give_up_seconds, como com um inimigo inalcançável.
		if (!enemy.isAlive() || enemy.getHealth() + enemy.getAbsorptionAmount() < before) {
			this.ticksWithoutHit = 0;
		}
	}

	/**
	 * Sorteia se o próximo golpe contra um homem do Fim vai nas pernas (combat.enderman_leg_aim_chance).
	 */
	private void rollLegAim() {
		this.aimLegs = this.brain.jnpc().getRandom().nextDouble() < IStillHereConfig.COMBAT_ENDERMAN_LEG_AIM_CHANCE.get();
	}

	/**
	 * Olha para o inimigo antes do golpe. Contra um homem do Fim, na maior parte das vezes olha para as
	 * pernas (pedido do usuário em 2026-12-08): encarar a cabeça é o que o deixa bravo, e um jogador
	 * experiente bate nas pernas. O dano é o mesmo (o jogo não tem dano por parte do corpo).
	 *
	 * @param enemy o inimigo
	 */
	private void lookAtForHit(LivingEntity enemy) {
		if (enemy instanceof EnderMan && this.aimLegs) {
			this.brain.jnpc().lookAt(EntityAnchorArgument.Anchor.EYES, enemy.position().add(0.0, ENDERMAN_LEG_HEIGHT, 0.0));
		} else {
			this.brain.navigator().lookAt(enemy);
		}
	}

	/**
	 * Diz se o inimigo passou do limite de sempre da perseguição (os valores originais, mantidos a pedido
	 * do usuário em 2026-12-08): invasor fora do raio da patrulha + {@link #INVADER_RADIUS_TOLERANCE};
	 * autodefesa a mais de combat.self_defense_range do JNPC. As outras razões não têm limite aqui.
	 *
	 * @param enemy o inimigo
	 * @return {@code true} se o JNPC não deve mais correr atrás dele
	 */
	private boolean isBeyondChaseLimit(LivingEntity enemy) {
		return switch (this.reason) {
			case INVADER -> !(this.brain.currentPatrol() instanceof PatrolBehavior patrol)
					|| this.brain.home().horizontalDistanceTo(enemy) > patrol.radius() + INVADER_RADIUS_TOLERANCE;
			case SELF_DEFENSE, PLAYER -> this.brain.jnpc().distanceTo(enemy) > (enemy.is(RUSH_TARGETS)
					? IStillHereConfig.COMBAT_RUSH_DISTANCE.get() : IStillHereConfig.COMBAT_SELF_DEFENSE_RANGE.get());
			default -> false;
		};
	}

	/**
	 * A regra da perseguição (pedido do usuário em 2026-12-08), para um inimigo com quem o JNPC já luta:
	 * <ol>
	 *   <li>dentro do limite de sempre ({@link #isBeyondChaseLimit}): persegue normalmente;</li>
	 *   <li>fora dele: o inimigo está a até combat.long_shot_max_distance (59), à vista, e o JNPC tem arco
	 *       ou besta com munição? Se sim, ataca em parábola. Se não, desiste dele de vez (vai para
	 *       {@link #abandoned}).</li>
	 * </ol>
	 * Ghast e blaze (tag {@link #LONG_SIGHT_TARGETS}) valem também até combat.long_sight_distance.
	 *
	 * @param enemy o inimigo
	 * @return {@code true} para continuar a luta
	 */
	private boolean isWithinPursuit(LivingEntity enemy) {
		if (!this.isBeyondChaseLimit(enemy) && !enemy.is(LONG_SIGHT_TARGETS)) {
			return true;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		boolean ranged = CombatEquipment.rangedSlot(jnpc) != CombatEquipment.NOT_FOUND;
		if (ranged && jnpc.distanceTo(enemy) <= this.longShotRange(enemy) && jnpc.hasLineOfSight(enemy)) {
			return true;
		}
		if (enemy.is(LONG_SIGHT_TARGETS) && !this.isBeyondChaseLimit(enemy)) {
			return true; // ghast ou blaze ainda dentro da área de sempre: continua (pode ser de espada)
		}
		if (this.abandoned.size() >= MAX_ABANDONED_REMEMBERED) {
			this.abandoned.clear();
		}
		this.abandoned.add(enemy.getUUID());
		IStillHere.LOGGER.info("JNPC of {} gave up on {}: beyond chase and long-shot range", jnpc.getPlainTextName(), enemy.getName().getString());
		return false;
	}

	/**
	 * Até onde vai o tiro em parábola contra este inimigo: combat.long_shot_max_distance, ou
	 * combat.long_sight_distance se for maior e o inimigo for ghast ou blaze.
	 *
	 * @param enemy o inimigo
	 * @return a distância máxima (blocos)
	 */
	private double longShotRange(LivingEntity enemy) {
		double max = IStillHereConfig.COMBAT_LONG_SHOT_MAX_DISTANCE.get();
		return enemy.is(LONG_SIGHT_TARGETS) ? Math.max(max, IStillHereConfig.COMBAT_LONG_SIGHT_DISTANCE.get()) : max;
	}

	/**
	 * Diz se o JNPC deve parar e atirar em parábola: tem arco ou besta com munição, o inimigo está entre
	 * combat.ranged_max_distance e combat.long_shot_max_distance, à vista e com o caminho do tiro livre, e
	 * o JNPC "percebeu que não vai alcançá-lo" ({@link #isOutOfReach}).
	 *
	 * @param enemy o inimigo
	 * @return {@code true} para atirar em parábola
	 */
	private boolean shouldLongShot(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		double distance = jnpc.distanceTo(enemy);
		return distance > IStillHereConfig.COMBAT_RANGED_MAX_DISTANCE.get() && distance <= this.longShotRange(enemy)
				&& this.isOutOfReach(enemy)
				&& CombatEquipment.rangedSlot(jnpc) != CombatEquipment.NOT_FOUND
				&& jnpc.hasLineOfSight(enemy) && this.isClearShot(enemy);
	}

	/**
	 * "Não vou alcançá-lo": o inimigo passou do limite da perseguição ({@link #isBeyondChaseLimit}), ou a
	 * perseguição falhou há pouco (sem caminho, preso, ou o inimigo se afastava mais rápido; ver
	 * {@link #notePursuit}). Ghast e blaze não contam o limite: o JNPC tenta chegar perto deles para atirar
	 * com mais precisão enquanto houver caminho.
	 *
	 * @param enemy o inimigo
	 * @return {@code true} se não vale correr atrás agora
	 */
	private boolean isOutOfReach(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (jnpc.level().getGameTime() < this.unreachableUntil) {
			return true;
		}
		return !enemy.is(LONG_SIGHT_TARGETS) && this.isBeyondChaseLimit(enemy);
	}

	/**
	 * Chamado enquanto o JNPC corre atrás do inimigo (fightMelee, longe do alcance do braço): marca o
	 * inimigo como inalcançável por {@link #UNREACHABLE_TICKS} se não há caminho, se o JNPC ficou preso,
	 * ou se, além de combat.ranged_max_distance, o inimigo ficou mais longe nos últimos
	 * {@link #CHASE_CHECK_TICKS} (é mais rápido que o JNPC).
	 *
	 * @param enemy o inimigo
	 * @param pathFound resultado do último pedido de caminho ({@code true} se achou)
	 */
	private void notePursuit(LivingEntity enemy, boolean pathFound) {
		JnpcPlayer jnpc = this.brain.jnpc();
		long now = jnpc.level().getGameTime();
		double distance = jnpc.distanceTo(enemy);
		boolean losing = false;
		if (this.ticks % CHASE_CHECK_TICKS == 0) {
			losing = distance > IStillHereConfig.COMBAT_RANGED_MAX_DISTANCE.get() && distance > this.lastChaseDistance + 0.5;
			this.lastChaseDistance = distance;
		}
		if (!pathFound || this.brain.navigator().wasStuck() || losing) {
			this.unreachableUntil = now + UNREACHABLE_TICKS;
			this.lastChaseDistance = Double.MAX_VALUE;
		}
	}

	/**
	 * Diz se o JNPC deve atirar no inimigo agora (etapa 8): tem arco ou besta com munição, o inimigo está
	 * entre combat.ranged_min_distance e combat.ranged_max_distance, à vista, e o caminho do tiro está livre.
	 *
	 * @param enemy o inimigo
	 * @return {@code true} para atirar; {@code false} para o corpo a corpo (que também aproxima)
	 */
	private boolean canShoot(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		double distance = jnpc.distanceTo(enemy);
		// Além de ranged_max_distance quem decide é shouldLongShot (tiro em parábola).
		double max = IStillHereConfig.COMBAT_RANGED_MAX_DISTANCE.get();
		return distance > IStillHereConfig.COMBAT_RANGED_MIN_DISTANCE.get() && distance <= max
				&& CombatEquipment.rangedSlot(jnpc) != CombatEquipment.NOT_FOUND
				&& jnpc.hasLineOfSight(enemy) && this.isClearShot(enemy);
	}

	/**
	 * Mob da tag {@link #RANGED_PRIORITY} perto demais para o tiro: com arma de longe e munição, o JNPC
	 * recua em vez de partir para o corpo a corpo. Sem arma de longe, sem visão ou com alguém na linha de
	 * tiro, devolve {@code false} e a luta segue normal (espada).
	 *
	 * @param enemy o inimigo
	 * @return {@code true} para recuar
	 */
	private boolean shouldKeepRange(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		return enemy.is(RANGED_PRIORITY)
				&& jnpc.distanceTo(enemy) <= IStillHereConfig.COMBAT_RANGED_MIN_DISTANCE.get()
				&& CombatEquipment.rangedSlot(jnpc) != CombatEquipment.NOT_FOUND
				&& jnpc.hasLineOfSight(enemy) && this.isClearShot(enemy);
	}

	/**
	 * Rebate bolas de fogo de ghast (pedido do usuário em 2026-12-08). Cada bola que chega a menos de
	 * {@link #FIREBALL_WATCH_DISTANCE} blocos é sorteada uma vez (combat.fireball_deflect_chance). Se o
	 * sorteio deu certo, quando ela entra no alcance do braço o JNPC olha para o ghast que a jogou e dá
	 * um golpe nela.
	 *
	 * <p>COMO O JOGO FAZ: um golpe de jogador numa bola de fogo não causa dano; o jogo a "desvia" na
	 * direção para onde o jogador está olhando (Player.deflectProjectile, desvio AIM_DEFLECT). Por isso o
	 * JNPC olha para o ghast antes do golpe: a bola volta para ele. Roda em qualquer tarefa, mesmo sem
	 * estar lutando.
	 */
	private void deflectFireballs() {
		JnpcPlayer jnpc = this.brain.jnpc();
		double chance = IStillHereConfig.COMBAT_FIREBALL_DEFLECT_CHANCE.get();
		if (chance <= 0.0) {
			return;
		}
		if (this.fireballRolls.size() > MAX_FIREBALLS_REMEMBERED) {
			this.fireballRolls.clear();
		}
		List<LargeFireball> fireballs = jnpc.level().getEntitiesOfClass(LargeFireball.class,
				jnpc.getBoundingBox().inflate(FIREBALL_WATCH_DISTANCE), LargeFireball::isAlive);
		for (LargeFireball fireball : fireballs) {
			boolean deflect = this.fireballRolls.computeIfAbsent(fireball.getUUID(), id -> jnpc.getRandom().nextDouble() < chance);
			if (!deflect || !jnpc.isWithinEntityInteractionRange(fireball, 0.0)) {
				continue;
			}
			Entity owner = fireball.getOwner();
			if (owner != null) {
				jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, owner.getEyePosition()); // a bola volta para onde ele olha
			}
			jnpc.attack(fireball);
			jnpc.swing(InteractionHand.MAIN_HAND);
			this.fireballRolls.put(fireball.getUUID(), false); // um golpe por bola
			IStillHere.LOGGER.info("JNPC of {} hit back a ghast fireball", jnpc.getPlainTextName());
		}
	}

	/**
	 * De longe (etapa 8): para, mira e atira com o arco ou a besta. Se o inimigo chegar a menos de
	 * combat.ranged_min_distance, o próximo tick já é corpo a corpo (fightMelee solta o arco sem atirar).
	 *
	 * @param enemy o inimigo
	 */
	private void fightRanged(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (jnpc.getUsedItemHand() == InteractionHand.OFF_HAND) {
			this.setShield(false); // as duas mãos não podem "usar" ao mesmo tempo
		}
		CombatEquipment.equip(jnpc, CombatEquipment.rangedSlot(jnpc));
		this.brain.navigator().stop();
		this.aimArrowAt(enemy);
		this.shoot();
	}

	/**
	 * Confere se o caminho do tiro está livre: nenhuma entidade viva que NÃO seja inimiga (jogador,
	 * aldeão, golem, pet, animal) perto da linha reta dos olhos do JNPC até o meio do alvo. Assim ele não
	 * acerta o jogador que segue nem os animais de alguém. Blocos já são conferidos pelo hasLineOfSight.
	 *
	 * <p>AABB.clip: diz se a linha reta entre dois pontos atravessa a caixa (a "caixa de colisão" da
	 * entidade, aumentada pela folga).
	 *
	 * @param enemy o alvo
	 * @return {@code true} se ninguém está no caminho
	 */
	private boolean isClearShot(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		Vec3 from = jnpc.getEyePosition();
		Vec3 to = enemy.getBoundingBox().getCenter();
		AABB corridor = new AABB(from, to).inflate(CLEAR_SHOT_MARGIN + 1.0);
		List<LivingEntity> inTheWay = jnpc.level().getEntitiesOfClass(LivingEntity.class, corridor, other ->
				other != jnpc && other != enemy && other.isAlive() && !other.isSpectator() && !CombatTargets.isValidTarget(other)
						&& other.getBoundingBox().inflate(CLEAR_SHOT_MARGIN).clip(from, to).isPresent());
		return inTheWay.isEmpty();
	}

	/**
	 * Creeper. Com arco ou besta: mantém combat.creeper_safe_distance e atira de longe. Sem arma de longe,
	 * ou com o creeper já em cima: "bate e recua" (pedido do usuário em 2026-12-08), como um jogador faz:
	 * <ol>
	 *   <li>chega perto correndo, só se o creeper não estiver chiando;</li>
	 *   <li>com o creeper ao alcance e a barra de ataque pronta, dá um golpe (o empurrão do golpe também
	 *       o afasta);</li>
	 *   <li>recua correndo até combat.creeper_safe_distance (o creeper para de chiar quando o alvo passa
	 *       de 7 blocos) e repete até abatê-lo.</li>
	 * </ol>
	 * Chiando e sem golpe pronto, ele só recua.
	 *
	 * @param creeper o creeper
	 */
	private void fightCreeper(Creeper creeper) {
		JnpcPlayer jnpc = this.brain.jnpc();
		JnpcNavigator navigator = this.brain.navigator();
		double distance = jnpc.distanceTo(creeper);
		double safe = IStillHereConfig.COMBAT_CREEPER_SAFE_DISTANCE.get();
		// getSwellDir > 0: o creeper está "chiando" (vai explodir).
		boolean swelling = creeper.getSwellDir() > 0;
		int ranged = CombatEquipment.rangedSlot(jnpc);
		boolean barReady = this.updateAttackBar();

		if (this.creeperRetreat) {
			if (distance < safe) {
				this.moveAwayFrom(creeper);
				return;
			}
			this.creeperRetreat = false; // longe o bastante: o ciclo pode recomeçar
		}

		// Ao alcance do braço: golpe, se a barra estiver pronta; senão, sai de perto se ele chia.
		if (jnpc.isWithinEntityInteractionRange(creeper, 0.0)) {
			if (barReady && jnpc.hasLineOfSight(creeper)) {
				int weapon = CombatEquipment.bestMeleeSlot(jnpc);
				if (weapon != CombatEquipment.NOT_FOUND) {
					CombatEquipment.equip(jnpc, weapon);
				} else {
					CombatEquipment.putAwayAvoided(jnpc);
				}
				this.setShield(false);
				navigator.lookAt(creeper);
				this.hit(creeper);
				this.creeperRetreat = true;
				navigator.stop(); // o próximo tick já recua (moveAwayFrom recalcula o caminho)
				return;
			}
			if (swelling) {
				this.moveAwayFrom(creeper);
				return;
			}
			navigator.stop();
			navigator.lookAt(creeper);
			return; // espera a barra encher, ao alcance
		}

		if (ranged != CombatEquipment.NOT_FOUND) {
			// Com arma de longe: perto demais (ou chiando), se afasta; na distância segura, atira.
			if (distance < safe || (swelling && distance < safe + 2.0)) {
				this.setShield(true);
				this.moveAwayFrom(creeper);
				return;
			}
			if (jnpc.getUsedItemHand() == InteractionHand.OFF_HAND) {
				this.setShield(false); // as duas mãos não podem "usar" ao mesmo tempo
			}
			CombatEquipment.equip(jnpc, ranged);
			if (distance > IStillHereConfig.COMBAT_RANGED_MAX_DISTANCE.get() || !jnpc.hasLineOfSight(creeper)) {
				if (!navigator.isMoving() || this.ticks % REPATH_INTERVAL_TICKS == 0) {
					// Precisão grande: basta chegar a uns 12 blocos (alcance de tiro), não encostar.
					navigator.moveTo(creeper.blockPosition(), (int) (safe + 5.0), false);
				}
				return;
			}
			navigator.stop();
			this.aimArrowAt(creeper);
			this.shoot();
			return;
		}

		// Sem arma de longe: chiando, recua; quieto, chega perto correndo para o golpe.
		if (jnpc.isUsingItem() && jnpc.getUsedItemHand() == InteractionHand.MAIN_HAND) {
			jnpc.stopUsingItem();
		}
		if (swelling) {
			this.moveAwayFrom(creeper);
			return;
		}
		if (!navigator.isMoving() || this.ticks % REPATH_INTERVAL_TICKS == 0) {
			navigator.moveTo(creeper.blockPosition(), 1, true);
		}
	}

	/**
	 * Mira o arco: olha para o meio do alvo, um pouco acima para compensar a queda da flecha
	 * (queda = gravidade × tempo² ÷ 2, com tempo = distância ÷ velocidade). Além de
	 * combat.ranged_max_distance, a mira é em parábola, com o ângulo de {@link #ballisticPitch}.
	 *
	 * @param enemy o alvo
	 */
	private void aimArrowAt(LivingEntity enemy) {
		JnpcPlayer jnpc = this.brain.jnpc();
		double dx = enemy.getX() - jnpc.getX();
		double dz = enemy.getZ() - jnpc.getZ();
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		if (horizontal > IStillHereConfig.COMBAT_RANGED_MAX_DISTANCE.get()) {
			// Longe: tiro em parábola (compensação de queda; pedido do usuário em 2026-12-08).
			boolean crossbow = jnpc.getMainHandItem().getItem() instanceof CrossbowItem;
			Double pitch = ballisticPitch(horizontal, enemy.getY(0.5) - jnpc.getEyeY(), crossbow ? CROSSBOW_ARROW_SPEED : ARROW_SPEED);
			if (pitch != null) {
				// Um ponto na direção do alvo, na altura que dá o ângulo calculado.
				double rise = horizontal * Math.tan(Math.toRadians(pitch));
				jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(enemy.getX(), jnpc.getEyeY() + rise, enemy.getZ()));
				return;
			}
		}
		double flightTicks = horizontal / ARROW_SPEED;
		double drop = ARROW_GRAVITY * flightTicks * flightTicks / 2.0;
		Vec3 aim = new Vec3(enemy.getX(), enemy.getY(0.5) + drop, enemy.getZ());
		jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, aim);
	}

	/**
	 * Calcula o ângulo do arco (em graus, positivo = para cima) para a flecha chegar a um ponto, com a
	 * física da flecha do jogo: a cada tick ela anda a velocidade, a velocidade é multiplicada por 0,99
	 * (resistência do ar) e cai 0,05 (gravidade). A conta "atira" flechas imaginárias com ângulos entre
	 * -45 e 45 graus e procura, por busca binária, o ângulo mais baixo que passa na altura do alvo.
	 *
	 * <p>Busca binária: testa o meio do intervalo; se a flecha passou abaixo do alvo, o ângulo certo está
	 * na metade de cima; senão, na de baixo. Cada teste divide o intervalo por 2.
	 *
	 * @param horizontal distância horizontal até o alvo (blocos)
	 * @param height     altura do alvo em relação aos olhos do JNPC (blocos; negativo = abaixo)
	 * @param speed      velocidade inicial da flecha (blocos por tick)
	 * @return o ângulo, ou {@code null} se nem o ângulo mais alto alcança o alvo
	 */
	static @Nullable Double ballisticPitch(double horizontal, double height, double speed) {
		if (heightAt(MAX_PITCH, horizontal, speed) < height) {
			return null; // longe demais para o arco
		}
		double low = MIN_PITCH;
		double high = MAX_PITCH;
		for (int i = 0; i < 30; i++) {
			double mid = (low + high) / 2.0;
			if (heightAt(mid, horizontal, speed) < height) {
				low = mid;
			} else {
				high = mid;
			}
		}
		return high;
	}

	/**
	 * Simula uma flecha e diz em que altura (em relação ao ponto de saída) ela passa a uma distância
	 * horizontal. Se cair antes de chegar lá (tempo de voo esgotado), devolve um valor muito baixo.
	 *
	 * @param pitch      ângulo do tiro (graus, positivo = para cima)
	 * @param horizontal distância horizontal (blocos)
	 * @param speed      velocidade inicial (blocos por tick)
	 * @return a altura em que ela passa
	 */
	private static double heightAt(double pitch, double horizontal, double speed) {
		double radians = Math.toRadians(pitch);
		double vx = speed * Math.cos(radians);
		double vy = speed * Math.sin(radians);
		double x = 0.0;
		double y = 0.0;
		for (int tick = 0; tick < MAX_FLIGHT_TICKS; tick++) {
			double nextX = x + vx;
			double nextY = y + vy;
			if (nextX >= horizontal) {
				return y + (nextY - y) * (horizontal - x) / (nextX - x); // ponto exato entre os dois ticks
			}
			x = nextX;
			y = nextY;
			vx *= ARROW_INERTIA;
			vy = vy * ARROW_INERTIA - ARROW_GRAVITY;
		}
		return Double.NEGATIVE_INFINITY;
	}

	/**
	 * Atira com a arma de longe da mão principal, como um jogador segurando o botão direito:
	 * <ul>
	 *   <li>arco: começa a puxar; com o arco todo puxado, solta (a flecha sai);</li>
	 *   <li>besta: começa a carregar; carregada, solta o botão; no tick seguinte, "usar" atira.</li>
	 * </ul>
	 * {@code gameMode.useItem} é o mesmo caminho do clique direito de um jogador real (passa pelos
	 * eventos do NeoForge, como o de encaixar a flecha).
	 */
	private void shoot() {
		JnpcPlayer jnpc = this.brain.jnpc();
		ItemStack weapon = jnpc.getMainHandItem();
		long now = jnpc.level().getGameTime();
		if (!jnpc.isUsingItem()) {
			boolean wasCharged = CrossbowItem.isCharged(weapon);
			if (!wasCharged && now < this.nextShotTick) {
				return; // ainda na espera depois da última flecha (combat.ranged_shot_cooldown_seconds)
			}
			jnpc.gameMode.useItem(jnpc, jnpc.level(), weapon, InteractionHand.MAIN_HAND);
			if (wasCharged) {
				this.ticksWithoutHit = 0; // a besta carregada disparou agora
				this.nextShotTick = now + shotCooldownTicks();
			}
			return;
		}
		if (weapon.getItem() instanceof BowItem && jnpc.getTicksUsingItem() >= BOW_FULL_DRAW_TICKS) {
			jnpc.releaseUsingItem();
			this.ticksWithoutHit = 0;
			this.nextShotTick = now + shotCooldownTicks();
		} else if (weapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(weapon)) {
			jnpc.releaseUsingItem();
		}
	}

	/**
	 * Vida baixa: para de atacar e se afasta. Seguindo alguém, fica atrás dele (do lado oposto ao
	 * inimigo); senão, foge para longe do inimigo. O escudo fica levantado.
	 *
	 * @param threat o inimigo
	 */
	private void retreat(LivingEntity threat) {
		JnpcPlayer jnpc = this.brain.jnpc();
		JnpcNavigator navigator = this.brain.navigator();
		if (jnpc.isUsingItem() && jnpc.getUsedItemHand() == InteractionHand.MAIN_HAND) {
			jnpc.stopUsingItem();
		}
		this.setShield(true);
		ServerPlayer player = this.brain.behavior() instanceof FollowBehavior follow ? follow.target(this.brain) : null;
		if (player == null || player.level() != jnpc.level()) {
			this.moveAwayFrom(threat);
			return;
		}
		if (!navigator.isMoving() || this.ticks % REPATH_INTERVAL_TICKS == 0) {
			Vec3 away = horizontalDirection(threat.position(), player.position());
			navigator.moveTo(BlockPos.containing(player.position().add(away.scale(RETREAT_BEHIND_DISTANCE))), 1, true);
		}
	}

	/**
	 * Anda para longe de um inimigo, em passos de {@code raids.flee_step} blocos.
	 *
	 * @param threat o inimigo
	 */
	private void moveAwayFrom(LivingEntity threat) {
		JnpcPlayer jnpc = this.brain.jnpc();
		JnpcNavigator navigator = this.brain.navigator();
		if (navigator.isMoving() && this.ticks % REPATH_INTERVAL_TICKS != 0) {
			return;
		}
		Vec3 away = horizontalDirection(threat.position(), jnpc.position());
		navigator.moveTo(BlockPos.containing(jnpc.position().add(away.scale(FLEE_STEP))), 2, true);
	}

	/**
	 * Direção horizontal (tamanho 1) de um ponto para outro. Pontos no mesmo lugar: qualquer direção.
	 *
	 * @param from de onde
	 * @param to   para onde
	 * @return o vetor de direção
	 */
	private static Vec3 horizontalDirection(Vec3 from, Vec3 to) {
		Vec3 direction = new Vec3(to.x - from.x, 0.0, to.z - from.z);
		return direction.lengthSqr() < 1.0E-6 ? new Vec3(1.0, 0.0, 0.0) : direction.normalize();
	}

	// ------------------------------------------------------------------------------------------
	// Escudo e itens em uso
	// ------------------------------------------------------------------------------------------

	/**
	 * Levanta ou abaixa o escudo da mão secundária (se houver). "Levantar" = começar a usar o item,
	 * como segurar o botão direito. O jogo só conta o bloqueio depois de alguns ticks de uso (o atraso
	 * do escudo), por isso ele sobe antes de o inimigo chegar.
	 *
	 * @param raised {@code true} para levantar
	 */
	private void setShield(boolean raised) {
		JnpcPlayer jnpc = this.brain.jnpc();
		boolean usingShield = jnpc.isUsingItem() && jnpc.getUsedItemHand() == InteractionHand.OFF_HAND;
		if (raised && !jnpc.isUsingItem() && CombatEquipment.hasShield(jnpc)) {
			jnpc.startUsingItem(InteractionHand.OFF_HAND);
		} else if (!raised && usingShield) {
			jnpc.stopUsingItem();
		}
	}

	/**
	 * Solta qualquer item em uso (escudo, arco), sem atirar.
	 */
	private void stopUsingItem() {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (jnpc.isUsingItem()) {
			jnpc.stopUsingItem();
		}
	}
}
