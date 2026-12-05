/*
 * ARQUIVO: JnpcBrain.java
 * PAPEL NO MOD: o "cérebro" do JNPC. Guarda a lista de tarefas lida do livro, escolhe qual
 * executar pela prioridade e cuida das trocas: tarefa que não pode começar, desistência,
 * volta para casa.
 *
 * REGRAS DE PRIORIDADE (decididas na Fase 2):
 *  - A primeira linha do livro é a mais importante. O cérebro tenta a tarefa da posição atual;
 *    se ela não pode começar (ex.: "seguir Bob" com o Bob offline, longe ou em outra dimensão),
 *    passa para a próxima linha.
 *  - Tarefa abandonada (o JNPC desistiu de seguir) não é tentada de novo até o dono relogar:
 *    depois de voltar para casa, o JNPC continua da linha SEGUINTE.
 *  - Sem tarefa sobrando, o JNPC fica parado.
 *  - "Patrulhar" nunca termina sozinha, então as linhas abaixo dela só valem se ela não puder
 *    rodar (o que não acontece na Fase 2) — por isso o comum é patrulhar ficar por último.
 *  - "Minerar" e "coletar" (Fase 3) terminam sozinhas: sem nada mais ao alcance, com a bolsa
 *    cheia ou sem ferramenta, o JNPC passa para a linha seguinte.
 *
 * O ÍNDICE DA TAREFA É SALVO: a posição na lista vai para a ficha do JNPC (JnpcRecord.taskIndex)
 * sempre que muda, para que um reinício do servidor ou a viagem para casa continuem do mesmo ponto.
 *
 * FOME (Fase 3): o cérebro tem um JnpcHunger, que roda antes do comportamento a cada tick. Quando a
 * comida acaba, o JnpcHunger chama onStarving() e o cérebro troca tudo pelo StarvingBehavior, que
 * nunca mais é trocado por uma tarefa do livro (o JNPC não acha comida nesta fase).
 *
 * TROCA DE COMPORTAMENTO E QUEBRA: sempre que o comportamento muda (próxima tarefa, volta para
 * casa, sem comida), uma quebra de bloco em andamento é cancelada (breaker.cancel()). Senão o
 * JNPC continuaria batendo num bloco que a tarefa nova não pediu.
 *
 * CONEXÕES: criado e chamado por JnpcPlayer (tick); cria PatrolBehavior, FollowBehavior,
 * GatherBehavior, DepositBehavior, ReturnHomeBehavior e StarvingBehavior; tem o JnpcHunger; avisa o JnpcManager (índice salvo,
 * viagem para casa e saída por fome).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.task.JnpcTask;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Escolhe e executa as tarefas do JNPC.
 */
public class JnpcBrain {

	/** O JNPC dono deste cérebro. */
	private final JnpcPlayer jnpc;

	/** As tarefas do livro, na ordem de prioridade. */
	private final List<JnpcTask> tasks;

	/** As "pernas" do JNPC. */
	private final JnpcNavigator navigator;

	/** Posição atual na lista de tarefas (a tarefa que está rodando, ou a próxima a tentar). */
	private int taskIndex;

	/** O comportamento ativo, ou {@code null} se o JNPC está parado. */
	private @Nullable JnpcBehavior behavior;

	/** A base, calculada sob demanda e guardada (ver HomePoint sobre o custo do cálculo). */
	private @Nullable HomePoint home;

	/** A fome do JNPC: custo das tarefas, comer e "sem comida" (Fase 3). */
	private final JnpcHunger hunger;

	/** As "mãos": quebram blocos pelo caminho normal do jogador (Fase 3). */
	private final BlockBreaker breaker;

	/**
	 * {@code true} enquanto o JNPC quebra um bloco pedido pelo comando de teste
	 * (/istillhere debug break). Nesse tempo a tarefa do livro fica pausada e ele não anda.
	 */
	private boolean debugBreaking;

	/**
	 * {@code true} para o próximo depósito falhar de propósito (comando de teste
	 * /istillhere debug depositfail). Vale uma vez só.
	 */
	private boolean forceDepositFailure;

	/**
	 * @param jnpc  o JNPC
	 * @param tasks as tarefas lidas do livro
	 */
	public JnpcBrain(JnpcPlayer jnpc, List<JnpcTask> tasks) {
		this.jnpc = jnpc;
		this.tasks = List.copyOf(tasks);
		this.navigator = new JnpcNavigator(jnpc);
		this.hunger = new JnpcHunger(jnpc);
		this.breaker = new BlockBreaker(jnpc);
	}

	// ------------------------------------------------------------------------------------------
	// Acesso para os comportamentos
	// ------------------------------------------------------------------------------------------

	/** @return o JNPC */
	public JnpcPlayer jnpc() {
		return this.jnpc;
	}

	/** @return o navegador (as "pernas") */
	public JnpcNavigator navigator() {
		return this.navigator;
	}

	/** @return a base do JNPC (calculada na primeira chamada) */
	public HomePoint home() {
		if (this.home == null) {
			this.home = HomePoint.of(this.jnpc);
		}
		return this.home;
	}

