/*
 * PlayerThreat.java — o que o JNPC faz quando um JOGADOR o ataca (Fase 5, pedido do usuário em 2026-12-08).
 *
 * PAPEL NO MOD: antes, jogadores ficavam fora da autodefesa: o JNPC apanhava e seguia a tarefa. Agora,
 * a cada golpe de um jogador, o JNPC faz a conta da chance de vencer (FarCombat.winChanceAgainstPlayer,
 * a arma e a armadura reais dos dois) e escolhe o que preserva a própria vida:
 *   - chance igual ou acima de combat.player_min_win_chance: luta contra o jogador (JnpcCombat);
 *   - abaixo: foge dele (RaiderAvoidance), por combat.player_flee_seconds depois do último golpe.
 * Encurralado na fuga, ele se defende mesmo assim (a regra de sempre da fuga).
 *
 * CONEXÕES: chamado por JnpcBrain.onHurtBy (que recebe o golpe de CombatEvents). Usa
 * FarCombat.winChanceAgainstPlayer para a conta, JnpcCombat.defendAgainstPlayer para lutar e
 * RaiderAvoidance.fleeFromPlayer para fugir.
 *
 * ARMADILHA: com a gamerule pvp desligada o golpe de um jogador nem chega aqui (o jogo o anula antes),
 * e o JNPC também não conseguiria bater no jogador. Com pvp ligado, os dois lados valem.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.FarCombat;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Decide, a cada golpe de um jogador, se o JNPC luta ou foge. Só métodos estáticos: o estado da luta
 * fica no {@link JnpcCombat} e o da fuga no {@link RaiderAvoidance}.
 */
public final class PlayerThreat {

	private PlayerThreat() {
	}

	/**
	 * Um jogador acabou de machucar o JNPC: faz a conta e escolhe lutar ou fugir. Escreve a escolha no
	 * log (com a chance), para os testes.
	 *
	 * @param brain    o cérebro do JNPC
	 * @param attacker o jogador
	 */
	public static void onHurtByPlayer(JnpcBrain brain, Player attacker) {
		JnpcPlayer jnpc = brain.jnpc();
		if (attacker == jnpc || attacker instanceof JnpcPlayer || attacker.isSpectator() || !attacker.isAlive()) {
			return; // outro JNPC (golpe perdido) ou alguém que não está no jogo de verdade
		}
		double chance = FarCombat.winChanceAgainstPlayer(jnpc, attacker);
		double minimum = IStillHereConfig.COMBAT_PLAYER_MIN_WIN_CHANCE.get();
		if (chance >= minimum) {
			IStillHere.LOGGER.info("JNPC of {} was attacked by player {} and will fight back ({}% chance)",
					jnpc.getPlainTextName(), attacker.getPlainTextName(), Math.round(chance * 100.0));
			brain.combat().defendAgainstPlayer(attacker);
		} else {
			IStillHere.LOGGER.info("JNPC of {} was attacked by player {} and will flee ({}% chance)",
					jnpc.getPlainTextName(), attacker.getPlainTextName(), Math.round(chance * 100.0));
			brain.combat().dropPlayer(attacker); // estava lutando com ele e a chance caiu: larga a luta
			brain.raiders().fleeFromPlayer(attacker);
		}
	}
}
