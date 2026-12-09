/*
 * JnpcBrain.java: o "cérebro" do JNPC. Guarda as tarefas lidas do livro, escolhe qual fazer e roda o
 * comportamento da tarefa atual a cada tick.
 *
 * REGRAS DE ESCOLHA (DESIGN.md, "Prioridade entre tarefas"):
 *  - a ordem das linhas do livro é a prioridade;
 *  - tarefa que não pode começar agora passa para a próxima linha;
 *  - tarefa abandonada não é tentada de novo até o jogador relogar (o índice só anda para a frente);
 *  - sem tarefa sobrando, o JNPC fica parado (congelado, como na Fase 1).
 *
 * O número da linha atual é gravado na ficha do JNPC (JnpcRecord.taskIndex), para um reinício do
 * servidor retomar a mesma tarefa.
 *
 * FOME (Fase 3): a cada tick, antes de tudo, o JnpcHunger cobra a fome da atividade e faz o JNPC
 * comer. Quando a comida acaba, o JnpcHunger chama onStarving() e o cérebro troca qualquer tarefa
 * pelo StarvingBehavior (patrulha, parada e saída do servidor). É esse o "limite de tempo pela
 * comida" de todas as tarefas, inclusive do "seguir".
 *
 * QUEBRA DE BLOCOS (Fase 3): o BlockBreaker é as "mãos" do JNPC, um por cérebro. Ele avança um
 * pouco a cada tick, depois do comportamento. Quando o combate, a fuga ou uma troca de tarefa
 * assumem, a quebra em andamento é cancelada (como um jogador que solta o botão do mouse).
 *
 * BAÚ DE EXPEDIÇÃO (Fase 3): com a bolsa cheia ou ao terminar um minerar/coletar, o comportamento
 * pede depositThen; o cérebro troca para o DepositBehavior, que leva a bolsa ao baú e depois devolve
 * o controle (ao mesmo comportamento, que continua de onde parou, ou a uma linha do livro).
 *
 * BOLSA CHEIA NA PATRULHA (Fase 3, etapa 6c): a patrulha leva a bolsa cheia ao baú (depositThen) e
 * continua. Se não der para guardar (sem baú, baú cheio, recusado), entra no "modo bolsa cheia": só
 * patrulha, sem colher, por patrol.full_bag_patrol_time minutos, e então sai do servidor com uma
 * frase dramática. O relógio desse modo fica aqui e na ficha (JnpcRecord.fullBagTicks), como o do
 * "sem comida". Só um depósito que dá certo (bolsa vazia) encerra o modo.
 *
 * CAÇA (Fase 3, etapa 7): o relógio da caça consciente (patrol.hunt_interval entre um animal e o
 * próximo) fica aqui, para valer igual na patrulha e na tarefa "caçar". Com fome, a primeira linha
 * "caçar" do livro passa para a patrulha do "sem comida" (firstHuntTask).
 *
 * CONEXÕES: criado pelo JnpcManager quando o JNPC nasce; o JnpcPlayer chama tick(); os
 * comportamentos (pacote ai) usam os métodos de acesso e pedem trocas de tarefa.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.OwnerNotices;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.PendingReplant;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.jnpc.WorkPace;
import dev.istillhere.task.JnpcTask;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Cérebro do JNPC: tarefas, comportamento atual e base.
 */
public class JnpcBrain {

	/** O JNPC que este cérebro controla. */
	private final JnpcPlayer jnpc;

	/** As tarefas do livro, na ordem (cópia que não muda). */
	private final List<JnpcTask> tasks;

	/** Número (a partir de 0) da tarefa atual; igual a tasks.size() quando não sobrou nenhuma. */
	private int taskIndex;

	/** Comportamento em execução, ou {@code null} se o JNPC está parado. */
	private @Nullable JnpcBehavior behavior;

	/** A torre de blocos (etapa 9e), usada por um comportamento por vez. Ver PillarClimb. */
	private final PillarClimb pillar;

	/** A escada caracol nos troncos 2x2 altos (Fase 5), usada por um comportamento por vez. Ver TrunkSpiral. */
	private final TrunkSpiral spiral;

	/** A ponte (Fase 5): construção, uma por vez, e as pontes temporárias a desmontar. Ver BridgeBuilder. */
	private final BridgeBuilder bridge;

	/** O combate: roda antes do comportamento e o pausa enquanto há um inimigo. */
	private final JnpcCombat combat;

	/** O apoio com poções ao jogador seguido: roda antes do combate. */
	private final PotionSupport potions;

	/** Fuga de pillagers e desvio de vilas com Mau Presságio: roda antes de tudo. */
	private final RaiderAvoidance raiders;

	/** A fome: custo por atividade, comer e "sem comida". */
	private final JnpcHunger hunger;

	/** As "mãos": quebram um bloco por vez pelo caminho normal do jogador. */
	private final BlockBreaker breaker;

	/**
	 * {@code true} enquanto roda uma quebra de teste (/istillhere debug break). Ela ocupa o tick no
	 * lugar da tarefa, para o comportamento não mandar o JNPC andar no meio da quebra.
	 */
	private boolean debugBreaking;

	/** {@code true} depois do /istillhere debug depositfail: o próximo depósito falha de propósito (uma vez). */
	private boolean forceDepositFailure;

	/**
	 * Com fome, um depósito da bolsa cheia já falhou (nem os baús temporários resolveram): a patrulha
	 * do "sem comida" não tenta de novo (ver PatrolBehavior.checkFullBag). Só na memória: o "sem
	 * comida" acaba com a saída do JNPC, e um reinício só faz ele tentar mais uma vez.
	 */
	private boolean starvingDepositFailed;

	/**
	 * Replantios de árvores 2x2 esperando juntar 4 mudas (fechamento da Fase 3; ver PendingReplant).
	 * Também gravados na ficha, a cada mudança.
	 */
	private final List<PendingReplant> pendingReplants = new ArrayList<>();

	/** Valor do relógio da bolsa cheia que quer dizer "fora do modo" (igual a JnpcRecord.NOT_FULL_BAG). */
	public static final double NOT_FULL_BAG = -1.0;

	/** Ticks num minuto (20 por segundo). */
	private static final double TICKS_PER_MINUTE = 20.0 * 60.0;

