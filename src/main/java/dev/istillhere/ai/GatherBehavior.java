/*
 * GatherBehavior.java: as tarefas "minerar <alvo> [raio]" e "coletar <alvo> [raio]". O JNPC procura
 * em volta da base os blocos da tag pedida, anda até cada um e o quebra pelo caminho normal do
 * jogador (BlockBreaker). O que cai vai para a bolsa de expedição (ExpeditionBag.onBlockDrops).
 *
 * REGRAS (DESIGN.md, "Regras de minerar e coletar"):
 *  - Centro na base (HomePoint); o JNPC examina um cubo com o raio da tarefa (também para cima e
 *    para baixo).
 *  - SEM TÚNEIS: só vale um bloco que tenha uma face aberta (vizinho sem colisão e sem líquido) e
 *    que o JNPC consiga ver de onde está, como um jogador. Ele nunca quebra um bloco só para chegar
 *    a outro. Quando um bloco sai, os vizinhos que ficaram à mostra (o resto do veio de minério, o
 *    tronco de cima) entram na lista.
 *  - ÁRVORES NATURAIS: um tronco (tag minecraft:logs) só vale se estiver ligado, por outros troncos,
 *    a folhas naturais. Folhas que nasceram com a árvore têm a propriedade "persistent=false";
 *    folhas colocadas por um jogador têm "persistent=true". Assim casas de madeira e "árvores feitas
 *    à mão" ficam de fora. Caules do Nether não estão na tag minecraft:logs, então nunca contam.
 *  - Sem ferramenta adequada para nenhum bloco da tag, a tarefa não começa (tryStart). Se a
 *    ferramenta chegar ao limite de durabilidade no meio, a tarefa acaba.
 *  - Bolsa cheia: leva a bolsa ao Baú de Expedição e continua esta mesma tarefa; sem baú (ou se o
 *    depósito falhar), passa para a próxima linha do livro (JnpcBrain.depositThen).
 *  - Nada mais ao alcance (ou sem ferramenta): a tarefa acaba; o JNPC leva a bolsa ao Baú de
 *    Expedição, se houver, e passa para a próxima linha do livro.
 *  - Bloco recusado (área protegida, claim), inalcançável ou que não deu para ver: é anotado e não
 *    é tentado de novo enquanto esta tarefa durar.
 *  - Longe demais da base ou em outra dimensão: viagem para casa (igual à patrulha).
 *
 * SEGURANÇA: o JNPC não quebra um bloco encostado em lava (a lava poderia escorrer para cima dele).
 * Ele também não carrega chunks: só examina blocos de chunks que já estão carregados.
 *
 * COMPATIBILIDADE (mods tipo "Tree Capitator", que derrubam a árvore inteira, ou mods em que é
 * preciso golpear várias vezes): o JNPC sempre confere o bloco de novo antes de quebrar e antes de
 * contar como quebrado, então troncos que sumiram sozinhos só saem da lista.
 *
 * CONEXÕES: criado pelo JnpcBrain (tarefa JnpcTask.Gather); usa BlockBreaker, JnpcNavigator,
 * HomePoint e ExpeditionBag; ao acabar ou com a bolsa cheia chama JnpcBrain.depositThen.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.task.JnpcTask;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Comportamento de minerar/coletar.
 */
public class GatherBehavior implements JnpcBehavior {

	/**
	 * Quantos blocos o JNPC examina por tick na busca. 4096 = um cubo de 16x16x16. Um raio 16 (cubo de
	 * 33 blocos de lado, uns 36 mil blocos) leva uns 9 ticks; o raio máximo padrão, 32, uns 67 ticks
	 * (3 s). Número maior = busca mais rápida, mas cada tick do servidor fica mais pesado.
	 */
	private static final int SCAN_BLOCKS_PER_TICK = 4096;

	/**
	 * Maior árvore (em troncos) que o teste de "árvore natural" examina. Uma árvore gigante da selva
	 * tem uns 100 troncos. Mais que isto é tratado como construção (não natural), o que também limita
	 * o custo do teste.
	 */
	private static final int MAX_TREE_LOGS = 256;

