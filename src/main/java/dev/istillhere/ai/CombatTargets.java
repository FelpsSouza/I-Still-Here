/*
 * CombatTargets.java: decide quem o JNPC pode atacar.
 *
 * Regra (DESIGN.md, "Seguir: defesa do alvo", linha "Alvos válidos"): só mobs hostis. Nunca animais,
 * aldeões, pets de qualquer jogador, golems nem jogadores.
 *
 * ORIENTADO A DADOS: "hostil" é qualquer entidade que implemente a interface Enemy do jogo (a mesma
 * que o jogo usa, por exemplo, para a dificuldade Pacífico remover monstros). Mobs de outros mods
 * que se declaram inimigos entram sozinhos.
 *
 * CONEXÕES: usado por JnpcCombat; usa RaiderAvoidance.isFleeFrom.
 */
package dev.istillhere.ai;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Regras de alvo do combate. Só métodos estáticos.
 */
public final class CombatTargets {

	/** Classe só de métodos estáticos: ninguém cria um objeto dela. */
	private CombatTargets() {
	}

	/**
	 * Diz se o JNPC pode atacar esta entidade (para se defender ou defender o alvo seguido).
	 *
	 * <p>As exclusões vêm antes do teste de "hostil" porque alguns mobs são as duas coisas (um mob de
	 * outro mod pode ser hostil E domesticado).
	 * Pillagers e capitães PASSAM neste teste (podem ser atacados quando o JNPC está encurralado);
	 * para a iniciativa (defender o alvo, ajudar, invasores), use {@link #isInitiativeTarget}.
	 *
	 * @param entity a entidade
	 * @return {@code true} se é um alvo permitido
	 */
	public static boolean isValidTarget(@Nullable LivingEntity entity) {
		if (entity == null || !entity.isAlive() || entity.isRemoved()) {
			return false;
		}
		if (entity instanceof Player || entity instanceof AbstractGolem || entity instanceof Npc) {
			return false; // jogadores, golems (de ferro, de neve...) e aldeões nunca
		}
		// OwnableEntity: entidade que pode ter jogador (lobo, gato, papagaio...). Com jogador = pet de alguém.
		if (entity instanceof OwnableEntity ownable && ownable.getOwnerReference() != null) {
			return false;
		}
		return entity instanceof Enemy;
	}

	/**
	 * Diz se o JNPC pode revidar um mob que o está atacando (autodefesa; pedido do usuário em
	 * 2026-12-08). Além dos alvos de {@link #isValidTarget}, aceita qualquer mob que tem o JNPC como
	 * alvo: neutros bravos (lobo, urso polar, abelha, lhama, piglin zumbi, homem do Fim) e até o golem
	 * de ferro. Antes, só monstros "hostis" ({@code Enemy}) eram revidados, e o JNPC apanhava desses mobs
	 * sem reagir (um golem de ferro o matou no teste).
	 *
	 * <p>Continuam de fora: jogadores, aldeões e pets com jogador (eles só atacam se o JNPC mexeu com o
	 * jogador deles; revidar seria matar o pet de alguém).
	 *
	 * @param entity o mob que atacou
	 * @param jnpc   o JNPC atacado
	 * @return {@code true} se o JNPC pode revidar
	 */
	public static boolean isSelfDefenseTarget(@Nullable LivingEntity entity, LivingEntity jnpc) {
		if (isValidTarget(entity)) {
			return true;
		}
		if (entity == null || !entity.isAlive() || entity.isRemoved() || entity instanceof Player || entity instanceof Npc) {
			return false;
		}
		if (entity instanceof OwnableEntity ownable && ownable.getOwnerReference() != null) {
			return false;
		}
		// getTarget: o alvo que a IA do mob escolheu. Bravo com o JNPC = está atrás dele.
		return entity instanceof Mob mob && mob.getTarget() == jnpc;
	}

	/**
	 * Diz se o JNPC pode atacar a entidade por iniciativa (defender o alvo seguido, ajudar no ataque,
	 * invasores da patrulha). Pillagers e capitães ficam de fora: deles o JNPC foge
	 * (RaiderAvoidance), e só os ataca encurralado.
	 *
	 * @param entity a entidade
	 * @return {@code true} se pode ser atacada por iniciativa
	 */
	public static boolean isInitiativeTarget(@Nullable LivingEntity entity) {
		return isValidTarget(entity) && !RaiderAvoidance.isFleeFrom(entity);
	}

	/**
	 * Diz se a entidade é um "invasor" que a patrulha ativa ataca por iniciativa própria.
	 *
	 * <p>Além das regras de {@link #isValidTarget}, deixa de fora os mobs neutros que não estão bravos
	 * (homem do Fim, piglin zumbi...). Atacá-los por iniciativa criaria a briga em vez de evitá-la; o
	 * piglin zumbi ainda chama o bando inteiro.
	 *
	 * <p>Piglin com o JNPC vestindo ouro (teste dos piglins, 2026-12-08): no jogo, uma peça de armadura
	 * que "acalma" piglins (ouro; {@code PiglinAi.isWearingSafeArmor}, que no NeoForge também aceita
	 * itens de mods) deixa o piglin neutro. Então o JNPC não o ataca por iniciativa, a não ser que o
	 * piglin já esteja atrás dele. O piglin bruto não é um {@code Piglin} (ignora o ouro) e continua alvo.
	 *
	 * @param entity a entidade
	 * @param jnpc   o JNPC
	 * @return {@code true} se a patrulha ativa deve atacá-la
	 */
	public static boolean isInvader(LivingEntity entity, LivingEntity jnpc) {
		if (!isInitiativeTarget(entity)) {
			return false;
		}
		if (entity instanceof Piglin piglin && PiglinAi.isWearingSafeArmor(jnpc) && piglin.getTarget() != jnpc) {
			return false; // ouro vestido: piglin neutro, não provocar
		}
		return !(entity instanceof NeutralMob neutral) || neutral.isAngry();
	}

	/**
	 * Diz se é um creeper (inclui creepers de outros mods que estendem a classe do jogo). Creepers
	 * nunca são atacados corpo a corpo: a explosão machucaria o JNPC e o alvo seguido.
	 *
	 * @param entity a entidade
	 * @return {@code true} para creepers
	 */
	public static boolean isCreeper(LivingEntity entity) {
		return entity instanceof Creeper;
	}
}