	/** De quantos em quantos ticks o relógio da bolsa cheia é gravado na ficha. 20 ticks = 1 s. */
	private static final int FULL_BAG_SAVE_INTERVAL = 20;

	/**
	 * Quantos passos currentPatrol segue na cadeia "trabalho de dentro -> quem ele retoma" (hoje são no
	 * máximo 2: corte de árvore -> replantio -> patrulha). Só protege contra uma cadeia circular.
	 */
	private static final int MAX_RESUME_CHAIN = 8;

	/** Relógio do modo bolsa cheia: ticks nesse modo, ou {@link #NOT_FULL_BAG}. */
	private double fullBagTicks = NOT_FULL_BAG;

	/** {@code true} depois que a saída por bolsa cheia foi pedida (para não pedir duas vezes). */
	private boolean leavingWithFullBag;

	/**
	 * Caça consciente (etapa 7b): o tick do jogo (getGameTime) a partir do qual o JNPC pode caçar o
	 * próximo animal. Fica no cérebro, e não na patrulha, para valer também quando a tarefa muda (a
	 * patrulha ativa e a tarefa "caçar" dividem o mesmo intervalo).
	 * Gravado na ficha (JnpcRecord.huntReadyAt) a cada animal caçado: um reinício do servidor continua
	 * o intervalo (decisão do usuário no fechamento da Fase 3). Funciona porque o relógio do mundo
	 * (getGameTime) também é gravado e continua contando de onde parou.
	 */
	private long nextHuntTime;

	/** Base calculada (guardada para não recalcular a cada tick); {@code null} = recalcular. */
	private @Nullable HomePoint home;

	/**
	 * Cria o cérebro. Não começa nenhuma tarefa: o JnpcManager chama {@link #resumeAt} logo depois.
	 *
	 * @param jnpc  o JNPC
	 * @param tasks as tarefas lidas do livro
	 */
	public JnpcBrain(JnpcPlayer jnpc, List<JnpcTask> tasks) {
		this.jnpc = jnpc;
		this.tasks = List.copyOf(tasks);
		this.combat = new JnpcCombat(this);
		this.pillar = new PillarClimb(this);
		this.spiral = new TrunkSpiral(this);
		this.bridge = new BridgeBuilder(this);
		this.potions = new PotionSupport(this);
		this.raiders = new RaiderAvoidance(this);
		this.hunger = new JnpcHunger(jnpc);
		this.breaker = new BlockBreaker(jnpc);
	}

	/**
	 * As "mãos" do JNPC (as tarefas de minerar, coletar e colher usam).
	 *
	 * @return o quebrador de blocos
	 */
	public BlockBreaker breaker() {
		return this.breaker;
	}

	/**
	 * A torre de blocos do JNPC (para alcançar troncos, folhas e blocos altos).
	 *
	 * @return a torre
	 */
	public PillarClimb pillar() {
		return this.pillar;
	}

	/**
	 * A escada caracol do JNPC (para subir em troncos 2x2 altos e cortá-los de dentro).
	 *
	 * @return a escada
	 */
	public TrunkSpiral spiral() {
		return this.spiral;
	}

	/**
	 * A ponte do JNPC (para chegar a blocos do outro lado de um buraco ou da água).
	 *
	 * @return a ponte
	 */
	public BridgeBuilder bridge() {
		return this.bridge;
	}

	/**
	 * A fome do JNPC (o comando de teste e o JnpcManager também a usam).
	 *
	 * @return a fome
	 */
	public JnpcHunger hunger() {
		return this.hunger;
	}

	/**
	 * Diz se o JNPC está em perigo agora: fugindo, lutando contra um inimigo (caçar um animal não conta)
	 * ou atacado por um mob há pouco. Usado pela fome para só comer em segurança.
	 *
	 * @return {@code true} se está em perigo
	 */
	public boolean isInDanger() {
		// getLastHurtByMob: quem bateu por último; o próprio jogo apaga depois de 100 ticks (5 s) sem
		// novo golpe, o que cobre a pausa entre golpes e o instante logo depois de uma fuga.
		return this.raiders.isFleeing() || this.combat.isFighting() || this.jnpc.getLastHurtByMob() != null;
	}

	/**
	 * A fuga de pillagers (o combate pergunta se o JNPC está encurralado; a patrulha, que áreas evitar).
	 *
	 * @return a fuga
	 */
	public RaiderAvoidance raiders() {
		return this.raiders;
	}

	/**
	 * Avisado (por CombatEvents) quando o JNPC leva dano de alguém. Pillager: o JNPC foge (ou se
	 * defende, se encurralado); outro mob hostil: autodefesa.
	 *
	 * @param attacker quem causou o dano
	 */
	public void onHurtBy(LivingEntity attacker) {
		if (attacker instanceof net.minecraft.world.entity.player.Player player) {
			PlayerThreat.onHurtByPlayer(this, player); // jogador: lutar ou fugir pela chance (2026-12-08)
			return;
		}
		this.raiders.onHurtBy(attacker);
		this.combat.onHurtBy(attacker);
	}

	/**
	 * O combate do JNPC (CombatEvents avisa por aqui quem machucou o JNPC).
	 *
	 * @return o combate
	 */
	public JnpcCombat combat() {
		return this.combat;
	}

	// ------------------------------------------------------------------------------------------
	// Acesso para os comportamentos
	// ------------------------------------------------------------------------------------------

	/**
	 * O JNPC controlado.
	 *
	 * @return o JNPC
	 */
	public JnpcPlayer jnpc() {
		return this.jnpc;
	}

	/**
	 * As "pernas" do JNPC.
	 *
	 * @return o navegador
	 */
	public JnpcNavigator navigator() {
		return this.jnpc.navigator();
	}

	/**
	 * A base do JNPC (calculada na primeira chamada depois de cada troca de tarefa).
	 *
	 * @return a base
	 */
	public HomePoint home() {
		if (this.home == null) {
			this.home = HomePoint.of(this.jnpc);
		}
		return this.home;
	}

	/**
	 * Número da tarefa atual.
	 *
	 * @return índice a partir de 0
	 */
	public int taskIndex() {
		return this.taskIndex;
	}

