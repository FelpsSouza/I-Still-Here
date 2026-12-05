/*
 * ARQUIVO: OverflowChests.java
 * PAPEL NO MOD: o "baú de sobra". Quando o dono loga e a bolsa de expedição não cabe no inventário
 * dele, o resto vai para um baú criado perto dele (decidido na Fase 3).
 *
 * REGRAS (decididas na Fase 3):
 *  - O baú aparece no bloco livre mais próximo do dono, num raio de "overflowChestRadius" (config,
 *    padrão 5). "Livre" = ar, com um bloco firme embaixo e fora do corpo do dono.
 *  - Sem lugar livre no raio, a sobra cai aos pés do dono (decisão do Claude, anotada no
 *    PROXIMOS_PASSOS.md para confirmação).
 *  - Só o dono abre na primeira vez; depois disso, qualquer um.
 *  - Ninguém quebra o baú (senão ele viraria um baú de graça). Ele some sozinho, SEM soltar o
 *    bloco, quando fica vazio e fechado. Com itens dentro, ele continua lá: nenhum item se perde.
 *
 * COMO O MOD SABE QUAIS BAÚS SÃO "DE SOBRA": uma lista salva no mundo (SavedData, arquivo
 * world/data/i_still_here_overflow_chests.dat) com posição, dono e "já foi aberto". A cada segundo
 * o mod olha os baús da lista que estão carregados: vazio e sem ninguém olhando → some.
 * Se o bloco já não for um baú (explosão, outro mod), ele sai da lista.
 *
 * POR QUE UM BAÚ COMUM DO JOGO: é um bloco "utilitário" do próprio mod, não um alvo de tarefa, então
 * a regra "nada de ID fixo" (que vale para o que o JNPC coleta) não se aplica. Um bloco próprio, com
 * visual próprio, pode vir na Fase 7. TODO(fase7)
 *
 * SAVED DATA: dados do mundo (não de um jogador) que o jogo grava junto com o mundo. CODEC: a
 * "receita" para gravar e ler em NBT (ver ExpeditionBag).
 *
 * CONEXÕES: BagDelivery chama place(); IStillHere registra os eventos (usar bloco, quebrar bloco,
 * tick do servidor) que chamam onUseBlock, onBreakBlock e tick.
 */
package dev.istillhere.bag;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * A lista de baús de sobra do mundo e as regras deles.
 */
public class OverflowChests extends SavedData {

