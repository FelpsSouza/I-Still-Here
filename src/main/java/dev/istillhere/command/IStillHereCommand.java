/*
 * ARQUIVO: IStillHereCommand.java
 * PAPEL NO MOD: comandos de depuração, só para operadores (OP):
 *   /istillhere list             -> lista os JNPCs ativos, com o que cada um está fazendo
 *   /istillhere clear <jogador>  -> remove o JNPC de um jogador, devolvendo o estado com segurança
 *
 * Comandos de TESTE (Fase 3, pedidos pelo usuário para forçar situações durante o desenvolvimento):
 *   /istillhere debug hunger <jogador> <0-20>  -> muda a fome do JNPC (testar comer e "sem comida")
 *   /istillhere debug speed <jogador> <fator>  -> multiplica o gasto de fome e os tempos do "sem comida"
 *   /istillhere debug starve <jogador>         -> o JNPC entra no "sem comida" agora
 *   /istillhere debug break <jogador> <x y z>  -> o JNPC quebra um bloco ao alcance (testa ferramenta,
 *                                                 proteção e captura dos drops; resultado no log)
 *   /istillhere debug bag <jogador>            -> mostra a bolsa de expedição, o XP guardado e o
 *                                                 Baú de Expedição do livro
 *   /istillhere debug bag <jogador> deposit    -> o JNPC leva a bolsa ao Baú de Expedição agora
 *                                                 e depois volta à tarefa em que estava
 *   /istillhere debug depositfail <jogador>    -> o próximo depósito do JNPC falha (testa o aviso
 *                                                 no login do dono)
 *   /istillhere debug overflow <jogador>       -> enche a bolsa de um JNPC com itens de teste; num
 *                                                 jogador real, cria um baú de sobra perto dele
 * Os comandos de teste só funcionam em JNPCs com tarefas (os sem tarefas ficam congelados).
 *
 * BRIGADIER: é a biblioteca de comandos do Minecraft. Um comando é montado como uma árvore:
 * "literal" é uma palavra fixa (list, clear), "argument" é um valor digitado (o nome do jogador),
 * "executes" é o código que roda quando o comando termina ali. "requires" filtra quem pode usar.
 *
 * CONEXÕES: registrado em IStillHere; lê JnpcSavedData e chama JnpcManager.remove.
 */
