/*
 * IStillHereCommand.java: comandos do mod, só para operadores (OP):
 *   /istillhere list             -> lista os JNPCs ativos
 *   /istillhere clear <jogador>  -> remove o JNPC de um jogador, devolvendo o estado com segurança
 *   /istillhere <área> <chave> [valor] -> mostra ou altera a configuração (ver ConfigCommand)
 *   /istillhere debug walk <jogador> <x y z> -> manda o JNPC andar até um bloco (teste do movimento)
 *   /istillhere debug restart <jogador> -> relê o livro do JNPC e recomeça as tarefas da primeira linha
 *
 * BRIGADIER: é a biblioteca de comandos do Minecraft. Um comando é montado como uma árvore:
 * "literal" é uma palavra fixa (list, clear), "argument" é um valor digitado (o nome do jogador),
 * "executes" é o código que roda quando o comando termina ali. "requires" filtra quem pode usar.
 *
 * CONEXÕES: registrado pelo evento RegisterCommandsEvent do NeoForge (ver IStillHere);
 * lê JnpcSavedData e chama JnpcManager.remove; a parte de configuração fica em ConfigCommand.
 */
package dev.istillhere.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.Collection;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Registro e execução dos comandos /istillhere.
 */
public final class IStillHereCommand {

	/** Nome do argumento do /istillhere clear (aparece na dica do comando). */
	private static final String PLAYER_ARGUMENT = "jogador";

	/** Nome do argumento de posição dos comandos de teste. */
	private static final String POSITION_ARGUMENT = "posicao";

	/** Construtor privado: a classe só tem métodos estáticos e não deve ser instanciada. */
	private IStillHereCommand() {
	}

	/**
	 * Evento do NeoForge "registre seus comandos". Dispara ao ligar o servidor e a cada /reload.
	 *
	 * @param event evento com o "despachante" de comandos do servidor
	 */
	public static void onRegisterCommands(RegisterCommandsEvent event) {
		register(event.getDispatcher());
	}

