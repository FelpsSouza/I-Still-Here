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
 * CONEXÕES: usado por JnpcCombat (e, nas próximas etapas, pelas poções e pelos pillagers).
 */
package dev.istillhere.ai;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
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

	private CombatTargets() {
	}

	/**
	 * Diz se o JNPC pode atacar esta entidade (para se defender ou defender o alvo seguido).
	 *
	 * <p>As exclusões vêm antes do teste de "hostil" porque alguns mobs são as duas coisas (um mob de
	 * outro mod pode ser hostil E domesticado).
	 * TODO(fase2): na etapa dos pillagers, excluir os da tag i_still_here:jnpc_flee_from (fuga em vez
	 * de ataque, salvo se encurralado) e os capitães (só em autodefesa).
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
		// OwnableEntity: entidade que pode ter dono (lobo, gato, papagaio...). Com dono = pet de alguém.
		if (entity instanceof OwnableEntity ownable && ownable.getOwnerReference() != null) {
			return false;
		}
		return entity instanceof Enemy;
	}

	/**
	 * Diz se a entidade é um "invasor" que a patrulha ativa ataca por iniciativa própria.
	 *
	 * <p>Além das regras de {@link #isValidTarget}, deixa de fora os mobs neutros que não estão bravos
	 * (homem do Fim, piglin zumbi...). Atacá-los por iniciativa criaria a briga em vez de evitá-la; o
	 * piglin zumbi ainda chama o bando inteiro.
	 *
	 * @param entity a entidade
	 * @return {@code true} se a patrulha ativa deve atacá-la
	 */
	public static boolean isInvader(LivingEntity entity) {
		if (!isValidTarget(entity)) {
			return false;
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
