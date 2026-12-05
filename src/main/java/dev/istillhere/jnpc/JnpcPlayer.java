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
 *  - JnpcManager cria o JnpcPlayer, o coloca no mundo e lhe dá um JnpcBrain (as tarefas do livro).
 *  - JnpcBrain (pacote ai) decide o que o JNPC faz a cada tick; JnpcNavigator move o corpo.
 *  - JnpcConnection é a "conexão de mentira" ligada a ele.
 *  - Os mixins usam "instanceof JnpcPlayer" para saber se um jogador é um JNPC.
 */
package dev.istillhere.jnpc;

import com.mojang.authlib.GameProfile;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.ai.JnpcBrain;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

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
	 *   <li><b>Com tarefas</b>: chama a cada tick. A partir da Fase 3 a fome é real
	 *       ({@link JnpcFoodData}, com piso) e o JNPC come a comida do inventário (JnpcHunger).
	 *       A regeneração "de graça" do modo Pacífico fica desligada ({@link #tickRegeneration()})
	 *       e ele não pega itens do chão (mixin PlayerMixin).</li>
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

	/** O cérebro (tarefas do livro), ou {@code null} se o JNPC não tem tarefas e fica congelado. */
	private @Nullable JnpcBrain brain;

	/**
	 * Base para onde o JNPC está "viajando". Enquanto for diferente de {@code null}, a gravação do
	 * arquivo do jogador usa a posição da base no lugar da posição atual (ver saveWithoutId).
	 * Só é preenchido pelo JnpcManager um instante antes de o JNPC sair do mundo.
	 */
	private @Nullable HomePoint travelDestination;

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
		// Troca a barra de fome pela do JNPC (fome real com piso). ORDEM IMPORTA: isto precisa
		// acontecer antes do load() feito pelo JnpcManager, para que a fome salva no .dat seja lida
		// para dentro dela.
		this.foodData = new JnpcFoodData();
	}

	/**
	 * Dá o cérebro ao JNPC e com isso liga a física (ver a explicação da classe). Chamado pelo
	 * JnpcManager logo depois de colocar o JNPC no mundo, só quando o livro tem tarefas.
	 *
	 * @param brain o cérebro com as tarefas
	 */
	public void setBrain(JnpcBrain brain) {
		this.brain = brain;
	}

	/** @return o cérebro, ou {@code null} se o JNPC não tem tarefas (congelado) */
	public @Nullable JnpcBrain brain() {
		return this.brain;
	}

	/**
	 * Marca o JNPC como "viajando para casa": a próxima gravação do arquivo do jogador (feita na
	 * saída do mundo) já põe o dono na base.
	 *
	 * @param destination a base
	 */
	public void setTravelDestination(HomePoint destination) {
		this.travelDestination = destination;
	}

	/** @return {@code true} se o JNPC está saindo do mundo para a viagem para casa */
	public boolean isTravelingHome() {
		return this.travelDestination != null;
	}

	/**
	 * Grava o JNPC (é o que vai para playerdata/&lt;uuid&gt;.dat). Normalmente igual ao jogo; na
	 * viagem para casa, troca a posição, a rotação e a dimensão pelas da base.
	 *
	 * <p>POR QUE ASSIM: o dono que entrar durante a viagem deve aparecer na base (regra da Fase 2),
	 * e o JNPC reaparece na base pelo mesmo arquivo. Mexer só no que é gravado evita teleportar o
	 * corpo de verdade (o que carregaria chunks e mostraria o JNPC piscando na base).
	 * ValueOutput é o "escritor" de NBT do jogo; gravar de novo uma chave substitui o valor anterior.
	 *
	 * @param output onde gravar
	 */
	@Override
	public void saveWithoutId(ValueOutput output) {
		super.saveWithoutId(output);
		if (this.travelDestination != null) {
			// Mesmas chaves que o jogo usa (Entity.saveWithoutId e ServerPlayer.addAdditionalSaveData).
			output.store("Pos", Vec3.CODEC, this.travelDestination.position());
			output.store("Rotation", Vec2.CODEC, new Vec2(this.travelDestination.yaw(), 0.0F));
			output.putString("Dimension", this.travelDestination.level().dimension().identifier().toString());
			output.store("Motion", Vec3.CODEC, Vec3.ZERO);
			output.putDouble("fall_distance", 0.0);
		}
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
		if (this.brain == null || this.isRemoved() || this.isTravelingHome()) {
			return;
		}
		// Um jogador de verdade avisa o servidor que andou a cada pacote de movimento, e o servidor
		// então carrega os chunks novos em volta dele (ChunkMap.move). O JNPC não manda pacotes, então
		// avisamos nós mesmos, de tempos em tempos (como faz o Carpet). Sem isso, os chunks ao redor
		// não acompanham o JNPC e ele "anda para fora" da área carregada.
		if (this.tickCount % CHUNK_UPDATE_INTERVAL_TICKS == 0) {
			this.level().getChunkSource().move(this);
		}
		// Ordem: primeiro o cérebro escolhe as "teclas" deste tick; depois a física as aplica.
		this.brain.tick();
		if (this.isRemoved()) {
			return;
		}
		// doTick(): física (LivingEntity.aiStep -> travel), efeitos, fome (congelada) e estatísticas.
		this.doTick();
	}

	/**
	 * No jogo normal, regenera vida e ENCHE A FOME de graça na dificuldade Pacífico. Fica vazio
	 * para o JNPC não ganhar comida do nada: a duração dele é limitada pela comida do inventário
	 * (regra do DESIGN.md). A vida continua regenerando pela barra de fome (JnpcFoodData), como no
	 * jogo normal. Revisto na Fase 3.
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
