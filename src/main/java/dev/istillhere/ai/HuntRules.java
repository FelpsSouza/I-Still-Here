/*
 * HuntRules.java: quais animais o JNPC pode caçar (Fase 3, etapa 7). Só as regras: quem caça de
 * verdade é a patrulha ativa e a tarefa "caçar" (etapas 7b e 7c).
 *
 * REGRAS (DESIGN.md, "Animais protegidos"; decisões do usuário na Fase 3):
 *  - só animais da tag i_still_here:jnpc_huntable (vaca, porco, galinha, ovelha, coelho, coguvaca),
 *    mudável por datapack;
 *  - nunca: com nome (etiqueta), preso na guia, domesticado (tem jogador), selado ou filhote. Tudo isso o
 *    jogo já guarda na própria entidade;
 *  - nunca em cercado ou fazenda: TESTE DE SAÍDA. O JNPC "anda" mentalmente pelos blocos a partir do
 *    animal, como o animal andaria (sobe degraus de até 1 bloco, desce até 3); se não chega à borda de um quadrado
 *    de patrol.pen_radius blocos (16), o animal está cercado. Cerca, muro, portão fechado e porta
 *    fechada bloqueiam porque têm 1,5 bloco de altura (o animal não pula) ou não deixam passar.
 *    É uma heurística: acha a maioria dos cercados, não todos;
 *  - POPULAÇÃO MÍNIMA (a segunda proteção, para quando o teste falhar): nunca deixar a espécie com
 *    menos de patrol.min_adults (2) adultos no raio patrol.pen_radius em volta do animal.
 *
 * CUSTO: o teste de saída examina no máximo MAX_PEN_NODES posições; quem chama deve guardar o
 * resultado por um tempo em vez de testar o mesmo animal a cada tick.
 *
 * CONEXÕES: usado pela caça (etapas 7b e 7c) e pelo comando /istillhere debug huntcheck.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.config.IStillHereConfig;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Regras de quem pode ser caçado.
 */
public final class HuntRules {

	/** Tag dos animais caçáveis. Arquivo: data/i_still_here/tags/entity_type/jnpc_huntable.json. */
	public static final TagKey<EntityType<?>> HUNTABLE = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_huntable"));

	/**
	 * Tag dos mobs que o livro recusa com o aviso "não é possível caçar ... no momento" (Fase 5, etapa 6,
	 * pedido do usuário). Arquivo: data/i_still_here/tags/entity_type/jnpc_hunt_unavailable.json. Padrão:
	 * o Phantom, que não nasce por causa do JNPC (JnpcPresence) e por isso não haveria o que caçar. É só
	 * o aviso do livro: o HuntRules nunca caçaria esses mobs de qualquer jeito (não estão na jnpc_huntable).
	 */
	public static final TagKey<EntityType<?>> HUNT_UNAVAILABLE = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_hunt_unavailable"));

	/**
	 * Máximo de posições examinadas no teste de saída. Um quadrado de 16 blocos de raio tem 33 x 33 =
	 * 1089 colunas; 4096 dá folga para morros. Passou disso sem achar a borda: tratado como "solto"
	 * (uma área tão grande não é um cercado).
	 */
	private static final int MAX_PEN_NODES = 4096;

	/** Quantos blocos o animal desce de uma vez no teste de saída (cair 3 não machuca). */
	private static final int MAX_DROP = 3;

	/**
	 * Altura máxima (em blocos) de um obstáculo em que o animal ainda sobe. Cerca e muro têm 1,5; um
	 * bloco inteiro tem 1. Acima disso, é barreira.
	 */
	private static final double MAX_CLIMB_HEIGHT = 1.0;

	/** Só métodos estáticos: ninguém cria um HuntRules. */
	private HuntRules() {
	}

	/**
	 * Diz por que um animal NÃO pode ser caçado agora, ou {@code null} se pode.
	 *
	 * @param animal o animal
	 * @return o motivo em português, ou {@code null}
	 */
	public static @Nullable String problem(Animal animal) {
		if (!animal.is(HUNTABLE)) {
			return "não está na tag jnpc_huntable";
		}
		String protectedReason = protectionReason(animal);
		if (protectedReason != null) {
			return protectedReason;
		}
		int radius = IStillHereConfig.PATROL_PEN_RADIUS.get();
		if (isPenned((ServerLevel) animal.level(), animal.blockPosition(), radius)) {
			return "está num cercado";
		}
		int minAdults = IStillHereConfig.PATROL_MIN_ADULTS.get();
		if (countAdults(animal, radius) <= minAdults) {
			return "população mínima (" + minAdults + " adultos no raio)";
		}
		return null;
	}

	/**
	 * Proteções guardadas na própria entidade: nome, guia, jogador, sela, filhote.
	 *
	 * @param animal o animal
	 * @return o motivo, ou {@code null} se nenhuma vale
	 */
	public static @Nullable String protectionReason(Animal animal) {
		if (animal.hasCustomName()) {
			return "tem nome";
		}
		if (animal instanceof Leashable leashable && leashable.isLeashed()) {
			return "está na guia";
		}
		// Domesticado: lobos e gatos (TamableAnimal), cavalos (AbstractHorse) e qualquer bicho com jogador
		// (OwnableEntity), inclusive de outros mods que usam essas classes do jogo.
		if ((animal instanceof TamableAnimal tamable && tamable.isTame())
				|| (animal instanceof AbstractHorse horse && horse.isTamed())
				|| (animal instanceof OwnableEntity owned && owned.getOwnerReference() != null)) {
			return "é domesticado";
		}
		if (animal.isSaddled()) {
			return "está selado";
		}
		if (animal.isBaby()) {
			return "é filhote";
		}
		return null;
	}

