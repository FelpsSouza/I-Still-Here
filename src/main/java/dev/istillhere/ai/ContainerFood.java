/*
 * ContainerFood.java: a comida guardada DENTRO de itens com inventário (mochilas de outros mods, como a
 * Sophisticated Backpacks; e qualquer outro item que tenha inventário pela API do NeoForge). Opção B das
 * mochilas (decisão do usuário na Fase 5, confirmada na etapa 8 em 2026-12-07): o JNPC come primeiro a
 * comida solta do inventário; quando ela acaba, come a de dentro das mochilas.
 *
 * CAPABILITY DE ITEM: assim como um bloco pode oferecer "um inventário" (Capabilities.Item.BLOCK, usado
 * no Baú de Expedição), um ITEM também pode (Capabilities.Item.ITEM). Quem oferece é o mod do item; o
 * nosso código não sabe que é uma mochila, nem de qual mod: pergunta "você tem inventário?" e, se sim,
 * lê e tira itens por um ResourceHandler. Por isso não há nenhum ID de mochila fixo no código.
 *
 * ITEMACCESS: a capability de um item precisa saber ONDE o item está (para poder mudá-lo, por exemplo
 * gravar o novo conteúdo da mochila). ItemAccess.forPlayerSlot diz "no espaço N do inventário deste
 * jogador".
 *
 * TRANSAÇÃO: tirar um item de um ResourceHandler acontece dentro de uma transação; só depois do
 * commit a mudança vale. Sem commit (ou com erro no meio), nada muda: não há como perder nem duplicar
 * a comida.
 *
 * MOCHILA VESTIDA (Curios, teste da Fase 5): o Curios guarda os acessórios vestidos (mochila nas costas,
 * anéis, cintos) fora do inventário comum e os mostra pela capability de entidade "curios:item_handler",
 * do tipo padrão de inventário do NeoForge. Uma capability é achada pelo nome e pelo tipo, então o mod a
 * pede sem depender do Curios (sem o Curios instalado, ela simplesmente não existe). Os espaços do Curios
 * viram números a partir de CURIOS_SLOT_BASE, e o resto do código (JnpcHunger, FarClock) não precisa
 * saber de onde a mochila veio.
 *
 * CONEXÕES: usado pelo JnpcHunger (comer ao vivo) e pelo FarClock (comer na conta longe). A regra de
 * "o que é comida" é a mesma de JnpcHunger.isEdible.
 */
package dev.istillhere.ai;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.EntityCapability;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jetbrains.annotations.Nullable;

/**
 * Comida dentro de mochilas (e outros itens com inventário) do inventário do jogador.
 */
public final class ContainerFood {

	/**
	 * Quantos espaços do inventário são olhados: os 36 comuns (barra de atalhos + mochila do jogador).
	 * Armadura e mão secundária ficam de fora. A mochila vestida nas costas pelo Curios entra pelos
	 * espaços a partir de CURIOS_SLOT_BASE.
	 */
	private static final int MAIN_SLOTS = Inventory.INVENTORY_SIZE;

	/**
	 * Primeiro número dos espaços do Curios: o espaço 1000 é o índice 0 do inventário do Curios, o 1001 o
	 * índice 1... Bem acima dos 36 do inventário comum, para nunca se confundir com eles. A conta longe
	 * (FarClock) monta chaves com este número; 1000 cabe nela com folga.
	 */
	public static final int CURIOS_SLOT_BASE = 1000;

	/**
	 * Os acessórios vestidos do Curios, pela capability de entidade "curios:item_handler" (nome e tipo
	 * iguais aos do Curios: o NeoForge devolve a mesma capability). Sem o Curios, a entidade não a tem e
	 * getCapability devolve null.
	 */
	private static final EntityCapability<ResourceHandler<ItemResource>, Void> CURIOS_ITEMS = EntityCapability.createVoid(
			Identifier.fromNamespaceAndPath("curios", "item_handler"), ResourceHandler.asClass());

