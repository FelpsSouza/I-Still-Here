/*
 * ModNetwork.java: o canal de rede do mod, usado (por enquanto) só para exigir o mod no cliente.
 *
 * Regra do DESIGN.md: o mod é obrigatório no cliente e no servidor. O neoforge.mods.toml não garante
 * isso sozinho. Quem garante é a "negociação de rede" do NeoForge: quando um jogador conecta, o servidor
 * e o cliente comparam a lista de pacotes de mod que cada um conhece. Se o servidor tem um pacote
 * OBRIGATÓRIO (não opcional) que o cliente não conhece, a conexão é recusada. Isso vale para clientes
 * NeoForge sem o mod e também para clientes sem NeoForge (vanilla).
 *
 * CONEXÕES: registrado no construtor de IStillHere (event bus do mod). TODO(fase7): os pacotes das
 * telas (GUIs) do mod entram aqui.
 */
package dev.istillhere.network;

import dev.istillhere.IStillHere;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registro dos pacotes de rede do mod.
 */
public final class ModNetwork {

	/**
	 * Versão do protocolo de rede do mod. Cliente e servidor precisam ter a mesma; se um dia o formato
	 * de algum pacote mudar, aumente este número para que versões diferentes do mod não se conectem.
	 */
	private static final String PROTOCOL_VERSION = "1";

	/** Só métodos estáticos: ninguém cria um ModNetwork. */
	private ModNetwork() {
	}

	/**
	 * Pacote "o mod está aqui". Nunca é enviado: existe só para entrar na negociação como pacote
	 * obrigatório (ver o cabeçalho do arquivo). Não carrega dados.
	 */
	public record ModPresencePayload() implements CustomPacketPayload {

		/** Identificador do pacote na rede: {@code i_still_here:presence}. */
		public static final CustomPacketPayload.Type<ModPresencePayload> TYPE =
				new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "presence"));

		/** Codec de rede: como o pacote não tem dados, "unit" sempre devolve o mesmo objeto vazio. */
		public static final StreamCodec<RegistryFriendlyByteBuf, ModPresencePayload> STREAM_CODEC =
				StreamCodec.unit(new ModPresencePayload());

		/** @return o tipo do pacote (exigido pela interface CustomPacketPayload) */
		@Override
		public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/**
	 * Evento do event bus do MOD que pede o registro dos pacotes. Chamado uma vez, ao carregar o jogo
	 * (cliente e servidor).
	 *
	 * <p>{@code registrar(versão)} devolve um registrador; os pacotes registrados por ele são
	 * obrigatórios, a não ser que se use {@code .optional()} (o mod não usa, de propósito).
	 *
	 * @param event evento de registro de pacotes
	 */
	public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
		PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
		// Servidor → cliente, na fase de jogo. O tratador (o que o cliente faria ao receber) não faz nada:
		// o pacote nunca é mandado.
		registrar.playToClient(ModPresencePayload.TYPE, ModPresencePayload.STREAM_CODEC, (payload, context) -> {
		});
	}
}
