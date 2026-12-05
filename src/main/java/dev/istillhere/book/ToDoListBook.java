/*
 * ARQUIVO: ToDoListBook.java
 * PAPEL NO MOD: tudo sobre o item "To Do List": criar, reconhecer, marcar o dono, ler o texto,
 * entregar no primeiro login e avisar erros quando o jogador edita o livro.
 *
 * O ITEM: é um Livro e Pena comum (minecraft:writable_book) com duas coisas a mais:
 *  - um nome próprio (componente CUSTOM_NAME), "To Do List";
 *  - uma marca escondida (componente CUSTOM_DATA) com: { i_still_here: { to_do_list: 1b, owner: "<uuid>" } }.
 *    Com um Baú de Expedição escolhido (Fase 3), a marca ganha também chest_dimension e chest_pos.
 * COMPONENTE: desde a 1.20.5 cada item guarda seus dados em "componentes" (nome, encantamentos,
 * texto do livro...). CUSTOM_DATA é um componente livre, para mods e mapas guardarem o que quiserem.
 *
 * DONO: o livro nasce sem dono. Na primeira vez que alguém o edita, o UUID dessa pessoa é gravado
 * na marca (decisão da Fase 2). Livro com dono diferente é ignorado pelo JNPC.
 *
 * QUANDO AS TAREFAS VALEM: no logout. O JNPC nasce com o inventário do dono e procura nele o
 * próprio livro (findOwnedBook). Não há cópia das tarefas em outro lugar.
 *
 * REPOSIÇÃO: receita sem código, em data/i_still_here/recipe/to_do_list.json (livro + pena + carne).
 *
 * CONEXÕES: IStillHere registra onPlayerJoin; o mixin BookEditMixin chama onBookEdited;
 * JnpcManager chama readTasks no nascimento do JNPC; usa TaskParser. ExpeditionChest grava o Baú de
 * Expedição no livro (setExpeditionChest) e o JnpcBrain o lê (getExpeditionChest).
 */
package dev.istillhere.book;

import com.mojang.serialization.Codec;
import dev.istillhere.IStillHere;
import dev.istillhere.task.JnpcTask;
import dev.istillhere.task.TaskParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;

/**
 * Funções do livro To Do List. Classe só com métodos estáticos.
 */
public final class ToDoListBook {

	/** Nome que aparece no item. Igual ao da receita (to_do_list.json): se mudar um, mude o outro. */
	public static final String BOOK_NAME = "To Do List";

	/** Chave da "pasta" do mod dentro do CUSTOM_DATA (o id do mod, para não colidir com outros mods). */
	private static final String DATA_KEY = IStillHere.MOD_ID;

	/** Chave que marca o livro como To Do List. A receita grava a mesma chave. */
	private static final String MARK_KEY = "to_do_list";

	/** Chave com o UUID do dono, gravado como texto (ex.: "069a79f4-44e9-4726-a5be-fca90e38aaf5"). */
	private static final String OWNER_KEY = "owner";