	/**
	 * A tarefa atual do livro (Fase 5, radar: o tipo e o raio vão para o arquivo do radar).
	 *
	 * @return a tarefa, ou {@code null} se o índice está fora da lista (sem tarefas, ou todas acabaram)
	 */
	public @Nullable JnpcTask currentTask() {
		return this.taskIndex >= 0 && this.taskIndex < this.tasks.size() ? this.tasks.get(this.taskIndex) : null;
	}

	/**
	 * O comportamento atual (para quem precisa saber o que o JNPC está fazendo, como o combate).
	 *
	 * @return o comportamento, ou {@code null} se parado
	 */
	public @Nullable JnpcBehavior behavior() {
		return this.behavior;
	}

	/**
	 * O JNPC "fala" com um jogador, no formato de chat normal: {@code <Alice> texto}.
	 * Só aquele jogador vê a mensagem.
	 *
	 * @param player quem recebe
	 * @param text   o texto
	 */
	public void sayTo(ServerPlayer player, String text) {
		player.sendSystemMessage(Component.literal("<" + this.jnpc.getPlainTextName() + "> " + text));
	}

	// ------------------------------------------------------------------------------------------
	// Escolha de tarefas
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa (ou retoma) a partir de uma linha do livro: usa a primeira tarefa, a partir dela, que
	 * puder começar agora. Sem nenhuma, o JNPC fica parado.
	 *
	 * @param index número da linha onde começar a procurar
	 */
	public void resumeAt(int index) {
		this.stopBreaking();
		this.navigator().stop();
		this.home = null; // recalcula a base: o jogador pode ter mudado a cama de lugar
		// Chegada em casa depois de uma expedição (Fase 5): primeiro guarda a bolsa no Baú de Expedição,
		// depois segue o livro a partir desta linha. Sem baú, a bolsa espera o jogador no login.
		if (ExpeditionBehavior.finishReturn(this) && !this.hunger.isStarving()
				&& ToDoListBook.findExpeditionChest(this.jnpc).isPresent()) {
			this.setTaskIndex(Math.max(0, index));
			this.depositThen(null, Math.max(0, index), Math.max(0, index));
			return;
		}
		if (this.hunger.isStarving()) {
			// Sem comida, nenhuma tarefa do livro volta: só a patrulha, a parada e a saída.
			// Acontece ao voltar de uma viagem para casa ou depois de um reinício.
			this.setTaskIndex(Math.max(0, index));
			this.behavior = new StarvingBehavior(this.starvingPatrolTask(), this.firstHuntTask());
			return;
		}
		for (int i = Math.max(0, index); i < this.tasks.size(); i++) {
			// Bolsa cheia diante de um minerar/coletar/caçar: a tarefa não começaria (GatherBehavior.tryStart
			// recusa; a caça não teria onde pôr a carne). Acontece num reinício no meio do caminho até o baú. Com baú, primeiro esvazia a
			// bolsa nele e volta a esta linha; se não der, segue para a próxima (sem laço: a linha
			// avança). Sem baú, avisa o jogador e a tarefa é pulada logo abaixo.
			// Expedição (Fase 5): o mesmo antes de PARTIR; no meio dela (já no lugar, ou voltando) não, porque
			// o baú está longe e a volta para casa já guarda a bolsa.
			boolean expeditionStart = this.tasks.get(i) instanceof JnpcTask.Expedition
					&& dev.istillhere.jnpc.ExpeditionPlaces.state(this.jnpc).isEmpty();
			if ((this.tasks.get(i) instanceof JnpcTask.Gather || this.tasks.get(i) instanceof JnpcTask.Hunt || expeditionStart)
					&& ExpeditionBag.of(this.jnpc).isFull()) {
				if (ToDoListBook.findExpeditionChest(this.jnpc).isPresent()) {
					this.setTaskIndex(i);
					this.depositThen(null, i, i + 1);
					return;
				}
				this.noticeFullBagWithoutChest();
			}
			JnpcBehavior candidate = this.createBehavior(this.tasks.get(i), i);
			if (candidate != null) {
				this.setTaskIndex(i);
				this.behavior = candidate;
				IStillHere.LOGGER.info("JNPC of {} started task \"{}\"", this.jnpc.getPlainTextName(), this.tasks.get(i).describe());
				return;
			}
			IStillHere.LOGGER.info("JNPC of {} skipped task \"{}\" (cannot start now)", this.jnpc.getPlainTextName(), this.tasks.get(i).describe());
		}
		this.setTaskIndex(this.tasks.size());
		this.behavior = null;
		IStillHere.LOGGER.info("JNPC of {} has no task left; standing still", this.jnpc.getPlainTextName());
	}

	/**
	 * Volta para a base e, ao chegar, retoma o livro a partir de uma linha (veja ReturnHomeBehavior:
	 * a pé se a base estiver perto; senão some longe dos jogadores e "viaja").
	 *
	 * @param resumeIndex linha do livro a retomar ao chegar
	 */
	public void goHome(int resumeIndex) {
		this.stopBreaking();
		this.navigator().stop();
		this.home = null;
		this.setTaskIndex(resumeIndex);
		this.behavior = new ReturnHomeBehavior(resumeIndex);
	}

	/**
	 * Como {@link #goHome}, mas terminando a viagem a pé (Fase 4, etapa 7b): o JNPC foi encontrado por
	 * um jogador no meio da viagem para casa e anda até a base, visível. Ele não some pelo prazo
	 * patrol.vanish_timeout; só volta a "viajar" quando não houver mais ninguém perto.
	 *
	 * @param resumeIndex linha do livro a retomar ao chegar
	 */
	public void goHomeOnFoot(int resumeIndex) {
		this.goHome(resumeIndex);
		this.behavior = new ReturnHomeBehavior(resumeIndex, true);
	}

	/**
	 * Abandona a tarefa atual: volta para casa e, ao chegar, segue para a PRÓXIMA linha do livro.
	 * A tarefa abandonada só volta quando o jogador relogar (o índice só anda para a frente).
	 */
	public void abandonTask() {
		IStillHere.LOGGER.info("JNPC of {} abandoned task {}", this.jnpc.getPlainTextName(), this.taskIndex);
		this.goHome(this.taskIndex + 1);
	}

