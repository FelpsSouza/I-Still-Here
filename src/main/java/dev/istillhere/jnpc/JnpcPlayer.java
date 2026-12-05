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
 *  - JnpcNavigator (as "pernas") e JnpcFoodData (fome congelada) pertencem a cada JnpcPlayer.
 *  - JnpcBrain (o "cérebro", com as tarefas do livro) é ligado pelo JnpcManager depois do nascimento.
 */
package dev.istillhere.jnpc;

import com.mojang.authlib.GameProfile;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.ai.JnpcNavigator;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Jogador falso que representa um jogador deslogado.
 *
 * <p><b>Parado ou andando.</b> Num jogador de verdade, a física (andar, cair, nadar), os efeitos de
 * poção e a fome rodam em {@code doTick()}, que o jogo chama quando chegam pacotes do cliente. O
 * JNPC não tem cliente, então quem chama {@code doTick()} é o próprio JNPC, dentro do {@link #tick()}
 * (que o mundo chama a cada tick para toda entidade). Ele só faz isso enquanto está "acordado"
 * ({@link #isAwake()}): andando ou terminando de cair. Fora disso fica congelado, como na Fase 1,
 * e o dono volta com o estado idêntico.
 */
public class JnpcPlayer extends ServerPlayer {

	/**
	 * A cada quantos ticks o rastreio de chunks e de entidades é atualizado enquanto o JNPC se mexe
	 * (10 ticks = 0,5 s). Num jogador real isso acontece quando chega o pacote de movimento; sem ele,
	 * o jogo não carregaria os chunks à frente do JNPC nem avisaria os outros jogadores de que ele
	 * mudou de lugar. Mesmo valor usado pelo mod Carpet.
	 */
	private static final int CHUNK_UPDATE_INTERVAL_TICKS = 10;

	/** As "pernas" do JNPC: calcula caminhos e aperta as teclas de andar. */
	private final JnpcNavigator navigator;

	/** O cérebro (tarefas do livro), ou {@code null} enquanto não foi ligado pelo JnpcManager. */
	private @Nullable JnpcBrain brain;

	/**
	 * {@code true} depois que o JNPC parou de andar, até ele tocar o chão. Sem isso, um JNPC que
	 * parasse no meio de um pulo ficaria congelado no ar.
	 */
	private boolean settling;

	/**
	 * Base para onde o JNPC está "viajando", ou {@code null} se não está viajando. Ligada pelo
	 * JnpcManager logo antes de tirar o JNPC do mundo; muda o que é gravado no .dat (ver
	 * {@link #saveWithoutId}).
	 */
	private @Nullable HomePoint travelDestination;

	/**
	 * Cria o JNPC. Não o coloca no mundo: isso é feito depois pelo JnpcManager, via
	 * {@code PlayerList.placeNewPlayer}, como o jogo faz com qualquer jogador que entra.
	 *
	 * <p>ORDEM IMPORTA: a fome congelada é trocada aqui, no construtor, ANTES de o JnpcManager chamar
	 * {@code load()}. Assim a fome salva no .dat do dono é lida dentro dela.
	 *
	 * @param server            o servidor
	 * @param level             a dimensão (Overworld, Nether, End...) onde ele vai aparecer
	 * @param profile           o perfil do jogador real (mesmo UUID e mesma skin)
	 * @param clientInformation configurações "de cliente" inventadas (ver JnpcRecord.clientInformation)
	 */
	public JnpcPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, ClientInformation clientInformation) {
		super(server, level, profile, clientInformation);
		this.foodData = new JnpcFoodData();
		this.navigator = new JnpcNavigator(this);
	}

	/**
	 * As "pernas" do JNPC, usadas pelos comportamentos (patrulhar, seguir...) e pelo comando de teste.
	 *
	 * @return o navegador deste JNPC
	 */
	public JnpcNavigator navigator() {
		return this.navigator;
	}

	/**
	 * Liga o cérebro ao JNPC. Chamado pelo JnpcManager, uma vez, logo depois de o JNPC entrar no mundo.
	 *
	 * @param brain o cérebro com as tarefas do livro
	 */
	public void setBrain(JnpcBrain brain) {
		this.brain = brain;
	}

	/**
	 * O cérebro do JNPC.
	 *
	 * @return o cérebro, ou {@code null} se ainda não foi ligado
	 */
	public @Nullable JnpcBrain brain() {
		return this.brain;
	}

	/**
	 * Marca o JNPC como "viajando para casa": a próxima gravação do .dat põe a posição na base.
	 * Chamado pelo JnpcManager logo antes de tirar o JNPC do mundo.
	 *
	 * @param destination a base
	 */
	public void setTravelDestination(HomePoint destination) {
		this.travelDestination = destination;
	}

	/**
	 * Diz se o JNPC está saindo do mundo para viajar até a base.
	 *
	 * @return {@code true} se há uma viagem marcada
	 */
	public boolean isTravelingHome() {
		return this.travelDestination != null;
	}

	/**
	 * Grava o estado do JNPC (chamado pelo jogo ao salvar o .dat do jogador, inclusive na saída).
	 *
	 * <p>Numa viagem para casa, grava a BASE como posição, em vez do lugar onde o JNPC sumiu. É assim
	 * que a "viagem" acontece sem teleporte visível: o JNPC sai do mundo num lugar e, quando chega a
	 * hora, nasce lendo o .dat, que já diz "na base". Também zera o movimento e a altura de queda,
	 * para ele não chegar caindo. Os nomes ("Pos", "Rotation"...) são os mesmos que o jogo usa (Entity
	 * e ServerPlayer na 26.1.2); gravar de novo a mesma chave substitui o valor anterior.
	 *
	 * @param output o "gravador" do NBT do jogador
	 */
	@Override
	public void saveWithoutId(ValueOutput output) {
		super.saveWithoutId(output);
		HomePoint destination = this.travelDestination;
		if (destination != null) {
			output.store(Entity.TAG_POS, Vec3.CODEC, destination.position());
			output.store(Entity.TAG_ROTATION, Vec2.CODEC, new Vec2(destination.yaw(), 0.0F));
			output.store(Entity.TAG_MOTION, Vec3.CODEC, Vec3.ZERO);
			output.putDouble(Entity.TAG_FALL_DISTANCE, 0.0);
			output.putString(ServerPlayer.TAG_DIMENSION, destination.level().dimension().identifier().toString());
		}
	}

	/**
	 * Diz se o JNPC precisa rodar a física neste tick.
	 *
	 * @return {@code true} se tem uma tarefa em execução, está andando ou está terminando de cair
	 */
	protected boolean isAwake() {
		return (this.brain != null && this.brain.isActive()) || this.navigator.isMoving() || this.settling;
	}

	/**
	 * Chamado pelo mundo a cada tick (20 por segundo), como para qualquer entidade.
	 *
	 * <p>Ordem dentro do tick:
	 * <ol>
	 *   <li>{@code super.tick()}: a "manutenção" normal do ServerPlayer (tela aberta, conquistas...);</li>
	 *   <li>se acordado: atualiza o rastreio de chunks de vez em quando;</li>
	 *   <li>o cérebro decide o que fazer (pode pedir um caminho novo ao navegador);</li>
	 *   <li>o navegador escolhe as teclas deste tick (ANTES da física, que as usa);</li>
	 *   <li>{@code doTick()}: física, efeitos e fome, como um jogador com cliente.</li>
	 * </ol>
	 *
	 * <p>ARMADILHA: nunca chamar o {@code tick()} da conexão (ServerGamePacketListenerImpl) para
	 * isso. Ele também chama {@code doTick()}, mas em seguida devolve o jogador à última posição que
	 * o cliente confirmou (que o JNPC nunca manda) e pode expulsá-lo por "flutuar demais".
	 */
	@Override
	public void tick() {
		super.tick();
		if (this.isRemoved()) {
			return;
		}
		boolean wasMoving = this.navigator.isMoving();
		if (!this.isAwake()) {
			return;
		}
		if (this.tickCount % CHUNK_UPDATE_INTERVAL_TICKS == 0) {
			this.level().getChunkSource().move(this);
		}
		if (this.brain != null) {
			this.brain.tick();
			if (this.isRemoved()) {
				return; // o cérebro pode tirar o JNPC do mundo (ex.: viagem para casa)
			}
		}
		this.navigator.tick();
		this.doTick();
		// Acabou de parar: continua rodando a física até tocar o chão (ou o líquido segurá-lo).
		if (wasMoving && !this.navigator.isMoving()) {
			this.settling = true;
		}
		if (this.settling && !this.navigator.isMoving() && (this.onGround() || this.isInLiquid())) {
			this.settling = false;
			this.level().getChunkSource().move(this);
		}
	}

	/**
	 * Diz ao jogo quem manda no movimento deste jogador.
	 *
	 * <p>Num jogador real, quem manda é o cliente ({@code true}): o servidor só confere o que o
	 * cliente diz e por isso pula algumas contas, como o dano de queda e parte da detecção de chão.
	 * O JNPC não tem cliente: quem calcula o movimento é o próprio servidor. Devolver {@code false}
	 * liga essas contas, como o próprio jogo faz nos jogadores de teste dos testes automáticos
	 * ({@code GameTestHelper}, na 26.1.2).
	 *
	 * @return sempre {@code false}
	 */
	@Override
	public boolean isClientAuthoritative() {
		return false;
	}

	/**
	 * Diz ao jogo que o JNPC é imune a qualquer tipo de dano.
	 *
	 * <p>O jogo chama isto antes de aplicar dano. Devolver {@code true} = "ignore este dano".
	 * TODO(fase2): na etapa de combate o JNPC passa a levar dano normal (DESIGN.md, "Dano no JNPC").
	 *
	 * @param level  a dimensão onde o dano aconteceria
	 * @param source a fonte do dano (queda, mob, lava, /kill...)
	 * @return sempre {@code true} por enquanto
	 */
	@Override
	public boolean isInvulnerableTo(ServerLevel level, DamageSource source) {
		return true;
	}

	/**
	 * Recebe um dano e devolve se ele "pegou". Este método também é sobrescrito porque algumas
	 * fontes de dano (como o vazio abaixo do mundo e o /kill) ignoram a invulnerabilidade comum.
	 * TODO(fase2): trocar junto com isInvulnerableTo, na etapa de combate.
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
