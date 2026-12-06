/*
 * FarDeposit.java: a ida ao Baú de Expedição no cálculo longe (Fase 4, etapa 7c).
 *
 * Quando o rendimento longe (FarWork) enche a bolsa, o JNPC "vai" ao Baú de Expedição: o tempo de ida
 * e volta sai do tempo de trabalho e a bolsa é guardada de verdade no baú, com o chunk do baú
 * carregado só naquele instante. Depois o trabalho continua com a bolsa vazia.
 *
 * REGRAS (decisões do usuário de 2026-12-06):
 *  - baú em outra dimensão (o JNPC não conhece portais): não vai; a bolsa fica para o login;
 *  - permissão: o mesmo evento de clique com o botão direito que os mods de claim escutam
 *    (ExpeditionChest.depositByEvent), sem abrir a tela. Vale para o dono que entrou e também para o
 *    JNPC que está voltando ao mundo: neste momento do spawn ele ainda não tem conexão, e o clique de
 *    verdade (que abre a tela e manda pacotes) não pode ser usado;
 *  - o tempo de ida e volta usa a velocidade da viagem para casa (patrol.travel_speed), sem o freio
 *    anti-farm (andar não é trabalho).
 *
 * CHUNK CARREGADO SÓ NAQUELE INSTANTE: level.getChunk carrega o chunk do baú na hora (lendo do disco),
 * sem ticket nenhum. O jogo o descarrega sozinho logo depois, como qualquer chunk sem ninguém perto.
 *
 * CONEXÕES: chamado pelo FarWork (minerar/coletar e caça longe); usa o ToDoListBook (onde está o
 * baú) e o ExpeditionChest (depósito).
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.PendingReplant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;

/**
 * Depósito da bolsa no Baú de Expedição durante o cálculo longe. Classe só com métodos estáticos.
 */
public final class FarDeposit {

	/** Ticks por segundo do jogo. */
	private static final double TICKS_PER_SECOND = 20.0;

	/** Valor devolvido por {@link #tryDeposit} quando nada foi guardado. */
	public static final long NOT_DEPOSITED = -1L;

	/** Classe só de métodos estáticos: ninguém cria um objeto dela. */
	private FarDeposit() {
	}

	/**
	 * Leva a bolsa ao Baú de Expedição do livro, se der.
	 *
	 * <p>ORDEM: acha o baú no livro → confere a dimensão → mede a ida e volta → carrega o chunk do baú
	 * → deposita (o depósito confere o bloco, a área, a tranca e o evento de clique).
	 *
	 * @param player quem tem a bolsa (o JNPC voltando ao mundo, ou o dono que entrou), no lugar onde o
	 *               JNPC trabalhava
	 * @param record a ficha da sessão longe (mudas reservadas para replantio 2x2 ficam na bolsa)
	 * @return os ticks gastos na ida e volta, ou {@link #NOT_DEPOSITED} se nada foi guardado
	 */
	public static long tryDeposit(ServerPlayer player, JnpcRecord record) {
		Optional<GlobalPos> found = ToDoListBook.findExpeditionChest(player);
		if (found.isEmpty()) {
			IStillHere.LOGGER.info("Far deposit of {}: no expedition chest in the book; the bag stays for the login", player.getPlainTextName());
			return NOT_DEPOSITED;
		}
		GlobalPos chest = found.get();
		ServerLevel level = player.level();
		if (!chest.dimension().equals(level.dimension())) {
			IStillHere.LOGGER.info("Far deposit of {}: the expedition chest is in another dimension; the bag stays for the login",
					player.getPlainTextName());
			return NOT_DEPOSITED;
		}
		Vec3 target = Vec3.atCenterOf(chest.pos());
		double dx = target.x - player.getX();
		double dz = target.z - player.getZ();
		double distance = Math.sqrt(dx * dx + dz * dz);
		long tripTicks = (long) Math.ceil(2.0 * distance / IStillHereConfig.PATROL_TRAVEL_SPEED.get() * TICKS_PER_SECOND);

		level.getChunk(chest.pos()); // carrega o chunk do baú agora (ver o cabeçalho)
		ExpeditionChest.Result result = ExpeditionChest.depositByEvent(player, level, chest.pos(), reservedSaplings(record));
		if (result.problem() != null || result.deposited() <= 0) {
			IStillHere.LOGGER.info("Far deposit of {} at {}: nothing stored ({})", player.getPlainTextName(), chest.pos().toShortString(),
					result.problem() != null ? result.problem() : "the chest is full");
			return NOT_DEPOSITED;
		}
		IStillHere.LOGGER.info("Far deposit of {} at {}: {} item(s) stored, {} left in the bag, trip of {} s",
				player.getPlainTextName(), chest.pos().toShortString(), result.deposited(), result.left(), tripTicks / 20L);
		return tripTicks;
	}

	/**
	 * As mudas reservadas para replantios 2x2 (a mesma conta do JnpcBrain.reservedSaplings, a partir da
	 * ficha, porque o cérebro ainda não existe neste momento).
	 *
	 * @param record a ficha
	 * @return item → quantas mudas ficam na bolsa
	 */
	private static Map<Item, Integer> reservedSaplings(JnpcRecord record) {
		Map<Item, Integer> keep = new HashMap<>();
		for (PendingReplant pending : record.pendingReplants()) {
			keep.merge(pending.sapling(), PendingReplant.SQUARE_SAPLINGS, Integer::sum);
		}
		return keep;
	}
}
