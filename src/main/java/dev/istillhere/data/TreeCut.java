/*
 * TreeCut.java: a árvore que o JNPC está cortando na patrulha (Fase 5, antes da etapa 4; decisão do
 * usuário: "terminar na volta").
 *
 * O PROBLEMA: se o JNPC sai do mundo no meio de um corte ao vivo (o jogador real se afasta), os troncos
 * de cima ficavam flutuando. Sem a base, a árvore nem é mais reconhecida como "natural" (ver
 * HarvestWork.isTreeBase) e ninguém a terminava.
 *
 * A SOLUÇÃO: ao começar a cortar, o JNPC anota aqui os troncos da árvore. Quando ele volta ao mundo
 * (ou depois de um reinício), a patrulha retoma primeiro esta árvore, cortando os troncos anotados que
 * ainda estão lá. Se ele usava a escada caracol (TrunkSpiral), o canto do tronco e a coluna de entrada
 * também ficam anotados, para subir de novo pelos mesmos degraus.
 *
 * ONDE FICA: num attachment do jogador (ModAttachments.TREE_CUT), gravado no .dat junto com o
 * inventário. A ficha do JNPC (JnpcRecord) já tem os 16 campos que o codec aceita. Quando o jogador entra
 * no servidor, a anotação é apagada (a árvore fica para ele).
 *
 * CONEXÕES: gravado e lido pelo GatherBehavior (modo árvore); retomado pela PatrolBehavior; apagado no
 * login do jogador pelo JnpcManager.
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Uma árvore em corte.
 *
 * @param dimension a dimensão da árvore
 * @param logs      os troncos da árvore quando o corte começou (os que já saíram são ignorados na volta)
 * @param corner    o canto do tronco 2x2 da escada caracol (andar de baixo), ou {@link BlockPos#ZERO} sem escada
 * @param start     a coluna de entrada da escada (0 a 3), ou {@link #NO_SPIRAL}
 */
public record TreeCut(ResourceKey<Level> dimension, List<BlockPos> logs, BlockPos corner, int start) {

	/** Valor de {@link #start} quando a árvore não usa a escada caracol. */
	public static final int NO_SPIRAL = -1;

	/** "Nenhuma árvore em corte" (o valor padrão do attachment). */
	public static final TreeCut NONE = new TreeCut(Level.OVERWORLD, List.of(), BlockPos.ZERO, NO_SPIRAL);

	/**
	 * Codec: a receita para gravar no .dat e ler de volta. "lenient" na lista: se não puder ser lida,
	 * vale a lista vazia (a anotação some, nada quebra).
	 */
	public static final Codec<TreeCut> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(TreeCut::dimension),
			BlockPos.CODEC.listOf().lenientOptionalFieldOf("logs", List.of()).forGetter(TreeCut::logs),
			BlockPos.CODEC.optionalFieldOf("corner", BlockPos.ZERO).forGetter(TreeCut::corner),
			Codec.INT.optionalFieldOf("start", NO_SPIRAL).forGetter(TreeCut::start)
	).apply(instance, TreeCut::new));

	/** @return {@code true} se não há árvore anotada */
	public boolean isEmpty() {
		return this.logs.isEmpty();
	}

	/**
	 * Cópia com a escada caracol anotada.
	 *
	 * @param spiralCorner o canto do tronco 2x2
	 * @param spiralStart  a coluna de entrada
	 * @return a anotação nova
	 */
	public TreeCut withSpiral(BlockPos spiralCorner, int spiralStart) {
		return new TreeCut(this.dimension, this.logs, spiralCorner.immutable(), spiralStart);
	}
}
