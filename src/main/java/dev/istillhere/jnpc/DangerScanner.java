/*
 * DangerScanner.java: calcula o "perigo da área" de um JNPC (Fase 4, etapa 3).
 *
 * Quando o JNPC sai do mundo para virar "só dados" (FarSimulation.goFar, o desligamento do servidor
 * em JnpcManager e o começo da viagem para casa), o mod olha UMA VEZ a área da tarefa dele e anota
 * quais monstros poderiam aparecer ali, com que chance de dia e de noite. O resultado vai para a
 * ficha (DangerProfile no JnpcRecord). Longe, os chunks não estão carregados e não dá para olhar o
 * mundo: a etapa 4 (combate esperado) usa só esses números.
 *
 * COMO O JOGO CRIA MONSTROS (NaturalSpawner, conferido nos fontes da 26.1.2), resumido:
 *  1. sorteia um lugar perto de um jogador;
 *  2. pega a lista de monstros daquele lugar: a do bioma, ou a da fortaleza do Nether se o lugar é
 *     de tijolo do Nether dentro de uma; mods podem mudar a lista (evento PotentialSpawns do NeoForge);
 *  3. sorteia um monstro da lista pelo "peso" (mais peso = mais chance);
 *  4. confere se ele cabe ali: chão certo, espaço livre, regras do próprio monstro e LUZ (monstros
 *     comuns só nascem no escuro).
 * Este arquivo faz a mesma conta, só que em vez de sortear UMA vez ele calcula a CHANCE de cada
 * monstro, olhando {@link #SPOTS} lugares da área.
 *
 * O PROBLEMA DA LUZ: a regra de luz depende da hora (de noite o céu escurece). Para ter "dia" e
 * "noite" na mesma conta, as regras de cada monstro são conferidas como se fossem de um spawner de
 * desafio (TRIAL_SPAWNER, o único motivo de criação que o jogo deixa ignorar a luz), e a chance da luz
 * é calculada aqui com a fórmula de Monster.isDarkEnoughToSpawn, duas vezes: céu de meio-dia e céu de
 * meia-noite. Monstros que têm regras próprias de criação (slime, blaze, os do Nether...) ficam na
 * tag "i_still_here:jnpc_risk_own_rules": eles são conferidos com as regras normais (NATURAL) e sem a
 * fórmula da luz. Ver o Javadoc das tags abaixo.
 *
 * CONEXÕES: chamado por FarSimulation, JnpcManager e IStillHereCommand (debug risk); lê o livro com
 * ToDoListBook.readTasksQuietly (como o FarClock) e a base com HomePoint.
 */
package dev.istillhere.jnpc;

import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.IStillHere;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.data.DangerProfile;
import dev.istillhere.task.JnpcTask;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride;
import net.neoforged.neoforge.event.EventHooks;

/**
 * Cálculo do perigo da área da tarefa de um JNPC. Só métodos estáticos.
 */
public final class DangerScanner {

	/**
	 * TAG: uma lista com nome, guardada em arquivo JSON de datapack, que o host pode mudar sem mexer
	 * no código. Esta lista ("data/i_still_here/tags/entity_type/jnpc_risk_ignored.json") tem os
	 * monstros que NÃO contam no perigo: chefes e monstros que só aparecem em situações especiais
	 * (wither, dragão, warden, guardião ancião). Eles ainda ocupam espaço no sorteio da lista do
	 * bioma (o jogo os sortearia), mas não viram perigo.
	 */
	public static final TagKey<EntityType<?>> IGNORED = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_risk_ignored"));