package dev.istillhere.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.OverflowChests;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.config.IStillHereConfig;
import java.util.Collection;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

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
								.executes(IStillHereCommand::clear)))
				.then(Commands.literal("debug")
						.then(Commands.literal("hunger")
								.then(jnpcArgument()
										.then(Commands.argument("valor", IntegerArgumentType.integer(0, FoodConstants.MAX_FOOD))
												.executes(IStillHereCommand::debugHunger))))
						.then(Commands.literal("speed")
								.then(jnpcArgument()
										.then(Commands.argument("fator", DoubleArgumentType.doubleArg(0.1, 1000.0))
												.executes(IStillHereCommand::debugSpeed))))
						.then(Commands.literal("starve")
								.then(jnpcArgument()
										.executes(IStillHereCommand::debugStarve)))
						.then(Commands.literal("break")
								.then(jnpcArgument()
										.then(Commands.argument("pos", BlockPosArgument.blockPos())
												.executes(IStillHereCommand::debugBreak))))
						.then(Commands.literal("bag")
								.then(anyPlayerArgument()
										.executes(IStillHereCommand::debugBag)
										.then(Commands.literal("deposit")
												.executes(IStillHereCommand::debugDeposit))))
						.then(Commands.literal("depositfail")
								.then(jnpcArgument()
										.executes(IStillHereCommand::debugDepositFail)))
						.then(Commands.literal("overflow")
								.then(anyPlayerArgument()
										.executes(IStillHereCommand::debugOverflow)))));
	}

	/**
	 * O argumento "jogador" dos comandos de teste, com sugestões (TAB) dos JNPCs que estão no mundo.
	 *
	 * @return o pedaço da árvore do comando, para continuar com .then(...) ou .executes(...)
	 */
	private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> jnpcArgument() {
		return Commands.argument(PLAYER_ARGUMENT, StringArgumentType.word())
				.suggests((context, builder) -> SharedSuggestionProvider.suggest(
						context.getSource().getServer().getPlayerList().getPlayers().stream()
								.filter(player -> player instanceof JnpcPlayer)
								.map(ServerPlayer::getPlainTextName),
						builder));
	}

	/**
	 * O argumento "jogador" que aceita qualquer jogador no mundo (real ou JNPC), com sugestões.
	 *
	 * @return o pedaço da árvore do comando
	 */
	private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> anyPlayerArgument() {
		return Commands.argument(PLAYER_ARGUMENT, StringArgumentType.word())
				.suggests((context, builder) -> SharedSuggestionProvider.suggest(
						context.getSource().getServer().getPlayerList().getPlayers().stream().map(ServerPlayer::getPlainTextName),
						builder));
	}

	/**
	 * Acha um jogador (real ou JNPC) pelo nome digitado. Avisa o erro no chat se não achar.
	 *
	 * @param context o contexto do comando
	 * @return o jogador, ou {@code null}
	 */
	private static @Nullable ServerPlayer findPlayer(CommandContext<CommandSourceStack> context) {
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		ServerPlayer player = context.getSource().getServer().getPlayerList().getPlayerByName(name);
		if (player == null) {
			context.getSource().sendFailure(Component.literal("Nenhum jogador ou JNPC no mundo com o nome " + name + "."));
		}
		return player;
	}

	/**
	 * /istillhere debug break &lt;jogador&gt; &lt;x y z&gt;: o JNPC para e quebra o bloco, pelo caminho
	 * normal do jogador, com a ferramenta que ele escolher. Os drops vão para a bolsa. O fim (DONE
	 * ou FAILED com o motivo) aparece no log do servidor.
	 *
	 * @param context o contexto do comando
	 * @return 1 se começou, 0 se não
	 * @throws com.mojang.brigadier.exceptions.CommandSyntaxException se o bloco não está carregado
	 */
	private static int debugBreak(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		JnpcBrain brain = findBrain(context);
		if (brain == null) {
			return 0;
		}
		net.minecraft.core.BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, brain.jnpc().level(), "pos");
		String block = brain.jnpc().level().getBlockState(pos).getBlock().getName().getString();
		if (!brain.debugBreak(pos)) {
			context.getSource().sendFailure(Component.literal("Não dá para quebrar " + block + " em " + pos.toShortString()
					+ ": " + brain.breaker().problem() + "."));
			return 0;
		}
		context.getSource().sendSuccess(() -> Component.literal("JNPC de " + brain.jnpc().getPlainTextName() + " quebrando "
				+ block + " em " + pos.toShortString() + " (resultado no log)."), true);
		return 1;
	}

	/**
	 * /istillhere debug bag &lt;jogador&gt;: mostra o que há na bolsa de expedição (cada pilha e o XP).
	 *
	 * @param context o contexto do comando
	 * @return quantas pilhas há na bolsa
	 */
	private static int debugBag(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = findPlayer(context);
		if (player == null) {
			return 0;
		}
		ExpeditionBag bag = ExpeditionBag.of(player);
		CommandSourceStack source = context.getSource();
		source.sendSuccess(() -> Component.literal("Bolsa de " + player.getPlainTextName() + ": " + bag.items().size() + "/"
				+ IStillHereConfig.get().bagSlots + " espaços, " + bag.totalItems() + " itens, " + bag.xp() + " de XP."), false);
		for (ItemStack stack : bag.items()) {
			source.sendSuccess(() -> Component.literal("- " + stack.getCount() + "x " + stack.getHoverName().getString()), false);
		}
		String chest = ToDoListBook.findExpeditionChest(player)
				.map(pos -> pos.pos().toShortString() + " em " + pos.dimension().identifier())
				.orElse("nenhum escolhido no livro");
		source.sendSuccess(() -> Component.literal("Baú de Expedição: " + chest), false);
		return bag.items().size();
	}

	/**
	 * /istillhere debug bag &lt;jogador&gt; deposit: o JNPC leva a bolsa ao Baú de Expedição agora e
	 * depois volta à mesma linha do livro em que estava (com sucesso ou não).
	 *
	 * @param context o contexto do comando
	 * @return 1 se deu certo, 0 se não
	 */
	private static int debugDeposit(CommandContext<CommandSourceStack> context) {
		JnpcBrain brain = findBrain(context);
		if (brain == null) {
			return 0;
		}
		brain.depositThen(brain.taskIndex(), brain.taskIndex());
		context.getSource().sendSuccess(() -> Component.literal("JNPC de " + brain.jnpc().getPlainTextName()
				+ ": " + brain.describe() + " (resultado no log)."), true);
		return 1;
	}

	/**
	 * /istillhere debug depositfail &lt;jogador&gt;: o próximo depósito do JNPC falha de propósito,
	 * para testar o aviso que o dono recebe no login.
	 *
	 * @param context o contexto do comando
	 * @return 1 se deu certo, 0 se não
	 */
	private static int debugDepositFail(CommandContext<CommandSourceStack> context) {
		JnpcBrain brain = findBrain(context);
		if (brain == null) {
			return 0;
		}
		brain.debugFailNextDeposit();
		context.getSource().sendSuccess(() -> Component.literal("O próximo depósito do JNPC de " + brain.jnpc().getPlainTextName()
				+ " vai falhar."), true);
		return 1;
	}

	/**
	 * /istillhere debug overflow &lt;jogador&gt;: testa o baú de sobra.
	 * <ul>
	 *   <li>Num JNPC: enche a bolsa com itens de teste e 50 de XP. No próximo login do dono, o que
	 *       não couber no inventário vai para o baú de sobra.</li>
	 *   <li>Num jogador real: cria agora um baú de sobra perto dele com os itens de teste.</li>
	 * </ul>
	 * O item de teste é pedra-pedregulho (só para teste; não é uma regra do mod).
	 *
	 * @param context o contexto do comando
	 * @return 1 se deu certo, 0 se não
	 */
	private static int debugOverflow(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = findPlayer(context);
		if (player == null) {
			return 0;
		}
		int slots = IStillHereConfig.get().bagSlots;
		if (player instanceof JnpcPlayer) {
			for (int i = 0; i < slots; i++) {
				ExpeditionBag.insert(player, new ItemStack(Items.COBBLESTONE, 64));
			}
			ExpeditionBag.addXp(player, 50);
			context.getSource().sendSuccess(() -> Component.literal("Bolsa do JNPC de " + player.getPlainTextName()
					+ " cheia de itens de teste; o resto vai para o baú de sobra no próximo login."), true);
			return 1;
		}
		List<ItemStack> stacks = new ArrayList<>();
		for (int i = 0; i < slots; i++) {
			stacks.add(new ItemStack(Items.COBBLESTONE, 64));
		}
		List<net.minecraft.core.BlockPos> chests = OverflowChests.place(player, stacks);
		context.getSource().sendSuccess(() -> Component.literal(chests.isEmpty()
				? "Sem lugar livre: os itens caíram aos pés de " + player.getPlainTextName() + "."
				: "Baú de sobra criado em " + chests.getFirst().toShortString() + "."), true);
		return 1;
	}

	/**
	 * Acha o cérebro do JNPC pelo nome digitado. Avisa o erro no chat se não achar.
	 *
	 * @param context o contexto do comando (de onde vem o nome)
	 * @return o cérebro, ou {@code null} se não há JNPC com tarefas com esse nome
	 */
	private static @Nullable JnpcBrain findBrain(CommandContext<CommandSourceStack> context) {
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		ServerPlayer player = context.getSource().getServer().getPlayerList().getPlayerByName(name);
		if (!(player instanceof JnpcPlayer jnpc)) {
			context.getSource().sendFailure(Component.literal("Nenhum JNPC no mundo com o nome " + name + "."));
			return null;
		}
		if (jnpc.brain() == null) {
			context.getSource().sendFailure(Component.literal("O JNPC de " + name + " não tem tarefas (está congelado)."));
			return null;
		}
		return jnpc.brain();
	}

	/**
	 * /istillhere debug hunger &lt;jogador&gt; &lt;valor&gt;: muda a fome do JNPC. Aceita valores
	 * abaixo do piso ("starvingFoodLevel"), para testar; o piso volta a valer daí para baixo.
	 *
	 * @param context o contexto do comando
	 * @return 1 se deu certo, 0 se não
	 */
	private static int debugHunger(CommandContext<CommandSourceStack> context) {
		JnpcBrain brain = findBrain(context);
		if (brain == null) {
			return 0;
		}
		int value = IntegerArgumentType.getInteger(context, "valor");
		brain.jnpc().getFoodData().setFoodLevel(value);
		context.getSource().sendSuccess(() -> Component.literal("Fome do JNPC de " + brain.jnpc().getPlainTextName() + " agora é " + value + "."), true);
		return 1;
	}

	/**
	 * /istillhere debug speed &lt;jogador&gt; &lt;fator&gt;: acelera (ou desacelera) o gasto de fome e
	 * os tempos do "sem comida" desse JNPC. Ex.: fator 60 faz 10 min virarem 10 s. Não é salvo.
	 *
	 * @param context o contexto do comando
	 * @return 1 se deu certo, 0 se não
	 */
	private static int debugSpeed(CommandContext<CommandSourceStack> context) {
		JnpcBrain brain = findBrain(context);
		if (brain == null) {
			return 0;
		}
		double factor = DoubleArgumentType.getDouble(context, "fator");
		brain.hunger().setSpeed(factor);
		context.getSource().sendSuccess(() -> Component.literal("Velocidade de teste do JNPC de " + brain.jnpc().getPlainTextName() + ": " + factor + "x."), true);
		return 1;
	}

	/**
	 * /istillhere debug starve &lt;jogador&gt;: o JNPC entra no "sem comida" agora, mesmo com comida
	 * no inventário (ele para de comer). Para não esperar os 10 + 2 minutos, use também o "speed".
	 *
	 * @param context o contexto do comando
	 * @return 1 se deu certo, 0 se não
	 */
	private static int debugStarve(CommandContext<CommandSourceStack> context) {
		JnpcBrain brain = findBrain(context);
		if (brain == null) {
			return 0;
		}
		if (brain.hunger().isStarving()) {
			context.getSource().sendFailure(Component.literal("Esse JNPC já está sem comida."));
			return 0;
		}
		brain.hunger().startStarving(brain);
		IStillHereConfig config = IStillHereConfig.get();
		context.getSource().sendSuccess(() -> Component.literal("JNPC de " + brain.jnpc().getPlainTextName()
				+ " está sem comida: patrulha " + config.starvingPatrolMinutes + " min, para " + config.starvingIdleMinutes
				+ " min e sai do servidor."), true);
		return 1;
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
				String state = brain != null
						? brain.describe() + ", fome " + jnpc.getFoodData().getFoodLevel() + "/" + FoodConstants.MAX_FOOD
						: "parado (sem tarefas)";
				// Bolsa: espaços usados e total de itens (Fase 3); o detalhe item a item está em "debug bag".
				ExpeditionBag bag = ExpeditionBag.of(jnpc);
				String bagText = ", bolsa " + bag.items().size() + "/" + IStillHereConfig.get().bagSlots + " (" + bag.totalItems() + " itens)";
				where = jnpc.blockPosition().toShortString() + " em " + jnpc.level().dimension().identifier() + ", " + state + bagText;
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
