/*
 * JnpcXpOrbs.java: as orbes de XP ignoram o JNPC.
 *
 * O PROBLEMA: uma orbe de XP (ExperienceOrb) procura, uma vez por segundo, o jogador mais próximo a
 * até 8 blocos e voa na direção dele. O JNPC é um jogador falso, então a orbe o escolhe. Mas o
 * PlayerTouchMixin impede o JNPC de pegar a XP (o jogador precisa voltar com o XP idêntico). Resultado:
 * as orbes ficavam girando em volta do JNPC, sem nunca serem pegas, até sumirem (5 min).
 *
 * A SOLUÇÃO: o NeoForge dispara o XpOrbTargetingEvent quando a orbe escolhe quem seguir, e deixa o
 * mod trocar a escolha. Se a escolha padrão for um JNPC, trocamos pelo jogador REAL mais próximo no
 * mesmo raio; sem nenhum, a orbe não segue ninguém e fica parada no chão, como num lugar vazio.
 * Assim um jogador real que passa perto ainda pega a XP.
 *
 * LADO DO CLIENTE: o evento também dispara no cliente, mas lá o JNPC é um jogador comum (o cliente não
 * conhece a classe JnpcPlayer), então nada muda. O servidor manda a posição certa da orbe e o
 * cliente a segue.
 *
 * ÍMÃS DE MODS (Fase 5, teste do Simple Magnets): o ímã no inventário puxa as orbes e chama a coleta
 * da orbe direto (ExperienceOrb.playerTouch), sem passar pelo Player.touch que o PlayerTouchMixin
 * bloqueia. No teste, uma orbe de 50 pontos entrou no XP do Bob. Por isso onPickupXp cancela o
 * PlayerXpEvent.PickupXp do JNPC: o evento é disparado dentro da própria coleta da orbe, então vale
 * para qualquer caminho, de qualquer mod.
 *
 * CONEXÕES: registrado em IStillHere; usa JnpcPlayer para reconhecer o JNPC. Complementa o
 * PlayerTouchMixin (que impede a coleta em si).
 */
package dev.istillhere.jnpc;

import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.entity.XpOrbTargetingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;

/**
 * Ouvinte do evento de alvo das orbes de XP. Só métodos estáticos.
 */
public final class JnpcXpOrbs {

	/** Classe só de métodos estáticos: ninguém cria um objeto dela. */
	private JnpcXpOrbs() {
	}

	/**
	 * Chamado quando uma orbe de XP escolhe qual jogador seguir. Se a escolha padrão do jogo for um
	 * JNPC, troca pelo jogador real mais próximo (ou por ninguém).
	 *
	 * <p>Ordem: primeiro pegamos a escolha padrão ({@code getFollowingPlayer} ainda sem troca devolve
	 * o mais próximo); só se ela for um JNPC é que procuramos de novo. Assim o caso comum (nenhum JNPC
	 * por perto) não gasta nada a mais.
	 *
	 * @param event evento do NeoForge, com a orbe e o raio de busca (8 blocos no jogo normal)
	 */
	public static void onXpOrbTargeting(XpOrbTargetingEvent event) {
		if (!(event.getFollowingPlayer() instanceof JnpcPlayer)) {
			return; // jogador real (ou ninguém): o jogo segue normal
		}
		ExperienceOrb orb = event.getXpOrb();
		// Mesmo filtro do jogo (sem espectadores), mais "não é JNPC".
		Player realPlayer = orb.level().getNearestPlayer(orb.getX(), orb.getY(), orb.getZ(), event.getScanDistance(),
				entity -> EntitySelector.NO_SPECTATORS.test(entity) && !(entity instanceof JnpcPlayer));
		event.setFollowingPlayer(realPlayer); // null = a orbe não segue ninguém
	}

	/**
	 * Chamado quando um jogador vai pegar uma orbe de XP (dentro de ExperienceOrb.playerTouch). Para o
	 * JNPC, cancela: a orbe continua no chão, para um jogador real pegar. Pega os casos que pulam o
	 * PlayerTouchMixin, como ímãs de mods que chamam a coleta direto.
	 *
	 * @param event evento do NeoForge, com o jogador e a orbe
	 */
	public static void onPickupXp(PlayerXpEvent.PickupXp event) {
		if (event.getEntity() instanceof JnpcPlayer) {
			event.setCanceled(true);
		}
	}
}
