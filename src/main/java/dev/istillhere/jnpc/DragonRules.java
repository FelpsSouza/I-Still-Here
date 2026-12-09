/*
 * DragonRules.java: lê os arquivos de dados dos dragões (data/<namespace>/jnpc_dragons/*.json) e
 * guarda, por estrutura, qual dragão mora lá, com que idade e o que ele deixa quando é derrotado.
 *
 * POR QUE (Fase 5, decisão do usuário de 2026-12-07): as lutas contra dragão longe usavam uma chance
 * fixa de vitória (10%, sem despojos), provisória. Agora são lutas como as outras: a mesma conta de
 * DPS (golpes da arma do JNPC contra a vida e a armadura do dragão; dano do dragão contra a armadura
 * do JNPC, em FarCombat) e, vencendo, os despojos do dragão vão para a bolsa.
 *
 * DE ONDE VÊM OS NÚMEROS (Ice and Fire 2.2-beta.3, lido com javap em 2026-12-07):
 *  - os dragões dos ninhos (roost) nascem com 40 + 12 + (0 a 7) = 52 a 59 dias de idade; os das
 *    cavernas, com 75 + (0 a 49) = 75 a 124 dias (a força e a vida do dragão crescem com a idade). O
 *    arquivo usa a idade do meio (55 e 100 dias), gravada no NBT "AgeTicks" (24000 ticks por dia);
 *  - a cor (NBT "Variant") decide a cor das escamas nos despojos. No mundo ela é sorteada entre as 4
 *    do tipo; o arquivo usa a primeira de cada um (fogo "red", gelo "blue", raio "electric");
 *  - o dragão derrotado vira um corpo que o jogador "colhe" com cliques: min(idade em dias / 5, 25)
 *    colheitas. Cada uma sorteia a loot table do dragão morto (escamas e carne, com a quantidade
 *    crescendo com a idade), menos duas: a do meio dá o coração do dragão, e a última dá o crânio. Por
 *    isso o arquivo traz a loot table com (colheitas - 2) sorteios e o coração como item. O crânio fica
 *    de fora: ele precisa de dados internos do Ice and Fire (estágio e idade no item). O ovo (só
 *    fêmeas adultas) e o sangue (precisa de frascos) também ficam de fora.
 *
 * FORMATO DE UM ARQUIVO (todos os campos menos "structure" e "entity" são opcionais):
 *   {
 *     "structure": "iceandfire:fire_dragon_roost",   estrutura da tag jnpc_dragon_areas
 *     "entity": "iceandfire:fire_dragon",            o dragão
 *     "nbt": "{AgeTicks:1320000,Variant:\"red\"}",   dados postos na cópia (idade e cor)
 *     "loot": [{"table": "iceandfire:entities/dragon/fire_dragon_male", "rolls": 9}],
 *     "items": ["iceandfire:fire_dragon_heart"]
 *   }
 * Um arquivo cujo dragão não existe (mod não instalado) é ignorado em silêncio. Assim o I Still Here
 * traz os arquivos do Ice and Fire sem depender dele, e o host pode somar dragões de outros mods.
 *
 * DATAPACK E RELOAD LISTENER (lembrete): os arquivos ficam na pasta data/ do mod ou de um datapack do
 * servidor; o jogo os lê ao abrir o mundo e a cada /reload, e entrega o resultado a esta classe.
 *
 * CONEXÕES: inscrito em IStillHere; usado por DangerScanner (só para saber quais estruturas têm
 * dragão) e por FarCombat (a luta e os despojos).
 */
package dev.istillhere.jnpc;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Leitor dos arquivos de dragões e as regras já lidas, por estrutura.
 */
public final class DragonRules extends SimpleJsonResourceReloadListener<DragonRules.DragonFile> {

	/** Nome deste leitor no NeoForge (aparece no log se algo der errado). */
	public static final Identifier ID = Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_dragons");

	/** Pasta dos arquivos dentro de data/&lt;namespace&gt;/. */
	private static final String FOLDER = "jnpc_dragons";

	/**
	 * As regras atuais: estrutura → regra. "volatile": o mapa é trocado inteiro na recarga e lido na
	 * thread do servidor.
	 */
	private static volatile Map<Identifier, Rule> rules = Map.of();

