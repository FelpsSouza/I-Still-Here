/*
 * ModAttachments.java: os dados extras que o mod "pendura" nos jogadores.
 *
 * DATA ATTACHMENT (NeoForge): um valor extra que um mod prende a uma entidade (aqui, ao jogador),
 * sem mexer na classe do jogo. Com um "serializador" (Codec), o valor é gravado junto com a
 * entidade: no caso do jogador, dentro do arquivo playerdata/<uuid>.dat (o NeoForge o coloca no
 * bloco "neoforge:attachments" de Entity.saveWithoutId). Por isso ele viaja junto com o JNPC, que
 * lê e grava esse mesmo arquivo, sem nenhum código a mais.
 *
 * REGISTRO: tudo o que um mod cria no jogo (itens, blocos, attachments...) precisa ser registrado
 * com um nome único ("i_still_here:to_do_list_received"). O DeferredRegister do NeoForge guarda os
 * pedidos e os registra na hora certa do carregamento; para isso ele é ligado ao event bus do mod
 * (ver IStillHere).
 *
 * CONEXÕES: registrado por IStillHere; BOOK_RECEIVED é usado pelo ToDoListBook; EXPEDITION_BAG, pela
 * ExpeditionBag (bolsa de expedição, Fase 3); OWNER_NOTICES, pela OwnerNotices (avisos do JNPC ao jogador);
 * FAR_CLOCK_APPLIED, pelo FarClock (simulação longe, Fase 4); TREE_CUT, pelo GatherBehavior (árvore
 * em corte, Fase 5); WORK_SESSION_START, pelo WorkPace (rendimento decrescente, Fase 5); PILLAR_BORROWED,
 * pela PillarClimb (blocos da torre tirados do inventário, Fase 5); EXPEDITION_PLACES e EXPEDITION_STATE,
 * pela expedição (ExpeditionPlaces, ExpeditionBehavior; Fase 5).
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import dev.istillhere.IStillHere;
import dev.istillhere.ai.BridgeBuilder;
import dev.istillhere.bag.ExpeditionBag;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Registro dos attachments do mod.
 */
public final class ModAttachments {