	/**
	 * Monta a árvore de comandos e a registra no servidor.
	 *
	 * <p>Permissão: {@code LEVEL_GAMEMASTERS} é o nível padrão de quem é OP (o mesmo de /tp e /give).
	 *
	 * @param dispatcher o "despachante" de comandos do servidor, onde os comandos são registrados
	 */
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("istillhere")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.literal("list")
						.executes(context -> list(context.getSource())))
				.then(Commands.literal("clear")
						.then(Commands.argument(PLAYER_ARGUMENT, StringArgumentType.word())
								// Sugestões do TAB: os nomes que têm JNPC registrado.
								.suggests((context, builder) -> SharedSuggestionProvider.suggest(
										JnpcSavedData.get(context.getSource().getServer()).all().stream().map(JnpcRecord::name),
										builder))
								.executes(IStillHereCommand::clear)));
		// /istillhere debug ...: comandos de teste. "debug" é palavra reservada, como list e clear.
		root.then(Commands.literal("debug")
				.then(Commands.literal("walk")
						.then(jnpcArgument()
								.then(Commands.argument(POSITION_ARGUMENT, BlockPosArgument.blockPos())
										.executes(IStillHereCommand::debugWalk))))
				.then(Commands.literal("restart")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugRestart))));
		// /istillhere <área> <chave> [valor]: as áreas da config (follow, potions, patrol, raids).
		ConfigCommand.attach(root);
		dispatcher.register(root);
	}

	/**
	 * Argumento "jogador" com sugestões do TAB: os nomes que têm JNPC registrado.
	 *
	 * @return o nó do argumento, para pendurar o resto do comando nele
	 */
	private static RequiredArgumentBuilder<CommandSourceStack, String> jnpcArgument() {
		return Commands.argument(PLAYER_ARGUMENT, StringArgumentType.word())
				.suggests((context, builder) -> SharedSuggestionProvider.suggest(
						JnpcSavedData.get(context.getSource().getServer()).all().stream().map(JnpcRecord::name),
						builder));
	}

	/**
	 * Acha o JNPC (no mundo) cujo dono tem o nome digitado.
	 *
	 * @param source quem digitou (para avisar se não achar)
	 * @param name nome do dono
	 * @return o JNPC, ou vazio (já com o aviso enviado)
	 */
	private static Optional<JnpcPlayer> findJnpc(CommandSourceStack source, String name) {
		Optional<JnpcRecord> record = JnpcSavedData.get(source.getServer()).findByName(name);
		if (record.isPresent() && source.getServer().getPlayerList().getPlayer(record.get().uuid()) instanceof JnpcPlayer jnpc) {
			return Optional.of(jnpc);
		}
		source.sendFailure(Component.literal("Nenhum JNPC no mundo para " + name + "."));
		return Optional.empty();
	}

	/**
	 * Executa /istillhere debug restart &lt;jogador&gt;: relê o livro To Do List do JNPC e recomeça da
	 * primeira linha, como se o dono tivesse acabado de sair. Serve para testar tarefas (ex.: "seguir"
	 * com o alvo já online) sem precisar relogar o dono.
	 *
	 * @param context contexto do comando
	 * @return 1 se o JNPC existe, 0 se não
	 */
	private static int debugRestart(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		JnpcPlayer jnpc = found.get();
		JnpcBrain brain = new JnpcBrain(jnpc, ToDoListBook.readTasks(jnpc));
		jnpc.setBrain(brain);
		brain.resumeAt(0);
		// resumeAt só grava a linha quando ela muda; o cérebro novo começa em 0, então grava aqui.
		JnpcManager.saveTaskIndex(jnpc, brain.taskIndex());
		source.sendSuccess(() -> Component.literal(jnpc.getPlainTextName() + ": " + brain.describe()), false);
		return 1;
	}

	/**
	 * Executa /istillhere debug walk &lt;jogador&gt; &lt;x y z&gt;: calcula um caminho e faz o JNPC
	 * andar até o bloco. Serve para testar a física e o caminho sem depender do livro.
	 *
	 * @param context contexto do comando
	 * @return 1 se achou caminho, 0 se não
	 * @throws CommandSyntaxException se a posição estiver num chunk não carregado
	 */
	private static int debugWalk(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		BlockPos target = BlockPosArgument.getLoadedBlockPos(context, POSITION_ARGUMENT);
		Optional<JnpcPlayer> jnpc = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (jnpc.isEmpty()) {
			return 0;
		}
		// Precisão 1: chegar a até 1 bloco do destino já conta.
		if (!jnpc.get().navigator().moveTo(target, 1, false)) {
			source.sendFailure(Component.literal("Sem caminho até " + target.toShortString() + "."));
			return 0;
		}
		source.sendSuccess(() -> Component.literal(jnpc.get().getPlainTextName() + " andando até " + target.toShortString() + "."), false);
		return 1;
	}

	/**
	 * Executa /istillhere list: mostra cada JNPC registrado, onde está e há quanto tempo existe.
	 *
	 * @param source quem digitou o comando (jogador OP ou console)
	 * @return quantidade de JNPCs (o Brigadier usa o número como "resultado" do comando)
	 */
	private static int list(CommandSourceStack source) {
		MinecraftServer server = source.getServer();
		Collection<JnpcRecord> records = JnpcSavedData.get(server).all();
		if (records.isEmpty()) {
			source.sendSuccess(() -> Component.literal("Nenhum JNPC ativo."), false);
			return 0;
		}
		source.sendSuccess(() -> Component.literal("JNPCs ativos: " + records.size()), false);
		long now = System.currentTimeMillis();
		for (JnpcRecord record : records) {
			ServerPlayer player = server.getPlayerList().getPlayer(record.uuid());
			long minutes = (now - record.createdAtMillis()) / 60_000L;
			String where = player instanceof JnpcPlayer jnpc
					? jnpc.blockPosition().toShortString() + " em " + jnpc.level().dimension().identifier()
							+ ", " + (jnpc.brain() != null ? jnpc.brain().describe() : "parado")
					: record.isTraveling()
							// Fora do mundo de propósito: reaparece na base quando a viagem acabar.
							? "viajando para casa (chega em " + Math.max(0L, (record.arrivalAtMillis() - now) / 1000L) + " s)"
							// Ficha sem JNPC no mundo: não deveria acontecer; use /istillhere clear para limpar.
							: "registrado, mas fora do mundo";
			String line = "- " + record.name() + " (" + record.uuid() + "): " + where + ", há " + minutes + " min";
			source.sendSuccess(() -> Component.literal(line), false);
		}
		return records.size();
	}

	/**
	 * Executa /istillhere clear &lt;jogador&gt;: remove o JNPC pelo caminho seguro do JnpcManager
	 * (o estado vai para o arquivo do jogador, que o recebe no próximo login).
	 *
	 * @param context o contexto do comando (dá acesso a quem digitou e aos argumentos)
	 * @return 1 se removeu, 0 se não havia JNPC com esse nome
	 */
	private static int clear(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		Optional<JnpcRecord> record = JnpcSavedData.get(source.getServer()).findByName(name);
		if (record.isEmpty()) {
			source.sendFailure(Component.literal("Nenhum JNPC encontrado para " + name + "."));
			return 0;
		}
		Component reason = Component.literal("Removido por /istillhere clear");
		JnpcManager.remove(source.getServer(), record.get().uuid(), reason);
		// "true" no fim: avisa também os outros OPs, como fazem os comandos de administração do jogo.
		source.sendSuccess(() -> Component.literal("JNPC de " + record.get().name() + " removido; o estado volta ao jogador no próximo login."), true);
		return 1;
	}
}
