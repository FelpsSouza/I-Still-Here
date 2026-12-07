/*
 * WorkScanner.java: anota o que a tarefa do JNPC pode render longe (Fase 4, etapa 6).
 *
 * QUANDO RODA: no instante em que o JNPC sai do mundo para virar "só dados" (FarSimulation.goFar,
 * desligamento do servidor e começo da viagem para casa), junto com o DangerScanner. É a última vez
 * que os chunks da área estão carregados: longe, o mod só tem esta anotação.
 *
 * O QUE ANOTA (decisão do usuário em 2026-12-06: minerar/coletar longe = VALOR ESPERADO): os
 * blocos-alvo da tarefa minerar/coletar na área dela (cubo com o raio da tarefa em volta da base), com
 * as MESMAS regras do GatherBehavior:
 *  - da tag da tarefa e aprovados por GatherBehavior.passesTargetRules (segurança, folha natural,
 *    ferramenta);
 *  - tronco só de árvore natural;
 *  - "sem túneis": só conta um bloco À MOSTRA (com uma face aberta) ou ligado, pelo mesmo tipo de
 *    bloco da tag (inclusive na diagonal), a um bloco à mostra. É o "veio começado" do GatherBehavior:
 *    um minério isolado e escondido nunca conta.
 *
 * CAÇA (etapa 6b, mesma decisão do usuário): para a linha "caçar" e para a patrulha ATIVA, anota os
 * animais em volta da base que o JNPC poderia caçar, com as regras do HuntRules e da HuntWork: tag
 * jnpc_huntable e alvo da linha, sem proteção (nome, guia, jogador, sela, filhote), fora de cercado, no
 * raio da tarefa e até HUNT_VERTICAL_RANGE blocos acima ou abaixo da base. Da população de cada espécie
 * na área, patrol.min_adults adultos ficam sempre de fora (a população mínima).
 *
 * O resultado é um WorkProfile (data/WorkProfile.java) gravado na ficha; o FarWork o gasta longe.
 *
 * CUSTO: o cubo de raio 32 tem uns 270 mil blocos. Para não olhar um por um, a busca pula as fatias de
 * 16x16x16 de cada chunk (as "seções") que não têm nenhum bloco da tag (LevelChunkSection.maybeHas, que
 * olha só a lista de tipos de bloco da seção). Sobram poucas seções com o alvo.
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.ai.BlockReach;
import dev.istillhere.ai.GatherBehavior;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.ai.HuntRules;
import dev.istillhere.ai.HuntWork;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.WorkProfile;
import dev.istillhere.task.HuntTarget;
import dev.istillhere.task.JnpcTask;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

/**
 * Busca dos blocos-alvo para o rendimento longe. Só métodos estáticos.
 */
public final class WorkScanner {

	/**
	 * Teto de blocos anotados. Longe, com o tempo por bloco multiplicado (far.work_time_multiplier),
	 * um JNPC leva dezenas de horas para gastar isso; o teto só evita uma ficha enorme numa floresta
	 * ou numa montanha de pedra ("coletar #minecraft:base_stone_overworld").
	 */
	private static final int MAX_BLOCKS = 4096;

	/**
	 * Teto de animais examinados na caça (cada um passa pelo teste de cercado, que examina até 4096
	 * posições). Uma área com mais animais que isso é rara; os que passarem ficam de fora da conta.
	 */
	private static final int MAX_ANIMALS = 64;

	/** Só métodos estáticos: ninguém cria um WorkScanner. */
	private WorkScanner() {
	}

	/**
	 * Anota o rendimento possível da tarefa atual do JNPC. Escolhe a linha do livro pela mesma regra do
	 * FarClock e do DangerScanner (a primeira, a partir da atual, que seja patrulhar, caçar ou
	 * minerar/coletar). Minerar/coletar rende blocos; caçar e a patrulha ativa rendem animais.
	 * A colheita e as árvores da patrulha não são anotadas aqui: são feitas de verdade na volta ao
	 * mundo (FarCatchUp, etapa 6c).
	 *
	 * @param jnpc      o JNPC (ainda no mundo)
	 * @param taskIndex a linha atual do livro (ficha)
	 * @return a anotação, ou {@link WorkProfile#NONE}
	 */
	public static WorkProfile scan(JnpcPlayer jnpc, int taskIndex) {
		List<JnpcTask> tasks = ToDoListBook.readTasksQuietly(jnpc);
		for (int i = Math.max(0, taskIndex); i < tasks.size(); i++) {
			JnpcTask task = tasks.get(i);
			if (task instanceof JnpcTask.Expedition) {
				// Expedição: o rendimento vem da "foto" do lugar, tirada quando o jogador o desbloqueou.
				return ExpeditionPlaces.workProfile(jnpc, i);
			}
			if (task instanceof JnpcTask.Gather gather) {
				return new WorkProfile(i, scanBlocks(jnpc, gather), List.of());
			}
			if (task instanceof JnpcTask.Hunt hunt) {
				return new WorkProfile(i, List.of(), scanAnimals(jnpc, hunt.filter(), hunt.radius()));
			}
			if (task instanceof JnpcTask.Patrol patrol) {
				// Só a patrulha ATIVA caça (a pacífica só se defende).
				boolean active = patrol.effectiveMode() == IStillHereConfig.PatrolMode.ACTIVE;
				return new WorkProfile(i, List.of(), active ? scanAnimals(jnpc, HuntTarget.ANY, patrol.radius()) : List.of());
			}
		}
		return WorkProfile.NONE;
	}

