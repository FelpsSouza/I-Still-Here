/*
 * ExpeditionPlaces.java: desbloqueio dos lugares de expedição e as contas de cada lugar (Fase 5).
 *
 * PEDIDO DO USUÁRIO (2026-12-07): uma tarefa nova no livro, "expedição <bioma|estrutura|desconhecida>".
 * Biomas e estruturas (dungeons, templos, vilas, ninhos de dragão, também os de outros mods) são
 * desbloqueados quando o JOGADOR REAL pisa neles. Cada lugar tem a sua dificuldade.
 *
 * O QUE ESTE ARQUIVO FAZ:
 *  1. DESBLOQUEIO (onPlayerTick): a cada expedition.check_seconds, olha o bioma e as estruturas onde
 *     cada jogador real está. Lugar novo = grava um ExpeditionPlace no .dat do jogador, com a "foto"
 *     do lugar (perigo, blocos, animais e baús fechados), tirada agora porque os chunks estão
 *     carregados. O jogador lê no chat que a região foi desbloqueada (o aviso pode ser desligado na
 *     config do cliente).
 *  2. BUSCA (find, nearest): acha os lugares que combinam com o texto do livro e o mais perto da base.
 *  3. CONTAS: a dificuldade do lugar (config expedition.place_difficulty) e a recompensa
 *     (dificuldade x (1 + expedition.danger_reward_bonus x perigo à noite)).
 *  4. FICHA DO TRABALHO (workProfile): o WorkProfile da expedição, que o FarWork usa longe.
 *  5. LOGIN DO DONO (onOwnerLogin): encerra a expedição e põe o jogador na base.
 *
 * REGISTROS DINÂMICOS: biomas e estruturas não são fixos no código do jogo: vêm dos dados do mundo e
 * dos datapacks (inclusive dos mods). Por isso são lidos por level.registryAccess(), e um mod de
 * biomas ou de estruturas funciona sem nenhum código a mais.
 *
 * CONEXÕES: registrado em IStillHere (evento de tick do jogador); usado pelo ToDoListBook (conferir o
 * livro), pelo ExpeditionBehavior (escolher o destino), pelo DangerScanner e pelo WorkScanner (perigo
 * e rendimento da ficha), pelo FarWork (baús) e pela FarSimulation (login do dono). Config: área
 * "expedition". Tags: i_still_here:jnpc_expedition_blocks (blocos), i_still_here:jnpc_expedition_ignored
 * (biomas e estruturas que não contam).
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.DangerProfile;
import dev.istillhere.data.ExpeditionCatalog;
import dev.istillhere.data.ExpeditionPlace;
import dev.istillhere.data.ExpeditionState;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.data.WorkProfile;
import dev.istillhere.task.HuntTarget;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Lugares de expedição: desbloqueio, busca e contas. Só métodos estáticos.
 */
public final class ExpeditionPlaces {

