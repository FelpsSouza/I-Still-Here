/*
 * ConfigCommand.java: a parte de configuração do comando /istillhere (só operadores):
 *   /istillhere <área>                   -> mostra todas as chaves da área com os valores atuais
 *   /istillhere <área> <chave>           -> mostra o valor atual, o padrão e a faixa permitida
 *   /istillhere <área> <chave> <valor>   -> altera o valor e grava no arquivo de config
 *
 * As áreas e as chaves não são escritas aqui: vêm do índice de IStillHereConfig. Uma chave nova
 * na config aparece sozinha no comando.
 *
 * "list" e "clear" são palavras reservadas do /istillhere (ver IStillHereCommand); nenhuma área
 * pode ter esses nomes.
 *
 * CONEXÕES: chamado por IStillHereCommand.register; lê e altera IStillHereConfig.
 */
package dev.istillhere.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.istillhere.config.IStillHereConfig;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jetbrains.annotations.Nullable;

/**
 * Monta e executa os subcomandos de configuração do /istillhere.
 */
final class ConfigCommand {

	/** Nome do argumento do valor (aparece na dica do comando). */
	private static final String VALUE_ARGUMENT = "valor";

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ConfigCommand() {
	}

	/**
	 * Pendura uma "folha" por área e por chave na árvore do /istillhere.
	 *
	 * @param root o nó /istillhere, já com a exigência de ser OP
	 */
	static void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
		for (Map.Entry<String, Map<String, ModConfigSpec.ConfigValue<?>>> area : IStillHereConfig.entries().entrySet()) {
			String areaName = area.getKey();
			LiteralArgumentBuilder<CommandSourceStack> areaNode = Commands.literal(areaName)
					.executes(context -> showArea(context.getSource(), areaName, area.getValue()));
			for (Map.Entry<String, ModConfigSpec.ConfigValue<?>> entry : area.getValue().entrySet()) {
				String key = entry.getKey();
				ModConfigSpec.ConfigValue<?> value = entry.getValue();
				areaNode.then(Commands.literal(key)
						.executes(context -> show(context.getSource(), areaName, key, value))
						.then(Commands.argument(VALUE_ARGUMENT, StringArgumentType.greedyString())
								.suggests(suggestionsFor(value))
								.executes(context -> change(context, areaName, key, value))));
			}
			root.then(areaNode);
		}
	}

	/**
	 * Mostra todas as chaves de uma área com o valor atual.
	 *
	 * @param source quem digitou
	 * @param areaName nome da área
	 * @param keys chaves da área
	 * @return número de chaves mostradas
	 */
	private static int showArea(CommandSourceStack source, String areaName, Map<String, ModConfigSpec.ConfigValue<?>> keys) {
		source.sendSuccess(() -> Component.literal("Configuração da área " + areaName + ":"), false);
		for (Map.Entry<String, ModConfigSpec.ConfigValue<?>> entry : keys.entrySet()) {
			String line = "- " + entry.getKey() + " = " + format(entry.getValue().get());
			source.sendSuccess(() -> Component.literal(line), false);
		}
		return keys.size();
	}

	/**
	 * Mostra o valor atual de uma chave, o padrão, a faixa permitida e o comentário dela.
	 *
	 * @param source quem digitou
	 * @param areaName nome da área
	 * @param key nome da chave
	 * @param value a chave
	 * @return 1 (sucesso)
	 */
	private static int show(CommandSourceStack source, String areaName, String key, ModConfigSpec.ConfigValue<?> value) {
		ModConfigSpec.ValueSpec spec = value.getSpec();
		StringBuilder text = new StringBuilder(areaName + " " + key + " = " + format(value.get()));
		text.append(" (padrão: ").append(format(value.getDefault()));
		ModConfigSpec.Range<?> range = spec.getRange();
		if (range != null) {
			text.append("; de ").append(range.getMin()).append(" a ").append(range.getMax());
		}
		text.append(")");
		if (spec.getComment() != null) {
			// O NeoForge acrescenta ao comentário linhas "Default:" e "Range:", que já aparecem acima:
			// só a primeira linha (a explicação escrita em IStillHereConfig) vai para o chat.
			text.append("\n").append(spec.getComment().lines().findFirst().orElse(""));
		}
		source.sendSuccess(() -> Component.literal(text.toString()), false);
		return 1;
	}

	/**
	 * Altera uma chave e grava o arquivo de config.
	 *
	 * <p>Ordem: converter o texto digitado para o tipo da chave → conferir a faixa permitida →
	 * {@code set} (muda o valor em memória) → {@code save} (grava o .toml e dispara o evento de
	 * recarga do NeoForge). Se a conversão ou a faixa falham, nada é alterado.
	 *
	 * @param context contexto do comando (quem digitou e o valor)
	 * @param areaName nome da área
	 * @param key nome da chave
	 * @param value a chave
	 * @return 1 se alterou, 0 se o valor foi recusado
	 */
	@SuppressWarnings("unchecked")
	private static int change(CommandContext<CommandSourceStack> context, String areaName, String key, ModConfigSpec.ConfigValue<?> value) {
		CommandSourceStack source = context.getSource();
		String typed = StringArgumentType.getString(context, VALUE_ARGUMENT).trim();
		Object parsed = parse(typed, value.getDefault());
		if (parsed == null || !value.getSpec().test(parsed)) {
			source.sendFailure(Component.literal("Valor inválido para " + areaName + " " + key + ": \"" + typed + "\"."));
			show(source, areaName, key, value);
			return 0;
		}
		// O tipo já foi conferido acima (parse devolve o mesmo tipo do padrão), por isso a conversão é segura.
		((ModConfigSpec.ConfigValue<Object>) value).set(parsed);
		value.save();
		// "true": avisa também os outros OPs, como os comandos de administração do jogo.
		source.sendSuccess(() -> Component.literal(areaName + " " + key + " agora é " + format(parsed) + " (gravado no arquivo de config)."), true);
		return 1;
	}

	/**
	 * Converte o texto digitado para o tipo da chave, olhando o tipo do valor padrão.
	 *
	 * <p>Aceita palavras em português e inglês onde faz sentido: "ligado"/"desligado" e "sim"/"nao"
	 * para verdadeiro/falso; "pacifico"/"ativo" para o modo da patrulha; vírgula ou ponto nos
	 * números decimais. Listas são separadas por vírgula ou espaço.
	 *
	 * @param typed texto digitado
	 * @param defaultValue valor padrão da chave (só para saber o tipo)
	 * @return o valor convertido, ou null se o texto não serve para esse tipo
	 */
	private static @Nullable Object parse(String typed, Object defaultValue) {
		String word = normalize(typed);
		try {
			if (defaultValue instanceof Boolean) {
				return switch (word) {
					case "true", "on", "yes", "ligado", "sim" -> Boolean.TRUE;
					case "false", "off", "no", "desligado", "nao" -> Boolean.FALSE;
					default -> null;
				};
			}
			if (defaultValue instanceof Integer) {
				return Integer.parseInt(word);
			}
			if (defaultValue instanceof Double) {
				return Double.parseDouble(word.replace(',', '.'));
			}
			if (defaultValue instanceof IStillHereConfig.PatrolMode) {
				return switch (word) {
					case "peaceful", "pacifico" -> IStillHereConfig.PatrolMode.PEACEFUL;
					case "active", "ativo" -> IStillHereConfig.PatrolMode.ACTIVE;
					default -> null;
				};
			}
			if (defaultValue instanceof List<?>) {
				// Lista vazia é permitida: "-" ou "none" esvaziam a lista.
				if (word.equals("-") || word.equals("none")) {
					return List.of();
				}
				return new ArrayList<>(Arrays.stream(typed.split("[,\\s]+")).filter(part -> !part.isBlank()).toList());
			}
		} catch (NumberFormatException e) {
			return null;
		}
		// Tipo que o comando ainda não sabe converter: recusa (a chave continua editável no arquivo).
		return null;
	}

	/**
	 * Sugestões do TAB para o valor: verdadeiro/falso, os modos da patrulha ou o valor padrão.
	 *
	 * @param value a chave
	 * @return o provedor de sugestões do Brigadier
	 */
	private static SuggestionProvider<CommandSourceStack> suggestionsFor(ModConfigSpec.ConfigValue<?> value) {
		Object defaultValue = value.getDefault();
		Stream<String> options;
		if (defaultValue instanceof Boolean) {
			options = Stream.of("true", "false");
		} else if (defaultValue instanceof IStillHereConfig.PatrolMode) {
			options = Stream.of("peaceful", "active");
		} else {
			options = Stream.of(format(defaultValue));
		}
		List<String> list = options.toList();
		return (context, builder) -> SharedSuggestionProvider.suggest(list, builder);
	}

	/**
	 * Escreve um valor de forma legível no chat (listas separadas por vírgula, modos em minúsculas).
	 *
	 * @param value o valor
	 * @return o texto
	 */
	private static String format(Object value) {
		if (value instanceof List<?> list) {
			return list.isEmpty() ? "(vazia)" : String.join(", ", list.stream().map(String::valueOf).toList());
		}
		if (value instanceof Enum<?> mode) {
			return mode.name().toLowerCase(Locale.ROOT);
		}
		return String.valueOf(value);
	}

	/**
	 * Deixa uma palavra em minúsculas e sem acentos, para "Pacífico" valer o mesmo que "pacifico".
	 *
	 * @param text texto digitado
	 * @return texto normalizado
	 */
	static String normalize(String text) {
		// NFD separa a letra do acento ("í" vira "i" + acento); a regex apaga os acentos soltos.
		String decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD);
		return decomposed.replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
	}
}