	/**
	 * Monstros conferidos com as regras normais de criação (motivo NATURAL), sem a fórmula de luz deste
	 * arquivo ("jnpc_risk_own_rules.json"). Servem para quem NÃO usa a regra de escuro comum:
	 * <ul>
	 *   <li>blaze, ghast, cubo de magma, piglin, piglin zumbi, hoglin: nascem com qualquer luz
	 *       (conferido em SpawnPlacements e nas regras de cada um);</li>
	 *   <li>slime: tem regra própria (só em "chunks de slime" no subsolo, ou no pântano conforme a lua);
	 *       como spawner ele passaria em qualquer lugar, e o slime está na lista de quase todo bioma.</li>
	 * </ul>
	 * ARMADILHA: para estes, a luz do momento (dia ou noite AGORA) entra na conta do próprio monstro;
	 * por isso "dia" e "noite" podem sair iguais para eles. Mobs de outros mods com regra própria podem
	 * ser adicionados a esta tag pelo host.
	 */
	public static final TagKey<EntityType<?>> OWN_RULES = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_risk_own_rules"));

	/**
	 * Quantos lugares da área entram na conta. Mais lugares = número mais estável, mas conta mais
	 * demorada (a conta roda uma vez por saída para longe). 32 fica bem abaixo de 1 ms por monstro.
	 */
	private static final int SPOTS = 32;

	/**
	 * Patrulha e caça andam na superfície perto da altura da base: o lugar é procurado de
	 * {@code PATROL_HEIGHT} blocos acima da base (ou do topo do terreno, o que for mais baixo) até
	 * {@code PATROL_HEIGHT} abaixo. Assim uma base subterrânea olha o subsolo, e não o céu acima dela.
	 */
	private static final int PATROL_HEIGHT = 16; // era 8; dobrado a pedido do usuário (2026-12-06)

	/**
	 * "Escurecimento do céu" (skyDarken) usado no cálculo da luz. O jogo calcula 15 menos a luz do céu
	 * da dimensão (Level.updateSkyBrightness): 0 ao meio-dia e 11 à meia-noite no Overworld (luz do céu
	 * 4). Dimensões sem céu (Nether, End) não mudam: lá a luz do céu já é 0.
	 */
	private static final int DAY_SKY_DARKEN = 0;

	/** Ver {@link #DAY_SKY_DARKEN}: o céu de meia-noite. */
	private static final int NIGHT_SKY_DARKEN = 11;

	/**
	 * Quantas vezes as regras de um monstro são testadas em cada lugar. Algumas regras sorteiam (o slime
	 * tem 1 chance em 10 por tentativa); repetir dá a fração que passa.
	 */
	private static final int RULE_TRIALS = 8;

	/**
	 * Quantas amostras do "teste de luz" da dimensão (monster_spawn_light_level, um número sorteado
	 * entre 0 e 7 no Overworld) são tiradas para estimar a chance de a luz do lugar passar.
	 */
	private static final int LIGHT_SAMPLES = 64;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private DangerScanner() {
	}

	/**
	 * A área olhada: uma dimensão, um centro e um raio.
	 *
	 * @param level   a dimensão
	 * @param center  o centro (a base, ou o próprio JNPC)
	 * @param radius  o raio em blocos (quadrado, como nas tarefas)
	 * @param surface {@code true} para patrulha e caça (lugares perto da altura da base); {@code false}
	 *                para minerar/coletar e o entorno (o cubo inteiro, subsolo incluído)
	 * @param what    descrição curta para o log e o comando de depuração
	 */
	public record Area(ServerLevel level, BlockPos center, int radius, boolean surface, String what) {
	}

	/**
	 * Calcula o perigo da área da tarefa atual do JNPC. Chamado com o JNPC ainda no mundo (os chunks
	 * em volta dele estão carregados). Lugares em chunks descarregados são pulados; se nenhum lugar
	 * puder ser olhado (ex.: a base está longe do JNPC), o perfil sai "desconhecido" (spots = 0).
	 *
	 * @param jnpc      o JNPC
	 * @param taskIndex a linha do livro que ele está fazendo (ficha)
	 * @return o perfil de perigo
	 */
	public static DangerProfile scan(JnpcPlayer jnpc, int taskIndex) {
		// Expedição (Fase 5): longe do lugar (saindo de casa para a viagem de ida), o perigo é o da foto
		// tirada quando o jogador desbloqueou o lugar; já no lugar, olha em volta dele de verdade (abaixo).
		int line = runningLine(ToDoListBook.readTasksQuietly(jnpc), taskIndex);
		if (line >= 0 && ToDoListBook.readTasksQuietly(jnpc).get(line) instanceof JnpcTask.Expedition) {
			DangerProfile place = ExpeditionPlaces.danger(jnpc, line);
			if (place != null) {
				return place;
			}
		}
		return scan(areaOf(jnpc, taskIndex), jnpc.getUUID().getLeastSignificantBits());
	}