	/**
	 * Some do mundo e "viaja" até a base pela simulação preguiçosa (quem faz é o JnpcManager, no fim
	 * do tick do servidor, porque remover um jogador no meio do tick dele é arriscado).
	 *
	 * @param resumeIndex linha do livro a retomar ao chegar
	 */
	public void travelHome(int resumeIndex) {
		this.stopBreaking();
		this.combat.clear();
		this.navigator().stop();
		this.setTaskIndex(resumeIndex);
		this.behavior = null;
		JnpcManager.requestTravelHome(this.jnpc);
	}

	/**
	 * Some do mundo numa "viagem de depósito" (Fase 4, etapa 7c): a bolsa já foi guardada no Baú de
	 * Expedição longe; o JNPC volta a este mesmo lugar depois do tempo de ida e volta e retoma o livro
	 * na linha {@code resumeIndex}. Quem tira do mundo é o JnpcManager, no fim do tick.
	 *
	 * @param resumeIndex linha do livro a retomar na volta
	 * @param millis      duração da ida e volta, em milissegundos
	 */
	public void depositTrip(int resumeIndex, long millis) {
		this.stopBreaking();
		this.combat.clear();
		this.navigator().stop();
		this.setTaskIndex(resumeIndex);
		this.behavior = null;
		JnpcManager.requestDepositTrip(this.jnpc, millis);
	}

	/**
	 * Leva a bolsa de expedição ao Baú de Expedição e depois continua: se o depósito der certo, volta
	 * ao comportamento {@code resumeWith} (que continua de onde parou) ou, sem ele, à linha
	 * {@code afterDeposit}; se falhar, vai para a linha {@code ifFailed}. Usado pelo minerar/coletar
	 * com a bolsa cheia (continua a mesma tarefa) e ao terminar (segue para a próxima linha).
	 *
	 * <p>Sem itens na bolsa não há o que guardar: segue direto como "deu certo" (o XP não vai para o
	 * baú). Sem baú escolhido no livro: segue como "falhou"; se a bolsa estiver cheia, o jogador recebe
	 * um aviso (decisão da etapa 5). A bolsa só parcialmente cheia, sem baú, é o caso normal: tudo
	 * chega ao jogador no login.
	 *
	 * <p>O baú é lido do livro na hora: o livro está no inventário do JNPC desde o logout.
	 *
	 * @param resumeWith   comportamento a retomar se der certo, ou {@code null}
	 * @param afterDeposit linha a retomar se der certo e {@code resumeWith} for nulo
	 * @param ifFailed     linha a retomar se não houver baú ou o depósito falhar
	 */
	public void depositThen(@Nullable JnpcBehavior resumeWith, int afterDeposit, int ifFailed) {
		ExpeditionBag bag = ExpeditionBag.of(this.jnpc);
		if (!this.hasUnreservedItems()) {
			// Nada para guardar (a bolsa vazia, ou só com as mudas reservadas para um replantio 2x2).
			if (resumeWith != null) {
				this.resumeBehavior(resumeWith);
			} else {
				this.resumeAt(afterDeposit);
			}
			return;
		}
		Optional<GlobalPos> chest = ToDoListBook.findExpeditionChest(this.jnpc);
		if (chest.isEmpty()) {
			if (bag.isFull()) {
				this.noticeFullBagWithoutChest();
			}
			this.resumeAt(ifFailed);
			return;
		}
		this.stopBreaking();
		this.navigator().stop();
		this.behavior = new DepositBehavior(chest.get(), resumeWith, afterDeposit, ifFailed);
		IStillHere.LOGGER.info("JNPC of {} is taking the expedition bag to the chest at {}", this.jnpc.getPlainTextName(),
				chest.get().pos().toShortString());
	}

	/**
	 * Bolsa cheia e nenhum Baú de Expedição no livro: deixa um aviso para o jogador (decisão da etapa 5).
	 * Avisos iguais seguidos não se repetem (OwnerNotices).
	 */
	void noticeFullBagWithoutChest() {
		IStillHere.LOGGER.info("JNPC of {}: expedition bag is full and there is no expedition chest", this.jnpc.getPlainTextName());
		OwnerNotices.add(this.jnpc, "Seu personagem encheu a bolsa de expedição, mas não tem Baú de Expedição. "
				+ "Escolha um com Shift + botão direito segurando o To Do List.");
	}

	/**
	 * Devolve o controle a um comportamento que já existia (depois de um depósito que deu certo).
	 * A linha do livro não muda: o comportamento continua de onde parou.
	 *
	 * @param resumed o comportamento a retomar
	 */
	void resumeBehavior(JnpcBehavior resumed) {
		this.stopBreaking();
		this.navigator().stop();
		this.home = null;
		this.behavior = resumed;
		IStillHere.LOGGER.info("JNPC of {} resumed \"{}\"", this.jnpc.getPlainTextName(), resumed.describe());
	}

	// ------------------------------------------------------------------------------------------
	// Replantios 2x2 reservados (fechamento da Fase 3)
	// ------------------------------------------------------------------------------------------

	/**
	 * Devolve os replantios reservados gravados na ficha (chamado pelo JnpcManager ao criar o JNPC).
	 *
	 * @param pending a lista da ficha
	 */
	public void restorePendingReplants(List<PendingReplant> pending) {
		this.pendingReplants.clear();
		this.pendingReplants.addAll(pending);
	}

	/**
	 * Reserva um replantio 2x2 (o TreeReplantBehavior não tinha 4 mudas). Passando de
	 * gather.max_pending_replants, o mais antigo é esquecido.
	 *
	 * @param pending o replantio
	 */
	void addPendingReplant(PendingReplant pending) {
		this.pendingReplants.add(pending);
		while (this.pendingReplants.size() > IStillHereConfig.GATHER_MAX_PENDING_REPLANTS.get()) {
			PendingReplant dropped = this.pendingReplants.removeFirst();
			IStillHere.LOGGER.info("JNPC of {} forgot the oldest pending 2x2 replant at {}", this.jnpc.getPlainTextName(),
					dropped.spots().getFirst().toShortString());
		}
		JnpcManager.savePendingReplants(this.jnpc, this.pendingReplants);
	}

	/**
	 * Tira um replantio da lista (plantado, ou o lugar não serve mais).
	 *
	 * @param pending o replantio
	 */
	void removePendingReplant(PendingReplant pending) {
		if (this.pendingReplants.remove(pending)) {
			JnpcManager.savePendingReplants(this.jnpc, this.pendingReplants);
		}
	}