	/**
	 * Procura os blocos-alvo de um minerar/coletar no cubo da tarefa em volta da base.
	 *
	 * <p>Duas passadas: (1) junta todos os blocos que passam nas regras; (2) a partir dos que estão à
	 * mostra, uma busca em largura (vizinho por vizinho, inclusive na diagonal) pelos que estão ligados
	 * a eles. Só os da passada 2 contam.
	 *
	 * @param jnpc o JNPC
	 * @param task a tarefa
	 * @return um item por tipo de bloco, do mais comum para o menos
	 */
	private static List<WorkProfile.BlockCount> scanBlocks(JnpcPlayer jnpc, JnpcTask.Gather task) {
		HomePoint home = HomePoint.of(jnpc);
		return scanBlocks(jnpc, home.level(), home.blockPos(), task.radius(), task.tag(), true);
	}

	/**
	 * Procura os blocos de uma tag num cubo em volta de um ponto qualquer (ver o método acima). Usado
	 * pela tarefa minerar/coletar (em volta da base) e pela "foto" de um lugar de expedição
	 * (ExpeditionPlaces, em volta de onde o jogador real pisou).
	 *
	 * @param player    quem quebraria (o JNPC; ou o jogador real, na foto da expedição)
	 * @param level     o mundo
	 * @param center    o centro do cubo
	 * @param radius    o raio do cubo
	 * @param tag       a tag dos blocos-alvo
	 * @param checkTool {@code true} = só conta blocos que o inventário de agora consegue quebrar
	 * @return um item por tipo de bloco, do mais comum para o menos
	 */
	public static List<WorkProfile.BlockCount> scanBlocks(ServerPlayer player, ServerLevel level, BlockPos center, int radius,
			TagKey<Block> tag, boolean checkTool) {
		int minY = Math.max(level.getMinY(), center.getY() - radius);
		int maxY = Math.min(level.getMaxY(), center.getY() + radius);

		// Passada 1: blocos que passam nas regras. Troncos: a regra da árvore natural é cara (anda pela
		// árvore), então o resultado de cada árvore fica guardado em naturalLogs/builtLogs.
		Set<BlockPos> targets = new HashSet<>();
		Set<BlockPos> naturalLogs = new HashSet<>();
		Set<BlockPos> builtLogs = new HashSet<>();
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int chunkX = (center.getX() - radius) >> 4; chunkX <= (center.getX() + radius) >> 4; chunkX++) {
			for (int chunkZ = (center.getZ() - radius) >> 4; chunkZ <= (center.getZ() + radius) >> 4; chunkZ++) {
				// getChunkNow: só um chunk JÁ carregado (null se não está); nunca carrega nada.
				LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
				if (chunk == null) {
					continue;
				}
				for (int sectionY = level.getSectionIndex(minY); sectionY <= level.getSectionIndex(maxY); sectionY++) {
					LevelChunkSection section = chunk.getSection(sectionY);
					// maybeHas olha só a lista de tipos de bloco da seção: "talvez tenha" um bloco da tag.
					if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(tag))) {
						continue;
					}
					int baseY = level.getSectionYFromSectionIndex(sectionY) << 4;
					for (int y = Math.max(minY, baseY); y <= Math.min(maxY, baseY + 15); y++) {
						for (int x = Math.max(center.getX() - radius, chunkX << 4); x <= Math.min(center.getX() + radius, (chunkX << 4) + 15); x++) {
							for (int z = Math.max(center.getZ() - radius, chunkZ << 4); z <= Math.min(center.getZ() + radius, (chunkZ << 4) + 15); z++) {
								cursor.set(x, y, z);
								BlockState state = chunk.getBlockState(cursor);
								if (!state.is(tag) || !GatherBehavior.passesTargetRules(player, level, cursor, state, tag, checkTool)) {
									continue;
								}
								BlockPos pos = cursor.immutable(); // o cursor muda a cada volta: guardar uma cópia fixa
								if (state.is(BlockTags.LOGS) && !isNaturalLog(level, pos, naturalLogs, builtLogs)) {
									continue;
								}
								targets.add(pos);
							}
						}
					}
				}
			}
		}

		// Passada 2: só os à mostra e os ligados a eles (o "veio começado").
		Map<Identifier, Integer> counts = new HashMap<>();
		Set<BlockPos> counted = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		for (BlockPos pos : targets) {
			if (BlockReach.hasOpenFace(level, pos)) {
				counted.add(pos);
				queue.add(pos);
			}
		}
		int total = 0;
		while (!queue.isEmpty() && total < MAX_BLOCKS) {
			BlockPos pos = queue.poll();
			Block block = level.getBlockState(pos).getBlock();
			counts.merge(BuiltInRegistries.BLOCK.getKey(block), 1, Integer::sum);
			total++;
			for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
				if (targets.contains(near) && !counted.contains(near)) {
					BlockPos copy = near.immutable(); // betweenClosed reaproveita o mesmo objeto
					counted.add(copy);
					queue.add(copy);
				}
			}
		}

		List<WorkProfile.BlockCount> result = new ArrayList<>();
		counts.forEach((id, count) -> result.add(new WorkProfile.BlockCount(id, count)));
		result.sort((a, b) -> Integer.compare(b.count(), a.count()));
		IStillHere.LOGGER.debug("Work scan of {}: {} target(s) passed the rules, {} counted", player.getPlainTextName(), targets.size(), total);
		return result;
	}

	/**
	 * Procura os animais que poderiam ser caçados em volta da base (ver o cabeçalho).
	 *
	 * <p>O teste de cercado (HuntRules.isPenned) é caro, mas roda uma vez só, na saída do JNPC, e no
	 * máximo para MAX_ANIMALS animais.
	 *
	 * @param jnpc   o JNPC
	 * @param target quais animais (o alvo da linha "caçar", ou qualquer um na patrulha)
	 * @param radius o raio da tarefa
	 * @return um item por espécie, da mais numerosa para a menos
	 */
	private static List<WorkProfile.AnimalCount> scanAnimals(JnpcPlayer jnpc, HuntTarget target, int radius) {
		HomePoint home = HomePoint.of(jnpc);
		return scanAnimals(home.level(), home.blockPos(), target, radius);
	}

	/**
	 * Procura os animais caçáveis em volta de um ponto qualquer (ver o método acima). Usado também pela
	 * "foto" de um lugar de expedição (ExpeditionPlaces).
	 *
	 * @param level  o mundo
	 * @param center o centro
	 * @param target quais animais
	 * @param radius o raio
	 * @return um item por espécie, da mais numerosa para a menos
	 */
	public static List<WorkProfile.AnimalCount> scanAnimals(ServerLevel level, BlockPos center, HuntTarget target, int radius) {
		AABB area = new AABB(center).inflate(radius, IStillHereConfig.HUNT_VERTICAL_RANGE.get(), radius);
		// getEntitiesOfClass só vê entidades de chunks carregados: um animal num chunk descarregado
		// não conta (como ao vivo, onde o JNPC também não o veria).
		List<Animal> animals = level.getEntitiesOfClass(Animal.class, area, animal ->
				animal.isAlive()
						&& animal.is(HuntRules.HUNTABLE)
						&& target.matches(animal)
						&& Math.sqrt(animal.distanceToSqr(center.getX() + 0.5, animal.getY(), center.getZ() + 0.5)) <= radius
						&& HuntRules.protectionReason(animal) == null);
		Map<Identifier, Integer> free = new HashMap<>();
		Map<Identifier, Integer> adults = new HashMap<>();
		int penRadius = IStillHereConfig.PATROL_PEN_RADIUS.get();
		int checked = 0;
		for (Animal animal : animals) {
			if (checked++ >= MAX_ANIMALS) {
				break;
			}
			Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(animal.getType());
			adults.merge(id, 1, Integer::sum); // protectionReason já tirou os filhotes
			if (!HuntRules.isPenned(level, animal.blockPosition(), penRadius)) {
				free.merge(id, 1, Integer::sum);
			}
		}
		// População mínima: de cada espécie, min_adults adultos nunca são caçados. Os presos em cercado
		// contam na população (eles também mantêm a espécie viva), mas não podem ser caçados.
		int minAdults = IStillHereConfig.PATROL_MIN_ADULTS.get();
		List<WorkProfile.AnimalCount> result = new ArrayList<>();
		free.forEach((id, count) -> {
			int huntable = Math.min(count, adults.get(id) - minAdults);
			if (huntable > 0) {
				result.add(new WorkProfile.AnimalCount(id, huntable));
			}
		});
		result.sort((a, b) -> Integer.compare(b.count(), a.count()));
		return result;
	}

	/**
	 * Diz se um tronco é de árvore natural, guardando o resultado da árvore inteira (todos os troncos
	 * visitados) para não examinar a mesma árvore de novo.
	 *
	 * @param level       o mundo
	 * @param pos         o tronco
	 * @param naturalLogs troncos já conhecidos como naturais
	 * @param builtLogs   troncos já conhecidos como de construção
	 * @return {@code true} se é natural
	 */
	private static boolean isNaturalLog(ServerLevel level, BlockPos pos, Set<BlockPos> naturalLogs, Set<BlockPos> builtLogs) {
		if (naturalLogs.contains(pos)) {
			return true;
		}
		if (builtLogs.contains(pos)) {
			return false;
		}
		Set<BlockPos> visited = new HashSet<>();
		boolean natural = GatherBehavior.exploreTree(level, pos, visited);
		(natural ? naturalLogs : builtLogs).addAll(visited);
		return natural;
	}
}
