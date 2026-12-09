/*
 * RaiderAvoidance.java: o JNPC foge de pillagers e, com Mau Presságio, fica fora das vilas. Na
 * patrulha pacífica, foge também de monstros (Fase 5).
 *
 * PILLAGERS (DESIGN.md, "Pillagers e raids"):
 *  - quem conta: entidades da tag i_still_here:jnpc_flee_from (padrão: #minecraft:illager +
 *    ravager; a bruxa fica fora) e qualquer capitão (quem carrega o estandarte);
 *  - o JNPC não os ataca por iniciativa. Ao ver um a até raids.flee_distance blocos, se afasta em
 *    direção ao alvo seguido (ou à base) e evita a área por raids.avoid_time minutos;
 *  - encurralado (sem caminho para fugir, com o pillager perto), tenta se defender.
 *
 * MAU PRESSÁGIO (DESIGN.md, "Mau Presságio do jogador"): o efeito que o jogador já tinha continua no JNPC
 * até acabar. Enquanto ele durar, o JNPC não entra em área de vila; se a base fica numa vila, ele
 * espera do lado de fora. Motivo: um jogador com Mau Presságio dentro de uma vila começa uma raid
 * (BadOmenMobEffect troca o efeito por "Presságio de Raid"), e ninguém quer raid com o jogador offline.
 * Rede de segurança: CombatEvents.onEffectApplicable recusa o Presságio de Raid no JNPC.
 *
 * PATRULHA PACÍFICA (pedido do usuário em 2026-12-07): o JNPC evita a luta o máximo possível.
 *  - Foge de um monstro hostil que o VÊ a até patrol.pacific_flee_distance blocos, e de qualquer
 *    monstro que o tenha como ALVO (Mob.getTarget, o "foco" do mob; vale também para os neutros
 *    bravos, como o homem do Fim). A fuga é a mesma dos pillagers, inclusive o "encurralado".
 *  - Quem o ATACA PRIMEIRO vira o "agressor" (revengeTarget): o JNPC luta só com ele (autodefesa do
 *    JnpcCombat, que já recua com a vida baixa) e continua fugindo dos outros.
 *  - Atirador que ataca primeiro (esqueleto, bruxa...: RangedAttackMob): com arco ou besta e munição,
 *    o JNPC revida; sem eles, foge e só luta encurralado.
 *  - Não cria área a evitar (a área a evitar é só dos pillagers).
 *
 * VILA: o jogo considera "vila" a área perto de camas, sinos e locais de trabalho de aldeões
 * (ServerLevel.isVillage). O mod usa exatamente esse teste.
 *
 * CONEXÕES: criado pelo JnpcBrain; roda antes do combate; o combate pergunta shouldFlee/isCornered;
 * a patrulha pergunta isAvoided; o JnpcManager usa outsideVillage na viagem para casa.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Fuga de pillagers e desvio de vilas com Mau Presságio.
 */
public class RaiderAvoidance {

	/** Tag de tipos de entidade dos quais o JNPC foge (data/i_still_here/tags/entity_type/jnpc_flee_from.json). */
	public static final TagKey<EntityType<?>> FLEE_FROM = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_flee_from"));

	/**
	 * Tag dos mobs dos quais o JNPC foge correndo e pulando ao mesmo tempo, para ganhar velocidade
	 * (data/i_still_here/tags/entity_type/jnpc_sprint_jump_from.json). Por enquanto só o ciclope do
	 * Ice and Fire, que alcança e mata o JNPC numa fuga só correndo (teste da rodada 3).
	 */
	public static final TagKey<EntityType<?>> SPRINT_JUMP_FROM = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_sprint_jump_from"));

	/** De quantos em quantos ticks procurar pillagers por perto (10 = 0,5 s). */
	private static final int SCAN_INTERVAL_TICKS = 10;

	/** De quantos em quantos ticks recalcular o caminho de fuga. */
	private static final int REPATH_INTERVAL_TICKS = 10;

	/** Já perto do destino da fuga (blocos): dali em diante, só se afasta do pillager. */
	private static final double DESTINATION_REACHED = 4.0;

	/** Ticks de jogo por minuto (20 por segundo × 60). */
	private static final long TICKS_PER_MINUTE = 1200L;

	/** Distâncias (blocos) testadas ao procurar um ponto fora da vila. */
	private static final int[] VILLAGE_ESCAPE_DISTANCES = {8, 16, 24, 32, 48, 64};

