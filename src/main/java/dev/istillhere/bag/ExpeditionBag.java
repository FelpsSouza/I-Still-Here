/*
 * ExpeditionBag.java: a "bolsa de expedição": os itens e o XP que o JNPC coletou na sessão,
 * separados do inventário original do jogador (DESIGN.md: a punição por falha recai só sobre a bolsa).
 *
 * ONDE FICA GUARDADA (decidido na Fase 3): num attachment do jogador (ver ModAttachments). Ele é
 * gravado dentro do playerdata/<uuid>.dat, junto com o inventário. Assim a bolsa e o inventário são
 * sempre salvos juntos: um crash nunca deixa um gravado e o outro não (sem duplicar nem perder).
 * O JNPC lê o .dat ao nascer (a bolsa vem junto) e o grava ao sair; o jogador recebe a bolsa no login
 * (BagDelivery).
 *
 * IMUTÁVEL: cada mudança cria uma bolsa nova e a pendura de novo no jogador (setData). Assim o
 * attachment nunca muda "por baixo dos panos" sem o jogo saber.
 *
 * CAPTURA DOS DROPS (diferente da versão Fabric, que precisava de mixin): o NeoForge dispara o
 * evento BlockDropsEvent quando um bloco quebrado decide o que vai soltar (itens e XP), ANTES de os
 * itens aparecerem no mundo, e diz QUEM quebrou. Se foi um JNPC, onBlockDrops manda tudo para a
 * bolsa dele. Isso vale para tudo que o JNPC quebra pelo caminho normal do jogador (minerar,
 * coletar e, a partir da etapa 6, a colheita da patrulha).
 * MOBS (etapa 7b, decisão do usuário): os drops e o XP de QUALQUER mob que o JNPC mata (animal
 * caçado, invasor, agressor) também vão para a bolsa, pelos eventos LivingDropsEvent e
 * LivingExperienceDropEvent (onLivingDrops e onLivingExperienceDrop).
 *
 * CONEXÕES: attachment registrado em ModAttachments; onBlockDrops, onLivingDrops e
 * onLivingExperienceDrop ligados em IStillHere; usada por
 * BagDelivery (login), pelos comandos de teste e, a partir da etapa 5, pelo depósito no baú.
 */
package dev.istillhere.bag;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Conteúdo da bolsa: pilhas de itens (no máximo gather.bag_slots) e pontos de XP.
 *
 * @param items as pilhas de itens (cada uma é um "espaço" da bolsa)
 * @param xp    pontos de experiência guardados (entregues ao jogador no login)
 */
public record ExpeditionBag(List<ItemStack> items, int xp) {

	/** Bolsa vazia. */
	public static final ExpeditionBag EMPTY = new ExpeditionBag(List.of(), 0);

