/*
 * ToolContainers.java: o JNPC usa as ferramentas guardadas num "cinto de ferramentas" de mod (como o
 * cinto do ToolBelt), no inventário ou vestido no Curios (Fase 5, decisão do usuário em 2026-12-07:
 * "Sim, o JNPC pode usar o cinto do ToolBelt").
 *
 * COMO FUNCIONA ("pegar emprestado"):
 *  1. O BlockBreaker.chooseTool olha primeiro as ferramentas soltas no inventário. Depois pergunta a
 *     este arquivo se há, dentro de um cinto, uma ferramenta MAIS RÁPIDA para o bloco ({@link #best}).
 *  2. Se houver, a ferramenta sai do cinto e vai para um espaço vazio do inventário ({@link #borrow}),
 *     de preferência da barra de atalhos. Dali ela é usada pelo caminho normal (posta na mão, desgaste
 *     real, loot table com os encantamentos dela).
 *  3. Quando a quebra acaba, a ferramenta volta para o mesmo lugar do cinto ({@link #returnBorrowed}),
 *     chamado pelo JnpcBrain a cada tick em que o JNPC não está quebrando e pelo FarWork no fim do
 *     minerar longe.
 *
 * QUAIS ITENS SÃO "CINTOS": os da tag de item i_still_here:jnpc_tool_containers (arquivo
 * resources/data/i_still_here/tags/item/jnpc_tool_containers.json; o host muda por datapack). Só os
 * da tag, para o JNPC não remexer em mochilas comuns atrás de ferramentas.
 *
 * POR QUE O COMPONENTE E NÃO A CAPABILITY: o conteúdo do cinto fica no componente de dados do próprio
 * jogo "minecraft:container" (o mesmo da caixa de shulker; "componente" = um dado guardado dentro do
 * item). Pela capability de item do NeoForge, o cinto do ToolBelt 2.9.5 diz que tirou e pôs, mas a
 * mudança não fica gravada no item (testado em 2026-12-07: a picareta ficava no cinto E na mão, o que
 * seria duplicação). Por isso este arquivo lê e grava o componente direto. Cintos de outros mods que
 * usem o mesmo componente funcionam igual; os que guardam de outro jeito são ignorados (nada é tirado).
 *
 * ARMADILHAS (regra "nunca duplicar nem perder itens"):
 *  - ORDEM: ao pegar, primeiro o cinto é gravado SEM a ferramenta e só depois ela entra no inventário;
 *    ao devolver, primeiro o cinto é gravado COM ela e só depois ela sai do inventário. Se a gravação
 *    do cinto falhar, o inventário não muda.
 *  - A ferramenta emprestada é lembrada só na memória (mapa abaixo). Se o servidor cair com ela fora
 *    do cinto, ela fica no inventário do jogador: nada se perde, só muda de lugar.
 *  - Se o cinto sumir, mudar ou o lugar dela estiver ocupado, a ferramenta fica no inventário.
 *  - A volta acha a ferramenta pelo próprio objeto (==), não pelo tipo: se o jogador tiver duas
 *    picaretas iguais, a que volta é a emprestada.
 *
 * CONEXÕES: BlockBreaker (escolha da ferramenta), JnpcBrain (volta ao cinto), FarWork (minerar longe),
 * ContainerFood (espaços do inventário e do Curios).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jetbrains.annotations.Nullable;

/**
 * Ferramentas dentro de cintos de mods: achar, pegar emprestado e devolver.
 */
public final class ToolContainers {