	/** Quantas direções testar em cada distância ao procurar um ponto fora da vila. */
	private static final int VILLAGE_ESCAPE_DIRECTIONS = 8;

	/**
	 * Uma área a evitar, em volta de onde um pillager foi visto.
	 *
	 * @param dimension a dimensão
	 * @param center    onde o pillager estava
	 * @param untilTick até que tick do jogo (Level.getGameTime) a área vale
	 */
	private record AvoidZone(ResourceKey<Level> dimension, Vec3 center, long untilTick) {
	}

	/** O cérebro jogador desta fuga. */
	private final JnpcBrain brain;

	/** Áreas a evitar (perdidas num reinício do servidor, o que é aceitável: duram poucos minutos). */
	private final List<AvoidZone> zones = new ArrayList<>();

	/** O pillager (ou, na patrulha pacífica, o monstro) do qual está fugindo, ou {@code null}. */
	private @Nullable LivingEntity threat;

	/**
	 * Patrulha pacífica: o monstro que atacou primeiro e que o JNPC enfrenta (não foge dele). Esquecido
	 * quando morre, some ou fica longe (combat.self_defense_range).
	 */
	private @Nullable LivingEntity revengeTarget;

	/**
	 * Jogador do qual o JNPC está fugindo (PlayerThreat: a chance de vencê-lo era baixa), ou
	 * {@code null}. Vale até {@link #playerThreatUntil}, e só enquanto ele está a até raids.flee_distance.
	 */
	private @Nullable Player playerThreat;

	/** Até que tick do jogo a fuga do {@link #playerThreat} vale (renovado a cada golpe dele). */
	private long playerThreatUntil;

	/** Ticks que faltam do estado "encurralado". */
	private int corneredTicks;

	/**
	 * Ticks que faltam da espera depois de uma fuga (raids.after_flee_wait_seconds; PRIORIDADES item 6):
	 * o JNPC fica parado olhando para {@link #lastThreatPosition} antes de voltar à tarefa.
	 */
	private int calmTicks;

	/** Onde o perigo estava da última vez que o JNPC fugiu dele (para onde olhar na espera). */
	private Vec3 lastThreatPosition = Vec3.ZERO;

	/** O perigo da última fuga (para saber, na espera, se ele ainda está por perto), ou {@code null}. */
	private @Nullable LivingEntity lastThreat;

	/** Ticks de espera que ainda podem ser renovados (o teto raids.after_flee_max_wait_seconds). */
	private int calmBudgetTicks;

	/** Ticks desde o começo da fuga atual. */
	private int fleeTicks;

	/** Ticks seguidos, durante a fuga, com o pillager a menos de {@code raids.cornered_distance}. */
	private int closeTicks;

	/**
	 * Cria a fuga de um JNPC.
	 *
	 * @param brain o cérebro
	 */
	public RaiderAvoidance(JnpcBrain brain) {
		this.brain = brain;
	}

	/**
	 * Diz se o JNPC deve fugir desta entidade (está na tag, ou é um capitão de qualquer tipo).
	 *
	 * @param entity a entidade
	 * @return {@code true} para fugir
	 */
	public static boolean isFleeFrom(Entity entity) {
		return entity.is(FLEE_FROM) || (entity instanceof Raider raider && raider.isCaptain());
	}

	/**
	 * Diz se o JNPC deve fugir desta entidade AGORA: pillagers sempre; na patrulha pacífica, também
	 * monstros, menos o agressor que ele está enfrentando. O combate usa para não lutar com quem deve
	 * ser evitado (salvo encurralado).
	 *
	 * @param entity a entidade
	 * @return {@code true} para fugir
	 */
	public boolean shouldFlee(LivingEntity entity) {
		if (isFleeFrom(entity)) {
			return true;
		}
		return this.isPacificPatrol() && entity != this.revengeTarget && CombatTargets.isValidTarget(entity);
	}

	/**
	 * Diz se o JNPC está numa patrulha pacífica (a da tarefa ou a do "sem comida").
	 *
	 * @return {@code true} na patrulha pacífica
	 */
	private boolean isPacificPatrol() {
		PatrolBehavior patrol = this.brain.currentPatrol();
		return patrol != null && patrol.mode() == IStillHereConfig.PatrolMode.PEACEFUL;
	}

