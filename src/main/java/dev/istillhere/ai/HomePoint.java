/*
 * HomePoint.java: a "base" do JNPC, o centro da patrulha e o destino da volta para casa.
 *
 * Regra do DESIGN.md ("Regras de patrulha e seguir"): a base é o ponto de renascimento do jogador:
 * a cama (mundo normal) ou a âncora de renascimento (Nether); sem nenhum dos dois, o spawn do mundo.
 *
 * Em vez de reescrever essa regra, o mod pergunta ao próprio jogo "onde este jogador renasceria?"
 * (ServerPlayer.findRespawnPositionAndUseSpawnBlock). O jogo já confere se a cama ainda existe, se a
 * âncora tem carga, e cai no spawn do mundo quando não há nada. Mods que mudam o renascimento
 * (eventos do NeoForge) também são respeitados.
 *
 * CONEXÕES: calculada pelo JnpcBrain; usada pela patrulha e pela volta para casa.
 */
package dev.istillhere.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Base do JNPC: dimensão, posição e direção em que ele ficaria de pé ao renascer.
 *
 * @param level    a dimensão da base
 * @param position o ponto exato (pés do jogador)
 * @param yaw      a direção do olhar ao renascer
 */
public record HomePoint(ServerLevel level, Vec3 position, float yaw) {

	/**
	 * Calcula a base do jogador agora.
	 *
	 * <p>{@code false} no primeiro argumento: só consulta, sem gastar uma carga da âncora de
	 * renascimento. {@code DO_NOTHING}: não faz nada "depois do teleporte" (não há teleporte aqui).
	 *
	 * @param player o JNPC (tem os mesmos dados de renascimento do jogador)
	 * @return a base
	 */
	public static HomePoint of(ServerPlayer player) {
		TeleportTransition transition = player.findRespawnPositionAndUseSpawnBlock(false, TeleportTransition.DO_NOTHING);
		return new HomePoint(transition.newLevel(), transition.position(), transition.yRot());
	}

	/**
	 * O bloco da base (para pedir caminhos).
	 *
	 * @return a posição de bloco
	 */
	public BlockPos blockPos() {
		return BlockPos.containing(this.position);
	}

	/**
	 * Distância horizontal (sem contar a altura) entre uma entidade e a base.
	 *
	 * @param player a entidade (o JNPC, ou um mob, no combate da patrulha)
	 * @return a distância em blocos, ou infinito se estiverem em dimensões diferentes
	 */
	public double horizontalDistanceTo(Entity player) {
		if (player.level() != this.level) {
			return Double.POSITIVE_INFINITY;
		}
		double dx = player.getX() - this.position.x;
		double dz = player.getZ() - this.position.z;
		return Math.sqrt(dx * dx + dz * dz);
	}
}