	/** Distância (blocos) até o ponto de chegada que o navegador aceita como "chegou". */
	private static final int APPROACH_ACCURACY = 2;

	/** Tempo máximo (ticks) tentando chegar a um bloco antes de desistir dele. 600 ticks = 30 s. */
	private static final int TARGET_TIMEOUT_TICKS = 600;

	/**
	 * Quantas vezes o JNPC refaz o caminho até o mesmo bloco quando o navegador para antes de chegar
	 * (uma luta no meio do caminho, por exemplo, para o navegador). Depois disso, desiste do bloco.
	 */
	private static final int MAX_REPATHS = 3;

	/**
	 * Quanto o ponto mirado entra na face do bloco, na conferência "consigo ver o bloco?". 0,45 =
	 * quase no centro da face, mas ainda dentro do bloco (0,5 seria a superfície exata, e o raio às
	 * vezes pararia antes por imprecisão de conta).
	 */
	private static final double FACE_AIM_OFFSET = 0.45;

	/** As faces vizinhas, com as laterais primeiro: ao escolher onde ficar, ao lado é melhor que em cima. */
	private static final Direction[] APPROACH_ORDER = {
			Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP, Direction.DOWN};

	/** O que o JNPC está fazendo agora. */
	private enum Phase {
		/** Escolhendo o próximo bloco (ou buscando, se a lista estiver vazia). */
		CHOOSING,
		/** Andando até o bloco escolhido. */
		WALKING,
		/** Quebrando o bloco escolhido. */
		BREAKING
	}

	/** A tarefa do livro (alvo, tag e raio). */
	private final JnpcTask.Gather task;

	/** Fase atual. */
	private Phase phase = Phase.CHOOSING;

	/** Blocos achados na busca que ainda podem valer (são conferidos de novo antes do uso). */
	private final List<BlockPos> candidates = new ArrayList<>();

	/** Blocos que deram errado (recusados, inalcançáveis). Não são tentados de novo nesta tarefa. */
	private final Set<BlockPos> skipped = new HashSet<>();

	/** Troncos já confirmados como de árvore natural (vale até a próxima busca). */
	private final Set<BlockPos> naturalLogs = new HashSet<>();

	/** Troncos já confirmados como de construção (vale até a próxima busca). */
	private final Set<BlockPos> builtLogs = new HashSet<>();

	/** O bloco escolhido agora, ou {@code null}. */
	private @Nullable BlockPos target;

	/** Onde o JNPC tenta ficar para quebrar o bloco escolhido. */
	private @Nullable BlockPos standPoint;

	/** Ticks gastos tentando chegar ao bloco escolhido. */
	private int walkTicks;

	/** Quantas vezes o caminho até o bloco escolhido foi refeito. */
	private int repaths;

	/** Quantos blocos o JNPC já quebrou nesta tarefa (mostrado no /istillhere list). */
	private int brokenCount;

	// --- Estado da busca (feita aos poucos, SCAN_BLOCKS_PER_TICK por tick) ---

	/** {@code true} enquanto uma busca está em andamento. */
	private boolean scanning;

	/** {@code true} se a última busca já terminou e não achou nada (então a tarefa acaba). */
	private boolean lastScanEmpty;

	/** Canto mínimo e máximo do cubo da busca, fixados no começo de cada busca. */
	private int minX, minY, minZ, maxX, maxY, maxZ;

	/** Próxima posição a examinar na busca (o "cursor"). */
	private int cursorX, cursorY, cursorZ;

	/**
	 * Cria o comportamento (use {@link #tryStart}, que confere se dá para começar).
	 *
	 * @param task a tarefa do livro
	 */
	private GatherBehavior(JnpcTask.Gather task) {
		this.task = task;
	}

