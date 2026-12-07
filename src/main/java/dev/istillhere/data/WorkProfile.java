/*
 * WorkProfile.java: o que a tarefa do JNPC pode render longe, guardado na ficha (Fase 4, etapa 6).
 *
 * DECISÃO DO USUÁRIO (2026-12-06): longe, minerar/coletar é por VALOR ESPERADO. Nenhum bloco é quebrado
 * no mundo: quando o JNPC sai do mundo para virar "só dados", o mod olha a área da tarefa uma vez
 * (WorkScanner) e anota aqui QUAIS blocos-alvo existem ali e QUANTOS. Longe, cada bloco "minerado" sai
 * desta lista e vira drops pela loot table do próprio bloco (FarWork). Os blocos reais continuam no
 * mundo; por isso o tempo por bloco longe é maior (freio anti-farm, far.work_time_multiplier).
 *
 * CAÇA (etapa 6b, mesma decisão): na caça longe (linha "caçar" e patrulha ativa) também é valor
 * esperado. O WorkScanner anota os animais que as regras do HuntRules deixam caçar; longe, cada caça tira
 * um animal da lista e sorteia a loot table dele (FarWork). Nenhum animal real morre; o freio anti-farm
 * é o intervalo da caça longe (patrol.hunt_interval x far.hunt_interval_multiplier).
 *
 * EXPEDIÇÃO (Fase 5, pedido do usuário em 2026-12-07): a anotação vem do lugar desbloqueado
 * (ExpeditionPlace: blocos, animais e baús da estrutura) e leva mais três dados: os baús da estrutura
 * (loot tables), a DIFICULDADE do lugar (multiplica as lutas longe, FarCombat) e a RECOMPENSA (divide o
 * tempo por bloco e o intervalo da caça, e multiplica os sorteios dos baús, FarWork).
 *
 * Este arquivo só guarda e grava os números (record + codec). A busca fica em jnpc/WorkScanner.java e o
 * uso em jnpc/FarWork.java. A ficha (JnpcRecord) leva um WorkProfile no campo "work".
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.resources.Identifier;

/**
 * Anotação do rendimento possível da tarefa longe.
 *
 * @param line    a linha do livro (a partir de 0) a que a anotação se refere; -1 = nada anotado. Se o
 *                livro mudou e a linha não é mais do mesmo tipo, a anotação não vale
 * @param blocks  os blocos-alvo achados na área (minerar/coletar), um item por tipo de bloco, do mais
 *                comum para o menos
 * @param animals    os animais que podem ser caçados (caçar, patrulha ativa), um item por tipo
 * @param chests     baús de estrutura (só na expedição): loot tables e quantos baús
 * @param difficulty dificuldade do lugar (só na expedição; 1 = normal): multiplica as lutas longe
 * @param reward     fator de recompensa (só na expedição; 1 = normal): mais perigo, mais recompensa
 */
