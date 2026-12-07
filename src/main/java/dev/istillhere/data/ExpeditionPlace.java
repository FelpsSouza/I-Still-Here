/*
 * ExpeditionPlace.java: um lugar que o jogador real já pisou e que pode ser destino de uma expedição.
 *
 * PEDIDO DO USUÁRIO (2026-12-07): a tarefa "expedição <bioma|estrutura|desconhecida>" só vale para
 * biomas e estruturas que o jogador real já desbloqueou, pisando neles. Quando ele pisa num bioma ou
 * numa estrutura nova, o ExpeditionPlaces grava aqui o lugar EXATO e uma "foto" dele, tirada naquele
 * momento (os chunks estão carregados porque o jogador está lá):
 *  - o perigo (DangerScanner, as mesmas regras de spawn do jogo);
 *  - os blocos de interesse (tag i_still_here:jnpc_expedition_blocks: troncos e minérios por padrão);
 *  - os animais caçáveis;
 *  - nas estruturas, os baús ainda fechados e as loot tables deles.
 * A expedição usa essa foto para calcular o rendimento por valor esperado (FarWork), sem carregar o
 * lugar de novo.
 *
 * Gravado no .dat do jogador (attachment EXPEDITION_PLACES, em ModAttachments). Este arquivo só guarda
 * os números (record + codec).
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;

/**
 * Um lugar desbloqueado para expedições.
 *
 * @param kind        {@link #BIOME} ou {@link #STRUCTURE}
 * @param id          o ID do bioma ou da estrutura (ex.: minecraft:plains, minecraft:desert_pyramid)
 * @param pos         onde o jogador pisou (posição e dimensão): o destino da expedição
 * @param unlockedAt  relógio do mundo (ticks do Overworld) do desbloqueio
 * @param danger      o perigo calculado em volta do lugar no desbloqueio
 * @param blocks      os blocos de interesse achados em volta
 * @param animals     os animais caçáveis achados em volta
 * @param chests      os baús fechados da estrutura (vazio nos biomas)
 * @param lootReadyAt relógio do mundo a partir do qual os baús rendem de novo (expedition.loot_cooldown_hours)
 */
public record ExpeditionPlace(String kind, Identifier id, GlobalPos pos, long unlockedAt, DangerProfile danger,
		List<WorkProfile.BlockCount> blocks, List<WorkProfile.AnimalCount> animals, List<WorkProfile.LootCount> chests, long lootReadyAt) {

	/** Tipo "bioma". */
	public static final String BIOME = "biome";

	/** Tipo "estrutura" (dungeon, vila, templo, ninho de dragão...). */
	public static final String STRUCTURE = "structure";

	/** Codec: como o lugar é gravado no .dat. Listas "lenient": um item ilegível não apaga o lugar. */
	public static final Codec<ExpeditionPlace> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.STRING.fieldOf("kind").forGetter(ExpeditionPlace::kind),
			Identifier.CODEC.fieldOf("id").forGetter(ExpeditionPlace::id),
			GlobalPos.CODEC.fieldOf("pos").forGetter(ExpeditionPlace::pos),
			Codec.LONG.optionalFieldOf("unlocked_at", 0L).forGetter(ExpeditionPlace::unlockedAt),
			DangerProfile.CODEC.optionalFieldOf("danger", DangerProfile.UNKNOWN).forGetter(ExpeditionPlace::danger),
			WorkProfile.BlockCount.CODEC.listOf().lenientOptionalFieldOf("blocks", List.of()).forGetter(ExpeditionPlace::blocks),
			WorkProfile.AnimalCount.CODEC.listOf().lenientOptionalFieldOf("animals", List.of()).forGetter(ExpeditionPlace::animals),
			WorkProfile.LootCount.CODEC.listOf().lenientOptionalFieldOf("chests", List.of()).forGetter(ExpeditionPlace::chests),
			Codec.LONG.optionalFieldOf("loot_ready_at", 0L).forGetter(ExpeditionPlace::lootReadyAt)
	).apply(instance, ExpeditionPlace::new));

	/**
	 * O mesmo lugar com outra hora de liberação dos baús (depois de uma expedição que os sorteou).
	 *
	 * @param readyAt relógio do mundo
	 * @return a cópia
	 */
	public ExpeditionPlace withLootReadyAt(long readyAt) {
		return new ExpeditionPlace(this.kind, this.id, this.pos, this.unlockedAt, this.danger, this.blocks, this.animals, this.chests, readyAt);
	}

	/** @return {@code true} se o lugar é uma estrutura */
	public boolean isStructure() {
		return STRUCTURE.equals(this.kind);
	}
}
