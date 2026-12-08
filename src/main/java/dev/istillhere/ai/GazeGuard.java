/*
 * GazeGuard.java: para onde o JNPC NÃO deve olhar (Fase 5, pedidos do usuário em 2026-12-08).
 *
 * Alguns mobs reagem ao olhar de um jogador:
 *  - o homem do Fim fica bravo com quem olha direto para a cabeça dele;
 *  - a górgona (Ice and Fire) transforma em pedra quem olha para o rosto dela.
 * O JNPC é um jogador falso, então esses mobs o tratam igual. Este arquivo corrige o olhar dele no fim
 * de cada tick, depois que o comportamento, o combate e o navegador já escolheram para onde ele olha:
 *  - homem do Fim, só quando a chance de vencê-lo é baixa (combat.enderman_min_win_chance): o JNPC
 *    olha para os pés dele. Com chance boa, nada muda. O mob continua podendo ficar bravo por outros
 *    motivos (um golpe, por exemplo): aqui o JNPC só EVITA provocá-lo;
 *  - mobs da tag jnpc_avoid_gaze (padrão: a górgona): o JNPC olha para o chão bem na frente dos
 *    próprios pés, sempre.
 *
 * Por que no fim do tick: o jogo confere o olhar quando o mob roda a IA dele, e o que vale é a
 * direção em que o JNPC terminou o tick dele. Corrigir antes (no começo do tick) não adiantaria: o
 * navegador e o combate mudam o olhar de novo.
 *
 * CONEXÕES: chamado pelo JnpcPlayer.tick (depois do navegador); usa FarCombat.winChance para a chance
 * contra o homem do Fim e é usado também pelo CombatEvents (o evento de raiva do homem do Fim).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.FarCombat;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.phys.Vec3;

/**
 * Corrige o olhar do JNPC perto de mobs que reagem a ele. Só métodos estáticos.
 */
public final class GazeGuard {

	/**
	 * Tag de mobs para os quais o JNPC nunca olha (data/i_still_here/tags/entity_type/jnpc_avoid_gaze.json;
	 * padrão: a górgona do Ice and Fire, opcional).
	 */
	public static final TagKey<EntityType<?>> AVOID_GAZE = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_avoid_gaze"));

	/**
	 * Até que distância (blocos) procurar mobs da tag jnpc_avoid_gaze. A górgona do Ice and Fire só
	 * transforma em pedra o alvo dela; 24 blocos cobrem a distância em que ela persegue alguém.
	 */
	private static final double AVOID_GAZE_RANGE = 24.0;

	/**
	 * Até que distância (blocos) procurar homens do Fim. 64 é o alcance em que o próprio jogo confere se
	 * alguém o encara (EndermanLookForPlayerGoal usa a distância de perseguição dele, 64).
	 */
	private static final double ENDERMAN_RANGE = 64.0;

	/**
	 * Limite do "está olhando" para a górgona: o cosseno do ângulo entre o olhar do JNPC e a direção do
	 * rosto dela. 0,4 = uns 66 graus. A górgona do Ice and Fire usa um cone que fica mais largo de perto
	 * (a 1 bloco, cerca de 56 graus); 66 graus dá folga em qualquer distância.
	 */
	private static final double GORGON_SAFE_DOT = 0.4;

	/**
	 * Folga do "está olhando" para o homem do Fim. O jogo usa {@code 1 - 0,025 / distância}; o JNPC
	 * corrige já a partir de {@code 1 - 0,1 / distância} (um cone 4 vezes mais largo), para não chegar
	 * no limite exato.
	 */
	private static final double ENDERMAN_TOLERANCE = 0.1;

	/**
	 * A que distância à frente dos próprios pés (blocos) o JNPC olha para não ver a górgona. Meio bloco
	 * deixa o olhar bem para baixo (uns 70 graus), longe do rosto dela.
	 */
	private static final double GROUND_LOOK_DISTANCE = 0.5;

	/**
	 * Por quanto tempo (ticks) a chance contra o homem do Fim fica guardada antes de ser refeita. A conta
	 * cria uma cópia do mob; 100 ticks (5 s) poupam o servidor e ainda acompanham a vida do JNPC.
	 */
	private static final int WIN_CHANCE_CACHE_TICKS = 100;

	/** A última chance contra o homem do Fim de cada JNPC (UUID): {tick do jogo, chance}. */
	private static final Map<UUID, double[]> WIN_CHANCE_CACHE = new HashMap<>();

	/** Classe só de métodos estáticos: ninguém cria um objeto dela. */
	private GazeGuard() {
	}

