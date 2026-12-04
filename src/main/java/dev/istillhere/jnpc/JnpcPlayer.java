/*
 * ARQUIVO: JnpcPlayer.java
 * PAPEL NO MOD: é o próprio JNPC, o "jogador falso" que fica no mundo enquanto o dono está offline.
 *
 * JOGADOR FALSO: em vez de criar um mob novo, criamos um ServerPlayer (a mesma classe dos jogadores
 * de verdade) sem ninguém conectado do outro lado. Para o jogo e para outros mods, ele É um jogador:
 * aparece com skin, segura itens, usa armadura, conta para mods de lápide e de proteção de terreno.
 * A ideia vem do mod Carpet (classe EntityPlayerMPFake); este código é próprio, para a 1.21.11.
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
 * <p><b>Parado ou ativo.</b> Num jogador de verdade, a física (andar, cair, pular), os efeitos de
 * poção e a fome rodam em {@code doTick()}, que o jogo chama a cada tick para quem tem cliente
 * conectado. O JNPC não tem cliente, então quem decide chamar {@code doTick()} é o próprio
 * {@link #tick()} desta classe:
 * <ul>
 *   <li><b>Sem tarefas</b> (sem livro To Do List válido): não chama. O JNPC fica congelado, com o
 *       estado idêntico, exatamente como na Fase 1.</li>
 *   <li><b>Com tarefas</b>: chama a cada tick. A fome continua congelada ({@link FrozenFoodData}),
 *       a regeneração de vida também ({@link #tickRegeneration()}) e ele não pega itens do chão
 *       (mixin PlayerMixin). Assim o dono volta com inventário, XP e fome idênticos.</li>
 * </ul>
 * O {@code tick()} normal do ServerPlayer (de manutenção) roda sempre, chamado pelo próprio mundo.
 */
public class JnpcPlayer extends ServerPlayer {

	/**
	 * De quantos em quantos ticks o servidor é avisado da posição do JNPC para carregar os chunks
	 * em volta dele. 10 ticks = meio segundo, o mesmo valor do Carpet: o JNPC anda menos de 3 blocos
	 * nesse tempo, bem menos que um chunk (16 blocos).
	 */
	private static final int CHUNK_UPDATE_INTERVAL_TICKS = 10;

	/** {@code true} se o JNPC tem tarefas; ver a explicação da classe. Não é salvo: vem do livro. */
	private boolean active;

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
		// Troca a barra de fome pela congelada. ORDEM IMPORTA: isto precisa acontecer antes do
		// load() feito pelo JnpcManager, para que a fome salva no .dat seja lida para dentro dela.
		this.foodData = new FrozenFoodData();
	}

	/**
	 * Liga ou desliga a física do JNPC (ver a explicação da classe). Chamado pelo JnpcManager
	 * logo depois de criar o JNPC, conforme o livro tenha ou não tarefas.
	 *
	 * @param active {@code true} se o JNPC tem algo para fazer
	 */
	public void setActive(boolean active) {
		this.active = active;
	}

	/** @return {@code true} se o JNPC tem tarefas e, portanto, se move */
	public boolean isActive() {
		return this.active;
	}

	/**
	 * Roda a cada tick (20 vezes por segundo), chamado pelo mundo onde o JNPC está.
	 *
	 * <p>Ordem: primeiro o tick de manutenção do ServerPlayer ({@code super.tick()}); depois, se o
	 * JNPC estiver ativo, a física e a IA ({@code doTick()}).
	 */
	@Override
	public void tick() {
		super.tick();
		// isRemoved(): o JNPC pode ter saído do mundo neste mesmo tick (o dono entrou, por exemplo).
		if (!this.active || this.isRemoved()) {
			return;
		}
		// Um jogador de verdade avisa o servidor que andou a cada pacote de movimento, e o servidor
		// então carrega os chunks novos em volta dele (ChunkMap.move). O JNPC não manda pacotes, então
		// avisamos nós mesmos, de tempos em tempos (como faz o Carpet). Sem isso, os chunks ao redor
		// não acompanham o JNPC e ele "anda para fora" da área carregada.
		if (this.tickCount % CHUNK_UPDATE_INTERVAL_TICKS == 0) {
			this.level().getChunkSource().move(this);
		}
		// doTick(): física (LivingEntity.aiStep -> travel), efeitos, fome (congelada) e estatísticas.
		this.doTick();
	}

	/**
	 * No jogo normal, regenera vida e fome na dificuldade Pacífico. Fica vazio para que o dono
	 * volte com vida e fome idênticas. TODO(fase3): rever junto com o consumo de comida.
	 */
	@Override
	protected void tickRegeneration() {
		// Intencionalmente vazio.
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
	 * Recebe um dano e devolve se ele "pegou". Sobrescrevemos também este método porque algumas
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