	/**
	 * Conta os adultos da mesma espécie (o próprio animal incluído) a até {@code radius} blocos dele.
	 *
	 * @param animal o animal
	 * @param radius o raio
	 * @return quantos adultos
	 */
	public static int countAdults(Animal animal, int radius) {
		AABB area = animal.getBoundingBox().inflate(radius);
		return animal.level().getEntitiesOfClass(Animal.class, area,
				other -> other.isAlive() && other.getType() == animal.getType() && !other.isBaby()).size();
	}

	/**
	 * Teste de saída: o animal consegue andar de {@code start} até a borda de um quadrado de
	 * {@code radius} blocos? Busca em largura (BFS) pelas posições onde um animal fica de pé.
	 *
	 * @param level  o mundo
	 * @param start  onde estão os pés do animal
	 * @param radius o raio do quadrado
	 * @return {@code true} se NÃO chega à borda (cercado)
	 */
	public static boolean isPenned(ServerLevel level, BlockPos start, int radius) {
		Set<BlockPos> visited = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		visited.add(start.immutable());
		queue.add(start.immutable());
		while (!queue.isEmpty()) {
			if (visited.size() > MAX_PEN_NODES) {
				return false; // área enorme: não é um cercado
			}
			BlockPos feet = queue.poll();
			if (Math.max(Math.abs(feet.getX() - start.getX()), Math.abs(feet.getZ() - start.getZ())) >= radius) {
				return false; // chegou à borda: tem saída
			}
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos next = nextStanding(level, feet, side);
				if (next != null && visited.add(next)) {
					queue.add(next);
				}
			}
		}
		return true;
	}

	/**
	 * Para onde o animal vai ao dar um passo para o lado: o mesmo nível, um degrau acima (só se o
	 * degrau tiver até 1 bloco de altura) ou até MAX_DROP abaixo.
	 *
	 * @param level o mundo
	 * @param feet  onde estão os pés
	 * @param side  a direção do passo
	 * @return a nova posição dos pés, ou {@code null} se não dá para ir
	 */
	private static @Nullable BlockPos nextStanding(ServerLevel level, BlockPos feet, Direction side) {
		BlockPos ahead = feet.relative(side);
		VoxelShape aheadShape = collision(level, ahead);
		if (aheadShape == null) {
			return null; // chunk descarregado: tratado como barreira (protege o animal na dúvida)
		}
		if (!aheadShape.isEmpty()) {
			// Algo na frente: só sobe se for baixo (degrau de até 1 bloco) e houver espaço em cima.
			// ARMADILHA: a cerca ocupa 1,5 bloco de altura no PRÓPRIO bloco; o bloco de cima parece
			// vazio. Por isso a altura é medida aqui, no bloco da frente.
			if (aheadShape.max(Direction.Axis.Y) > MAX_CLIMB_HEIGHT || !hasHeadroom(level, ahead.above())) {
				return null;
			}
			return ahead.above().immutable();
		}
		if (!hasHeadroom(level, ahead)) {
			return null;
		}
		// Espaço livre na frente: desce até achar chão (no máximo MAX_DROP).
		for (int drop = 0; drop <= MAX_DROP; drop++) {
			BlockPos candidate = ahead.below(drop);
			BlockPos floor = candidate.below();
			BlockState floorState = level.getBlockState(floor);
			VoxelShape floorShape = collision(level, floor);
			if (floorShape == null) {
				return null;
			}
			if (!floorShape.isEmpty() || !floorState.getFluidState().isEmpty()) {
				// Chão alto demais (em cima de uma cerca) não conta: o animal não sobe nele.
				if (drop == 0 && floorShape.max(Direction.Axis.Y) > MAX_CLIMB_HEIGHT) {
					return null;
				}
				return candidate.immutable();
			}
		}
		return null; // buraco fundo: o animal não pula nele
	}

	/**
	 * Diz se há espaço para o animal na posição (os pés) e na de cima (a cabeça).
	 *
	 * @param level o mundo
	 * @param feet  a posição dos pés
	 * @return {@code true} se as duas estão sem colisão
	 */
	private static boolean hasHeadroom(ServerLevel level, BlockPos feet) {
		return collisionEmpty(level, feet) && collisionEmpty(level, feet.above());
	}

	/**
	 * Diz se a posição não tem colisão (e está carregada).
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @return {@code true} se está livre
	 */
	private static boolean collisionEmpty(ServerLevel level, BlockPos pos) {
		VoxelShape shape = collision(level, pos);
		return shape != null && shape.isEmpty();
	}

	/**
	 * A forma de colisão do bloco (por onde não se passa), sem carregar chunks.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @return a forma, ou {@code null} se o chunk não está carregado
	 */
	private static @Nullable VoxelShape collision(ServerLevel level, BlockPos pos) {
		BlockState state = BlockReach.loadedState(level, pos);
		return state == null ? null : state.getCollisionShape(level, pos);
	}
}
