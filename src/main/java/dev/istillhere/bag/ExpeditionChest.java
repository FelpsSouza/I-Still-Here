/*
 * ExpeditionChest.java: o Baú de Expedição, o armazenamento onde o JNPC guarda a bolsa de expedição.
 *
 * Duas partes:
 *  1. ESCOLHA: Shift + botão direito num baú (ou outro armazenamento) segurando o To Do List grava
 *     o baú no livro (onRightClickBlock).
 *  2. DEPÓSITO: o JNPC abre o baú pelo caminho normal do jogador e passa a bolsa de expedição para
 *     dentro dele (deposit). Quem anda até o baú é o DepositBehavior. No cálculo longe (Fase 4,
 *     etapa 7c, FarDeposit), quem guarda pode ser o jogador ou o JNPC ainda sem conexão: aí o mod só
 *     dispara o evento de clique, sem abrir a tela (depositByEvent).
 *
 * REGRAS (DESIGN.md, "Regras da bolsa e do Baú de Expedição", e decisões da etapa 5 da Fase 3):
 *  - vale qualquer bloco com a capability de itens do NeoForge (baú, barril, caixa de shulker, baús
 *    de outros mods). O mod nunca pergunta "é um baú?": pergunta ao NeoForge se ali há um inventário;
 *  - exceto os blocos da tag i_still_here:jnpc_chest_refused (fornalhas, funil, suporte de poções...:
 *    têm inventário, mas não servem para guardar coisas; os baús de loot do Lootr, que guardam um
 *    conteúdo separado para cada jogador) e o baú de sobra (some quando fica vazio);
 *  - só o jogador do livro escolhe; um livro sem jogador passa a ser de quem escolheu;
 *  - só vale um baú que o jogador poderia abrir normalmente: área protegida (proteção do spawn,
 *    borda do mundo), tranca e mods de claim recusam;
 *  - clicar em outro baú troca o escolhido; clicar de novo no mesmo baú desmarca.
 *
 * CAPABILITY (NeoForge): um "serviço" que um bloco, entidade ou item oferece a outros mods por um nome
 * comum. Capabilities.Item.BLOCK é o serviço "inventário de itens de um bloco": quem tem (de qualquer
 * mod) devolve um ResourceHandler<ItemResource>, com o qual se põem e tiram itens. O baú duplo já
 * vem combinado num inventário só.
 *
 * ORDEM DO OUVINTE: ele é registrado com prioridade BAIXA (EventPriority.LOW, em IStillHere). Os mods
 * de claim ouvem o mesmo evento na prioridade normal e o CANCELAM quando o jogador não pode mexer
 * ali; ouvintes que não pedem "receiveCanceled" nem são chamados num evento cancelado. Assim a recusa
 * do claim vale para a escolha sem código específico de nenhum mod.
 *
 * DOS DOIS LADOS: o evento roda no cliente e no servidor (o cliente prevê o clique). Só o servidor
 * decide e grava; o cliente só cancela o clique para a tela do livro não abrir por cima.
 *
 * TRANSAÇÃO (NeoForge): as mudanças feitas num inventário dentro de uma transação só valem no
 * commit(). Se algo der errado antes (erro, servidor caindo no meio), nada muda: tudo ou nada.
 *
 * CONEXÕES: onRightClickBlock ligado em IStillHere; grava no livro pelo ToDoListBook; consulta o
 * OverflowChests; deposit é chamado pelo DepositBehavior e troca a ExpeditionBag do JNPC.
 */
package dev.istillhere.bag;

import dev.istillhere.IStillHere;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.TriState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jetbrains.annotations.Nullable;

/**
 * Escolha do Baú de Expedição com o livro e depósito da bolsa pelo JNPC.
 */
public final class ExpeditionChest {