	/**
	 * Tenta começar a tarefa. Ela não começa se o JNPC não tem ferramenta para nenhum bloco da tag
	 * ou se a bolsa já está cheia (nesses casos o cérebro passa para a próxima linha do livro).
	 *
	 * @param brain o cérebro
	 * @param task  a tarefa
	 * @return o comportamento, ou {@code null} se não pode começar
	 */
	static @Nullable GatherBehavior tryStart(JnpcBrain brain, JnpcTask.Gather task) {
		JnpcPlayer jnpc = brain.jnpc();
		if (ExpeditionBag.of(jnpc).isFull()) {
			IStillHere.LOGGER.info("JNPC of {} cannot start \"{}\": expedition bag is full", jnpc.getPlainTextName(), task.describe());
			return null;
		}
		if (!hasToolForTag(jnpc, task)) {
			IStillHere.LOGGER.info("JNPC of {} cannot start \"{}\": no suitable tool", jnpc.getPlainTextName(), task.describe());
			return null;
		}
		return new GatherBehavior(task);
	}

	/**
	 * Um tick da tarefa (chamado pelo cérebro a cada tick): confere a distância da base e roda a fase
	 * atual (escolhendo, andando ou quebrando).
	 *
	 * @param brain o cérebro
	 */
	@Override
	public void tick(JnpcBrain brain) {
		// Longe demais ou em outra dimensão: viagem para casa, continuando esta mesma tarefa depois.
		if (brain.home().horizontalDistanceTo(brain.jnpc()) > IStillHereConfig.PATROL_HOME_WALK_DISTANCE.get()) {
			brain.goHome(brain.taskIndex());
			return;
		}
		switch (this.phase) {
			case BREAKING -> this.tickBreaking(brain);
			case WALKING -> this.tickWalking(brain);
			case CHOOSING -> this.tickChoosing(brain);
		}
	}

	// ------------------------------------------------------------------------------------------
	// Fases
	// ------------------------------------------------------------------------------------------

	/**
	 * Quebrando: espera o BlockBreaker terminar e decide o que fazer com o resultado.
	 *
	 * @param brain o cérebro
	 */
	private void tickBreaking(JnpcBrain brain) {
		BlockBreaker breaker = brain.breaker();
		if (breaker.isBusy() || this.target == null) {
			return;
		}
		BlockPos done = this.target;
		this.target = null;
		this.phase = Phase.CHOOSING;
		switch (breaker.outcome()) {
			case DONE -> {
				this.brokenCount++;
				this.addExposedNeighbors(brain, done);
				// Bolsa cheia depois deste bloco: esvazia no Baú de Expedição e volta a esta mesma
				// tarefa (linha atual); se não der para guardar, segue para a próxima linha.
				if (ExpeditionBag.of(brain.jnpc()).isFull()) {
					IStillHere.LOGGER.info("JNPC of {}: expedition bag is full during \"{}\" ({} block(s))",
							brain.jnpc().getPlainTextName(), this.task.describe(), this.brokenCount);
					brain.depositThen(brain.taskIndex(), brain.taskIndex() + 1);
				}
			}
			// Uma luta ou fuga interrompeu: o bloco volta para a lista e é tentado de novo.
			case CANCELLED -> this.candidates.add(done);
			default -> {
				// Falhou. Se foi por falta de ferramenta e não sobrou nenhuma para a tag, a tarefa acaba.
				if (!hasToolForTag(brain.jnpc(), this.task)) {
					this.finish(brain, "acabaram as ferramentas utilizáveis");
					return;
				}
				this.skip(brain, done, breaker.problem());
			}
		}
	}

	/**
	 * Andando: quando o bloco fica ao alcance e à vista, para e começa a quebrar. Se o caminho acabou
	 * sem chegar, refaz o caminho algumas vezes; se demorou demais, desiste do bloco.
	 *
	 * @param brain o cérebro
	 */
	private void tickWalking(JnpcBrain brain) {
		BlockPos pos = this.target;
		JnpcNavigator navigator = brain.navigator();
		if (pos == null || !this.isValid(brain, pos)) {
			// O bloco mudou no caminho (outro jogador quebrou, ou um mod de árvore derrubou tudo).
			navigator.stop();
			this.target = null;
			this.phase = Phase.CHOOSING;
			return;
		}
		if (this.canHit(brain.jnpc(), pos)) {
			navigator.stop();
			this.startBreaking(brain, pos);
			return;
		}
		this.walkTicks++;
		boolean stuck = !navigator.isMoving();
		if (stuck && this.repaths < MAX_REPATHS && this.standPoint != null
				&& navigator.moveTo(this.standPoint, APPROACH_ACCURACY, false)) {
			// O caminho parou antes (luta, porta, bloco que mudou): tenta de novo.
			this.repaths++;
			return;
		}
		if (stuck || this.walkTicks > TARGET_TIMEOUT_TICKS) {
			navigator.stop();
			this.skip(brain, pos, stuck ? "o caminho acabou antes de chegar" : "demorou demais para chegar");
			this.target = null;
			this.phase = Phase.CHOOSING;
		}
	}