	/**
	 * CODEC: a "receita" que o jogo usa para gravar e ler um objeto em NBT. Aqui: uma lista de
	 * pilhas de itens (o codec de ItemStack já guarda encantamentos, nome, durabilidade...) e um
	 * número de XP. Campos ausentes viram lista vazia e 0. É um MapCodec (campos com nome), o
	 * formato que o attachment do NeoForge pede.
	 */
	public static final MapCodec<ExpeditionBag> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
			ItemStack.CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(ExpeditionBag::items),
			Codec.INT.optionalFieldOf("xp", 0).forGetter(ExpeditionBag::xp)
	).apply(instance, ExpeditionBag::new));

	/**
	 * Construtor canônico do record: guarda cópias imutáveis (a lista que veio de fora pode mudar).
	 *
	 * @param items as pilhas
	 * @param xp    o XP (negativo vira 0)
	 */
	public ExpeditionBag {
		items = items.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
		xp = Math.max(0, xp);
	}

	// ------------------------------------------------------------------------------------------
	// Ler e gravar no jogador
	// ------------------------------------------------------------------------------------------

	/**
	 * A bolsa de um jogador.
	 *
	 * @param player o jogador (real ou JNPC)
	 * @return a bolsa dele (vazia se ele nunca teve uma)
	 */
	public static ExpeditionBag of(ServerPlayer player) {
		ExpeditionBag bag = player.getExistingDataOrNull(ModAttachments.EXPEDITION_BAG.get());
		return bag != null ? bag : EMPTY;
	}

	/**
	 * Troca a bolsa do jogador. Bolsa vazia apaga o attachment (o .dat fica sem a chave).
	 *
	 * @param player o jogador
	 * @param bag    a nova bolsa
	 */
	public static void set(ServerPlayer player, ExpeditionBag bag) {
		if (bag.isEmpty()) {
			player.removeData(ModAttachments.EXPEDITION_BAG.get());
		} else {
			player.setData(ModAttachments.EXPEDITION_BAG.get(), bag);
		}
	}

	/** @return {@code true} se não há itens nem XP */
	public boolean isEmpty() {
		return this.items.isEmpty() && this.xp == 0;
	}

	/** @return quantos itens há no total (somando as pilhas) */
	public int totalItems() {
		return this.items.stream().mapToInt(ItemStack::getCount).sum();
	}

	/**
	 * Diz se a bolsa não tem mais nenhum espaço livre (todas as pilhas ocupadas, mesmo que alguma
	 * ainda caiba mais do mesmo item).
	 *
	 * @return {@code true} com gather.bag_slots pilhas
	 */
	public boolean isFull() {
		return this.items.size() >= IStillHereConfig.GATHER_BAG_SLOTS.get();
	}

	// ------------------------------------------------------------------------------------------
	// Pôr itens e XP
	// ------------------------------------------------------------------------------------------

	/**
	 * Põe uma pilha na bolsa do jogador, até onde couber.
	 *
	 * <p>Primeiro completa pilhas iguais já guardadas (mesmo item e mesmos componentes, até o
	 * tamanho máximo da pilha, ex.: 64); depois abre espaços novos, até gather.bag_slots.
	 * <b>Muda a pilha recebida:</b> no fim ela fica só com o que NÃO coube (vazia se coube tudo).
	 *
	 * @param player o jogador da bolsa (o JNPC)
	 * @param stack  a pilha a guardar (diminui conforme entra na bolsa)
	 */
	public static void insert(ServerPlayer player, ItemStack stack) {
		if (stack.isEmpty()) {
			return;
		}
		ExpeditionBag bag = of(player);
		List<ItemStack> items = new ArrayList<>(bag.items.size() + 1);
		for (ItemStack existing : bag.items) {
			items.add(existing.copy());
		}
		for (ItemStack existing : items) {
			if (stack.isEmpty()) {
				break;
			}
			if (ItemStack.isSameItemSameComponents(existing, stack)) {
				int moved = Math.min(stack.getCount(), existing.getMaxStackSize() - existing.getCount());
				if (moved > 0) {
					existing.grow(moved);
					stack.shrink(moved);
				}
			}
		}
		int slots = IStillHereConfig.GATHER_BAG_SLOTS.get();
		while (!stack.isEmpty() && items.size() < slots) {
			items.add(stack.split(stack.getMaxStackSize()));
		}
		set(player, new ExpeditionBag(items, bag.xp));
	}

	/**
	 * Tira UM item da bolsa: o primeiro que passa no teste. Usado no replantio da patrulha (DESIGN.md:
	 * "sementes e mudas usadas saem da bolsa").
	 *
	 * @param player o jogador da bolsa (o JNPC)
	 * @param test   qual item serve (ex.: "é semente de trigo")
	 * @return o item tirado (quantidade 1), ou {@link ItemStack#EMPTY} se não havia nenhum
	 */
	public static ItemStack takeOne(ServerPlayer player, Predicate<ItemStack> test) {
		ExpeditionBag bag = of(player);
		List<ItemStack> items = new ArrayList<>(bag.items.size());
		ItemStack taken = ItemStack.EMPTY;
		for (ItemStack existing : bag.items) {
			ItemStack copy = existing.copy();
			if (taken.isEmpty() && test.test(copy)) {
				taken = copy.split(1); // split tira 1 da cópia; pilha que fica vazia some no construtor
			}
			items.add(copy);
		}
		if (!taken.isEmpty()) {
			set(player, new ExpeditionBag(items, bag.xp));
		}
		return taken;
	}

	/**
	 * Soma pontos de XP à bolsa do jogador. O XP não ocupa espaço.
	 *
	 * @param player o jogador da bolsa
	 * @param points os pontos
	 */
	public static void addXp(ServerPlayer player, int points) {
		if (points > 0) {
			ExpeditionBag bag = of(player);
			set(player, new ExpeditionBag(bag.items, bag.xp + points));
		}
	}

	// ------------------------------------------------------------------------------------------
	// Captura dos drops (evento do NeoForge)
	// ------------------------------------------------------------------------------------------

	/**
	 * Evento do NeoForge: um bloco foi quebrado e os drops já foram decididos (pela loot table, com
	 * a ferramenta: Fortuna e Toque Suave contam), mas ainda não apareceram no mundo.
	 *
	 * <p>Se quem quebrou foi um JNPC: cada item vai para a bolsa dele; o que couber inteiro sai da
	 * lista de drops (não aparece no chão); o que não couber fica na lista e cai no chão, como para
	 * um jogador com o inventário cheio. O XP vai para a bolsa e é zerado no evento.
	 *
	 * <p>ARMADILHAS:
	 * <ul>
	 *   <li>o evento NÃO é cancelado: cancelar também impediria {@code spawnAfterBreak} (ex.: a traça
	 *       que sai da pedra infestada), e o JNPC deve viver o mesmo que um jogador;</li>
	 *   <li>a gamerule de drops de blocos já é checada pelo jogo antes de montar a lista de itens; o
	 *       XP, não: por isso ele só vai para a bolsa com a gamerule ligada;</li>
	 *   <li>blocos que caem de tabela (ex.: a tocha em cima do bloco quebrado) não têm "quem
	 *       quebrou" e caem no chão normalmente (o JNPC não os pega). A exceção são as posições
	 *       "reservadas" em DropClaims: o resto de uma cana, bambu ou cacto que o JNPC cortou na
	 *       colheita da patrulha (eles caem no tick seguinte, sem quem quebrou).</li>
	 * </ul>
	 *
	 * @param event o evento, com a lista de itens e o XP
	 */
	public static void onBlockDrops(BlockDropsEvent event) {
		JnpcPlayer jnpc = event.getBreaker() instanceof JnpcPlayer breaker ? breaker
				: DropClaims.claimant(event.getLevel(), event.getPos());
		if (jnpc == null) {
			return;
		}
		Iterator<ItemEntity> drops = event.getDrops().iterator();
		while (drops.hasNext()) {
			ItemEntity drop = drops.next();
			ItemStack stack = drop.getItem().copy();
			int before = stack.getCount();
			insert(jnpc, stack);
			logCollected(jnpc, drop.getItem(), before - stack.getCount());
			if (stack.isEmpty()) {
				drops.remove(); // coube tudo: nada aparece no chão
			} else {
				drop.setItem(stack); // só o que não coube cai no chão
			}
		}
		if (event.getDroppedExperience() > 0 && event.getLevel().getGameRules().get(GameRules.BLOCK_DROPS)) {
			addXp(jnpc, event.getDroppedExperience());
			event.setDroppedExperience(0);
		}
	}

	/**
	 * Evento do NeoForge: um mob morreu e os itens que ele solta (loot table, equipamento) já foram
	 * juntados numa lista, mas ainda não apareceram no mundo.
	 *
	 * <p>Se quem matou foi um JNPC (ver {@link #killerJnpc}): cada item vai para a bolsa dele; o que
	 * couber sai da lista, o que não couber cai no chão (como em onBlockDrops). O evento não é
	 * cancelado, para os outros mods continuarem vendo a morte normalmente.
	 *
	 * @param event o evento, com o mob, a causa da morte e a lista de itens
	 */
	public static void onLivingDrops(LivingDropsEvent event) {
		JnpcPlayer jnpc = killerJnpc(event.getEntity(), event.getSource().getEntity(), event.isRecentlyHit());
		if (jnpc == null) {
			return;
		}
		dev.istillhere.jnpc.ActivityLog.add(jnpc.getUUID(), "kill:" + event.getEntity().getType().builtInRegistryHolder().getRegisteredName(),
				"matou " + event.getEntity().getName().getString());
		Iterator<ItemEntity> drops = event.getDrops().iterator();
		while (drops.hasNext()) {
			ItemEntity drop = drops.next();
			ItemStack stack = drop.getItem().copy();
			int before = stack.getCount();
			insert(jnpc, stack);
			logCollected(jnpc, drop.getItem(), before - stack.getCount());
			if (stack.isEmpty()) {
				drops.remove();
			} else {
				drop.setItem(stack);
			}
		}
	}

	/**
	 * Anota no log do radar (ActivityLog) os itens que entraram na bolsa. Itens iguais seguidos se juntam
	 * numa linha só ("coletou 12 Pedregulho").
	 *
	 * @param jnpc    o JNPC
	 * @param item    o item (só para o nome e o ID; a quantidade vem em {@code entered})
	 * @param entered quantos entraram na bolsa (0 = nada a anotar)
	 */
	private static void logCollected(JnpcPlayer jnpc, ItemStack item, int entered) {
		dev.istillhere.jnpc.ActivityLog.add(jnpc.getUUID(), "item:" + item.getItem().builtInRegistryHolder().getRegisteredName(),
				"coletou %d " + item.getHoverName().getString(), entered);
	}

	/**
	 * Evento do NeoForge: um mob morto vai soltar XP. O jogo só chega aqui se o XP vale (morto por um
	 * jogador, gamerule de drops de mobs ligada), e "quem atacou" é o último jogador que o machucou.
	 * Se for um JNPC, o XP vai para a bolsa e as bolinhas não aparecem.
	 *
	 * @param event o evento, com o XP e quem atacou
	 */
	public static void onLivingExperienceDrop(LivingExperienceDropEvent event) {
		if (event.getAttackingPlayer() instanceof JnpcPlayer jnpc && event.getDroppedExperience() > 0) {
			addXp(jnpc, event.getDroppedExperience());
			event.setDroppedExperience(0);
		}
	}

	/**
	 * Descobre se um JNPC matou o mob: o golpe final veio dele, ou o mob morreu de outro jeito (queda,
	 * fogo) logo depois de o JNPC machucá-lo (o mesmo critério do jogo para o "morto por jogador").
	 *
	 * @param dead        o mob morto
	 * @param killer      quem causou o dano final (pode ser {@code null}: queda, lava)
	 * @param recentlyHit {@code true} se um jogador machucou o mob há pouco
	 * @return o JNPC, ou {@code null} se não foi um JNPC
	 */
	private static @Nullable JnpcPlayer killerJnpc(LivingEntity dead, @Nullable Entity killer, boolean recentlyHit) {
		if (killer instanceof JnpcPlayer jnpc) {
			return jnpc;
		}
		return recentlyHit && dead.getLastHurtByPlayer() instanceof JnpcPlayer jnpc ? jnpc : null;
	}
}
