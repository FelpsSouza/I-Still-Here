/*
 * IStillHereCommand.java: comandos do mod, só para operadores (OP). Todos existem com dois nomes:
 * /istillhere e a forma curta /ish (pedido do usuário em 2026-12-07); os exemplos abaixo usam o longo.
 *   /istillhere list             -> lista os JNPCs ativos
 *   /istillhere clear <jogador>  -> remove o JNPC de um jogador, devolvendo o estado com segurança
 *   /istillhere <área> <chave> [valor] -> mostra ou altera a configuração (ver ConfigCommand)
 *   /istillhere debug walk <jogador> <x y z> -> manda o JNPC andar até um bloco (teste do movimento)
 *   /istillhere debug restart <jogador> -> relê o livro do JNPC e recomeça as tarefas da primeira linha
 *   /istillhere debug hunger <jogador> <0-20> -> muda a fome do JNPC (testar comer e "sem comida")
 *   /istillhere debug speed <jogador> <fator> -> acelera o gasto de fome e o relógio do "sem comida"
 *   /istillhere debug starve <jogador>  -> o JNPC entra no "sem comida" agora
 *   /istillhere debug bag <jogador>     -> mostra a bolsa de expedição, o Baú de Expedição e os avisos do JNPC
 *   /istillhere debug depositfail <jogador> -> o próximo depósito do JNPC no baú falha de propósito
 *   /istillhere debug fillbag <jogador> -> enche a bolsa do JNPC com pedregulho e 50 de XP (teste)
 *   /istillhere debug pillarblocks <jogador> -> põe 32 de terra na bolsa do JNPC (blocos da torre, teste)
 *   /istillhere debug bagitem <jogador> "<item>" <quantidade> -> põe itens na bolsa do JNPC (teste)
 *   /istillhere debug worktime <jogador> <horas> -> finge que a sessão do JNPC dura N horas (testar o
 *                                       rendimento decrescente da Fase 5, etapa 4)
 *   /istillhere debug overflow <jogador> -> cria um baú de sobra para um jogador real (teste)
 *   /istillhere debug sleep <jogador> <x y z> -> um jogador real deita na cama, como num clique
 *                                       (testar que o JNPC não conta para o sono, Fase 5, etapa 6)
 *   /istillhere debug tools <jogador>   -> dá as ferramentas de teste: Debug Pickaxe, Debug Axe, Debug Shovel,
 *                                       Debug Hoe e Debug Shears (itens do jogo, de ferro, Eficiência V e
 *                                       inquebráveis; pedido do usuário em 2026-12-07)
 *   /istillhere debug tools <jogador> finite|infinite -> tira ou devolve o "inquebrável" das ferramentas
 *                                       Debug do inventário (para testar o desgaste)
 *   /istillhere debug packitem <jogador> <espaço> "<item>" <quantidade> -> põe itens DENTRO do item com
 *                                       inventário (mochila) de um espaço do inventário do jogador, pela API
 *                                       do NeoForge (teste da opção B das mochilas, Fase 5, etapa 8)
 *   /istillhere debug tp <jogador> <x y z>   -> traz o JNPC (no mundo) para o bloco, na mesma dimensão
 *   /istillhere debug tp <jogador> here      -> traz o JNPC para onde está quem digitou (teste: devolver o
 *                                       JNPC à área de testes quando ele cai ou foge para longe)
 *   /istillhere debug break <jogador> <x y z> -> o JNPC quebra um bloco ao alcance do braço (teste)
 *   /istillhere debug setchest <jogador> <x y z> -> grava o Baú de Expedição no livro (sem o clique)
 *   /istillhere debug risk <jogador>    -> mostra o perigo da área da tarefa (Fase 4, etapa 3)
 *   /istillhere debug combat <jogador> <minutos> [unknown] -> simula N minutos longe (fome e lutas) sem mudar
 *                                       nada (etapa 4); com "unknown", como se fossem terras desconhecidas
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
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.istillhere.ai.HuntRules;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.bag.OverflowChests;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.DangerProfile;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.jnpc.DangerScanner;
import dev.istillhere.jnpc.FarClock;
import dev.istillhere.jnpc.FarCombat;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.jnpc.WorkPace;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Unit;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.minecraft.world.phys.Vec3;

/**
 * Registro e execução dos comandos /istillhere.
 */
public final class IStillHereCommand {

	/** Nome do argumento do /istillhere clear (aparece na dica do comando). */
	/** Os nomes do comando: o longo e a forma curta (pedido do usuário em 2026-12-07). */
	private static final List<String> COMMAND_NAMES = List.of("istillhere", "ish");

	private static final String PLAYER_ARGUMENT = "jogador";

	/** Nome do argumento numérico dos comandos de teste (fome, velocidade). */
	private static final String VALUE_ARGUMENT = "valor";

	/** Menor e maior multiplicador aceitos pelo /istillhere debug speed (1 = normal). */
	private static final double MIN_DEBUG_SPEED = 0.01;
	private static final double MAX_DEBUG_SPEED = 10_000.0;

	/** Maior adiantamento aceito pelo /istillhere debug farclock: 30 dias, em minutos. */
	private static final double MAX_DEBUG_FAR_MINUTES = 30.0 * 24.0 * 60.0;

	/** XP somado pelo /istillhere debug fillbag. */
	private static final int DEBUG_FILL_XP = 50;

	/** Quantos blocos de terra o /istillhere debug pillarblocks põe na bolsa. */
	private static final int DEBUG_PILLAR_BLOCKS = 32;

	/** Pilhas criadas pelo /istillhere debug overflow (27 = um baú simples cheio). */
	private static final int DEBUG_OVERFLOW_STACKS = 27;

	/** Nome do argumento de item do /istillhere debug bagitem (ex.: "minecraft:jungle_sapling"). */
	private static final String ITEM_ARGUMENT = "item";

	/** Nome do argumento de quantidade do /istillhere debug bagitem. */
	private static final String COUNT_ARGUMENT = "quantidade";

	/** Nome do argumento "espaço do inventário" (0 a 35) do /istillhere debug packitem. */
	private static final String SLOT_ARGUMENT = "espaco";

	/** Máximo de horas do /istillhere debug worktime (uma semana). */
	private static final double MAX_DEBUG_WORK_HOURS = 168.0;

