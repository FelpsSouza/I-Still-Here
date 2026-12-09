/*
 * BlockReach.java: as regras de "chegar perto, ver e alcançar um bloco", iguais às de um jogador.
 * Usadas por quem quebra blocos andando pelo mundo: minerar/coletar (GatherBehavior) e a colheita da
 * patrulha (HarvestWork).
 *
 * O QUE TEM AQUI:
 *  - loadedState: ler um bloco só se o chunk já estiver carregado (nunca força carregar);
 *  - isOpen / hasOpenFace: posição "aberta" (sem colisão e sem líquido), por onde o JNPC vê o bloco;
 *  - canHit: o JNPC alcança o bloco com o braço e o vê (raycast), sem parede no meio;
 *  - canHitSafely / isUnderFeet: o mesmo, recusando o bloco em que o JNPC pisa (Fase 5: ele cavava
 *    o próprio chão e caía);
 *  - approachPoint / standingSpot: onde ficar de pé para quebrar um bloco (nunca em cima dele).
 *
 * Saiu do GatherBehavior na etapa 6 da Fase 3 (sem mudar o comportamento), para a patrulha usar o
 * mesmo código.
 *
 * CONEXÕES: só métodos estáticos; usado por GatherBehavior e HarvestWork.
 */
package dev.istillhere.ai;

import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/**
 * Regras de alcance e visão de blocos, compartilhadas pelos comportamentos que quebram blocos.
 */
public final class BlockReach {

	/**
	 * Até quantos blocos abaixo de uma posição aberta o JNPC procura um chão para ficar de pé. 4 = ele
	 * fica no chão e ainda alcança com o braço um bloco cuja face de baixo está 4 blocos acima dos pés
	 * (o topo de um carvalho comum, depois de cortar o tronco de baixo).
	 */
	static final int MAX_FLOOR_SEARCH = 4;

	/**
	 * Quanto o ponto mirado entra na face do bloco, na conferência "consigo ver o bloco?". 0,45 =
	 * quase no centro da face, mas ainda dentro do bloco (0,5 seria a superfície exata, e o raio às
	 * vezes pararia antes por imprecisão de conta).
	 */
	static final double FACE_AIM_OFFSET = 0.45;

	/**
	 * Quanto os pontos extras da mira se afastam do centro da face (para os lados). Um jogador mira
	 * qualquer ponto da face, não só o centro: por um buraco estreito, às vezes só a beirada aparece.
	 * 0,35 = perto das quinas, mas ainda dentro da face.
	 */
	static final double FACE_EDGE_OFFSET = 0.35;

	/**
	 * Folga de conta para "a face de cima do bloco está na altura dos pés" (os pés nunca ficam
	 * exatamente na altura inteira, por imprecisão das contas de física).
	 */
	static final double FEET_EPSILON = 0.01;

	/**
	 * Até quanto abaixo dos pés a face de cima de um bloco ainda conta como "o chão" do JNPC. 0,5 cobre
	 * o JNPC no meio de um pulo pequeno ou descendo um degrau; mais fundo, o bloco não o segura.
	 */
	static final double SUPPORT_DEPTH = 0.5;

	/** As faces vizinhas, com as laterais primeiro: ao escolher onde ficar, ao lado é melhor que em cima. */
	static final Direction[] APPROACH_ORDER = {
			Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP, Direction.DOWN};