	/**
	 * Uma loot table e quantas vezes sorteá-la.
	 *
	 * @param table a loot table
	 * @param rolls quantos sorteios
	 */
	public record LootRolls(Identifier table, int rolls) {
		/** Codec ("rolls" é opcional, padrão 1). */
		public static final Codec<LootRolls> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Identifier.CODEC.fieldOf("table").forGetter(LootRolls::table),
				Codec.INT.optionalFieldOf("rolls", 1).forGetter(LootRolls::rolls)
		).apply(instance, LootRolls::new));
	}

	/**
	 * O conteúdo de um arquivo, como está no JSON.
	 *
	 * @param structure a estrutura onde o dragão mora
	 * @param entity    o tipo de entidade do dragão
	 * @param nbt       dados para a cópia do dragão, em texto SNBT (o mesmo formato do /summon); "" = nada
	 * @param loot      loot tables dos despojos
	 * @param items     itens extras dos despojos (um de cada)
	 */
	public record DragonFile(Identifier structure, Identifier entity, String nbt, List<LootRolls> loot, List<Identifier> items) {
		/** Codec: "receita" para converter o JSON neste objeto. */
		public static final Codec<DragonFile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Identifier.CODEC.fieldOf("structure").forGetter(DragonFile::structure),
				Identifier.CODEC.fieldOf("entity").forGetter(DragonFile::entity),
				Codec.STRING.optionalFieldOf("nbt", "").forGetter(DragonFile::nbt),
				LootRolls.CODEC.listOf().optionalFieldOf("loot", List.of()).forGetter(DragonFile::loot),
				Identifier.CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(DragonFile::items)
		).apply(instance, DragonFile::new));
	}

	/**
	 * Uma regra pronta para uso (o NBT já convertido).
	 *
	 * @param structure a estrutura
	 * @param entity    o dragão
	 * @param nbt       os dados da cópia (vazio = nada)
	 * @param loot      loot tables dos despojos
	 * @param items     itens extras
	 */
	public record Rule(Identifier structure, Identifier entity, CompoundTag nbt, List<LootRolls> loot, List<Identifier> items) {
	}

	/** Cria o leitor, dizendo à classe-base o Codec e a pasta. Chamado a cada recarga. */
	private DragonRules() {
		super(DragonFile.CODEC, FileToIdConverter.json(FOLDER));
	}

	/**
	 * Evento do NeoForge "inscreva os seus leitores de dados": ao abrir o mundo e a cada /reload.
	 *
	 * @param event o evento
	 */
	public static void onAddReloadListeners(AddServerReloadListenersEvent event) {
		event.addListener(ID, new DragonRules());
	}

	/**
	 * Converte os arquivos lidos em regras e troca as antigas. Arquivos de dragões que não existem
	 * (mod não instalado) ficam de fora sem aviso; NBT escrito errado é avisado no log.
	 *
	 * @param files           arquivo → conteúdo
	 * @param resourceManager acesso aos arquivos (não usado aqui)
	 * @param profiler        medidor de desempenho (não usado aqui)
	 */
	@Override
	protected void apply(Map<Identifier, DragonFile> files, ResourceManager resourceManager, ProfilerFiller profiler) {
		Map<Identifier, Rule> loaded = new HashMap<>();
		// Ordem alfabética: com dois arquivos para a mesma estrutura, vale o último, igual em qualquer servidor.
		for (Map.Entry<Identifier, DragonFile> entry : new TreeMap<>(files).entrySet()) {
			DragonFile file = entry.getValue();
			if (!BuiltInRegistries.ENTITY_TYPE.containsKey(file.entity())) {
				continue; // o mod do dragão não está instalado
			}
			CompoundTag nbt = new CompoundTag();
			if (!file.nbt().isBlank()) {
				try {
					nbt = TagParser.parseCompoundFully(file.nbt());
				} catch (CommandSyntaxException e) {
					IStillHere.LOGGER.warn("Invalid nbt in dragon file {}: {}", entry.getKey(), e.getMessage());
					continue;
				}
			}
			loaded.put(file.structure(), new Rule(file.structure(), file.entity(), nbt, List.copyOf(file.loot()), List.copyOf(file.items())));
		}
		rules = Map.copyOf(loaded);
		IStillHere.LOGGER.info("Loaded {} JNPC dragon rule(s) from {} file(s)", loaded.size(), files.size());
	}

	/**
	 * A regra do dragão de uma estrutura.
	 *
	 * @param structure a estrutura
	 * @return a regra, ou {@code null} se a estrutura não tem dragão conhecido (ou o mod não está instalado)
	 */
	public static @Nullable Rule forStructure(Identifier structure) {
		return rules.get(structure);
	}
}