	/** Lista de registros pendentes do tipo "attachment", com o namespace do mod. */
	private static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES =
			DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, IStillHere.MOD_ID);

	/**
	 * "Livro já entregue": {@code true} depois que o jogador recebeu o To Do List no primeiro login.
	 *
	 * <ul>
	 *   <li>{@code builder(() -> false)}: quem nunca recebeu vale {@code false};</li>
	 *   <li>{@code serialize(...)}: grava no .dat do jogador (sem isso, o valor some ao sair);</li>
	 *   <li>{@code copyOnDeath()}: ao morrer e renascer, o jogo cria um jogador novo; sem esta opção o
	 *       valor voltaria a {@code false} e o jogador ganharia outro livro a cada morte.</li>
	 * </ul>
	 *
	 * <p>"Supplier": o valor real só existe depois do registro; {@code BOOK_RECEIVED.get()} o entrega.
	 */
	public static final Supplier<AttachmentType<Boolean>> BOOK_RECEIVED = ATTACHMENT_TYPES.register(
			"to_do_list_received",
			() -> AttachmentType.builder(() -> false)
					.serialize(Codec.BOOL.fieldOf("received"))
					.copyOnDeath()
					.build());

	/**
	 * A bolsa de expedição (itens e XP que o JNPC coletou), gravada no .dat do jogador junto com o
	 * inventário. O segundo argumento de {@code serialize} diz "só grave se não estiver vazia":
	 * jogadores sem bolsa não ganham uma chave vazia no arquivo.
	 *
	 * <p>{@code copyOnDeath}: se o jogador morrer antes de receber a bolsa, ela não some.
	 */
	public static final Supplier<AttachmentType<ExpeditionBag>> EXPEDITION_BAG = ATTACHMENT_TYPES.register(
			"expedition_bag",
			() -> AttachmentType.builder(() -> ExpeditionBag.EMPTY)
					.serialize(ExpeditionBag.CODEC, bag -> !bag.isEmpty())
					.copyOnDeath()
					.build());

	/**
	 * Avisos que o JNPC deixa para o jogador ler no próximo login (ex.: "não consegui guardar a bolsa no
	 * Baú de Expedição: o baú está cheio"). Uma lista de textos, gravada no .dat como a bolsa: o jogador
	 * está offline quando o problema acontece, e é esse .dat que ele lê ao entrar. Lista vazia não é
	 * gravada. Ver OwnerNotices.
	 */
	public static final Supplier<AttachmentType<List<String>>> OWNER_NOTICES = ATTACHMENT_TYPES.register(
			"owner_notices",
			() -> AttachmentType.<List<String>>builder(() -> List.of())
					.serialize(Codec.STRING.listOf().fieldOf("notices"), notices -> !notices.isEmpty())
					.copyOnDeath()
					.build());

	/**
	 * Qual sessão longe (Fase 4) já foi aplicada a este jogador: o {@code farSince} da ficha da
	 * sessão cujo tempo passado (fome, comida comida) o FarClock já descontou. 0 = nenhuma.
	 *
	 * <p>POR QUE NO .dat E NÃO NA FICHA: este número é gravado no MESMO arquivo que o inventário. Se o
	 * servidor cair, os dois voltam juntos: ou a comida já foi comida E a sessão está marcada, ou
	 * nenhum dos dois. Assim a mesma sessão nunca é descontada duas vezes (nunca some comida a mais).
	 * Gravado só quando diferente de 0.
	 */
	public static final Supplier<AttachmentType<Long>> FAR_CLOCK_APPLIED = ATTACHMENT_TYPES.register(
			"far_clock_applied",
			() -> AttachmentType.builder(() -> 0L)
					.serialize(Codec.LONG.fieldOf("session"), session -> session != 0L)
					.copyOnDeath()
					.build());

	/**
	 * A árvore que o JNPC está cortando na patrulha (Fase 5): os troncos e, com a escada caracol, o
	 * tronco 2x2 e a coluna de entrada. Gravada no .dat para o corte ser retomado quando o JNPC volta
	 * ao mundo ou depois de um reinício. Vazia não é gravada. Sem copyOnDeath: o jogador que morre não
	 * corta a árvore do JNPC. Ver TreeCut.
	 */
	public static final Supplier<AttachmentType<TreeCut>> TREE_CUT = ATTACHMENT_TYPES.register(
			"tree_cut",
			() -> AttachmentType.builder(() -> TreeCut.NONE)
					.serialize(TreeCut.CODEC.fieldOf("tree"), cut -> !cut.isEmpty())
					.build());

	/**
	 * Quando a sessão do JNPC começou, no relógio do mundo (ticks de jogo da Overworld, que só andam com
	 * o servidor ligado). 0 = sem sessão. Gravado no .dat para valer depois de um reinício e enquanto o
	 * JNPC está longe; apagado no login do jogador. Sem copyOnDeath. Ver WorkPace.
	 */
	public static final Supplier<AttachmentType<Long>> WORK_SESSION_START = ATTACHMENT_TYPES.register(
			"work_session_start",
			() -> AttachmentType.builder(() -> 0L)
					.serialize(Codec.LONG.fieldOf("tick"), tick -> tick != 0L)
					.build());

	/**
	 * Blocos que a torre do JNPC pegou EMPRESTADOS do inventário do jogador (Fase 5; a torre usa a bolsa
	 * primeiro e depois o inventário): quantos de cada item ainda estão na torre. Quando um bloco da
	 * torre volta, ele vai para o inventário enquanto houver "dívida" daquele item; senão, para a bolsa.
	 *
	 * <p>POR QUE NO .dat (e não na ficha do JNPC): é o mesmo arquivo do inventário. Se o servidor cair,
	 * o inventário e a dívida voltam juntos, e o bloco nunca é devolvido duas vezes nem para o lugar
	 * errado. Vazio não é gravado. Sem copyOnDeath. Ver PillarClimb.
	 */
	public static final Supplier<AttachmentType<Map<Item, Integer>>> PILLAR_BORROWED = ATTACHMENT_TYPES.register(
			"pillar_borrowed",
			() -> AttachmentType.<Map<Item, Integer>>builder(() -> Map.of())
					// unboundedMap: um mapa "id do item -> número" no arquivo (ex.: minecraft:oak_planks: 3).
					.serialize(Codec.unboundedMap(BuiltInRegistries.ITEM.byNameCodec(), Codec.INT).fieldOf("blocks"),
							borrowed -> !borrowed.isEmpty())
					.build());

	/**
	 * Pontes temporárias do JNPC ainda de pé (Fase 5, item B7): onde estão, de que beira saíram e de
	 * onde veio cada bloco (bolsa ou inventário), para serem desmontadas mesmo depois de um crash, de
	 * um reinício ou de uma ida para longe.
	 *
	 * <p>POR QUE NO .dat (e não na ficha do JNPC): é o mesmo arquivo do inventário, como a dívida da
	 * torre (PILLAR_BORROWED). Lista vazia não é gravada. Sem copyOnDeath. Ver ai/BridgeBuilder.
	 */
	public static final Supplier<AttachmentType<List<BridgeBuilder.Built>>> TEMP_BRIDGES = ATTACHMENT_TYPES.register(
			"temp_bridges",
			() -> AttachmentType.<List<BridgeBuilder.Built>>builder(() -> List.of())
					.serialize(BridgeBuilder.Built.CODEC.listOf().fieldOf("bridges"), bridges -> !bridges.isEmpty())
					.build());

	/**
	 * Lugares desbloqueados para expedições (pedido do usuário em 2026-12-07): biomas e estruturas que o
	 * jogador real já pisou, com a "foto" de cada um (ExpeditionPlace). Gravado no .dat, então o JNPC
	 * (mesmo arquivo) os conhece. {@code copyOnDeath}: morrer não apaga o que o jogador já explorou.
	 * Lista vazia não é gravada. Ver jnpc/ExpeditionPlaces.
	 */
	public static final Supplier<AttachmentType<List<ExpeditionPlace>>> EXPEDITION_PLACES = ATTACHMENT_TYPES.register(
			"expedition_places",
			() -> AttachmentType.<List<ExpeditionPlace>>builder(() -> List.of())
					.serialize(ExpeditionPlace.CODEC.listOf().fieldOf("places"), places -> !places.isEmpty())
					.copyOnDeath()
					.build());

	/**
	 * A expedição em curso do JNPC (ExpeditionState): linha, destino e fase. Gravada no .dat para valer
	 * entre as saídas e voltas do mundo e depois de um reinício. Sem expedição não é gravada. Sem
	 * copyOnDeath: a morte do JNPC encerra a expedição.
	 */
	public static final Supplier<AttachmentType<ExpeditionState>> EXPEDITION_STATE = ATTACHMENT_TYPES.register(
			"expedition_state",
			() -> AttachmentType.builder(() -> ExpeditionState.NONE)
					.serialize(ExpeditionState.CODEC.fieldOf("expedition"), state -> state.active())
					.build());

	/** Construtor privado: a classe só tem campos e métodos estáticos. */
	private ModAttachments() {
	}

	/**
	 * Liga o registro ao event bus do mod. Chamado uma vez, no construtor de IStillHere.
	 *
	 * @param modEventBus event bus de carregamento do mod
	 */
	public static void register(IEventBus modEventBus) {
		ATTACHMENT_TYPES.register(modEventBus);
	}
}