	/**
	 * O primeiro replantio reservado que já pode ser feito: a bolsa tem as 4 mudas dele.
	 *
	 * @return o replantio, ou {@code null} se nenhum está pronto
	 */
	@Nullable PendingReplant readyPendingReplant() {
		for (PendingReplant pending : this.pendingReplants) {
			int have = ExpeditionBag.of(this.jnpc).items().stream().filter(stack -> stack.is(pending.sapling()))
					.mapToInt(ItemStack::getCount).sum();
			if (have >= PendingReplant.SQUARE_SAPLINGS) {
				return pending;
			}
		}
		return null;
	}

	/** @return quantos replantios estão reservados (para o /istillhere list) */
	public int pendingReplantCount() {
		return this.pendingReplants.size();
	}

	/**
	 * Mudas que o depósito deixa na bolsa: até 4 por replantio reservado, por espécie.
	 *
	 * @return item da muda → quantas guardar
	 */
	public Map<Item, Integer> reservedSaplings() {
		Map<Item, Integer> keep = new HashMap<>();
		for (PendingReplant pending : this.pendingReplants) {
			keep.merge(pending.sapling(), PendingReplant.SQUARE_SAPLINGS, Integer::sum);
		}
		return keep;
	}

	/**
	 * Diz se a bolsa tem algo para guardar além das mudas reservadas.
	 *
	 * @return {@code true} se há itens que o depósito levaria
	 */
	public boolean hasUnreservedItems() {
		Map<Item, Integer> keep = new HashMap<>(this.reservedSaplings());
		for (ItemStack stack : ExpeditionBag.of(this.jnpc).items()) {
			int held = Math.min(stack.getCount(), keep.getOrDefault(stack.getItem(), 0));
			keep.merge(stack.getItem(), -held, Integer::sum);
			if (stack.getCount() > held) {
				return true;
			}
		}
		return false;
	}

	/** Com fome, um depósito falhou: a patrulha do "sem comida" não tenta de novo (DepositBehavior.fail). */
	void markStarvingDepositFailed() {
		this.starvingDepositFailed = true;
	}

	/**
	 * @return {@code true} se, com fome, um depósito já falhou (não tentar de novo)
	 */
	boolean starvingDepositFailed() {
		return this.starvingDepositFailed;
	}

	/** Comando de teste (/istillhere debug depositfail): o próximo depósito vai falhar de propósito (uma vez). */
	public void debugFailNextDeposit() {
		this.forceDepositFailure = true;
	}

	/**
	 * Usado pelo DepositBehavior: diz se este depósito deve falhar de propósito e desliga a marca.
	 *
	 * @return {@code true} se o comando de teste pediu uma falha
	 */
	boolean consumeForcedDepositFailure() {
		boolean forced = this.forceDepositFailure;
		this.forceDepositFailure = false;
		return forced;
	}

	/**
	 * Um golpe ia matar o JNPC (CombatEvents já anulou o dano). Fase 4, etapa 5: é a morte do JNPC. A
	 * punição (JnpcDeath) e a saída do servidor acontecem no fim do tick (JnpcManager.processDeaths).
	 *
	 * @param killer quem matou, em texto (para o aviso ao jogador)
	 */
	public void onLethalHit(String killer) {
		IStillHere.LOGGER.info("JNPC of {} took a lethal hit from {}: it dies", this.jnpc.getPlainTextName(), killer);
		this.navigator().stop();
		JnpcManager.requestDeath(this.jnpc, killer);
	}

	/**
	 * A comida acabou (chamado pelo JnpcHunger). Troca a tarefa atual pelo StarvingBehavior; a linha
	 * do livro fica gravada, mas não é retomada (sem comida, o JNPC não volta às tarefas).
	 */
	void onStarving() {
		JnpcTask.Patrol patrolTask = this.starvingPatrolTask();
		this.stopBreaking();
		this.navigator().stop();
		this.behavior = new StarvingBehavior(patrolTask, this.firstHuntTask());
		IStillHere.LOGGER.info("JNPC of {} is out of food: patrolling around the base before leaving", this.jnpc.getPlainTextName());
	}

	/**
	 * Raio e modo da patrulha do "sem comida": os da patrulha atual, se o JNPC está patrulhando;
	 * senão, os padrões da config (modo {@code null} = patrol.default_mode).
	 *
	 * @return a "tarefa" de patrulha a usar
	 */
	private JnpcTask.Patrol starvingPatrolTask() {
		PatrolBehavior patrol = this.currentPatrol();
		if (patrol != null) {
			return new JnpcTask.Patrol(patrol.radius(), patrol.mode());
		}
		return new JnpcTask.Patrol(IStillHereConfig.patrolDefaultRadius(), null);
	}

	/**
	 * A primeira linha "caçar" do livro, se houver. Com fome, ela passa na frente das plantas de
	 * comida (decisão do usuário na Fase 3).
	 *
	 * @return a tarefa, ou {@code null}
	 */
	private @Nullable JnpcTask.Hunt firstHuntTask() {
		for (JnpcTask task : this.tasks) {
			if (task instanceof JnpcTask.Hunt hunt) {
				return hunt;
			}
		}
		return null;
	}

	/**
	 * Fim do "sem comida" (chamado pelo StarvingBehavior): pede ao JnpcManager a saída de vez, com a
	 * frase dramática no chat. Feita no fim do tick do servidor, como a viagem para casa.
	 */
	void leaveForStarvation() {
		this.stopBreaking();
		this.combat.clear();
		this.navigator().stop();
		JnpcManager.requestStarvationLeave(this.jnpc);
	}

	/**
	 * A patrulha em andamento: a da tarefa "patrulhar" ou a do "sem comida" (enquanto patrulha).
	 * O combate usa para saber se ataca invasores (patrulha ativa) e o raio da patrulha.
	 *
	 * @return a patrulha, ou {@code null} se o JNPC não está patrulhando
	 */
	public @Nullable PatrolBehavior currentPatrol() {
		// Segue a cadeia "trabalho de dentro -> quem ele retoma" (corte de árvore -> replantio ->
		// patrulha). O limite de passos só protege contra uma cadeia circular por engano.
		JnpcBehavior current = this.behavior;
		for (int step = 0; current != null && step < MAX_RESUME_CHAIN; step++) {
			if (current instanceof PatrolBehavior patrol) {
				return patrol;
			}
			if (current instanceof StarvingBehavior starving) {
				return starving.workload() != Workload.NONE ? starving.patrol() : null;
			}
			current = current.resumesTo();
		}
		return null;
	}

