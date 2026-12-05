/*
 * ARQUIVO: ExpeditionChest.java
 * PAPEL NO MOD: o Baú de Expedição. Duas partes:
 *  1. ESCOLHA: Shift + botão direito num baú (ou outro armazenamento) segurando o To Do List grava
 *     o baú no livro (onUseBlock).
 *  2. DEPÓSITO: o JNPC abre o baú pelo caminho normal do jogador e passa a bolsa de expedição para
 *     dentro dele (deposit). Quem anda até o baú é o DepositBehavior.
 *
 * REGRAS (decididas na Fase 3):
 *  - Vale qualquer armazenamento que a Fabric Transfer API reconhece (baú, barril, caixa de
 *    shulker, baús de outros mods). O mod nunca pergunta "é um baú?": pergunta à API se ali há um
 *    inventário.
 *  - Só o dono do livro escolhe. Livro sem dono passa a ser de quem escolheu.
 *  - Só vale um baú que o jogador já poderia abrir. Na escolha: proteção do spawn/borda do mundo
 *    (mayInteract) e tranca (canOpen). No depósito: o JNPC abre o baú de verdade; se não abrir
 *    (tranca, mod de claim, gato em cima do baú...), o depósito é recusado.
 *  - O baú fica gravado no livro (ToDoListBook.setExpeditionChest).
 *
 * TRANSFER API (Fabric): um jeito único de mexer em inventários de qualquer bloco, de qualquer mod.
 *  - ItemStorage.SIDED.find(mundo, posição, face) devolve o "Storage" do bloco (o baú duplo já vem
 *    como um inventário só) ou null se ali não há inventário.
 *  - TRANSACTION: as mudanças feitas dentro de uma transação só valem no commit(). Se algo der
 *    errado antes, nada muda (tudo ou nada).
 *
 * ORDEM DO LISTENER DE ESCOLHA: ele roda numa fase "tardia" do evento UseBlockCallback (registrada em
 * IStillHere). Assim, mods de claim, que ouvem na fase padrão, podem recusar o clique antes de nós.
 *
 * CONEXÕES: registrado em IStillHere (UseBlockCallback); usa ToDoListBook e ExpeditionBag; deposit é
 * chamado por DepositBehavior.
 */
package dev.istillhere.bag;

import dev.istillhere.IStillHere;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Escolha do Baú de Expedição e depósito da bolsa.
 */
public final class ExpeditionChest {

