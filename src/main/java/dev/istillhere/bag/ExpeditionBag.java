/*
 * ARQUIVO: ExpeditionBag.java
 * PAPEL NO MOD: a "bolsa de expedição": os itens e o XP que o JNPC coletou na sessão, separados do
 * inventário original do dono (regra do DESIGN.md: a punição por falha recai só sobre a bolsa).
 *
 * ONDE FICA GUARDADA (decidido na Fase 3): num attachment persistente do jogador. Ele é gravado
 * dentro do playerdata/<uuid>.dat, junto com o inventário. Assim a bolsa e o inventário são sempre
 * salvos juntos: um crash nunca deixa um gravado e o outro não (sem duplicar nem perder itens).
 * O JNPC lê o .dat ao nascer (a bolsa vem junto) e o grava ao sair; o dono recebe a bolsa no login
 * (BagDelivery).
 *
 * IMUTÁVEL: cada mudança cria uma bolsa nova e a pendura de novo no jogador (setAttached). É o jeito
 * recomendado pela Fabric: o attachment nunca muda "por baixo dos panos" sem o jogo saber.
 *
 * CAPTURA DOS DROPS: enquanto o JNPC quebra um bloco, o código de quebra roda dentro de
 * runCapturing(...). Os mixins BlockMixin (itens e XP que cairiam no chão) perguntam capturing() e,
 * se houver um JNPC capturando, mandam o drop para a bolsa dele em vez do mundo.
 *
 * CONEXÕES: registrada em IStillHere (init); usada pelo BlockMixin, por BagDelivery (login) e pelos
 * comandos de teste. A quebra de blocos (etapa 3) chama runCapturing.
 */
package dev.istillhere.bag;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Conteúdo da bolsa: pilhas de itens (no máximo "bagSlots" da config) e pontos de XP.
 *
 * @param items as pilhas de itens (cada uma é um "espaço" da bolsa)
 * @param xp    pontos de experiência guardados (entregues ao dono no login)
 */
public record ExpeditionBag(List<ItemStack> items, int xp) {

	/** Bolsa vazia. */
	public static final ExpeditionBag EMPTY = new ExpeditionBag(List.of(), 0);

	/**
	 * CODEC: a "receita" que o jogo usa para gravar e ler um objeto em NBT. Aqui: uma lista de
	 * pilhas de itens (o codec de ItemStack já guarda encantamentos, nome, durabilidade...) e um
	 * número de XP. Campos ausentes viram lista vazia e 0.
	 */
	public static final Codec<ExpeditionBag> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ItemStack.CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(ExpeditionBag::items),
			Codec.INT.optionalFieldOf("xp", 0).forGetter(ExpeditionBag::xp)
	).apply(instance, ExpeditionBag::new));

	/**
	 * O attachment "bolsa de expedição" (ver o cabeçalho). {@code copyOnDeath}: se o dono morrer
	 * antes de receber a bolsa, ela não some.
	 */
	public static final AttachmentType<ExpeditionBag> ATTACHMENT = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "expedition_bag"),
			builder -> builder.persistent(CODEC).copyOnDeath());

	/**
	 * O JNPC que está capturando drops agora, ou {@code null}. Só a thread principal do servidor
	 * quebra blocos, então um campo estático simples basta (sem concorrência).
	 */
	private static @Nullable JnpcPlayer capturing;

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

	/** Força o carregamento da classe para registrar o attachment (chamado em IStillHere.onInitialize). */
	public static void init() {
		// O trabalho está na inicialização do campo estático ATTACHMENT.
	}

	// ------------------------------------------------------------------------------------------
	// Ler e gravar no jogador
	// ------------------------------------------------------------------------------------------

	/**
	 * @param player o jogador (real ou JNPC)
	 * @return a bolsa dele (vazia se ele nunca teve uma)
	 */
	public static ExpeditionBag of(ServerPlayer player) {
		return player.getAttachedOrElse(ATTACHMENT, EMPTY);
	}

	/**
	 * Troca a bolsa do jogador. Bolsa vazia apaga o attachment (o .dat fica sem a chave).
	 *
	 * @param player o jogador
	 * @param bag    a nova bolsa
	 */
	public static void set(ServerPlayer player, ExpeditionBag bag) {
		if (bag.isEmpty()) {
			player.removeAttached(ATTACHMENT);
		} else {
			player.setAttached(ATTACHMENT, bag);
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

	// ------------------------------------------------------------------------------------------
	// Pôr itens e XP
	// ------------------------------------------------------------------------------------------

	/**
	 * Põe uma pilha na bolsa do jogador, até onde couber.
	 *
	 * <p>Primeiro completa pilhas iguais já guardadas (mesmo item e mesmos componentes, até o
	 * tamanho máximo da pilha, ex.: 64); depois abre espaços novos, até "bagSlots" (config).
	 * <b>Muda a pilha recebida:</b> no fim ela fica só com o que NÃO coube (vazia se coube tudo).
	 *
	 * @param player o dono da bolsa (o JNPC)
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
		int slots = IStillHereConfig.get().bagSlots;
		while (!stack.isEmpty() && items.size() < slots) {
			items.add(stack.split(stack.getMaxStackSize()));
		}
		set(player, new ExpeditionBag(items, bag.xp));
	}

	/**
	 * Soma pontos de XP à bolsa do jogador. O XP não ocupa espaço.
	 *
	 * @param player o dono da bolsa
	 * @param points os pontos
	 */
	public static void addXp(ServerPlayer player, int points) {
		if (points > 0) {
			ExpeditionBag bag = of(player);
			set(player, new ExpeditionBag(bag.items, bag.xp + points));
		}
	}

	// ------------------------------------------------------------------------------------------
	// Captura de drops (usada pelo BlockMixin)
	// ------------------------------------------------------------------------------------------

	/**
	 * Roda uma ação (quebrar um bloco) com os drops indo para a bolsa do JNPC.
	 *
	 * <p>ORDEM E ARMADILHA: o "try/finally" garante que a captura é desligada mesmo se a ação der
	 * erro; senão o próximo bloco quebrado por qualquer jogador iria para a bolsa errada.
	 *
	 * @param jnpc   o JNPC que está quebrando
	 * @param action o código da quebra
	 */
	public static void runCapturing(JnpcPlayer jnpc, Runnable action) {
		JnpcPlayer previous = capturing;
		capturing = jnpc;
		try {
			action.run();
		} finally {
			capturing = previous;
		}
	}

	/** @return o JNPC capturando drops agora, ou {@code null} se nenhum */
	public static @Nullable JnpcPlayer capturing() {
		return capturing;
	}
}
