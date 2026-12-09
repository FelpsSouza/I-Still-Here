/*
 * JnpcPlayer.java: o próprio JNPC, o "jogador falso" que fica no mundo enquanto o jogador está offline.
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
 *  - JnpcNavigator (as "pernas") e JnpcFoodData (fome com piso do "sem comida") pertencem a cada JnpcPlayer.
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
import net.minecraft.stats.Stat;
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
 * e o jogador volta com o estado idêntico.
 *
 * <p><b>Estatísticas e Phantoms.</b> O {@code doTick()} somaria o "tempo sem dormir" (estatística
 * TIME_SINCE_REST) como num jogador real. Desde 2026-12-07 o {@link #awardStat} deste JNPC não soma
 * NENHUMA estatística (decisão do usuário), então o jogador volta com as mesmas estatísticas, inclusive
 * a mesma "insônia", de quando saiu. E nenhum Phantom nasce por causa do JNPC
 * (JnpcPresence.onSpawnPhantoms).
 *
 * <p><b>Dano.</b> O JNPC leva dano normal (mobs, queda, lava...). O golpe que o mataria é anulado
 * em CombatEvents e vira uma viagem para casa (até a Fase 4 não há morte).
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
	 * Base onde o JOGADOR vai aparecer depois da morte do JNPC (Fase 4, etapa 5), ou {@code null}. Ligada
	 * por {@link #markDead} logo antes de o JNPC sair do servidor; como a viagem, muda a posição gravada
	 * no .dat (ver {@link #saveWithoutId}). Diferente da viagem, a ficha é apagada na saída.
	 */
	private @Nullable HomePoint deathHome;

	/**
	 * {@code true} quando o JNPC está saindo do mundo para virar "só dados" (Fase 4, ver
	 * FarSimulation). Ligada logo antes de tirá-lo do mundo; diz ao JnpcManager para manter a ficha.
	 */
	private boolean leavingForFar;

	/**
	 * Cria o JNPC. Não o coloca no mundo: isso é feito depois pelo JnpcManager, via
	 * {@code PlayerList.placeNewPlayer}, como o jogo faz com qualquer jogador que entra.
	 *
	 * <p>ORDEM IMPORTA: a barra de fome do JNPC (com o piso do "sem comida") é trocada aqui, no
	 * construtor, ANTES de o JnpcManager chamar {@code load()}. Assim a fome salva no .dat do jogador é lida dentro dela.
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
	 * Liga o cérebro ao JNPC. Chamado pelo JnpcManager, uma vez, logo depois de o JNPC entrar no mundo,
	 * e pelo comando de teste /istillhere debug restart (que troca o cérebro).
	 *
	 * <p>ARMADILHA: ao TROCAR de cérebro, o antigo pode ter uma torre de blocos em uso. Ela é desfeita
	 * aqui; senão os blocos ficariam no mundo e ninguém mais cuidaria deles (cada cérebro tem a sua
	 * torre, ver PillarClimb).
	 *
	 * @param brain o cérebro com as tarefas do livro
	 */
	public void setBrain(JnpcBrain brain) {
		JnpcBrain old = this.brain;
		if (old != null && old != brain) {
			old.pillar().abort("cérebro trocado");
			old.spiral().abort("cérebro trocado");
		}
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
	 * Diz se o JNPC foi marcado como morto (etapa 5) e vai gravar a base como posição ao sair.
	 *
	 * @return {@code true} depois de {@link #markDead}
	 */
	public boolean isDeadHome() {
		return this.deathHome != null;
	}

	/**
	 * Marca o JNPC como morto (etapa 5): na saída, o .dat grava a base como posição, para o jogador
	 * "renascer" lá ao entrar.
	 *
	 * @param home a base do jogador
	 */
	public void markDead(HomePoint home) {
		this.deathHome = home;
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
	 * Marca o JNPC como "saindo para virar só dados" (Fase 4). Chamado pela FarSimulation logo antes
	 * de tirá-lo do mundo. Diferente da viagem, a posição gravada no .dat é a de verdade (ele sai
	 * exatamente onde está).
	 */
	public void markLeavingForFar() {
		this.leavingForFar = true;
	}

	/**
	 * Diz se esta saída do mundo mantém a ficha na lista: viagem para casa ou "virar só dados".
	 * Nesses casos a ficha já foi gravada antes da saída, com o que o JNPC precisa para voltar.
	 *
	 * @return {@code true} se o JNPC está saindo para voltar depois
	 */
	public boolean keepsRecordOnLeave() {
		return this.travelDestination != null || this.leavingForFar;
	}

	/**
	 * Diz se o JNPC está saindo do mundo para virar "só dados".
	 *
	 * @return {@code true} se marcado por {@link #markLeavingForFar}
	 */
	public boolean isLeavingForFar() {
		return this.leavingForFar;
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
		// Viagem para casa ou morte (etapa 5): nos dois casos o .dat grava a base como posição.
		HomePoint destination = this.travelDestination != null ? this.travelDestination : this.deathHome;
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
		// Depois do navegador, que é o último a mexer no olhar: não encarar a górgona nem (com pouca
		// chance de vencê-lo) o homem do Fim. Ver GazeGuard.
		dev.istillhere.ai.GazeGuard.tick(this);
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
	 * Soma uma estatística (blocos minerados, distância andada, tempo de jogo...). Chamado pelo jogo a
	 * cada ação que conta para as estatísticas do jogador. Todas as outras formas de somar
	 * ({@code awardStat(stat)}, {@code awardStat(Identifier)}) passam por este método.
	 *
	 * <p>NADA CONTA (decisão do usuário em 2026-12-07, no ANALISES_PENDENTES.md: "não contar mais para as
	 * estatísticas do jogo"): o JNPC não soma nenhuma estatística ao jogador. Antes (Fase 5, etapa 6) só o
	 * "tempo sem dormir" era pulado. Motivos: missões de estatística (FTB Quests) e placares
	 * ("scoreboard" ligado a estatísticas) não devem andar sozinhos com o jogador offline. O jogador
	 * volta com as mesmas estatísticas de quando saiu.
	 *
	 * <p>Por que aqui e não num evento: o NeoForge não tem evento de estatística; como o JNPC é uma
	 * classe do mod, basta sobrescrever o método (sem mixin). O placar ligado à estatística também é
	 * atualizado só dentro do método original, então ele também fica parado.
	 *
	 * @param stat  a estatística
	 * @param count quanto somar
	 */
	@Override
	public void awardStat(Stat<?> stat, int count) {
		// De propósito vazio: nenhuma estatística muda enquanto o JNPC age.
	}

	/**
	 * Zera uma estatística (o jogo zera, por exemplo, o "tempo desde a última morte" na morte e o
	 * "tempo sem dormir" ao dormir). Pela mesma decisão de {@link #awardStat(Stat, int)}, o JNPC não
	 * mexe nas estatísticas do jogador: nada é zerado.
	 *
	 * @param stat a estatística
	 */
	@Override
	public void resetStat(Stat<?> stat) {
		// De propósito vazio (ver awardStat).
	}
}