	/**
	 * Nome da fase "tardia" do evento UseBlockCallback, em que o listener de escolha roda (depois da
	 * fase padrão, onde ficam os mods de claim). Ver IStillHere.
	 */
	public static final Identifier LATE_PHASE = Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "late");

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ExpeditionChest() {
	}

	// ------------------------------------------------------------------------------------------
	// Escolha com o livro
	// ------------------------------------------------------------------------------------------

	/**
	 * Chamado pelo evento UseBlockCallback quando alguém clica com o botão direito num bloco.
	 * Só age com Shift apertado e o To Do List na mão; nos outros casos devolve PASS e o jogo segue
	 * normal.
	 *
	 * <p>InteractionResult: SUCCESS = "já tratei, não faça mais nada" (o baú não abre);
	 * FAIL = "recusado"; PASS = "não é comigo".
	 *
	 * @param player quem clicou
	 * @param level  o mundo
	 * @param hand   a mão usada (o evento roda uma vez para cada mão)
	 * @param hit    onde o clique acertou (bloco e face)
	 * @return o resultado para o jogo
	 */
	public static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		// Só no servidor (ServerLevel) e só para jogadores reais (ServerPlayer que não é JNPC).
		if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)
				|| player instanceof JnpcPlayer || player.isSpectator() || !player.isShiftKeyDown()) {
			return InteractionResult.PASS;
		}
		ItemStack book = player.getItemInHand(hand);
		if (!ToDoListBook.isToDoList(book)) {
			return InteractionResult.PASS;
		}
		BlockPos pos = hit.getBlockPos();
		if (ItemStorage.SIDED.find(serverLevel, pos, hit.getDirection()) == null) {
			// Clicou com o livro num bloco que não guarda itens: só uma dica, sem bloquear nada.
			player.displayClientMessage(Component.literal("Para escolher o Baú de Expedição, use Shift + botão direito num baú ou outro armazenamento."), true);
			return InteractionResult.PASS;
		}
		Optional<UUID> owner = ToDoListBook.getOwner(book);
		if (owner.isPresent() && !owner.get().equals(player.getUUID())) {
			serverPlayer.sendSystemMessage(Component.literal("Este To Do List é de outro jogador: só o dono escolhe o Baú de Expedição."));
			return InteractionResult.FAIL;
		}
		String problem = accessProblem(player, serverLevel, pos);
		if (problem != null) {
			serverPlayer.sendSystemMessage(Component.literal("Não dá para usar este baú: " + problem + "."));
			return InteractionResult.FAIL;
		}
		if (owner.isEmpty()) {
			ToDoListBook.setOwner(book, player.getUUID());
			serverPlayer.sendSystemMessage(Component.literal("Este To Do List agora é seu."));
		}
		ToDoListBook.setExpeditionChest(book, GlobalPos.of(serverLevel.dimension(), pos.immutable()));
		serverPlayer.sendSystemMessage(Component.literal("Baú de Expedição definido em " + pos.toShortString()
				+ ". Seu personagem vai guardar nele o que coletar."));
		IStillHere.LOGGER.info("{} chose the expedition chest at {} in {}", player.getPlainTextName(), pos.toShortString(),
				serverLevel.dimension().identifier());
		return InteractionResult.SUCCESS;
	}

	/**
	 * Confere, na escolha, se o jogador poderia abrir o baú normalmente.
	 *
	 * <p>ARMADILHA da tranca: o jogo confere a tranca pelo item na mão principal (a "chave" é um item
	 * com o nome certo). Na escolha a mão está com o livro, então um baú trancado é sempre recusado,
	 * mesmo que o jogador tenha a chave. Isso é de propósito: o JNPC também não teria a chave na mão.
	 *
	 * @param player o jogador
	 * @param level  o mundo
	 * @param pos    o baú
	 * @return o motivo da recusa, ou {@code null} se pode
	 */
	private static @Nullable String accessProblem(Player player, ServerLevel level, BlockPos pos) {
		// mayInteract: proteção do spawn e borda do mundo (o jogo também confere isso antes de abrir um baú).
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
	 * O JNPC abre o baú e passa a bolsa para dentro dele. Precisa estar ao alcance do braço.
	 *
	 * <p>ORDEM:
	 * <ol>
	 *   <li>Pergunta à Transfer API se ainda há um inventário ali (o baú pode ter sido quebrado).</li>
	 *   <li>Abre o baú com o clique normal do jogador (gameMode.useItemOn). Esse clique passa pelo
	 *       evento UseBlockCallback (mods de claim), pela tranca e pelo "gato em cima do baú". Se a
	 *       tela do baú (containerMenu) não abriu, o depósito foi recusado.</li>
	 *   <li>Passa os itens dentro de uma transação e só então troca a bolsa: a bolsa e o baú mudam
	 *       no mesmo instante, sem chance de um item ficar nos dois ou em nenhum.</li>
	 *   <li>Fecha o baú.</li>
	 * </ol>
	 *
	 * <p>LIMITAÇÃO: um armazenamento de outro mod que não tem tela (não "abre") conta como recusado,
	 * porque é a tela aberta que prova que o JNPC tinha permissão.
	 *
	 * <p>O XP da bolsa não vai para o baú (não é item): ele continua na bolsa até o dono logar.
	 *
	 * @param jnpc o JNPC
	 * @param pos  o baú (na dimensão do JNPC)
	 * @return o resultado
	 */
	public static Result deposit(JnpcPlayer jnpc, BlockPos pos) {
		ServerLevel level = jnpc.level();
		Vec3 center = Vec3.atCenterOf(pos);
		// A face do baú virada para o JNPC (como se ele clicasse no lado que está vendo).
		Direction face = Direction.getApproximateNearest(jnpc.getEyePosition().subtract(center));
		if (ItemStorage.SIDED.find(level, pos, face) == null) {
			return new Result("o Baú de Expedição não existe mais", 0, 0);
		}

		// ARMADILHA: no jogo, quem confere a proteção do spawn antes do clique é o código que recebe o
		// pacote do cliente (ServerGamePacketListenerImpl), que o JNPC não usa. Por isso conferimos aqui.
		if (!jnpc.mayInteract(level, pos)) {
			return new Result("o baú está numa área protegida", 0, 0);
		}

		AbstractContainerMenu before = jnpc.containerMenu;
		BlockHitResult hit = new BlockHitResult(center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5),
				face, pos, false);
		jnpc.swing(InteractionHand.MAIN_HAND);
		jnpc.gameMode.useItemOn(jnpc, level, jnpc.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
		if (jnpc.containerMenu == before) {
			return new Result("o baú não abriu (trancado, área protegida ou bloqueado)", 0, 0);
		}

		try {
			// Busca de novo: abrir o baú não muda nada, mas é o Storage "da hora" que vale.
			Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, pos, face);
			if (storage == null) {
				return new Result("o Baú de Expedição não existe mais", 0, 0);
			}
			ExpeditionBag bag = ExpeditionBag.of(jnpc);
			List<ItemStack> left = new ArrayList<>();
			int deposited = 0;
			// try-with-resources: a transação é fechada sozinha no fim; sem commit(), tudo é desfeito.
			try (Transaction transaction = Transaction.openOuter()) {
				for (ItemStack stack : bag.items()) {
					// ItemVariant: "qual item" (tipo + componentes), sem a quantidade.
					long inserted = storage.insert(ItemVariant.of(stack), stack.getCount(), transaction);
					deposited += (int) inserted;
					if (inserted < stack.getCount()) {
						left.add(stack.copyWithCount(stack.getCount() - (int) inserted));
					}
				}
				transaction.commit();
			}
			ExpeditionBag.set(jnpc, new ExpeditionBag(left, bag.xp()));
			int leftCount = left.stream().mapToInt(ItemStack::getCount).sum();
			return new Result(null, deposited, leftCount);
		} finally {
			// Fecha a tela do baú (a tampa desce), aconteça o que acontecer.
			jnpc.closeContainer();
		}
	}
}
