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
 *    (ExpeditionChest.depositByEvent), sem abrir a tela. Vale para o jogador que entrou e também para o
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
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.PendingReplant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
	 * @param player quem tem a bolsa (o JNPC voltando ao mundo, ou o jogador que entrou), no lugar onde o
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
	 * Guarda a bolsa no baú e põe nela o que tinha sobrado ({@code overflow}), repetindo a ida ao baú
	 * enquanto ainda sobrar algo e o baú aceitar (Fase 5, etapa 2). Ex.: bolsa de 1 espaço e um
	 * esqueleto que solta ossos e flechas: depois da primeira ida, as flechas ainda não cabem; uma
	 * segunda ida resolve. Cada ida guarda pelo menos uma pilha (senão tryDeposit devolve
	 * NOT_DEPOSITED), então o laço sempre acaba.
	 *
	 * @param player   quem tem a bolsa
	 * @param record   a ficha da sessão longe
	 * @param overflow as pilhas que não couberam; ao voltar, fica só o que se perdeu (vazia se coube tudo)
	 * @return os ticks gastos nas idas, ou {@link #NOT_DEPOSITED} se a primeira ida falhou (nada guardado)
	 */
	public static long depositAndInsert(ServerPlayer player, JnpcRecord record, List<ItemStack> overflow) {
		long total = 0L;
		boolean any = false;
		while (!overflow.isEmpty()) {
			long trip = tryDeposit(player, record);
			if (trip == NOT_DEPOSITED) {
				break; // o baú não aceita mais: o que sobrou fica na lista (perdido)
			}
			any = true;
			total += trip;
			for (ItemStack drop : overflow) {
				ExpeditionBag.insert(player, drop); // diminui "drop" no que coube
			}
			overflow.removeIf(ItemStack::isEmpty);
		}
		return any ? total : NOT_DEPOSITED;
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