	/**
	 * A linha do livro que conta para o perigo: a primeira, a partir da atual, que não é "seguir".
	 *
	 * @param tasks as tarefas
	 * @param index a linha atual
	 * @return o número da linha, ou -1
	 */
	private static int runningLine(List<JnpcTask> tasks, int index) {
		for (int i = Math.max(0, index); i < tasks.size(); i++) {
			if (!(tasks.get(i) instanceof JnpcTask.Follow)) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * Escolhe a área pela tarefa atual, com a mesma regra do FarClock: a primeira linha do livro a
	 * partir da tarefa atual que seja patrulhar, caçar ou minerar/coletar ("seguir" é pulado, porque o
	 * JNPC que segue nunca está longe do alvo). Sem nenhuma, o entorno do JNPC.
	 *
	 * @param jnpc      o JNPC
	 * @param taskIndex a linha atual do livro
	 * @return a área
	 */
	public static Area areaOf(JnpcPlayer jnpc, int taskIndex) {
		List<JnpcTask> tasks = ToDoListBook.readTasksQuietly(jnpc);
		for (int i = Math.max(0, taskIndex); i < tasks.size(); i++) {
			JnpcTask task = tasks.get(i);
			if (task instanceof JnpcTask.Expedition) {
				// Expedição, já no lugar: em volta do JNPC, no raio da foto do lugar.
				return new Area(jnpc.level(), jnpc.blockPosition(), IStillHereConfig.EXPEDITION_SCAN_RADIUS.get(),
						jnpc.level().canSeeSky(jnpc.blockPosition()), "expedição");
			}
			if (task instanceof JnpcTask.Patrol || task instanceof JnpcTask.Hunt || task instanceof JnpcTask.Gather) {
				HomePoint home = HomePoint.of(jnpc);
				int radius = switch (task) {
					case JnpcTask.Patrol patrol -> patrol.radius();
					case JnpcTask.Hunt hunt -> hunt.radius();
					case JnpcTask.Gather gather -> gather.radius();
					default -> IStillHereConfig.RISK_DANGER_RADIUS.get();
				};
				return new Area(home.level(), home.blockPos(), radius, !(task instanceof JnpcTask.Gather), task.toString());
			}
		}
		return new Area(jnpc.level(), jnpc.blockPosition(), IStillHereConfig.RISK_DANGER_RADIUS.get(), false, "entorno do JNPC");
	}

	/**
	 * Faz a conta numa área.
	 *
	 * <p>PARA CADA LUGAR: acha um chão; pega a lista de monstros (como NaturalSpawner.mobsAt); para cada
	 * monstro, a parte dele no sorteio (peso / peso total) vezes a chance de ele caber ali (regras) vezes
	 * a chance da luz (dia e noite). No fim, a média entre os lugares olhados.
	 *
	 * @param area a área
	 * @param seed semente do sorteio dos lugares (o UUID do JNPC: o mesmo JNPC na mesma área olha os
	 *             mesmos lugares, então o número só muda se o mundo mudar)
	 * @return o perfil
	 */
	public static DangerProfile scan(Area area, long seed) {
		ServerLevel level = area.level();
		// Dois sorteios separados: um só para ESCOLHER os lugares e outro para as regras e a luz. Assim
		// os lugares são sempre os mesmos para o mesmo JNPC na mesma área, mesmo que um monstro com
		// regra própria (slime) gaste mais ou menos sorteios conforme a hora.
		RandomSource spotRandom = RandomSource.create(seed ^ area.center().asLong());
		RandomSource random = RandomSource.create(seed);
		// No Pacífico o jogo não cria monstros (Monster.checkMonsterSpawnRules): perigo zero, mas a área
		// conta como olhada.
		boolean peaceful = level.getDifficulty() == Difficulty.PEACEFUL;
		Map<EntityType<?>, Sum> sums = new LinkedHashMap<>();
		int spots = 0;
		int dragonSpots = 0;
		Map<Identifier, Integer> dragonStructures = new LinkedHashMap<>(); // estrutura → lugares dentro dela
		for (int i = 0; i < SPOTS; i++) {
			int x = area.center().getX() + spotRandom.nextIntBetweenInclusive(-area.radius(), area.radius());
			int z = area.center().getZ() + spotRandom.nextIntBetweenInclusive(-area.radius(), area.radius());
			// A altura de partida (cubo) também é sorteada aqui, antes de saber se o chunk está carregado,
			// para os lugares seguintes não mudarem quando um chunk descarrega.
			int startY = spotRandom.nextInt(Integer.MAX_VALUE);
			// Só chunks carregados: ler um bloco de chunk descarregado faria o jogo carregá-lo (ou gerá-lo).
			if (!level.hasChunkAt(x, z)) {
				continue;
			}
			spots++;
			if (peaceful) {
				continue;
			}
			BlockPos pos = findFloor(area, x, z, startY);
			// Área de dragão: olhada no chão achado ou, sem chão, na altura do centro da área.
			Identifier dragonArea = dragonArea(level, pos != null ? pos : new BlockPos(x, area.center().getY(), z));
			if (dragonArea != null) {
				dragonSpots++;
				dragonStructures.merge(dragonArea, 1, Integer::sum);
			}
			if (pos != null) {
				addSpot(level, pos, random, sums);
			}
			// Sem chão (ex.: só pedra maciça no pedaço do cubo): o lugar conta, mas sem perigo. O jogo
			// também "gasta" tentativas assim.
		}
		DangerProfile profile = toProfile(spots, sums);
		if (spots == 0) {
			return profile;
		}
		Map<Identifier, Float> shares = new LinkedHashMap<>();
		for (Map.Entry<Identifier, Integer> entry : dragonStructures.entrySet()) {
			shares.put(entry.getKey(), (float) entry.getValue() / spots);
		}
		return new DangerProfile(profile.spots(), profile.entries(), (float) dragonSpots / spots, Map.copyOf(shares));
	}

	/**
	 * Acha um lugar onde um monstro poderia ficar de pé: um bloco sem colisão com um bloco com colisão
	 * embaixo, descendo a partir de uma altura.
	 *
	 * @param area   a área
	 * @param x      coluna x
	 * @param z      coluna z
	 * @param startY número sorteado que escolhe a altura de partida no cubo
	 * @return o lugar (os pés do monstro), ou {@code null} se a coluna não tem chão no intervalo
	 */
	private static BlockPos findFloor(Area area, int x, int z, int startY) {
		ServerLevel level = area.level();
		int centerY = area.center().getY();
		int top;
		int bottom;
		if (area.surface()) {
			// getHeight(MOTION_BLOCKING_NO_LEAVES): a primeira altura livre acima do terreno, sem contar
			// folhas (os monstros nascem no chão sob as árvores, não em cima delas).
			int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
			top = Math.min(surface, centerY + PATROL_HEIGHT);
			bottom = centerY - PATROL_HEIGHT;
		} else {
			// Cubo: começa numa altura sorteada e desce até o fundo do cubo.
			bottom = centerY - area.radius();
			top = bottom + startY % (2 * area.radius() + 1);
		}
		bottom = Math.max(bottom, level.getMinY() + 1);
		top = Math.min(top, level.getMaxY());
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, top, z);
		for (int y = top; y >= bottom; y--) {
			pos.setY(y);
			BlockPos below = pos.below();
			// getCollisionShape vazio = dá para atravessar (ar, grama alta, água...).
			if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
					&& !level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
				return pos.immutable();
			}
		}
		return null;
	}