	/**
	 * "Livro já entregue": um dado preso ao jogador pela Data Attachment API da Fabric.
	 *
	 * <p>ATTACHMENT: um valor extra que um mod "pendura" numa entidade. Com {@code persistent}, ele
	 * é salvo dentro do arquivo do próprio jogador (playerdata/&lt;uuid&gt;.dat) e o JNPC o carrega e
	 * grava de volta junto com o resto. {@code copyOnDeath}: o valor sobrevive à morte do jogador
	 * (senão ele ganharia um livro novo a cada morte).
	 */
	public static final AttachmentType<Boolean> BOOK_RECEIVED = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "to_do_list_received"),
			builder -> builder.persistent(Codec.BOOL).copyOnDeath());

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ToDoListBook() {
	}

	/**
	 * Força o Java a carregar esta classe e, com isso, registrar o BOOK_RECEIVED. Precisa ser
	 * chamado em IStillHere.onInitialize: a Fabric exige que attachments sejam registrados durante
	 * a inicialização do mod, antes de qualquer mundo ser carregado.
	 */
	public static void init() {
		// O trabalho está na inicialização do campo estático BOOK_RECEIVED.
	}

	// ------------------------------------------------------------------------------------------
	// Criar, reconhecer e marcar
	// ------------------------------------------------------------------------------------------

	/**
	 * Cria um To Do List novo, sem dono e sem texto (o mesmo item que a receita produz).
	 *
	 * @return o item pronto para entregar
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
	 * Diz se o item é um To Do List (editável ou já assinado).
	 *
	 * @param stack o item
	 * @return {@code true} se tiver a marca do mod
	 */
	public static boolean isToDoList(ItemStack stack) {
		if (!stack.is(Items.WRITABLE_BOOK) && !stack.is(Items.WRITTEN_BOOK)) {
			return false;
		}
		return modData(stack).getBooleanOr(MARK_KEY, false);
	}

	/**
	 * @param stack o To Do List
	 * @return o UUID do dono, ou vazio se ninguém editou o livro ainda (ou se a marca estiver estragada)
	 */
	public static Optional<UUID> getOwner(ItemStack stack) {
		Optional<String> text = modData(stack).getString(OWNER_KEY);
		if (text.isEmpty()) {
			return Optional.empty();
		}
		try {
			return Optional.of(UUID.fromString(text.get()));
		} catch (IllegalArgumentException e) {
			// Texto que não é um UUID (marca editada à mão): tratamos como "sem dono".
			return Optional.empty();
		}
	}

	/**
	 * Grava o dono no livro.
	 *
	 * @param stack o To Do List
	 * @param owner UUID do dono
	 */
	public static void setOwner(ItemStack stack, UUID owner) {
		CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
			CompoundTag modData = root.getCompoundOrEmpty(DATA_KEY);
			modData.putString(OWNER_KEY, owner.toString());
			root.put(DATA_KEY, modData);
		});
	}

	/**
	 * Lê a "pasta" do mod dentro do CUSTOM_DATA. copyTag() devolve uma cópia: mexer nela não muda o item.
	 *
	 * @param stack o item
	 * @return os dados do mod, ou um conjunto vazio
	 */
	private static CompoundTag modData(ItemStack stack) {
		return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty(DATA_KEY);
	}

	// ------------------------------------------------------------------------------------------
	// Baú de Expedição (Fase 3)
	// ------------------------------------------------------------------------------------------

	/** Chave da marca com a dimensão do Baú de Expedição (ex.: "minecraft:overworld"). */
	private static final String CHEST_DIMENSION_KEY = "chest_dimension";

	/**
	 * Chave da marca com a posição do Baú de Expedição. A posição é guardada como um número só
	 * (BlockPos.asLong junta x, y e z num "long"), o jeito do próprio jogo de guardar posições.
	 */
	private static final String CHEST_POS_KEY = "chest_pos";

	/**
	 * Lê o Baú de Expedição gravado no livro.
	 *
	 * @param stack o To Do List
	 * @return dimensão e posição do baú, ou vazio se nenhum foi escolhido (ou a marca está estragada)
	 */
	public static Optional<GlobalPos> getExpeditionChest(ItemStack stack) {
		CompoundTag data = modData(stack);
		Optional<String> dimension = data.getString(CHEST_DIMENSION_KEY);
		Optional<Long> pos = data.getLong(CHEST_POS_KEY);
		if (dimension.isEmpty() || pos.isEmpty()) {
			return Optional.empty();
		}
		Identifier id = Identifier.tryParse(dimension.get());
		if (id == null) {
			return Optional.empty(); // marca editada à mão com um nome inválido
		}
		// ResourceKey: o "nome completo" de algo registrado no jogo; aqui, de uma dimensão.
		ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
		return Optional.of(GlobalPos.of(key, BlockPos.of(pos.get())));
	}

	/**
	 * Grava o Baú de Expedição no livro (troca o anterior, se houver).
	 *
	 * @param stack o To Do List
	 * @param chest dimensão e posição do baú
	 */
	public static void setExpeditionChest(ItemStack stack, GlobalPos chest) {
		CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
			CompoundTag modData = root.getCompoundOrEmpty(DATA_KEY);
			modData.putString(CHEST_DIMENSION_KEY, chest.dimension().identifier().toString());
			modData.putLong(CHEST_POS_KEY, chest.pos().asLong());
			root.put(DATA_KEY, modData);
		});
	}

	/**
	 * Atalho: o Baú de Expedição do livro do próprio jogador (ou JNPC), se houver.
	 *
	 * @param player o jogador
	 * @return o baú, ou vazio se não há livro do dono ou baú escolhido
	 */
	public static Optional<GlobalPos> findExpeditionChest(Player player) {
		return findOwnedBook(player).flatMap(ToDoListBook::getExpeditionChest);
	}

	// ------------------------------------------------------------------------------------------
	// Ler o texto e as tarefas
	// ------------------------------------------------------------------------------------------

	/**
	 * Lê o texto das páginas, seja o livro editável (WRITABLE_BOOK_CONTENT) ou assinado
	 * (WRITTEN_BOOK_CONTENT).
	 *
	 * <p>FILTERABLE: o jogo guarda o texto "cru" e, se o servidor tiver filtro de palavrões, uma
	 * versão filtrada. Usamos sempre o cru ({@code raw()}), que é o que o dono escreveu.
	 *
	 * @param stack o livro
	 * @return o texto de cada página, na ordem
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
	 * Procura no inventário do jogador o To Do List que pertence a ele. Se houver mais de um,
	 * vale o primeiro na ordem dos slots (barra de atalhos primeiro).
	 *
	 * @param player o jogador (ou o JNPC, que tem o mesmo UUID e o mesmo inventário)
	 * @return o livro, ou vazio se não houver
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
	 * Lê as tarefas do livro do jogador. Chamado pelo JnpcManager quando o JNPC nasce.
	 *
	 * @param player o JNPC (já com o inventário do dono)
	 * @return as tarefas, na ordem de prioridade; vazia se não houver livro ou tarefa válida
	 */
	public static List<JnpcTask> readTasks(Player player) {
		return findOwnedBook(player)
				.map(book -> TaskParser.parse(readPages(book), player.getPlainTextName()).tasks())
				.orElse(List.of());
	}

	// ------------------------------------------------------------------------------------------
	// Eventos: primeiro login e edição
	// ------------------------------------------------------------------------------------------

	/**
	 * Entrega o To Do List no primeiro login (chamado pelo evento JOIN, só para jogadores reais).
	 * Se o inventário estiver cheio, o livro cai no chão aos pés do jogador.
	 *
	 * @param player o jogador que entrou
	 */
	public static void onPlayerJoin(ServerPlayer player) {
		// getAttachedOrElse: lê o attachment; se o jogador nunca o teve, devolve false.
		if (player.getAttachedOrElse(BOOK_RECEIVED, false)) {
			return;
		}
		ItemStack book = create();
		// add() tenta pôr no inventário; se não couber, sobra algo no "book" e o soltamos no chão.
		if (!player.getInventory().add(book)) {
			player.drop(book, false);
		}
		player.setAttached(BOOK_RECEIVED, true);
		player.sendSystemMessage(Component.literal("Você recebeu o To Do List. Escreva nele as tarefas do seu personagem "
				+ "para quando você sair: uma por linha, como \"patrulhar 16\" ou \"seguir Bob\"."));
		IStillHere.LOGGER.info("Gave the To Do List book to {}", player.getPlainTextName());
	}

	/**
	 * Chamado pelo mixin BookEditMixin depois que o jogo gravou o texto de um livro (ao fechar a
	 * tela do livro ou ao assiná-lo). Marca o dono, valida o texto e avisa no chat.
	 *
	 * @param player o jogador que editou
	 * @param slot   o slot do inventário onde está o livro (barra de atalhos ou mão secundária)
	 */
	public static void onBookEdited(ServerPlayer player, int slot) {
		ItemStack stack = player.getInventory().getItem(slot);
		if (!isToDoList(stack)) {
			return; // Livro comum: não é com a gente.
		}
		Optional<UUID> owner = getOwner(stack);
		if (owner.isEmpty()) {
			setOwner(stack, player.getUUID());
			player.sendSystemMessage(Component.literal("Este To Do List agora é seu."));
		} else if (!owner.get().equals(player.getUUID())) {
			player.sendSystemMessage(Component.literal("Este To Do List é de outro jogador: o seu personagem não vai usá-lo."));
			return;
		}

		TaskParser.Result result = TaskParser.parse(readPages(stack), player.getPlainTextName());
		for (String problem : result.problems()) {
			player.sendSystemMessage(Component.literal("To Do List, " + problem).withStyle(style -> style.withColor(0xFF5555)));
		}
		if (result.tasks().isEmpty()) {
			player.sendSystemMessage(Component.literal("To Do List sem tarefas válidas: seu personagem vai ficar parado quando você sair."));
			return;
		}
		MutableComponent summary = Component.literal("To Do List: " + result.tasks().size() + " tarefa(s), em ordem de prioridade:");
		for (int i = 0; i < result.tasks().size(); i++) {
			summary.append("\n " + (i + 1) + ". " + result.tasks().get(i).describe());
		}
		player.sendSystemMessage(summary);
	}
}