	/** @return a fome do JNPC */
	public JnpcHunger hunger() {
		return this.hunger;
	}

	/** @return as "mãos" do JNPC */
	public BlockBreaker breaker() {
		return this.breaker;
	}

	/** @return a configuração do servidor */
	public IStillHereConfig config() {
		return IStillHereConfig.get();
	}

	/**
	 * Diz se há algum jogador REAL (não JNPC) por perto, na mesma dimensão.
	 * "Por perto" = até {@code nearbyPlayerDistance} blocos (config, padrão 48).
	 *
	 * @return o jogador real mais próximo dentro da distância, ou {@code null}
	 */
	public @Nullable ServerPlayer nearestRealPlayer() {
		double maxDistanceSqr = this.config().nearbyPlayerDistance * this.config().nearbyPlayerDistance;
		ServerPlayer nearest = null;
		double nearestSqr = Double.MAX_VALUE;
		for (ServerPlayer player : this.jnpc.level().players()) {
			if (player instanceof JnpcPlayer || player.isSpectator()) {
				continue;
			}
			double distanceSqr = player.distanceToSqr(this.jnpc);
			if (distanceSqr <= maxDistanceSqr && distanceSqr < nearestSqr) {
				nearest = player;
				nearestSqr = distanceSqr;
			}
		}
		return nearest;
	}