	/**
	 * Quanto o que o JNPC está fazendo agora o cansa (para o custo de fome).
	 * Lutar conta como atividade pesada (DESIGN.md: "Ações ativas... custam como minerar"); fugir
	 * de pillagers é andar; fora disso, vale o peso do comportamento.
	 *
	 * @return o peso
	 */
	Workload workload() {
		if (this.combat.isActive()) {
			return Workload.WORK;
		}
		if (this.raiders.isFleeing()) {
			return Workload.LIGHT;
		}
		if (this.breaker.isBusy()) {
			return Workload.WORK; // quebrar bloco cansa como minerar, seja qual for a tarefa
		}
		return this.behavior != null ? this.behavior.workload() : Workload.NONE;
	}

	/**
	 * O jogador real (não JNPC, não espectador) mais perto, na mesma dimensão e dentro de
	 * patrol.nearby_player_distance. Usado para decidir se o JNPC pode sumir sem ninguém ver.
	 *
	 * @return o jogador, ou {@code null} se não há ninguém por perto
	 */
	public @Nullable ServerPlayer nearestRealPlayer() {
		double limit = IStillHereConfig.PATROL_NEARBY_PLAYER_DISTANCE.get();
		ServerPlayer nearest = null;
		double best = limit * limit;
		for (ServerPlayer player : this.jnpc.level().players()) {
			if (player instanceof JnpcPlayer || player.isSpectator()) {
				continue;
			}
			double distance = player.distanceToSqr(this.jnpc);
			if (distance <= best) {
				best = distance;
				nearest = player;
			}
		}
		return nearest;
	}

	/**
	 * Monta o comportamento de uma tarefa, ou devolve {@code null} se ela não pode começar agora.
	 *
	 * @param task  a tarefa
	 * @param index a linha do livro (a expedição grava a linha no andamento)
	 * @return o comportamento, ou {@code null}
	 */
	private @Nullable JnpcBehavior createBehavior(JnpcTask task, int index) {
		// "switch" com "pattern matching": cada "case" já dá a tarefa com o tipo certo.
		return switch (task) {
			case JnpcTask.Patrol patrol -> new PatrolBehavior(patrol);
			case JnpcTask.Follow follow -> FollowBehavior.tryStart(this, follow.targetName());
			case JnpcTask.Gather gather -> GatherBehavior.tryStart(this, gather);
			case JnpcTask.Hunt hunt -> new HuntBehavior(hunt);
			case JnpcTask.Expedition expedition -> ExpeditionBehavior.tryStart(this, index, expedition);
		};
	}

	/**
	 * Troca a tarefa atual e grava o número na ficha (para reinícios).
	 *
	 * @param index número da linha
	 */
	private void setTaskIndex(int index) {
		if (this.taskIndex != index) {
			this.taskIndex = index;
			JnpcManager.saveTaskIndex(this.jnpc, index);
		}
	}

	// ------------------------------------------------------------------------------------------
	// Chamados pelo JnpcPlayer e pelo JnpcManager
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se o cérebro tem algo a fazer (e o JNPC precisa rodar a física).
	 *
	 * @return {@code true} se há um comportamento em execução ou uma luta
	 */
	public boolean isActive() {
		return this.behavior != null || this.combat.isActive() || this.raiders.isFleeing() || this.debugBreaking;
	}

	/**
	 * Roda o comportamento atual. Chamado pelo JnpcPlayer a cada tick, antes do navegador e da física.
	 */
	public void tick() {
		// A fome vem primeiro: cobra o custo da atividade deste tick e, sem comida, troca a tarefa
		// antes de o comportamento rodar.
		this.hunger.tick(this);
		// Ordem: fuga de pillagers e saída de vila (vêm antes de tudo); poções (um arremesso ocupa o
		// tick inteiro); combate (com um inimigo, ele controla o JNPC); por fim a tarefa. O primeiro
		// que "assume" o tick encerra a lista ("||" do Java para no primeiro verdadeiro).
		// Torre de blocos de um comportamento que não é mais o atual (troca de tarefa, fome, viagem):
		// desfeita na hora (ver PillarClimb). Vem antes de tudo, para o JNPC não ficar lá em cima.
		if (this.pillar.isActive() && this.pillar.owner() != this.behavior) {
			this.pillar.abort("a tarefa mudou");
		}
		// O mesmo para a escada caracol: o JNPC é posto no chão, na entrada do tronco.
		if (this.spiral.isActive() && this.spiral.owner() != this.behavior) {
			this.spiral.abort("a tarefa mudou");
		}
		// A ponte só para (os blocos postos ficam: o JNPC pode estar em cima deles).
		if (this.bridge.isActive() && this.bridge.owner() != this.behavior) {
			this.bridge.stop("a tarefa mudou");
		}
		boolean handled = this.raiders.tick() || this.potions.tick() || this.combat.tick();
		if (handled) {
			// Luta, poção ou fuga: solta o bloco (o progresso da quebra se perde, como num jogador) e
			// desfaz a torre (lutar em cima dela faria o JNPC cair).
			this.stopBreaking();
			this.pillar.abort("luta, poção ou fuga");
			this.spiral.abort("luta, poção ou fuga");
			this.bridge.stop("luta, poção ou fuga");
			this.bridge.releaseCrouch(); // também no meio da desmontagem (BridgeCleanupBehavior)
		} else if (this.debugBreaking) {
			this.tickDebugBreak();
		} else if (this.behavior != null) {
			this.behavior.tick(this);
		}
		// A quebra avança depois do comportamento, que pode ter acabado de pedir um bloco novo.
		this.breaker.tick();
		// Sem bloco em quebra, a ferramenta tirada de um cinto (ToolBelt) volta para ele. Barato quando
		// não há nenhuma emprestada (só olha um mapa).
		if (!this.breaker.isBusy()) {
			ToolContainers.returnBorrowed(this.jnpc);
		}
		// Por último, com o caminho do tick já decidido: com Mau Presságio, não entra em vila.
		this.raiders.guardVillageBorder();
		this.logActionChange();
	}