	/**
	 * Soma o que um lugar contribui para cada monstro.
	 *
	 * @param level  a dimensão
	 * @param pos    o lugar (os pés)
	 * @param random sorteio (regras e luz)
	 * @param sums   as somas por monstro (alteradas aqui)
	 */
	private static void addSpot(ServerLevel level, BlockPos pos, RandomSource random, Map<EntityType<?>, Sum> sums) {
		List<Weighted<MobSpawnSettings.SpawnerData>> list = monstersAt(level, pos).unwrap();
		int totalWeight = 0;
		for (Weighted<MobSpawnSettings.SpawnerData> entry : list) {
			totalWeight += entry.weight();
		}
		if (totalWeight <= 0) {
			return;
		}
		// A luz do lugar não depende do monstro: calculada uma vez (preguiçosamente, só se algum precisar).
		double[] light = null;
		for (Weighted<MobSpawnSettings.SpawnerData> entry : list) {
			MobSpawnSettings.SpawnerData data = entry.value();
			EntityType<?> type = data.type();
			// builtInRegistryHolder(): a "ficha de registro" do tipo, que sabe em quais tags ele está.
			if (type.builtInRegistryHolder().is(IGNORED) || entry.weight() <= 0) {
				continue;
			}
			double share = (double) entry.weight() / totalWeight;
			// Mesmas checagens de NaturalSpawner.isValidSpawnPostitionForType, menos a distância do jogador:
			// pode ser criado por comando, o tipo de lugar (chão, água...) serve, e a caixa do monstro cabe.
			if (!type.canSummon() || !SpawnPlacements.isSpawnPositionOk(type, level, pos)
					|| !level.noCollision(type.getSpawnAABB(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5))) {
				continue;
			}
			boolean ownRules = type.builtInRegistryHolder().is(OWN_RULES);
			double rules = rulesChance(type, level, pos, random, ownRules);
			if (rules <= 0.0) {
				continue;
			}
			double day = share * rules;
			double night = day;
			if (!ownRules) {
				if (light == null) {
					light = new double[] {lightChance(level, pos, DAY_SKY_DARKEN, random), lightChance(level, pos, NIGHT_SKY_DARKEN, random)};
				}
				day *= light[0];
				night *= light[1];
			}
			if (day <= 0.0 && night <= 0.0) {
				continue;
			}
			Sum sum = sums.computeIfAbsent(type, t -> new Sum());
			sum.day += day;
			sum.night += night;
			// Tamanho do grupo: média de mínimo e máximo, ponderada pela chance (a de noite, a maior).
			sum.groupTotal += (data.minCount() + data.maxCount()) / 2.0 * Math.max(day, night);
			sum.groupWeight += Math.max(day, night);
		}
	}

