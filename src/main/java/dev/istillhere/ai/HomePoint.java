/*
 * ARQUIVO: HomePoint.java
 * PAPEL NO MOD: a "base" do JNPC: o lugar em volta do qual ele patrulha e para onde ele volta.
 *
 * REGRA (decidida na Fase 2): a base é o ponto de respawn do jogador, ou seja, a cama (mundo
 * normal) ou a âncora de renascimento (Nether). Sem nenhum dos dois, é o spawn do mundo.
 *
 * COMO É CALCULADA: usamos o mesmo método que o jogo usa para decidir onde o jogador renasce
 * (ServerPlayer.findRespawnPositionAndUseSpawnBlock). Vantagens:
 *  - devolve uma posição segura AO LADO da cama ou da âncora (onde o jogador "levanta");
 *  - se a cama foi quebrada ou a âncora está sem carga, cai sozinho no spawn do mundo.
 * O primeiro argumento "false" diz para NÃO gastar uma carga da âncora (só estamos consultando).
 * ARMADILHA: o cálculo lê blocos na base, o que pode carregar o chunk de lá (leitura síncrona).
 * Por isso só é feito quando o comportamento começa ou na viagem para casa, nunca a cada tick.
 *
 * CONEXÕES: calculado por JnpcBrain; usado pelos comportamentos e pelo JnpcManager (viagem).
 */
package dev.istillhere.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * A base do JNPC.
 *
 * @param level    a dimensão da base
 * @param position a posição segura onde o JNPC fica de pé na base
 * @param yaw      para onde o JNPC olha ao aparecer na base
 */
public record HomePoint(ServerLevel level, Vec3 position, float yaw) {

	/**
	 * Calcula a base de um jogador (ou JNPC).
	 *
	 * @param player o JNPC (tem o mesmo ponto de respawn do dono)
	 * @return a base
	 */
	public static HomePoint of(ServerPlayer player) {
		// DO_NOTHING: o método pede uma ação "depois do teleporte"; não vamos teleportar, só consultar.
		TeleportTransition transition = player.findRespawnPositionAndUseSpawnBlock(false, TeleportTransition.DO_NOTHING);
		return new HomePoint(transition.newLevel(), transition.position(), transition.yRot());
	}

	/** @return o bloco da base */
	public BlockPos blockPos() {
		return BlockPos.containing(this.position);
	}

	/**
	 * Distância horizontal (sem contar a altura) entre a base e um jogador na mesma dimensão.
	 *
	 * @param player o JNPC
	 * @return a distância em blocos, ou infinito se estiverem em dimensões diferentes
	 */
	public double horizontalDistanceTo(ServerPlayer player) {
		if (player.level() != this.level) {
			return Double.POSITIVE_INFINITY;
		}
		double dx = player.getX() - this.position.x;
		double dz = player.getZ() - this.position.z;
		return Math.sqrt(dx * dx + dz * dz);
	}
}