	/**
	 * Avisado quando o JNPC leva dano, ANTES do combate (JnpcBrain.onHurtBy). Um pillager que bate vira
	 * a ameaça da fuga na hora (mesmo que o JNPC não o tenha visto, ou estivesse parado sem tarefa).
	 * Na patrulha pacífica, um monstro que bate vira o agressor enfrentado; um atirador, só se o JNPC
	 * tiver arco ou besta com munição (senão, vira a ameaça da fuga).
	 *
	 * @param attacker quem causou o dano
	 */
	public void onHurtBy(LivingEntity attacker) {
		if (!attacker.isAlive()) {
			return;
		}
		if (isFleeFrom(attacker)) {
			this.threat = attacker;
			return;
		}
		if (!this.isPacificPatrol() || !CombatTargets.isValidTarget(attacker) || attacker == this.revengeTarget) {
			return;
		}
		boolean shooter = attacker instanceof RangedAttackMob;
		if (shooter && CombatEquipment.rangedSlot(this.brain.jnpc()) == CombatEquipment.NOT_FOUND) {
			this.threat = attacker; // atirador e o JNPC sem arco: foge (luta só encurralado)
			return;
		}
		if (this.revengeTarget == null) {
			this.revengeTarget = attacker;
			if (this.threat == attacker) {
				this.threat = null;
				this.fleeTicks = 0;
				this.closeTicks = 0;
			}
			IStillHere.LOGGER.info("JNPC of {} was attacked first by {} and will fight back (pacific patrol)",
					this.brain.jnpc().getPlainTextName(), attacker.getName().getString());
		}
	}

	/**
	 * Um jogador atacou e a chance de vencê-lo é baixa (PlayerThreat): fugir dele por
	 * combat.player_flee_seconds depois deste golpe (renovado a cada golpe).
	 *
	 * @param player o jogador
	 */
	public void fleeFromPlayer(Player player) {
		this.playerThreat = player;
		this.playerThreatUntil = this.brain.jnpc().level().getGameTime()
				+ IStillHereConfig.ticks(IStillHereConfig.COMBAT_PLAYER_FLEE_SECONDS);
		this.threat = player; // começa a fugir já neste tick
	}

	/**
	 * O jogador do qual o JNPC ainda deve fugir, se houver: dentro do tempo, vivo, no jogo, no mesmo
	 * mundo e a até raids.flee_distance.
	 *
	 * @return o jogador, ou {@code null}
	 */
	private @Nullable Player activePlayerThreat() {
		Player player = this.playerThreat;
		JnpcPlayer jnpc = this.brain.jnpc();
		if (player == null || jnpc.level().getGameTime() > this.playerThreatUntil || !player.isAlive() || player.isRemoved()
				|| player.isSpectator() || player.level() != jnpc.level()) {
			this.playerThreat = null;
			return null;
		}
		double range = IStillHereConfig.RAIDS_FLEE_DISTANCE.get();
		return jnpc.distanceToSqr(player) <= range * range ? player : null;
	}

	/**
	 * Diz se o JNPC está encurralado (e por isso pode se defender de pillagers).
	 *
	 * @return {@code true} se encurralado
	 */
	public boolean isCornered() {
		return this.corneredTicks > 0;
	}

	/**
	 * Diz se o JNPC está fugindo agora.
	 *
	 * @return {@code true} durante a fuga
	 */
	public boolean isFleeing() {
		return this.threat != null && !this.isCornered();
	}

