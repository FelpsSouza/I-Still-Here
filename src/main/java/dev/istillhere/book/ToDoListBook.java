/*
 * ToDoListBook.java: tudo sobre o livro To Do List.
 *
 * O livro é um Livro e Pena comum (minecraft:writable_book), sem item novo e sem textura própria
 * (a tela personalizada fica para a Fase 7). O que o torna "To Do List" são dois COMPONENTES:
 *  - um nome próprio (componente CUSTOM_NAME), "To Do List";
 *  - uma marca escondida (componente CUSTOM_DATA) com: { i_still_here: { to_do_list: 1b, owner: "<uuid>" } }.
 *
 * COMPONENTE DE ITEM: cada pilha de itens carrega "componentes", pedaços de dados com nome (nome
 * personalizado, durabilidade, encantamentos, texto do livro...). CUSTOM_DATA é um componente livre,
 * para mods e mapas guardarem o que quiserem. O texto do livro fica em WRITABLE_BOOK_CONTENT
 * (editável) ou WRITTEN_BOOK_CONTENT (depois de assinado).
 *
 * JOGADOR: gravado na primeira edição feita por um jogador (ou já no livro entregue no primeiro login).
 * Livro de outro jogador é ignorado pelo JNPC.
 *
 * BAÚ DE EXPEDIÇÃO (Fase 3): escolhido com Shift + botão direito segurando o livro (ExpeditionChest).
 * A dimensão e a posição ficam na mesma pasta do mod, na chave "expedition_chest". O baú viaja com o
 * livro: o JNPC nasce com o inventário do jogador e lê o baú do livro que estiver nele.
 *
 * QUANDO AS TAREFAS VALEM: as tarefas são lidas do livro que está no inventário quando o JNPC nasce
 * (que é o inventário do jogador no logout). Não existe cópia guardada em outro lugar.
 *
 * CONEXÕES:
 *  - IStillHere liga onPlayerLoggedIn ao evento de login;
 *  - mixin/BookEditMixin chama onBookEdited quando o jogador fecha o livro;
 *  - TaskParser lê o texto; o cérebro do JNPC chama readTasks;
 *  - ExpeditionChest grava e apaga o Baú de Expedição; o depósito do JNPC lê com findExpeditionChest.
 */
package dev.istillhere.book;

import dev.istillhere.IStillHere;
import dev.istillhere.data.ExpeditionPlace;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.jnpc.ExpeditionPlaces;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.task.JnpcTask;
import dev.istillhere.task.TaskParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Criação, reconhecimento, leitura e eventos do livro To Do List.
 */
public final class ToDoListBook {

	/** Nome que aparece no livro. Também está na receita (data/i_still_here/recipe/to_do_list.json). */
	public static final String BOOK_NAME = "To Do List";

	/** Chave da "pasta" do mod dentro do CUSTOM_DATA (o id do mod, para não colidir com outros mods). */
	private static final String DATA_KEY = IStillHere.MOD_ID;

	/** Marca "este livro é um To Do List" dentro da pasta do mod. A receita grava a mesma marca. */
	private static final String MARK_KEY = "to_do_list";

	/** UUID do jogador, em texto, dentro da pasta do mod. */
	private static final String OWNER_KEY = "owner";

	/**
	 * Dimensão e posição do Baú de Expedição, dentro da pasta do mod. Gravadas com o codec do próprio
	 * jogo para GlobalPos (o mesmo que o jogo usa, por exemplo, na bússola de magnetita), que vira
	 * {dimension: "minecraft:overworld", pos: [x, y, z]} no NBT.
	 */
	private static final String CHEST_KEY = "expedition_chest";

	/** Cor vermelha (formato 0xRRGGBB) dos avisos de erro no chat. */
	private static final int ERROR_COLOR = 0xFF5555;

