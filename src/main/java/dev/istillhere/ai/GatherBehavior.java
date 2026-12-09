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
 * MODO "ÁRVORE DA PATRULHA" (Fase 3, etapa 6b; forPatrolTree): a patrulha usa este mesmo
 * comportamento para cortar UMA árvore natural achada pela HarvestWork. Começa pelo tronco da base,
 * não faz busca no cubo (só segue os troncos ligados, inclusive na diagonal) e, ao acabar, passa
 * para o TreeReplantBehavior (folhas para mudas e replantio), que depois volta à patrulha.
 *
 * TORRE DE BLOCOS (fechamento da Fase 3, etapa 9e; ver PillarClimb): um bloco-alvo que o JNPC
 * não alcança do chão (tronco alto, minério num paredão) fica guardado em highTargets. Quando não
 * há mais nada ao alcance do chão, o JNPC constrói uma torre embaixo de si com blocos da bolsa ou do inventário, sobe,
 * quebra tudo o que alcança lá de cima (inclusive folhas naturais na frente de um tronco, até o
 * limite gather.access_blocks por torre), sobe mais se um bloco revelado estiver ao alcance da mesma
 * coluna, e desce desmontando a torre. Até gather.max_pillars torres por tarefa (ou por árvore). Para
 * troncos, a altura máxima é a de gather.max_tree_pillar_height (ver pillarLimit).
 *
 * PONTE (Fase 5, pedido do usuário em 2026-12-07; ver BridgeBuilder): um bloco-alvo que o caminho
 * não alcançou fica anotado em bridgeTargets, com a beira onde o JNPC parou. Depois da torre, sem
 * mais nada alcançável, o JNPC tenta uma ponte reta (agachado, como um jogador) a partir dessa beira.
 * Ao chegar do outro lado, os blocos que estavam fora de alcance voltam para a lista. Ponte para
 * troncos é temporária (desmontada no fim, BridgeCleanupBehavior); as outras ficam no mundo.
 *
 * ESCADA CARACOL (Fase 5): o tronco escolhido faz parte de um tronco 2x2 alto? Antes de andar até
 * ele, o JNPC entra no tronco e sobe por uma escada aberta nele mesmo, cortando na descida
 * (TrunkSpiral, fase SPIRAL). Até gather.max_spiral_attempts por tronco.
 *
 * ÁRVORE PELA METADE (Fase 5, "terminar na volta"): no modo árvore, os troncos e a escada ficam
 * anotados no jogador (TreeCut); forUnfinishedTree retoma a árvore se o JNPC saiu do mundo no meio.
 *
 * FOLHAS: só folhas naturais. Quebradas para abrir caminho, vão com enxada ou com a mão (nunca
 * tesoura, ver BlockBreaker); só quando a tarefa pede folhas (ex.: "coletar #minecraft:leaves") a
 * tesoura vale e elas caem como bloco.
 *
 * CONEXÕES: criado pelo JnpcBrain (tarefa JnpcTask.Gather) ou pela PatrolBehavior (árvore); usa
 * BlockBreaker, JnpcNavigator, HomePoint, ExpeditionBag, PillarClimb e TrunkSpiral; ao acabar ou com a bolsa cheia chama
 * JnpcBrain.depositThen (no modo árvore, TreeReplantBehavior).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.data.TreeCut;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.task.JnpcTask;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.Property;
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

	/**
	 * Folga (blocos) em volta dos troncos de uma árvore no modo árvore: o cubo de trabalho cresce até
	 * cobrir a árvore inteira mais esta folga, para caber a torre ao lado do tronco e o caminho pelas
	 * folhas. Achado nos testes das árvores de mods (2026-12-08): árvores altas ou largas passavam do
	 * cubo da patrulha e a copa ficava de pé. Para mudar, troque o valor.
	 */
	private static final int TREE_AREA_MARGIN = 2;

	/** Distância (blocos) até o ponto de chegada que o navegador aceita como "chegou". */
	private static final int APPROACH_ACCURACY = 2;

	/**
	 * Precisão ao refazer o caminho: 0 = ir até o ponto exato. Na primeira tentativa vale
	 * APPROACH_ACCURACY; se o JNPC parou "perto" mas sem ver o bloco (ex.: do lado de fora da copa de
	 * uma árvore), a nova tentativa vai até o ponto escolhido.
	 */
	private static final int EXACT_ACCURACY = 0;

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

	/** O que o JNPC está fazendo agora. */
	private enum Phase {
		/** Escolhendo o próximo bloco (ou buscando, se a lista estiver vazia). */
		CHOOSING,
		/** Andando até o bloco escolhido. */
		WALKING,
		/** Quebrando o bloco escolhido. */
		BREAKING,
		/** Usando a torre de blocos (indo, subindo, quebrando lá de cima ou descendo). */
		PILLAR,
		/** Usando a escada caracol num tronco 2x2 alto (subindo e cortando na descida). Ver TrunkSpiral. */
		SPIRAL,
		/** Construindo uma ponte até um bloco do outro lado de um buraco ou da água. Ver BridgeBuilder. */
		BRIDGE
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

	/**
	 * Blocos escondidos de veio que precisariam de blocos de acesso demais. Não voltam à lista do veio
	 * (só como alvo comum, se ficarem à mostra), para o JNPC não planejar o mesmo caminho a cada bloco.
	 */
	private final Set<BlockPos> tooDeep = new HashSet<>();

	// --- Modo "árvore da patrulha" (etapa 6b, ver forPatrolTree) ---

	/**
	 * No modo árvore: o comportamento a retomar no fim (a patrulha). {@code null} no minerar/coletar
	 * do livro.
	 */
	private @Nullable JnpcBehavior treeReturn;

	/** No modo árvore: os troncos cortados (para achar a base e as folhas no replantio). */
	private final Set<BlockPos> cutLogs = new HashSet<>();

	// --- Escada caracol (Fase 5, ver TrunkSpiral) ---

	/**
	 * Escadas já começadas nesta tarefa: canto do tronco 2x2 → coluna de entrada. Usado para retomar
	 * a mesma escada (mesmos degraus) depois de uma interrupção ou na volta do JNPC ao mundo.
	 */
	private final Map<BlockPos, Integer> knownSpirals = new HashMap<>();

	/** Quantas vezes a escada foi começada em cada tronco 2x2 (limite gather.max_spiral_attempts). */
	private final Map<BlockPos, Integer> spiralAttempts = new HashMap<>();

	/** O tronco que fez a escada começar (volta à lista no fim, se ainda estiver lá). */
	private @Nullable BlockPos spiralTrigger;

	/** O bloco escolhido agora, ou {@code null}. */
	private @Nullable BlockPos target;

	/**
	 * Blocos-alvo que o JNPC não alcançou do chão, mas que uma torre de blocos alcançaria (já estão
	 * em "skipped"; a torre os tenta de novo). Ordem de chegada.
	 */
	private final Set<BlockPos> highTargets = new LinkedHashSet<>();

	/** Blocos que já tiveram uma torre (não ganham outra). */
	private final Set<BlockPos> pillarTried = new HashSet<>();

	/**
	 * Blocos-alvo que o caminho não alcançou, com a beira onde o JNPC parou (de onde uma ponte pode
	 * sair). Ordem de chegada. Ver tryStartBridge.
	 */
	private final Map<BlockPos, BlockPos> bridgeTargets = new LinkedHashMap<>();

	/** Blocos que já tiveram uma tentativa de ponte (não ganham outra). */
	private final Set<BlockPos> bridgeTried = new HashSet<>();

	/** O bloco do outro lado que motivou a ponte atual, ou {@code null}. */
	private @Nullable BlockPos bridgeGoal;

	/** O bloco alto que motivou a torre atual, ou {@code null}. */
	private @Nullable BlockPos pillarGoal;

	/** Quantas torres já foram construídas nesta tarefa. */
	private int pillarsBuilt;

	/** Folhas que o JNPC ainda pode quebrar lá de cima da torre atual (gather.access_blocks). */
	private int pillarLeafBudget;

	/** Folhas que deram errado lá de cima da torre (não são tentadas de novo). */
	private final Set<BlockPos> badPillarLeaves = new HashSet<>();

	/** {@code true} se o bloco sendo quebrado é uma folha no caminho, quebrada de cima da torre. */
	private boolean targetIsPillarLeaf;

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
	 * No modo "árvore da patrulha", a patrulha a retomar no fim (ver JnpcBehavior.resumesTo).
	 *
	 * @return a patrulha, ou {@code null} no "coletar" do livro
	 */
	@Override
	public @Nullable JnpcBehavior resumesTo() {
		return this.treeReturn;
	}

	/**
	 * Começa o corte de UMA árvore natural durante a patrulha (modo árvore). A lista começa só com o
	 * tronco da base; os outros troncos entram conforme ficam à mostra. Não começa com a bolsa cheia.
	 *
	 * @param brain    o cérebro
	 * @param base     o tronco de baixo da árvore (achado pela HarvestWork)
	 * @param radius   o raio da patrulha (o cubo em volta da base que o JNPC não deixa)
	 * @param returnTo o comportamento a retomar no fim (a patrulha)
	 * @return o comportamento, ou {@code null} se não pode começar
	 */
	static @Nullable GatherBehavior forPatrolTree(JnpcBrain brain, BlockPos base, int radius, JnpcBehavior returnTo) {
		// Uma "tarefa" interna, só para reaproveitar as regras: tag dos troncos, raio da patrulha.
		JnpcTask.Gather task = new JnpcTask.Gather("coletar", "árvore", BlockTags.LOGS, radius);
		GatherBehavior gather = tryStart(brain, task);
		if (gather == null) {
			return null;
		}
		gather.treeReturn = returnTo;
		gather.setArea(brain, radius);
		gather.candidates.add(base.immutable());
		// Anota a árvore (todos os troncos ligados) para terminar o corte se o JNPC sair do mundo no
		// meio (decisão "terminar na volta", ver TreeCut e forUnfinishedTree).
		// ARMADILHA: exploreTree para na primeira folha natural (só responde "é árvore?"); aqui é
		// preciso a árvore INTEIRA, por isso collectTreeLogs.
		Set<BlockPos> treeLogs = collectTreeLogs(brain.jnpc().level(), base.immutable());
		// A árvore é uma unidade: se a base está na patrulha, a copa também é cortada, mesmo passando do
		// cubo da patrulha (ver expandAreaTo).
		gather.expandAreaTo(brain, treeLogs);
		gather.naturalLogs.addAll(treeLogs);
		brain.jnpc().setData(ModAttachments.TREE_CUT.get(),
				new TreeCut(brain.jnpc().level().dimension(), List.copyOf(treeLogs), BlockPos.ZERO, TreeCut.NO_SPIRAL));
		IStillHere.LOGGER.info("JNPC of {} is cutting a natural tree at {} during patrol ({} log(s))", brain.jnpc().getPlainTextName(),
				base.toShortString(), treeLogs.size());
		return gather;
	}

	/**
	 * Retoma a árvore que ficou pela metade (anotada em TreeCut): o JNPC saiu do mundo no meio do
	 * corte, ou o servidor reiniciou. Chamado pela patrulha antes de procurar uma árvore nova.
	 *
	 * <p>Só os troncos anotados que ainda estão lá (e na mesma dimensão) entram na lista. Sem nenhum,
	 * a anotação é apagada e nada começa. Com a escada caracol anotada, ela é retomada pelos mesmos
	 * degraus.
	 *
	 * @param brain    o cérebro
	 * @param radius   o raio da patrulha
	 * @param returnTo o comportamento a retomar no fim (a patrulha)
	 * @return o comportamento, ou {@code null} se não há árvore a retomar (ou não pode começar)
	 */
	static @Nullable GatherBehavior forUnfinishedTree(JnpcBrain brain, int radius, JnpcBehavior returnTo) {
		JnpcPlayer jnpc = brain.jnpc();
		TreeCut cut = jnpc.getData(ModAttachments.TREE_CUT.get());
		if (cut.isEmpty()) {
			return null;
		}
		ServerLevel level = jnpc.level();
		List<BlockPos> left = new ArrayList<>();
		if (cut.dimension().equals(level.dimension())) {
			for (BlockPos log : cut.logs()) {
				BlockState state = BlockReach.loadedState(level, log);
				// Chunk não carregado (null): fica de fora agora; a anotação some no fim do corte.
				if (state != null && state.is(BlockTags.LOGS)) {
					left.add(log.immutable());
				}
			}
		}
		if (left.isEmpty()) {
			jnpc.removeData(ModAttachments.TREE_CUT.get());
			return null;
		}
		JnpcTask.Gather task = new JnpcTask.Gather("coletar", "árvore", BlockTags.LOGS, radius);
		GatherBehavior gather = tryStart(brain, task);
		if (gather == null) {
			return null; // bolsa cheia ou sem machado: a anotação fica para depois
		}
		gather.treeReturn = returnTo;
		gather.setArea(brain, radius);
		gather.expandAreaTo(brain, left); // a copa pode passar do cubo da patrulha (ver forPatrolTree)
		gather.candidates.addAll(left);
		// ARMADILHA: sem a base, a árvore pode não ser mais reconhecida como "natural" (isNaturalLog
		// procura folhas naturais a partir do tronco). Os troncos anotados já foram conferidos quando o
		// corte começou, então contam como naturais.
		gather.naturalLogs.addAll(left);
		if (cut.start() != TreeCut.NO_SPIRAL) {
			gather.knownSpirals.put(cut.corner(), cut.start());
		}
		IStillHere.LOGGER.info("JNPC of {} is resuming an unfinished tree ({} log(s) left{})", jnpc.getPlainTextName(), left.size(),
				cut.start() != TreeCut.NO_SPIRAL ? ", spiral at " + cut.corner().toShortString() : "");
		return gather;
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
			case PILLAR -> this.tickPillar(brain);
			case SPIRAL -> this.tickSpiral(brain);
			case BRIDGE -> this.tickBridge(brain);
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
		// Quebrando de cima da torre: o resultado volta para tickPillar, que decide o próximo bloco.
		boolean onPillar = this.isOnOwnPillar(brain);
		this.phase = onPillar ? Phase.PILLAR : Phase.CHOOSING;
		if (this.targetIsPillarLeaf) {
			this.targetIsPillarLeaf = false;
			if (breaker.outcome() == BlockBreaker.Outcome.DONE) {
				this.accessCount++;
			} else {
				this.badPillarLeaves.add(done);
			}
			return;
		}
		switch (breaker.outcome()) {
			case DONE -> {
				if (wasAccess) {
					this.onAccessBlockBroken(done);
				} else {
					this.brokenCount++;
					if (this.treeReturn != null) {
						this.cutLogs.add(done);
					}
					this.addExposedNeighbors(brain, done);
					this.addHiddenVeinNeighbors(brain, done);
				}
				if (onPillar) {
					return; // bolsa cheia em cima da torre: tickPillar desce primeiro (ver handleFullBag)
				}
				// Bolsa cheia depois deste bloco: esvazia no Baú de Expedição e volta a ESTE mesmo
				// comportamento (continua de onde parou, sem esquecer os blocos já recusados); se não
				// der para guardar, segue para a próxima linha.
				this.handleFullBag(brain);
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
				// Falhou. Se foi por falta de ferramenta e não sobrou nenhuma para a tag, a tarefa acaba
				// (em cima da torre, só depois de descer: a escolha seguinte no chão tropeça nisso de novo).
				if (!onPillar && !hasToolForTag(brain.jnpc(), this.task)) {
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
		if (BlockReach.canHitSafely(jnpc, pos)) {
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
				this.skipUnreachable(brain, pos, reason);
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
			// Nada mais ao alcance do chão: antes de encerrar (ou buscar de novo), uma torre de blocos
			// para os blocos altos que ficaram para trás.
			if (this.tryStartPillar(brain)) {
				return;
			}
			// Depois da torre: uma ponte para os blocos do outro lado de um buraco ou da água.
			if (this.tryStartBridge(brain)) {
				return;
			}
			if (this.treeReturn != null) {
				// Modo árvore: sem busca no cubo. O motivo diz a verdade no log: sem nenhum tronco
				// quebrado, a árvore não pôde ser alcançada (sem blocos para a torre ou a ponte, por
				// exemplo); antes o log dizia "árvore cortada" mesmo assim (achado da Fase 5).
				this.finish(brain, this.brokenCount == 0
						? "a árvore não pôde ser alcançada"
						: "nada mais da árvore ao alcance");
				return;
			}
			if (this.lastScanEmpty) {
				this.finish(brain, "não há mais nada ao alcance");
				return;
			}
			this.startScan(brain);
			return;
		}
		// Achou algo: a próxima busca vazia será a primeira, não a segunda seguida.
		this.lastScanEmpty = false;
		// Tronco de uma árvore 2x2 alta: sobe pela escada caracol em vez de cortar só o que alcança do chão.
		if (this.tryStartSpiral(brain, next)) {
			return;
		}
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
		if (BlockReach.canHitSafely(jnpc, pos)) {
			this.startBreaking(brain, pos, access);
			return;
		}
		BlockPos standNear = BlockReach.approachPoint(jnpc.level(), pos);
		String problem = null;
		if (standNear == null) {
			problem = "nenhum lugar para ficar de pé perto dele (em cima do próprio bloco não vale)";
		} else if (!brain.navigator().moveTo(standNear, APPROACH_ACCURACY, false)) {
			problem = "sem caminho até " + standNear.toShortString();
		}
		if (problem != null) {
			if (access) {
				this.abandonAccess(brain, pos, "bloco de acesso " + pos.toShortString() + ": " + problem);
			} else if (standNear == null) {
				this.skip(brain, pos, problem);
			} else {
				this.skipUnreachable(brain, pos, problem);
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
	 * Como {@link #skip}, para um bloco que o JNPC não alcançou do chão (sem caminho, caminho que
	 * acabou antes, demora). Se uma torre de blocos o alcançaria, ele também vai para highTargets.
	 *
	 * @param brain  o cérebro
	 * @param pos    o bloco
	 * @param reason o motivo, em português
	 */
	private void skipUnreachable(JnpcBrain brain, BlockPos pos, String reason) {
		this.skip(brain, pos, reason);
		// Candidato a ponte: anota a beira onde o JNPC está (onde o caminho acabou). Só com ele em pé.
		if (BridgeBuilder.maxLength() > 0 && !this.bridgeTried.contains(pos) && brain.jnpc().onGround()) {
			this.bridgeTargets.putIfAbsent(pos.immutable(), brain.jnpc().blockPosition().immutable());
		}
		if (!brain.pillar().isActive() && !this.pillarTried.contains(pos)
				&& !PillarClimb.plansFor(brain.jnpc(), pos, this.needsSight(brain, pos), this.pillarLimit(brain, pos)).isEmpty()) {
			this.highTargets.add(pos.immutable());
		}
	}

	// ------------------------------------------------------------------------------------------
	// Torre de blocos (etapa 9e)
	// ------------------------------------------------------------------------------------------

	/**
	 * Diz se o JNPC está usando a torre de blocos para esta tarefa.
	 *
	 * @param brain o cérebro
	 * @return {@code true} se a torre está ativa e é desta tarefa
	 */
	private boolean isOnOwnPillar(JnpcBrain brain) {
		return brain.pillar().isActive() && brain.pillar().owner() == this;
	}

	/**
	 * Tenta começar uma torre para o bloco alto mais perto (de highTargets). Cada bloco ganha no
	 * máximo uma torre; os planos são tentados em ordem (ver PillarClimb.plansFor).
	 *
	 * @param brain o cérebro
	 * @return {@code true} se uma torre começou (a fase passa a ser PILLAR)
	 */
	private boolean tryStartPillar(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		while (!this.highTargets.isEmpty() && this.pillarsBuilt < IStillHereConfig.GATHER_MAX_PILLARS.get()) {
			BlockPos goal = null;
			for (BlockPos pos : this.highTargets) {
				if (goal == null || pos.distSqr(jnpc.blockPosition()) < goal.distSqr(jnpc.blockPosition())) {
					goal = pos;
				}
			}
			this.highTargets.remove(goal);
			this.pillarTried.add(goal);
			if (!this.isTargetBlock(brain, goal, true)) {
				continue; // já saiu (mod de árvore, outro jogador) ou mudou
			}
			for (PillarClimb.Plan plan : PillarClimb.plansFor(jnpc, goal, this.needsSight(brain, goal), this.pillarLimit(brain, goal))) {
				if (this.isInsideArea(plan.column()) && brain.pillar().begin(plan, this)) {
					this.pillarGoal = goal;
					this.pillarsBuilt++;
					this.pillarLeafBudget = accessLimit();
					this.phase = Phase.PILLAR;
					return true;
				}
			}
			IStillHere.LOGGER.info("JNPC of {} found no usable pillar for block at {} during \"{}\" {}", jnpc.getPlainTextName(),
					goal.toShortString(), this.task.describe(), brain.pillar().problem());
		}
		return false;
	}

	// ------------------------------------------------------------------------------------------
	// Escada caracol (Fase 5)
	// ------------------------------------------------------------------------------------------

	/**
	 * Tenta começar a escada caracol para um tronco: só se ele faz parte de um tronco 2x2 alto (ver
	 * TrunkSpiral.plan), a entrada fica dentro da área e o tronco ainda não passou do limite de
	 * tentativas. Uma escada já começada neste tronco é retomada pelos mesmos degraus.
	 *
	 * @param brain o cérebro
	 * @param next  o tronco escolhido
	 * @return {@code true} se a escada começou (a fase passa a ser SPIRAL)
	 */
	private boolean tryStartSpiral(JnpcBrain brain, BlockPos next) {
		if (brain.spiral().isActive() || !this.loadedIs(brain, next, BlockTags.LOGS)) {
			return false;
		}
		ServerLevel level = brain.jnpc().level();
		TrunkSpiral.Plan plan = null;
		boolean known = false;
		for (Map.Entry<BlockPos, Integer> entry : this.knownSpirals.entrySet()) {
			if (TrunkSpiral.isInside(entry.getKey(), next)) {
				known = true;
				plan = TrunkSpiral.resume(level, entry.getKey(), entry.getValue());
				break;
			}
		}
		if (!known) {
			plan = TrunkSpiral.plan(level, next, -1);
		}
		if (plan == null || !this.isInsideArea(plan.entry())
				|| this.spiralAttempts.getOrDefault(plan.corner(), 0) >= IStillHereConfig.GATHER_MAX_SPIRAL_ATTEMPTS.get()) {
			return false;
		}
		JnpcPlayer jnpc = brain.jnpc();
		boolean started = brain.spiral().begin(plan, this,
				// Galho: tronco natural desta tarefa, dentro da área.
				pos -> this.isInsideArea(pos) && this.isTargetBlock(brain, pos, true),
				// Cada tronco quebrado lá de dentro conta como um bloco da tarefa.
				pos -> {
					this.brokenCount++;
					if (this.treeReturn != null) {
						this.cutLogs.add(pos.immutable());
					}
					this.addExposedNeighbors(brain, pos);
				});
		this.spiralAttempts.merge(plan.corner(), 1, Integer::sum);
		if (!started) {
			IStillHere.LOGGER.info("JNPC of {} could not start the spiral at {}: {}", jnpc.getPlainTextName(),
					plan.corner().toShortString(), brain.spiral().problem());
			return false;
		}
		this.knownSpirals.put(plan.corner().immutable(), plan.start());
		this.spiralTrigger = next.immutable();
		if (this.treeReturn != null) {
			// Anota a escada na árvore em corte: na volta ao mundo, sobe pelos mesmos degraus.
			TreeCut cut = jnpc.getData(ModAttachments.TREE_CUT.get());
			if (!cut.isEmpty()) {
				jnpc.setData(ModAttachments.TREE_CUT.get(), cut.withSpiral(plan.corner(), plan.start()));
			}
		}
		this.phase = Phase.SPIRAL;
		return true;
	}

	/**
	 * Um tick com a escada caracol: espera ela terminar (o JNPC sobe, corta na descida e sai pela
	 * entrada) e volta à escolha normal, que pega os galhos que sobraram.
	 *
	 * @param brain o cérebro
	 */
	private void tickSpiral(JnpcBrain brain) {
		TrunkSpiral.Status status = brain.spiral().tick();
		if (status == TrunkSpiral.Status.WORKING) {
			return;
		}
		if (status == TrunkSpiral.Status.FAILED) {
			IStillHere.LOGGER.info("JNPC of {} stopped the spiral: {}", brain.jnpc().getPlainTextName(), brain.spiral().problem());
		}
		// O tronco que disparou a escada volta à lista se ainda estiver lá (escada que falhou cedo).
		if (this.spiralTrigger != null && !this.candidates.contains(this.spiralTrigger)) {
			this.candidates.add(this.spiralTrigger);
		}
		this.spiralTrigger = null;
		this.phase = Phase.CHOOSING;
		this.handleFullBag(brain);
	}

	/**
	 * Altura máxima da torre para um bloco: a de troncos (gather.max_tree_pillar_height, a reserva da
	 * escada caracol) para troncos; a comum (gather.max_pillar_height) para o resto.
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 * @return a altura máxima
	 */
	private int pillarLimit(JnpcBrain brain, BlockPos pos) {
		return this.loadedIs(brain, pos, BlockTags.LOGS) ? PillarClimb.maxTreeHeight() : PillarClimb.maxHeight();
	}

	/**
	 * Diz se a torre para este bloco precisa ver o bloco do topo: sim, menos para troncos (folhas
	 * naturais na frente de um tronco são quebradas lá de cima, ver leafToClearFromPillar).
	 *
	 * @param brain o cérebro
	 * @param pos   o bloco
	 * @return {@code true} se a visão é exigida
	 */
	private boolean needsSight(JnpcBrain brain, BlockPos pos) {
		return !this.loadedIs(brain, pos, BlockTags.LOGS);
	}

	/**
	 * Um tick com a torre: espera ela ficar pronta, quebra lá de cima o que alcança e, no fim, volta
	 * à escolha normal (ou trata a bolsa cheia).
	 *
	 * @param brain o cérebro
	 */
	private void tickPillar(JnpcBrain brain) {
		switch (brain.pillar().tick()) {
			case WORKING -> {
			}
			case READY -> this.workFromPillar(brain);
			case FAILED -> {
				IStillHere.LOGGER.info("JNPC of {} gave up the pillar for block at {}: {}", brain.jnpc().getPlainTextName(),
						this.pillarGoal != null ? this.pillarGoal.toShortString() : "?", brain.pillar().problem());
				this.pillarGoal = null;
				this.phase = Phase.CHOOSING;
			}
			case DONE -> {
				this.pillarGoal = null;
				this.phase = Phase.CHOOSING;
				this.handleFullBag(brain);
			}
		}
	}

	/**
	 * No topo da torre, nesta ordem: bolsa cheia → desce; o bloco-alvo mais perto que o JNPC alcança e
	 * vê → quebra; folhas naturais tapando um alvo → quebra a primeira; um alvo que a MESMA coluna
	 * alcança subindo mais → sobe; nada disso → desce.
	 *
	 * @param brain o cérebro
	 */
	private void workFromPillar(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		PillarClimb pillar = brain.pillar();
		if (ExpeditionBag.of(jnpc).isFull()) {
			pillar.descend();
			return;
		}
		List<BlockPos> goals = this.pillarGoals(brain);
		BlockPos best = null;
		for (BlockPos pos : goals) {
			if (BlockReach.canHitSafely(jnpc, pos) && (best == null || pos.distSqr(jnpc.blockPosition()) < best.distSqr(jnpc.blockPosition()))) {
				best = pos;
			}
		}
		if (best != null) {
			this.candidates.remove(best);
			this.highTargets.remove(best);
			this.skipped.remove(best); // estava "para trás" só por falta de alcance
			this.startBreaking(brain, best, false);
			return;
		}
		BlockPos leaf = this.leafToClearFromPillar(brain, goals);
		if (leaf != null) {
			this.pillarLeafBudget--;
			this.target = leaf;
			this.targetIsAccess = false;
			this.targetIsPillarLeaf = true;
			this.phase = Phase.BREAKING;
			brain.breaker().start(leaf);
			return;
		}
		int higher = 0;
		for (BlockPos pos : goals) {
			int height = pillar.heightToReach(pos);
			if (height > 0 && (higher == 0 || height < higher)) {
				higher = height;
			}
		}
		if (higher > 0) {
			pillar.raiseTo(higher);
			return;
		}
		IStillHere.LOGGER.info("JNPC of {} has nothing more to reach from the {}-block pillar ({} target(s) left: {}; eyes at {})",
				jnpc.getPlainTextName(), pillar.height(), goals.size(), goals.stream().map(pos -> pos.toShortString() + " range=" + jnpc.isWithinBlockInteractionRange(pos, 0.0)
						+ " hit=" + BlockReach.canHit(jnpc, pos) + " h=" + pillar.heightToReach(pos)).toList(),
				jnpc.getEyePosition());
		pillar.descend();
	}

	/**
	 * Os blocos que valem como alvo lá de cima da torre: o que motivou a torre, os outros blocos altos
	 * e a lista comum (troncos revelados). Os "para trás" por falta de alcance valem de novo aqui.
	 *
	 * @param brain o cérebro
	 * @return os alvos ainda válidos
	 */
	private List<BlockPos> pillarGoals(JnpcBrain brain) {
		List<BlockPos> goals = new ArrayList<>();
		if (this.pillarGoal != null && this.isTargetBlock(brain, this.pillarGoal, true)) {
			goals.add(this.pillarGoal);
		}
		for (BlockPos pos : this.highTargets) {
			if (!goals.contains(pos) && this.isTargetBlock(brain, pos, true)) {
				goals.add(pos);
			}
		}
		for (BlockPos pos : this.candidates) {
			if (!goals.contains(pos) && this.isValid(brain, pos)) {
				goals.add(pos);
			}
		}
		return goals;
	}

	/**
	 * Lá de cima da torre: um tronco ao alcance do braço, mas tapado por folhas naturais? Devolve a
	 * primeira folha da linha de visão com menos folhas (igual a tryClearView, mas uma por vez e sem
	 * andar), se ainda houver orçamento de folhas para esta torre.
	 *
	 * @param brain o cérebro
	 * @param goals os alvos
	 * @return a folha a quebrar, ou {@code null}
	 */
	private @Nullable BlockPos leafToClearFromPillar(JnpcBrain brain, List<BlockPos> goals) {
		if (this.pillarLeafBudget <= 0) {
			return null;
		}
		JnpcPlayer jnpc = brain.jnpc();
		ServerLevel level = jnpc.level();
		Vec3 eyes = jnpc.getEyePosition();
		List<BlockPos> best = null;
		for (BlockPos goal : goals) {
			if (!jnpc.isWithinBlockInteractionRange(goal, 0.0) || !this.loadedIs(brain, goal, BlockTags.LOGS)) {
				continue;
			}
			for (Direction direction : Direction.values()) {
				BlockPos neighborPos = goal.relative(direction);
				BlockState neighbor = BlockReach.loadedState(level, neighborPos);
				if (neighbor == null || !BlockReach.isOpen(level, neighborPos, neighbor)) {
					continue;
				}
				for (Vec3 aim : BlockReach.faceAims(goal, direction)) {
					List<BlockPos> leaves = leavesOnLine(level, eyes, aim, goal);
					if (leaves != null && !leaves.isEmpty() && (best == null || leaves.size() < best.size())) {
						best = leaves;
					}
				}
			}
		}
		if (best == null) {
			return null;
		}
		BlockPos first = best.getFirst();
		boolean ok = !this.badPillarLeaves.contains(first) && BlockReach.canHitSafely(jnpc, first) && this.isSafeAccess(brain, first);
		return ok ? first : null;
	}

	/**
	 * Bolsa cheia depois de um bloco (ou ao descer da torre): no modo árvore, para de cortar e passa
	 * ao replantio (a patrulha leva a bolsa ao baú depois, PatrolBehavior.checkFullBag); senão, esvazia
	 * no Baú de Expedição e volta a ESTE mesmo comportamento (sem baú, segue para a próxima linha).
	 *
	 * @param brain o cérebro
	 */
	private void handleFullBag(JnpcBrain brain) {
		if (!ExpeditionBag.of(brain.jnpc()).isFull()) {
			return;
		}
		if (this.treeReturn != null) {
			this.finish(brain, "a bolsa encheu");
			return;
		}
		IStillHere.LOGGER.info("JNPC of {}: expedition bag is full during \"{}\" ({} block(s))",
				brain.jnpc().getPlainTextName(), this.task.describe(), this.brokenCount);
		brain.depositThen(this, brain.taskIndex(), brain.taskIndex() + 1);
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
		// Bloco-alvo pedido pela tarefa: folhas pedidas podem ir com tesoura; bloco de acesso, nunca.
		brain.breaker().start(pos, !access);
	}

	/**
	 * Tenta começar uma ponte para o bloco não alcançado mais perto (de bridgeTargets), a partir da
	 * beira onde o caminho parou. Cada bloco ganha no máximo uma tentativa. Ponte para tronco =
	 * temporária.
	 *
	 * @param brain o cérebro
	 * @return {@code true} se uma ponte começou (a fase passa a ser BRIDGE)
	 */
	private boolean tryStartBridge(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		while (!this.bridgeTargets.isEmpty()) {
			BlockPos goal = null;
			for (BlockPos pos : this.bridgeTargets.keySet()) {
				if (goal == null || pos.distSqr(jnpc.blockPosition()) < goal.distSqr(jnpc.blockPosition())) {
					goal = pos;
				}
			}
			BlockPos edge = this.bridgeTargets.remove(goal);
			this.bridgeTried.add(goal);
			if (!this.isTargetBlock(brain, goal, true)) {
				continue; // já saiu ou mudou
			}
			BridgeBuilder.Plan plan = BridgeBuilder.plan(jnpc, edge, goal);
			if (plan == null || !this.isInsideArea(plan.landing())) {
				// Sem vão para cobrir dali (o bloco é inalcançável por outro motivo), ou a ponte sairia da área.
				IStillHere.LOGGER.info("JNPC of {} found no bridge to {} from {}{}", jnpc.getPlainTextName(), goal.toShortString(),
						edge.toShortString(), plan == null ? ": " + BridgeBuilder.lastPlanProblem()
								: " (landing " + plan.landing().toShortString() + " is outside the area)");
				continue;
			}
			boolean temporary = this.loadedIs(brain, goal, BlockTags.LOGS);
			if (brain.bridge().begin(plan, goal, temporary, this)) {
				this.bridgeGoal = goal;
				this.phase = Phase.BRIDGE;
				return true;
			}
			IStillHere.LOGGER.info("JNPC of {} could not start a bridge to {}: {}", jnpc.getPlainTextName(),
					goal.toShortString(), brain.bridge().problem());
		}
		return false;
	}

	/**
	 * Construindo a ponte. Do outro lado, os blocos que tinham ficado fora de alcance (e o da ponte)
	 * voltam para a lista: dali o caminho pode chegar.
	 *
	 * @param brain o cérebro
	 */
	private void tickBridge(JnpcBrain brain) {
		BridgeBuilder.Status status = brain.bridge().tick();
		if (status == BridgeBuilder.Status.WORKING) {
			return;
		}
		if (status == BridgeBuilder.Status.DONE) {
			List<BlockPos> retry = new ArrayList<>(this.bridgeTargets.keySet());
			if (this.bridgeGoal != null) {
				retry.add(this.bridgeGoal);
			}
			for (BlockPos pos : retry) {
				this.skipped.remove(pos);
				this.bridgeTried.remove(pos);
				if (!this.candidates.contains(pos)) {
					this.candidates.add(pos);
				}
			}
			this.bridgeTargets.clear();
		}
		this.bridgeGoal = null;
		this.phase = Phase.CHOOSING;
	}

	/**
	 * Encerra a tarefa: leva a bolsa ao Baú de Expedição (se houver) e passa para a próxima linha do
	 * livro. No modo árvore, passa para o replantio (TreeReplantBehavior), que depois volta à patrulha.
	 *
	 * @param brain  o cérebro
	 * @param reason o motivo, para o log
	 */
	private void finish(JnpcBrain brain, String reason) {
		if (this.treeReturn != null) {
			// Corte encerrado: a árvore deixa de ser "pela metade". EXCEÇÃO: com a bolsa cheia a anotação
			// fica, e a patrulha retoma esta árvore depois de esvaziar a bolsa (forUnfinishedTree).
			if (!ExpeditionBag.of(brain.jnpc()).isFull()) {
				brain.jnpc().removeData(ModAttachments.TREE_CUT.get());
			}
			IStillHere.LOGGER.info("JNPC of {} stopped cutting the tree after {} log(s) and {} access block(s): {}",
					brain.jnpc().getPlainTextName(), this.brokenCount, this.accessCount, reason);
			brain.resumeBehavior(new TreeReplantBehavior(this.cutLogs, this.treeReturn));
			return;
		}
		IStillHere.LOGGER.info("JNPC of {} finished \"{}\" after {} block(s) and {} access block(s): {}",
				brain.jnpc().getPlainTextName(), this.task.describe(), this.brokenCount, this.accessCount, reason);
		int next = brain.taskIndex() + 1;
		if (brain.bridge().nextRemovalStart() != null) {
			// Pontes temporárias (para troncos): desmonta antes de seguir para a próxima linha.
			brain.resumeBehavior(new BridgeCleanupBehavior(null, done -> done.depositThen(null, next, next)));
			return;
		}
		brain.depositThen(null, next, next);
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
			if (near.equals(broken) || !this.isInsideArea(near) || this.hiddenVein.contains(near) || this.tooDeep.contains(near)) {
				continue;
			}
			// Só os escondidos: os que já estão à mostra entraram pela addExposedNeighbors ou pela busca.
			if (this.isTargetBlock(brain, near) && !BlockReach.hasOpenFace(brain.jnpc().level(), near)) {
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
			if (BlockReach.hasOpenFace(brain.jnpc().level(), hidden)) {
				this.candidates.add(hidden); // ficou à mostra enquanto isso: é um alvo comum
				return true;
			}
			List<BlockPos> path = this.planAccess(brain, hidden);
			if (path == null) {
				// Não vai para "skipped" (que seria para sempre): ele só sai da lista do veio. Se ficar à
				// mostra depois (ex.: o miolo de um tronco 2x2 quando os troncos de fora saem), volta como
				// alvo comum pela addExposedNeighbors ou pela próxima busca.
				this.tooDeep.add(hidden);
				IStillHere.LOGGER.info("JNPC of {} left hidden block at {} for now: too deep (more than {} safe access block(s))",
						brain.jnpc().getPlainTextName(), hidden.toShortString(), accessLimit());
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
				BlockState state = BlockReach.loadedState(level, next);
				if (state == null) {
					continue;
				}
				// O caminho tem que terminar num espaço aberto com chão perto, onde o JNPC consiga ficar
				// (um espaço aberto sobre o vazio, do lado de fora de um penhasco, não serve).
				BlockPos spot = BlockReach.isOpen(level, next, state) ? BlockReach.standingSpot(level, next) : null;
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
				BlockState headState = BlockReach.loadedState(level, head);
				if (headState == null) {
					return null;
				}
				if (!BlockReach.isOpen(level, head, headState)) {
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
		BlockState state = BlockReach.loadedState(level, pos);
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
			BlockState neighbor = BlockReach.loadedState(level, pos.relative(direction));
			if (neighbor == null) {
				return false;
			}
			// Trava dos líquidos: abrir este bloco deixaria lava ou água escorrer para o caminho.
			if (!neighbor.getFluidState().isEmpty()) {
				return false;
			}
		}
		// Trava da queda: areia, cascalho (blocos "Fallable") em cima cairiam no JNPC.
		BlockState above = BlockReach.loadedState(level, pos.above());
		if (above == null || above.getBlock() instanceof Fallable) {
			return false;
		}
		// Trava do buraco: pedra com caverna embaixo abriria um buraco onde o JNPC pode cair. Folhas
		// ficam no alto, fora do caminho a pé, então essa trava não vale para elas.
		if (!leaves) {
			BlockPos belowPos = pos.below();
			BlockState below = BlockReach.loadedState(level, belowPos);
			if (below == null || (BlockReach.isOpen(level, belowPos, below) && !this.openedAccess.contains(belowPos))) {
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
		BlockState state = BlockReach.loadedState(level, next);
		if (state != null && BlockReach.isOpen(level, next, state)) {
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
		this.skipUnreachable(brain, goal, reason);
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
		BlockState state = BlockReach.loadedState(brain.jnpc().level(), pos);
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
		int budget = accessLimit() - this.accessUsed.getOrDefault(log, 0);
		if (budget <= 0) {
			return false;
		}
		List<BlockPos> best = leavesHiding(jnpc, log);
		if (best == null || best.size() > budget) {
			return false;
		}
		for (BlockPos leaf : best) {
			if (!this.isSafeAccess(brain, leaf)) {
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
	 * As folhas naturais que escondem um tronco dos olhos do JNPC: a linha de visão (até o centro ou as
	 * quinas de uma face do tronco) que só esbarra em folhas naturais, e no menor número delas.
	 *
	 * <p>Vale também para um tronco ENVOLVIDO por folhas nos 6 lados (a ponta de um galho no meio da
	 * copa, achada no teste da árvore gigante da selva em 2026-12-07): a face pode dar para uma folha,
	 * que entra na lista como a última a quebrar. Antes só valiam faces que davam para o ar.
	 *
	 * <p>Usado pelo coletar (tryClearView) e pela escada caracol (TrunkSpiral, galho escondido).
	 *
	 * @param jnpc o JNPC (olhos e alcance do braço)
	 * @param log  o tronco
	 * @return as folhas, da mais perto para a mais longe, todas ao alcance do braço e nenhuma embaixo
	 *         dos pés; {@code null} se não é tronco, se nenhuma linha serve ou se já está à vista
	 */
	static @Nullable List<BlockPos> leavesHiding(JnpcPlayer jnpc, BlockPos log) {
		ServerLevel level = jnpc.level();
		BlockState logState = BlockReach.loadedState(level, log);
		if (logState == null || !logState.is(BlockTags.LOGS)) {
			return null;
		}
		Vec3 eyes = jnpc.getEyePosition();
		List<BlockPos> best = null;
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = log.relative(direction);
			BlockState neighbor = BlockReach.loadedState(level, neighborPos);
			if (neighbor == null || !(BlockReach.isOpen(level, neighborPos, neighbor) || isNaturalLeaves(neighbor))) {
				continue;
			}
			for (Vec3 aim : BlockReach.faceAims(log, direction)) {
				List<BlockPos> leaves = leavesOnLine(level, eyes, aim, log);
				if (leaves != null && !leaves.isEmpty() && (best == null || leaves.size() < best.size())) {
					best = leaves;
				}
			}
		}
		if (best == null) {
			return null;
		}
		for (BlockPos leaf : best) {
			if (!jnpc.isWithinBlockInteractionRange(leaf, 0.0) || BlockReach.isUnderFeet(jnpc, leaf)) {
				return null;
			}
		}
		return best;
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
			BlockState state = BlockReach.loadedState(level, pos);
			if (state == null) {
				return Boolean.FALSE;
			}
			if (isNaturalLeaves(state)) {
				list.add(pos.immutable()); // pos é reaproveitado a cada bloco: guarda uma cópia
				return null;
			}
			return BlockReach.isOpen(level, pos, state) ? null : Boolean.FALSE;
		}, list -> Boolean.FALSE);
		return reached ? leaves : null;
	}

	// ------------------------------------------------------------------------------------------
	// Busca
	// ------------------------------------------------------------------------------------------

	/**
	 * Fixa o cubo da tarefa: o raio em volta da base, em todas as direções.
	 *
	 * @param brain  o cérebro
	 * @param radius o raio
	 */
	private void setArea(JnpcBrain brain, int radius) {
		BlockPos center = brain.home().blockPos();
		ServerLevel level = brain.jnpc().level();
		this.minX = center.getX() - radius;
		this.maxX = center.getX() + radius;
		this.minZ = center.getZ() - radius;
		this.maxZ = center.getZ() + radius;
		// A altura fica dentro do mundo (getMinY/getMaxY: fundo e teto de construção da dimensão).
		this.minY = Math.max(level.getMinY(), center.getY() - radius);
		this.maxY = Math.min(level.getMaxY(), center.getY() + radius);
	}

	/**
	 * Modo árvore: aumenta o cubo de trabalho até cobrir todos os troncos da árvore, mais
	 * TREE_AREA_MARGIN blocos de folga em cada direção (a torre ao lado do tronco, as folhas do
	 * caminho). Nunca diminui o cubo. A altura continua dentro do mundo.
	 *
	 * <p>Chamado por forPatrolTree e forUnfinishedTree, depois de setArea.
	 *
	 * @param brain o cérebro
	 * @param logs  os troncos da árvore
	 */
	private void expandAreaTo(JnpcBrain brain, Collection<BlockPos> logs) {
		ServerLevel level = brain.jnpc().level();
		for (BlockPos log : logs) {
			this.minX = Math.min(this.minX, log.getX() - TREE_AREA_MARGIN);
			this.maxX = Math.max(this.maxX, log.getX() + TREE_AREA_MARGIN);
			this.minZ = Math.min(this.minZ, log.getZ() - TREE_AREA_MARGIN);
			this.maxZ = Math.max(this.maxZ, log.getZ() + TREE_AREA_MARGIN);
			this.minY = Math.max(level.getMinY(), Math.min(this.minY, log.getY() - TREE_AREA_MARGIN));
			this.maxY = Math.min(level.getMaxY(), Math.max(this.maxY, log.getY() + TREE_AREA_MARGIN));
		}
	}

	/**
	 * Junta TODOS os troncos ligados a um tronco (busca em largura, inclusive na diagonal), até
	 * MAX_TREE_LOGS. Diferente de exploreTree, não para na primeira folha: é a árvore inteira.
	 *
	 * @param level o mundo
	 * @param start o tronco de baixo (posição fixa)
	 * @return os troncos (o primeiro incluso)
	 */
	static Set<BlockPos> collectTreeLogs(ServerLevel level, BlockPos start) {
		Set<BlockPos> logs = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		logs.add(start);
		queue.add(start);
		while (!queue.isEmpty() && logs.size() < MAX_TREE_LOGS) {
			BlockPos log = queue.poll();
			for (BlockPos near : BlockPos.betweenClosed(log.offset(-1, -1, -1), log.offset(1, 1, 1))) {
				if (!logs.contains(near)) {
					BlockState state = BlockReach.loadedState(level, near);
					if (state != null && state.is(BlockTags.LOGS)) {
						BlockPos copy = near.immutable(); // betweenClosed reaproveita o mesmo objeto
						logs.add(copy);
						queue.add(copy);
					}
				}
			}
		}
		return logs;
	}

	/**
	 * Começa uma busca nova no cubo em volta da base. Esquece a lista antiga e o teste de árvores (o
	 * mundo pode ter mudado), mas mantém os blocos que deram errado e os do veio escondido.
	 *
	 * @param brain o cérebro
	 */
	private void startScan(JnpcBrain brain) {
		this.setArea(brain, this.task.radius());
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
			BlockState state = BlockReach.loadedState(level, pos);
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
		if (this.treeReturn != null) {
			// Modo árvore: sem busca no cubo, então os galhos tortos (acácia, carvalho escuro), ligados
			// só pela diagonal, também entram aqui.
			for (BlockPos near : BlockPos.betweenClosed(broken.offset(-1, -1, -1), broken.offset(1, 1, 1))) {
				BlockPos neighbor = near.immutable(); // betweenClosed reaproveita o mesmo objeto
				if (!this.candidates.contains(neighbor) && this.isInsideArea(neighbor) && this.isValid(brain, neighbor)) {
					this.candidates.add(neighbor);
				}
			}
			return;
		}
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
		return this.isTargetBlock(brain, pos) && BlockReach.hasOpenFace(brain.jnpc().level(), pos);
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
		return this.isTargetBlock(brain, pos, false);
	}

	/**
	 * Igual a {@link #isTargetBlock(JnpcBrain, BlockPos)}, podendo valer também para um bloco anotado
	 * como "deu errado" (usado pela torre, que tenta de novo os blocos altos).
	 *
	 * @param brain         o cérebro
	 * @param pos           o bloco
	 * @param ignoreSkipped {@code true} para não olhar a lista "deu errado"
	 * @return {@code true} se é alvo
	 */
	private boolean isTargetBlock(JnpcBrain brain, BlockPos pos, boolean ignoreSkipped) {
		ServerLevel level = brain.jnpc().level();
		BlockState state = BlockReach.loadedState(level, pos);
		if (state == null || !state.is(this.task.tag()) || (!ignoreSkipped && this.skipped.contains(pos))) {
			return false;
		}
		if (!passesTargetRules(brain.jnpc(), level, pos, state, this.task.tag())) {
			return false;
		}
		return !state.is(BlockTags.LOGS) || this.isNaturalLog(level, pos);
	}

	/**
	 * As regras de um bloco-alvo que não dependem da memória da tarefa: não encosta em lava nem na beira
	 * de um chunk descarregado, não tem areia/cascalho em cima, folha só natural, sem blocos de fungo do
	 * Nether, e o jogador tem com que quebrá-lo. A regra da árvore natural (troncos) fica de fora: quem
	 * chama a confere (ela é cara e cada um guarda o resultado do seu jeito).
	 *
	 * <p>Usada pela tarefa no mundo e pelo WorkScanner (Fase 4, etapa 6), que anota os blocos-alvo da
	 * área quando o JNPC sai do mundo: assim os dois contam os mesmos blocos.
	 *
	 * @param player o jogador (ferramentas do inventário)
	 * @param level  o mundo
	 * @param pos    o bloco
	 * @param state  o bloco que está ali (já conferido como da tag)
	 * @param tag    a tag da tarefa
	 * @return {@code true} se passa nas regras
	 */
	public static boolean passesTargetRules(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, TagKey<Block> tag) {
		return passesTargetRules(player, level, pos, state, tag, true);
	}

	/**
	 * Igual a {@link #passesTargetRules(ServerPlayer, ServerLevel, BlockPos, BlockState, TagKey)}, com a
	 * escolha de conferir ou não a ferramenta. A "foto" de um lugar de expedição (ExpeditionPlaces) é
	 * tirada com o jogador real, que pode estar sem picareta naquele momento: a ferramenta só importa na
	 * hora do trabalho longe (FarWork confere de novo, bloco a bloco).
	 *
	 * @param player    quem quebraria
	 * @param level     o mundo
	 * @param pos       o bloco
	 * @param state     o estado do bloco
	 * @param tag       a tag da tarefa
	 * @param checkTool {@code true} = exige uma ferramenta que quebre o bloco
	 * @return {@code true} se passa nas regras
	 */
	public static boolean passesTargetRules(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, TagKey<Block> tag,
			boolean checkTool) {
		for (Direction direction : Direction.values()) {
			BlockState neighbor = BlockReach.loadedState(level, pos.relative(direction));
			if (neighbor == null) {
				return false; // na beira de um chunk descarregado: fica para depois
			}
			if (neighbor.getFluidState().is(FluidTags.LAVA)) {
				return false; // segurança: a lava poderia escorrer para o JNPC
			}
		}
		BlockState above = BlockReach.loadedState(level, pos.above());
		if (above != null && above.getBlock() instanceof Fallable && !above.is(tag)) {
			return false; // segurança: areia ou cascalho cairiam no JNPC (a não ser que sejam o próprio alvo)
		}
		// Folhas pedidas pela tarefa: só as naturais (decisão do usuário na Fase 3).
		if (state.is(BlockTags.LEAVES) && !isNaturalLeaves(state)) {
			return false;
		}
		// Blocos de fungo do Nether (tag minecraft:wart_blocks): não têm a marca "natural/colocado" das
		// folhas, então o JNPC não teria como poupar os de construções. Decisão do usuário no fechamento
		// da Fase 3: ignorados por enquanto, mesmo pedidos pela tarefa.
		// TODO(futuro): regra própria para eles (ver "Atualizações futuras" no DESIGN.md).
		if (state.is(BlockTags.WART_BLOCKS)) {
			return false;
		}
		return !checkTool || BlockBreaker.canBreak(player, state, true);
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
		Set<BlockPos> visited = new HashSet<>();
		boolean natural = exploreTree(level, start, visited);
		(natural ? this.naturalLogs : this.builtLogs).addAll(visited);
		return natural;
	}

	/**
	 * Diz se um tronco faz parte de uma árvore natural, sem guardar nada (usado pela colheita da
	 * patrulha para achar árvores). Ver isNaturalLog.
	 *
	 * @param level  o mundo
	 * @param logPos o tronco
	 * @return {@code true} se é de árvore natural
	 */
	static boolean isNaturalTree(ServerLevel level, BlockPos logPos) {
		return exploreTree(level, logPos.immutable(), new HashSet<>());
	}

	/**
	 * Busca em largura (BFS: visita os troncos a partir do primeiro, vizinho por vizinho, inclusive
	 * na diagonal) até achar uma folha natural encostada num deles.
	 *
	 * <p>Pública para o WorkScanner (Fase 4, etapa 6), que guarda os troncos visitados para não
	 * examinar a mesma árvore duas vezes.
	 *
	 * @param level   o mundo
	 * @param start   o primeiro tronco (posição fixa, não mutável)
	 * @param visited recebe os troncos visitados
	 * @return {@code true} se achou folha natural antes de passar de MAX_TREE_LOGS troncos
	 */
	public static boolean exploreTree(ServerLevel level, BlockPos start, Set<BlockPos> visited) {
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		visited.add(start);
		queue.add(start);
		while (!queue.isEmpty() && visited.size() <= MAX_TREE_LOGS) {
			BlockPos log = queue.poll();
			for (Direction direction : Direction.values()) {
				BlockState beside = BlockReach.loadedState(level, log.relative(direction));
				if (beside != null && isNaturalLeaves(beside)) {
					return true;
				}
			}
			// Troncos vizinhos, inclusive nas diagonais (galhos de acácia e carvalho escuro são tortos).
			for (BlockPos near : BlockPos.betweenClosed(log.offset(-1, -1, -1), log.offset(1, 1, 1))) {
				if (!visited.contains(near)) {
					BlockState nearState = BlockReach.loadedState(level, near);
					if (nearState != null && nearState.is(BlockTags.LOGS)) {
						BlockPos copy = near.immutable(); // betweenClosed reaproveita o mesmo objeto
						visited.add(copy);
						queue.add(copy);
					}
				}
			}
		}
		// Grande demais sem achar folha natural: tratado como construção (ver MAX_TREE_LOGS).
		return false;
	}

	/**
	 * Nome da propriedade que alguns mods usam no lugar de "persistent" para marcar a folha que nasceu
	 * com a árvore (ex.: Joshua Leaves do Regions Unexplored: natural=true no mundo, false se colocada
	 * por jogador). Achado nos testes das árvores de mods (2026-12-08).
	 */
	private static final String NATURAL_PROPERTY = "natural";

	/**
	 * Diz se um bloco é uma folha que nasceu com a árvore.
	 *
	 * <p>Três casos, nesta ordem:
	 * <ol>
	 *   <li>folha comum (tem a propriedade "persistent" do jogo): natural se persistent = false;</li>
	 *   <li>folha de mod sem "persistent" mas com uma propriedade booleana "natural": usa o valor dela;</li>
	 *   <li>folha sem nenhuma das duas: conta como natural (não há como saber; o tronco ainda precisa
	 *       estar em pé sobre o solo de árvore, ver isTreeBase). ARMADILHA: uma construção com essa
	 *       folha pode ser vista como árvore.</li>
	 * </ol>
	 *
	 * @param state um bloco
	 * @return {@code true} se é folha natural (não colocada por jogador)
	 */
	public static boolean isNaturalLeaves(BlockState state) {
		if (!state.is(BlockTags.LEAVES)) {
			return false;
		}
		if (state.hasProperty(LeavesBlock.PERSISTENT)) {
			return !state.getValue(LeavesBlock.PERSISTENT);
		}
		// Property<?>: uma propriedade de bloco (ex.: "half", "natural"); getProperties lista todas.
		for (Property<?> property : state.getProperties()) {
			if (property.getName().equals(NATURAL_PROPERTY) && property instanceof BooleanProperty natural) {
				return state.getValue(natural);
			}
		}
		return true;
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
		String pillar = this.phase == Phase.PILLAR || this.targetIsPillarLeaf ? ", numa torre de blocos"
				: this.phase == Phase.SPIRAL ? ", numa escada caracol" : "";
		if (this.treeReturn != null) {
			return "cortando uma árvore na patrulha (" + this.brokenCount + " troncos, " + this.accessCount + " folhas no caminho" + pillar + ")";
		}
		String doing = this.task.isMining() ? "minerando" : "coletando";
		return doing + " " + this.task.target() + " (raio " + this.task.radius() + ", " + this.brokenCount + " blocos, "
				+ this.accessCount + " de acesso" + pillar + ")";
	}
}
