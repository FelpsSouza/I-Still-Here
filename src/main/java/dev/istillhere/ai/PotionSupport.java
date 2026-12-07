/*
 * PotionSupport.java: o JNPC que segue alguém joga poções de arremesso benéficas no jogador seguido.
 *
 * Regras (DESIGN.md, "Seguir: apoio com poções"), por ordem de prioridade:
 *  1. cura: alvo com menos de potions.heal_below % de vida -> cura instantânea ou regeneração;
 *  2. fogo: alvo pegando fogo ou na lava -> resistência ao fogo;
 *  3. ar: alvo embaixo d'água ficando sem ar -> respiração aquática;
 *  4. buffs: no começo de um combate -> força, velocidade, resistência (cada um uma vez por combate).
 * Nunca repete um efeito que o alvo já tem. Só poções de arremesso (respingo) do inventário do
 * JNPC, com TODOS os efeitos da categoria benéfica; nunca nocivas. O host bloqueia poções pela tag
 * i_still_here:jnpc_blocked (data/i_still_here/tags/potion/jnpc_blocked.json, vazia por padrão).
 *
 * SEGURANÇA: só joga com o alvo ao alcance e à vista, e nunca com um mob hostil no raio do respingo
 * (a cura machuca mortos-vivos; um buff fortaleceria o monstro). Espera potions.cooldown segundos
 * entre arremessos. Cada arremesso gasta 1 poção do inventário (o próprio jogo tira a poção).
 *
 * MIRA: a poção sai 20 graus acima do olhar, devagar, e cai com a gravidade. Em vez de uma fórmula,
 * o mod SIMULA o voo para vários ângulos (copiando as contas do jogo) e escolhe o que passa mais
 * perto do alvo. Simples de entender e funciona em subida, descida ou terreno plano.
 *
 * TODO(fase2+): poções persistentes (nuvem no chão) ficam para depois (DESIGN.md).
 *
 * CONEXÕES: criado pelo JnpcBrain; roda antes do combate; usa CombatEquipment.equip e o
 * JnpcCombat (para saber quando começa um combate).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SplashPotionItem;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Apoio com poções para o jogador seguido.
 */
public class PotionSupport {

