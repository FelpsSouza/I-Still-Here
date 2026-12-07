/*
 * OwnerNotices.java: avisos que o JNPC deixa para o jogador ler no chat no próximo login (ex.: "não
 * consegui guardar a bolsa no Baú de Expedição: o baú está cheio").
 *
 * POR QUE UM ATTACHMENT: o jogador está offline quando o problema acontece. O aviso fica num attachment
 * do jogador (ModAttachments.OWNER_NOTICES), gravado no mesmo playerdata/<uuid>.dat que o JNPC usa.
 * Quando o jogador entra, ele lê esse .dat, e o BagDelivery mostra os avisos no chat e os apaga. É o
 * mesmo caminho da bolsa de expedição.
 *
 * LIMITE (DESIGN.md): no máximo 10 avisos guardados. Se o JNPC repetir problemas, os mais antigos
 * saem, para o chat do jogador não ser inundado. Um aviso igual ao último não é repetido.
 *
 * CONEXÕES: escrito pelo DepositBehavior e pelo JnpcBrain (bolsa cheia sem baú); lido e apagado pelo
 * BagDelivery; o attachment é registrado em ModAttachments.
 */
package dev.istillhere.bag;

import dev.istillhere.data.ModAttachments;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;

/**
 * Avisos pendentes para o jogador.
 */
public final class OwnerNotices {

	/**
	 * Quantos avisos guardar no máximo (DESIGN.md, "Regras da bolsa e do Baú de Expedição"). Para
	 * mudar, troque aqui e no DESIGN.md.
	 */
	public static final int MAX_NOTICES = 10;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private OwnerNotices() {
	}

	/**
	 * Acrescenta um aviso. Um aviso igual ao último não é repetido; acima de MAX_NOTICES, o mais
	 * antigo sai.
	 *
	 * @param player o JNPC (os avisos viajam no .dat dele até o jogador)
	 * @param text   o texto, já em português, como o jogador vai ler
	 */
	public static void add(ServerPlayer player, String text) {
		List<String> notices = new ArrayList<>(player.getData(ModAttachments.OWNER_NOTICES.get()));
		if (!notices.isEmpty() && notices.getLast().equals(text)) {
			return;
		}
		notices.add(text);
		while (notices.size() > MAX_NOTICES) {
			notices.removeFirst();
		}
		player.setData(ModAttachments.OWNER_NOTICES.get(), List.copyOf(notices));
	}

	/**
	 * Tira e devolve todos os avisos (usado no login do jogador).
	 *
	 * <p>{@code removeData} apaga o attachment: o .dat seguinte já sai sem os avisos.
	 *
	 * @param player o jogador
	 * @return os avisos, do mais antigo ao mais novo (vazia se não há)
	 */
	public static List<String> takeAll(ServerPlayer player) {
		List<String> notices = player.getExistingDataOrNull(ModAttachments.OWNER_NOTICES.get());
		if (notices == null) {
			return List.of();
		}
		player.removeData(ModAttachments.OWNER_NOTICES.get());
		return notices;
	}
}
