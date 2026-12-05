/*
 * ARQUIVO: OwnerNotices.java
 * PAPEL NO MOD: guarda avisos que o JNPC deixa para o dono ler no próximo login (ex.: "não consegui
 * guardar no Baú de Expedição: o baú está trancado").
 *
 * POR QUE UM ATTACHMENT: o dono está offline quando o problema acontece. O aviso fica num
 * attachment persistente do jogador, gravado no mesmo .dat do JNPC; quando o dono entra, ele lê
 * esse .dat, e BagDelivery mostra os avisos no chat e os apaga. Igual à bolsa de expedição.
 *
 * CONEXÕES: escrito por DepositBehavior; lido e apagado por BagDelivery; registrado em IStillHere.
 */
package dev.istillhere.bag;

import com.mojang.serialization.Codec;
import dev.istillhere.IStillHere;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Avisos pendentes para o dono.
 */
public final class OwnerNotices {

	/**
	 * Quantos avisos guardar no máximo. Se o JNPC repetir o mesmo problema muitas vezes, os mais
	 * antigos saem: o chat do dono não fica inundado no login.
	 */
	private static final int MAX_NOTICES = 10;

	/** O attachment: uma lista de textos, gravada no .dat do jogador. */
	public static final AttachmentType<List<String>> ATTACHMENT = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "owner_notices"),
			builder -> builder.persistent(Codec.STRING.listOf()).copyOnDeath());

	/** Construtor privado: a classe só tem métodos estáticos. */
	private OwnerNotices() {
	}

	/** Força o carregamento da classe para registrar o attachment (chamado em IStillHere.onInitialize). */
	public static void init() {
		// O trabalho está na inicialização do campo estático ATTACHMENT.
	}

	/**
	 * Acrescenta um aviso. Um aviso igual ao último não é repetido.
	 *
	 * @param player o JNPC (ou o jogador) que guarda o aviso
	 * @param text   o texto, já em português, como o dono vai ler
	 */
	public static void add(ServerPlayer player, String text) {
		List<String> notices = new ArrayList<>(player.getAttachedOrElse(ATTACHMENT, List.of()));
		if (!notices.isEmpty() && notices.getLast().equals(text)) {
			return;
		}
		notices.add(text);
		while (notices.size() > MAX_NOTICES) {
			notices.removeFirst();
		}
		player.setAttached(ATTACHMENT, List.copyOf(notices));
	}

	/**
	 * Tira e devolve todos os avisos (usado no login do dono).
	 *
	 * @param player o jogador
	 * @return os avisos, do mais antigo ao mais novo (vazio se não há)
	 */
	public static List<String> takeAll(ServerPlayer player) {
		List<String> notices = player.getAttachedOrElse(ATTACHMENT, List.of());
		player.removeAttached(ATTACHMENT);
		return notices;
	}
}
