/*
 * DropClaims.java: "reservas" de drops. Quando o JNPC corta uma cana, um bambu ou um cacto acima da
 * base, os pedaços de cima caem SOZINHOS no tick seguinte (o jogo confere que eles perderam o apoio e
 * os quebra, sem "quem quebrou"). Um jogador que corta cana pega esses itens porque está ali do lado;
 * o JNPC não pega nada do chão (DESIGN.md). Por isso, antes de cortar, a colheita reserva as posições
 * de cima para aquele JNPC por alguns segundos, e o ExpeditionBag.onBlockDrops manda os drops dessas
 * posições para a bolsa dele.
 *
 * SÓ NA MEMÓRIA: as reservas duram poucos ticks; um reinício no meio só faz os itens caírem no chão.
 *
 * CONEXÕES: claimColumn é chamado pelo HarvestWork; claimant, pelo ExpeditionBag.onBlockDrops.
 */
package dev.istillhere.bag;

import dev.istillhere.jnpc.JnpcPlayer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * Posições cujos drops vão para a bolsa de um JNPC, por pouco tempo.
 */
public final class DropClaims {

	/**
	 * Quanto tempo (ticks) uma reserva vale. 100 ticks = 5 s: o bambu, o mais alto, cai um pedaço
	 * por tick, então 16 pedaços levam menos de 1 s; o resto é folga.
	 */
	private static final int CLAIM_TICKS = 100;

	/** Altura máxima (blocos) reservada acima do corte. O bambu chega a 16. */
	private static final int MAX_COLUMN = 32;

	/**
	 * Uma reserva.
	 *
	 * @param jnpc     UUID do JNPC que cortou
	 * @param expireAt tempo do jogo (getGameTime) em que a reserva acaba
	 */
	private record Claim(UUID jnpc, long expireAt) {
	}

	/** As reservas ativas, pela posição (dimensão + bloco). */
	private static final Map<GlobalPos, Claim> CLAIMS = new HashMap<>();

	/** Construtor privado: a classe só tem métodos estáticos. */
	private DropClaims() {
	}

	/**
	 * Reserva a coluna acima de um bloco que o JNPC vai cortar: todas as posições seguidas, para
	 * cima, que não são ar (o resto da planta e o que estiver em cima dela, como a flor do cacto).
	 *
	 * @param jnpc o JNPC
	 * @param cut  o bloco que ele vai cortar (não entra: esse já tem "quem quebrou")
	 */
	public static void claimColumn(JnpcPlayer jnpc, BlockPos cut) {
		ServerLevel level = jnpc.level();
		long expireAt = level.getGameTime() + CLAIM_TICKS;
		BlockPos pos = cut.above();
		for (int i = 0; i < MAX_COLUMN && pos.getY() <= level.getMaxY() && !level.getBlockState(pos).isAir(); i++) {
			CLAIMS.put(GlobalPos.of(level.dimension(), pos), new Claim(jnpc.getUUID(), expireAt));
			pos = pos.above();
		}
	}

	/**
	 * Diz de qual JNPC são os drops de uma posição (se ela estiver reservada e o JNPC ainda existir).
	 * Aproveita para apagar as reservas vencidas.
	 *
	 * @param level o mundo
	 * @param pos   a posição do bloco que soltou os drops
	 * @return o JNPC, ou {@code null} se a posição não está reservada
	 */
	public static @Nullable JnpcPlayer claimant(ServerLevel level, BlockPos pos) {
		if (CLAIMS.isEmpty()) {
			return null;
		}
		long now = level.getGameTime();
		CLAIMS.values().removeIf(claim -> claim.expireAt() < now);
		Claim claim = CLAIMS.remove(GlobalPos.of(level.dimension(), pos));
		if (claim == null) {
			return null;
		}
		return level.getServer().getPlayerList().getPlayer(claim.jnpc()) instanceof JnpcPlayer jnpc ? jnpc : null;
	}
}
