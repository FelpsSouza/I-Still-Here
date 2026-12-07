/*
 * PendingReplant.java: um replantio de árvore 2x2 que ficou "reservado" (decisão do usuário no
 * fechamento da Fase 3).
 *
 * Uma árvore 2x2 (carvalho escuro, pinheiro e selva gigantes) só cresce de novo com 4 mudas, uma em
 * cada quadrado. Se o JNPC corta uma e as folhas não dão 4 mudas, ele não planta: guarda as mudas na
 * bolsa (elas não vão para o Baú de Expedição) e anota aqui os 4 lugares e qual muda usar. Quando a
 * bolsa tiver 4 dessa muda (de outras árvores da mesma espécie), a patrulha volta e planta.
 *
 * Fica na ficha do JNPC (JnpcRecord), então sobrevive a um reinício; quando o jogador entra, a ficha é
 * apagada e a reserva some com ela (as mudas vão para o jogador com o resto da bolsa).
 *
 * CONEXÕES: criado pelo TreeReplantBehavior; guardado pelo JnpcBrain e gravado pelo JnpcManager.
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

/**
 * Um replantio 2x2 esperando mudas.
 *
 * @param spots   os 4 lugares dos troncos de baixo (onde as mudas vão), na dimensão da base
 * @param sapling a muda que caiu desta árvore (a mesma espécie)
 */
public record PendingReplant(List<BlockPos> spots, Item sapling) {

	/** Mudas que uma árvore 2x2 precisa (uma em cada quadrado). */
	public static final int SQUARE_SAPLINGS = 4;

	/**
	 * Quantos replantios podem ficar reservados ao mesmo tempo. Cada um prende até 4 mudas na bolsa;
	 * 4 replantios = no máximo 16 mudas paradas. Passando disso, o mais antigo é esquecido.
	 */
	public static final int MAX_PENDING = 4;

	/**
	 * Codec: a "receita" para gravar em NBT. A muda é gravada pelo nome do item ("minecraft:
	 * dark_oak_sapling"). ARMADILHA: se o mod da muda sair do servidor, o nome fica desconhecido e a
	 * leitura falha; por isso a ficha lê a lista com lenientOptionalFieldOf (ver JnpcRecord): numa
	 * falha, as reservas são esquecidas e o resto da ficha abre normalmente.
	 */
	public static final Codec<PendingReplant> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			BlockPos.CODEC.listOf().fieldOf("spots").forGetter(PendingReplant::spots),
			BuiltInRegistries.ITEM.byNameCodec().fieldOf("sapling").forGetter(PendingReplant::sapling)
	).apply(instance, PendingReplant::new));
}
