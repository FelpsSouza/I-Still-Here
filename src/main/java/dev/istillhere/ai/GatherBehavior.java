/*
 * GatherBehavior.java: as tarefas "minerar <alvo> [raio]" e "coletar <alvo> [raio]". O JNPC procura
 * em volta da base os blocos da tag pedida, anda até cada um e o quebra pelo caminho normal do
 * jogador (BlockBreaker). O que cai vai para a bolsa de expedição (ExpeditionBag.onBlockDrops).
 *
 * REGRAS (DESIGN.md, "Regras de minerar e coletar"):
 *  - Centro na base (HomePoint); o JNPC examina um cubo com o raio da tarefa (também para cima e
 *    para baixo).
 *  - SEM TÚNEIS: um bloco-alvo só vale se tiver uma face aberta (vizinho sem colisão e sem líquido)
 *    e o JNPC conseguir vê-lo de onde está, como um jogador. Quando um bloco sai, os vizinhos que
 *    ficaram à mostra (o resto do veio de minério, o tronco de cima) entram na lista.
 *  - EXCEÇÃO DOS BLOCOS DE ACESSO (decidida na Fase 3, config gather.access_blocks, padrão 2): o
 *    JNPC pode quebrar até N blocos de acesso só para chegar a:
 *      (1) um bloco ESCONDIDO de um veio JÁ COMEÇADO: depois de quebrar um bloco-alvo, os blocos
 *          da mesma tag em volta dele (inclusive na diagonal) que estão escondidos entram na lista
 *          de "veio escondido". Um minério isolado e escondido nunca é procurado (seria como ver
 *          através da pedra);
 *      (2) um TRONCO de árvore natural atrás de FOLHAS NATURAIS: se as folhas tapam a visão do
 *          tronco, ele quebra as folhas do caminho.
 *    Blocos de acesso são só os da tag i_still_here:jnpc_diggable (pedra, terra, netherrack...) e
 *    folhas naturais. O que eles soltam vai para a bolsa, como tudo que o JNPC quebra (forçando
 *    idas ao baú, como um jogador).
 *  - TRAVAS dos blocos de acesso: não abre caminho para lava nem água (nenhum vizinho com líquido),
 *    não quebra bloco com areia ou cascalho em cima (cairiam no JNPC), não quebra o chão em que
 *    está pisando, não abre buraco para uma caverna embaixo e não desce mais que 1 bloco abaixo dos
 *    pés (um poço mais fundo poderia prender o JNPC). O caminho também precisa terminar num lugar
 *    onde o JNPC caiba de pé e ficar numa altura que ele enxergue do chão (sem subir em nada).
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
 *    é tentado de novo enquanto esta tarefa durar. O motivo vai para o log do servidor.
 *  - Longe demais da base ou em outra dimensão: viagem para casa (igual à patrulha).
 *
 * SEGURANÇA: o JNPC não quebra um bloco-alvo encostado em lava nem com areia/cascalho em cima. Ele
 * também não carrega chunks: só examina blocos de chunks que já estão carregados.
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Fallable;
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
	 * Tag dos blocos que o JNPC pode quebrar só para abrir caminho (além das folhas naturais).
	 * Arquivo: resources/data/i_still_here/tags/block/jnpc_diggable.json; o host muda por datapack.
	 */
	public static final TagKey<Block> DIGGABLE = TagKey.create(Registries.BLOCK,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_diggable"));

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

	/**
	 * Precisão ao refazer o caminho: 0 = ir até o ponto exato. Na primeira tentativa vale
	 * APPROACH_ACCURACY; se o JNPC parou "perto" mas sem ver o bloco (ex.: do lado de fora da copa de
	 * uma árvore), a nova tentativa vai até o ponto escolhido.
	 */
	private static final int EXACT_ACCURACY = 0;

	/**
	 * Até quantos blocos abaixo de uma posição aberta o JNPC procura um chão para ficar de pé. 4 = ele
	 * fica no chão e ainda alcança com o braço um bloco cuja face de baixo está 4 blocos acima dos pés
	 * (o topo de um carvalho comum, depois de cortar o tronco de baixo).
	 */
	private static final int MAX_FLOOR_SEARCH = 4;

	/**
	 * Quantos caminhos de acesso diferentes o JNPC tenta para o mesmo bloco escondido. Um caminho pode
	 * falhar (ex.: sai pelo alto de uma parede, onde o JNPC não sobe); o seguinte evita o bloco que
	 * falhou.
	 */
	private static final int MAX_ACCESS_PLANS = 3;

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

	/**
	 * Quanto os pontos extras da mira se afastam do centro da face (para os lados). Um jogador mira
	 * qualquer ponto da face, não só o centro: por um buraco estreito, às vezes só a beirada aparece.
	 * 0,35 = perto das quinas, mas ainda dentro da face.
	 */
	private static final double FACE_EDGE_OFFSET = 0.35;

	/**
	 * Quantos blocos abaixo dos pés do JNPC um caminho de acesso pode descer. 1 = no máximo um degrau,
	 * de onde o JNPC sai pulando; um poço mais fundo poderia prendê-lo.
	 */
	private static final int MAX_ACCESS_DEPTH_BELOW = 1;

	/**
	 * Altura (acima dos pés) da "linha dos olhos": por um buraco de 1 bloco de altura nessa altura, o
	 * JNPC enxerga até o fundo (os olhos ficam a 1,62 bloco dos pés, dentro dessa faixa).
	 */
	private static final int EYE_LEVEL = 1;

	/**
	 * Quantos blocos parede adentro o JNPC enxerga por um buraco de 1 bloco de altura FORA da linha
	 * dos olhos: um acima da cabeça, ele vê até 2 blocos para dentro (olhando para cima); na altura
	 * dos pés, só o primeiro (olhando para baixo, a borda de cima do buraco tapa o resto).
	 */
	private static final int VISIBLE_DEPTH_ABOVE_HEAD = 2;

	/** Ver VISIBLE_DEPTH_ABOVE_HEAD: na altura dos pés (ou um abaixo), só o primeiro bloco. */
	private static final int VISIBLE_DEPTH_LOW = 1;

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

	/** Blocos à mostra achados na busca que ainda podem valer (são conferidos de novo antes do uso). */
	private final List<BlockPos> candidates = new ArrayList<>();

	/**
	 * Blocos escondidos de veios já começados (exceção dos blocos de acesso). Não são apagados numa
	 * busca nova: só a quebra de um bloco do veio os põe aqui.
	 */
	private final List<BlockPos> hiddenVein = new ArrayList<>();

	/** Blocos que deram errado (recusados, inalcançáveis). Não são tentados de novo nesta tarefa. */
	private final Set<BlockPos> skipped = new HashSet<>();

	/** Troncos já confirmados como de árvore natural (vale até a próxima busca). */
	private final Set<BlockPos> naturalLogs = new HashSet<>();

	/** Troncos já confirmados como de construção (vale até a próxima busca). */
	private final Set<BlockPos> builtLogs = new HashSet<>();

	/**
	 * Blocos de acesso a quebrar, na ordem (o primeiro é o que encosta no espaço aberto). Vazia quando
	 * o JNPC não está abrindo caminho.
	 */
	private final ArrayDeque<BlockPos> accessQueue = new ArrayDeque<>();

	/** O bloco-alvo a que o caminho de acesso leva, ou {@code null}. */
	private @Nullable BlockPos accessGoal;

	/** Quantos blocos de acesso já foram quebrados para cada bloco-alvo (o limite é por alvo). */
	private final Map<BlockPos, Integer> accessUsed = new HashMap<>();

	/** Quantos caminhos de acesso já foram planejados para cada bloco escondido. */
	private final Map<BlockPos, Integer> accessPlans = new HashMap<>();

	/** Blocos de acesso que falharam (o JNPC não chegou a eles): os próximos caminhos os evitam. */
	private final Set<BlockPos> badAccess = new HashSet<>();

	/**
	 * Blocos de acesso que o JNPC já abriu nesta tarefa. O vão de um túnel que ele mesmo abriu não
	 * conta como "caverna embaixo" na trava do buraco (senão o bloco de cima de um túnel de 2 de
	 * altura nunca poderia sair).
	 */
	private final Set<BlockPos> openedAccess = new HashSet<>();

	/** O bloco escolhido agora, ou {@code null}. */
	private @Nullable BlockPos target;

	/** {@code true} se o bloco escolhido é um bloco de acesso (não um bloco-alvo). */
	private boolean targetIsAccess;

	/** Onde o JNPC tenta ficar para quebrar o bloco escolhido. */
	private @Nullable BlockPos standPoint;

	/** Ticks gastos tentando chegar ao bloco escolhido. */
	private int walkTicks;

	/** Quantas vezes o caminho até o bloco escolhido foi refeito. */
	private int repaths;

	/** Quantos blocos-alvo o JNPC já quebrou nesta tarefa (mostrado no /istillhere list). */
	private int brokenCount;

	/** Quantos blocos de acesso o JNPC já quebrou nesta tarefa (mostrado no /istillhere list). */
	private int accessCount;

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
		boolean wasAccess = this.targetIsAccess;
		this.target = null;
		this.phase = Phase.CHOOSING;
		switch (breaker.outcome()) {
			case DONE -> {
				if (wasAccess) {
					this.onAccessBlockBroken(done);
				} else {
					this.brokenCount++;
					this.addExposedNeighbors(brain, done);
					this.addHiddenVeinNeighbors(brain, done);
				}
				// Bolsa cheia depois deste bloco: esvazia no Baú de Expedição e volta a ESTE mesmo
				// comportamento (continua de onde parou, sem esquecer os blocos já recusados); se não
				// der para guardar, segue para a próxima linha.
				if (ExpeditionBag.of(brain.jnpc()).isFull()) {
					IStillHere.LOGGER.info("JNPC of {}: expedition bag is full during \"{}\" ({} block(s))",
							brain.jnpc().getPlainTextName(), this.task.describe(), this.brokenCount);
					brain.depositThen(this, brain.taskIndex(), brain.taskIndex() + 1);
				}
			}
			// Uma luta ou fuga interrompeu: o bloco é tentado de novo (o de acesso continua na fila).
			case CANCELLED -> {
				if (!wasAccess) {
					this.candidates.add(done);
				}
			}
			default -> {
				if (wasAccess) {
					this.abandonAccess(brain, done, "bloco de acesso " + done.toShortString() + " não quebrou: " + breaker.problem());
					return;
				}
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
	 * Andando: quando o bloco fica ao alcance e à vista, para e começa a quebrar. Se folhas naturais
	 * tapam a visão de um tronco, abre caminho por elas. Se o caminho acabou sem chegar, refaz o
	 * caminho algumas vezes; se demorou demais, desiste do bloco.
	 *
	 * @param brain o cérebro
	 */
	private void tickWalking(JnpcBrain brain) {
		BlockPos pos = this.target;
		JnpcNavigator navigator = brain.navigator();
		boolean stillValid = pos != null && (this.targetIsAccess ? this.isSafeAccess(brain, pos) : this.isValid(brain, pos));
		if (!stillValid) {
			// O bloco mudou no caminho (outro jogador quebrou, ou um mod de árvore derrubou tudo).
			navigator.stop();
			if (this.targetIsAccess && pos != null) {
				this.removeFromQueue(pos);
			}
			this.target = null;
			this.phase = Phase.CHOOSING;
			return;
		}
		JnpcPlayer jnpc = brain.jnpc();
		if (this.canHit(jnpc, pos)) {
			navigator.stop();
			this.startBreaking(brain, pos, this.targetIsAccess);
			return;
		}
		this.walkTicks++;
		boolean stuck = !navigator.isMoving();
		// Perto do tronco (ou parado) e sem vê-lo: talvez folhas naturais estejam na frente.
		if (!this.targetIsAccess && (stuck || jnpc.isWithinBlockInteractionRange(pos, 0.0)) && this.tryClearView(brain, pos)) {
			navigator.stop();
			this.target = null;
			this.phase = Phase.CHOOSING;
			return;
		}
		if (stuck && this.repaths < MAX_REPATHS && this.standPoint != null
				&& navigator.moveTo(this.standPoint, EXACT_ACCURACY, false)) {
			// O caminho parou antes (luta, porta, bloco que mudou) ou parou "perto" sem ver o bloco:
			// tenta de novo, agora até o ponto exato.
			this.repaths++;
			return;
		}
		if (stuck || this.walkTicks > TARGET_TIMEOUT_TICKS) {
			navigator.stop();
			String reason = stuck ? "o caminho acabou antes de chegar" : "demorou demais para chegar";
			if (this.targetIsAccess) {
				this.abandonAccess(brain, pos, "bloco de acesso " + pos.toShortString() + ": " + reason);
			} else {
				this.skip(brain, pos, reason);
			}
			this.target = null;
			this.phase = Phase.CHOOSING;
		}
	}

	/**
	 * Escolhendo, nesta ordem: o próximo bloco de acesso (se está abrindo caminho); o bloco escondido
	 * de veio mais próximo (seguir o veio, como um jogador); o bloco à mostra mais próximo. Tudo
	 * vazio → busca nova; busca nova sem nada → a tarefa acaba.
	 *
	 * @param brain o cérebro
	 */
	private void tickChoosing(JnpcBrain brain) {
		if (this.scanning) {
			this.continueScan(brain);
			return; // a escolha fica para o próximo tick (a busca já usou o tempo deste)
		}
		if (!this.accessQueue.isEmpty()) {
			this.chooseAccessBlock(brain);
			return;
		}
		if (this.planNextHiddenVein(brain)) {
			return; // o caminho de acesso começa no próximo tick
		}
		BlockPos next = this.takeNearest(brain, this.candidates);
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
		this.goTo(brain, next, false);
	}

	/**
	 * Começa a ir até um bloco: quebra na hora se já alcança e vê; senão, anda até uma posição aberta
	 * vizinha dele.
	 *
	 * @param brain  o cérebro
	 * @param pos    o bloco
	 * @param access {@code true} se é um bloco de acesso
	 */
	private void goTo(JnpcBrain brain, BlockPos pos, boolean access) {
		JnpcPlayer jnpc = brain.jnpc();
		if (this.canHit(jnpc, pos)) {
			this.startBreaking(brain, pos, access);
			return;
		}
		BlockPos standNear = this.approachPoint(jnpc.level(), pos);
		String problem = null;
		if (standNear == null) {
			problem = "nenhuma face aberta para chegar perto";
		} else if (!brain.navigator().moveTo(standNear, APPROACH_ACCURACY, false)) {
			problem = "sem caminho até " + standNear.toShortString();
		}
		if (problem != null) {
			if (access) {
				this.abandonAccess(brain, pos, "bloco de acesso " + pos.toShortString() + ": " + problem);
			} else {
				this.skip(brain, pos, problem);
			}
			return;
		}
		this.target = pos;
		this.targetIsAccess = access;
		this.standPoint = standNear;
		this.walkTicks = 0;
		this.repaths = 0;
		this.phase = Phase.WALKING;
	}

	/**
	 * Anota um bloco-alvo que deu errado: ele não é tentado de novo enquanto esta tarefa durar. O
	 * motivo vai para o log do servidor, para o host entender por que o JNPC deixou um bloco para trás.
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
	 * @param brain  o cérebro
	 * @param pos    o bloco
	 * @param access {@code true} se é um bloco de acesso
	 */
	private void startBreaking(JnpcBrain brain, BlockPos pos, boolean access) {
		this.target = pos;
		this.targetIsAccess = access;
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
		IStillHere.LOGGER.info("JNPC of {} finished \"{}\" after {} block(s) and {} access block(s): {}",
				brain.jnpc().getPlainTextName(), this.task.describe(), this.brokenCount, this.accessCount, reason);
		brain.depositThen(null, brain.taskIndex() + 1, brain.taskIndex() + 1);
	}

	// ------------------------------------------------------------------------------------------
	// Blocos de acesso (exceção à regra "sem túneis")
	// ------------------------------------------------------------------------------------------

	/**
	 * Limite de blocos de acesso por bloco-alvo, lido da config a cada uso (mudar a config vale na
	 * hora).
	 *
	 * @return o limite (0 = sem exceção)
	 */
	private static int accessLimit() {
		return IStillHereConfig.GATHER_ACCESS_BLOCKS.get();
	}

	/**
	 * Depois de quebrar um bloco-alvo, procura em volta dele (inclusive nas diagonais) os blocos da
	 * mesma tag que continuam escondidos: é o "veio já começado". Eles vão para a lista hiddenVein.
	 *
	 * @param brain  o cérebro
	 * @param broken o bloco-alvo que acabou de sair
	 */
	private void addHiddenVeinNeighbors(JnpcBrain brain, BlockPos broken) {
		if (accessLimit() <= 0) {
			return;
		}
		for (BlockPos near : BlockPos.betweenClosed(broken.offset(-1, -1, -1), broken.offset(1, 1, 1))) {
			if (near.equals(broken) || !this.isInsideArea(near) || this.hiddenVein.contains(near)) {
				continue;
			}
			// Só os escondidos: os que já estão à mostra entraram pela addExposedNeighbors ou pela busca.
			if (this.isTargetBlock(brain, near) && !this.hasOpenFace(brain.jnpc().level(), near)) {
				this.hiddenVein.add(near.immutable()); // betweenClosed reaproveita o mesmo objeto
			}
		}
	}

	/**
	 * Pega o bloco escondido de veio mais próximo e planeja o caminho de acesso até ele.
	 *
	 * @param brain o cérebro
	 * @return {@code true} se um caminho de acesso foi planejado (ou o bloco virou alvo à mostra)
	 */
	private boolean planNextHiddenVein(JnpcBrain brain) {
		while (true) {
			BlockPos hidden = this.takeNearest(brain, this.hiddenVein);
			if (hidden == null) {
				return false;
			}
			if (!this.isTargetBlock(brain, hidden)) {
				continue; // mudou (outro jogador quebrou, por exemplo)
			}
			if (this.hasOpenFace(brain.jnpc().level(), hidden)) {
				this.candidates.add(hidden); // ficou à mostra enquanto isso: é um alvo comum
				return true;
			}
			List<BlockPos> path = this.planAccess(brain, hidden);
			if (path == null) {
				this.skip(brain, hidden, "escondido demais (precisaria de mais de " + accessLimit() + " blocos de acesso seguros)");
				continue;
			}
			this.accessQueue.addAll(path);
			this.accessGoal = hidden;
			this.accessPlans.merge(hidden, 1, Integer::sum);
			IStillHere.LOGGER.info("JNPC of {} opening {} access block(s) to reach hidden vein block at {}",
					brain.jnpc().getPlainTextName(), path.size(), hidden.toShortString());
			return true;
		}
	}

	/**
	 * Planeja o caminho de acesso mais curto até um bloco escondido: uma fila de blocos de acesso
	 * seguros que, quebrados na ordem, deixam o bloco escondido com uma face aberta.
	 *
	 * <p>BUSCA EM LARGURA (BFS) a partir do bloco escondido: anda de vizinho em vizinho só por blocos
	 * de acesso seguros, até achar uma posição aberta. Como a BFS anda "em camadas", o primeiro
	 * caminho achado é o mais curto. O caminho volta do bloco que encosta no espaço aberto até o
	 * vizinho do bloco escondido: essa é a ordem de quebra.
	 *
	 * @param brain  o cérebro
	 * @param hidden o bloco escondido
	 * @return os blocos de acesso, na ordem de quebra, ou {@code null} se não há caminho dentro do limite
	 */
	private @Nullable List<BlockPos> planAccess(JnpcBrain brain, BlockPos hidden) {
		ServerLevel level = brain.jnpc().level();
		int limit = accessLimit();
		Map<BlockPos, BlockPos> parent = new HashMap<>();
		Map<BlockPos, Integer> depth = new HashMap<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		depth.put(hidden, 0);
		queue.add(hidden);
		while (!queue.isEmpty()) {
			BlockPos current = queue.poll();
			int currentDepth = depth.get(current);
			for (Direction direction : Direction.values()) {
				BlockPos next = current.relative(direction);
				if (depth.containsKey(next)) {
					continue;
				}
				BlockState state = loadedState(level, next);
				if (state == null) {
					continue;
				}
				// O caminho tem que terminar num espaço aberto com chão perto, onde o JNPC consiga ficar
				// (um espaço aberto sobre o vazio, do lado de fora de um penhasco, não serve).
				BlockPos spot = isOpen(level, next, state) ? standingSpot(level, next) : null;
				if (spot != null) {
					List<BlockPos> path = new ArrayList<>();
					for (BlockPos step = current; !step.equals(hidden); step = parent.get(step)) {
						path.add(step);
					}
					// O chão onde o JNPC ficaria não pode ser um dos blocos que ele vai quebrar.
					if (path.contains(spot.below())) {
						continue;
					}
					List<BlockPos> usable = this.usablePath(brain, path, hidden, spot, limit);
					if (usable != null) {
						return usable;
					}
					continue;
				}
				if (currentDepth + 1 <= limit && this.isSafeAccess(brain, next)) {
					depth.put(next, currentDepth + 1);
					parent.put(next, current);
					queue.add(next);
				}
			}
		}
		return null;
	}

	/**
	 * Transforma um caminho achado pela BFS num caminho que o JNPC consegue usar de pé, ou devolve
	 * {@code null}:
	 * <ol>
	 *   <li>se todos os blocos (e o escondido, no fim) ficam numa altura que ele enxerga de fora pelo
	 *       buraco (ver isVisibleFromOutside), o caminho serve como está;</li>
	 *   <li>senão, se o caminho está na altura dos pés e da cabeça, vira um "túnel de 2 de altura":
	 *       para cada bloco na altura dos pés entra também o de cima dele, e o JNPC anda para dentro
	 *       do vão, como um jogador faz. Só vale se o total couber no limite de blocos de acesso.</li>
	 * </ol>
	 *
	 * @param brain  o cérebro
	 * @param path   os blocos de acesso, do que encosta no espaço aberto para dentro
	 * @param hidden o bloco escondido
	 * @param feet   onde o JNPC fica de pé, do lado de fora
	 * @param limit  o limite de blocos de acesso
	 * @return o caminho a usar, ou {@code null}
	 */
	private @Nullable List<BlockPos> usablePath(JnpcBrain brain, List<BlockPos> path, BlockPos hidden, BlockPos feet, int limit) {
		List<BlockPos> sequence = new ArrayList<>(path);
		sequence.add(hidden);
		if (isVisibleFromOutside(sequence, feet)) {
			return path;
		}
		// Túnel de 2 de altura: tudo precisa estar na altura dos pés ou da cabeça.
		for (BlockPos block : sequence) {
			int height = block.getY() - feet.getY();
			if (height != 0 && height != EYE_LEVEL) {
				return null;
			}
		}
		ServerLevel level = brain.jnpc().level();
		List<BlockPos> tunnel = new ArrayList<>();
		for (BlockPos block : path) {
			tunnel.add(block);
			BlockPos head = block.above();
			if (block.getY() == feet.getY() && !path.contains(head) && !head.equals(hidden)) {
				BlockState headState = loadedState(level, head);
				if (headState == null) {
					return null;
				}
				if (!isOpen(level, head, headState)) {
					if (!this.isSafeAccess(brain, head)) {
						return null;
					}
					tunnel.add(head);
				}
			}
		}
		return tunnel.size() <= limit ? tunnel : null;
	}

	/**
	 * Diz se o JNPC, de pé do lado de fora, enxerga cada bloco da sequência quando chegar a vez dele
	 * (os anteriores já quebrados), pela altura e pela distância parede adentro: na linha dos olhos,
	 * qualquer distância; um acima da cabeça, até VISIBLE_DEPTH_ABOVE_HEAD; na altura dos pés (ou um
	 * abaixo, a trava do poço), só VISIBLE_DEPTH_LOW. Mais alto ou mais baixo que isso, nunca.
	 *
	 * @param sequence os blocos de acesso e, no fim, o escondido
	 * @param feet     onde o JNPC fica de pé
	 * @return {@code true} se todos são visíveis
	 */
	private static boolean isVisibleFromOutside(List<BlockPos> sequence, BlockPos feet) {
		for (int i = 0; i < sequence.size(); i++) {
			int height = sequence.get(i).getY() - feet.getY();
			int depthInside = i + 1; // 1 = encosta no espaço aberto
			int maxDepth;
			if (height == EYE_LEVEL) {
				maxDepth = Integer.MAX_VALUE;
			} else if (height == EYE_LEVEL + 1) {
				maxDepth = VISIBLE_DEPTH_ABOVE_HEAD;
			} else if (height <= 0 && height >= -MAX_ACCESS_DEPTH_BELOW) {
				maxDepth = VISIBLE_DEPTH_LOW;
			} else {
				return false;
			}
			if (depthInside > maxDepth) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Diz se um bloco pode ser quebrado como bloco de acesso agora (todas as travas).
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 * @return {@code true} se é seguro e permitido
	 */
	private boolean isSafeAccess(JnpcBrain brain, BlockPos pos) {
		ServerLevel level = brain.jnpc().level();
		BlockState state = loadedState(level, pos);
		if (state == null || this.skipped.contains(pos) || this.badAccess.contains(pos)) {
			return false;
		}
		boolean leaves = isNaturalLeaves(state);
		if (!leaves && !state.is(DIGGABLE)) {
			return false;
		}
		if (!BlockBreaker.canBreak(brain.jnpc(), state)) {
			return false;
		}
		// Trava do chão: nunca o bloco em que o JNPC está pisando.
		if (pos.equals(brain.jnpc().getOnPos())) {
			return false;
		}
		for (Direction direction : Direction.values()) {
			BlockState neighbor = loadedState(level, pos.relative(direction));
			if (neighbor == null) {
				return false;
			}
			// Trava dos líquidos: abrir este bloco deixaria lava ou água escorrer para o caminho.
			if (!neighbor.getFluidState().isEmpty()) {
				return false;
			}
		}
		// Trava da queda: areia, cascalho (blocos "Fallable") em cima cairiam no JNPC.
		BlockState above = loadedState(level, pos.above());
		if (above == null || above.getBlock() instanceof Fallable) {
			return false;
		}
		// Trava do buraco: pedra com caverna embaixo abriria um buraco onde o JNPC pode cair. Folhas
		// ficam no alto, fora do caminho a pé, então essa trava não vale para elas.
		if (!leaves) {
			BlockPos belowPos = pos.below();
			BlockState below = loadedState(level, belowPos);
			if (below == null || (isOpen(level, belowPos, below) && !this.openedAccess.contains(belowPos))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Escolhendo um bloco de acesso: confere o primeiro da fila e vai até ele.
	 *
	 * @param brain o cérebro
	 */
	private void chooseAccessBlock(JnpcBrain brain) {
		BlockPos next = this.accessQueue.peek();
		ServerLevel level = brain.jnpc().level();
		BlockState state = loadedState(level, next);
		if (state != null && isOpen(level, next, state)) {
			this.removeFromQueue(next); // alguém (ou a física) já abriu
			return;
		}
		if (!this.isSafeAccess(brain, next)) {
			this.abandonAccess(brain, null, "bloco de acesso " + next.toShortString() + " deixou de ser seguro");
			return;
		}
		this.goTo(brain, next, true);
	}

	/**
	 * Um bloco de acesso foi quebrado: conta e tira da fila.
	 *
	 * @param done o bloco de acesso quebrado
	 */
	private void onAccessBlockBroken(BlockPos done) {
		this.accessCount++;
		this.openedAccess.add(done);
		if (this.accessGoal != null) {
			this.accessUsed.merge(this.accessGoal, 1, Integer::sum);
		}
		this.removeFromQueue(done);
	}

	/**
	 * Tira um bloco da fila de acesso. Se a fila acabou, o caminho está aberto: o bloco-alvo volta
	 * para a lista comum (agora com uma face aberta, ou visível).
	 *
	 * @param pos o bloco
	 */
	private void removeFromQueue(BlockPos pos) {
		this.accessQueue.remove(pos);
		if (this.accessQueue.isEmpty() && this.accessGoal != null) {
			this.candidates.add(this.accessGoal);
			this.accessGoal = null;
		}
	}

	/**
	 * Desiste do caminho de acesso: esvazia a fila. Para um bloco escondido de veio, tenta outro
	 * caminho (evitando o bloco que falhou), até MAX_ACCESS_PLANS vezes; depois disso (e para troncos)
	 * anota o bloco-alvo como "deu errado".
	 *
	 * @param brain  o cérebro
	 * @param failed o bloco de acesso em que o JNPC não chegou ou que não quebrou, ou {@code null}
	 *               se o caminho deixou de ser seguro (aí não adianta tentar outro)
	 * @param reason o motivo, para o log
	 */
	private void abandonAccess(JnpcBrain brain, @Nullable BlockPos failed, String reason) {
		this.accessQueue.clear();
		BlockPos goal = this.accessGoal;
		this.accessGoal = null;
		if (goal == null) {
			return;
		}
		// Bloco escondido de veio: tenta outro caminho, sem o bloco que falhou (até MAX_ACCESS_PLANS).
		if (failed != null && this.accessPlans.getOrDefault(goal, 0) < MAX_ACCESS_PLANS
				&& !(this.loadedIs(brain, goal, BlockTags.LOGS))) {
			this.badAccess.add(failed);
			this.hiddenVein.add(goal);
			IStillHere.LOGGER.info("JNPC of {} will try another access path to {}: {}", brain.jnpc().getPlainTextName(),
					goal.toShortString(), reason);
			return;
		}
		this.skip(brain, goal, reason);
	}

	/**
	 * Diz se o bloco numa posição (de chunk carregado) é de uma tag.
	 *
	 * @param brain o cérebro
	 * @param pos   a posição
	 * @param tag   a tag
	 * @return {@code true} se é
	 */
	private boolean loadedIs(JnpcBrain brain, BlockPos pos, TagKey<Block> tag) {
		BlockState state = loadedState(brain.jnpc().level(), pos);
		return state != null && state.is(tag);
	}

	/**
	 * Folhas tapando um tronco: examina todas as linhas de visão dos olhos do JNPC até as faces
	 * abertas do tronco (centro e quinas de cada face) e escolhe a que só esbarra em folhas naturais,
	 * e no menor número delas. Se essas folhas couberem no limite que sobra para este tronco, todas
	 * vão para a fila de acesso, da mais perto do JNPC para a mais longe.
	 *
	 * <p>POR QUE CONTAR AS FOLHAS DE CADA LINHA: quebrar só a primeira folha que aparece pode não
	 * abrir a visão (outra folha atrás tapa de novo) e gastar o limite à toa.
	 *
	 * @param brain o cérebro
	 * @param log   o bloco-alvo (só age se for tronco)
	 * @return {@code true} se folhas foram postas na fila de acesso
	 */
	private boolean tryClearView(JnpcBrain brain, BlockPos log) {
		JnpcPlayer jnpc = brain.jnpc();
		ServerLevel level = jnpc.level();
		BlockState logState = loadedState(level, log);
		int budget = accessLimit() - this.accessUsed.getOrDefault(log, 0);
		if (logState == null || !logState.is(BlockTags.LOGS) || budget <= 0) {
			return false;
		}
		Vec3 eyes = jnpc.getEyePosition();
		List<BlockPos> best = null;
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = log.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor == null || !isOpen(level, neighborPos, neighbor)) {
				continue;
			}
			for (Vec3 aim : faceAims(log, direction)) {
				List<BlockPos> leaves = leavesOnLine(level, eyes, aim, log);
				if (leaves != null && !leaves.isEmpty() && (best == null || leaves.size() < best.size())) {
					best = leaves;
				}
			}
		}
		if (best == null || best.size() > budget) {
			return false;
		}
		for (BlockPos leaf : best) {
			if (!jnpc.isWithinBlockInteractionRange(leaf, 0.0) || !this.isSafeAccess(brain, leaf)) {
				return false;
			}
		}
		this.accessQueue.addAll(best);
		this.accessGoal = log;
		IStillHere.LOGGER.info("JNPC of {} clearing {} leaf block(s) {} to reach log at {}", jnpc.getPlainTextName(),
				best.size(), best.stream().map(BlockPos::toShortString).toList(), log.toShortString());
		return true;
	}

	/**
	 * Percorre, um por um, os blocos que uma linha reta atravessa (BlockGetter.traverseBlocks, a
	 * mesma rotina que o jogo usa no raycast) e junta as folhas naturais no caminho até o alvo.
	 *
	 * @param level  o mundo
	 * @param from   os olhos do JNPC
	 * @param to     o ponto mirado na face do alvo
	 * @param target o bloco-alvo
	 * @return as folhas, da mais perto para a mais longe; {@code null} se algo que não é folha natural
	 *         tapa a linha (aí ela não serve)
	 */
	private static @Nullable List<BlockPos> leavesOnLine(ServerLevel level, Vec3 from, Vec3 to, BlockPos target) {
		List<BlockPos> leaves = new ArrayList<>();
		// traverseBlocks para quando a função devolve algo diferente de null: TRUE = chegou ao alvo,
		// FALSE = bloqueado. Se a linha acaba sem chegar (não deveria), conta como bloqueada.
		Boolean reached = BlockGetter.traverseBlocks(from, to, leaves, (list, pos) -> {
			if (pos.equals(target)) {
				return Boolean.TRUE;
			}
			BlockState state = loadedState(level, pos);
			if (state == null) {
				return Boolean.FALSE;
			}
			if (isNaturalLeaves(state)) {
				list.add(pos.immutable()); // pos é reaproveitado a cada bloco: guarda uma cópia
				return null;
			}
			return isOpen(level, pos, state) ? null : Boolean.FALSE;
		}, list -> Boolean.FALSE);
		return reached ? leaves : null;
	}

	// ------------------------------------------------------------------------------------------
	// Busca
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa uma busca nova no cubo em volta da base. Esquece a lista antiga e o teste de árvores (o
	 * mundo pode ter mudado), mas mantém os blocos que deram errado e os do veio escondido.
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
	 * Tira de uma lista o bloco mais próximo do JNPC. Na lista comum (candidates), só devolve o que
	 * ainda vale; na do veio escondido, quem chama confere.
	 *
	 * @param brain o cérebro
	 * @param list  a lista (candidates ou hiddenVein)
	 * @return o bloco, ou {@code null} se a lista acabou
	 */
	private @Nullable BlockPos takeNearest(JnpcBrain brain, List<BlockPos> list) {
		JnpcPlayer jnpc = brain.jnpc();
		while (!list.isEmpty()) {
			int bestIndex = 0;
			double bestDistance = Double.MAX_VALUE;
			for (int i = 0; i < list.size(); i++) {
				double distance = list.get(i).distToCenterSqr(jnpc.position());
				if (distance < bestDistance) {
					bestDistance = distance;
					bestIndex = i;
				}
			}
			BlockPos best = list.remove(bestIndex);
			if (list != this.candidates || this.isValid(brain, best)) {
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
	// Regras de um bloco-alvo
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se um bloco vale como alvo comum agora: é um bloco-alvo (ver isTargetBlock) e tem uma face
	 * aberta.
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 * @return {@code true} se vale
	 */
	private boolean isValid(JnpcBrain brain, BlockPos pos) {
		return this.isTargetBlock(brain, pos) && this.hasOpenFace(brain.jnpc().level(), pos);
	}

	/**
	 * Diz se um bloco é um alvo desta tarefa, à mostra ou não: é da tag, não deu errado antes, não
	 * encosta em lava, não tem areia/cascalho em cima, o JNPC tem ferramenta para ele e, se for
	 * tronco, é de árvore natural.
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 * @return {@code true} se é alvo
	 */
	private boolean isTargetBlock(JnpcBrain brain, BlockPos pos) {
		ServerLevel level = brain.jnpc().level();
		BlockState state = loadedState(level, pos);
		if (state == null || !state.is(this.task.tag()) || this.skipped.contains(pos)) {
			return false;
		}
		for (Direction direction : Direction.values()) {
			BlockState neighbor = loadedState(level, pos.relative(direction));
			if (neighbor == null) {
				return false; // na beira de um chunk descarregado: fica para depois
			}
			if (neighbor.getFluidState().is(FluidTags.LAVA)) {
				return false; // segurança: a lava poderia escorrer para o JNPC
			}
		}
		BlockState above = loadedState(level, pos.above());
		if (above != null && above.getBlock() instanceof Fallable && !above.is(this.task.tag())) {
			return false; // segurança: areia ou cascalho cairiam no JNPC (a não ser que sejam o próprio alvo)
		}
		if (!BlockBreaker.canBreak(brain.jnpc(), state)) {
			return false;
		}
		return !state.is(BlockTags.LOGS) || this.isNaturalLog(level, pos);
	}

	/**
	 * Diz se um bloco tem pelo menos uma face aberta (é por ela que o JNPC o vê e alcança).
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return {@code true} se algum vizinho é uma posição aberta
	 */
	private boolean hasOpenFace(ServerLevel level, BlockPos pos) {
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor != null && isOpen(level, neighborPos, neighbor)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Diz se um tronco faz parte de uma árvore natural: andando pelos troncos ligados a ele (inclusive
	 * na diagonal), algum encosta numa folha natural ({@code persistent=false}).
	 *
	 * <p>O resultado vale para todos os troncos visitados e fica guardado até a próxima busca, então
	 * cada árvore é examinada uma vez só.
	 *
	 * @param level  o mundo
	 * @param logPos o tronco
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
	 * O ponto mirado numa face do bloco (quase no centro da face, ver FACE_AIM_OFFSET).
	 *
	 * @param pos       o bloco
	 * @param direction a face
	 * @return o ponto
	 */
	private static Vec3 faceAim(BlockPos pos, Direction direction) {
		return Vec3.atCenterOf(pos).add(direction.getStepX() * FACE_AIM_OFFSET, direction.getStepY() * FACE_AIM_OFFSET,
				direction.getStepZ() * FACE_AIM_OFFSET);
	}

	/**
	 * Os pontos que o JNPC tenta mirar numa face: o centro e mais 4 perto das quinas.
	 *
	 * <p>As duas direções "de lado" da face são os eixos que não são o da própria face (ex.: na face
	 * de cima, os lados são x e z).
	 *
	 * @param pos       o bloco
	 * @param direction a face
	 * @return os pontos, o centro primeiro
	 */
	private static List<Vec3> faceAims(BlockPos pos, Direction direction) {
		Vec3 center = faceAim(pos, direction);
		List<Vec3> aims = new ArrayList<>();
		aims.add(center);
		Direction.Axis[] sideAxes = switch (direction.getAxis()) {
			case X -> new Direction.Axis[] {Direction.Axis.Y, Direction.Axis.Z};
			case Y -> new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Z};
			case Z -> new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Y};
		};
		for (double first : new double[] {-FACE_EDGE_OFFSET, FACE_EDGE_OFFSET}) {
			for (double second : new double[] {-FACE_EDGE_OFFSET, FACE_EDGE_OFFSET}) {
				aims.add(center.add(axisOffset(sideAxes[0], first)).add(axisOffset(sideAxes[1], second)));
			}
		}
		return aims;
	}

	/**
	 * Um deslocamento só num eixo.
	 *
	 * @param axis   o eixo
	 * @param amount quanto
	 * @return o vetor
	 */
	private static Vec3 axisOffset(Direction.Axis axis, double amount) {
		return switch (axis) {
			case X -> new Vec3(amount, 0, 0);
			case Y -> new Vec3(0, amount, 0);
			case Z -> new Vec3(0, 0, amount);
		};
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
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor == null || !isOpen(level, neighborPos, neighbor)) {
				continue;
			}
			for (Vec3 aim : faceAims(pos, direction)) {
				// COLLIDER: só blocos com colisão param a linha (grama e flores não). Fluid.NONE: água não para.
				BlockHitResult hit = level.clip(new ClipContext(eyes, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, jnpc));
				if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Escolhe para onde andar para quebrar o bloco: um lugar de pé junto a uma face aberta dele (as
	 * laterais primeiro, ver APPROACH_ORDER); sem nenhum, a própria posição aberta vizinha.
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return a posição, ou {@code null} se nenhuma face está aberta
	 */
	private @Nullable BlockPos approachPoint(ServerLevel level, BlockPos pos) {
		BlockPos fallback = null;
		for (Direction direction : APPROACH_ORDER) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor != null && isOpen(level, neighborPos, neighbor)) {
				BlockPos spot = standingSpot(level, neighborPos);
				if (spot != null) {
					return spot;
				}
				if (fallback == null) {
					fallback = neighborPos;
				}
			}
		}
		// Nenhum lugar para ficar de pé encostado no bloco (ex.: folhas baixas em volta do tronco):
		// anda até o vizinho aberto mesmo; o navegador leva o JNPC o mais perto possível e, se as
		// folhas taparem a visão, tryClearView abre caminho.
		return fallback;
	}

	/**
	 * Onde o JNPC fica de pé para usar uma posição aberta: desce dela até achar chão (no máximo
	 * MAX_FLOOR_SEARCH blocos). Ex.: o espaço aberto embaixo de um tronco alto fica no ar; o JNPC
	 * fica no chão logo abaixo e alcança o tronco com o braço. O lugar precisa ter espaço para a
	 * cabeça (o JNPC tem quase 2 blocos de altura): um buraco de 1 bloco de altura não serve.
	 *
	 * @param level o mundo
	 * @param open  a posição aberta
	 * @return a posição dos pés, ou {@code null} se não há onde ficar (vazio, penhasco, buraco baixo)
	 */
	private static @Nullable BlockPos standingSpot(ServerLevel level, BlockPos open) {
		BlockPos feet = open;
		for (int i = 0; i < MAX_FLOOR_SEARCH; i++) {
			BlockPos belowPos = feet.below();
			BlockState below = loadedState(level, belowPos);
			if (below == null) {
				return null;
			}
			if (!isOpen(level, belowPos, below)) {
				if (!below.getFluidState().isEmpty()) {
					return null; // "chão" de líquido não serve
				}
				BlockPos headPos = feet.above();
				BlockState head = loadedState(level, headPos);
				return head != null && isOpen(level, headPos, head) ? feet : null;
			}
			feet = belowPos;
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
	 * Texto para o /istillhere list, ex.: "minerando carvão (raio 16, 5 blocos, 2 de acesso)".
	 *
	 * @return a descrição
	 */
	@Override
	public String describe() {
		String doing = this.task.isMining() ? "minerando" : "coletando";
		return doing + " " + this.task.target() + " (raio " + this.task.radius() + ", " + this.brokenCount + " blocos, "
				+ this.accessCount + " de acesso)";
	}
}
