/*
 * JnpcMessages.java: as FALAS do JNPC no chat (saída por fome, saída com a bolsa cheia, desistência do
 * "seguir"), lidas de arquivos de dados, para o host e outros mods mudarem ou acrescentarem frases sem
 * mexer no código (decisão do usuário no fechamento da Fase 3).
 *
 * ONDE FICAM AS FRASES: dentro de um datapack (ou do próprio mod), em
 *   data/<qualquer_namespace>/jnpc_messages/<qualquer_nome>.json
 * O do mod é data/i_still_here/jnpc_messages/default.json. Todos os arquivos de todos os datapacks e
 * mods são lidos e as frases de cada motivo são SOMADAS. Para trocar as frases do mod em vez de somar:
 *  - um datapack com um arquivo de MESMO caminho (data/i_still_here/jnpc_messages/default.json)
 *    substitui o do mod inteiro (é a regra normal do jogo para arquivos de mesmo nome); ou
 *  - "replace": true num arquivo apaga as frases que vieram ANTES dele (ordem alfabética do nome
 *    completo namespace:nome) nos motivos que ele traz.
 *
 * FORMATO:
 *   { "replace": false,
 *     "messages": { "starvation": ["frase 1", "frase 2"], "full_bag_leave": ["..."] } }
 * {nick} numa frase vira o nome do jogador. Motivo sem nenhuma frase = o JNPC fica calado.
 *
 * MOTIVOS (constantes abaixo): starvation, full_bag_leave, inactivity, follow_going_home, follow_cannot_go.
 * Um motivo desconhecido no arquivo é guardado assim mesmo (não faz mal) e avisado no log.
 *
 * RECARGA: como os apelidos (TargetAliases), um "reload listener" lê os arquivos ao abrir o mundo e de
 * novo no comando /reload.
 *
 * CONEXÕES: inscrito em IStillHere; usado pelo JnpcManager (saídas) e pelo FollowBehavior (desistência).
 */
package dev.istillhere.jnpc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Leitor dos arquivos de falas e as frases já lidas, por motivo.
 */
public final class JnpcMessages extends SimpleJsonResourceReloadListener<JnpcMessages.MessageFile> {

	/** Motivo: o JNPC sai do servidor por falta de comida. */
	public static final String STARVATION = "starvation";
	/** Motivo: o JNPC sai do servidor com a bolsa cheia e sem onde guardar. */
	public static final String FULL_BAG_LEAVE = "full_bag_leave";
	/** Motivo: o JNPC vai embora de vez depois de balance.inactivity_hours (Fase 5, etapa 5). */
	public static final String INACTIVITY = "inactivity";
	/** Motivo: o JNPC desiste de seguir o alvo e volta para casa (/tp, logout, longe demais...). */
	public static final String FOLLOW_GOING_HOME = "follow_going_home";
	/** Motivo: o alvo foi para uma dimensão proibida (End, dimensões de mods). */
	public static final String FOLLOW_CANNOT_GO = "follow_cannot_go";

	/** Os motivos que o código usa (para avisar no log de um motivo escrito errado no arquivo). */
	private static final Set<String> KNOWN_KEYS = Set.of(STARVATION, FULL_BAG_LEAVE, INACTIVITY, FOLLOW_GOING_HOME, FOLLOW_CANNOT_GO);

	/** Marca, numa frase, onde entra o nome do jogador. */
	public static final String NICK_PLACEHOLDER = "{nick}";

	/** Nome deste leitor no NeoForge (aparece no log se algo der errado). */
	public static final Identifier ID = Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_messages");

	/** Pasta dos arquivos dentro de data/&lt;namespace&gt;/. */
	private static final String FOLDER = "jnpc_messages";

	/**
	 * As frases atuais: motivo → lista. "volatile" porque o mapa é trocado inteiro na thread de recarga
	 * e lido na thread do servidor (a troca fica visível na hora).
	 */
	private static volatile Map<String, List<String>> messages = Map.of();

	/**
	 * O conteúdo de um arquivo de falas.
	 *
	 * @param replace  {@code true} = apaga as frases lidas antes deste arquivo nos motivos que ele traz
	 * @param messages motivo → frases
	 */
	public record MessageFile(boolean replace, Map<String, List<String>> messages) {
		/** Codec: "receita" para converter o JSON neste objeto ("replace" é opcional, padrão false). */
		public static final Codec<MessageFile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.BOOL.optionalFieldOf("replace", false).forGetter(MessageFile::replace),
				Codec.unboundedMap(Codec.STRING, Codec.STRING.listOf()).fieldOf("messages").forGetter(MessageFile::messages)
		).apply(instance, MessageFile::new));
	}

	/** Cria o leitor, dizendo à classe-base o Codec e a pasta. Chamado a cada recarga. */
	private JnpcMessages() {
		super(MessageFile.CODEC, FileToIdConverter.json(FOLDER));
	}

	/**
	 * Evento do NeoForge "inscreva os seus leitores de dados": ao abrir o mundo e a cada /reload.
	 *
	 * @param event o evento
	 */
	public static void onAddReloadListeners(AddServerReloadListenersEvent event) {
		event.addListener(ID, new JnpcMessages());
	}

	/**
	 * Junta os arquivos lidos e põe o resultado no lugar do antigo. Chamado pelo jogo depois de ler.
	 *
	 * @param files           arquivo (namespace:nome) → conteúdo
	 * @param resourceManager acesso aos arquivos (não usado aqui)
	 * @param profiler        medidor de desempenho do jogo (não usado aqui)
	 */
	@Override
	protected void apply(Map<Identifier, MessageFile> files, ResourceManager resourceManager, ProfilerFiller profiler) {
		Map<String, List<String>> merged = new HashMap<>();
		// TreeMap: ordem alfabética, para o "replace" ter o mesmo efeito em qualquer servidor.
		for (Map.Entry<Identifier, MessageFile> file : new TreeMap<>(files).entrySet()) {
			for (Map.Entry<String, List<String>> entry : file.getValue().messages().entrySet()) {
				if (!KNOWN_KEYS.contains(entry.getKey())) {
					IStillHere.LOGGER.warn("Unknown JNPC message key \"{}\" in {} (known: {})", entry.getKey(), file.getKey(), KNOWN_KEYS);
				}
				List<String> list = merged.computeIfAbsent(entry.getKey(), key -> new ArrayList<>());
				if (file.getValue().replace()) {
					list.clear();
				}
				list.addAll(entry.getValue());
			}
		}
		Map<String, List<String>> frozen = new HashMap<>();
		merged.forEach((key, list) -> frozen.put(key, List.copyOf(list)));
		messages = Map.copyOf(frozen);
		IStillHere.LOGGER.info("Loaded JNPC messages from {} file(s): {}", files.size(),
				frozen.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().size()).sorted().toList());
	}

	/**
	 * Sorteia uma frase de um motivo, já com {nick} trocado pelo nome.
	 *
	 * @param key    o motivo (uma das constantes desta classe)
	 * @param random o sorteador (o do JNPC)
	 * @param nick   o nome do jogador
	 * @return a frase, ou {@code null} se o motivo não tem frases (o JNPC fica calado)
	 */
	public static @Nullable String pick(String key, RandomSource random, String nick) {
		List<String> list = messages.getOrDefault(key, List.of());
		if (list.isEmpty()) {
			return null;
		}
		return list.get(random.nextInt(list.size())).replace(NICK_PLACEHOLDER, nick);
	}
}