	/**
	 * A lista de monstros de um lugar, igual a NaturalSpawner.mobsAt (que é privado): a lista da
	 * fortaleza do Nether se o lugar está numa, senão a do bioma; depois o evento do NeoForge que deixa
	 * outros mods mudarem a lista.
	 *
	 * @param level a dimensão
	 * @param pos   o lugar
	 * @return a lista com pesos
	 */
	private static WeightedList<MobSpawnSettings.SpawnerData> monstersAt(ServerLevel level, BlockPos pos) {
		StructureManager structures = level.structureManager();
		if (NaturalSpawner.isInNetherFortressBounds(pos, level, MobCategory.MONSTER, structures)) {
			StructureSpawnOverride fortress = structures.registryAccess().lookupOrThrow(Registries.STRUCTURE)
					.getValueOrThrow(BuiltinStructures.FORTRESS).spawnOverrides().get(MobCategory.MONSTER);
			// Mods de estrutura podem apagar a lista da fortaleza: aí vale a do bioma, como no jogo.
			if (fortress != null) {
				return EventHooks.getPotentialSpawns(level, MobCategory.MONSTER, pos, fortress.spawns());
			}
		}
		return EventHooks.getPotentialSpawns(level, MobCategory.MONSTER, pos,
				level.getChunkSource().getGenerator().getMobsAt(level.getBiome(pos), structures, MobCategory.MONSTER, pos));
	}