	/**
	 * Blocos que a expedição pode render (a "foto" do lugar conta só estes). Padrão: troncos e minérios
	 * (ver data/i_still_here/tags/block/jnpc_expedition_blocks.json). O host muda por datapack.
	 */
	public static final TagKey<Block> EXPEDITION_BLOCKS = TagKey.create(Registries.BLOCK,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_expedition_blocks"));

	/** Biomas que não são desbloqueados (tag de bioma, vazia por padrão). */
	public static final TagKey<Biome> IGNORED_BIOMES = TagKey.create(Registries.BIOME,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_expedition_ignored"));

	/** Estruturas que não são desbloqueadas (tag de estrutura, vazia por padrão). */
	public static final TagKey<Structure> IGNORED_STRUCTURES = TagKey.create(Registries.STRUCTURE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_expedition_ignored"));

	/** Chave do texto do aviso de desbloqueio (traduzido no cliente; o cliente pode escondê-lo). */
	public static final String UNLOCK_MESSAGE_KEY = "i_still_here.notice.expedition_unlocked";

	/** Texto do aviso se o cliente não tiver a tradução. %s = nome do lugar, %s = ID. */
	private static final String UNLOCK_FALLBACK = "Região desbloqueada para expedições: %s (%s).";

	/**
	 * Limite de chunks lidos ao procurar os baús de uma estrutura (uma estrutura enorme, como uma
	 * cidade de mod, não trava o servidor). 400 chunks = uma área de 20 x 20 chunks.
	 */
	private static final int MAX_CHEST_CHUNKS = 400;

	/**
	 * Quantos blocos abaixo da caixa da estrutura ainda se procuram baús.
	 *
	 * <p>ARMADILHA: a caixa que o jogo guarda para uma estrutura nem sempre cobre tudo o que ela
	 * construiu. Na pirâmide do deserto, a caixa vai do chão para cima, mas a sala dos baús fica uns
	 * 20 blocos abaixo (conferido em jogo: caixa a partir de y 64+, baús em y 52). Sem esta margem, a
	 * pirâmide sairia sem baús. 24 cobre a pirâmide com folga; aumente se outra estrutura (de mod)
	 * tiver salas mais fundas fora da caixa.
	 */
	private static final int CHEST_SEARCH_MARGIN_BELOW = 24;

	/**
	 * Raio (em chunks) em volta do jogador que precisa estar carregado antes de tirar a foto de um
	 * lugar. 2 chunks = 32 blocos, o suficiente para o expedition.scan_radius padrão (24).
	 */
	private static final int SNAPSHOT_CHUNK_RADIUS = 2;

	/** Ticks em uma hora (20 ticks por segundo). */
	private static final long TICKS_PER_HOUR = 72_000L;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private ExpeditionPlaces() {
	}

	// ------------------------------------------------------------------
	// 1. Desbloqueio
	// ------------------------------------------------------------------

	/**
	 * Evento de tick do jogador (NeoForge.EVENT_BUS): de tempos em tempos, desbloqueia o bioma e as
	 * estruturas onde o jogador real está.
	 *
	 * <p>Só jogadores reais (o JNPC não desbloqueia nada: "o jogador real pisa e desbloqueia") e fora do
	 * modo espectador (que atravessa tudo sem "estar" no lugar).
	 *
	 * @param event o evento (Post = depois do tick do jogador)
	 */
	public static void onPlayerTick(PlayerTickEvent.Post event) {
		if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof JnpcPlayer || player.isSpectator()) {
			return;
		}
		int interval = Math.max(10, (int) (IStillHereConfig.EXPEDITION_CHECK_SECONDS.get() * 20.0));
		if (player.tickCount % interval != 0) {
			return;
		}
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();
		// Bioma onde estão os pés do jogador. unwrapKey: o ID do bioma no registro (vazio = bioma sem nome).
		// A foto precisa dos chunks em volta carregados: logo depois de um teleporte (ou entrando no
		// servidor) só o chunk do jogador existe, e a foto sairia vazia (sem baús, sem blocos). Espera.
		if (!aroundLoaded(level, pos, SNAPSHOT_CHUNK_RADIUS)) {
			return;
		}
		Holder<Biome> biome = level.getBiome(pos);
		if (!biome.is(IGNORED_BIOMES)) {
			biome.unwrapKey().ifPresent(key -> unlock(player, ExpeditionPlace.BIOME, key.identifier(), null));
		}
		// Estruturas: as que o chunk do jogador guarda como "referência" (o mesmo que o DangerScanner usa
		// para as áreas de dragão). Conta se o jogador está DENTRO da caixa da estrutura.
		Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		for (StructureStart start : level.structureManager().startsForStructure(ChunkPos.containing(pos), structure -> true)) {
			if (!start.getBoundingBox().isInside(pos)) {
				continue;
			}
			Holder<Structure> holder = registry.wrapAsHolder(start.getStructure());
			Identifier id = registry.getKey(start.getStructure());
			if (id != null && !holder.is(IGNORED_STRUCTURES)) {
				unlock(player, ExpeditionPlace.STRUCTURE, id, start.getBoundingBox());
			}
		}
	}

	/**
	 * Diz se todos os chunks num quadrado em volta de um ponto já estão carregados (sem carregar nenhum).
	 *
	 * @param level  o mundo
	 * @param pos    o ponto
	 * @param radius o raio do quadrado, em chunks
	 * @return {@code true} se todos estão carregados
	 */
	private static boolean aroundLoaded(ServerLevel level, BlockPos pos, int radius) {
		int centerX = pos.getX() >> 4;
		int centerZ = pos.getZ() >> 4;
		for (int x = centerX - radius; x <= centerX + radius; x++) {
			for (int z = centerZ - radius; z <= centerZ + radius; z++) {
				if (level.getChunkSource().getChunkNow(x, z) == null) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * Apaga os lugares desbloqueados e a expedição em curso de um jogador (comando de debug, para testar
	 * o desbloqueio de novo).
	 *
	 * @param player o jogador ou o JNPC
	 */
	public static void clear(ServerPlayer player) {
		player.setData(ModAttachments.EXPEDITION_PLACES, List.of());
		player.setData(ModAttachments.EXPEDITION_STATE, ExpeditionState.NONE);
	}

	/**
	 * Grava um lugar novo, se ele ainda não é conhecido. Um bioma ou estrutura pode ter até
	 * expedition.places_per_region lugares, separados por pelo menos expedition.min_place_distance
	 * blocos (assim a expedição pode ir a uma floresta perto da base, e não só à primeira achada).
	 *
	 * @param player o jogador real
	 * @param kind   bioma ou estrutura
	 * @param id     o ID
	 * @param box    a caixa da estrutura (para os baús), ou {@code null} num bioma
	 */
	private static void unlock(ServerPlayer player, String kind, Identifier id, @Nullable BoundingBox box) {
		List<ExpeditionPlace> places = player.getData(ModAttachments.EXPEDITION_PLACES);
		GlobalPos here = GlobalPos.of(player.level().dimension(), player.blockPosition());
		int sameRegion = 0;
		double minDistance = IStillHereConfig.EXPEDITION_MIN_PLACE_DISTANCE.get();
		int perRegion = IStillHereConfig.EXPEDITION_PLACES_PER_REGION.get();
		boolean playerWants = true;
		for (ExpeditionPlace place : places) {
			if (!place.kind().equals(kind) || !place.id().equals(id)) {
				continue;
			}
			sameRegion++;
			if (place.pos().dimension().equals(here.dimension()) && place.pos().pos().closerThan(here.pos(), minDistance)) {
				playerWants = false; // já conhecido aqui perto
			}
		}
		boolean known = sameRegion > 0;
		if (sameRegion >= perRegion) {
			playerWants = false; // já tem lugares suficientes desta região
		}
		// O catálogo do mundo (terras desconhecidas) tem a própria lista: um lugar que este jogador já
		// conhecia pode ser novo para o catálogo (ex.: desbloqueado antes de o catálogo existir).
		ExpeditionCatalog catalog = ExpeditionCatalog.get(player.level().getServer());
		boolean catalogWants = catalog.wants(kind, id, here, minDistance, perRegion);
		if (!playerWants && !catalogWants) {
			return;
		}
		ExpeditionPlace place = snapshot(player, kind, id, box);
		if (catalogWants) {
			catalog.add(place, IStillHereConfig.EXPEDITION_CATALOG_MAX_PLACES.get());
		}
		if (!playerWants) {
			return;
		}
		List<ExpeditionPlace> updated = new ArrayList<>(places);
		updated.add(place);
		// Limite total: sai o mais antigo (o primeiro da lista).
		while (updated.size() > IStillHereConfig.EXPEDITION_MAX_PLACES.get()) {
			updated.removeFirst();
		}
		player.setData(ModAttachments.EXPEDITION_PLACES, List.copyOf(updated));
		IStillHere.LOGGER.info("{} unlocked expedition {} {} at {} ({}; {} block type(s), {} animal type(s), {} chest table(s))",
				player.getPlainTextName(), kind, id, here.pos().toShortString(), place.danger().summary(), place.blocks().size(),
				place.animals().size(), place.chests().size());
		if (!known) {
			// Só a primeira vez de cada região: um segundo lugar do mesmo bioma não precisa de aviso.
			Component name = kind.equals(ExpeditionPlace.BIOME)
					? Component.translatableWithFallback("biome." + id.getNamespace() + "." + id.getPath(), id.getPath())
					: Component.literal(id.getPath());
			player.sendSystemMessage(Component.translatableWithFallback(UNLOCK_MESSAGE_KEY, UNLOCK_FALLBACK, name, id.toString())
					.withStyle(ChatFormatting.GRAY));
		}
	}

	/**
	 * Tira a "foto" do lugar onde o jogador está: perigo, blocos de interesse, animais e (estrutura) os
	 * baús fechados. Só olha chunks já carregados (os do jogador); nada é carregado.
	 *
	 * @param player o jogador real
	 * @param kind   bioma ou estrutura
	 * @param id     o ID
	 * @param box    a caixa da estrutura, ou {@code null}
	 * @return o lugar
	 */
	private static ExpeditionPlace snapshot(ServerPlayer player, String kind, Identifier id, @Nullable BoundingBox box) {
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();
		int radius = IStillHereConfig.EXPEDITION_SCAN_RADIUS.get();
		// Ao ar livre, o perigo é olhado perto da superfície (como na patrulha); embaixo da terra (uma
		// dungeon, uma mina), no cubo inteiro.
		boolean surface = level.canSeeSky(pos);
		long seed = player.getUUID().getMostSignificantBits() ^ pos.asLong();
		DangerProfile danger = DangerScanner.scan(new DangerScanner.Area(level, pos, radius, surface, "expedição " + id), seed);
		List<WorkProfile.BlockCount> blocks = WorkScanner.scanBlocks(player, level, pos, radius, EXPEDITION_BLOCKS, false);
		List<WorkProfile.AnimalCount> animals = WorkScanner.scanAnimals(level, pos, HuntTarget.ANY, radius);
		List<WorkProfile.LootCount> chests = box == null ? List.of() : chestsIn(level, box);
		long now = level.getServer().overworld().getGameTime();
		return new ExpeditionPlace(kind, id, GlobalPos.of(level.dimension(), pos), now, danger, blocks, animals, chests, 0L);
	}

	/**
	 * Os baús ainda fechados dentro da caixa de uma estrutura, por loot table.
	 *
	 * <p>"Fechado": um baú de estrutura guarda o nome da loot table até ser aberto pela primeira vez
	 * (RandomizableContainer.getLootTable); aí o conteúdo é sorteado e o nome some. Vale para baús,
	 * barris, distribuidores, os de mods que usam o mesmo mecanismo do jogo e os baús do Lootr
	 * (ver {@link #lootTableOf}).
	 *
	 * @param level o mundo
	 * @param structureBox a caixa da estrutura (a busca desce CHEST_SEARCH_MARGIN_BELOW blocos além dela)
	 * @return um item por loot table
	 */
	private static List<WorkProfile.LootCount> chestsIn(ServerLevel level, BoundingBox structureBox) {
		// A caixa de busca: a da estrutura, esticada para baixo (ver CHEST_SEARCH_MARGIN_BELOW).
		BoundingBox box = new BoundingBox(structureBox.minX(), structureBox.minY() - CHEST_SEARCH_MARGIN_BELOW,
				structureBox.minZ(), structureBox.maxX(), structureBox.maxY(), structureBox.maxZ());
		Map<Identifier, Integer> counts = new HashMap<>();
		int chunks = 0;
		for (int chunkX = box.minX() >> 4; chunkX <= box.maxX() >> 4; chunkX++) {
			for (int chunkZ = box.minZ() >> 4; chunkZ <= box.maxZ() >> 4; chunkZ++) {
				if (++chunks > MAX_CHEST_CHUNKS) {
					break;
				}
				LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
				if (chunk == null) {
					continue; // não carregado: não é carregado só para isto
				}
				// ARMADILHA: um chunk recém-carregado guarda os baús numa lista "em espera" (só o NBT); o objeto
				// do baú só é montado quando alguém o pede (getBlockEntity). getBlockEntities() mostraria só os
				// já montados, e a foto sairia sem baús. getBlockEntitiesPos() traz os dois.
				for (BlockPos blockPos : chunk.getBlockEntitiesPos()) {
					if (!box.isInside(blockPos)) {
						continue;
					}
					ResourceKey<LootTable> table = lootTableOf(chunk.getBlockEntity(blockPos));
					if (table != null) {
						counts.merge(table.identifier(), 1, Integer::sum);
					}
				}
			}
		}
		List<WorkProfile.LootCount> result = new ArrayList<>();
		counts.forEach((table, count) -> result.add(new WorkProfile.LootCount(table, count)));
		result.sort(Comparator.comparing(entry -> entry.table().toString()));
		return result;
	}

	/**
	 * Nome do método do Lootr que devolve a loot table de um baú dele (interface ILootrData).
	 * Conferido no Lootr 1.23.38 para a 26.1.2; se o Lootr mudar o nome, os baús dele deixam de
	 * contar (sem erro) e só os baús comuns entram na foto.
	 */
	private static final String LOOTR_TABLE_METHOD = "getDataLootTable";

	/**
	 * Guarda, por classe de bloco com inventário, o método do Lootr achado (ou "nenhum"), para não
	 * procurar de novo a cada baú. A procura por reflexão (olhar os métodos de uma classe enquanto o
	 * jogo roda) é lenta, e uma estrutura pode ter dezenas de baús.
	 */
	private static final Map<Class<?>, Optional<Method>> LOOTR_METHODS = new ConcurrentHashMap<>();

	/**
	 * A loot table ainda não sorteada de um bloco com inventário, ou null se não houver.
	 *
	 * <p>Dois casos:
	 * <ul>
	 *   <li><b>Baú comum</b> (do jogo ou de mods que usam o mesmo mecanismo): RandomizableContainer
	 *       guarda o nome da tabela até a primeira abertura.</li>
	 *   <li><b>Baú do Lootr</b>: o Lootr troca os baús das estruturas pelos dele (bloco
	 *       {@code lootr:chest}). Cada jogador tem o próprio loot, então o campo do jogo fica vazio e a
	 *       tabela fica num campo do Lootr, lido pelo método {@link #LOOTR_TABLE_METHOD}. O Lootr não
	 *       é dependência do mod (pode não estar instalado), por isso o método é chamado por reflexão:
	 *       sem o Lootr, ele simplesmente não é achado.</li>
	 * </ul>
	 *
	 * @param blockEntity o bloco com dados extras (pode ser null)
	 * @return a chave da loot table, ou null
	 */
	@Nullable
	@SuppressWarnings("unchecked")
	private static ResourceKey<LootTable> lootTableOf(@Nullable BlockEntity blockEntity) {
		if (blockEntity == null) {
			return null;
		}
		if (blockEntity instanceof RandomizableContainer container && container.getLootTable() != null) {
			return container.getLootTable();
		}
		Optional<Method> method = LOOTR_METHODS.computeIfAbsent(blockEntity.getClass(), type -> {
			try {
				Method found = type.getMethod(LOOTR_TABLE_METHOD);
				return ResourceKey.class.isAssignableFrom(found.getReturnType()) ? Optional.of(found) : Optional.empty();
			} catch (NoSuchMethodException | SecurityException e) {
				return Optional.empty();
			}
		});
		if (method.isEmpty()) {
			return null;
		}
		try {
			return (ResourceKey<LootTable>) method.get().invoke(blockEntity);
		} catch (ReflectiveOperationException | RuntimeException e) {
			// Um baú com dados estranhos não pode derrubar a foto do lugar inteiro: só não conta.
			IStillHere.LOGGER.debug("Could not read the Lootr loot table at {}", blockEntity.getBlockPos(), e);
			return null;
		}
	}

	// ------------------------------------------------------------------
	// 2. Busca
	// ------------------------------------------------------------------

	/**
	 * Os lugares desbloqueados que combinam com o texto do livro: o ID inteiro
	 * ("minecraft:dark_forest") ou só a parte depois dos dois pontos ("dark_forest").
	 *
	 * @param player o jogador ou o JNPC (mesmo .dat)
	 * @param target o alvo da tarefa (ver JnpcTask.Expedition)
	 * @return os lugares (vazio = não desbloqueado)
	 */
	public static List<ExpeditionPlace> find(ServerPlayer player, String target) {
		List<ExpeditionPlace> result = new ArrayList<>();
		for (ExpeditionPlace place : player.getData(ModAttachments.EXPEDITION_PLACES)) {
			if (matches(place.id(), target)) {
				result.add(place);
			}
		}
		return result;
	}

	/**
	 * Diz se um ID combina com o texto do livro.
	 *
	 * @param id     o ID
	 * @param target o texto
	 * @return {@code true} se combina
	 */
	private static boolean matches(Identifier id, String target) {
		return id.toString().equals(target) || id.getPath().equals(target);
	}

	/**
	 * Diz se existe no servidor algum bioma ou estrutura com esse nome (desbloqueado ou não). Serve para
	 * a mensagem do livro: "não existe" é diferente de "ainda não desbloqueado".
	 *
	 * @param level  um mundo do servidor (os registros são os mesmos em todos)
	 * @param target o texto
	 * @return {@code true} se existe
	 */
	public static boolean exists(ServerLevel level, String target) {
		for (Identifier id : level.registryAccess().lookupOrThrow(Registries.BIOME).keySet()) {
			if (matches(id, target)) {
				return true;
			}
		}
		for (Identifier id : level.registryAccess().lookupOrThrow(Registries.STRUCTURE).keySet()) {
			if (matches(id, target)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * O lugar mais perto da base (decisão do usuário: "o lugar exato que o jogador pisou, o mais perto
	 * da base entre os gravados"). Em outra dimensão, a distância é convertida pela escala dela (1 bloco
	 * no Nether vale 8 no Overworld), como na viagem para casa.
	 *
	 * @param player o JNPC
	 * @param places os lugares candidatos (não vazio)
	 * @return o mais perto
	 */
	public static ExpeditionPlace nearest(ServerPlayer player, List<ExpeditionPlace> places) {
		HomePoint home = HomePoint.of(player);
		ExpeditionPlace best = places.getFirst();
		double bestDistance = Double.MAX_VALUE;
		for (ExpeditionPlace place : places) {
			ServerLevel level = player.level().getServer().getLevel(place.pos().dimension());
			if (level == null) {
				continue; // dimensão que não existe mais (mod removido)
			}
			double distance = distance(home, level, place.pos().pos());
			if (distance < bestDistance) {
				bestDistance = distance;
				best = place;
			}
		}
		return best;
	}

	/**
	 * Distância horizontal entre a base e um ponto, na escala da dimensão da base.
	 *
	 * @param home  a base
	 * @param level a dimensão do ponto
	 * @param pos   o ponto
	 * @return a distância em blocos
	 */
	static double distance(HomePoint home, ServerLevel level, BlockPos pos) {
		double scale = DimensionType.getTeleportationScale(level.dimensionType(), home.level().dimensionType());
		double dx = pos.getX() * scale - home.position().x;
		double dz = pos.getZ() * scale - home.position().z;
		return Math.sqrt(dx * dx + dz * dz);
	}

	/**
	 * Sorteia o lugar de uma expedição às terras desconhecidas, do catálogo do mundo (ExpeditionCatalog):
	 * qualquer lugar que algum jogador já desbloqueou, de preferência uma região que o dono do JNPC ainda
	 * não desbloqueou (ver ExpeditionCatalog.random).
	 * Só lugares já gerados pelo jogo entram no catálogo (decisão do usuário): nenhum chunk é criado.
	 *
	 * @param player o JNPC
	 * @return o lugar, ou vazio se ninguém desbloqueou lugar algum ainda (aí vale o ponto sorteado de
	 *         {@link #unknownDestination})
	 */
	public static Optional<ExpeditionPlace> pickUnknown(ServerPlayer player) {
		return ExpeditionCatalog.get(player.level().getServer()).random(player.getRandom(),
				player.getData(ModAttachments.EXPEDITION_PLACES));
	}

	/**
	 * Destino de uma expedição às terras desconhecidas quando o catálogo do mundo está vazio:
	 * expedition.unknown_distance blocos da base,
	 * numa direção sorteada, na dimensão da base. A altura é só um palpite (a da base): ao nascer ali,
	 * o JnpcManager procura o chão (ver JnpcManager.spawn).
	 *
	 * @param player o JNPC
	 * @return o destino
	 */
	public static GlobalPos unknownDestination(ServerPlayer player) {
		HomePoint home = HomePoint.of(player);
		double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
		int distance = IStillHereConfig.EXPEDITION_UNKNOWN_DISTANCE.get();
		BlockPos pos = BlockPos.containing(home.position().x + Math.cos(angle) * distance, home.position().y,
				home.position().z + Math.sin(angle) * distance);
		return GlobalPos.of(home.level().dimension(), pos);
	}

	// ------------------------------------------------------------------
	// 3. Contas do lugar
	// ------------------------------------------------------------------

	/**
	 * A dificuldade própria do lugar, da config expedition.place_difficulty ("id=valor" ou
	 * "#tag=valor"). Se mais de uma entrada combina, vale a maior. Sem entrada, 1.
	 *
	 * @param level um mundo do servidor (registros)
	 * @param place o lugar
	 * @return a dificuldade (maior que 0)
	 */
	public static float difficulty(ServerLevel level, ExpeditionPlace place) {
		float result = 0.0F;
		for (String entry : IStillHereConfig.EXPEDITION_PLACE_DIFFICULTY.get()) {
			int equals = entry.lastIndexOf('=');
			if (equals <= 0) {
				continue;
			}
			String key = entry.substring(0, equals).trim();
			float value;
			try {
				value = Float.parseFloat(entry.substring(equals + 1).trim());
			} catch (NumberFormatException e) {
				continue; // entrada mal escrita: ignorada (o host vê o valor no /istillhere expedition)
			}
			if (value > 0.0F && entryMatches(level, place, key)) {
				result = Math.max(result, value);
			}
		}
		return result > 0.0F ? result : 1.0F;
	}

	/**
	 * Diz se uma chave da config ("id" ou "#tag") combina com o lugar.
	 *
	 * @param level o mundo (registros)
	 * @param place o lugar
	 * @param key   a chave
	 * @return {@code true} se combina
	 */
	private static boolean entryMatches(ServerLevel level, ExpeditionPlace place, String key) {
		boolean isTag = key.startsWith("#");
		Identifier id = Identifier.tryParse(isTag ? key.substring(1) : key);
		if (id == null) {
			return false;
		}
		if (!isTag) {
			return id.equals(place.id());
		}
		if (place.isStructure()) {
			Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
			return registry.get(place.id()).map(holder -> holder.is(TagKey.create(Registries.STRUCTURE, id))).orElse(false);
		}
		Registry<Biome> registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
		return registry.get(place.id()).map(holder -> holder.is(TagKey.create(Registries.BIOME, id))).orElse(false);
	}

	/**
	 * O fator de recompensa do lugar (decisão do usuário: "dificuldade = perigo calculado + multiplicador
	 * do lugar; mais perigo, mais recompensa"): dificuldade x (1 + expedition.danger_reward_bonus x
	 * perigo à noite). Ex.: dificuldade 1, perigo à noite de 12,5% e bônus 4 → x1,5.
	 *
	 * @param place      o lugar
	 * @param difficulty a dificuldade do lugar
	 * @return o fator (pelo menos 1 x a dificuldade)
	 */
	public static float reward(ExpeditionPlace place, float difficulty) {
		double bonus = IStillHereConfig.EXPEDITION_DANGER_REWARD_BONUS.get() * place.danger().total(true);
		return (float) (difficulty * (1.0 + bonus));
	}

	// ------------------------------------------------------------------
	// 4. Ficha do trabalho e perigo
	// ------------------------------------------------------------------

	/**
	 * O rendimento possível da expedição em curso (WorkScanner.scan chama isto para a linha
	 * "expedição"): blocos, animais e, se já liberados (expedition.loot_cooldown_hours), os baús, com a
	 * dificuldade e a recompensa do lugar. Terras desconhecidas com lugar sorteado do catálogo: o mesmo,
	 * vezes expedition.unknown_difficulty_multiplier e expedition.unknown_reward_multiplier. Terras
	 * desconhecidas sem lugar (catálogo vazio): nada anotado além da linha (as lutas de lá já rendem em
	 * dobro, risk.unknown_reward_multiplier).
	 *
	 * @param player o JNPC
	 * @param line   a linha do livro
	 * @return a anotação
	 */
	public static WorkProfile workProfile(ServerPlayer player, int line) {
		ExpeditionState state = player.getData(ModAttachments.EXPEDITION_STATE);
		if (!state.active() || state.line() != line || state.place().isEmpty()) {
			return new WorkProfile(line, List.of(), List.of());
		}
		ExpeditionPlace place = current(player, state);
		float difficulty = difficulty(player.level(), place);
		float reward = reward(place, difficulty);
		if (state.unknown()) {
			// Terras desconhecidas: o JNPC não conhece o lugar sorteado. Mais lutas e mais recompensa, por
			// cima das contas normais do lugar.
			difficulty *= IStillHereConfig.EXPEDITION_UNKNOWN_DIFFICULTY.get().floatValue();
			reward *= IStillHereConfig.EXPEDITION_UNKNOWN_REWARD.get().floatValue();
		}
		long now = player.level().getServer().overworld().getGameTime();
		List<WorkProfile.LootCount> chests = place.lootReadyAt() <= now ? place.chests() : List.of();
		return new WorkProfile(line, place.blocks(), place.animals(), chests, difficulty, reward);
	}

	/**
	 * O perigo da expedição em curso, para a ficha (DangerScanner chama isto para a linha "expedição"):
	 * o da foto do lugar; nas terras desconhecidas, desconhecido (sorteado pela dificuldade do mundo).
	 *
	 * @param player o JNPC
	 * @param line   a linha do livro
	 * @return o perigo, ou {@code null} se o JNPC já está no lugar (aí vale olhar em volta dele de verdade)
	 */
	public static @Nullable DangerProfile danger(ServerPlayer player, int line) {
		ExpeditionState state = player.getData(ModAttachments.EXPEDITION_STATE);
		if (!state.active() || state.line() != line) {
			return DangerProfile.UNKNOWN;
		}
		if (state.destination().isPresent() && atDestination(player, state.destination().get())) {
			return null;
		}
		return state.place().map(ExpeditionPlace::danger).orElse(DangerProfile.UNKNOWN);
	}

	/**
	 * Diz se o JNPC está no lugar da expedição (mesma dimensão, a menos de expedition.scan_radius blocos).
	 *
	 * @param player      o JNPC
	 * @param destination o destino
	 * @return {@code true} se está lá
	 */
	public static boolean atDestination(ServerPlayer player, GlobalPos destination) {
		return player.level().dimension().equals(destination.dimension())
				&& player.blockPosition().closerThan(destination.pos(), IStillHereConfig.EXPEDITION_SCAN_RADIUS.get() * 2.0);
	}

	/**
	 * A versão gravada agora do lugar da expedição (a cópia guardada no andamento pode estar velha: a
	 * hora dos baús muda depois de uma sessão longe). Terras desconhecidas: a do catálogo do mundo; senão,
	 * a da lista do jogador.
	 *
	 * @param player o jogador ou o JNPC
	 * @param state  o andamento (com lugar)
	 * @return a versão atual (ou a própria cópia, se o lugar saiu da lista)
	 */
	private static ExpeditionPlace current(ServerPlayer player, ExpeditionState state) {
		ExpeditionPlace place = state.place().orElseThrow();
		if (state.unknown()) {
			return ExpeditionCatalog.get(player.level().getServer()).current(place);
		}
		for (ExpeditionPlace known : player.getData(ModAttachments.EXPEDITION_PLACES)) {
			if (known.kind().equals(place.kind()) && known.id().equals(place.id()) && known.pos().equals(place.pos())) {
				return known;
			}
		}
		return place;
	}

	/**
	 * Marca que os baús do lugar da expedição em curso renderam: só rendem de novo depois de
	 * expedition.loot_cooldown_hours (o freio anti-farm, porque os baús de verdade continuam no mundo).
	 * A hora fica na lista do jogador ou, nas terras desconhecidas, no catálogo do mundo.
	 *
	 * @param player o JNPC ou o jogador
	 */
	public static void markLootUsed(ServerPlayer player) {
		ExpeditionState state = player.getData(ModAttachments.EXPEDITION_STATE);
		if (state.place().isEmpty()) {
			return;
		}
		ExpeditionPlace used = state.place().get();
		long readyAt = player.level().getServer().overworld().getGameTime()
				+ (long) (IStillHereConfig.EXPEDITION_LOOT_COOLDOWN_HOURS.get() * TICKS_PER_HOUR);
		if (state.unknown()) {
			// Lugar do catálogo do mundo: a hora dos baús fica lá (o dono não tem este lugar na lista).
			ExpeditionCatalog.get(player.level().getServer()).markLootUsed(used, readyAt);
			return;
		}
		List<ExpeditionPlace> updated = new ArrayList<>();
		for (ExpeditionPlace known : player.getData(ModAttachments.EXPEDITION_PLACES)) {
			boolean same = known.kind().equals(used.kind()) && known.id().equals(used.id()) && known.pos().equals(used.pos());
			updated.add(same ? known.withLootReadyAt(readyAt) : known);
		}
		player.setData(ModAttachments.EXPEDITION_PLACES, List.copyOf(updated));
	}

	/**
	 * Junta o tempo de trabalho de uma sessão longe ao total da expedição em curso (a expedição pode ter
	 * várias sessões: um jogador passou perto do lugar e o JNPC voltou ao mundo por um tempo).
	 *
	 * @param player o JNPC
	 * @param ticks  ticks de trabalho da sessão
	 * @param done   {@code true} se o trabalho acabou (FarClock: End.EXPEDITION_DONE)
	 */
	public static void addWork(ServerPlayer player, long ticks, boolean done) {
		ExpeditionState state = player.getData(ModAttachments.EXPEDITION_STATE);
		if (!state.active() || state.phase() != ExpeditionState.Phase.GOING) {
			return;
		}
		ExpeditionState updated = state.withWorked(state.worked() + Math.max(0L, ticks));
		player.setData(ModAttachments.EXPEDITION_STATE, done ? updated.withPhase(ExpeditionState.Phase.DONE) : updated);
	}

	/**
	 * Quantos ticks de trabalho ainda faltam na expedição em curso (FarClock usa para saber quando ela
	 * acaba).
	 *
	 * @param player o JNPC ou o jogador
	 * @param line   a linha do livro que o FarClock está contando
	 * @return os ticks que faltam
	 */
	public static long workLeft(ServerPlayer player, int line) {
		long total = (long) (IStillHereConfig.EXPEDITION_WORK_MINUTES.get() * 1200.0);
		ExpeditionState state = player.getData(ModAttachments.EXPEDITION_STATE);
		long worked = state.active() && state.line() == line ? state.worked() : 0L;
		return Math.max(0L, total - worked);
	}

	// ------------------------------------------------------------------
	// 5. Login do dono e textos
	// ------------------------------------------------------------------

	/**
	 * O dono entrou com uma expedição em curso: ela acaba e ele vai para a base (o .dat diz que ele está
	 * no lugar da expedição, que pode estar a mil blocos ou nas terras desconhecidas). Se o JNPC já
	 * voltava para casa, o .dat já está na base.
	 *
	 * @param player o jogador que entrou
	 */
	public static void onOwnerLogin(ServerPlayer player) {
		ExpeditionState state = player.getData(ModAttachments.EXPEDITION_STATE);
		if (!state.active()) {
			return;
		}
		player.setData(ModAttachments.EXPEDITION_STATE, ExpeditionState.NONE);
		if (state.phase() != ExpeditionState.Phase.RETURNING) {
			JnpcDeath.sendHome(player);
			IStillHere.LOGGER.info("{} logged in during an expedition: sent home", player.getPlainTextName());
		}
	}

	/**
	 * Texto curto de um lugar para o jogador (resumo do livro e comandos), ex.:
	 * {@code minecraft:dark_forest, 312 blocos da base, dificuldade x1,0, recompensa x1,4}.
	 *
	 * @param player o jogador
	 * @param place  o lugar
	 * @return o texto
	 */
	public static String describe(ServerPlayer player, ExpeditionPlace place) {
		float difficulty = difficulty(player.level(), place);
		ServerLevel level = player.level().getServer().getLevel(place.pos().dimension());
		String where = level == null ? "dimensão removida"
				: (long) distance(HomePoint.of(player), level, place.pos().pos()) + " blocos da base";
		return String.format(Locale.ROOT, "%s, %s, perigo à noite %s, dificuldade x%.1f, recompensa x%.1f", place.id(), where,
				DangerProfile.percent(place.danger().total(true)), difficulty, reward(place, difficulty));
	}

	/**
	 * Os lugares desbloqueados de um jogador, para o comando de debug.
	 *
	 * @param player o jogador ou o JNPC
	 * @return a lista
	 */
	public static List<ExpeditionPlace> all(ServerPlayer player) {
		return player.getData(ModAttachments.EXPEDITION_PLACES);
	}

	/**
	 * O andamento da expedição, para o comando de debug.
	 *
	 * @param player o jogador ou o JNPC
	 * @return o andamento (ou vazio)
	 */
	public static Optional<ExpeditionState> state(ServerPlayer player) {
		ExpeditionState state = player.getData(ModAttachments.EXPEDITION_STATE);
		return state.active() ? Optional.of(state) : Optional.empty();
	}
}