public record WorkProfile(int line, List<BlockCount> blocks, List<AnimalCount> animals, List<LootCount> chests, float difficulty,
		float reward) {

	/** Nada anotado (JNPC no mundo, tarefa que não rende longe, fichas antigas). */
	public static final WorkProfile NONE = new WorkProfile(-1, List.of(), List.of());

	/**
	 * Anotação de uma tarefa comum (minerar, coletar, caçar, patrulhar): sem baús, dificuldade e
	 * recompensa normais (1).
	 *
	 * @param line    a linha do livro
	 * @param blocks  os blocos-alvo
	 * @param animals os animais
	 */
	public WorkProfile(int line, List<BlockCount> blocks, List<AnimalCount> animals) {
		this(line, blocks, animals, List.of(), 1.0F, 1.0F);
	}

	/**
	 * Uma loot table de baú achada numa estrutura e quantos baús ainda fechados a usavam.
	 *
	 * <p>LOOT TABLE: a "tabela de sorteio" do jogo que diz o que um baú de estrutura (ou um bloco, ou um
	 * monstro) entrega. Mods de estrutura trazem as suas; por isso a expedição guarda só o ID.
	 *
	 * @param table o ID da loot table (ex.: minecraft:chests/simple_dungeon)
	 * @param count quantos baús fechados a usavam
	 */
	public record LootCount(Identifier table, int count) {

		/** Codec de um item. */
		public static final Codec<LootCount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Identifier.CODEC.fieldOf("table").forGetter(LootCount::table),
				Codec.INT.fieldOf("count").forGetter(LootCount::count)
		).apply(instance, LootCount::new));
	}

	/**
	 * Um tipo de bloco-alvo e quantos existem na área.
	 *
	 * @param block o ID do bloco (ex.: minecraft:coal_ore); ID e não o bloco em si, para que um bloco de
	 *              um mod removido não quebre a leitura da ficha (ele só é ignorado)
	 * @param count quantos foram achados
	 */
	public record BlockCount(Identifier block, int count) {

		/** Codec de um item: os nomes ("block", "count") são os que aparecem no arquivo. */
		public static final Codec<BlockCount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Identifier.CODEC.fieldOf("block").forGetter(BlockCount::block),
				Codec.INT.fieldOf("count").forGetter(BlockCount::count)
		).apply(instance, BlockCount::new));
	}

	/**
	 * Um tipo de animal e quantos podem ser caçados (já descontada a população mínima).
	 *
	 * @param animal o ID do tipo de entidade (ex.: minecraft:cow)
	 * @param count  quantos podem ser caçados
	 */
	public record AnimalCount(Identifier animal, int count) {

		/** Codec de um item. */
		public static final Codec<AnimalCount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Identifier.CODEC.fieldOf("animal").forGetter(AnimalCount::animal),
				Codec.INT.fieldOf("count").forGetter(AnimalCount::count)
		).apply(instance, AnimalCount::new));
	}

	/**
	 * Codec da anotação. "lenient" na lista: se um item não puder ser lido, a lista vale vazia em vez de
	 * a ficha inteira falhar.
	 */
	public static final Codec<WorkProfile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.optionalFieldOf("line", -1).forGetter(WorkProfile::line),
			BlockCount.CODEC.listOf().lenientOptionalFieldOf("blocks", List.of()).forGetter(WorkProfile::blocks),
			AnimalCount.CODEC.listOf().lenientOptionalFieldOf("animals", List.of()).forGetter(WorkProfile::animals),
			// Campos novos da expedição: fichas antigas não os têm (sem baús, dificuldade e recompensa 1).
			LootCount.CODEC.listOf().lenientOptionalFieldOf("chests", List.of()).forGetter(WorkProfile::chests),
			Codec.FLOAT.optionalFieldOf("difficulty", 1.0F).forGetter(WorkProfile::difficulty),
			Codec.FLOAT.optionalFieldOf("reward", 1.0F).forGetter(WorkProfile::reward)
	).apply(instance, WorkProfile::new));

	/** @return quantos blocos-alvo foram achados ao todo */
	public int totalBlocks() {
		return this.blocks.stream().mapToInt(BlockCount::count).sum();
	}

	/** @return quantos animais podem ser caçados ao todo */
	public int totalAnimals() {
		return this.animals.stream().mapToInt(AnimalCount::count).sum();
	}

	/**
	 * Resumo de uma linha para o log do servidor (em inglês, como o resto do log), ex.:
	 * {@code line 0: 42 block(s) (minecraft:coal_ore x30, minecraft:deepslate_coal_ore x12), 0 animal(s)}.
	 *
	 * @return o resumo
	 */
	public String summary() {
		if (this.line < 0) {
			return "nothing to do far";
		}
		StringBuilder text = new StringBuilder("line ").append(this.line).append(": ").append(this.totalBlocks()).append(" block(s)");
		if (!this.blocks.isEmpty()) {
			text.append(" (");
			for (int i = 0; i < this.blocks.size(); i++) {
				if (i > 0) {
					text.append(", ");
				}
				text.append(this.blocks.get(i).block()).append(" x").append(this.blocks.get(i).count());
			}
			text.append(')');
		}
		text.append(", ").append(this.totalAnimals()).append(" animal(s)");
		if (!this.animals.isEmpty()) {
			text.append(" (");
			for (int i = 0; i < this.animals.size(); i++) {
				if (i > 0) {
					text.append(", ");
				}
				text.append(this.animals.get(i).animal()).append(" x").append(this.animals.get(i).count());
			}
			text.append(')');
		}
		if (!this.chests.isEmpty()) {
			text.append(", chests ").append(this.chests);
		}
		if (this.difficulty != 1.0F || this.reward != 1.0F) {
			text.append(String.format(java.util.Locale.ROOT, ", difficulty x%.2f, reward x%.2f", this.difficulty, this.reward));
		}
		return text.toString();
	}
}