	/**
	 * TAG de blocos: uma lista com nome, definida em arquivo JSON (data/i_still_here/tags/block/
	 * jnpc_chest_refused.json), que o host do servidor pode mudar por datapack sem mexer no código.
	 * Os blocos dela têm inventário, mas são recusados como Baú de Expedição: numa fornalha, o
	 * carvão iria para o espaço do combustível; num funil, os itens iriam embora.
	 */
	public static final TagKey<Block> REFUSED = TagKey.create(Registries.BLOCK,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_chest_refused"));

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ExpeditionChest() {
	}

	/**
	 * Evento "jogador clicou com o botão direito num bloco". Só age com Shift apertado e o To Do List
	 * na mão; nos outros casos não faz nada e o jogo segue normal.
	 *
	 * <p>Com Shift e o livro, o clique é SEMPRE "segurado", em qualquer bloco: a tela do livro nunca
	 * abre (decisão do usuário no fechamento da Fase 3). Num bloco que não guarda itens (terra, porta)
	 * nada acontece, nem mensagem.
	 *
	 * <p>Cancelar o evento com {@code SUCCESS} quer dizer "já tratei este clique": o baú não abre e a
	 * tela do livro também não. O braço balança como num clique normal.
	 *
	 * <p>O evento roda uma vez para cada mão; o livro na mão secundária também vale.
	 *
	 * @param event o evento do NeoForge (jogador, mão, bloco, face)
	 */
	public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
		Player player = event.getEntity();
		ItemStack book = event.getItemStack();
		if (player instanceof JnpcPlayer || player.isSpectator() || !player.isShiftKeyDown()
				|| !ToDoListBook.isToDoList(book)) {
			return;
		}
		Level level = event.getLevel();
		BlockPos pos = event.getPos();
		if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
			// Cliente: só "segura" o clique, para a tela do livro não abrir. Quem decide é o
			// servidor, que recebe o clique do mesmo jeito.
			cancel(event);
			return;
		}
		cancel(event);
		if (serverLevel.getCapability(Capabilities.Item.BLOCK, pos, null) == null) {
			return; // não guarda itens: nada acontece (nem mensagem)
		}
		choose(serverPlayer, serverLevel, pos, book);
	}

	/**
	 * Cancela o clique como "tratado".
	 *
	 * @param event o evento
	 */
	private static void cancel(PlayerInteractEvent.RightClickBlock event) {
		event.setCanceled(true);
		event.setCancellationResult(InteractionResult.SUCCESS);
	}

	/**
	 * Confere tudo e grava (ou desmarca) o baú no livro. Cada recusa vira uma mensagem no chat.
	 *
	 * @param player quem clicou
	 * @param level  o mundo
	 * @param pos    o bloco clicado
	 * @param book   o To Do List na mão
	 */
	private static void choose(ServerPlayer player, ServerLevel level, BlockPos pos, ItemStack book) {
		String problem = storageProblem(level, pos);
		if (problem != null) {
			player.sendOverlayMessage(Component.literal("Não dá para usar como Baú de Expedição: " + problem + "."));
			return;
		}
		Optional<UUID> owner = ToDoListBook.getOwner(book);
		if (owner.isPresent() && !owner.get().equals(player.getUUID())) {
			player.sendSystemMessage(Component.literal("Este To Do List é de outro jogador: só ele escolhe o Baú de Expedição."));
			return;
		}
		problem = accessProblem(player, level, pos);
		if (problem != null) {
			player.sendSystemMessage(Component.literal("Não dá para usar este baú: " + problem + "."));
			return;
		}
		if (owner.isEmpty()) {
			ToDoListBook.setOwner(book, player.getUUID());
			player.sendSystemMessage(Component.literal("Este To Do List agora é seu."));
		}

		GlobalPos chest = GlobalPos.of(level.dimension(), pos.immutable());
		if (ToDoListBook.getExpeditionChest(book).filter(chest::equals).isPresent()) {
			// Mesmo baú de novo: desmarca (o JNPC fica sem Baú de Expedição).
			ToDoListBook.clearExpeditionChest(book);
			player.sendSystemMessage(Component.literal("Baú de Expedição desmarcado. Sem ele, seu personagem guarda o que "
					+ "coletar na bolsa e você recebe tudo quando entrar."));
			IStillHere.LOGGER.info("{} cleared the expedition chest at {}", player.getPlainTextName(), pos.toShortString());
			return;
		}
		ToDoListBook.setExpeditionChest(book, chest);
		player.sendSystemMessage(Component.literal("Baú de Expedição definido em " + pos.toShortString()
				+ ". Seu personagem vai guardar nele o que coletar. (Clique de novo no mesmo baú para desmarcar.)"));
		IStillHere.LOGGER.info("{} chose the expedition chest at {} in {}", player.getPlainTextName(), pos.toShortString(),
				level.dimension().identifier());
	}

	/**
	 * Confere se o bloco serve para guardar coisas: tem inventário (capability), não está na tag de
	 * recusados e não é um baú de sobra. Usado na escolha e no comando de teste.
	 *
	 * <p>{@code getCapability(..., null)}: a face {@code null} pede o inventário "inteiro", sem lado
	 * (num barril é o mesmo; numa fornalha, cada lado mostraria só uma parte).
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return o motivo da recusa, ou {@code null} se serve
	 */
	public static @Nullable String storageProblem(ServerLevel level, BlockPos pos) {
		if (level.getCapability(Capabilities.Item.BLOCK, pos, null) == null) {
			return "este bloco não guarda itens";
		}
		if (level.getBlockState(pos).is(REFUSED)) {
			return "este bloco não serve para guardar coisas";
		}
		if (OverflowChests.isOverflowChest(level, pos)) {
			return "o baú de sobra some quando fica vazio";
		}
		return null;
	}

	/**
	 * Confere, na escolha, se o jogador poderia abrir o baú normalmente. (Os mods de claim já
	 * recusaram antes, cancelando o evento: ver o cabeçalho.)
	 *
	 * <p>ARMADILHA da tranca: o jogo confere a tranca pelo item na mão principal (a "chave" é um item
	 * com o nome ou os dados certos). Na escolha a mão está com o livro, então um baú trancado é
	 * sempre recusado, mesmo que o jogador tenha a chave. É de propósito: o JNPC também não estaria
	 * com a chave na mão (decisão da Fase 3).
	 *
	 * @param player o jogador
	 * @param level  o mundo
	 * @param pos    o baú
	 * @return o motivo da recusa, ou {@code null} se pode
	 */
	private static @Nullable String accessProblem(ServerPlayer player, ServerLevel level, BlockPos pos) {
		// mayInteract: proteção do spawn e borda do mundo (o jogo confere isso antes de qualquer clique).
		if (!player.mayInteract(level, pos)) {
			return "esta área é protegida";
		}
		BlockEntity blockEntity = level.getBlockEntity(pos);
		if (blockEntity instanceof BaseContainerBlockEntity container && !container.canOpen(player)) {
			return "o baú está trancado";
		}
		return null;
	}

	// ------------------------------------------------------------------------------------------
	// Depósito pelo JNPC
	// ------------------------------------------------------------------------------------------

	/**
	 * Resultado de um depósito.
	 *
	 * @param problem   o motivo da falha (baú sumiu, recusado), ou {@code null} se o baú abriu
	 * @param deposited quantos itens entraram no baú
	 * @param left      quantos itens ficaram na bolsa (baú cheio)
	 */
	public record Result(@Nullable String problem, int deposited, int left) {
	}

	/**
	 * O JNPC abre o baú e passa a bolsa para dentro dele. Ele precisa estar ao alcance do braço.
	 *
	 * <p>ORDEM:
	 * <ol>
	 *   <li>Confere se o bloco ainda serve (pode ter sido quebrado ou trocado por outro).</li>
	 *   <li>Confere a proteção da área (mayInteract): no jogo, quem faz isso antes do clique é o
	 *       código que recebe o pacote do cliente, que o JNPC não usa.</li>
	 *   <li>Abre o baú com o clique normal do jogador (gameMode.useItemOn). Esse clique dispara o
	 *       evento RightClickBlock (mods de claim) e passa pela tranca e pelo "gato em cima do baú".
	 *       Se a tela do baú (containerMenu) não abriu, o depósito foi recusado.</li>
	 *   <li>Passa os itens dentro de UMA transação e, logo depois do commit, troca a bolsa. As duas
	 *       mudanças acontecem no mesmo tick, sem gravação do mundo no meio: um item nunca fica nos
	 *       dois lugares nem em nenhum.</li>
	 *   <li>Fecha o baú (a tampa desce), aconteça o que acontecer.</li>
	 * </ol>
	 *
	 * <p>LIMITAÇÃO: um armazenamento de outro mod que não tem tela (não "abre") conta como recusado,
	 * porque é a tela aberta que prova que o JNPC tinha permissão.
	 *
	 * <p>O XP da bolsa não vai para o baú (não é item): ele continua na bolsa até o jogador entrar.
	 *
	 * <p>ARMADILHA da gravação: não forçamos gravar nada aqui. A bolsa (no .dat do JNPC) e o baú (no
	 * chunk) são gravados juntos na gravação automática do servidor; num crash, os dois voltam ao
	 * mesmo ponto.
	 *
	 * <p>FACE (decisão do usuário no fechamento da Fase 3): os itens entram pela face do baú virada
	 * para o JNPC, como num funil. Se o bloco não aceitar itens por essa face (alguns armazenamentos
	 * de mods só aceitam por certos lados), tenta pelo bloco inteiro (face {@code null}).
	 *
	 * @param jnpc      o JNPC
	 * @param pos       o baú (na dimensão do JNPC)
	 * <p>MUDAS RESERVADAS: as mudas guardadas para um replantio 2x2 (JnpcBrain.reservedSaplings)
	 * ficam na bolsa e não contam como "sobrou" no resultado.
	 *
	 * @param jnpc      o JNPC
	 * @param pos       o baú (na dimensão do JNPC)
	 * @param temporary {@code true} se é um baú temporário do JNPC (aí o "é um baú de sobra" não é
	 *                  motivo de recusa)
	 * @param keep      itens que ficam na bolsa: item → quantos (as mudas reservadas)
	 * @return o resultado
	 */
	public static Result deposit(JnpcPlayer jnpc, BlockPos pos, boolean temporary, Map<Item, Integer> keep) {
		ServerLevel level = jnpc.level();
		String problem = temporary ? (level.getBlockEntity(pos) == null ? "o baú temporário não existe mais" : null)
				: storageProblem(level, pos);
		if (problem != null) {
			return new Result("o Baú de Expedição não existe mais (" + problem + ")", 0, 0);
		}
		if (!jnpc.mayInteract(level, pos)) {
			return new Result("o baú está numa área protegida", 0, 0);
		}

		// A face do baú virada para o JNPC (como se ele clicasse no lado que está vendo).
		Vec3 center = Vec3.atCenterOf(pos);
		Direction face = Direction.getApproximateNearest(jnpc.getEyePosition().subtract(center));
		BlockHitResult hit = new BlockHitResult(center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5),
				face, pos, false);
		AbstractContainerMenu before = jnpc.containerMenu;
		jnpc.swing(InteractionHand.MAIN_HAND);
		jnpc.gameMode.useItemOn(jnpc, level, jnpc.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
		if (jnpc.containerMenu == before) {
			return new Result("o baú não abriu (trancado, área protegida ou bloqueado)", 0, 0);
		}

		try {
			// Pega o inventário de novo, depois de abrir: é o "da hora" que vale.
			return moveBag(jnpc, level, pos, face, keep);
		} finally {
			jnpc.closeContainer();
		}
	}

	/**
	 * Depósito SEM o clique de verdade, para quando quem "guarda" é o jogador que acabou de entrar (Fase 4,
	 * etapa 7c: o JNPC era só dados e o rendimento longe é calculado no jogador). Um jogador real não pode
	 * clicar no baú pelo servidor sem abrir a tela dele no cliente; por isso (decisão do usuário em
	 * 2026-12-06) o mod dispara para ele o MESMO evento de clique com o botão direito que os mods de
	 * claim escutam (CommonHooks.onRightClickBlock), sem abrir nada. Se ninguém cancelar nem negar o uso
	 * do bloco, a bolsa passa pela capability, como no depósito do JNPC.
	 *
	 * <p>Também confere o que o jogo conferiria antes do clique: o bloco ainda serve, a proteção da
	 * área (mayInteract) e a tranca (canOpen, com o item da mão principal do jogador).
	 *
	 * <p>ARMADILHA: o ouvinte de escolha do baú deste mod (onRightClickBlock) também recebe o evento;
	 * ele só age com Shift apertado e o livro na mão, o que um jogador entrando no servidor não tem.
	 *
	 * @param player o jogador
	 * @param level  a dimensão do baú (o chunk precisa estar carregado)
	 * @param pos    o baú
	 * @param keep   itens que ficam na bolsa: item → quantos (as mudas reservadas)
	 * @return o resultado
	 */
	public static Result depositByEvent(ServerPlayer player, ServerLevel level, BlockPos pos, Map<Item, Integer> keep) {
		String problem = storageProblem(level, pos);
		if (problem != null) {
			return new Result("o Baú de Expedição não existe mais (" + problem + ")", 0, 0);
		}
		String access = accessProblem(player, level, pos);
		if (access != null) {
			return new Result(access, 0, 0);
		}
		Vec3 center = Vec3.atCenterOf(pos);
		Direction face = Direction.UP; // longe não há "lado virado para ele": entra por cima, como num funil
		BlockHitResult hit = new BlockHitResult(center.add(0.0, 0.5, 0.0), face, pos, false);
		PlayerInteractEvent.RightClickBlock event = CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
		// Cancelado (mod de claim) ou "não use o bloco" (TriState.FALSE): recusado.
		if (event.isCanceled() || event.getUseBlock() == TriState.FALSE) {
			return new Result("o clique no baú foi recusado (área protegida ou bloqueado)", 0, 0);
		}
		return moveBag(player, level, pos, face, keep);
	}

	/**
	 * Passa a bolsa para o baú (a parte comum dos dois depósitos), numa transação só.
	 *
	 * @param player jogador da bolsa (o JNPC ou o jogador)
	 * @param level  a dimensão do baú
	 * @param pos    o baú
	 * @param face   por qual face os itens entram (se o bloco recusar, tenta pelo bloco inteiro)
	 * @param keep   itens que ficam na bolsa: item → quantos
	 * @return o resultado
	 */
	private static Result moveBag(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face, Map<Item, Integer> keep) {
		ResourceHandler<ItemResource> handler = level.getCapability(Capabilities.Item.BLOCK, pos, face);
		if (handler == null) {
			handler = level.getCapability(Capabilities.Item.BLOCK, pos, null); // o bloco inteiro
		}
		if (handler == null) {
			return new Result("o baú não aceita itens", 0, 0);
		}
		ExpeditionBag bag = ExpeditionBag.of(player);
		List<ItemStack> left = new ArrayList<>();
		int deposited = 0;
		int kept = 0;
		Map<Item, Integer> toKeep = new HashMap<>(keep);
		// try-with-resources: a transação é fechada sozinha no fim; sem commit(), tudo é desfeito.
		try (Transaction transaction = Transaction.openRoot()) {
			for (ItemStack original : bag.items()) {
				// Parte reservada desta pilha: fica na bolsa sem tentar o baú.
				int hold = Math.min(original.getCount(), toKeep.getOrDefault(original.getItem(), 0));
				if (hold > 0) {
					toKeep.merge(original.getItem(), -hold, Integer::sum);
					left.add(original.copyWithCount(hold));
					kept += hold;
					if (hold == original.getCount()) {
						continue;
					}
				}
				ItemStack stack = original.copyWithCount(original.getCount() - hold);
				// ItemResource: "qual item" (tipo + componentes, como encantamentos), sem a quantidade.
				// insertStacking completa primeiro as pilhas iguais que já estão no baú.
				int inserted = ResourceHandlerUtil.insertStacking(handler, ItemResource.of(stack), stack.getCount(), transaction);
				deposited += inserted;
				if (inserted < stack.getCount()) {
					left.add(stack.copyWithCount(stack.getCount() - inserted));
				}
			}
			transaction.commit();
		}
		ExpeditionBag.set(player, new ExpeditionBag(left, bag.xp()));
		int leftCount = left.stream().mapToInt(ItemStack::getCount).sum() - kept;
		return new Result(null, deposited, leftCount);
	}
}