	/**
	 * Escolhendo: pega o bloco válido mais próximo do JNPC. Lista vazia → busca nova; busca nova sem
	 * nada → a tarefa acaba.
	 *
	 * @param brain o cérebro
	 */
	private void tickChoosing(JnpcBrain brain) {
		if (this.scanning) {
			this.continueScan(brain);
			return; // a escolha fica para o próximo tick (a busca já usou o tempo deste)
		}
		BlockPos next = this.takeNearestCandidate(brain);
		if (next == null) {
			if (this.lastScanEmpty) {
				this.finish(brain, "não há mais nada ao alcance");
				return;
			}
			this.startScan(brain);
			return;
		}
		// Achou algo: a próxima busca vazia será a primeira, não a segunda seguida.
		this.lastScanEmpty = false;
		JnpcPlayer jnpc = brain.jnpc();
		if (this.canHit(jnpc, next)) {
			this.startBreaking(brain, next);
			return;
		}
		BlockPos standNear = this.approachPoint(jnpc.level(), next);
		if (standNear == null) {
			this.skip(brain, next, "nenhuma face aberta para chegar perto");
			return;
		}
		if (!brain.navigator().moveTo(standNear, APPROACH_ACCURACY, false)) {
			this.skip(brain, next, "sem caminho até " + standNear.toShortString());
			return;
		}
		this.target = next;
		this.standPoint = standNear;
		this.walkTicks = 0;
		this.repaths = 0;
		this.phase = Phase.WALKING;
	}

	/**
	 * Anota um bloco que deu errado: ele não é tentado de novo enquanto esta tarefa durar. O motivo
	 * vai para o log do servidor, para o host entender por que o JNPC deixou um bloco para trás.
	 *
	 * @param brain  o cérebro
	 * @param pos    o bloco
	 * @param reason o motivo, em português
	 */
	private void skip(JnpcBrain brain, BlockPos pos, String reason) {
		this.skipped.add(pos);
		IStillHere.LOGGER.info("JNPC of {} skipped block at {} during \"{}\": {} (JNPC at {})", brain.jnpc().getPlainTextName(),
				pos.toShortString(), this.task.describe(), reason, brain.jnpc().blockPosition().toShortString());
	}

	/**
	 * Começa a quebrar um bloco (o BlockBreaker escolhe e equipa a ferramenta).
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 */
	private void startBreaking(JnpcBrain brain, BlockPos pos) {
		this.target = pos;
		this.phase = Phase.BREAKING;
		// Se start() já falhar (ou o bloco quebrar na hora), tickBreaking trata no próximo tick,
		// porque o BlockBreaker não fica "ocupado".
		brain.breaker().start(pos);
	}

	/**
	 * Encerra a tarefa: leva a bolsa ao Baú de Expedição (se houver) e passa para a próxima linha do
	 * livro.
	 *
	 * @param brain  o cérebro
	 * @param reason o motivo, para o log
	 */
	private void finish(JnpcBrain brain, String reason) {
		IStillHere.LOGGER.info("JNPC of {} finished \"{}\" after {} block(s): {}", brain.jnpc().getPlainTextName(),
				this.task.describe(), this.brokenCount, reason);
		brain.depositThen(brain.taskIndex() + 1, brain.taskIndex() + 1);
	}

