/*
 * JnpcNavigator.java: as "pernas" do JNPC. Recebe um destino, calcula o caminho e, a cada tick,
 * aperta as "teclas" certas (andar para frente, virar, pular) para seguir esse caminho.
 *
 * O PROBLEMA: o Minecraft só sabe calcular caminhos (PATHFINDING) para mobs. As classes que fazem
 * isso (PathFinder, WalkNodeEvaluator, GroundPathNavigation) exigem um objeto Mob
 * (NodeEvaluator.prepare(região, Mob) na 26.1.2). O JNPC é um jogador, não um mob.
 *
 * A SOLUÇÃO: um mob "fantasma". Criamos um zumbi (mesmo tamanho de um jogador: 0,6 x 1,95 bloco)
 * que NUNCA é adicionado ao mundo: ninguém o vê, ele não anda e não ataca. Antes de cada cálculo,
 * o fantasma é posto onde o JNPC está e o "navegador" dele calcula o caminho. O resultado é uma
 * lista de blocos (NÓS) por onde passar. Quem anda é o JNPC, seguindo esses nós.
 *
 * COMO O JNPC "ANDA": como um jogador de verdade. Num jogador, o cliente manda as teclas apertadas
 * e o jogo as guarda em zza (frente/trás), xxa (lados) e "jumping" (pulo). Depois, a física
 * (LivingEntity.aiStep -> travel) move o corpo. Aqui preenchemos esses mesmos campos e o
 * JnpcPlayer roda a física (doTick). Por isso o JNPC colide, cai, nada e sobe degraus como
 * qualquer jogador.
 *
 * LIMITES DA FASE 2: não abre portas, não quebra nem coloca blocos.
 *
 * CONEXÕES: cada JnpcPlayer tem um navegador (JnpcPlayer.navigator()); os comportamentos
 * (patrulhar, seguir, voltar para casa) pedem destinos a ele; o JnpcPlayer chama tick() a cada tick,
 * antes da física.
 */
package dev.istillhere.ai;

import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Calcula caminhos com um mob fantasma e conduz o JNPC por eles.
 */
public class JnpcNavigator {

	/**
	 * Maior distância (em blocos) que um caminho pode ter. Cobre o raio máximo padrão da patrulha
	 * (64, ver IStillHereConfig) com folga para desvios. Caminhos maiores custam mais CPU.
	 */
	private static final float MAX_PATH_LENGTH = 96.0F;

	/**
	 * Distância horizontal (ao quadrado, em blocos²) para considerar um nó "alcançado".
	 * 0,5 bloco: menor que a largura de um bloco, maior que o passo do jogador em um tick (~0,2).
	 */
	private static final double NODE_REACHED_DISTANCE_SQR = 0.5 * 0.5;

	/** Diferença de altura até a qual um nó conta como "no mesmo nível" do JNPC (em blocos). */
	private static final double NODE_REACHED_HEIGHT = 1.0;

	/**
	 * Distância (ao quadrado) e altura para considerar um nó alcançado no modo "correr + pular". Nesse
	 * modo o JNPC anda ~0,35 bloco por tick e passa metade do tempo no ar: com as tolerâncias normais
	 * ele pulava por cima do nó, voltava para pegá-lo e perdia a corrida (teste do ciclope, rodada 3).
	 */
	private static final double HOP_NODE_REACHED_DISTANCE_SQR = 1.5 * 1.5;
	private static final double HOP_NODE_REACHED_HEIGHT = 2.0;

	/**
	 * Se o próximo nó estiver mais alto que isso (em blocos), o JNPC pula. O jogador sobe sozinho
	 * degraus de até 0,6 bloco (lajes, escadas); um bloco inteiro exige pulo.
	 */
	private static final double JUMP_HEIGHT_THRESHOLD = 0.6;

	/** Só pula para um nó mais alto quando já está perto dele (distância horizontal² em blocos²). */
	private static final double JUMP_HORIZONTAL_DISTANCE_SQR = 1.5 * 1.5;

	/** Ticks sem sair do lugar até o caminho ser considerado "preso" e descartado. 40 ticks = 2 s. */
	private static final int STUCK_TICKS = 40;

	/** Quanto o JNPC precisa andar (em blocos) a cada STUCK_TICKS para não estar "preso". */
	private static final double STUCK_MIN_PROGRESS = 0.5;

	/** O JNPC conduzido por este navegador. */
	private final JnpcPlayer jnpc;

	/** O mob fantasma. Recriado quando o JNPC muda de dimensão (um mob pertence a um mundo só). */
	private @Nullable Zombie ghost;

	/** O caminho sendo seguido, ou {@code null} se o JNPC está parado. */
	private @Nullable Path path;

	/** Se deve correr (sprint) enquanto segue o caminho. */
	private boolean sprinting;