	/**
	 * Diz se um ponto deve ser evitado: perto de onde um pillager foi visto, ou dentro de uma vila
	 * enquanto o JNPC tem Mau Presságio. Usado pela patrulha ao sortear pontos.
	 *
	 * @param pos o ponto
	 * @return {@code true} para não ir até lá
	 */
	public boolean isAvoided(BlockPos pos) {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (jnpc.hasEffect(MobEffects.BAD_OMEN) && jnpc.level().isVillage(pos)) {
			return true;
		}
		double radius = IStillHereConfig.RAIDS_FLEE_DISTANCE.get();
		Vec3 point = Vec3.atCenterOf(pos);
		for (AvoidZone zone : this.zones) {
			if (zone.dimension() == jnpc.level().dimension() && zone.center().distanceToSqr(point) < radius * radius) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Roda a cada tick, antes do combate.
	 *
	 * @return {@code true} se a fuga (ou a saída da vila) controlou o JNPC neste tick
	 */
	public boolean tick() {
		JnpcPlayer jnpc = this.brain.jnpc();
		long now = jnpc.level().getGameTime();
		this.zones.removeIf(zone -> zone.untilTick() <= now);
		if (this.corneredTicks > 0) {
			this.corneredTicks--;
		}
		if (this.leaveVillageIfOmened()) {
			return true;
		}
		this.forgetOldRevengeTarget();
		if (this.threat == null || jnpc.tickCount % SCAN_INTERVAL_TICKS == 0) {
			this.threat = this.findThreat();
			Player player = this.activePlayerThreat();
			if (player != null && (this.threat == null || jnpc.distanceToSqr(player) < jnpc.distanceToSqr(this.threat))) {
				this.threat = player; // jogador que o atacou (PlayerThreat)
			}
		}
		if (this.threat == null || !this.threat.isAlive() || this.threat.level() != jnpc.level()) {
			if (this.fleeTicks > 0 && (this.threat == null || this.threat.isAlive())) {
				// A fuga acabou (o perigo ficou longe ou fora de vista) e ele não morreu: esperar e observar
				// antes de voltar à tarefa (item 6). Com o perigo morto, não há o que esperar.
				this.calmTicks = IStillHereConfig.ticks(IStillHereConfig.RAIDS_AFTER_FLEE_WAIT_SECONDS);
				this.calmBudgetTicks = IStillHereConfig.ticks(IStillHereConfig.RAIDS_AFTER_FLEE_MAX_WAIT_SECONDS);
			}
			this.threat = null;
			this.fleeTicks = 0;
			this.closeTicks = 0;
			return this.waitAfterFlee();
		}
		this.calmTicks = 0;
		this.lastThreat = this.threat;
		this.lastThreatPosition = this.threat.position();
		if (isFleeFrom(this.threat)) {
			this.rememberZone(this.threat); // área a evitar: só para pillagers
		}
		if (this.isCornered()) {
			return false; // encurralado: o combate cuida (autodefesa contra o pillager)
		}
		this.flee(this.threat);
		return true;
	}

	/**
	 * A espera depois de uma fuga (PRIORIDADES item 6, nota do usuário: "aguardar e observar se o perigo
	 * não existe mais"): parado, olhando para onde o perigo estava. Um perigo que volta a aparecer é
	 * achado pela procura normal do tick e a fuga recomeça.
	 *
	 * @return {@code true} enquanto espera (a tarefa não roda)
	 */
	private boolean waitAfterFlee() {
		if (this.calmTicks <= 0) {
			return false;
		}
		this.calmTicks--;
		this.calmBudgetTicks--;
		JnpcPlayer jnpc = this.brain.jnpc();
		// O perigo ainda vivo e à vista: continua observando (renova a espera), até o teto.
		LivingEntity seen = this.lastThreat;
		double watch = IStillHereConfig.RAIDS_CHASED_FLEE_DISTANCE.get();
		if (seen != null && seen.isAlive() && !seen.isRemoved() && seen.level() == jnpc.level()
				&& jnpc.distanceToSqr(seen) <= watch * watch && jnpc.hasLineOfSight(seen) && this.calmBudgetTicks > 0) {
			this.calmTicks = Math.max(this.calmTicks, 1);
			this.lastThreatPosition = seen.position();
		}
		this.brain.navigator().stop();
		jnpc.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, this.lastThreatPosition.add(0.0, 1.0, 0.0));
		if (this.calmTicks == 0) {
			IStillHere.LOGGER.info("JNPC of {} waited after fleeing and goes back to work", jnpc.getPlainTextName());
		}
		return true;
	}

	/**
	 * Diz se o JNPC está numa beira alta (PRIORIDADES item 7): em algum dos 4 lados, o bloco vizinho na
	 * altura dos pés está livre e embaixo dele há pelo menos raids.edge_drop_blocks de queda. Um golpe ou
	 * uma flecha o derrubaria dali.
	 *
	 * @return {@code true} numa beira alta
	 */
	private boolean isAtHighEdge() {
		int drop = IStillHereConfig.RAIDS_EDGE_DROP_BLOCKS.get();
		JnpcPlayer jnpc = this.brain.jnpc();
		if (drop <= 0 || !jnpc.onGround()) {
			return false;
		}
		BlockPos feet = jnpc.blockPosition();
		for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
			BlockPos beside = feet.relative(side);
			if (!jnpc.level().getBlockState(beside).getCollisionShape(jnpc.level(), beside).isEmpty()) {
				continue; // parede ou chão do lado: não é beira
			}
			boolean fall = true;
			for (int down = 1; down <= drop; down++) {
				BlockPos below = beside.below(down);
				if (!jnpc.level().getBlockState(below).getCollisionShape(jnpc.level(), below).isEmpty()) {
					fall = false; // tem chão antes da queda alta
					break;
				}
			}
			if (fall) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Chamado no fim do tick do cérebro, depois da tarefa e antes de o JNPC andar: com Mau Presságio,
	 * não deixa o próximo passo do caminho entrar numa vila. O JNPC para na borda e espera; a
	 * tarefa tenta de novo depois (e para de novo), até o efeito acabar.
	 */
	public void guardVillageBorder() {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (!jnpc.hasEffect(MobEffects.BAD_OMEN) || jnpc.level().isVillage(jnpc.blockPosition())) {
			return; // sem o efeito, ou já dentro (saindo: leaveVillageIfOmened cuida)
		}
		BlockPos next = this.brain.navigator().nextNodePos();
		if (next != null && jnpc.level().isVillage(next)) {
			this.brain.navigator().stop();
		}
	}

	/**
	 * Com Mau Presságio e já dentro de uma vila (ex.: acabou de chegar à base, que fica numa vila),
	 * anda para o ponto mais perto fora dela.
	 *
	 * @return {@code true} se está saindo da vila
	 */
	private boolean leaveVillageIfOmened() {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (!jnpc.hasEffect(MobEffects.BAD_OMEN) || !jnpc.level().isVillage(jnpc.blockPosition())) {
			return false;
		}
		JnpcNavigator navigator = this.brain.navigator();
		if (!navigator.isMoving() || jnpc.tickCount % REPATH_INTERVAL_TICKS == 0) {
			BlockPos outside = outsideVillage(jnpc.level(), jnpc.blockPosition());
			if (outside != null) {
				navigator.moveTo(outside, 1, false);
			}
		}
		return true;
	}

	/**
	 * Procura o ponto mais perto fora de qualquer vila, em anéis em volta de uma posição.
	 *
	 * @param level a dimensão
	 * @param from  a posição de partida
	 * @return um ponto no chão fora da vila, a própria posição se ela já está fora, ou {@code null}
	 *         se nada foi achado até 64 blocos
	 */
	public static @Nullable BlockPos outsideVillage(ServerLevel level, BlockPos from) {
		if (!level.isVillage(from)) {
			return from;
		}
		for (int distance : VILLAGE_ESCAPE_DISTANCES) {
			for (int i = 0; i < VILLAGE_ESCAPE_DIRECTIONS; i++) {
				double angle = Math.PI * 2.0 * i / VILLAGE_ESCAPE_DIRECTIONS;
				int x = from.getX() + (int) Math.round(Math.cos(angle) * distance);
				int z = from.getZ() + (int) Math.round(Math.sin(angle) * distance);
				// HEIGHTMAP: o jogo guarda, para cada coluna, a altura do bloco mais alto de cada tipo.
				// MOTION_BLOCKING_NO_LEAVES dá o chão onde alguém pode ficar de pé (ignora folhas).
				BlockPos candidate = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
				if (!level.isVillage(candidate)) {
					return candidate;
				}
			}
		}
		return null;
	}

	/**
	 * A ameaça mais perto: um pillager visível a até raids.flee_distance e, na patrulha pacífica, um
	 * monstro que o JNPC deve evitar (ver isPacificThreat). Um atirador que já é a ameaça (atacou e o
	 * JNPC não tem arco) continua sendo, enquanto o tiver como alvo.
	 *
	 * @return a ameaça, ou {@code null}
	 */
	private @Nullable LivingEntity findThreat() {
		JnpcPlayer jnpc = this.brain.jnpc();
		boolean pacific = this.isPacificPatrol();
		double raidRange = IStillHereConfig.RAIDS_FLEE_DISTANCE.get();
		// Quem tem o JNPC como alvo pode estar mais longe (o zumbi persegue de ~35 blocos): olha até o
		// maior dos dois alcances.
		double range = pacific ? Math.max(raidRange, IStillHereConfig.COMBAT_SELF_DEFENSE_RANGE.get()) : raidRange;
		// Mob do qual o JNPC foge e que o está perseguindo: a fuga vai mais longe (chased_flee_distance),
		// mesmo sem vê-lo. Sem isso, o JNPC parava a fuga na borda de flee_distance, a patrulha o levava de
		// volta para a base (onde o mob estava) e ele morria (teste do ciclope, rodada 3).
		double chasedRange = Math.max(raidRange, IStillHereConfig.RAIDS_CHASED_FLEE_DISTANCE.get());
		double pacificRange = range; // a patrulha pacífica continua olhando só até o alcance antigo
		AABB area = jnpc.getBoundingBox().inflate(Math.max(range, chasedRange));
		return jnpc.level().getEntitiesOfClass(LivingEntity.class, area, entity -> entity.isAlive()
						&& ((isFleeFrom(entity) && entity instanceof Mob mob && mob.getTarget() == jnpc
								&& jnpc.distanceToSqr(entity) <= chasedRange * chasedRange)
						|| (isFleeFrom(entity) && jnpc.distanceToSqr(entity) <= raidRange * raidRange && jnpc.hasLineOfSight(entity))
						|| (pacific && jnpc.distanceToSqr(entity) <= pacificRange * pacificRange && this.isPacificThreat(entity))))
				.stream()
				.min(Comparator.comparingDouble(jnpc::distanceToSqr))
				.orElse(null);
	}

	/**
	 * Patrulha pacífica: diz se o JNPC deve fugir deste monstro. Sim se ele tem o JNPC como alvo, ou se
	 * é hostil (não um neutro calmo), está a até patrol.pacific_flee_distance e vê o JNPC. Nunca o
	 * agressor que o JNPC está enfrentando.
	 *
	 * @param entity a entidade
	 * @return {@code true} para fugir
	 */
	private boolean isPacificThreat(LivingEntity entity) {
		if (entity == this.revengeTarget || !CombatTargets.isValidTarget(entity) || isFleeFrom(entity)) {
			return false;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		if (entity instanceof Mob mob && mob.getTarget() == jnpc) {
			return true; // o JNPC é o "foco" deste mob
		}
		double range = IStillHereConfig.PATROL_PACIFIC_FLEE_DISTANCE.get();
		return CombatTargets.isInvader(entity, jnpc) && jnpc.distanceToSqr(entity) <= range * range && entity.hasLineOfSight(jnpc);
	}

	/**
	 * Esquece o agressor (patrulha pacífica) que morreu, sumiu, foi para outra dimensão ou ficou longe,
	 * ou quando a patrulha pacífica acabou. Depois disso, ele volta a ser evitado como os outros.
	 */
	private void forgetOldRevengeTarget() {
		LivingEntity enemy = this.revengeTarget;
		if (enemy == null) {
			return;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		double range = IStillHereConfig.COMBAT_SELF_DEFENSE_RANGE.get();
		if (!enemy.isAlive() || enemy.isRemoved() || enemy.level() != jnpc.level() || !this.isPacificPatrol()
				|| jnpc.distanceToSqr(enemy) > range * range) {
			this.revengeTarget = null;
		}
	}

	/**
	 * Anota (ou renova) a área a evitar em volta do pillager, por raids.avoid_time minutos.
	 *
	 * @param raider o pillager visto
	 */
	private void rememberZone(LivingEntity raider) {
		JnpcPlayer jnpc = this.brain.jnpc();
		long until = jnpc.level().getGameTime() + IStillHereConfig.RAIDS_AVOID_TIME.get() * TICKS_PER_MINUTE;
		double radius = IStillHereConfig.RAIDS_FLEE_DISTANCE.get();
		// Uma área existente perto do pillager é renovada (e acompanha o pillager), em vez de criar outra.
		this.zones.removeIf(zone -> zone.dimension() == jnpc.level().dimension()
				&& zone.center().distanceToSqr(raider.position()) < radius * radius);
		this.zones.add(new AvoidZone(jnpc.level().dimension(), raider.position(), until));
	}

	/**
	 * Foge: em direção ao alvo seguido (ou à base), desde que isso não aproxime do pillager; senão,
	 * para longe dele. Pillager perto por tempo demais, mesmo fugindo = encurralado.
	 *
	 * @param raider o pillager
	 */
	private void flee(LivingEntity raider) {
		JnpcPlayer jnpc = this.brain.jnpc();
		JnpcNavigator navigator = this.brain.navigator();
		this.fleeTicks++;
		if (this.fleeTicks == 1) {
			this.brain.combat().clear(); // larga a luta atual: fugir vem antes
			IStillHere.LOGGER.info("JNPC of {} is fleeing from {}", jnpc.getPlainTextName(), raider.getName().getString());
		}
		// Creeper: nunca "encurralado". Parar para se defender ao lado de um creeper é o pior que há (a
		// explosão mata): o JNPC continua se afastando (visto no teste da patrulha pacífica).
		boolean close = jnpc.distanceTo(raider) < IStillHereConfig.RAIDS_CORNERED_DISTANCE.get() && !CombatTargets.isCreeper(raider);
		this.closeTicks = close ? this.closeTicks + 1 : 0;
		// Beira alta (PRIORIDADES item 7, nota do usuário): fugindo numa beira, o JNPC se considera
		// encurralado e se defende ali. Creeper fica de fora (perto dele, parar é o pior).
		boolean edge = !CombatTargets.isCreeper(raider) && this.isAtHighEdge();
		if (edge && this.closeTicks <= IStillHereConfig.ticks(IStillHereConfig.RAIDS_CORNERED_AFTER_SECONDS)) {
			IStillHere.LOGGER.info("JNPC of {} is at a high edge while fleeing from {}", jnpc.getPlainTextName(), raider.getName().getString());
		}
		if (edge || this.closeTicks > IStillHereConfig.ticks(IStillHereConfig.RAIDS_CORNERED_AFTER_SECONDS)) {
			this.closeTicks = 0;
			this.corneredTicks = IStillHereConfig.ticks(IStillHereConfig.RAIDS_CORNERED_SECONDS);
			navigator.stop();
			IStillHere.LOGGER.info("JNPC of {} is cornered by {} and will defend itself", jnpc.getPlainTextName(), raider.getName().getString());
			// Entrega o pillager ao combate como autodefesa (vale enquanto durar o encurralamento). Um
			// jogador entra pela luta própria de jogadores (CombatTargets nunca aceita jogadores).
			if (raider instanceof Player player) {
				this.brain.combat().defendAgainstPlayer(player);
			} else {
				this.brain.combat().onHurtBy(raider);
			}
			return;
		}
		if (navigator.isMoving() && this.fleeTicks % REPATH_INTERVAL_TICKS != 0 && !navigator.wasStuck()) {
			return;
		}
		if (navigator.moveTo(BlockPos.containing(this.safeDestination(raider)), 2, true) && raider.is(SPRINT_JUMP_FROM)) {
			navigator.enableSprintJump();
		}
	}

	/**
	 * Escolhe para onde fugir.
	 *
	 * @param raider o pillager
	 * @return o ponto de destino
	 */
	private Vec3 safeDestination(LivingEntity raider) {
		JnpcPlayer jnpc = this.brain.jnpc();
		Vec3 preferred = null;
		ServerPlayer followed = this.brain.behavior() instanceof FollowBehavior follow ? follow.target(this.brain) : null;
		if (followed != null && followed.level() == jnpc.level()) {
			preferred = followed.position();
		} else if (this.brain.home().level() == jnpc.level()) {
			preferred = this.brain.home().position();
		}
		double ourDistance = jnpc.distanceToSqr(raider);
		// Só vai ao destino preferido se ele fica mais longe do pillager do que o JNPC está agora e se
		// ainda não chegou lá; senão, se afasta em linha reta.
		if (preferred != null && preferred.distanceToSqr(raider.position()) > ourDistance
				&& preferred.distanceToSqr(jnpc.position()) > DESTINATION_REACHED * DESTINATION_REACHED) {
			return preferred;
		}
		Vec3 away = new Vec3(jnpc.getX() - raider.getX(), 0.0, jnpc.getZ() - raider.getZ());
		away = away.lengthSqr() < 1.0E-6 ? new Vec3(1.0, 0.0, 0.0) : away.normalize();
		return jnpc.position().add(away.scale(IStillHereConfig.RAIDS_FLEE_STEP.get()));
	}

	/**
	 * Texto para o /istillhere list.
	 *
	 * @return ex.: "fugindo de Pillager" (ou de um monstro, na patrulha pacífica), ou {@code null}
	 */
	public @Nullable String describe() {
		if (this.threat != null && !this.isCornered()) {
			return "fugindo de " + this.threat.getName().getString();
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		if (jnpc.hasEffect(MobEffects.BAD_OMEN) && jnpc.level().isVillage(jnpc.blockPosition())) {
			return "saindo da vila (Mau Presságio)";
		}
		return null;
	}
}