	/**
	 * Itens que contam como cinto de ferramentas. Arquivo:
	 * resources/data/i_still_here/tags/item/jnpc_tool_containers.json (padrão: o cinto do ToolBelt,
	 * opcional, para o mod funcionar sem ele).
	 */
	public static final TagKey<Item> TOOL_CONTAINERS = TagKey.create(Registries.ITEM,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_tool_containers"));

	/**
	 * Uma ferramenta achada dentro de um cinto.
	 *
	 * @param containerSlot o espaço do cinto (0 a 35 no inventário, ou a partir de
	 *                      {@link ContainerFood#CURIOS_SLOT_BASE} no Curios)
	 * @param index         o lugar dela dentro do cinto
	 * @param tool          uma cópia da ferramenta (para conferir que ela ainda está lá ao pegar)
	 * @param speed         a velocidade dela no bloco
	 */
	public record Candidate(int containerSlot, int index, ItemStack tool, double speed) {
	}

	/**
	 * Uma ferramenta fora do cinto, esperando para voltar.
	 *
	 * @param containerSlot de que cinto ela saiu
	 * @param index         de que lugar do cinto
	 * @param stack         a pilha DE VERDADE no inventário (achada depois por ==)
	 */
	private record Borrowed(int containerSlot, int index, ItemStack stack) {
	}

	/**
	 * Ferramentas emprestadas por jogador (UUID do dono, o mesmo do JNPC). Só na memória (ver as
	 * armadilhas no cabeçalho). ConcurrentHashMap por segurança, embora tudo rode na thread do servidor.
	 */
	private static final Map<UUID, List<Borrowed>> BORROWED = new ConcurrentHashMap<>();

	/** Só métodos estáticos. */
	private ToolContainers() {
	}

	/**
	 * Procura, dentro dos cintos do jogador, a ferramenta mais rápida que serve.
	 *
	 * @param player   o JNPC (ou o jogador, na conta longe)
	 * @param usable   se a ferramenta serve (solta o drop, durabilidade, regra das folhas); quem decide é
	 *                 o BlockBreaker, com as mesmas regras das ferramentas soltas
	 * @param speed    a velocidade da ferramenta no bloco
	 * @param mustBeat a velocidade a superar (a da melhor ferramenta solta, ou 1 = a mão)
	 * @return a melhor ferramenta dos cintos, ou {@code null} se nenhuma é mais rápida
	 */
	public static @Nullable Candidate best(ServerPlayer player, Predicate<ItemStack> usable,
			ToDoubleFunction<ItemStack> speed, double mustBeat) {
		Candidate best = null;
		double bestSpeed = mustBeat;
		for (int slot : ContainerFood.containerSlots(player)) {
			ItemContainerContents contents = contentsOf(player, slot);
			if (contents == null) {
				continue;
			}
			for (int index = 0; index < contents.getSlots(); index++) {
				ItemStack tool = contents.getStackInSlot(index); // já é uma cópia
				if (tool.isEmpty()) {
					continue;
				}
				double itemSpeed = speed.applyAsDouble(tool);
				if (itemSpeed > bestSpeed && usable.test(tool)) {
					best = new Candidate(slot, index, tool, itemSpeed);
					bestSpeed = itemSpeed;
				}
			}
		}
		return best;
	}

	/**
	 * Diz se uma ferramenta do cinto PODERIA sair agora: precisa de um espaço vazio no inventário.
	 * Usado pelas perguntas que não mudam nada (BlockBreaker.canBreak), para a resposta bater com o que
	 * {@link #borrow} vai conseguir fazer.
	 *
	 * @param player o JNPC (ou o jogador)
	 * @return {@code true} se há um espaço vazio no inventário principal
	 */
	public static boolean canBorrow(ServerPlayer player) {
		return freeSlot(player.getInventory()) >= 0;
	}

	/**
	 * Tira a ferramenta do cinto e a põe num espaço vazio do inventário (o primeiro vazio, de 0 a 35:
	 * a barra de atalhos vem antes, e aí ela nem precisa trocar de lugar com o item da mão).
	 *
	 * @param player    o JNPC (ou o jogador)
	 * @param candidate a ferramenta achada por {@link #best}
	 * @return o espaço do inventário onde ela ficou, ou -1 se não deu (inventário cheio, cinto mudou)
	 */
	public static int borrow(ServerPlayer player, Candidate candidate) {
		Inventory inventory = player.getInventory();
		int free = freeSlot(inventory);
		if (free < 0) {
			return -1; // sem espaço: o JNPC usa as ferramentas soltas (ou a mão)
		}
		ItemContainerContents contents = contentsOf(player, candidate.containerSlot());
		if (contents == null || candidate.index() >= contents.getSlots()) {
			return -1;
		}
		ItemStack tool = contents.getStackInSlot(candidate.index());
		if (!ItemStack.isSameItemSameComponents(tool, candidate.tool()) || tool.getCount() != candidate.tool().getCount()) {
			return -1; // o cinto mudou desde a busca
		}
		// ORDEM: primeiro o cinto sem a ferramenta; só se isso gravar, ela entra no inventário.
		if (!writeContents(player, candidate.containerSlot(), withSlot(contents, candidate.index(), ItemStack.EMPTY))) {
			return -1;
		}
		inventory.setItem(free, tool);
		BORROWED.computeIfAbsent(player.getUUID(), uuid -> new ArrayList<>())
				.add(new Borrowed(candidate.containerSlot(), candidate.index(), tool));
		IStillHere.LOGGER.debug("{} took {} from a tool belt (slot {}, place {}) into inventory slot {}",
				player.getPlainTextName(), tool.getHoverName().getString(), candidate.containerSlot(), candidate.index(), free);
		return free;
	}

	/**
	 * Devolve aos cintos as ferramentas emprestadas. Barato quando não há nenhuma (só olha o mapa), por
	 * isso pode rodar a cada tick.
	 *
	 * <p>Cada ferramenta volta para o lugar de onde saiu. Se o cinto mudou de espaço (o JNPC troca itens
	 * de lugar ao pôr uma ferramenta na mão), ele é procurado nos outros espaços: o primeiro cinto com
	 * aquele lugar vazio. Sem isso, ela fica no inventário (nada se perde).
	 *
	 * @param player o JNPC (ou o jogador)
	 */
	public static void returnBorrowed(ServerPlayer player) {
		List<Borrowed> list = BORROWED.remove(player.getUUID());
		if (list == null) {
			return;
		}
		Inventory inventory = player.getInventory();
		for (Borrowed borrowed : list) {
			int slot = slotOf(inventory, borrowed.stack());
			if (slot < 0 || borrowed.stack().isEmpty()) {
				continue; // a ferramenta saiu do inventário (ou quebrou): nada a devolver
			}
			if (!putBack(player, borrowed, slot)) {
				IStillHere.LOGGER.info("{}: no tool belt took {} back; it stays in inventory slot {}",
						player.getPlainTextName(), borrowed.stack().getHoverName().getString(), slot);
			}
		}
	}

	/**
	 * Põe uma ferramenta emprestada de volta num cinto: primeiro o de origem, depois qualquer outro com
	 * o mesmo lugar vazio.
	 *
	 * @param player   o JNPC (ou o jogador)
	 * @param borrowed a ferramenta
	 * @param slot     onde ela está no inventário
	 * @return {@code true} se voltou (e o espaço do inventário ficou vazio)
	 */
	private static boolean putBack(ServerPlayer player, Borrowed borrowed, int slot) {
		List<Integer> belts = new ArrayList<>();
		belts.add(borrowed.containerSlot());
		for (int other : ContainerFood.containerSlots(player)) {
			if (other != borrowed.containerSlot()) {
				belts.add(other);
			}
		}
		for (int belt : belts) {
			ItemContainerContents contents = contentsOf(player, belt);
			if (contents == null) {
				continue;
			}
			// O componente guarda só até o último lugar ocupado: um lugar além do fim está vazio.
			boolean placeFree = borrowed.index() >= contents.getSlots() || contents.getStackInSlot(borrowed.index()).isEmpty();
			if (!placeFree) {
				continue;
			}
			// ORDEM: o cinto grava a ferramenta (uma cópia) ANTES de ela sair do inventário.
			if (!writeContents(player, belt, withSlot(contents, borrowed.index(), borrowed.stack().copy()))) {
				continue;
			}
			player.getInventory().setItem(slot, ItemStack.EMPTY);
			return true;
		}
		return false;
	}

	/**
	 * O conteúdo de um cinto, ou {@code null} se o espaço não tem um item da tag de cintos.
	 *
	 * @param player o JNPC (ou o jogador)
	 * @param slot   o espaço (como em ContainerFood: inventário ou Curios)
	 * @return o conteúdo (vazio se o cinto está vazio), ou {@code null}
	 */
	private static @Nullable ItemContainerContents contentsOf(ServerPlayer player, int slot) {
		ItemStack item = ContainerFood.itemIn(player, slot);
		if (item.isEmpty() || !item.is(TOOL_CONTAINERS)) {
			return null;
		}
		return item.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
	}

	/**
	 * Uma cópia do conteúdo com um lugar trocado.
	 *
	 * @param contents o conteúdo atual
	 * @param index    o lugar
	 * @param stack    o que fica nele ({@link ItemStack#EMPTY} para esvaziar)
	 * @return o conteúdo novo
	 */
	private static ItemContainerContents withSlot(ItemContainerContents contents, int index, ItemStack stack) {
		NonNullList<ItemStack> list = NonNullList.withSize(Math.max(contents.getSlots(), index + 1), ItemStack.EMPTY);
		contents.copyInto(list);
		list.set(index, stack);
		return ItemContainerContents.fromItems(list);
	}

	/**
	 * Grava o conteúdo novo no cinto do espaço.
	 *
	 * <p>No inventário, muda o próprio item (o componente). No Curios, troca o cinto vestido pela cópia
	 * com o conteúdo novo, numa transação (tira o velho e põe o novo; sem as duas coisas, nada muda).
	 *
	 * @param player   o JNPC (ou o jogador)
	 * @param slot     o espaço do cinto
	 * @param contents o conteúdo novo
	 * @return {@code true} se gravou
	 */
	private static boolean writeContents(ServerPlayer player, int slot, ItemContainerContents contents) {
		if (slot < ContainerFood.CURIOS_SLOT_BASE) {
			ItemStack belt = player.getInventory().getItem(slot);
			if (belt.isEmpty() || !belt.is(TOOL_CONTAINERS)) {
				return false;
			}
			belt.set(DataComponents.CONTAINER, contents);
			player.getInventory().setChanged();
			return true;
		}
		ResourceHandler<ItemResource> curios = ContainerFood.curios(player);
		int index = slot - ContainerFood.CURIOS_SLOT_BASE;
		if (curios == null || index >= curios.size()) {
			return false;
		}
		ItemResource old = curios.getResource(index);
		if (old.isEmpty() || curios.getAmountAsInt(index) != 1) {
			return false;
		}
		ItemStack updated = old.toStack(1);
		updated.set(DataComponents.CONTAINER, contents);
		try (Transaction transaction = Transaction.openRoot()) {
			if (curios.extract(index, old, 1, transaction) != 1
					|| curios.insert(index, ItemResource.of(updated), 1, transaction) != 1) {
				return false; // sem commit: o cinto vestido continua como estava
			}
			transaction.commit();
		}
		return true;
	}

	/**
	 * O primeiro espaço vazio do inventário principal (0 a 8 é a barra de atalhos, 9 a 35 o resto).
	 *
	 * @param inventory o inventário
	 * @return o espaço, ou -1 se está cheio
	 */
	private static int freeSlot(Inventory inventory) {
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			if (inventory.getItem(slot).isEmpty()) {
				return slot;
			}
		}
		return -1;
	}

	/**
	 * Acha uma pilha pelo próprio objeto (==) no inventário principal.
	 *
	 * @param inventory o inventário
	 * @param stack     a pilha
	 * @return o espaço, ou -1
	 */
	private static int slotOf(Inventory inventory, ItemStack stack) {
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			if (inventory.getItem(slot) == stack) {
				return slot;
			}
		}
		return -1;
	}
}
