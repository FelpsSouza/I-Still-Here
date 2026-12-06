/*
 * HuntTargetAliases.java: o arquivo de apelidos da tarefa "caçar" (Fase 3, etapa 7c). Liga uma
 * palavra do livro ("vaca", "porcos", "animais") a um tipo de entidade ("minecraft:cow") ou a uma
 * tag de entidades ("#i_still_here:jnpc_huntable"). Funciona como o TargetAliases do minerar/coletar,
 * só que para animais.
 *
 * ONDE FICA O ARQUIVO: data/<qualquer_namespace>/jnpc_hunt_targets/<qualquer_nome>.json. O do mod é
 * data/i_still_here/jnpc_hunt_targets/default.json; o host acrescenta ou troca apelidos com um
 * datapack (apelido repetido: vale o do arquivo que vem depois na ordem alfabética).
 *
 * FORMATO:
 *   { "aliases": { "vaca": "minecraft:cow", "animais": "#i_still_here:jnpc_huntable" } }
 * Com "#" é uma tag; sem, um tipo de entidade. Os apelidos comparam como no TargetAliases (sem
 * acento, sem diferença de maiúsculas, "_" e "-" contam como espaço).
 *
 * Os valores ficam guardados como TEXTO: se o tipo ou a tag existem é conferido pelo TaskParser na
 * hora de ler o livro (como no minerar/coletar), porque as tags podem ser lidas depois dos apelidos.
 *
 * CONEXÕES: inscrito em IStillHere (evento de recarga, como o TargetAliases); consultado pelo
 * TaskParser.
 */
package dev.istillhere.task;

import dev.istillhere.IStillHere;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Leitor do arquivo de apelidos de animais e o mapa "apelido → alvo" já lido.
 */
public final class HuntTargetAliases extends SimpleJsonResourceReloadListener<TargetAliases.AliasFile> {

	/** Nome deste leitor no NeoForge (aparece no log se algo der errado). */
	public static final Identifier ID = Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_hunt_targets");

	/** Pasta dos arquivos dentro de data/&lt;namespace&gt;/. */
	private static final String FOLDER = "jnpc_hunt_targets";

	/**
	 * O mapa atual: apelido normalizado → alvo como texto ("minecraft:cow" ou "#tag"). "volatile":
	 * trocado na thread de recarga e lido na do servidor (ver TargetAliases).
	 */
	private static volatile Map<String, String> aliases = Map.of();

	/** Cria o leitor; o formato do arquivo é o mesmo do TargetAliases. Chamado a cada recarga. */
	private HuntTargetAliases() {
		super(TargetAliases.AliasFile.CODEC, FileToIdConverter.json(FOLDER));
	}

	/**
	 * Evento do NeoForge "inscreva os seus leitores de dados" (ao abrir o mundo e a cada /reload).
	 *
	 * @param event o evento
	 */
	public static void onAddReloadListeners(AddServerReloadListenersEvent event) {
		event.addListener(ID, new HuntTargetAliases());
	}

	/**
	 * Junta os arquivos lidos num mapa só (chamado pelo jogo depois de ler os arquivos).
	 *
	 * @param files           arquivo (namespace:nome) → conteúdo
	 * @param resourceManager acesso aos arquivos (não usado aqui)
	 * @param profiler        medidor de desempenho do jogo (não usado aqui)
	 */
	@Override
	protected void apply(Map<Identifier, TargetAliases.AliasFile> files, ResourceManager resourceManager, ProfilerFiller profiler) {
		Map<String, String> merged = new HashMap<>();
		// Ordem alfabética dos arquivos: "quem vence" num apelido repetido é sempre o mesmo.
		for (Map.Entry<Identifier, TargetAliases.AliasFile> file : new TreeMap<>(files).entrySet()) {
			for (Map.Entry<String, String> entry : file.getValue().aliases().entrySet()) {
				merged.put(TargetAliases.normalize(entry.getKey()), entry.getValue().trim());
			}
		}
		aliases = Map.copyOf(merged);
		IStillHere.LOGGER.info("Loaded {} JNPC hunt target aliases from {} file(s)", merged.size(), files.size());
	}

	/**
	 * Procura um apelido.
	 *
	 * @param text o texto do livro
	 * @return o alvo como texto ("minecraft:cow" ou "#tag"), ou {@code null} se não existe
	 */
	public static @Nullable String find(String text) {
		return aliases.get(TargetAliases.normalize(text));
	}
}
