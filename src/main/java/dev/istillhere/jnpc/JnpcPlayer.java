/*
 * JnpcPlayer.java: o próprio JNPC, o "jogador falso" que fica no mundo enquanto o dono está offline.
 *
 * JOGADOR FALSO: em vez de criar um mob novo, o mod cria um ServerPlayer (a mesma classe dos jogadores
 * de verdade) sem ninguém conectado do outro lado. Para o jogo e para outros mods, ele É um jogador:
 * aparece com skin, segura itens, usa armadura, conta para mods de lápide e de proteção de terreno.
 * A ideia vem do mod Carpet (classe EntityPlayerMPFake); este código é próprio, para NeoForge 26.1.2.
 *
 * Observação: o NeoForge tem uma classe FakePlayer, mas ela serve para máquinas de outros mods
 * (não aparece no mundo e muitos mods a ignoram de propósito). O JNPC precisa ser tratado como um
 * jogador comum, por isso estende ServerPlayer diretamente.
 *
 * CONEXÕES:
 *  - JnpcManager cria o JnpcPlayer e o coloca no mundo.
 *  - JnpcConnection é a "conexão de mentira" ligada a ele.
 *  - Os mixins usam "instanceof JnpcPlayer" para saber se um jogador é um JNPC.
 */
package dev.istillhere.jnpc;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;

/**
 * Jogador falso que representa um jogador deslogado.
 *
 * <p><b>Fase 1: parado.</b> Num jogador de verdade, a física, a fome e os efeitos de poção rodam em
 * {@code doTick()}, que o jogo chama quando chegam pacotes do cliente. O JNPC não tem cliente e o mod
 * não chama {@code doTick()}, então ele fica congelado: não cai, não sente fome, não regenera vida.
 * Isso é de propósito: o critério da fase é o jogador voltar com vida, fome e XP idênticos.
 * O {@code tick()} normal do ServerPlayer (de manutenção) continua rodando, pelo próprio mundo.
 * TODO(fase2): chamar doTick() e dar movimento ao JNPC quando ele ganhar tarefas.
 */
public class JnpcPlayer extends ServerPlayer {

	/**
	 * Cria o JNPC. Não o coloca no mundo: isso é feito depois pelo JnpcManager, via
	 * {@code PlayerList.placeNewPlayer}, como o jogo faz com qualquer jogador que entra.
	 *
	 * @param server            o servidor
	 * @param level             a dimensão (Overworld, Nether, End...) onde ele vai aparecer
	 * @param profile           o perfil do jogador real (mesmo UUID e mesma skin)
	 * @param clientInformation configurações "de cliente" inventadas (ver JnpcRecord.clientInformation)
	 */
	public JnpcPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, ClientInformation clientInformation) {
		super(server, level, profile, clientInformation);
	}

	/**
	 * Diz ao jogo que o JNPC é imune a qualquer tipo de dano.
	 *
	 * <p>O jogo chama isto antes de aplicar dano. Devolver {@code true} = "ignore este dano".
	 * TODO(fase4): trocar a invulnerabilidade pelo sistema de risco, combate e morte.
	 *
	 * @param level  a dimensão onde o dano aconteceria
	 * @param source a fonte do dano (queda, mob, lava, /kill...)
	 * @return sempre {@code true} nesta fase
	 */
	@Override
	public boolean isInvulnerableTo(ServerLevel level, DamageSource source) {
		return true;
	}

	/**
	 * Recebe um dano e devolve se ele "pegou". Este método também é sobrescrito porque algumas
	 * fontes de dano (como o vazio abaixo do mundo e o /kill) ignoram a invulnerabilidade comum.
	 * TODO(fase4): remover junto com isInvulnerableTo.
	 *
	 * @param level  a dimensão
	 * @param source a fonte do dano
	 * @param amount quantidade de dano
	 * @return sempre {@code false} (nenhum dano é aplicado)
	 */
	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}
}