	/**
	 * Se deve pular sem parar enquanto corre (o "correr + pular" dos jogadores, que ganha velocidade:
	 * o pulo com sprint dá um impulso para a frente). Ligado só pela fuga de mobs da tag
	 * {@code jnpc_sprint_jump_from} (RaiderAvoidance); cada {@link #moveTo} novo desliga.
	 */
	private boolean sprintJump;

	/** Ticks desde a última checagem de "preso". */
	private int ticksSinceProgressCheck;

	/** Posição do JNPC na última checagem de "preso". */
	private Vec3 lastProgressPosition = Vec3.ZERO;

	/** {@code true} se o último caminho foi descartado por o JNPC estar preso. Lido pelos comportamentos. */
	private boolean stuck;

	/**
	 * Cria o navegador de um JNPC. Chamado no construtor do JnpcPlayer.
	 *
	 * @param jnpc o JNPC que este navegador vai conduzir
	 */
	public JnpcNavigator(JnpcPlayer jnpc) {
		this.jnpc = jnpc;
	}

	/**
	 * Calcula um caminho até o destino e começa a segui-lo.
	 *
	 * <p>O caminho só é calculado em chunks já carregados. Se o destino estiver longe demais ou
	 * inalcançável, o jogo pode devolver um caminho "parcial" (que leva o mais perto possível);
	 * ele é aceito e seguido.
	 *
	 * @param target   o bloco de destino
	 * @param accuracy a que distância (em blocos) do destino já conta como "chegou"
	 * @param sprint   {@code true} para correr
	 * @return {@code true} se há um caminho para seguir; {@code false} se nenhum foi encontrado
	 */
	public boolean moveTo(BlockPos target, int accuracy, boolean sprint) {
		Zombie pathMob = this.ghost();
		// Coloca o fantasma onde o JNPC está e diz que ele está no chão: o navegador dos mobs
		// recusa calcular caminho para quem está no ar (GroundPathNavigation.canUpdatePath).
		pathMob.snapTo(this.jnpc.getX(), this.jnpc.getY(), this.jnpc.getZ(), this.jnpc.getYRot(), 0.0F);
		pathMob.setOnGround(true);
		Path newPath = pathMob.getNavigation().createPath(target, accuracy);
		this.stuck = false;
		if (newPath == null || newPath.getNodeCount() == 0) {
			this.stop();
			return false;
		}
		this.path = newPath;
		this.sprinting = sprint;
		this.sprintJump = false; // quem quiser o pulo contínuo liga de novo depois (enableSprintJump)
		this.ticksSinceProgressCheck = 0;
		this.lastProgressPosition = this.jnpc.position();
		return true;
	}

	/**
	 * Diz se o JNPC está andando por um caminho.
	 *
	 * @return {@code true} se há um caminho sendo seguido
	 */
	public boolean isMoving() {
		return this.path != null;
	}

	/**
	 * Diz se o último caminho foi abandonado porque o JNPC não saía do lugar (parede, buraco,
	 * mob no caminho). Os comportamentos usam isso para escolher outro destino.
	 *
	 * @return {@code true} se o JNPC ficou preso no último caminho
	 */
	public boolean wasStuck() {
		return this.stuck;
	}

	/**
	 * O próximo bloco do caminho (para onde o JNPC está andando agora). Usado para não deixar o JNPC
	 * entrar numa vila com Mau Presságio (RaiderAvoidance).
	 *
	 * @return o bloco, ou {@code null} se não está andando
	 */
	public @Nullable BlockPos nextNodePos() {
		return this.path != null && !this.path.isDone() ? this.path.getNextNodePos() : null;
	}

	/**
	 * Liga o "correr + pular" no caminho atual: enquanto corre no chão, o JNPC pula sem parar, como
	 * um jogador fugindo. Chamar logo depois de {@link #moveTo} com {@code sprint = true}; sem
	 * corrida, não tem efeito (pular andando devagar não ganha velocidade).
	 */
	public void enableSprintJump() {
		this.sprintJump = true;
	}

	/** Para de andar: solta todas as "teclas" e esquece o caminho. */
	public void stop() {
		this.path = null;
		this.jnpc.zza = 0.0F;
		this.jnpc.xxa = 0.0F;
		this.jnpc.setJumping(false);
		this.jnpc.setSprinting(false);
	}