	/**
	 * Um baú de sobra.
	 *
	 * @param pos    dimensão e posição do baú
	 * @param owner  UUID do dono (o único que abre na primeira vez)
	 * @param opened {@code true} depois que o dono abriu pela primeira vez
	 */
	public record Entry(GlobalPos pos, UUID owner, boolean opened) {
		/** Receita de gravação de uma entrada. */
		public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				GlobalPos.CODEC.fieldOf("pos").forGetter(Entry::pos),
				UUIDUtil.CODEC.fieldOf("owner").forGetter(Entry::owner),
				Codec.BOOL.optionalFieldOf("opened", false).forGetter(Entry::opened)
		).apply(instance, Entry::new));
	}

	/** Receita de gravação da lista inteira. */
	public static final Codec<OverflowChests> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Entry.CODEC.listOf().fieldOf("chests").forGetter(data -> List.copyOf(data.chests.values()))
	).apply(instance, OverflowChests::new));

	/**
	 * Tipo do SavedData: nome do arquivo, como criar um vazio e a receita. O último argumento
	 * (DataFixTypes) é nulo porque o mod não converte versões antigas (ver JnpcSavedData).
	 */
	public static final SavedDataType<OverflowChests> TYPE =
			new SavedDataType<>(IStillHere.MOD_ID + "_overflow_chests", OverflowChests::new, CODEC, null);

	/** De quantos em quantos ticks os baús são conferidos. 20 ticks = 1 s. */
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
	 * @param server o servidor
	 * @return a lista do mundo (guardada junto com o mundo normal, como a JnpcSavedData)
	 */
	public static OverflowChests get(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	// ------------------------------------------------------------------------------------------
	// Criar os baús
	// ------------------------------------------------------------------------------------------

	/**
	 * Guarda pilhas num ou mais baús de sobra perto do dono. O que não couber em nenhum baú (sem
	 * lugar livre no raio) cai aos pés do dono.
	 *
	 * @param owner  o dono (jogador real, já no mundo)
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
				// Sem lugar: o resto cai aos pés do dono, como um item jogado no chão.
				for (; index < stacks.size(); index++) {
					owner.drop(stacks.get(index).copy(), false, false);
				}
				break;
			}
			BlockPos pos = free.get(next++);
			// Baú virado para o dono. TYPE fica SINGLE (padrão): setBlock não junta baús vizinhos.
			BlockState state = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, owner.getDirection().getOpposite());
			level.setBlock(pos, state, Block.UPDATE_ALL);
			if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
				continue; // não deveria acontecer; tenta o próximo lugar
			}
			for (int slot = 0; slot < chest.getContainerSize() && index < stacks.size(); slot++) {
				chest.setItem(slot, stacks.get(index++).copy());
			}
			data.chests.put(GlobalPos.of(level.dimension(), pos), new Entry(GlobalPos.of(level.dimension(), pos), owner.getUUID(), false));
			data.setDirty();
			placed.add(pos);
			IStillHere.LOGGER.info("Placed overflow chest for {} at {}", owner.getPlainTextName(), pos.toShortString());
		}
		return placed;
	}

	/**
	 * Procura lugares livres para baús em volta do dono, do mais perto para o mais longe.
	 *
	 * <p>"Livre": o bloco é ar, o de baixo é firme em cima (o baú não flutua) e o lugar não encosta
	 * no corpo do dono (senão ele ficaria preso dentro do baú).
	 *
	 * @param owner o dono
	 * @return os lugares, ordenados pela distância
	 */
	private static List<BlockPos> findFreePositions(ServerPlayer owner) {
		ServerLevel level = owner.level();
		int radius = IStillHereConfig.get().overflowChestRadius;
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

	// ------------------------------------------------------------------------------------------
	// Regras de uso (eventos da Fabric)
	// ------------------------------------------------------------------------------------------

	/**
	 * Evento "jogador usou um bloco" (UseBlockCallback): antes da primeira abertura, só o dono abre.
	 *
	 * <p>Devolver PASS deixa o jogo seguir (o baú abre); FAIL cancela o clique.
	 *
	 * @param player o jogador que clicou
	 * @param level  o mundo
	 * @param hand   a mão usada
	 * @param hit    onde clicou
	 * @return PASS para seguir normal, FAIL para impedir
	 */
	public static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		if (!(level instanceof ServerLevel serverLevel)) {
			return InteractionResult.PASS;
		}
		OverflowChests data = get(serverLevel.getServer());
		GlobalPos pos = GlobalPos.of(level.dimension(), hit.getBlockPos());
		Entry entry = data.chests.get(pos);
		if (entry == null || entry.opened()) {
			return InteractionResult.PASS;
		}
		if (!player.getUUID().equals(entry.owner())) {
			player.displayClientMessage(Component.literal("Este baú de sobra é de outro jogador; ele precisa abrir primeiro."), true);
			return InteractionResult.FAIL;
		}
		data.chests.put(pos, new Entry(pos, entry.owner(), true));
		data.setDirty();
		return InteractionResult.PASS;
	}

	/**
	 * Evento "jogador vai quebrar um bloco" (PlayerBlockBreakEvents.BEFORE): baú de sobra não se
	 * quebra; ele some sozinho quando fica vazio.
	 *
	 * @param level       o mundo
	 * @param player      quem está quebrando
	 * @param pos         o bloco
	 * @param state       o estado do bloco
	 * @param blockEntity a entidade de bloco (o conteúdo do baú), se houver
	 * @return {@code true} para deixar quebrar, {@code false} para impedir
	 */
	public static boolean onBreakBlock(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity blockEntity) {
		if (!(level instanceof ServerLevel serverLevel)) {
			return true;
		}
		if (!get(serverLevel.getServer()).chests.containsKey(GlobalPos.of(level.dimension(), pos))) {
			return true;
		}
		player.displayClientMessage(Component.literal("Este baú de sobra some sozinho quando ficar vazio."), true);
		return false;
	}

	/**
	 * Roda no fim de cada tick do servidor; a cada segundo confere os baús de sobra carregados.
	 *
	 * <p>ORDEM: primeiro tira da lista o que já não é baú; depois some com os vazios e fechados.
	 * removeBlock apaga o bloco SEM soltar o item do baú (diferente de quebrar).
	 * Chunk não carregado: o baú fica como está até alguém chegar perto (não forçamos carregar).
	 *
	 * @param server o servidor
	 */
	public static void tick(MinecraftServer server) {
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