	/**
	 * A última ação anotada no log do radar (ver logActionChange). Só na memória: um JNPC recém-criado
	 * anota a primeira ação dele.
	 */
	private String lastActionKey = "";

	/** A ação nova ainda em espera (ver logActionChange) e há quantos ticks ela não muda. */
	private String pendingActionKey = "";
	private int pendingActionTicks;

	/**
	 * Quantos ticks uma ação nova precisa durar para entrar no log do radar. 20 ticks = 1 s: ao escolher a
	 * tarefa, o JNPC às vezes passa por duas ou três ações no mesmo segundo (patrulha → árvore → folhas),
	 * e cada uma viraria uma linha sem valor.
	 */
	private static final int ACTION_LOG_STABLE_TICKS = 20;

	/**
	 * Anota no log do radar (ActivityLog) quando o JNPC muda de ação: começa a lutar, foge, troca de
	 * tarefa, vai guardar a bolsa, volta para casa...
	 *
	 * <p>A "chave" da ação é o texto do describe sem os números e sem o que vem entre parênteses: assim
	 * "patrulhando (raio 8, 3 colhidas)" e "patrulhando (raio 8, 4 colhidas)" são a mesma ação, e o
	 * log não ganha uma linha a cada planta colhida (os itens já aparecem como "coletou"). A ação nova só
	 * entra depois de durar ACTION_LOG_STABLE_TICKS.
	 */
	private void logActionChange() {
		String fight = this.raiders.describe() != null ? this.raiders.describe() : this.combat.describe();
		String text = fight != null ? fight : this.behavior != null ? this.behavior.describe() : "parado";
		String key = text.replaceAll("\\(.*\\)", "").replaceAll("\\d+", "#").trim();
		if (key.equals(this.lastActionKey)) {
			this.pendingActionKey = "";
			return;
		}
		if (!key.equals(this.pendingActionKey)) {
			this.pendingActionKey = key;
			this.pendingActionTicks = 0;
			return;
		}
		if (++this.pendingActionTicks >= ACTION_LOG_STABLE_TICKS) {
			this.lastActionKey = key;
			this.pendingActionKey = "";
			dev.istillhere.jnpc.ActivityLog.add(this.jnpc.getUUID(), "action:" + key, text);
		}
	}

	/**
	 * Repassa ao comportamento o aviso "um jogador real trocou de dimensão".
	 *
	 * @param player      quem trocou
	 * @param origin      dimensão de origem
	 * @param destination dimensão de destino
	 */
	public void onPlayerChangedDimension(ServerPlayer player, ResourceKey<Level> origin, ResourceKey<Level> destination) {
		if (this.behavior != null) {
			this.behavior.onPlayerChangedDimension(this, player, origin, destination);
		}
	}

	/**
	 * O próprio JNPC trocou de dimensão: o caminho e a base antigos não valem mais.
	 */
	public void onSelfChangedDimension() {
		this.stopBreaking();
		this.pillar.abort("trocou de dimensão");
		this.spiral.abort("trocou de dimensão");
		this.navigator().stop();
		this.home = null;
		if (this.behavior != null) {
			this.behavior.onSelfChangedDimension(this);
		}
	}

	/**
	 * Texto para o /istillhere list.
	 *
	 * @return o que o JNPC está fazendo
	 */
	public String describe() {
		String task = this.behavior != null ? this.behavior.describe() : "parado";
		String fight = this.raiders.describe() != null ? this.raiders.describe() : this.combat.describe();
		String doing = fight != null ? fight + " (" + task + ")" : task;
		String fullBag = this.isFullBagMode() ? ", sem onde guardar a bolsa há " + (long) this.fullBagMinutes() + " min" : "";
		return doing + ", " + this.hunger.describe() + fullBag;
	}

	// ------------------------------------------------------------------------------------------
	// Bolsa cheia na patrulha (etapa 6c)
	// ------------------------------------------------------------------------------------------

	/**
	 * Devolve o relógio da bolsa cheia gravado na ficha (chamado pelo JnpcManager ao criar o JNPC,
	 * antes de resumeAt).
	 *
	 * @param ticks o valor da ficha
	 */
	public void restoreFullBagTicks(double ticks) {
		this.fullBagTicks = ticks;
	}

	/**
	 * Tempo de trabalho da patrulha longe que ainda falta aplicar no mundo (Fase 4, etapa 6c), em ticks.
	 * Dado pelo JnpcManager quando o JNPC volta ao mundo e gasto pela patrulha (FarCatchUp). Só na
	 * memória: num reinício no meio, o resto se perde (como o trabalho de um JNPC parado).
	 */
	private double farCatchUpTicks;

	/**
	 * Entrega o tempo de trabalho da patrulha longe a aplicar (chamado pelo JnpcManager ao criar o JNPC).
	 *
	 * @param ticks o tempo (FarClock.Result.taskTicks)
	 */
	public void setFarCatchUpTicks(double ticks) {
		this.farCatchUpTicks = Math.max(0.0, ticks);
	}

	/** @return o tempo de trabalho longe que ainda falta aplicar, em ticks (0 = nada) */
	public double farCatchUpTicks() {
		return this.farCatchUpTicks;
	}

	/**
	 * Gasta parte do tempo de trabalho longe (FarCatchUp).
	 *
	 * @param ticks quanto gastar
	 */
	public void spendFarCatchUpTicks(double ticks) {
		this.farCatchUpTicks = Math.max(0.0, this.farCatchUpTicks - ticks);
	}

	/**
	 * @return {@code true} no modo bolsa cheia (só patrulha, sem colher)
	 */
	public boolean isFullBagMode() {
		return this.fullBagTicks >= 0.0;
	}

	/**
	 * Entra no modo bolsa cheia (o relógio começa do zero). Chamado pela patrulha quando a bolsa
	 * enche, ANTES de tentar o depósito: se o depósito falhar, a patrulha recomeça já nesse modo e não
	 * tenta de novo; se der certo, o DepositBehavior chama {@link #endFullBagMode}.
	 */
	void startFullBagMode() {
		if (this.isFullBagMode()) {
			return;
		}
		this.fullBagTicks = 0.0;
		JnpcManager.saveFullBagTicks(this.jnpc, this.fullBagTicks);
		IStillHere.LOGGER.info("JNPC of {}: expedition bag is full during patrol", this.jnpc.getPlainTextName());
	}