	/**
	 * Cor dos avisos do livro que não são erro (amarelo do chat do jogo, 0xFFFF55): hoje, a falta do Baú
	 * de Expedição para uma linha "expedição".
	 */
	private static final int WARNING_COLOR = 0xFFFF55;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ToDoListBook() {
	}

	// ------------------------------------------------------------------------------------------
	// Criar, reconhecer e marcar
	// ------------------------------------------------------------------------------------------

	/**
	 * Cria um livro To Do List novo, sem jogador e sem texto.
	 *
	 * @return a pilha com um livro
	 */
	public static ItemStack create() {
		ItemStack stack = new ItemStack(Items.WRITABLE_BOOK);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(BOOK_NAME));
		CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
			CompoundTag modData = root.getCompoundOrEmpty(DATA_KEY);
			modData.putBoolean(MARK_KEY, true);
			root.put(DATA_KEY, modData);
		});
		return stack;
	}

	/**
	 * Diz se uma pilha é um To Do List (editável ou já assinado).
	 *
	 * @param stack a pilha
	 * @return {@code true} se tem a marca do mod
	 */
	public static boolean isToDoList(ItemStack stack) {
		if (!stack.is(Items.WRITABLE_BOOK) && !stack.is(Items.WRITTEN_BOOK)) {
			return false;
		}
		return modData(stack).getBooleanOr(MARK_KEY, false);
	}

	/**
	 * Lê o jogador do livro.
	 *
	 * @param stack o livro
	 * @return o UUID do jogador, ou vazio se o livro ainda não tem jogador
	 */
	public static Optional<UUID> getOwner(ItemStack stack) {
		Optional<String> text = modData(stack).getString(OWNER_KEY);
		if (text.isEmpty()) {
			return Optional.empty();
		}
		try {
			return Optional.of(UUID.fromString(text.get()));
		} catch (IllegalArgumentException e) {
			// Texto que não é um UUID (marca editada à mão): tratado como "sem jogador".
			return Optional.empty();
		}
	}

	/**
	 * Grava o jogador no livro.
	 *
	 * @param stack o livro
	 * @param owner UUID do jogador
	 */
	public static void setOwner(ItemStack stack, UUID owner) {
		CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
			CompoundTag modData = root.getCompoundOrEmpty(DATA_KEY);
			modData.putString(OWNER_KEY, owner.toString());
			root.put(DATA_KEY, modData);
		});
	}

	// ------------------------------------------------------------------------------------------
	// Baú de Expedição
	// ------------------------------------------------------------------------------------------

	/**
	 * Lê o Baú de Expedição gravado no livro.
	 *
	 * <p>{@code read} usa o codec: se a marca estiver estragada (editada à mão), devolve vazio em vez
	 * de dar erro.
	 *
	 * @param stack o To Do List
	 * @return dimensão e posição do baú, ou vazio se nenhum foi escolhido
	 */
	public static Optional<GlobalPos> getExpeditionChest(ItemStack stack) {
		return modData(stack).read(CHEST_KEY, GlobalPos.CODEC);
	}

	/**
	 * Grava o Baú de Expedição no livro (troca o anterior, se havia).
	 *
	 * @param stack o To Do List
	 * @param chest dimensão e posição do baú
	 */
	public static void setExpeditionChest(ItemStack stack, GlobalPos chest) {
		CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
			CompoundTag modData = root.getCompoundOrEmpty(DATA_KEY);
			modData.store(CHEST_KEY, GlobalPos.CODEC, chest);
			root.put(DATA_KEY, modData);
		});
	}

	/**
	 * Apaga o Baú de Expedição do livro (o jogador clicou de novo no mesmo baú).
	 *
	 * @param stack o To Do List
	 */
	public static void clearExpeditionChest(ItemStack stack) {
		CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
			CompoundTag modData = root.getCompoundOrEmpty(DATA_KEY);
			modData.remove(CHEST_KEY);
			root.put(DATA_KEY, modData);
		});
	}

	/**
	 * Atalho: o Baú de Expedição do livro do próprio jogador (ou JNPC), se houver.
	 *
	 * @param player o jogador ou JNPC
	 * @return o baú, ou vazio se não há livro do jogador ou nenhum baú escolhido
	 */
	public static Optional<GlobalPos> findExpeditionChest(Player player) {
		return findOwnedBook(player).flatMap(ToDoListBook::getExpeditionChest);
	}

	/**
	 * Lê a "pasta" do mod dentro do CUSTOM_DATA. copyTag() devolve uma cópia: mexer nela não muda o item.
	 *
	 * @param stack a pilha
	 * @return a pasta do mod (vazia se não existir)
	 */
	private static CompoundTag modData(ItemStack stack) {
		return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty(DATA_KEY);
	}

	// ------------------------------------------------------------------------------------------
	// Ler o texto e as tarefas
	// ------------------------------------------------------------------------------------------

	/**
	 * Lê o texto das páginas, seja o livro editável ou assinado.
	 *
	 * <p>{@code raw()}: o texto como foi escrito (sem o filtro de palavrões que alguns servidores ligam).
	 *
	 * @param stack o livro
	 * @return o texto de cada página
	 */
	public static List<String> readPages(ItemStack stack) {
		List<String> pages = new ArrayList<>();
		WritableBookContent writable = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
		if (writable != null) {
			for (Filterable<String> page : writable.pages()) {
				pages.add(page.raw());
			}
		}
		WrittenBookContent written = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
		if (written != null) {
			for (Filterable<Component> page : written.pages()) {
				pages.add(page.raw().getString());
			}
		}
		return pages;
	}

	/**
	 * Procura no inventário (inclusive armadura e mão secundária) o primeiro To Do List do próprio jogador.
	 *
	 * @param player o jogador (ou JNPC)
	 * @return o livro, ou vazio
	 */
	public static Optional<ItemStack> findOwnedBook(Player player) {
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (isToDoList(stack) && getOwner(stack).filter(player.getUUID()::equals).isPresent()) {
				return Optional.of(stack);
			}
		}
		return Optional.empty();
	}

	/**
	 * Lê as tarefas do livro do próprio jogador. Sem livro (ou só com livros de outros), lista vazia.
	 * As tarefas e as linhas recusadas vão para o log do servidor (o jogador já viu os avisos no chat ao
	 * fechar o livro; o log ajuda o host a entender o que o JNPC está fazendo).
	 *
	 * @param player o JNPC
	 * @return as tarefas, na ordem do livro
	 */
	public static List<JnpcTask> readTasks(Player player) {
		return findOwnedBook(player)
				.map(book -> {
					TaskParser.Result result = TaskParser.parse(readPages(book), player.getPlainTextName());
					IStillHere.LOGGER.info("JNPC of {} read {} task(s) from the book: {}{}", player.getPlainTextName(), result.tasks().size(),
							result.tasks().stream().map(JnpcTask::describe).toList(),
							result.problems().isEmpty() ? "" : "; refused lines: " + result.problems());
					return result.tasks();
				})
				.orElse(List.of());
	}

	/**
	 * Lê as tarefas do livro do jogador SEM escrever no log. Usado pelo FarClock (Fase 4), que lê o
	 * livro para saber o que o JNPC fazia longe (o log normal diria "JNPC leu o livro" a cada conta).
	 *
	 * @param player o JNPC ou o jogador
	 * @return as tarefas, na ordem do livro (vazia sem livro)
	 */
	public static List<JnpcTask> readTasksQuietly(Player player) {
		return findOwnedBook(player)
				.map(book -> TaskParser.parse(readPages(book), player.getPlainTextName()).tasks())
				.orElse(List.of());
	}

	// ------------------------------------------------------------------------------------------
	// Eventos: primeiro login e edição
	// ------------------------------------------------------------------------------------------

	/**
	 * Evento "jogador entrou": no primeiro login, entrega o livro, já com o jogador gravado.
	 *
	 * <p>ARMADILHA: o próprio JNPC também "entra" (pelo placeNewPlayer); ele é ignorado, senão o
	 * JNPC de quem nunca recebeu o livro ganharia um.
	 *
	 * @param event evento de login do NeoForge
	 */
	public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof JnpcPlayer) {
			return;
		}
		if (player.getData(ModAttachments.BOOK_RECEIVED)) {
			// Já tem o livro: confere se falta o Baú de Expedição para uma linha "expedição".
			warnMissingExpeditionChest(player);
			return;
		}
		ItemStack book = create();
		setOwner(book, player.getUUID());
		// add() tenta pôr no inventário; se não couber, sobra algo no "book" e ele cai aos pés do jogador.
		if (!player.getInventory().add(book)) {
			player.drop(book, false);
		}
		player.setData(ModAttachments.BOOK_RECEIVED, true);
		player.sendSystemMessage(Component.literal("Você recebeu o To Do List. Escreva nele as tarefas do seu personagem "
				+ "para quando você sair: uma por linha, como \"patrulhar 16\", \"patrulhar 16 ativo\" ou \"seguir Bob\"."));
		IStillHere.LOGGER.info("Gave the To Do List book to {}", player.getPlainTextName());
	}

	/**
	 * Chamado pelo BookEditMixin quando o jogador fecha (ou assina) um livro e o servidor já gravou o
	 * texto novo. Marca o jogador (se o livro não tinha), valida o texto e avisa os erros no chat.
	 *
	 * @param player quem editou
	 * @param slot   espaço do inventário onde está o livro editado
	 */
	public static void onBookEdited(ServerPlayer player, int slot) {
		ItemStack stack = player.getInventory().getItem(slot);
		if (!isToDoList(stack)) {
			return; // Livro comum: não é com o mod.
		}
		Optional<UUID> owner = getOwner(stack);
		if (owner.isEmpty()) {
			setOwner(stack, player.getUUID());
			player.sendSystemMessage(Component.literal("Este To Do List agora é seu."));
		} else if (!owner.get().equals(player.getUUID())) {
			player.sendSystemMessage(Component.literal("Este To Do List é de outro jogador: o seu personagem não vai usá-lo."));
			return;
		}

		checkExpeditions(player, stack);
		TaskParser.Result result = TaskParser.parse(readPages(stack), player.getPlainTextName());
		for (String problem : result.problems()) {
			player.sendSystemMessage(Component.literal("To Do List, " + problem).withStyle(style -> style.withColor(ERROR_COLOR)));
		}
		if (result.tasks().isEmpty()) {
			player.sendSystemMessage(Component.literal("To Do List sem tarefas válidas: seu personagem vai ficar parado quando você sair."));
			return;
		}
		MutableComponent summary = Component.literal("To Do List: " + result.tasks().size() + " tarefa(s), em ordem de prioridade:");
		for (int i = 0; i < result.tasks().size(); i++) {
			summary.append("\n " + (i + 1) + ". " + result.tasks().get(i).describe());
			// Expedição: para onde ele iria e como é o lugar (cada lugar com a sua dificuldade).
			if (result.tasks().get(i) instanceof JnpcTask.Expedition expedition && !expedition.isUnknown()) {
				List<ExpeditionPlace> places = ExpeditionPlaces.find(player, expedition.target());
				if (!places.isEmpty()) {
					summary.append(" (" + ExpeditionPlaces.describe(player, ExpeditionPlaces.nearest(player, places)) + ")");
				}
			}
		}
		player.sendSystemMessage(summary);
		warnMissingExpeditionChest(player);
	}

	/**
	 * Avisa no chat quando o livro tem uma linha "expedição" e o jogador ainda não escolheu um Baú de
	 * Expedição (pedido do usuário em 2026-12-07: "antes do logoff, avisar o jogador que ele não tem um
	 * baú de expedição selecionado").
	 *
	 * <p>POR QUE NO LOGIN E AO EDITAR O LIVRO: o servidor só fica sabendo do logout depois que ele
	 * aconteceu, quando o jogador já não lê o chat. Então o aviso vem nos dois momentos em que o jogador
	 * está olhando: ao entrar e ao fechar o livro. TODO(fase7): uma tela de confirmação no cliente, ao
	 * clicar em "Desconectar" (decisão do usuário: avisar pelo cliente; por enquanto, pelo chat).
	 *
	 * <p>TODO(futuro): quando a expedição sem baú for recusada (decisão do usuário em 2026-12-07), o
	 * texto deve dizer isso.
	 *
	 * @param player o jogador real (não o JNPC)
	 */
	public static void warnMissingExpeditionChest(ServerPlayer player) {
		if (findOwnedBook(player).isEmpty() || findExpeditionChest(player).isPresent()) {
			return;
		}
		boolean hasExpedition = readTasksQuietly(player).stream().anyMatch(task -> task instanceof JnpcTask.Expedition);
		if (!hasExpedition) {
			return;
		}
		player.sendSystemMessage(Component.literal("To Do List: seu livro tem uma expedição, mas você não escolheu um Baú "
				+ "de Expedição. Escolha um antes de sair (Shift + botão direito no baú, segurando o livro): é nele que "
				+ "o seu personagem guarda o que trouxer.").withStyle(style -> style.withColor(WARNING_COLOR)));
	}

	/**
	 * Confere as linhas "expedição" do livro (pedido do usuário em 2026-12-07): um bioma ou estrutura
	 * que o jogador ainda não desbloqueou (pisando nele) não vale. O jogador lê um erro no chat e a
	 * linha é TROCADA no livro por "expedição desconhecida" (as terras desconhecidas).
	 *
	 * <p>Só livros que ainda podem ser escritos (livro e pena) mudam; num livro assinado o JNPC vai às
	 * terras desconhecidas pelo mesmo motivo (ExpeditionBehavior), e o erro avisa.
	 *
	 * @param player o dono do livro
	 * @param stack  o livro
	 */
	private static void checkExpeditions(ServerPlayer player, ItemStack stack) {
		List<String> pages = readPages(stack);
		boolean changed = false;
		List<String> newPages = new ArrayList<>();
		for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
			// split("\\R", -1): as linhas, mantendo as vazias do fim (a página volta igual, só com a troca).
			String[] lines = pages.get(pageIndex).split("\\R", -1);
			for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
				String line = lines[lineIndex];
				if (!TaskParser.isExpeditionLine(line)) {
					continue;
				}
				String[] words = line.trim().split("\\s+");
				String target = TaskParser.expeditionTarget(words);
				if (target.isEmpty() || !ExpeditionPlaces.find(player, target).isEmpty()) {
					continue; // terras desconhecidas, ou lugar desbloqueado
				}
				String where = "página " + (pageIndex + 1) + ", linha " + (lineIndex + 1);
				String reason = ExpeditionPlaces.exists(player.level(), target)
						? "você ainda não desbloqueou \"" + target + "\" para expedições (pise lá primeiro)"
						: "\"" + target + "\" não é um bioma nem uma estrutura deste servidor (use o ID, ex.: minecraft:dark_forest)";
				player.sendSystemMessage(Component.literal("To Do List, " + where + ": " + reason
						+ ". A linha virou \"" + words[0] + " desconhecida\" (terras desconhecidas).")
						.withStyle(style -> style.withColor(ERROR_COLOR)));
				lines[lineIndex] = words[0] + " desconhecida";
				changed = true;
			}
			newPages.add(String.join("\n", lines));
		}
		WritableBookContent writable = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
		if (changed && writable != null) {
			List<Filterable<String>> filtered = new ArrayList<>();
			for (String page : newPages) {
				filtered.add(Filterable.passThrough(page));
			}
			stack.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(filtered));
		}
	}
}