	/**
	 * Fração das tentativas em que as regras do próprio monstro deixam ele nascer ali.
	 *
	 * <p>ARMADILHA: as regras podem vir de outros mods e fazer coisas inesperadas com um motivo de
	 * criação diferente; um erro aqui não pode derrubar a saída do JNPC para longe, então ele é
	 * registrado no log e o monstro conta como "não nasce".
	 *
	 * @param type     o tipo do monstro
	 * @param level    a dimensão
	 * @param pos      o lugar
	 * @param random   sorteio
	 * @param ownRules {@code true} para usar as regras normais (tag OWN_RULES)
	 * @return de 0 a 1
	 */
	private static double rulesChance(EntityType<?> type, ServerLevel level, BlockPos pos, RandomSource random, boolean ownRules) {
		EntitySpawnReason reason = ownRules ? EntitySpawnReason.NATURAL : EntitySpawnReason.TRIAL_SPAWNER;
		int passed = 0;
		try {
			for (int i = 0; i < RULE_TRIALS; i++) {
				if (SpawnPlacements.checkSpawnRules(type, level, reason, pos, random)) {
					passed++;
				}
			}
		} catch (RuntimeException e) {
			IStillHere.LOGGER.warn("Spawn rules of {} failed while measuring danger: {}", BuiltInRegistries.ENTITY_TYPE.getKey(type), e.toString());
			return 0.0;
		}
		return (double) passed / RULE_TRIALS;
	}

	/**
	 * Chance de a luz de um lugar deixar um monstro comum nascer, com um céu dado. Mesma conta de
	 * Monster.isDarkEnoughToSpawn, só que em chance em vez de sorteio:
	 * <ol>
	 *   <li>luz do céu do lugar (sem o escurecimento da noite!) menor ou igual a um número de 0 a 31:
	 *       chance (32 - luz do céu) / 32. Por isso a céu aberto, mesmo de noite, só cerca de metade
	 *       das tentativas passa;</li>
	 *   <li>luz de blocos (tochas...) até o limite da dimensão (0 no Overworld, 15 no Nether);</li>
	 *   <li>brilho do lugar com o céu dado (maior entre céu escurecido e luz de blocos) menor ou igual ao
	 *       "teste de luz" da dimensão, um número sorteado (0 a 7 no Overworld).</li>
	 * </ol>
	 * A tempestade (que escurece mais) não entra: o perfil é de um dia comum.
	 *
	 * @param level     a dimensão
	 * @param pos       o lugar
	 * @param skyDarken o escurecimento do céu (0 meio-dia, 11 meia-noite)
	 * @param random    sorteio para o teste de luz
	 * @return de 0 a 1
	 */
	private static double lightChance(ServerLevel level, BlockPos pos, int skyDarken, RandomSource random) {
		double sky = (32.0 - level.getBrightness(LightLayer.SKY, pos)) / 32.0;
		DimensionType dimension = level.dimensionType();
		int blockLimit = dimension.monsterSpawnBlockLightLimit();
		if (blockLimit < 15 && level.getBrightness(LightLayer.BLOCK, pos) > blockLimit) {
			return 0.0;
		}
		int brightness = level.getMaxLocalRawBrightness(pos, skyDarken);
		int passed = 0;
		for (int i = 0; i < LIGHT_SAMPLES; i++) {
			if (brightness <= dimension.monsterSpawnLightTest().sample(random)) {
				passed++;
			}
		}
		return sky * passed / LIGHT_SAMPLES;
	}

