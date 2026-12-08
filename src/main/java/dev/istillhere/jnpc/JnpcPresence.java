/*
 * JnpcPresence.java: o JNPC "não está presente" para algumas regras do jogo (Fase 5, etapa 6).
 *
 * O JNPC é um jogador falso: para o jogo, ele é um jogador online como qualquer outro. Isso é bom para
 * a compatibilidade (lápides, claims, gamerules), mas algumas regras do jogo não fazem sentido para um
 * personagem cujo jogador está fora do servidor:
 *   - Phantoms: nunca aparecem por causa do JNPC (evento do NeoForge, abaixo);
 *   - sono: o JNPC não conta na porcentagem de jogadores dormindo (mixin SleepStatusMixin);
 *   - /list e o menu de servidores: o JNPC não aparece nem conta (mixins ListPlayersCommandMixin e
 *     MinecraftServerMixin);
 *   - insônia: o tempo do JNPC acordado não soma no "tempo sem dormir" do jogador (JnpcPlayer.awardStat,
 *     que desde 2026-12-07 não soma nenhuma estatística).
 * O TAB e o limite de vagas já eram tratados desde a Fase 1 (ClientboundPlayerInfoUpdatePacketMixin e
 * PlayerListMixin).
 *
 * CONEXÕES: onSpawnPhantoms é registrado em IStillHere; withoutJnpcs é usado pelos mixins acima.
 */
package dev.istillhere.jnpc;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent;

/**
 * Regras do jogo em que o JNPC não conta como jogador presente.
 */
public final class JnpcPresence {

	/** Classe só de métodos estáticos: não é instanciada. */
	private JnpcPresence() {
	}

	/**
	 * Evento "o jogo vai tentar criar Phantoms perto deste jogador" ({@code PlayerSpawnPhantomsEvent} do
	 * NeoForge, disparado pelo {@code PhantomSpawner} do jogo, a cada 1 a 2 minutos de noite, para cada
	 * jogador). Para um JNPC, a resposta é {@code DENY}: nenhum Phantom nasce por causa dele, mesmo que o
	 * jogador tenha saído com muitos dias sem dormir.
	 *
	 * <p>Por que importa: o JNPC não dorme; sem isso, um jogador que saiu "cansado" deixaria Phantoms
	 * rondando a base dos outros jogadores a noite toda.
	 *
	 * @param event o evento (o jogador é {@code event.getEntity()})
	 */
	public static void onSpawnPhantoms(PlayerSpawnPhantomsEvent event) {
		if (event.getEntity() instanceof JnpcPlayer) {
			event.setResult(PlayerSpawnPhantomsEvent.Result.DENY);
		}
	}

	/**
	 * Cópia de uma lista de jogadores sem os JNPCs. Usada pelos mixins do /list e do menu de servidores,
	 * que trocam a lista do jogo por esta.
	 *
	 * <p>ARMADILHA: devolve uma lista NOVA. A lista original do jogo nunca é mudada (tirar um jogador dela
	 * de verdade o desconectaria do mundo).
	 *
	 * @param players a lista de jogadores do servidor (inclui os JNPCs)
	 * @return só os jogadores reais, na mesma ordem
	 */
	public static List<ServerPlayer> withoutJnpcs(List<ServerPlayer> players) {
		List<ServerPlayer> real = new ArrayList<>(players.size());
		for (ServerPlayer player : players) {
			if (!(player instanceof JnpcPlayer)) {
				real.add(player);
			}
		}
		return real;
	}
}