	/**
	 * Sai do modo bolsa cheia (a bolsa foi guardada no baú). Sem efeito fora do modo.
	 */
	void endFullBagMode() {
		if (!this.isFullBagMode()) {
			return;
		}
		this.fullBagTicks = NOT_FULL_BAG;
		JnpcManager.saveFullBagTicks(this.jnpc, this.fullBagTicks);
		IStillHere.LOGGER.info("JNPC of {}: expedition bag stored, back to normal patrol", this.jnpc.getPlainTextName());
	}

	/**
	 * Um tick no modo bolsa cheia (chamado pela patrulha): avança o relógio, grava na ficha a cada
	 * segundo e, passado patrol.full_bag_patrol_time, pede a saída de vez.
	 */
	void tickFullBagMode() {
		if (!this.isFullBagMode() || this.leavingWithFullBag) {
			return;
		}
		this.fullBagTicks++;
		if ((long) this.fullBagTicks % FULL_BAG_SAVE_INTERVAL == 0) {
			JnpcManager.saveFullBagTicks(this.jnpc, this.fullBagTicks);
		}
		if (this.fullBagMinutes() >= IStillHereConfig.PATROL_FULL_BAG_PATROL_TIME.get()) {
			this.leavingWithFullBag = true;
			this.stopBreaking();
			this.combat.clear();
			this.navigator().stop();
			// Número sem zeros sobrando: "15" em vez de "15.0"; "0.5" continua "0.5".
			String minutes = BigDecimal.valueOf(IStillHereConfig.PATROL_FULL_BAG_PATROL_TIME.get()).stripTrailingZeros().toPlainString();
			OwnerNotices.add(this.jnpc, "Seu personagem passou " + minutes
					+ " min com a bolsa de expedição cheia, sem onde guardá-la, e saiu do servidor. A bolsa foi entregue a você.");
			JnpcManager.requestFullBagLeave(this.jnpc);
		}
	}

	/**
	 * Diz se já passou o intervalo da caça consciente desde o último animal caçado.
	 *
	 * @return {@code true} se pode caçar agora
	 */
	public boolean isHuntReady() {
		return this.jnpc.level().getGameTime() >= this.nextHuntTime;
	}

	/**
	 * Um animal foi caçado: o próximo só depois de patrol.hunt_interval minutos (chamado pelo
	 * HuntWork).
	 */
	void startHuntInterval() {
		// Rendimento decrescente (Fase 5, etapa 4): o intervalo cresce com o cansaço da sessão (WorkPace).
		double fatigue = WorkPace.fatigueMultiplier(WorkPace.sessionTicks(this.jnpc, this.jnpc.level().getServer().overworld().getGameTime()));
		this.nextHuntTime = this.jnpc.level().getGameTime() + (long) (IStillHereConfig.PATROL_HUNT_INTERVAL.get() * TICKS_PER_MINUTE * fatigue);
		JnpcManager.saveHuntReadyAt(this.jnpc, this.nextHuntTime);
	}

	/**
	 * Devolve o fim do intervalo da caça gravado na ficha. Chamado pelo JnpcManager ao criar o JNPC.
	 *
	 * @param readyAt tick do jogo a partir do qual pode caçar (0 = já pode)
	 */
	public void restoreHuntReadyAt(long readyAt) {
		this.nextHuntTime = readyAt;
	}

	/**
	 * Minutos que faltam para o intervalo da caça acabar (para o /istillhere list).
	 *
	 * @return os minutos (0 se já pode caçar)
	 */
	public double huntWaitMinutes() {
		long left = this.nextHuntTime - this.jnpc.level().getGameTime();
		return left > 0 ? left / TICKS_PER_MINUTE : 0.0;
	}

	/**
	 * @return minutos no modo bolsa cheia (0 fora dele)
	 */
	public double fullBagMinutes() {
		return Math.max(0.0, this.fullBagTicks) / TICKS_PER_MINUTE;
	}

	// ------------------------------------------------------------------------------------------
	// Quebra de blocos
	// ------------------------------------------------------------------------------------------

	/**
	 * Cancela a quebra em andamento (normal ou de teste). Chamado em toda troca de tarefa, viagem,
	 * mudança de dimensão e quando o combate ou a fuga assumem o tick.
	 */
	private void stopBreaking() {
		this.breaker.cancel();
		if (this.debugBreaking) {
			this.debugBreaking = false;
			IStillHere.LOGGER.info("JNPC of {} debug break cancelled", this.jnpc.getPlainTextName());
		}
	}

	/**
	 * Começa uma quebra de teste (comando /istillhere debug break): o JNPC quebra um bloco só, do
	 * lugar onde está, e o resultado vai para o log quando terminar.
	 *
	 * @param pos o bloco
	 * @return {@code null} se começou; senão, o motivo da recusa (para o comando mostrar)
	 */
	public @Nullable String debugBreak(BlockPos pos) {
		this.breaker.cancel();
		if (!this.breaker.start(pos)) {
			return this.breaker.problem();
		}
		this.debugBreaking = true;
		return null;
	}

	/**
	 * Um tick da quebra de teste: quando o BlockBreaker termina, escreve o resultado no log e devolve
	 * o tick para a tarefa normal.
	 */
	private void tickDebugBreak() {
		if (this.breaker.isBusy()) {
			return;
		}
		this.debugBreaking = false;
		BlockBreaker.Outcome outcome = this.breaker.outcome();
		String detail = outcome == BlockBreaker.Outcome.FAILED ? " (" + this.breaker.problem() + ")" : "";
		IStillHere.LOGGER.info("JNPC of {} debug break at {}: {}{}", this.jnpc.getPlainTextName(),
				this.breaker.target() != null ? this.breaker.target().toShortString() : "?", outcome, detail);
	}

	/**
	 * Define a tarefa atual sem gravar (usado ao criar o JNPC, com o valor que já veio da ficha).
	 *
	 * @param index número da linha
	 */
	public void initTaskIndex(int index) {
		this.taskIndex = index;
	}
}