	/**
	 * Transforma as somas no perfil final: divide pelos lugares olhados e ordena do mais perigoso de
	 * noite para o menos.
	 *
	 * @param spots lugares olhados
	 * @param sums  as somas por monstro
	 * @return o perfil
	 */
	private static DangerProfile toProfile(int spots, Map<EntityType<?>, Sum> sums) {
		if (spots == 0) {
			return DangerProfile.UNKNOWN;
		}
		List<DangerProfile.Entry> entries = new ArrayList<>();
		for (Map.Entry<EntityType<?>, Sum> e : sums.entrySet()) {
			Sum sum = e.getValue();
			float group = sum.groupWeight > 0.0 ? (float) (sum.groupTotal / sum.groupWeight) : 1.0F;
			entries.add(new DangerProfile.Entry(BuiltInRegistries.ENTITY_TYPE.getKey(e.getKey()),
					(float) (sum.day / spots), (float) (sum.night / spots), group));
		}
		entries.sort(Comparator.comparingDouble(DangerProfile.Entry::night).reversed());
		return new DangerProfile(spots, List.copyOf(entries));
	}

	/**
	 * TAG de estruturas "área de dragão" (data/i_still_here/tags/worldgen/structure/jnpc_dragon_areas.json):
	 * ninhos e cavernas de dragão (Ice and Fire, entradas opcionais). Os dragões desses mods não nascem
	 * pelas regras de spawn: são postos no mundo junto com a estrutura. Por isso a conta comum não os vê
	 * e esta tag marca o lugar. Pedido do usuário em 2026-12-07; o host pode pôr outras estruturas.
	 */
	public static final TagKey<net.minecraft.world.level.levelgen.structure.Structure> DRAGON_AREAS = TagKey.create(Registries.STRUCTURE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_dragon_areas"));

	/**
	 * Diz se um lugar fica dentro da ÁREA de uma estrutura da tag {@link #DRAGON_AREAS}: a planta (x e z)
	 * da caixa que envolve a estrutura inteira, não só as peças (o dragão voa em volta do ninho; um lugar entre duas
	 * peças também é perigoso). Só chamado com o chunk carregado (as estruturas do chunk já estão na
	 * memória). O chunk guarda "referências" das estruturas que passam por ele; daí vêm as candidatas.
	 *
	 * @param level a dimensão
	 * @param pos   o lugar
	 * @return o ID da estrutura de dragão, ou {@code null} se não é área de dragão
	 */
	static @Nullable Identifier dragonArea(ServerLevel level, BlockPos pos) {
		net.minecraft.core.Registry<net.minecraft.world.level.levelgen.structure.Structure> registry =
				level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		for (net.minecraft.world.level.levelgen.structure.StructureStart start : level.structureManager().startsForStructure(
				net.minecraft.world.level.ChunkPos.containing(pos), structure -> registry.wrapAsHolder(structure).is(DRAGON_AREAS))) {
			// Só a planta (x e z): o dragão voa, então a altura não importa. Sem isso, um morro acima da
			// caixa da estrutura (que só vai até o telhado mais alto) ficaria fora da área.
			net.minecraft.world.level.levelgen.structure.BoundingBox box = start.getBoundingBox();
			if (pos.getX() >= box.minX() && pos.getX() <= box.maxX() && pos.getZ() >= box.minZ() && pos.getZ() <= box.maxZ()) {
				return registry.getKey(start.getStructure());
			}
		}
		return null;
	}

	/** Somas de um monstro durante a conta (só usado aqui dentro). */
	private static final class Sum {
		/** Soma das chances de dia. */
		double day;
		/** Soma das chances de noite. */
		double night;
		/** Soma de (tamanho médio do grupo x chance), para a média ponderada. */
		double groupTotal;
		/** Soma das chances usadas como peso na média do grupo. */
		double groupWeight;
	}
}