	/**
	 * Diz se um bloco tem pelo menos uma face aberta (é por ela que o JNPC o vê e alcança).
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return {@code true} se algum vizinho é uma posição aberta
	 */
	public static boolean hasOpenFace(ServerLevel level, BlockPos pos) {
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor != null && isOpen(level, neighborPos, neighbor)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Uma posição "aberta": sem colisão (ar, grama, flores) e sem líquido. É por uma face aberta que o
	 * JNPC vê e alcança o bloco.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @param state o bloco nela
	 * @return {@code true} se é aberta
	 */
	public static boolean isOpen(ServerLevel level, BlockPos pos, BlockState state) {
		return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty();
	}

	/**
	 * O ponto mirado numa face do bloco (quase no centro da face, ver FACE_AIM_OFFSET).
	 *
	 * @param pos       o bloco
	 * @param direction a face
	 * @return o ponto
	 */
	static Vec3 faceAim(BlockPos pos, Direction direction) {
		return Vec3.atCenterOf(pos).add(direction.getStepX() * FACE_AIM_OFFSET, direction.getStepY() * FACE_AIM_OFFSET,
				direction.getStepZ() * FACE_AIM_OFFSET);
	}

	/**
	 * Os pontos que o JNPC tenta mirar numa face: o centro e mais 4 perto das quinas.
	 *
	 * <p>As duas direções "de lado" da face são os eixos que não são o da própria face (ex.: na face
	 * de cima, os lados são x e z).
	 *
	 * @param pos       o bloco
	 * @param direction a face
	 * @return os pontos, o centro primeiro
	 */
	static List<Vec3> faceAims(BlockPos pos, Direction direction) {
		Vec3 center = faceAim(pos, direction);
		List<Vec3> aims = new ArrayList<>();
		aims.add(center);
		Direction.Axis[] sideAxes = switch (direction.getAxis()) {
			case X -> new Direction.Axis[] {Direction.Axis.Y, Direction.Axis.Z};
			case Y -> new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Z};
			case Z -> new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Y};
		};
		for (double first : new double[] {-FACE_EDGE_OFFSET, FACE_EDGE_OFFSET}) {
			for (double second : new double[] {-FACE_EDGE_OFFSET, FACE_EDGE_OFFSET}) {
				aims.add(center.add(axisOffset(sideAxes[0], first)).add(axisOffset(sideAxes[1], second)));
			}
		}
		return aims;
	}

	/**
	 * Um deslocamento só num eixo.
	 *
	 * @param axis   o eixo
	 * @param amount quanto
	 * @return o vetor
	 */
	private static Vec3 axisOffset(Direction.Axis axis, double amount) {
		return switch (axis) {
			case X -> new Vec3(amount, 0, 0);
			case Y -> new Vec3(0, amount, 0);
			case Z -> new Vec3(0, 0, amount);
		};
	}

	/**
	 * Diz se o JNPC alcança o bloco com o braço e o vê por alguma face aberta, sem nada sólido no meio
	 * (como um jogador: não dá para quebrar através de uma parede).
	 *
	 * <p>RAYCAST (level.clip): o jogo traça uma linha reta dos olhos até um ponto e diz qual o primeiro
	 * bloco sólido no caminho. Se for o próprio alvo, o JNPC o vê.
	 *
	 * @param jnpc o JNPC
	 * @param pos  o bloco
	 * @return {@code true} se pode quebrar dali
	 */
	public static boolean canHit(JnpcPlayer jnpc, BlockPos pos) {
		if (!jnpc.isWithinBlockInteractionRange(pos, 0.0)) {
			return false;
		}
		return canSee(jnpc.level(), jnpc.getEyePosition(), pos, CollisionContext.of(jnpc));
	}

	/**
	 * Como {@link #canHit}, mas recusa o bloco em que o JNPC está pisando. Use esta para decidir
	 * "posso quebrar daqui?": quebrar o próprio chão faz o JNPC cair no buraco e, repetindo, cavar
	 * para baixo sem parar (visto nos testes com o Watcher, Fase 5). Um jogador quebra o bloco do lado
	 * e não o de baixo dos pés.
	 *
	 * @param jnpc o JNPC
	 * @param pos  o bloco
	 * @return {@code true} se alcança, vê e o bloco não está embaixo dos pés
	 */
	public static boolean canHitSafely(JnpcPlayer jnpc, BlockPos pos) {
		return !isUnderFeet(jnpc, pos) && canHit(jnpc, pos);
	}

	/**
	 * Diz se o bloco está segurando o JNPC: fica logo abaixo dos pés e embaixo da "caixa" dele.
	 *
	 * <p>CAIXA DE COLISÃO (bounding box): o retângulo invisível que ocupa o espaço da entidade. O
	 * jogador tem 0,6 de largura, então pode estar pisando em até 4 blocos ao mesmo tempo (na quina);
	 * todos contam.
	 *
	 * @param jnpc o JNPC
	 * @param pos  o bloco
	 * @return {@code true} se quebrá-lo deixaria o JNPC sem chão
	 */
	public static boolean isUnderFeet(JnpcPlayer jnpc, BlockPos pos) {
		AABB box = jnpc.getBoundingBox();
		double top = pos.getY() + 1.0; // a face de cima do bloco
		if (top > box.minY + FEET_EPSILON || top < box.minY - SUPPORT_DEPTH) {
			return false; // acima dos pés, ou fundo demais para ser o chão
		}
		return pos.getX() < box.maxX && pos.getX() + 1 > box.minX && pos.getZ() < box.maxZ && pos.getZ() + 1 > box.minZ;
	}

	/**
	 * Diz se, de olhos num ponto, dá para ver o bloco por alguma face aberta, sem nada sólido no meio
	 * (a parte "vê" de canHit, sem o alcance). Separada para a torre de blocos (PillarClimb) testar a
	 * visão de onde os olhos do JNPC VÃO ficar no topo, antes de construir.
	 *
	 * @param level    o mundo
	 * @param eyes     de onde olha
	 * @param pos      o bloco
	 * @param collider o "contexto de colisão" do JNPC (para blocos cuja colisão depende de quem olha)
	 * @return {@code true} se vê
	 */
	public static boolean canSee(ServerLevel level, Vec3 eyes, BlockPos pos, CollisionContext collider) {
		for (Direction direction : Direction.values()) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor == null || !isOpen(level, neighborPos, neighbor)) {
				continue;
			}
			for (Vec3 aim : faceAims(pos, direction)) {
				// COLLIDER: só blocos com colisão param a linha (grama e flores não). Fluid.NONE: água não para.
				BlockHitResult hit = level.clip(new ClipContext(eyes, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, collider));
				if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Escolhe para onde andar para quebrar o bloco: um lugar de pé junto a uma face aberta dele (as
	 * laterais primeiro, ver APPROACH_ORDER); sem nenhum, a própria posição aberta vizinha.
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return a posição, ou {@code null} se nenhuma face está aberta
	 */
	public static @Nullable BlockPos approachPoint(ServerLevel level, BlockPos pos) {
		BlockPos fallback = null;
		for (Direction direction : APPROACH_ORDER) {
			BlockPos neighborPos = pos.relative(direction);
			BlockState neighbor = loadedState(level, neighborPos);
			if (neighbor != null && isOpen(level, neighborPos, neighbor)) {
				BlockPos spot = standingSpot(level, neighborPos);
				if (spot != null && !spot.below().equals(pos)) {
					return spot;
				}
				if (direction == Direction.UP) {
					// Só a face de cima aberta (ex.: chão de pedra): ficar de pé EM CIMA do alvo faria o
					// JNPC quebrar o próprio chão e cair (Fase 5). Fica ao lado, no bloco vizinho, e
					// alcança a face de cima com o braço, como um jogador.
					BlockPos beside = besideTopFace(level, pos);
					if (beside != null) {
						return beside;
					}
					continue; // o espaço em cima do alvo não serve nem de último recurso
				}
				if (fallback == null) {
					fallback = neighborPos;
				}
			}
		}
		// Nenhum lugar para ficar de pé encostado no bloco (ex.: folhas baixas em volta do tronco):
		// anda até o vizinho aberto mesmo; o navegador leva o JNPC o mais perto possível e, se as
		// folhas taparem a visão, tryClearView abre caminho.
		return fallback;
	}

	/**
	 * Um lugar de pé AO LADO de um bloco cuja face de cima está aberta: nos 4 vizinhos do espaço logo
	 * acima dele, descendo até achar chão (standingSpot), sem nunca ficar em cima do próprio bloco.
	 *
	 * @param level o mundo
	 * @param pos   o bloco
	 * @return a posição dos pés, ou {@code null} se não há onde ficar ao lado
	 */
	private static @Nullable BlockPos besideTopFace(ServerLevel level, BlockPos pos) {
		BlockPos above = pos.above();
		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos open = above.relative(side);
			BlockState state = loadedState(level, open);
			if (state == null || !isOpen(level, open, state)) {
				continue;
			}
			BlockPos spot = standingSpot(level, open);
			if (spot != null && !spot.below().equals(pos)) {
				return spot;
			}
		}
		return null;
	}

	/**
	 * Onde o JNPC fica de pé para usar uma posição aberta: desce dela até achar chão (no máximo
	 * MAX_FLOOR_SEARCH blocos). Ex.: o espaço aberto embaixo de um tronco alto fica no ar; o JNPC
	 * fica no chão logo abaixo e alcança o tronco com o braço. O lugar precisa ter espaço para a
	 * cabeça (o JNPC tem quase 2 blocos de altura): um buraco de 1 bloco de altura não serve.
	 *
	 * @param level o mundo
	 * @param open  a posição aberta
	 * @return a posição dos pés, ou {@code null} se não há onde ficar (vazio, penhasco, buraco baixo)
	 */
	public static @Nullable BlockPos standingSpot(ServerLevel level, BlockPos open) {
		BlockPos feet = open;
		for (int i = 0; i < MAX_FLOOR_SEARCH; i++) {
			BlockPos belowPos = feet.below();
			BlockState below = loadedState(level, belowPos);
			if (below == null) {
				return null;
			}
			if (!isOpen(level, belowPos, below)) {
				if (!below.getFluidState().isEmpty()) {
					return null; // "chão" de líquido não serve
				}
				BlockPos headPos = feet.above();
				BlockState head = loadedState(level, headPos);
				return head != null && isOpen(level, headPos, head) ? feet : null;
			}
			feet = belowPos;
		}
		return null;
	}

	/**
	 * Lê um bloco só se o chunk dele já estiver carregado.
	 *
	 * <p>ARMADILHA: level.getBlockState num chunk descarregado faz o servidor CARREGAR (ou até gerar)
	 * o chunk na hora, o que trava o jogo. getChunkNow devolve {@code null} em vez disso.
	 *
	 * @param level o mundo
	 * @param pos   a posição
	 * @return o bloco, ou {@code null} se o chunk não está carregado
	 */
	public static @Nullable BlockState loadedState(ServerLevel level, BlockPos pos) {
		// ">> 4" divide por 16: o número do chunk (cada chunk tem 16x16 blocos).
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		return chunk == null ? null : chunk.getBlockState(pos);
	}

	/** Construtor privado: a classe só tem métodos estáticos. */
	private BlockReach() {
	}
}
