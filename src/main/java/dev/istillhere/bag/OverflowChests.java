/*
 * OverflowChests.java: o "baú de sobra". Quando o jogador loga e a bolsa de expedição não cabe no
 * inventário dele, o resto vai para um baú criado perto dele (DESIGN.md, "Baú de sobra").
 *
 * REGRAS (decididas na Fase 3):
 *  - o baú aparece no bloco livre mais próximo do jogador, num raio de gather.overflow_chest_radius
 *    (padrão 5). "Livre" = ar, com um bloco firme embaixo e fora do corpo do jogador;
 *  - sem lugar livre no raio, a sobra cai aos pés do jogador;
 *  - só o jogador abre na primeira vez; depois disso, qualquer um;
 *  - ninguém quebra o baú (senão ele viraria um baú de graça). Ele some sozinho, SEM soltar o
 *    bloco, quando fica vazio e fechado. Com itens dentro, continua lá: nenhum item se perde.
 *
 * COMO O MOD SABE QUAIS BAÚS SÃO "DE SOBRA": uma lista salva no mundo (SavedData, arquivo
 * world/data/i_still_here/overflow_chests.dat) com posição, jogador e "já foi aberto". A cada segundo
 * o mod olha os baús da lista que estão carregados: vazio e sem ninguém olhando → some.
 * Se o bloco já não for um baú (explosão, outro mod), ele sai da lista.
 *
 * POR QUE UM BAÚ COMUM DO JOGO: é um bloco "utilitário" do próprio mod, não um alvo de tarefa, então
 * a regra "nada de ID fixo" (que vale para o que o JNPC coleta) não se aplica. Um bloco próprio, com
 * visual próprio, pode vir na Fase 7. TODO(fase7)
 *
 * BAÚ TEMPORÁRIO (decisão do usuário no fechamento da Fase 3): quando o JNPC chega ao Baú de
 * Expedição e não consegue guardar a bolsa (baú cheio, quebrado, trancado, área protegida), ele cria
 * um baú temporário ao lado do Baú de Expedição e guarda nele (placeTemporary). Vale tudo o que vale
 * para o baú de sobra (só o jogador abre primeiro, ninguém quebra, some vazio); a diferença é que quem o
 * coloca é o JNPC, pelo caminho normal de colocar um bloco: o evento EntityPlaceEvent do NeoForge, o
 * mesmo que os mods de claim ouvem, pode recusar. No máximo gather.max_temporary_chests por jogador.
 * Os próximos depósitos tentam primeiro o Baú de Expedição (o jogador pode tê-lo esvaziado) e depois
 * os baús temporários que já existem.
 *
 * SAVED DATA: dados do mundo (não de um jogador) que o jogo grava junto com o mundo (ver
 * JnpcSavedData). CODEC: a "receita" para gravar e ler em NBT.
 *
 * CONEXÕES: BagDelivery e o comando de teste chamam place(); IStillHere liga os eventos (clique
 * direito em bloco, quebra de bloco, tick do servidor) a onRightClickBlock, onBreakBlock e onServerTick.
 */
package dev.istillhere.bag;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A lista de baús de sobra do mundo e as regras deles.
 */
public class OverflowChests extends SavedData {

