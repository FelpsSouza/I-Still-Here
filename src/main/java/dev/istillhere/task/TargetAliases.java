/*
 * TargetAliases.java: lê o "arquivo de apelidos" das tarefas minerar e coletar. Ele liga uma palavra
 * que o jogador escreve no livro ("carvão", "madeira", "oak") a uma TAG de blocos ("#c:ores/coal",
 * "#minecraft:logs").
 *
 * TAG: uma lista de blocos com nome próprio, definida em arquivos de dados. Ex.: a tag "c:ores/coal"
 * reúne o minério de carvão e o de ardósia, e mods que acrescentam outro minério de carvão entram
 * nela sozinhos (o prefixo "c:" é a convenção comum entre loaders para tags compartilhadas). Por
 * isso o mod nunca cita um bloco pelo nome.
 *
 * ONDE FICA O ARQUIVO: dentro de um datapack (ou do próprio mod), em
 *   data/<qualquer_namespace>/jnpc_targets/<qualquer_nome>.json
 * O do mod é data/i_still_here/jnpc_targets/default.json. O host do servidor acrescenta ou troca
 * apelidos com um datapack próprio, sem mexer no mod: um apelido repetido vale o do arquivo que vem
 * depois na ordem alfabética do nome completo (namespace:nome).
 *
 * FORMATO:
 *   { "aliases": { "carvão": "#c:ores/coal", "madeira": "#minecraft:logs" } }
 * O "#" na frente da tag é opcional. Apelidos comparam sem acento, sem diferença entre maiúsculas e
 * minúsculas, e "_" ou "-" contam como espaço ("carvalho escuro" = "carvalho_escuro").
 *
 * RECARGA (reload listener): o jogo lê os arquivos de dados ao abrir o mundo e de novo no comando
 * /reload. O NeoForge avisa os mods com o evento AddServerReloadListenersEvent, onde cada mod
 * inscreve o seu "leitor" (onAddReloadListeners, abaixo). A classe-base
 * SimpleJsonResourceReloadListener do jogo já lê todos os JSON da pasta e os converte com o Codec;
 * nós só juntamos o resultado num mapa (apply).
 *
 * CONEXÕES: inscrito em IStillHere; consultado pelo TaskParser ao ler o livro.
 */
package dev.istillhere.task;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Leitor do arquivo de apelidos e o mapa "apelido → tag" já lido.
 */
public final class TargetAliases extends SimpleJsonResourceReloadListener<TargetAliases.AliasFile> {

	/** Nome deste leitor no NeoForge (aparece no log se algo der errado). */
	public static final Identifier ID = Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_targets");

	/** Pasta dos arquivos dentro de data/&lt;namespace&gt;/. Mudar aqui muda onde o host põe os apelidos. */
	private static final String FOLDER = "jnpc_targets";

	/**
	 * O mapa atual: apelido já normalizado (ver {@link #normalize}) → tag de blocos.
	 * "volatile": o mapa é trocado inteiro na thread de recarga e lido na thread do servidor;
	 * volatile garante que a troca fica visível para a outra thread na hora.
	 */
	private static volatile Map<String, TagKey<Block>> aliases = Map.of();

	/**
	 * O conteúdo de um arquivo de apelidos.
	 *
	 * @param aliases apelido (como escrito no arquivo) → tag (com ou sem "#")
	 */
	public record AliasFile(Map<String, String> aliases) {
		/** Codec: "receita" para converter o JSON neste objeto. */
		public static final Codec<AliasFile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("aliases").forGetter(AliasFile::aliases)
		).apply(instance, AliasFile::new));
	}

	/** Cria o leitor, dizendo à classe-base o Codec e a pasta. Chamado a cada recarga. */
	private TargetAliases() {
		super(AliasFile.CODEC, FileToIdConverter.json(FOLDER));
	}

	/**
	 * Evento do NeoForge "inscreva os seus leitores de dados": chamado ao abrir o mundo e a cada
	 * /reload, antes de ler os arquivos.
	 *
	 * @param event o evento
	 */
	public static void onAddReloadListeners(AddServerReloadListenersEvent event) {
		event.addListener(ID, new TargetAliases());
	}

	/**
	 * Junta os arquivos lidos num mapa só e o põe no lugar do antigo. Chamado pelo jogo depois de
	 * ler os arquivos (ao abrir o mundo e no /reload).
	 *
	 * @param files           arquivo (namespace:nome) → conteúdo
	 * @param resourceManager acesso aos arquivos (não usado aqui)
	 * @param profiler        medidor de desempenho do jogo (não usado aqui)
	 */
	@Override
	protected void apply(Map<Identifier, AliasFile> files, ResourceManager resourceManager, ProfilerFiller profiler) {
		Map<String, TagKey<Block>> merged = new HashMap<>();
		// TreeMap: percorre os arquivos em ordem alfabética, para que "quem vence" num apelido
		// repetido seja sempre o mesmo, em qualquer servidor.
		for (Map.Entry<Identifier, AliasFile> file : new TreeMap<>(files).entrySet()) {
			for (Map.Entry<String, String> entry : file.getValue().aliases().entrySet()) {
				TagKey<Block> tag = parseTag(entry.getValue());
				if (tag == null) {
					IStillHere.LOGGER.warn("Ignoring alias \"{}\" in {}: \"{}\" is not a valid tag id",
							entry.getKey(), file.getKey(), entry.getValue());
					continue;
				}
				merged.put(normalize(entry.getKey()), tag);
			}
		}
		aliases = Map.copyOf(merged);
		IStillHere.LOGGER.info("Loaded {} JNPC target aliases from {} file(s)", merged.size(), files.size());
	}

	/**
	 * Procura um apelido.
	 *
	 * @param text o texto do livro (qualquer acento ou maiúscula)
	 * @return a tag, ou {@code null} se o apelido não existe
	 */
	public static @Nullable TagKey<Block> find(String text) {
		return aliases.get(normalize(text));
	}

	/**
	 * Converte "#c:ores/coal" ou "c:ores/coal" numa tag de blocos.
	 *
	 * <p>Só confere o FORMATO do nome. Se a tag existe de fato no servidor é conferido por quem usa
	 * (TaskParser), porque as tags podem ser lidas depois dos apelidos.
	 *
	 * @param text o nome da tag, com ou sem "#"
	 * @return a tag, ou {@code null} se o nome é inválido (ex.: letras maiúsculas, espaços)
	 */
	public static @Nullable TagKey<Block> parseTag(String text) {
		String id = text.startsWith("#") ? text.substring(1) : text;
		Identifier identifier = Identifier.tryParse(id);
		return identifier == null ? null : TagKey.create(Registries.BLOCK, identifier);
	}

	/**
	 * Deixa o apelido num formato único para comparar: minúsculas, sem acento, "_" e "-" viram espaço
	 * e espaços repetidos viram um só. Ex.: "Carvão" → "carvao"; "Carvalho_Escuro" → "carvalho escuro".
	 *
	 * @param text o texto original
	 * @return o texto normalizado
	 */
	public static String normalize(String text) {
		// Normalizer NFD separa a letra do acento ("ã" vira "a" + "~"); o replaceAll apaga os acentos
		// (a categoria \p{M} do Unicode são as "marcas" que se combinam com a letra anterior).
		String noAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		return noAccents.toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ').trim().replaceAll("\\s+", " ");
	}
}
