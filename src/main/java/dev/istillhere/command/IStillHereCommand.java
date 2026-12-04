/*
 * ARQUIVO: IStillHereCommand.java
 * PAPEL NO MOD: comandos de depuração, só para operadores (OP):
 *   /istillhere list             -> lista os JNPCs ativos, com o que cada um está fazendo
 *   /istillhere clear <jogador>  -> remove o JNPC de um jogador, devolvendo o estado com segurança
 *
 * BRIGADIER: é a biblioteca de comandos do Minecraft. Um comando é montado como uma árvore:
 * "literal" é uma palavra fixa (list, clear), "argument" é um valor digitado (o nome do jogador),
 * "executes" é o código que roda quando o comando termina ali. "requires" filtra quem pode usar.
 *
 * CONEXÕES: registrado em IStillHere; lê JnpcSavedData e chama JnpcManager.remove.
 */
package dev.istillhere.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.Collection;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registro e execução dos comandos /istillhere.
 */
public final class IStillHereCommand {

	/** Nome do argumento do /istillhere clear. */
	private static final String PLAYER_ARGUMENT = "jogador";

	/** Construtor privado: a classe só tem métodos estáticos e não deve ser instanciada. */
	private IStillHereCommand() {
	}

	/**
	 * Monta a árvore de comandos e a registra no servidor. Chamado pelo evento de registro de
	 * comandos da Fabric (ver IStillHere).
	 *
	 * <p>Permissão: LEVEL_GAMEMASTERS é o nível 2, o padrão de quem é OP (o mesmo de /tp e /give).
	 *
	 * @param dispatcher o "despachante" de comandos do servidor, onde os comandos são registrados
	 */
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("istillhere")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.literal("list")
						.executes(context -> list(context.getSource())))
				.then(Commands.literal("clear")
						.then(Commands.argument(PLAYER_ARGUMENT, StringArgumentType.word())
								// Sugestões do TAB: os nomes que têm JNPC registrado.
								.suggests((context, builder) -> SharedSuggestionProvider.suggest(
										JnpcSavedData.get(context.getSource().getServer()).all().stream().map(JnpcRecord::name),
										builder))
								.executes(IStillHereCommand::clear))));
	}

	/**
	 * Executa /istillhere list: mostra cada JNPC registrado, onde está, o que está fazendo e há
	 * quanto tempo existe. Estados possíveis: "parado (sem tarefas)", "parado", "patrulhando",
	 * "seguindo", "indo ao portal", "atravessando o portal", "voltando para casa" e
	 * "viajando para casa" (fora do mundo, com o tempo até chegar).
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
			String where;
			if (player instanceof JnpcPlayer jnpc) {
				JnpcBrain brain = jnpc.brain();
				String state = brain != null ? brain.describe() : "parado (sem tarefas)";
				where = jnpc.blockPosition().toShortString() + " em " + jnpc.level().dimension().identifier() + ", " + state;
			} else if (record.isTraveling()) {
				long seconds = Math.max(0L, (record.arrivalAtMillis() - now) / 1000L);
				where = "viajando para casa, chega em " + seconds + " s";
			} else {
				// Ficha sem JNPC no mundo: não deveria acontecer; use /istillhere clear para limpar.
				where = "registrado, mas fora do mundo";
			}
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