	// ------------------------------------------------------------------------------------------
	// Busca
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa uma busca nova no cubo em volta da base. Esquece a lista antiga e o teste de árvores (o
	 * mundo pode ter mudado), mas mantém os blocos que deram errado.
	 *
	 * @param brain o cérebro
	 */
	private void startScan(JnpcBrain brain) {
		BlockPos center = brain.home().blockPos();
		ServerLevel level = brain.jnpc().level();
		int radius = this.task.radius();
		this.minX = center.getX() - radius;
		this.maxX = center.getX() + radius;
		this.minZ = center.getZ() - radius;
		this.maxZ = center.getZ() + radius;
		// A altura fica dentro do mundo (getMinY/getMaxY: fundo e teto de construção da dimensão).
		this.minY = Math.max(level.getMinY(), center.getY() - radius);
		this.maxY = Math.min(level.getMaxY(), center.getY() + radius);
		this.cursorX = this.minX;
		this.cursorY = this.minY;
		this.cursorZ = this.minZ;
		this.candidates.clear();
		this.naturalLogs.clear();
		this.builtLogs.clear();
		this.scanning = true;
	}

	/**
	 * Examina mais um pedaço do cubo (SCAN_BLOCKS_PER_TICK blocos). Ao terminar o cubo, marca se a
	 * busca achou algo.
	 *
	 * <p>A ordem é x, depois z, depois y (de baixo para cima). A escolha do bloco não depende dessa
	 * ordem: ela sempre pega o mais perto do JNPC.
	 *
	 * @param brain o cérebro
	 */
	private void continueScan(JnpcBrain brain) {
		ServerLevel level = brain.jnpc().level();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int examined = 0; examined < SCAN_BLOCKS_PER_TICK; examined++) {
			if (this.cursorY > this.maxY) {
				this.scanning = false;
				this.lastScanEmpty = this.candidates.isEmpty();
				return;
			}
			pos.set(this.cursorX, this.cursorY, this.cursorZ);
			BlockState state = loadedState(level, pos);
			// Primeiro o teste barato (a tag); o completo só para quem passou.
			if (state != null && state.is(this.task.tag()) && this.isValid(brain, pos)) {
				this.candidates.add(pos.immutable());
			}
			// Avança o cursor: x, depois z, depois y.
			if (++this.cursorX > this.maxX) {
				this.cursorX = this.minX;
				if (++this.cursorZ > this.maxZ) {
					this.cursorZ = this.minZ;
					this.cursorY++;
				}
			}
		}
	}

	/**
	 * Tira da lista o bloco válido mais próximo do JNPC. Os que deixaram de valer são descartados.
	 *
	 * @param brain o cérebro
	 * @return o bloco, ou {@code null} se a lista acabou
	 */
	private @Nullable BlockPos takeNearestCandidate(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		while (!this.candidates.isEmpty()) {
			int bestIndex = 0;
			double bestDistance = Double.MAX_VALUE;
			for (int i = 0; i < this.candidates.size(); i++) {
				double distance = this.candidates.get(i).distToCenterSqr(jnpc.position());
				if (distance < bestDistance) {
					bestDistance = distance;
					bestIndex = i;
				}
			}
			BlockPos best = this.candidates.remove(bestIndex);
			if (this.isValid(brain, best)) {
				return best;
			}
		}
		return null;
	}

	/**
	 * Depois de quebrar um bloco, os vizinhos que ficaram à mostra (resto do veio, tronco de cima)
	 * entram na lista na hora, sem esperar uma busca nova.
	 *
	 * @param brain  o cérebro
	 * @param broken o bloco que acabou de sair
	 */
	private void addExposedNeighbors(JnpcBrain brain, BlockPos broken) {
		for (Direction direction : Direction.values()) {
			BlockPos neighbor = broken.relative(direction);
			if (!this.candidates.contains(neighbor) && this.isInsideArea(neighbor) && this.isValid(brain, neighbor)) {
				this.candidates.add(neighbor);
			}
		}
	}

	// ------------------------------------------------------------------------------------------
	// Regras de um bloco
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se um bloco vale para esta tarefa agora: é da tag, tem face aberta, não encosta em lava, o
	 * JNPC tem ferramenta para ele, não deu errado antes e, se for tronco, é de árvore natural.
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 * @return {@code true} se vale
	 */
	private boolean isValid(JnpcBrain brain, BlockPos pos) {
		ServerLevel level = brain.jnpc().level();
		BlockState state = loadedState(level, pos);
		if (state == null || !state.is(this.task.tag()) || this.skipped.contains(pos)) {
			return false;
		}
		boolean hasOpenFace = false;
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor == null) {
				return false; // na beira de um chunk descarregado: fica para depois
			}
			if (neighbor.getFluidState().is(FluidTags.LAVA)) {
				return false; // segurança: a lava poderia escorrer para o JNPC
			}
			if (isOpen(level, neighborPos, neighbor)) {
				hasOpenFace = true;
			}
		}
		if (!hasOpenFace || !BlockBreaker.canBreak(brain.jnpc(), state)) {
			return false;
		}
		return !state.is(BlockTags.LOGS) || this.isNaturalLog(level, pos);
	}

	/**
	 * Diz se um tronco faz parte de uma árvore natural: andando pelos troncos ligados a ele (inclusive
	 * na diagonal), algum encosta numa folha natural ({@code persistent=false}).
	 *
	 * <p>O resultado vale para todos os troncos visitados e fica guardado até a próxima busca, então
	 * cada árvore é examinada uma vez só.
	 *
	 * @param level o mundo
	 * @param start o tronco
	 * @return {@code true} se é de árvore natural
	 */
	private boolean isNaturalLog(ServerLevel level, BlockPos logPos) {
		// ARMADILHA: a busca passa uma posição "mutável" (o cursor, que muda a cada bloco). Guardada
		// num conjunto, ela mudaria lá dentro e estragaria o conjunto; por isso a cópia fixa.
		BlockPos start = logPos.immutable();
		if (this.naturalLogs.contains(start)) {
			return true;
		}
		if (this.builtLogs.contains(start)) {
			return false;
		}
		// Busca em largura (BFS): visita os troncos a partir do primeiro, vizinho por vizinho.
		Set<BlockPos> visited = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		visited.add(start);
		queue.add(start);
		boolean natural = false;
		while (!queue.isEmpty() && !natural && visited.size() <= MAX_TREE_LOGS) {
			BlockPos log = queue.poll();
			for (Direction direction : Direction.values()) {
				BlockState beside = loadedState(level, log.relative(direction));
				if (beside != null && isNaturalLeaves(beside)) {
					natural = true;
					break;
				}
			}
			// Troncos vizinhos, inclusive nas diagonais (galhos de acácia e carvalho escuro são tortos).
			for (BlockPos near : BlockPos.betweenClosed(log.offset(-1, -1, -1), log.offset(1, 1, 1))) {
				if (!visited.contains(near)) {
					BlockState nearState = loadedState(level, near);
					if (nearState != null && nearState.is(BlockTags.LOGS)) {
						BlockPos copy = near.immutable(); // betweenClosed reaproveita o mesmo objeto
						visited.add(copy);
						queue.add(copy);
					}
				}
			}
		}
		// Grande demais sem achar folha natural: tratado como construção (ver MAX_TREE_LOGS).
		(natural ? this.naturalLogs : this.builtLogs).addAll(visited);
		return natural;
	}

	/**
	 * Diz se um bloco é uma folha que nasceu com a árvore.
	 *
	 * @param state um bloco
	 * @return {@code true} se é folha natural (não colocada por jogador)
	 */
	private static boolean isNaturalLeaves(BlockState state) {
		return state.is(BlockTags.LEAVES) && state.hasProperty(LeavesBlock.PERSISTENT) && !state.getValue(LeavesBlock.PERSISTENT);
	}

	/**
	 * Uma posição "aberta": sem colisão (ar, grama, flores) e sem líquido. É por uma face aberta que o
	 * JNPC vê e alcança o bloco.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @param state o bloco nela
	 * @return {@code true} se é aberta
	 */
	private static boolean isOpen(ServerLevel level, BlockPos pos, BlockState state) {
		return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty();
	}

	/**
	 * Diz se o JNPC alcança o bloco com o braço e o vê por alguma face aberta, sem nada sólido no meio
	 * (como um jogador: não dá para quebrar através de uma parede).
	 *
	 * <p>RAYCAST (level.clip): o jogo traça uma linha reta dos olhos até um ponto e diz qual o primeiro
	 * bloco sólido no caminho. Se for o próprio alvo, o JNPC o vê.
	 *
	 * @param jnpc o JNPC
	 * @param pos  o bloco
	 * @return {@code true} se pode quebrar dali
	 */
	private boolean canHit(JnpcPlayer jnpc, BlockPos pos) {
		if (!jnpc.isWithinBlockInteractionRange(pos, 0.0)) {
			return false;
		}
		ServerLevel level = jnpc.level();
		Vec3 eyes = jnpc.getEyePosition();
		Vec3 center = Vec3.atCenterOf(pos);
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor == null || !isOpen(level, neighborPos, neighbor)) {
				continue;
			}
			Vec3 aim = center.add(direction.getStepX() * FACE_AIM_OFFSET, direction.getStepY() * FACE_AIM_OFFSET,
					direction.getStepZ() * FACE_AIM_OFFSET);
			// COLLIDER: só blocos com colisão param a linha (grama e flores não). Fluid.NONE: água não para.
			BlockHitResult hit = level.clip(new ClipContext(eyes, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, jnpc));
			if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Escolhe para onde andar para quebrar o bloco: a posição aberta vizinha dele (as laterais
	 * primeiro, ver APPROACH_ORDER).
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return a posição, ou {@code null} se nenhuma face está aberta
	 */
	private @Nullable BlockPos approachPoint(ServerLevel level, BlockPos pos) {
		for (Direction direction : APPROACH_ORDER) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor != null && isOpen(level, neighborPos, neighbor)) {
				return neighborPos;
			}
		}
		return null;
	}

	/**
	 * Diz se uma posição está dentro do cubo da busca atual.
	 *
	 * @param pos uma posição
	 * @return {@code true} se está dentro
	 */
	private boolean isInsideArea(BlockPos pos) {
		return pos.getX() >= this.minX && pos.getX() <= this.maxX && pos.getY() >= this.minY && pos.getY() <= this.maxY
				&& pos.getZ() >= this.minZ && pos.getZ() <= this.maxZ;
	}

	/**
	 * Lê um bloco só se o chunk dele já estiver carregado.
	 *
	 * <p>ARMADILHA: level.getBlockState num chunk descarregado faz o servidor CARREGAR (ou até gerar)
	 * o chunk na hora, o que trava o jogo. getChunkNow devolve {@code null} em vez disso.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @return o bloco, ou {@code null} se o chunk não está carregado
	 */
	private static @Nullable BlockState loadedState(ServerLevel level, BlockPos pos) {
		// ">> 4" divide por 16: o número do chunk (cada chunk tem 16x16 blocos).
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		return chunk == null ? null : chunk.getBlockState(pos);
	}

	// ------------------------------------------------------------------------------------------
	// Ferramentas
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se o JNPC tem ferramenta (ou mão, quando vale) para pelo menos um bloco da tag.
	 *
	 * @param jnpc o JNPC
	 * @param task a tarefa
	 * @return {@code true} se tem
	 */
	private static boolean hasToolForTag(JnpcPlayer jnpc, JnpcTask.Gather task) {
		for (Holder<Block> block : BuiltInRegistries.BLOCK.getTagOrEmpty(task.tag())) {
			if (BlockBreaker.canBreak(jnpc, block.value().defaultBlockState())) {
				return true;
			}
		}
		return false;
	}

	// ------------------------------------------------------------------------------------------
	// Informações
	// ------------------------------------------------------------------------------------------

	/**
	 * Minerar e coletar cansam mais (ver JnpcHunger).
	 *
	 * @return {@link Workload#WORK}
	 */
	@Override
	public Workload workload() {
		return Workload.WORK;
	}

	/**
	 * Texto para o /istillhere list, ex.: "minerando carvão (raio 16, 5 blocos)".
	 *
	 * @return a descrição
	 */
	@Override
	public String describe() {
		String doing = this.task.isMining() ? "minerando" : "coletando";
		return doing + " " + this.task.target() + " (raio " + this.task.radius() + ", " + this.brokenCount + " blocos)";
	}
}