	/**
	 * TAG: uma lista com nome, definida por arquivos de dados (datapack), que agrupa coisas do jogo.
	 * Esta agrupa POÇÕES (o tipo de poção, não o item) que o JNPC nunca deve jogar.
	 */
	public static final TagKey<Potion> BLOCKED_POTIONS = TagKey.create(Registries.POTION,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_blocked"));

	/** Buffs de combate, na ordem em que são jogados. */
	private static final List<Holder<MobEffect>> COMBAT_BUFFS = List.of(MobEffects.STRENGTH, MobEffects.SPEED, MobEffects.RESISTANCE);

	/** Distância máxima (blocos) entre o JNPC e o alvo para jogar uma poção. */
	private static final double THROW_MAX_DISTANCE = 6.0;

	/**
	 * Raio (blocos) do respingo, conferido nos fontes (AbstractThrownPotion.SPLASH_RANGE = 4). Usado
	 * para ver se há mob hostil perto o bastante para também receber o efeito.
	 */
	private static final double SPLASH_RANGE = 4.0;

	/** Alvo "ficando sem ar": menos que esta fração do ar máximo (1/2). */
	private static final double LOW_AIR_FRACTION = 0.5;

	/** Valores do arremesso, iguais aos de ThrowablePotionItem.use na 26.1.2. */
	private static final float THROW_PITCH_OFFSET = -20.0F;
	/** Velocidade inicial da poção (blocos por tick). */
	private static final double THROW_POWER = 0.5;
	/** Gravidade da poção (AbstractThrownPotion.getDefaultGravity). */
	private static final double POTION_GRAVITY = 0.05;
	/** Resistência do ar: a cada tick a velocidade é multiplicada por isto (ThrowableProjectile). */
	private static final double POTION_INERTIA = 0.99;
	/** A poção nasce 0,1 bloco abaixo dos olhos de quem joga (ThrowableItemProjectile). */
	private static final double THROW_HEIGHT_BELOW_EYES = 0.1;

	/** Ângulos testados na mira: de -60 (para cima) a 89 graus (para baixo), de meio em meio grau. */
	private static final float AIM_MIN_PITCH = -60.0F;
	/** Ângulo máximo testado (para baixo). */
	private static final float AIM_MAX_PITCH = 89.0F;
	/** Passo entre os ângulos testados. */
	private static final float AIM_PITCH_STEP = 0.5F;
	/** Quantos ticks de voo simular por ângulo (3 s, bem mais que um arremesso de 6 blocos). */
	private static final int AIM_MAX_FLIGHT_TICKS = 60;
	/** A mira só vale se a poção passar a até isto (blocos) do centro do alvo. */
	private static final double AIM_MAX_MISS = 1.0;

	/** O cérebro jogador deste apoio. */
	private final JnpcBrain brain;

	/** Ticks que faltam para o próximo arremesso. */
	private int cooldownTicks;

	/** O número do combate (JnpcCombat.fightNumber) em que os buffs abaixo foram jogados. */
	private int buffedFight = -1;

	/** Buffs já jogados no combate atual (cada um só uma vez por combate). */
	private final Set<Holder<MobEffect>> buffsThrown = new HashSet<>();

	/**
	 * Cria o apoio com poções.
	 *
	 * @param brain o cérebro
	 */
	public PotionSupport(JnpcBrain brain) {
		this.brain = brain;
	}

	/**
	 * Roda a cada tick, antes do combate. Só faz algo enquanto o JNPC segue alguém.
	 *
	 * @return {@code true} se jogou uma poção neste tick (o resto do tick do cérebro é pulado)
	 */
	public boolean tick() {
		if (this.cooldownTicks > 0) {
			this.cooldownTicks--;
			return false;
		}
		if (!(this.brain.behavior() instanceof FollowBehavior follow)) {
			return false;
		}
		ServerPlayer target = follow.target(this.brain);
		JnpcPlayer jnpc = this.brain.jnpc();
		if (target == null || target.level() != jnpc.level()
				|| jnpc.distanceToSqr(target) > THROW_MAX_DISTANCE * THROW_MAX_DISTANCE || !jnpc.hasLineOfSight(target)) {
			return false;
		}
		Holder<MobEffect> wanted = this.chooseEffect(target);
		if (wanted == null) {
			return false;
		}
		int slot = findPotion(jnpc, wanted);
		if (slot == CombatEquipment.NOT_FOUND || hostileNear(target)) {
			return false;
		}
		Float pitch = aimPitch(jnpc, target);
		if (pitch == null) {
			return false; // sem ângulo que acerte (teto baixo, alvo atrás de quina...): tenta depois
		}
		this.throwPotion(jnpc, slot, target, pitch);
		if (COMBAT_BUFFS.contains(wanted)) {
			this.buffsThrown.add(wanted);
		}
		this.cooldownTicks = IStillHereConfig.POTIONS_COOLDOWN.get() * 20;
		IStillHere.LOGGER.debug("JNPC of {} threw a {} potion at {}", jnpc.getPlainTextName(), wanted.getRegisteredName(), target.getPlainTextName());
		return true;
	}

	/**
	 * Escolhe o efeito de que o alvo precisa agora, pela ordem de prioridade. Só devolve efeitos
	 * para os quais há poção no inventário: sem poção de cura, por exemplo, ainda pode jogar fogo.
	 *
	 * @param target o jogador seguido
	 * @return o efeito, ou {@code null} se o alvo não precisa de nada (ou não há poção)
	 */
	private @Nullable Holder<MobEffect> chooseEffect(ServerPlayer target) {
		JnpcPlayer jnpc = this.brain.jnpc();
		if (target.getHealth() * 100.0F < target.getMaxHealth() * IStillHereConfig.POTIONS_HEAL_BELOW.get()) {
			if (findPotion(jnpc, MobEffects.INSTANT_HEALTH) != CombatEquipment.NOT_FOUND) {
				return MobEffects.INSTANT_HEALTH;
			}
			if (!target.hasEffect(MobEffects.REGENERATION) && findPotion(jnpc, MobEffects.REGENERATION) != CombatEquipment.NOT_FOUND) {
				return MobEffects.REGENERATION;
			}
		}
		if ((target.isOnFire() || target.isInLava()) && this.needs(target, MobEffects.FIRE_RESISTANCE)) {
			return MobEffects.FIRE_RESISTANCE;
		}
		if (target.isUnderWater() && target.getAirSupply() < target.getMaxAirSupply() * LOW_AIR_FRACTION
				&& this.needs(target, MobEffects.WATER_BREATHING)) {
			return MobEffects.WATER_BREATHING;
		}
		JnpcCombat combat = this.brain.combat();
		if (combat.isActive()) {
			if (this.buffedFight != combat.fightNumber()) {
				this.buffedFight = combat.fightNumber(); // combate novo: os buffs podem ser jogados de novo
				this.buffsThrown.clear();
			}
			for (Holder<MobEffect> buff : COMBAT_BUFFS) {
				if (!this.buffsThrown.contains(buff) && this.needs(target, buff)) {
					return buff;
				}
			}
		}
		return null;
	}

	/**
	 * Diz se vale jogar um efeito: o alvo ainda não o tem e há poção para ele.
	 *
	 * @param target o alvo
	 * @param effect o efeito
	 * @return {@code true} se vale jogar
	 */
	private boolean needs(ServerPlayer target, Holder<MobEffect> effect) {
		return !target.hasEffect(effect) && findPotion(this.brain.jnpc(), effect) != CombatEquipment.NOT_FOUND;
	}

	/**
	 * Procura no inventário uma poção de arremesso permitida que tenha o efeito.
	 *
	 * <p>Permitida = item de poção de arremesso (SplashPotionItem ou de outro mod que a estenda), com
	 * pelo menos um efeito, TODOS benéficos, e fora da tag de bloqueio.
	 *
	 * @param jnpc   o JNPC
	 * @param effect o efeito procurado
	 * @return a posição no inventário, ou {@link CombatEquipment#NOT_FOUND}
	 */
	private static int findPotion(JnpcPlayer jnpc, Holder<MobEffect> effect) {
		Inventory inventory = jnpc.getInventory();
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!(stack.getItem() instanceof SplashPotionItem)) {
				continue;
			}
			// POTION_CONTENTS: o componente de dados que diz qual poção é e quais efeitos ela tem.
			PotionContents contents = stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
			if (contents.potion().isPresent() && contents.potion().get().is(BLOCKED_POTIONS)) {
				continue;
			}
			boolean hasEffect = false;
			boolean allBeneficial = true;
			for (MobEffectInstance instance : contents.getAllEffects()) {
				if (instance.getEffect().value().getCategory() != MobEffectCategory.BENEFICIAL) {
					allBeneficial = false;
				}
				if (instance.getEffect().equals(effect)) {
					hasEffect = true;
				}
			}
			if (hasEffect && allBeneficial) {
				return slot;
			}
		}
		return CombatEquipment.NOT_FOUND;
	}

	/**
	 * Diz se há um mob hostil no alcance do respingo em volta do alvo (ele também receberia o efeito).
	 *
	 * @param target o alvo
	 * @return {@code true} se não é seguro jogar
	 */
	private static boolean hostileNear(LivingEntity target) {
		return !target.level().getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(SPLASH_RANGE, SPLASH_RANGE / 2.0, SPLASH_RANGE),
				entity -> entity instanceof Enemy && entity.isAlive()).isEmpty();
	}

	/**
	 * Acha o ângulo vertical (pitch) que faz a poção passar mais perto do centro do alvo, simulando o
	 * voo como o jogo faz: a cada tick, gravidade, depois resistência do ar, depois anda.
	 *
	 * @param jnpc   quem joga
	 * @param target o alvo
	 * @return o pitch (graus; positivo = para baixo), ou {@code null} se nenhum ângulo acerta
	 */
	private static @Nullable Float aimPitch(JnpcPlayer jnpc, LivingEntity target) {
		Vec3 start = new Vec3(jnpc.getX(), jnpc.getEyeY() - THROW_HEIGHT_BELOW_EYES, jnpc.getZ());
		Vec3 goal = target.getBoundingBox().getCenter();
		double dx = goal.x - start.x;
		double dz = goal.z - start.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		Float bestPitch = null;
		double bestMiss = AIM_MAX_MISS;
		for (float pitch = AIM_MIN_PITCH; pitch <= AIM_MAX_PITCH; pitch += AIM_PITCH_STEP) {
			// Mesmas contas de Projectile.shootFromRotation: a parte horizontal usa o pitch, a vertical
			// usa pitch + deslocamento (-20); depois o vetor é normalizado e vezes a força.
			double horizontalPart = Mth.cos(pitch * Mth.DEG_TO_RAD);
			double verticalPart = -Mth.sin((pitch + THROW_PITCH_OFFSET) * Mth.DEG_TO_RAD);
			double length = Math.sqrt(horizontalPart * horizontalPart + verticalPart * verticalPart);
			double vh = horizontalPart / length * THROW_POWER; // velocidade horizontal, na direção do alvo
			double vy = verticalPart / length * THROW_POWER;
			double h = 0.0;
			double y = start.y;
			for (int tick = 0; tick < AIM_MAX_FLIGHT_TICKS; tick++) {
				vy -= POTION_GRAVITY;
				vh *= POTION_INERTIA;
				vy *= POTION_INERTIA;
				h += vh;
				y += vy;
				double miss = Math.sqrt((h - horizontal) * (h - horizontal) + (y - goal.y) * (y - goal.y));
				if (miss < bestMiss) {
					bestMiss = miss;
					bestPitch = pitch;
				}
				if (h > horizontal + 1.0 || y < goal.y - 2.0) {
					break; // já passou do alvo
				}
			}
		}
		return bestPitch;
	}

	/**
	 * Joga a poção: coloca na mão, vira para o alvo com o pitch calculado e "clica com o direito",
	 * pelo mesmo caminho de um jogador real (o jogo cria a poção voando e tira 1 do inventário).
	 *
	 * @param jnpc   quem joga
	 * @param slot   a posição da poção no inventário
	 * @param target o alvo
	 * @param pitch  o ângulo vertical
	 */
	private void throwPotion(JnpcPlayer jnpc, int slot, LivingEntity target, float pitch) {
		JnpcCombat combat = this.brain.combat();
		combat.releaseHands(); // escudo ou arco em uso atrapalhariam o "clique"
		CombatEquipment.equip(jnpc, slot);
		this.brain.navigator().stop();
		// yaw: direção horizontal (graus). Mesma conta de Entity.lookAt.
		float yaw = (float) (Mth.atan2(target.getZ() - jnpc.getZ(), target.getX() - jnpc.getX()) * Mth.RAD_TO_DEG) - 90.0F;
		jnpc.setYRot(yaw);
		jnpc.setYHeadRot(yaw);
		jnpc.setXRot(pitch);
		jnpc.gameMode.useItem(jnpc, jnpc.level(), jnpc.getMainHandItem(), InteractionHand.MAIN_HAND);
	}
}