	/**
	 * Um baú de sobra.
	 *
	 * @param pos    dimensão e posição do baú
	 * @param owner  UUID do jogador (o único que abre na primeira vez)
	 * @param opened    {@code true} depois que o jogador abriu pela primeira vez
	 * @param temporary {@code true} se é um baú temporário do JNPC (ao lado do Baú de Expedição);
	 *                  {@code false} se é um baú de sobra do login
	 */
	public record Entry(GlobalPos pos, UUID owner, boolean opened, boolean temporary) {
		/**
		 * Receita de gravação de uma entrada. "temporary" é opcional: as listas gravadas antes dele
		 * existir continuam abrindo (como baús de sobra).
		 */
		public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				GlobalPos.CODEC.fieldOf("pos").forGetter(Entry::pos),
				UUIDUtil.CODEC.fieldOf("owner").forGetter(Entry::owner),
				Codec.BOOL.optionalFieldOf("opened", false).forGetter(Entry::opened),
				Codec.BOOL.optionalFieldOf("temporary", false).forGetter(Entry::temporary)
		).apply(instance, Entry::new));
	}

	/**
	 * Até quantos blocos (em cada direção) do Baú de Expedição o baú temporário pode aparecer. 2 = bem
	 * ao lado, para o jogador achar; o JNPC também precisa alcançá-lo com o braço de onde está.
	 */
	private static final int TEMPORARY_CHEST_SPREAD = 2;

	/** Receita de gravação da lista inteira. */
	public static final Codec<OverflowChests> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Entry.CODEC.listOf().fieldOf("chests").forGetter(data -> List.copyOf(data.chests.values()))
	).apply(instance, OverflowChests::new));

	/** Tipo do SavedData: nome do arquivo (world/data/i_still_here/overflow_chests.dat), como criar um vazio e a receita. */
	public static final SavedDataType<OverflowChests> TYPE = new SavedDataType<>(
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "overflow_chests"), OverflowChests::new, CODEC);

	/** De quantos em quantos ticks os baús são conferidos (20 ticks = 1 s). */
	private static final int CHECK_INTERVAL_TICKS = 20;

	/** Os baús, pela posição. LinkedHashMap mantém a ordem em que foram criados. */
	private final Map<GlobalPos, Entry> chests = new LinkedHashMap<>();

	/** Lista vazia (mundo novo ou sem baús de sobra). */
	public OverflowChests() {
	}

	/**
	 * Lista lida do arquivo.
	 *
	 * @param loaded as entradas gravadas
	 */
	private OverflowChests(List<Entry> loaded) {
		for (Entry entry : loaded) {
			this.chests.put(entry.pos(), entry);
		}
	}

	/**
	 * A lista do mundo (no armazenamento do servidor, como a JnpcSavedData).
	 *
	 * @param server o servidor
	 * @return a lista
	 */
	public static OverflowChests get(MinecraftServer server) {
		return server.getDataStorage().computeIfAbsent(TYPE);
	}

	// ------------------------------------------------------------------------------------------
	// Criar os baús
	// ------------------------------------------------------------------------------------------

	/**
	 * Guarda pilhas num ou mais baús de sobra perto do jogador. O que não couber em nenhum baú (sem
	 * lugar livre no raio) cai aos pés do jogador.
	 *
	 * @param owner  o jogador (jogador real, já no mundo)
	 * @param stacks as pilhas que não couberam no inventário
	 * @return as posições dos baús criados (vazia se tudo caiu no chão)
	 */
	public static List<BlockPos> place(ServerPlayer owner, List<ItemStack> stacks) {
		ServerLevel level = owner.level();
		OverflowChests data = get(level.getServer());
		List<BlockPos> placed = new ArrayList<>();
		List<BlockPos> free = findFreePositions(owner);
		int next = 0;
		int index = 0;
		while (index < stacks.size()) {
			if (next >= free.size()) {
				// Sem lugar: o resto cai aos pés do jogador, como um item jogado no chão.
				for (; index < stacks.size(); index++) {
					owner.drop(stacks.get(index).copy(), false, false);
				}
				break;
			}
			BlockPos pos = free.get(next++);
			// Baú virado para o jogador. O tipo fica SINGLE (padrão): setBlock não junta baús vizinhos.
			BlockState state = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, owner.getDirection().getOpposite());
			level.setBlock(pos, state, Block.UPDATE_ALL);
			if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
				continue; // não deveria acontecer; tenta o próximo lugar
			}
			for (int slot = 0; slot < chest.getContainerSize() && index < stacks.size(); slot++) {
				chest.setItem(slot, stacks.get(index++).copy());
			}
			GlobalPos globalPos = GlobalPos.of(level.dimension(), pos);
			data.chests.put(globalPos, new Entry(globalPos, owner.getUUID(), false, false));
			data.setDirty();
			placed.add(pos);
			IStillHere.LOGGER.info("Placed overflow chest for {} at {}", owner.getPlainTextName(), pos.toShortString());
		}
		return placed;
	}

	/**
	 * Os baús temporários de um jogador que já existem perto de um ponto (o Baú de Expedição), do mais
	 * perto para o mais longe. Usado pelo depósito para encher primeiro os que já existem.
	 *
	 * @param level  o mundo
	 * @param owner  UUID do jogador
	 * @param center o Baú de Expedição
	 * @return as posições
	 */
	public static List<BlockPos> temporaryChestsNear(ServerLevel level, UUID owner, BlockPos center) {
		int reach = TEMPORARY_CHEST_SPREAD + 1;
		return get(level.getServer()).chests.values().stream()
				.filter(entry -> entry.temporary() && entry.owner().equals(owner) && entry.pos().dimension().equals(level.dimension()))
				.map(entry -> entry.pos().pos())
				.filter(pos -> Math.abs(pos.getX() - center.getX()) <= reach && Math.abs(pos.getY() - center.getY()) <= reach
						&& Math.abs(pos.getZ() - center.getZ()) <= reach)
				.sorted(Comparator.comparingDouble(pos -> pos.distSqr(center)))
				.toList();
	}

	/**
	 * Quantos baús temporários um jogador tem no mundo (todos, em qualquer lugar), para o limite
	 * gather.max_temporary_chests.
	 *
	 * @param server o servidor
	 * @param owner  UUID do jogador
	 * @return a contagem
	 */
	public static int temporaryChestCount(MinecraftServer server, UUID owner) {
		return (int) get(server).chests.values().stream().filter(entry -> entry.temporary() && entry.owner().equals(owner)).count();
	}

	/**
	 * O JNPC coloca um baú temporário vazio ao lado do Baú de Expedição, pelo caminho normal de
	 * colocar um bloco. Quem enche o baú é o depósito (ExpeditionChest.deposit), logo em seguida, no
	 * mesmo tick (senão a conferência de baús vazios, a cada segundo, o apagaria).
	 *
	 * <p>CLAIMS: para cada lugar candidato, confere a proteção do spawn (mayInteract), põe o baú e
	 * dispara o evento EntityPlaceEvent do NeoForge com o JNPC como autor (EventHooks.onBlockPlace),
	 * como o jogo faz quando um jogador coloca um bloco. Se algum mod cancelar, o bloco anterior volta
	 * (BlockSnapshot.restore) e o próximo lugar é tentado.
	 *
	 * <p>O baú não sai do inventário do jogador, mas também nunca vira item: ninguém o quebra e ele some
	 * sem soltar o bloco. Não há como duplicar baús.
	 *
	 * @param jnpc   o JNPC (ao alcance do Baú de Expedição)
	 * @param center o Baú de Expedição
	 * @return onde o baú ficou, ou {@code null} se não houve lugar livre e permitido ao alcance
	 */
	public static @Nullable BlockPos placeTemporary(JnpcPlayer jnpc, BlockPos center) {
		ServerLevel level = jnpc.level();
		AABB body = jnpc.getBoundingBox();
		List<BlockPos> candidates = new ArrayList<>();
		int spread = TEMPORARY_CHEST_SPREAD;
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-spread, -1, -spread), center.offset(spread, 1, spread))) {
			BlockPos below = pos.below();
			// Nunca em cima do Baú de Expedição: um bloco em cima pode impedir um baú de abrir.
			if (!pos.equals(center.above()) && level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
					&& level.getBlockState(pos).isAir()
					&& level.getBlockState(below).isFaceSturdy(level, below, Direction.UP) && !body.intersects(new AABB(pos))
					&& jnpc.isWithinBlockInteractionRange(pos, 0.0)) {
				candidates.add(pos.immutable());
			}
		}
		candidates.sort(Comparator.comparingDouble(pos -> pos.distSqr(center)));
		for (BlockPos pos : candidates) {
			if (!jnpc.mayInteract(level, pos)) {
				continue; // proteção do spawn ou borda do mundo
			}
			// SNAPSHOT: "foto" do bloco antes de mudar, para desfazer se a colocação for recusada.
			BlockSnapshot snapshot = BlockSnapshot.create(level.dimension(), level, pos);
			BlockState state = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, jnpc.getDirection().getOpposite());
			level.setBlock(pos, state, Block.UPDATE_ALL);
			if (EventHooks.onBlockPlace(jnpc, snapshot, Direction.UP)) {
				snapshot.restore();
				IStillHere.LOGGER.info("JNPC of {}: temporary chest refused at {} (a mod cancelled the placement)",
						jnpc.getPlainTextName(), pos.toShortString());
				continue;
			}
			OverflowChests data = get(level.getServer());
			GlobalPos globalPos = GlobalPos.of(level.dimension(), pos);
			data.chests.put(globalPos, new Entry(globalPos, jnpc.getUUID(), false, true));
			data.setDirty();
			jnpc.swing(InteractionHand.MAIN_HAND);
			IStillHere.LOGGER.info("JNPC of {} placed a temporary chest at {}", jnpc.getPlainTextName(), pos.toShortString());
			return pos;
		}
		return null;
	}

	/**
	 * Procura lugares livres para baús em volta do jogador, do mais perto para o mais longe.
	 *
	 * <p>"Livre": o bloco é ar, o de baixo é firme em cima (o baú não flutua) e o lugar não encosta
	 * no corpo do jogador (senão ele ficaria preso dentro do baú).
	 *
	 * @param owner o jogador
	 * @return os lugares, ordenados pela distância
	 */
	private static List<BlockPos> findFreePositions(ServerPlayer owner) {
		ServerLevel level = owner.level();
		int radius = IStillHereConfig.GATHER_OVERFLOW_CHEST_RADIUS.get();
		BlockPos center = owner.blockPosition();
		AABB body = owner.getBoundingBox();
		List<BlockPos> free = new ArrayList<>();
		// betweenClosed devolve sempre o MESMO objeto mudando; immutable() faz uma cópia para guardar.
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -radius, -radius), center.offset(radius, radius, radius))) {
			if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
				continue;
			}
			BlockPos below = pos.below();
			if (level.getBlockState(pos).isAir()
					&& level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
					&& !body.intersects(new AABB(pos))) {
				free.add(pos.immutable());
			}
		}
		free.sort(Comparator.comparingDouble(pos -> pos.distSqr(center)));
		return free;
	}

	/**
	 * Diz se um bloco é um baú de sobra. Usado na escolha do Baú de Expedição: o baú de sobra some
	 * quando fica vazio, então não pode ser o Baú de Expedição.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @return {@code true} se ali há um baú de sobra registrado
	 */
	public static boolean isOverflowChest(ServerLevel level, BlockPos pos) {
		return get(level.getServer()).chests.containsKey(GlobalPos.of(level.dimension(), pos));
	}

	// ------------------------------------------------------------------------------------------
	// Regras de uso (eventos do NeoForge)
	// ------------------------------------------------------------------------------------------

	/**
	 * Evento "jogador clicou com o botão direito num bloco": antes da primeira abertura, só o jogador
	 * abre. Cancelar o evento impede o clique (o baú não abre).
	 *
	 * @param event o evento (jogador, mundo, posição)
	 */
	public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
		if (!(event.getLevel() instanceof ServerLevel level)) {
			return;
		}
		OverflowChests data = get(level.getServer());
		GlobalPos pos = GlobalPos.of(level.dimension(), event.getPos());
		Entry entry = data.chests.get(pos);
		if (entry == null || entry.opened()) {
			return;
		}
		if (event.getEntity() instanceof JnpcPlayer) {
			// O JNPC (mesmo UUID do jogador!) guardando a bolsa num baú temporário: pode abrir, mas isso
			// não conta como "o jogador já abriu".
			return;
		}
		if (!event.getEntity().getUUID().equals(entry.owner())) {
			event.getEntity().sendOverlayMessage(Component.literal("Este baú de sobra é de outro jogador; ele precisa abrir primeiro."));
			event.setCanceled(true);
			event.setCancellationResult(InteractionResult.FAIL);
			return;
		}
		data.chests.put(pos, new Entry(pos, entry.owner(), true, entry.temporary()));
		data.setDirty();
	}

	/**
	 * Evento "jogador vai quebrar um bloco": baú de sobra não se quebra; ele some sozinho quando
	 * fica vazio.
	 *
	 * @param event o evento (jogador, mundo, posição)
	 */
	public static void onBreakBlock(BreakBlockEvent event) {
		if (!(event.getLevel() instanceof ServerLevel level)) {
			return;
		}
		if (get(level.getServer()).chests.containsKey(GlobalPos.of(level.dimension(), event.getPos()))) {
			event.getPlayer().sendOverlayMessage(Component.literal("Este baú de sobra some sozinho quando ficar vazio."));
			event.setCanceled(true);
		}
	}

	/**
	 * Fim de cada tick do servidor; a cada segundo confere os baús de sobra carregados.
	 *
	 * <p>ORDEM: primeiro tira da lista o que já não é baú; depois some com os vazios e fechados.
	 * {@code removeBlock} apaga o bloco SEM soltar o item do baú (diferente de quebrar). Chunk não
	 * carregado: o baú fica como está até alguém chegar perto (não forçamos carregar).
	 *
	 * @param event o evento (dá o servidor)
	 */
	public static void onServerTick(ServerTickEvent.Post event) {
		MinecraftServer server = event.getServer();
		if (server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
			return;
		}
		OverflowChests data = get(server);
		if (data.chests.isEmpty()) {
			return;
		}
		for (Entry entry : List.copyOf(data.chests.values())) {
			ServerLevel level = server.getLevel(entry.pos().dimension());
			BlockPos pos = entry.pos().pos();
			if (level == null) {
				data.forget(entry, "its dimension no longer exists");
				continue;
			}
			if (!level.isLoaded(pos)) {
				continue;
			}
			if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
				data.forget(entry, "the block is no longer a chest");
				continue;
			}
			if (chest.isEmpty() && ChestBlockEntity.getOpenCount(level, pos) == 0) {
				level.removeBlock(pos, false);
				data.forget(entry, "it is empty");
			}
		}
	}

	/**
	 * Tira um baú da lista, com o motivo no log.
	 *
	 * @param entry  o baú
	 * @param reason o motivo (em inglês, como os outros logs)
	 */
	private void forget(Entry entry, String reason) {
		this.chests.remove(entry.pos());
		this.setDirty();
		IStillHere.LOGGER.info("Overflow chest at {} removed from the list: {}", entry.pos().pos().toShortString(), reason);
	}

	/** @return quantos baús de sobra existem (para o log e os testes) */
	public int size() {
		return this.chests.size();
	}
}