	/**
	 * Uma comida dentro de um item com inventário.
	 *
	 * @param inventorySlot espaço do inventário do jogador onde está a mochila (a partir de
	 *                      CURIOS_SLOT_BASE: espaço do Curios, mochila vestida)
	 * @param index         posição da comida dentro da mochila
	 * @param resource      o item (tipo e componentes), sem a quantidade
	 * @param amount        quantas unidades há nessa posição
	 * @param food          quanto enche (componente FOOD)
	 */
	public record Entry(int inventorySlot, int index, ItemResource resource, int amount, FoodProperties food) {
	}

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ContainerFood() {
	}

	/**
	 * O inventário de dentro do item de um espaço, se ele tiver.
	 *
	 * @param player o jogador (o JNPC ou o jogador que entrou)
	 * @param slot   o espaço do inventário
	 * @return o inventário do item, ou {@code null} se o espaço está vazio ou o item não tem inventário
	 */
	private static @Nullable ResourceHandler<ItemResource> handler(ServerPlayer player, int slot) {
		if (slot >= CURIOS_SLOT_BASE) {
			ResourceHandler<ItemResource> curios = player.getCapability(CURIOS_ITEMS);
			int index = slot - CURIOS_SLOT_BASE;
			if (curios == null || index >= curios.size() || curios.getResource(index).isEmpty()) {
				return null;
			}
			// "Strict": a mudança no conteúdo da mochila volta só para este espaço do Curios.
			return ItemAccess.forHandlerIndexStrict(curios, index).getCapability(Capabilities.Item.ITEM);
		}
		if (player.getInventory().getItem(slot).isEmpty()) {
			return null;
		}
		return ItemAccess.forPlayerSlot(player, slot).getCapability(Capabilities.Item.ITEM);
	}

	/**
	 * O inventário do Curios do jogador (todos os espaços vestidos), ou {@code null} sem o Curios.
	 * Usado pelo ToolContainers para trocar um cinto vestido pela versão nova dele.
	 *
	 * @param player o JNPC (ou o jogador)
	 * @return o inventário do Curios, ou {@code null}
	 */
	static @Nullable ResourceHandler<ItemResource> curios(ServerPlayer player) {
		return player.getCapability(CURIOS_ITEMS);
	}

	/**
	 * O item que está num espaço (inventário principal ou, a partir de {@link #CURIOS_SLOT_BASE}, Curios).
	 * Usado pelo ToolContainers para saber se o item é um cinto de ferramentas (tag) antes de abrir o
	 * inventário dele.
	 *
	 * @param player o JNPC (ou o jogador)
	 * @param slot   o espaço, nos mesmos números de {@link #containerSlots}
	 * @return uma cópia do item (mudá-la não muda o inventário), ou {@link ItemStack#EMPTY}
	 */
	static ItemStack itemIn(ServerPlayer player, int slot) {
		if (slot >= CURIOS_SLOT_BASE) {
			ResourceHandler<ItemResource> curios = player.getCapability(CURIOS_ITEMS);
			int index = slot - CURIOS_SLOT_BASE;
			if (curios == null || index >= curios.size()) {
				return ItemStack.EMPTY;
			}
			return curios.getResource(index).toStack(curios.getAmountAsInt(index));
		}
		return player.getInventory().getItem(slot).copy();
	}

	/**
	 * Os espaços onde pode haver uma mochila: os 36 do inventário comum e, com o Curios, os dele (a partir
	 * de CURIOS_SLOT_BASE). Primeiro o inventário: a mochila na mão é usada antes da vestida.
	 *
	 * @param player o jogador
	 * @return os números dos espaços
	 */
	static List<Integer> containerSlots(ServerPlayer player) {
		List<Integer> slots = new ArrayList<>();
		for (int slot = 0; slot < MAIN_SLOTS; slot++) {
			slots.add(slot);
		}
		ResourceHandler<ItemResource> curios = player.getCapability(CURIOS_ITEMS);
		if (curios != null) {
			for (int index = 0; index < curios.size(); index++) {
				slots.add(CURIOS_SLOT_BASE + index);
			}
		}
		return slots;
	}