	/**
	 * Manda uma "fala" do JNPC para um jogador, no formato do chat: "&lt;Alice&gt; texto".
	 * Só o jogador indicado vê a mensagem.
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
	 * Começa (ou retoma) a lista de tarefas a partir de uma posição. Tenta cada tarefa, na ordem,
	 * até achar uma que possa começar agora. Se nenhuma puder, o JNPC fica parado.
	 *
	 * @param index a posição na lista (0 = primeira linha do livro)
	 */
	public void resumeAt(int index) {
		this.navigator.stop();
		this.breaker.cancel();
		this.home = null; // recalcula a base: o jogador pode ter mudado a cama de lugar
		if (this.hunger.isStarving()) {
			// Sem comida, as tarefas do livro não voltam (ex.: chegou em casa depois de patrulhar longe).
			this.behavior = new StarvingBehavior(this.config().defaultPatrolRadius);
			return;
		}
		for (int i = Math.max(0, index); i < this.tasks.size(); i++) {
			JnpcBehavior candidate = this.createBehavior(this.tasks.get(i));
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
	 * A tarefa atual foi abandonada (ex.: o JNPC desistiu de seguir). O JNPC volta para casa e,
	 * chegando lá, continua da próxima linha do livro.
	 */
	public void abandonTask() {
		this.goHome(this.taskIndex + 1);
	}

	/**
	 * Troca o comportamento por "voltar para casa".
	 *
	 * @param resumeIndex a posição da lista por onde continuar depois de chegar
	 */
	public void goHome(int resumeIndex) {
		this.navigator.stop();
		this.breaker.cancel();
		this.home = null;
		this.setTaskIndex(resumeIndex);
		this.behavior = new ReturnHomeBehavior(resumeIndex);
		IStillHere.LOGGER.info("JNPC of {} is going home", this.jnpc.getPlainTextName());
	}

	/**
	 * Pede ao JnpcManager a "viagem para casa": o JNPC sai do mundo e reaparece na base mais tarde.
	 * A saída acontece no fim do tick do servidor (nunca no meio do tick do próprio JNPC).
	 *
	 * @param resumeIndex a posição da lista por onde continuar quando ele reaparecer
	 */
	public void travelHome(int resumeIndex) {
		this.navigator.stop();
		this.breaker.cancel();
		this.setTaskIndex(resumeIndex);
		this.behavior = null;
		JnpcManager.requestTravelHome(this.jnpc, resumeIndex);
	}

	/**
	 * A comida acabou (chamado pelo JnpcHunger). Troca a tarefa atual pelo StarvingBehavior:
	 * patrulha em volta da base, depois fica parado e por fim sai do servidor.
	 *
	 * <p>A linha do livro NÃO muda na ficha: se o servidor reiniciar, o JNPC volta, percebe de novo
	 * que não tem comida e recomeça o "sem comida" (o relógio não é salvo).
	 */
	void onStarving() {
		this.navigator.stop();
		this.breaker.cancel();
		this.home = null;
		this.behavior = new StarvingBehavior(this.config().defaultPatrolRadius);
	}

	/**
	 * Fim do "sem comida": pede ao JnpcManager que tire o JNPC do servidor de vez. A saída
	 * acontece no fim do tick do servidor (nunca no meio do tick do próprio JNPC).
	 */
	void leaveForStarvation() {
		this.navigator.stop();
		this.breaker.cancel();
		this.behavior = null;
		JnpcManager.requestStarvationLeave(this.jnpc);
	}

	/**
	 * Leva a bolsa ao Baú de Expedição e depois continua a lista de tarefas (Fase 3).
	 *
	 * <p>Sem Baú de Expedição escolhido no livro, ou com a bolsa sem itens, não há o que levar: o
	 * JNPC vai direto para a linha certa (a de falha, se a bolsa tem itens; a de sucesso, se não).
	 *
	 * @param successIndex linha por onde continuar se guardar tudo
	 * @param failIndex    linha por onde continuar se não conseguir guardar
	 */
	public void depositThen(int successIndex, int failIndex) {
		boolean hasItems = !ExpeditionBag.of(this.jnpc).items().isEmpty();
		// O baú é lido do livro na hora: o livro está no inventário do JNPC desde o logout.
		Optional<GlobalPos> chest = ToDoListBook.findExpeditionChest(this.jnpc);
		if (!hasItems || chest.isEmpty()) {
			this.resumeAt(hasItems ? failIndex : successIndex);
			return;
		}
		this.navigator.stop();
		this.breaker.cancel();
		this.behavior = new DepositBehavior(chest.get(), successIndex, failIndex);
		IStillHere.LOGGER.info("JNPC of {} is taking the expedition bag to the chest at {}", this.jnpc.getPlainTextName(),
				chest.get().pos().toShortString());
	}

	/** Comando de teste: o próximo depósito vai falhar de propósito (uma vez). */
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
	 * @return o peso do comportamento atual, para o custo de fome (parado = sem custo)
	 */
	Workload workload() {
		return this.behavior != null ? this.behavior.workload() : Workload.NONE;
	}

	/**
	 * Cria o comportamento de uma tarefa, se ela puder começar agora.
	 *
	 * @param task a tarefa
	 * @return o comportamento, ou {@code null} se a tarefa não pode começar
	 */
	private @Nullable JnpcBehavior createBehavior(JnpcTask task) {
		// "switch" com "pattern matching": cada "case" já dá a tarefa com o tipo certo.
		return switch (task) {
			case JnpcTask.Patrol patrol -> new PatrolBehavior(patrol.radius());
			case JnpcTask.Follow follow -> FollowBehavior.tryStart(this, follow.targetName());
			case JnpcTask.Gather gather -> GatherBehavior.tryStart(this, gather);
		};
	}

	/**
	 * Muda a posição na lista e a grava na ficha do JNPC (para reinícios e viagem).
	 *
	 * @param index a nova posição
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
	 * Roda a cada tick, antes da física: a fome cobra o custo e o JNPC come; o comportamento decide
	 * o destino e o navegador aperta as "teclas".
	 */
	public void tick() {
		// A fome vem primeiro: se a comida acabar neste tick, o comportamento já é o de "sem comida".
		this.hunger.tick(this);
		if (this.debugBreaking) {
			this.tickDebugBreak();
			return;
		}
		if (this.behavior != null) {
			this.behavior.tick(this);
		}
		this.navigator.tick();
		this.breaker.tick();
	}

	/**
	 * Comando de teste: o JNPC para onde está e quebra um bloco ao alcance. A tarefa do livro
	 * fica pausada até a quebra terminar (o resultado vai para o log).
	 *
	 * @param pos o bloco
	 * @return {@code true} se começou; {@code false} se não dá (motivo em breaker().problem())
	 */
	public boolean debugBreak(BlockPos pos) {
		this.navigator.stop();
		if (!this.breaker.start(pos)) {
			return false;
		}
		this.debugBreaking = true;
		this.tickDebugBreak();
		return true;
	}

	/** Um tick da quebra de teste; ao terminar, escreve o resultado no log e volta à tarefa. */
	private void tickDebugBreak() {
		this.breaker.tick();
		this.navigator.tick();
		if (this.breaker.isBusy()) {
			return;
		}
		this.debugBreaking = false;
		IStillHere.LOGGER.info("JNPC of {} debug break at {}: {}{}", this.jnpc.getPlainTextName(),
				this.breaker.target() != null ? this.breaker.target().toShortString() : "?",
				this.breaker.outcome(), this.breaker.problem().isEmpty() ? "" : " (" + this.breaker.problem() + ")");
	}

	/**
	 * Repassa ao comportamento ativo a troca de dimensão de um jogador real.
	 *
	 * @param player      o jogador
	 * @param origin      de onde saiu
	 * @param destination para onde foi
	 */
	public void onPlayerChangedDimension(ServerPlayer player, ResourceKey<Level> origin, ResourceKey<Level> destination) {
		if (this.behavior != null) {
			this.behavior.onPlayerChangedDimension(this, player, origin, destination);
		}
	}

	/** O próprio JNPC atravessou um portal. */
	public void onSelfChangedDimension() {
		this.navigator.stop();
		this.breaker.cancel();
		this.home = null;
		if (this.behavior != null) {
			this.behavior.onSelfChangedDimension(this);
		}
	}

	/** @return o estado em palavras, para o /istillhere list */
	public String describe() {
		return this.behavior != null ? this.behavior.describe() : "parado";
	}

	/** @return a posição atual na lista de tarefas */
	public int taskIndex() {
		return this.taskIndex;
	}

	/**
	 * Define a posição inicial sem gravar (usado logo ao criar, com o valor que veio da ficha).
	 *
	 * @param index a posição lida da ficha
	 */
	public void initTaskIndex(int index) {
		this.taskIndex = index;
	}
}