	/** Máximo de itens de uma vez no /istillhere debug bagitem (uma pilha cheia). */
	private static final int MAX_DEBUG_BAG_ITEMS = 64;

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
		// A mesma árvore com dois nomes. Não usamos "redirect" do Brigadier: um redirect na raiz não
		// executa o comando sem argumentos e atrapalha as sugestões; montar a árvore duas vezes é simples.
		for (String name : COMMAND_NAMES) {
			dispatcher.register(buildRoot(name));
		}
	}

	/**
	 * Monta a árvore inteira de comandos com um nome de raiz.
	 *
	 * @param name "istillhere" ou "ish"
	 * @return a raiz, pronta para registrar
	 */
	private static LiteralArgumentBuilder<CommandSourceStack> buildRoot(String name) {
		LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(name)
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
				.then(Commands.literal("tools")
						.then(Commands.argument(PLAYER_ARGUMENT, EntityArgument.player())
								.executes(IStillHereCommand::debugTools)
								.then(Commands.literal("finite")
										.executes(context -> debugToolsUnbreakable(context, false)))
								.then(Commands.literal("infinite")
										.executes(context -> debugToolsUnbreakable(context, true)))))
				.then(Commands.literal("walk")
						.then(jnpcArgument()
								.then(Commands.argument(POSITION_ARGUMENT, BlockPosArgument.blockPos())
										.executes(IStillHereCommand::debugWalk))))
				.then(Commands.literal("restart")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugRestart)))
				.then(Commands.literal("hunger")
						.then(jnpcArgument()
								.then(Commands.argument(VALUE_ARGUMENT, IntegerArgumentType.integer(0, FoodConstants.MAX_FOOD))
										.executes(IStillHereCommand::debugHunger))))
				.then(Commands.literal("speed")
						.then(jnpcArgument()
								.then(Commands.argument(VALUE_ARGUMENT, DoubleArgumentType.doubleArg(MIN_DEBUG_SPEED, MAX_DEBUG_SPEED))
										.executes(IStillHereCommand::debugSpeed))))
				.then(Commands.literal("starve")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugStarve)))
				.then(Commands.literal("bag")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugBag)))
				.then(Commands.literal("depositfail")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugDepositFail)))
				.then(Commands.literal("fillbag")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugFillBag)))
				.then(Commands.literal("packitem")
						.then(Commands.argument(PLAYER_ARGUMENT, EntityArgument.player())
								.then(Commands.argument(SLOT_ARGUMENT, IntegerArgumentType.integer(0, 35))
										.then(Commands.argument(ITEM_ARGUMENT, StringArgumentType.string())
												.then(Commands.argument(COUNT_ARGUMENT, IntegerArgumentType.integer(1, MAX_DEBUG_BAG_ITEMS))
														.executes(IStillHereCommand::debugPackItem))))))
				.then(Commands.literal("bagitem")
						.then(jnpcArgument()
								.then(Commands.argument(ITEM_ARGUMENT, StringArgumentType.string())
										.then(Commands.argument(COUNT_ARGUMENT, IntegerArgumentType.integer(1, MAX_DEBUG_BAG_ITEMS))
												.executes(IStillHereCommand::debugBagItem)))))
				.then(Commands.literal("worktime")
						.then(jnpcArgument()
								.then(Commands.argument(VALUE_ARGUMENT, DoubleArgumentType.doubleArg(0.0, MAX_DEBUG_WORK_HOURS))
										.executes(IStillHereCommand::debugWorkTime))))
				.then(Commands.literal("pillarblocks")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugPillarBlocks)))
				.then(Commands.literal("overflow")
						.then(Commands.argument(PLAYER_ARGUMENT, EntityArgument.player())
								.executes(IStillHereCommand::debugOverflow)))
				.then(Commands.literal("sleep")
						.then(Commands.argument(PLAYER_ARGUMENT, EntityArgument.player())
								.then(Commands.argument(POSITION_ARGUMENT, BlockPosArgument.blockPos())
										.executes(IStillHereCommand::debugSleep))))
				.then(Commands.literal("tp")
						.then(jnpcArgument()
								.then(Commands.argument(POSITION_ARGUMENT, BlockPosArgument.blockPos())
										.executes(context -> debugTp(context,
												Vec3.atBottomCenterOf(BlockPosArgument.getLoadedBlockPos(context, POSITION_ARGUMENT)))))
								.then(Commands.literal("here")
										.executes(context -> debugTp(context, context.getSource().getPosition())))))
				.then(Commands.literal("break")
						.then(jnpcArgument()
								.then(Commands.argument(POSITION_ARGUMENT, BlockPosArgument.blockPos())
										.executes(IStillHereCommand::debugBreak))))
				.then(Commands.literal("setchest")
						.then(jnpcArgument()
								.then(Commands.argument(POSITION_ARGUMENT, BlockPosArgument.blockPos())
										.executes(IStillHereCommand::debugSetChest))))
				.then(Commands.literal("huntcheck")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugHuntCheck)))
				.then(Commands.literal("farclock")
						.then(jnpcArgument()
								.then(Commands.argument(VALUE_ARGUMENT, DoubleArgumentType.doubleArg(0.0, MAX_DEBUG_FAR_MINUTES))
										.executes(IStillHereCommand::debugFarClock))))
				.then(Commands.literal("risk")
						.then(jnpcArgument()
								.executes(IStillHereCommand::debugRisk)))
				.then(Commands.literal("combat")
						.then(jnpcArgument()
								.then(Commands.argument(VALUE_ARGUMENT, DoubleArgumentType.doubleArg(1.0, MAX_DEBUG_FAR_MINUTES))
										.executes(context -> debugCombat(context, false))
										.then(Commands.literal("unknown")
												.executes(context -> debugCombat(context, true))))))
				// Expedição (Fase 5): lugares desbloqueados e andamento de um jogador online ou de um JNPC no mundo.
				.then(Commands.literal("places")
						.then(Commands.argument(PLAYER_ARGUMENT, StringArgumentType.word())
								.suggests((context, builder) -> SharedSuggestionProvider.suggest(
										context.getSource().getServer().getPlayerList().getPlayers().stream().map(ServerPlayer::getPlainTextName), builder))
								.executes(IStillHereCommand::debugPlaces)
								.then(Commands.literal("clear")
										.executes(context -> {
											ServerPlayer target = context.getSource().getServer().getPlayerList()
													.getPlayerByName(StringArgumentType.getString(context, PLAYER_ARGUMENT));
											if (target == null) {
												context.getSource().sendFailure(Component.literal("Jogador não está no servidor."));
												return 0;
											}
											dev.istillhere.jnpc.ExpeditionPlaces.clear(target);
											// O catálogo do mundo também: senão ele guardaria as fotos antigas (o catálogo só
											// aceita um lugar novo longe dos que já tem; ver ExpeditionPlaces.unlock).
											dev.istillhere.data.ExpeditionCatalog.get(context.getSource().getServer()).clear();
											context.getSource().sendSuccess(() -> Component.literal("Lugares e expedição de "
													+ target.getPlainTextName() + " apagados, e o catálogo do mundo também."), true);
											return 1;
										})))));
		// /istillhere <área> <chave> [valor]: as áreas da config (follow, potions, patrol, raids).
		ConfigCommand.attach(root);
		return root;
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
	 * Acha o JNPC (no mundo) cujo jogador tem o nome digitado.
	 *
	 * @param source quem digitou (para avisar se não achar)
	 * @param name nome do jogador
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
	 * primeira linha, como se o jogador tivesse acabado de sair. Serve para testar tarefas (ex.: "seguir"
	 * com o alvo já online) sem precisar relogar o jogador.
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
	 * Executa /istillhere debug hunger &lt;jogador&gt; &lt;valor&gt;: muda a fome do JNPC na hora.
	 * Aceita valores abaixo do piso (hunger.starving_level), para testar; daí para baixo o piso
	 * passa a ser o valor novo (ver JnpcFoodData).
	 *
	 * @param context contexto do comando
	 * @return 1 se o JNPC existe, 0 se não
	 */
	private static int debugHunger(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		int value = IntegerArgumentType.getInteger(context, VALUE_ARGUMENT);
		found.get().getFoodData().setFoodLevel(value);
		source.sendSuccess(() -> Component.literal(found.get().getPlainTextName() + ": fome agora é " + value + "."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug speed &lt;jogador&gt; &lt;fator&gt;: multiplica o gasto de fome por
	 * atividade e o relógio do "sem comida" (ex.: 120 faz 10 min virarem 5 s). Não é salvo.
	 *
	 * @param context contexto do comando
	 * @return 1 se o JNPC tem cérebro, 0 se não
	 */
	private static int debugSpeed(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcBrain> brain = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT)).map(JnpcPlayer::brain);
		if (brain.isEmpty()) {
			return 0;
		}
		double factor = DoubleArgumentType.getDouble(context, VALUE_ARGUMENT);
		brain.get().hunger().setSpeed(factor);
		source.sendSuccess(() -> Component.literal("Fome do JNPC " + factor + "x mais rápida."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug starve &lt;jogador&gt;: o JNPC entra no "sem comida" agora, mesmo
	 * com comida no inventário (testar a patrulha, a parada e a saída).
	 *
	 * @param context contexto do comando
	 * @return 1 se começou agora, 0 se o JNPC não existe ou já estava sem comida
	 */
	private static int debugStarve(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcBrain> brain = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT)).map(JnpcPlayer::brain);
		if (brain.isEmpty()) {
			return 0;
		}
		if (brain.get().hunger().isStarving()) {
			source.sendFailure(Component.literal("Esse JNPC já está sem comida."));
			return 0;
		}
		brain.get().hunger().startStarving(brain.get());
		source.sendSuccess(() -> Component.literal("JNPC sem comida: patrulha " + IStillHereConfig.HUNGER_STARVING_PATROL_TIME.get()
				+ " min, para " + IStillHereConfig.HUNGER_STARVING_IDLE_TIME.get() + " min e sai."), true);
		return 1;
	}

	/**
	 * /istillhere debug huntcheck &lt;jogador&gt;: lista os animais perto do JNPC e diz, para cada um, se
	 * ele pode ser caçado ou por que não (as regras do HuntRules). Só para testes: não caça nada.
	 *
	 * @param context o contexto do comando
	 * @return quantos animais foram listados
	 */
	private static int debugHuntCheck(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		JnpcPlayer jnpc = found.get();
		// Mesmo raio da regra de cercado: os animais que o teste de saída alcançaria.
		int radius = IStillHereConfig.PATROL_PEN_RADIUS.get();
		List<Animal> animals = jnpc.level().getEntitiesOfClass(Animal.class, jnpc.getBoundingBox().inflate(radius), Animal::isAlive);
		source.sendSuccess(() -> Component.literal(animals.size() + " animal(is) a até " + radius + " blocos de "
				+ jnpc.getPlainTextName() + ":"), false);
		for (Animal animal : animals) {
			String problem = HuntRules.problem(animal);
			String line = "- " + animal.getType().getDescription().getString() + " em " + animal.blockPosition().toShortString()
					+ ": " + (problem == null ? "pode caçar" : problem);
			source.sendSuccess(() -> Component.literal(line), false);
		}
		return animals.size();
	}

	/**
	 * Executa /istillhere debug bag &lt;jogador&gt;: mostra o que está na bolsa de expedição do JNPC.
	 *
	 * @param context contexto do comando
	 * @return quantas pilhas há na bolsa
	 */
	private static int debugBag(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		ExpeditionBag bag = ExpeditionBag.of(found.get());
		source.sendSuccess(() -> Component.literal("Bolsa de " + found.get().getPlainTextName() + ": " + bag.items().size() + "/"
				+ IStillHereConfig.GATHER_BAG_SLOTS.get() + " espaços, " + bag.totalItems() + " itens, " + bag.xp() + " de XP"), false);
		for (ItemStack stack : bag.items()) {
			source.sendSuccess(() -> Component.literal("- " + stack.getCount() + "x " + stack.getHoverName().getString()), false);
		}
		String chest = ToDoListBook.findExpeditionChest(found.get())
				.map(pos -> pos.pos().toShortString() + " (" + pos.dimension().identifier() + ")")
				.orElse("nenhum");
		source.sendSuccess(() -> Component.literal("Baú de Expedição: " + chest), false);
		List<String> notices = found.get().getData(ModAttachments.OWNER_NOTICES.get());
		source.sendSuccess(() -> Component.literal("Avisos guardados para o Jogador: " + notices.size()), false);
		for (String notice : notices) {
			source.sendSuccess(() -> Component.literal("- " + notice), false);
		}
		return bag.items().size();
	}

	/**
	 * Executa /istillhere debug depositfail &lt;jogador&gt;: o próximo depósito do JNPC no Baú de
	 * Expedição falha de propósito (uma vez), para testar o aviso ao jogador e a troca de tarefa sem
	 * precisar trancar ou quebrar o baú.
	 *
	 * @param context contexto do comando
	 * @return 1 se o JNPC existe, 0 se não
	 */
	private static int debugDepositFail(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty() || found.get().brain() == null) {
			return 0;
		}
		found.get().brain().debugFailNextDeposit();
		source.sendSuccess(() -> Component.literal("O próximo depósito do JNPC de " + found.get().getPlainTextName() + " vai falhar."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug fillbag &lt;jogador&gt;: enche a bolsa do JNPC com pilhas de
	 * pedregulho e soma 50 de XP. Só para testar bolsa cheia, gravação e entrega (como um /give).
	 *
	 * @param context contexto do comando
	 * @return 1 se o JNPC existe, 0 se não
	 */
	private static int debugFillBag(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		JnpcPlayer jnpc = found.get();
		for (int i = 0; i < IStillHereConfig.GATHER_BAG_SLOTS.get(); i++) {
			ExpeditionBag.insert(jnpc, new ItemStack(Items.COBBLESTONE, Items.COBBLESTONE.getDefaultMaxStackSize()));
		}
		ExpeditionBag.addXp(jnpc, DEBUG_FILL_XP);
		ExpeditionBag bag = ExpeditionBag.of(jnpc);
		source.sendSuccess(() -> Component.literal("Bolsa cheia: " + bag.totalItems() + " itens, " + bag.xp() + " de XP."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug worktime &lt;jogador&gt; &lt;horas&gt;: muda o começo da sessão de trabalho
	 * do JNPC para N horas atrás (no relógio do mundo), para testar o rendimento decrescente sem esperar.
	 *
	 * @param context contexto do comando
	 * @return 1 se achou o JNPC
	 */
	private static int debugWorkTime(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		JnpcPlayer jnpc = found.get();
		double hours = DoubleArgumentType.getDouble(context, VALUE_ARGUMENT);
		long now = source.getServer().overworld().getGameTime();
		// 72000 ticks por hora (20 por segundo x 3600); nunca 0, que quer dizer "sem sessão".
		jnpc.setData(ModAttachments.WORK_SESSION_START.get(), Math.max(1L, now - (long) (hours * 72000.0)));
		int percent = WorkPace.percentOfPlayer(jnpc, now);
		source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
				"Sessão de %s: %.1f h; ritmo agora %d%% de um jogador.", jnpc.getPlainTextName(), hours, percent)), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug bagitem &lt;jogador&gt; "&lt;item&gt;" &lt;quantidade&gt;: põe itens na
	 * bolsa do JNPC (o JNPC não pega nada do chão, então este é o jeito de preparar um teste, como
	 * completar as mudas para o replantio de uma árvore 2x2). O id do item vai entre aspas por causa do
	 * ":". O que não couber fica de fora (avisado).
	 *
	 * @param context contexto do comando
	 * @return 1 se pôs algo
	 */
	private static int debugBagItem(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		String id = StringArgumentType.getString(context, ITEM_ARGUMENT);
		Identifier key = Identifier.tryParse(id);
		Optional<Item> item = key == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(key);
		if (item.isEmpty() || item.get() == Items.AIR) {
			source.sendFailure(Component.literal("Item desconhecido: " + id + "."));
			return 0;
		}
		int count = IntegerArgumentType.getInteger(context, COUNT_ARGUMENT);
		ItemStack stack = new ItemStack(item.get(), Math.min(count, item.get().getDefaultMaxStackSize()));
		int asked = stack.getCount();
		ExpeditionBag.insert(found.get(), stack); // insert diminui a pilha pelo que coube
		int added = asked - stack.getCount();
		source.sendSuccess(() -> Component.literal(added + "x " + id + " na bolsa de " + found.get().getPlainTextName() + "."), true);
		return added > 0 ? 1 : 0;
	}

	/**
	 * Executa /istillhere debug packitem &lt;jogador&gt; &lt;espaço&gt; "&lt;item&gt;" &lt;quantidade&gt;: põe itens
	 * dentro do item com inventário (uma mochila de outro mod) que está num espaço do inventário. Usa a
	 * mesma capability que o JNPC usa para comer de dentro da mochila (ContainerFood), então serve para
	 * preparar o teste sem abrir a mochila na mão. Mochilas como a Sophisticated Backpacks guardam o
	 * conteúdo fora do item, por isso o /give não basta.
	 *
	 * @param context contexto do comando
	 * @return 1 se pôs algo
	 * @throws CommandSyntaxException se o jogador não estiver online
	 */
	private static int debugPackItem(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = EntityArgument.getPlayer(context, PLAYER_ARGUMENT);
		int slot = IntegerArgumentType.getInteger(context, SLOT_ARGUMENT);
		String id = StringArgumentType.getString(context, ITEM_ARGUMENT);
		Identifier key = Identifier.tryParse(id);
		Optional<Item> item = key == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(key);
		if (item.isEmpty() || item.get() == Items.AIR) {
			source.sendFailure(Component.literal("Item desconhecido: " + id + "."));
			return 0;
		}
		if (player.getInventory().getItem(slot).isEmpty()) {
			source.sendFailure(Component.literal("O espaço " + slot + " está vazio."));
			return 0;
		}
		net.neoforged.neoforge.transfer.ResourceHandler<net.neoforged.neoforge.transfer.item.ItemResource> handler =
				net.neoforged.neoforge.transfer.access.ItemAccess.forPlayerSlot(player, slot)
						.getCapability(net.neoforged.neoforge.capabilities.Capabilities.Item.ITEM);
		if (handler == null) {
			source.sendFailure(Component.literal("O item do espaço " + slot + " não tem inventário."));
			return 0;
		}
		int count = IntegerArgumentType.getInteger(context, COUNT_ARGUMENT);
		int inserted;
		try (net.neoforged.neoforge.transfer.transaction.Transaction transaction =
				net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
			inserted = net.neoforged.neoforge.transfer.ResourceHandlerUtil.insertStacking(handler,
					net.neoforged.neoforge.transfer.item.ItemResource.of(item.get()), count, transaction);
			transaction.commit();
		}
		int added = inserted;
		// O número de espaços ajuda a ver uma mochila nunca aberta (0 espaços: o armazenamento ainda não existe).
		int size = handler.size();
		source.sendSuccess(() -> Component.literal(added + "x " + id + " dentro do item do espaço " + slot + " de "
				+ player.getPlainTextName() + " (o item tem " + size + " espaço(s))."), true);
		return added > 0 ? 1 : 0;
	}

	/**
	 * Executa /istillhere debug pillarblocks &lt;jogador&gt;: põe DEBUG_PILLAR_BLOCKS de terra na bolsa
	 * do JNPC, para testar a torre de blocos (etapa 9e) sem esperar ele juntar terra.
	 *
	 * @param context contexto do comando
	 * @return 1 se achou o JNPC
	 */
	private static int debugPillarBlocks(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		ItemStack dirt = new ItemStack(Items.DIRT, DEBUG_PILLAR_BLOCKS);
		ExpeditionBag.insert(found.get(), dirt);
		int added = DEBUG_PILLAR_BLOCKS - dirt.getCount();
		source.sendSuccess(() -> Component.literal(added + " de terra na bolsa (blocos de torre)."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug overflow &lt;jogador&gt;: cria um baú de sobra perto de um jogador
	 * real, com pilhas de pedregulho, para testar as regras do baú (só o jogador abre primeiro, ninguém
	 * quebra, some quando esvazia).
	 *
	 * @param context contexto do comando
	 * @return 1 se criou ao menos um baú
	 * @throws CommandSyntaxException se o jogador não estiver online
	 */
	private static int debugOverflow(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, PLAYER_ARGUMENT);
		List<ItemStack> stacks = new ArrayList<>();
		for (int i = 0; i < DEBUG_OVERFLOW_STACKS; i++) {
			stacks.add(new ItemStack(Items.COBBLESTONE, Items.COBBLESTONE.getDefaultMaxStackSize()));
		}
		List<BlockPos> chests = OverflowChests.place(player, stacks);
		context.getSource().sendSuccess(() -> Component.literal(chests.isEmpty()
				? "Sem lugar livre: as pilhas caíram aos pés de " + player.getPlainTextName() + "."
				: "Baú de sobra criado em " + chests.getFirst().toShortString() + "."), true);
		return chests.isEmpty() ? 0 : 1;
	}

	/**
	 * As ferramentas de teste: o item do jogo e o nome que ganha. São itens comuns (sem item novo no mod),
	 * só com três componentes a mais: nome, Eficiência V e "inquebrável".
	 */
	private static final List<Item> DEBUG_TOOLS = List.of(Items.IRON_PICKAXE, Items.IRON_AXE, Items.IRON_SHOVEL,
			Items.IRON_HOE, Items.SHEARS);

	/** O começo do nome das ferramentas de teste (é por ele que finite/infinite as reconhece). */
	private static final String DEBUG_TOOL_PREFIX = "Debug ";

	/** Nível de Eficiência das ferramentas de teste (o mesmo do machado usado nos testes até agora). */
	private static final int DEBUG_TOOL_EFFICIENCY = 5;

	/**
	 * Executa /istillhere debug tools &lt;jogador&gt;: dá ao jogador (ou ao JNPC) as ferramentas de teste.
	 *
	 * <p>COMPONENTES: desde a 1.20.5, um item guarda suas propriedades em "componentes" (nome, dano,
	 * encantamentos...). {@code UNBREAKABLE} faz o item nunca perder durabilidade (o jogo deixa de contar
	 * o desgaste, e {@code isDamageableItem} passa a dizer "não"). Como o mod sempre pergunta
	 * {@code isDamageableItem} antes de gastar ou punir durabilidade, a ferramenta vale em tudo.
	 *
	 * <p>O encantamento vem do registro do servidor (os encantamentos são dados, podem vir de datapack),
	 * por isso o {@code lookupOrThrow}.
	 *
	 * @param context contexto do comando
	 * @return quantas ferramentas foram entregues
	 * @throws CommandSyntaxException se o jogador não estiver online
	 */
	private static int debugTools(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, PLAYER_ARGUMENT);
		Holder<Enchantment> efficiency = player.level().registryAccess()
				.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY);
		int given = 0;
		for (Item item : DEBUG_TOOLS) {
			ItemStack stack = new ItemStack(item);
			stack.set(DataComponents.CUSTOM_NAME, Component.literal(DEBUG_TOOL_PREFIX + debugToolName(item)));
			stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
			stack.enchant(efficiency, DEBUG_TOOL_EFFICIENCY);
			// Inventário cheio: o que não coube cai no chão, aos pés do jogador (como o /give).
			if (!player.getInventory().add(stack)) {
				player.drop(stack, false);
			}
			given++;
		}
		int count = given;
		context.getSource().sendSuccess(() -> Component.literal(count + " ferramentas Debug entregues a "
				+ player.getPlainTextName() + " (inquebráveis)."), true);
		return count;
	}

	/**
	 * O nome em inglês da ferramenta (Pickaxe, Axe...), tirado do id do item: "iron_pickaxe" vira
	 * "Pickaxe" e "shears" vira "Shears".
	 *
	 * @param item o item
	 * @return o nome
	 */
	private static String debugToolName(Item item) {
		String path = BuiltInRegistries.ITEM.getKey(item).getPath();
		String last = path.substring(path.lastIndexOf('_') + 1);
		return Character.toUpperCase(last.charAt(0)) + last.substring(1);
	}

	/**
	 * Executa /istillhere debug tools &lt;jogador&gt; finite|infinite: tira ou devolve o "inquebrável" das
	 * ferramentas Debug do inventário (reconhecidas pelo nome). Use "finite" para testar algo que dependa
	 * da durabilidade (desgaste, ferramenta quase quebrada, punição da morte) e "infinite" para voltar.
	 *
	 * @param context     contexto do comando
	 * @param unbreakable {@code true} = inquebráveis; {@code false} = gastam como qualquer ferramenta
	 * @return quantas ferramentas mudaram
	 * @throws CommandSyntaxException se o jogador não estiver online
	 */
	private static int debugToolsUnbreakable(CommandContext<CommandSourceStack> context, boolean unbreakable)
			throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, PLAYER_ARGUMENT);
		int changed = 0;
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			Component name = stack.get(DataComponents.CUSTOM_NAME);
			if (name == null || !name.getString().startsWith(DEBUG_TOOL_PREFIX)) {
				continue;
			}
			if (unbreakable) {
				stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
			} else {
				stack.remove(DataComponents.UNBREAKABLE);
			}
			changed++;
		}
		int count = changed;
		context.getSource().sendSuccess(() -> Component.literal(count + " ferramenta(s) Debug de " + player.getPlainTextName()
				+ (unbreakable ? " agora inquebráveis." : " agora gastam durabilidade.")), true);
		return count;
	}

	/**
	 * Executa /istillhere debug sleep &lt;jogador&gt; &lt;x y z&gt; (teste da Fase 5, etapa 6): o jogador
	 * real deita na cama da posição, pelo mesmo método do clique na cama ({@code startSleepInBed}), com
	 * todas as conferências do jogo (noite, monstros perto, distância). Serve para testar pelo console que
	 * o JNPC não impede a noite de passar.
	 *
	 * @param context contexto do comando
	 * @return 1 se o jogador deitou, 0 se o jogo recusou (motivo na resposta)
	 * @throws CommandSyntaxException se o jogador não estiver online ou a posição não estiver carregada
	 */
	private static int debugSleep(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, PLAYER_ARGUMENT);
		BlockPos bed = BlockPosArgument.getLoadedBlockPos(context, player.level(), POSITION_ARGUMENT);
		// Either: "um ou outro". Esquerda = o motivo da recusa (não é noite, monstros perto...); direita = deitou.
		var result = player.startSleepInBed(bed);
		if (result.left().isPresent()) {
			context.getSource().sendFailure(Component.literal("O jogo recusou: " + result.left().get() + "."));
			return 0;
		}
		context.getSource().sendSuccess(() -> Component.literal(player.getPlainTextName() + " deitou na cama em "
				+ bed.toShortString() + "."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug tp &lt;jogador&gt; (&lt;x y z&gt; | here): põe o JNPC no lugar, na
	 * dimensão de quem digitou. Antes, desfaz a torre e a escada caracol (blocos de volta) e larga a
	 * luta, a fuga e o caminho, para ele recomeçar a tarefa dali. Só para JNPCs no mundo (um JNPC
	 * "longe" é só dados: chegue perto dele primeiro).
	 *
	 * <p>snapTo (e não teleportTo): o teleporte de jogador espera a confirmação de um cliente, que o
	 * JNPC não tem (o mesmo motivo da PillarClimb ao pôr o JNPC no chão).
	 *
	 * @param context contexto do comando
	 * @param target  para onde (centro do bloco, ou a posição de quem digitou)
	 * @return 1 se moveu, 0 se não
	 */
	private static int debugTp(CommandContext<CommandSourceStack> context, Vec3 target) {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty()) {
			return 0;
		}
		JnpcPlayer jnpc = found.get();
		if (jnpc.level() != source.getLevel()) {
			source.sendFailure(Component.literal(jnpc.getPlainTextName() + " está em outra dimensão (" + jnpc.level().dimension().identifier() + ")."));
			return 0;
		}
		JnpcBrain brain = jnpc.brain();
		if (brain != null) {
			brain.pillar().abort("teleporte de debug");
			brain.spiral().abort("teleporte de debug");
			brain.combat().clear();
			brain.navigator().stop();
		}
		jnpc.snapTo(target.x, target.y, target.z);
		jnpc.setDeltaMovement(Vec3.ZERO);
		jnpc.resetFallDistance();
		source.sendSuccess(() -> Component.literal(jnpc.getPlainTextName() + " trazido para "
				+ BlockPos.containing(target).toShortString() + "."), true);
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
	 * Executa /istillhere debug break &lt;jogador&gt; &lt;x y z&gt;: o JNPC quebra um bloco ao
	 * alcance do braço, pelo mesmo caminho de um jogador (BlockBreaker). O resultado final (quebrou,
	 * falhou e por quê) vai para o log do servidor, porque a quebra leva vários ticks.
	 *
	 * @param context contexto do comando
	 * @return 1 se começou, 0 se não
	 * @throws CommandSyntaxException se a posição estiver num chunk não carregado
	 */
	private static int debugBreak(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		Optional<JnpcPlayer> found = findJnpc(source, StringArgumentType.getString(context, PLAYER_ARGUMENT));
		if (found.isEmpty() || found.get().brain() == null) {
			return 0;
		}
		JnpcPlayer jnpc = found.get();
		// A posição é lida na dimensão do JNPC (o console sempre "está" no Overworld).
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, jnpc.level(), POSITION_ARGUMENT);
		String blockName = jnpc.level().getBlockState(pos).getBlock().getName().getString();
		String problem = jnpc.brain().debugBreak(pos);
		if (problem != null) {
			source.sendFailure(Component.literal("Não dá para quebrar " + blockName + ": " + problem + "."));
			return 0;
		}
		source.sendSuccess(() -> Component.literal("JNPC de " + jnpc.getPlainTextName() + " quebrando " + blockName
				+ " em " + pos.toShortString() + " (resultado no log)."), false);
		return 1;
	}

	/**
	 * Executa /istillhere debug setchest &lt;jogador&gt; &lt;x y z&gt;: grava o Baú de Expedição no
	 * To Do List do jogador (online ou JNPC), sem o Shift + botão direito, que precisa de alguém
	 * jogando. Confere se o bloco serve para guardar coisas (ExpeditionChest.storageProblem), mas não
	 * a tranca nem a proteção da área: o JNPC confere essas na hora do depósito.
	 *
	 * <p>O JNPC também está na lista de jogadores do servidor, então getPlayerByName acha os dois.
	 *
	 * @param context contexto do comando
	 * @return 1 se gravou, 0 se não
	 * @throws CommandSyntaxException se a posição estiver num chunk não carregado
	 */
	private static int debugSetChest(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		ServerPlayer player = source.getServer().getPlayerList().getPlayerByName(name);
		if (player == null) {
			source.sendFailure(Component.literal("Nenhum jogador ou JNPC online com o nome " + name + "."));
			return 0;
		}
		Optional<ItemStack> book = ToDoListBook.findOwnedBook(player);
		if (book.isEmpty()) {
			source.sendFailure(Component.literal(name + " não tem um To Do List próprio no inventário."));
			return 0;
		}
		// A posição é lida na dimensão do jogador (o console sempre "está" no Overworld).
		ServerLevel level = player.level();
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, level, POSITION_ARGUMENT);
		String problem = ExpeditionChest.storageProblem(level, pos);
		if (problem != null) {
			source.sendFailure(Component.literal("Não dá para usar " + pos.toShortString() + ": " + problem + "."));
			return 0;
		}
		ToDoListBook.setExpeditionChest(book.get(), GlobalPos.of(level.dimension(), pos.immutable()));
		source.sendSuccess(() -> Component.literal("Baú de Expedição de " + name + " gravado no livro: " + pos.toShortString() + "."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug farclock &lt;jogador&gt; &lt;minutos&gt; (teste da Fase 4, etapa 2): adianta o
	 * relógio de um JNPC "longe", como se ele estivesse longe há mais {@code minutos} minutos. Muda só
	 * a ficha (o começo da sessão e o fim previsto andam para trás); o cálculo de verdade acontece
	 * quando ele volta, quando o jogador entra ou quando a hora do fim chega.
	 *
	 * @param context o contexto do comando
	 * @return 1 se adiantou, 0 se o JNPC não está longe
	 */
	private static int debugFarClock(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		double minutes = DoubleArgumentType.getDouble(context, VALUE_ARGUMENT);
		JnpcSavedData data = JnpcSavedData.get(source.getServer());
		Optional<JnpcRecord> record = data.findByName(name);
		if (record.isEmpty() || !record.get().isFar()) {
			source.sendFailure(Component.literal("O JNPC de " + name + " não está longe (só dados)."));
			return 0;
		}
		long shift = (long) (minutes * 1200.0); // 1200 ticks = 1 minuto
		JnpcRecord far = record.get();
		// ARMADILHA: num mundo novo o relógio do mundo é pequeno e a conta pode ficar negativa; o fim
		// previsto fica em 1 (já passou) para não virar 0, que quer dizer "sem fim previsto".
		long endsAt = far.farEndsAt() > 0L ? Math.max(1L, far.farEndsAt() - shift) : 0L;
		// O fim do intervalo da caça (etapa 6b) também é um tick do relógio do mundo: anda junto, senão a
		// caça longe "esperaria" o intervalo de novo depois do adiantamento.
		long huntReadyAt = far.huntReadyAt() > 0L ? Math.max(1L, far.huntReadyAt() - shift) : 0L;
		data.put(far.withFar(far.farPos().orElseThrow(), far.farSince() - shift).withFarEndsAt(endsAt).withHuntReadyAt(huntReadyAt));
		source.sendSuccess(() -> Component.literal("Relógio longe de " + name + " adiantado em " + minutes + " min."), true);
		return 1;
	}

	/**
	 * Executa /istillhere debug risk &lt;jogador&gt; (teste da Fase 4, etapa 3): mostra o perigo da área
	 * da tarefa. JNPC no mundo: calcula agora (DangerScanner), sem gravar nada. JNPC longe ou viajando:
	 * mostra o perfil gravado na ficha quando ele saiu do mundo.
	 *
	 * @param context o contexto do comando
	 * @return 1 se mostrou um perfil, 0 se não há JNPC com esse nome
	 */
	private static int debugRisk(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		Optional<JnpcRecord> record = JnpcSavedData.get(source.getServer()).findByName(name);
		if (record.isEmpty()) {
			source.sendFailure(Component.literal("Não há JNPC de " + name + "."));
			return 0;
		}
		DangerProfile profile;
		String header;
		if (source.getServer().getPlayerList().getPlayer(record.get().uuid()) instanceof JnpcPlayer jnpc) {
			DangerScanner.Area area = DangerScanner.areaOf(jnpc, record.get().taskIndex());
			profile = DangerScanner.scan(jnpc, record.get().taskIndex());
			header = "Perigo calculado agora (" + area.what() + ", raio " + area.radius() + " em volta de "
					+ area.center().toShortString() + (area.surface() ? ", perto da superfície" : ", cubo inteiro") + "):";
			// Estruturas que o chunk do centro guarda (ajuda a conferir a área de dragão).
			java.util.List<String> structures = new java.util.ArrayList<>();
			net.minecraft.core.Registry<net.minecraft.world.level.levelgen.structure.Structure> registry =
					area.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
			for (net.minecraft.world.level.levelgen.structure.StructureStart start : area.level().structureManager()
					.startsForStructure(net.minecraft.world.level.ChunkPos.containing(area.center()), structure -> true)) {
				structures.add(registry.getKey(start.getStructure()) + " " + start.getBoundingBox());
			}
			String structureText = structures.isEmpty() ? "nenhuma" : String.join("; ", structures);
			source.sendSuccess(() -> Component.literal("  estruturas no chunk do centro: " + structureText), false);
		} else {
			profile = record.get().danger();
			header = "Perigo gravado na ficha quando o JNPC saiu do mundo:";
		}
		source.sendSuccess(() -> Component.literal(header), false);
		if (!profile.isKnown()) {
			source.sendSuccess(() -> Component.literal("  desconhecido (nenhum lugar da área estava carregado)"), false);
			return 1;
		}
		source.sendSuccess(() -> Component.literal("  " + profile.spots() + " lugares; chance por tentativa: dia "
				+ DangerProfile.percent(profile.total(false)) + ", noite " + DangerProfile.percent(profile.total(true))), false);
		if (profile.entries().isEmpty()) {
			source.sendSuccess(() -> Component.literal("  nenhum monstro pode aparecer aqui"), false);
		}
		if (profile.dragonShare() > 0.0F) {
			source.sendSuccess(() -> Component.literal("  área de dragão: " + DangerProfile.percent(profile.dragonShare())
					+ " dos lugares " + profile.dragonAreas().keySet() + " (lutas contra dragão longe, risk.dragon_encounters_per_hour)"), false);
		}
		for (DangerProfile.Entry entry : profile.entries()) {
			source.sendSuccess(() -> Component.literal("  " + entry.mob() + ": dia " + DangerProfile.percent(entry.day())
					+ ", noite " + DangerProfile.percent(entry.night())
					+ String.format(java.util.Locale.ROOT, ", grupo de %.1f", entry.group())), false);
		}
		return 1;
	}

	/**
	 * Executa /istillhere debug combat &lt;jogador&gt; &lt;minutos&gt; (teste da Fase 4, etapa 4): com o JNPC
	 * no mundo, calcula o perigo da área agora e simula {@code minutos} minutos longe (fome, comida e
	 * lutas esperadas), começando agora, SEM mudar nada no JNPC nem na ficha. Serve para nivelar os
	 * números da área {@code risk}. Os drops não são sorteados (só no cálculo de verdade).
	 *
	 * @param context o contexto do comando
	 * @param unknown {@code true} para simular "terras desconhecidas" (perigo desconhecido)
	 * @return 1 se simulou, 0 se o JNPC não está no mundo
	 */
	private static int debugCombat(CommandContext<CommandSourceStack> context, boolean unknown) {
		CommandSourceStack source = context.getSource();
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		double minutes = DoubleArgumentType.getDouble(context, VALUE_ARGUMENT);
		Optional<JnpcRecord> record = JnpcSavedData.get(source.getServer()).findByName(name);
		if (record.isEmpty() || !(source.getServer().getPlayerList().getPlayer(record.get().uuid()) instanceof JnpcPlayer jnpc)) {
			source.sendFailure(Component.literal("O JNPC de " + name + " não está no mundo."));
			return 0;
		}
		long now = source.getServer().overworld().getGameTime();
		// Uma ficha "de mentira" como se ele saísse agora: mesma conta da saída para longe.
		JnpcRecord far = record.get().withFar(net.minecraft.core.GlobalPos.of(jnpc.level().dimension(), jnpc.blockPosition()), now)
				.withDanger(unknown ? DangerProfile.UNKNOWN : DangerScanner.scan(jnpc, record.get().taskIndex()));
		FarClock.Result result = FarClock.simulate(jnpc, far, (long) (minutes * 1200.0), jnpc.level().getOverworldClockTime());
		FarCombat.Summary fights = result.fights();
		source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
				"Simulação de %.0f min de %s (perigo: %s): %d min calculados, vida %.1f, fome %d, comeu %d, fim: %s",
				minutes, name, fights.unknown() || !far.danger().isKnown() ? "terras desconhecidas" : "conhecido", result.simulatedTicks() / 1200L,
				result.health(), result.food(), result.totalEaten(), result.end())), false);
		source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
				"  %d luta(s), %.1f de dano tomado, %d golpe(s) da arma, %d tiro(s) de arco ou besta, desgaste de %d em cada peça de armadura, %d de XP",
				fights.fights(), fights.damage(), fights.attacks(), fights.shots(), fights.armorWear(), fights.xp())), false);
		source.sendSuccess(() -> Component.literal("  derrotados: " + fights.kills()
				+ (fights.dragons().isEmpty() ? "" : "; dragões derrotados (por estrutura): " + fights.dragons())
				+ (fights.killer() != null ? "; teria morrido para " + fights.killer() : "")), false);
		if (!fights.specials().isEmpty()) {
			source.sendSuccess(() -> Component.literal("  Apotheosis (elites e invasores): " + fights.specials()), false);
		}
		// Números de UMA luta contra cada monstro, com a arma e a armadura de agora. Não dependem do
		// sorteio: servem para comparar equipamentos (troque um item e rode de novo).
		FarCombat.Plan plan = FarCombat.plan(jnpc, far, jnpc.level().getOverworldClockTime());
		if (plan != null) {
			for (FarCombat.Foe foe : plan.foes()) {
				source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
						"  por luta contra %s: %d golpe(s), %.1f de dano tomado, desgaste %d por peça",
						foe.id(), foe.attacks(), foe.damage(), foe.armorWear())), false);
			}
			String apotheosis = plan.describeApotheosis();
			if (!apotheosis.isEmpty()) {
				source.sendSuccess(() -> Component.literal("  " + apotheosis), false);
			}
			String dragons = plan.describeDragons();
			if (!dragons.isEmpty()) {
				source.sendSuccess(() -> Component.literal("  " + dragons), false);
			}
		}
		return 1;
	}

	/**
	 * Executa /istillhere debug places &lt;jogador&gt; (Fase 5): os lugares desbloqueados para expedições
	 * (bioma ou estrutura, onde, perigo, dificuldade, recompensa, blocos, animais e baús) e a expedição em
	 * curso, e o tamanho do catálogo do mundo (terras desconhecidas). Lê o .dat de quem estiver no
	 * servidor (o jogador real ou o JNPC dele, no mundo).
	 *
	 * @param context contexto do comando
	 * @return 1 se achou o jogador, 0 se não
	 */
	private static int debugPlaces(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		String name = StringArgumentType.getString(context, PLAYER_ARGUMENT);
		ServerPlayer player = source.getServer().getPlayerList().getPlayerByName(name);
		if (player == null) {
			source.sendFailure(Component.literal(name + " não está no servidor (nem o JNPC dele no mundo)."));
			return 0;
		}
		java.util.List<dev.istillhere.data.ExpeditionPlace> places = dev.istillhere.jnpc.ExpeditionPlaces.all(player);
		source.sendSuccess(() -> Component.literal(name + ": " + places.size() + " lugar(es) desbloqueado(s) para expedições"), false);
		for (dev.istillhere.data.ExpeditionPlace place : places) {
			source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT, "  %s %s em %s: %s; %d tipo(s) de bloco, %d tipo(s) de animal, baús %s",
					place.kind(), dev.istillhere.jnpc.ExpeditionPlaces.describe(player, place), place.pos().pos().toShortString(),
					place.danger().summary(), place.blocks().size(), place.animals().size(), place.chests())), false);
		}
		dev.istillhere.jnpc.ExpeditionPlaces.state(player).ifPresentOrElse(
				state -> source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
						"  expedição em curso: linha %d, %s, destino %s, fase %s, %d min de trabalho feitos",
						state.line() + 1, (state.unknown() ? "terras desconhecidas: " : "")
								+ state.place().map(place -> place.id().toString()).orElse("sem lugar (catálogo vazio)"),
						state.destination().map(pos -> pos.pos().toShortString()).orElse("?"), state.phase(), state.worked() / 1200L)), false),
				() -> source.sendSuccess(() -> Component.literal("  nenhuma expedição em curso"), false));
		int catalog = dev.istillhere.data.ExpeditionCatalog.get(source.getServer()).size();
		source.sendSuccess(() -> Component.literal("Catálogo do mundo (terras desconhecidas): " + catalog + " lugar(es)"), false);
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
		// Fase 5, etapa 5: a fila (limite balance.max_jnpcs cheio), na ordem.
		Collection<JnpcRecord> queued = JnpcSavedData.get(server).queued();
		if (!queued.isEmpty()) {
			String names = String.join(", ", queued.stream().map(JnpcRecord::name).toList());
			source.sendSuccess(() -> Component.literal("Fila de JNPCs (" + queued.size() + "): " + names), false);
		}
		if (records.isEmpty()) {
			source.sendSuccess(() -> Component.literal("Nenhum JNPC ativo."), false);
			return 0;
		}
		source.sendSuccess(() -> Component.literal("JNPCs ativos: " + records.size() + " de " + IStillHereConfig.BALANCE_MAX_JNPCS.get()), false);
		long now = System.currentTimeMillis();
		for (JnpcRecord record : records) {
			ServerPlayer player = server.getPlayerList().getPlayer(record.uuid());
			long minutes = (now - record.createdAtMillis()) / 60_000L;
			String where = player instanceof JnpcPlayer jnpc
					? jnpc.blockPosition().toShortString() + " em " + jnpc.level().dimension().identifier()
							+ ", " + (jnpc.brain() != null ? jnpc.brain().describe() : "parado")
							+ ", bolsa " + ExpeditionBag.of(jnpc).items().size() + "/" + IStillHereConfig.GATHER_BAG_SLOTS.get()
							// Fase 5, etapa 4: ritmo de trabalho (eficiência e cansaço) e horas de sessão.
							+ String.format(java.util.Locale.ROOT, ", ritmo %d%% (sessão %.1f h)",
									WorkPace.percentOfPlayer(jnpc, server.overworld().getGameTime()),
									WorkPace.sessionTicks(jnpc, server.overworld().getGameTime()) / 72000.0)
							// Etapa 5: quanto falta para ir embora de vez por inatividade (servidor ligado).
							+ inactivityText(WorkPace.ticksUntilInactivity(
									WorkPace.sessionTicks(jnpc, server.overworld().getGameTime())))
							+ (record.pendingReplants().isEmpty() ? "" : ", " + record.pendingReplants().size() + " replantio(s) 2x2 esperando mudas")
							+ (jnpc.brain() != null && jnpc.brain().huntWaitMinutes() > 0
									? String.format(java.util.Locale.ROOT, ", próxima caça em %.1f min", jnpc.brain().huntWaitMinutes()) : "")
					: record.isTraveling()
							// Fora do mundo de propósito: reaparece na base quando a viagem acabar.
							? "viajando para casa (chega em " + Math.max(0L, (record.arrivalAtMillis() - now) / 1000L) + " s)"
					: record.isFar()
							// Fase 4: só dados, longe de todos os jogadores; volta quando alguém chegar perto.
							// Minutos pelo relógio do mundo (20 ticks por segundo, 1200 por minuto).
							? "longe, só dados, em " + record.farPos().orElseThrow().pos().toShortString() + " em "
									+ record.farPos().orElseThrow().dimension().identifier() + " há "
									+ Math.max(0L, (server.overworld().getGameTime() - record.farSince()) / 1200L) + " min"
									// Fim previsto pelo FarClock (fome ou bolsa cheia), em minutos de servidor ligado.
									+ (record.farEndsAt() > 0L
											? ", fim previsto em " + Math.max(0L, (record.farEndsAt() - server.overworld().getGameTime()) / 1200L) + " min"
											: ", sem fim previsto")
							// Ficha sem JNPC no mundo: não deveria acontecer; use /istillhere clear para limpar.
							: "registrado, mas fora do mundo";
			// Sem o UUID (pedido do usuário em 2026-12-07): o nome basta para os outros comandos.
			String line = "- " + record.name() + ": " + where + ", há " + minutes + " min";
			source.sendSuccess(() -> Component.literal(line), false);
		}
		return records.size();
	}

	/**
	 * Texto do /istillhere list para o tempo que falta até a saída por inatividade.
	 *
	 * @param ticks os ticks que faltam (Long.MAX_VALUE = regra desligada)
	 * @return o texto (vazio com a regra desligada)
	 */
	private static String inactivityText(long ticks) {
		if (ticks == Long.MAX_VALUE) {
			return "";
		}
		return String.format(java.util.Locale.ROOT, ", vai embora em %.1f h", ticks / 72000.0);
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