	/**
	 * Vira o rosto do JNPC para uma entidade (usado quando ele está parado perto de quem segue).
	 *
	 * @param entity a entidade a olhar
	 */
	public void lookAt(Entity entity) {
		this.jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, entity.getEyePosition());
	}

	/**
	 * Roda a cada tick, ANTES da física do JNPC: escolhe as "teclas" deste tick.
	 * Chamado pelo JnpcPlayer.tick().
	 */
	public void tick() {
		if (this.path == null) {
			return;
		}
		if (this.path.isDone()) {
			this.stop();
			return;
		}

		// Avança para o próximo nó quando o atual já foi alcançado.
		Vec3 node = Vec3.atBottomCenterOf(this.path.getNextNodePos());
		if (this.isReached(node)) {
			this.path.advance();
			if (this.path.isDone()) {
				this.stop();
				return;
			}
			node = Vec3.atBottomCenterOf(this.path.getNextNodePos());
		}

		if (this.checkStuck()) {
			return;
		}

		double dx = node.x - this.jnpc.getX();
		double dz = node.z - this.jnpc.getZ();
		this.face(dx, dz);
		this.jnpc.zza = 1.0F; // "W" apertado: andar para frente
		this.jnpc.xxa = 0.0F;
		this.jnpc.setSprinting(this.sprinting);

		// Pulo: nó mais alto e perto, bateu de lado numa parede, ou está na água (o jogador sobe
		// nadando segurando o pulo).
		double heightDifference = node.y - this.jnpc.getY();
		boolean climb = heightDifference > JUMP_HEIGHT_THRESHOLD && (dx * dx + dz * dz) < JUMP_HORIZONTAL_DISTANCE_SQR;
		boolean blocked = this.jnpc.horizontalCollision && this.jnpc.onGround();
		// Correr + pular: no chão e correndo, pula de novo. Não pula no último nó (chegando ao destino),
		// para não passar do ponto.
		boolean hop = this.sprintJump && this.sprinting && this.jnpc.onGround()
				&& this.path.getNextNodeIndex() < this.path.getNodeCount() - 1;
		this.jnpc.setJumping(climb || blocked || hop || this.jnpc.isInLiquid());
	}

	/**
	 * Diz se o JNPC já está em cima de um nó.
	 *
	 * @param node o centro do nó
	 * @return {@code true} se o JNPC já está em cima do nó
	 */
	private boolean isReached(Vec3 node) {
		double dx = node.x - this.jnpc.getX();
		double dz = node.z - this.jnpc.getZ();
		if (this.sprintJump) {
			return dx * dx + dz * dz < HOP_NODE_REACHED_DISTANCE_SQR && Math.abs(node.y - this.jnpc.getY()) < HOP_NODE_REACHED_HEIGHT;
		}
		return dx * dx + dz * dz < NODE_REACHED_DISTANCE_SQR && Math.abs(node.y - this.jnpc.getY()) < NODE_REACHED_HEIGHT;
	}

	/**
	 * Confere, a cada STUCK_TICKS, se o JNPC saiu do lugar. Se não saiu, descarta o caminho
	 * (o comportamento vai calcular outro ou escolher outro destino).
	 *
	 * @return {@code true} se o caminho foi descartado agora
	 */
	private boolean checkStuck() {
		if (++this.ticksSinceProgressCheck < STUCK_TICKS) {
			return false;
		}
		this.ticksSinceProgressCheck = 0;
		Vec3 now = this.jnpc.position();
		boolean noProgress = now.distanceTo(this.lastProgressPosition) < STUCK_MIN_PROGRESS;
		this.lastProgressPosition = now;
		if (noProgress) {
			this.stop();
			this.stuck = true;
			return true;
		}
		return false;
	}

	/**
	 * Vira o corpo, a cabeça e o olhar do JNPC na direção (dx, dz).
	 *
	 * <p>No Minecraft, o ângulo (yaw) 0 aponta para o sul (+Z) e cresce no sentido horário; a
	 * fórmula atan2 dá o ângulo a partir do leste (+X), por isso o "- 90".
	 *
	 * @param dx diferença em X até o alvo
	 * @param dz diferença em Z até o alvo
	 */
	public void face(double dx, double dz) {
		float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
		this.jnpc.setYRot(yaw);
		this.jnpc.setYHeadRot(yaw);
		this.jnpc.setYBodyRot(yaw);
		this.jnpc.setXRot(0.0F);
	}

	/**
	 * Devolve o mob fantasma do mundo atual do JNPC, criando-o se preciso.
	 *
	 * @return o zumbi fantasma (fora do mundo)
	 */
	private Zombie ghost() {
		if (this.ghost == null || this.ghost.level() != this.jnpc.level()) {
			// "new Zombie(level)" só cria o objeto Java; sem level.addFreshEntity ele não entra no mundo.
			Zombie created = new Zombie(this.jnpc.level());
			PathNavigation navigation = created.getNavigation();
			navigation.setRequiredPathLength(MAX_PATH_LENGTH); // caminhos longos (raio da patrulha)
			navigation.setCanOpenDoors(false);                 // a Fase 2 não abre portas
			navigation.setCanFloat(true);                      // pode atravessar água nadando
			this.ghost = created;
		}
		return this.ghost;
	}
}