	/**
	 * Lista a comida que o JNPC aceita (JnpcHunger.isEdible) dentro dos itens com inventário.
	 *
	 * @param player o jogador
	 * @return as comidas, na ordem dos espaços (vazia se não há mochila ou comida)
	 */
	public static List<Entry> list(ServerPlayer player) {
		List<Entry> entries = new ArrayList<>();
		for (int slot : containerSlots(player)) {
			ResourceHandler<ItemResource> handler = handler(player, slot);
			if (handler == null) {
				continue;
			}
			for (int index = 0; index < handler.size(); index++) {
				ItemResource resource = handler.getResource(index);
				int amount = handler.getAmountAsInt(index);
				if (resource.isEmpty() || amount <= 0) {
					continue;
				}
				ItemStack sample = resource.toStack(1);
				if (JnpcHunger.isEdible(sample)) {
					entries.add(new Entry(slot, index, resource, amount, sample.get(DataComponents.FOOD)));
				}
			}
		}
		return entries;
	}

	/**
	 * Diz se o item de um espaço é um "recipiente ainda não montado": tem inventário pela API do
	 * NeoForge (capability de itens), mas o inventário ainda não existe. É o caso das mochilas do
	 * Sophisticated Backpacks antes de serem abertas pela primeira vez: o armazenamento delas só é criado
	 * na primeira abertura, e até lá a API mostra um inventário sem espaços. Usado pelo aviso da mochila
	 * nunca aberta (BackpackNotice).
	 *
	 * @param player o jogador
	 * @param slot   espaço do inventário principal (0 a 35)
	 * @return {@code true} se o item tem inventário, mas com zero espaços
	 */
	public static boolean isUnopenedContainer(ServerPlayer player, int slot) {
		ResourceHandler<ItemResource> handler = handler(player, slot);
		return handler != null && handler.size() == 0;
	}

	/**
	 * Os espaços do inventário principal com um recipiente ainda não montado (ver
	 * {@link #isUnopenedContainer}).
	 *
	 * @param player o jogador
	 * @return os números dos espaços, em ordem
	 */
	public static List<Integer> unopenedContainerSlots(ServerPlayer player) {
		List<Integer> slots = new ArrayList<>();
		for (int slot = 0; slot < MAIN_SLOTS; slot++) {
			if (isUnopenedContainer(player, slot)) {
				slots.add(slot);
			}
		}
		return slots;
	}

	/**
	 * A comida que enche MENOS dentro das mochilas (mesma ordem de consumo do inventário).
	 *
	 * @param player o jogador
	 * @return a comida, ou {@code null} se não há
	 */
	public static @Nullable Entry cheapest(ServerPlayer player) {
		Entry best = null;
		for (Entry entry : list(player)) {
			if (best == null || entry.food().nutrition() < best.food().nutrition()) {
				best = entry;
			}
		}
		return best;
	}

	/**
	 * Tira UMA unidade de uma comida de dentro da mochila.
	 *
	 * <p>ARMADILHA: confere de novo o que está na posição (a mochila pode ter mudado desde a lista) e
	 * só tira se for o mesmo item. Se a mochila sumiu ou mudou, devolve vazio e nada acontece.
	 *
	 * @param player        o jogador
	 * @param inventorySlot espaço da mochila
	 * @param index         posição da comida dentro dela
	 * @param resource      o item esperado
	 * @return a unidade tirada (quantidade 1), ou {@link ItemStack#EMPTY} se não deu
	 */
	public static ItemStack takeOne(ServerPlayer player, int inventorySlot, int index, ItemResource resource) {
		ResourceHandler<ItemResource> handler = handler(player, inventorySlot);
		if (handler == null || index >= handler.size() || !handler.getResource(index).equals(resource)) {
			return ItemStack.EMPTY;
		}
		try (Transaction transaction = Transaction.openRoot()) {
			int taken = handler.extract(index, resource, 1, transaction);
			if (taken != 1) {
				return ItemStack.EMPTY; // sem commit: nada mudou
			}
			transaction.commit();
		}
		return resource.toStack(1);
	}
}