	/**
	 * Corrige o olhar do JNPC, se ele estiver olhando para um mob que reage ao olhar. Chamado no fim de
	 * cada tick do JNPC.
	 *
	 * @param jnpc o JNPC
	 */
	public static void tick(JnpcPlayer jnpc) {
		Vec3 eyes = jnpc.getEyePosition();
		Vec3 view = jnpc.getViewVector(1.0F).normalize();
		// Górgona (e outros da tag): sempre.
		List<LivingEntity> gazers = jnpc.level().getEntitiesOfClass(LivingEntity.class, jnpc.getBoundingBox().inflate(AVOID_GAZE_RANGE),
				entity -> entity.isAlive() && entity.is(AVOID_GAZE));
		for (LivingEntity gazer : gazers) {
			if (dot(view, eyes, gazer.getEyePosition()) > GORGON_SAFE_DOT) {
				lookAtGroundToward(jnpc, gazer);
				return; // um olhar só por tick; o chão na frente serve para todos
			}
		}
		// Homem do Fim: só com pouca chance de vencê-lo.
		double minimum = IStillHereConfig.COMBAT_ENDERMAN_MIN_WIN_CHANCE.get();
		if (minimum <= 0.0) {
			return;
		}
		List<EnderMan> endermen = jnpc.level().getEntitiesOfClass(EnderMan.class, jnpc.getBoundingBox().inflate(ENDERMAN_RANGE),
				EnderMan::isAlive);
		for (EnderMan enderman : endermen) {
			double distance = eyes.distanceTo(enderman.getEyePosition());
			if (distance <= 0.0 || dot(view, eyes, enderman.getEyePosition()) <= 1.0 - ENDERMAN_TOLERANCE / distance) {
				continue; // não está olhando para a cabeça dele
			}
			if (endermanWinChance(jnpc, enderman) < minimum) {
				lookAtFeet(jnpc, enderman);
				return;
			}
		}
	}

	/**
	 * A chance de o JNPC vencer o homem do Fim, guardada por {@link #WIN_CHANCE_CACHE_TICKS}. Escreve no
	 * log quando refaz a conta.
	 *
	 * @param jnpc     o JNPC
	 * @param enderman o homem do Fim
	 * @return a chance, de 0 a 1
	 */
	public static double endermanWinChance(JnpcPlayer jnpc, EnderMan enderman) {
		long now = jnpc.level().getGameTime();
		double[] cached = WIN_CHANCE_CACHE.get(jnpc.getUUID());
		if (cached == null || now - (long) cached[0] > WIN_CHANCE_CACHE_TICKS) {
			double chance = FarCombat.winChance(jnpc, BuiltInRegistries.ENTITY_TYPE.getKey(enderman.getType()));
			cached = new double[] {now, chance};
			WIN_CHANCE_CACHE.put(jnpc.getUUID(), cached);
			IStillHere.LOGGER.info("JNPC of {} has a {}% chance against an enderman", jnpc.getPlainTextName(), Math.round(chance * 100.0));
		}
		return cached[1];
	}

	/**
	 * Faz o JNPC olhar para os pés de um mob. {@code position()} de uma entidade é o ponto no chão,
	 * entre os pés.
	 *
	 * @param jnpc o JNPC
	 * @param mob  o mob
	 */
	public static void lookAtFeet(JnpcPlayer jnpc, LivingEntity mob) {
		jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, mob.position());
	}

	/**
	 * Faz o JNPC olhar para o chão logo à frente dos próprios pés, virado para o mob (assim ele ainda
	 * "sabe" onde o mob está, mas não vê o rosto dele).
	 *
	 * @param jnpc o JNPC
	 * @param mob  o mob
	 */
	private static void lookAtGroundToward(JnpcPlayer jnpc, LivingEntity mob) {
		Vec3 toward = new Vec3(mob.getX() - jnpc.getX(), 0.0, mob.getZ() - jnpc.getZ());
		toward = toward.lengthSqr() < 1.0E-6 ? new Vec3(1.0, 0.0, 0.0) : toward.normalize();
		jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, jnpc.position().add(toward.scale(GROUND_LOOK_DISTANCE)));
	}

	/**
	 * O cosseno do ângulo entre o olhar e a direção até um ponto: 1 = olhando bem para ele, 0 = de lado,
	 * negativo = de costas. (Produto escalar de dois vetores de tamanho 1.)
	 *
	 * @param view   a direção do olhar (tamanho 1)
	 * @param eyes   a posição dos olhos
	 * @param target o ponto
	 * @return o cosseno
	 */
	private static double dot(Vec3 view, Vec3 eyes, Vec3 target) {
		Vec3 to = target.subtract(eyes);
		return to.lengthSqr() < 1.0E-6 ? 1.0 : view.dot(to.normalize());
	}
}
