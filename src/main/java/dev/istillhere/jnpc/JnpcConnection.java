/*
 * ARQUIVO: JnpcConnection.java
 * PAPEL NO MOD: a "conexão de mentira" do JNPC.
 *
 * Todo jogador no servidor tem uma Connection (a "linha telefônica" com o computador dele). O jogo
 * manda por ela tudo o que o jogador precisa ver: chunks, entidades, chat... O JNPC não tem
 * computador do outro lado, então esta conexão:
 *  - aceita qualquer pacote e joga fora (não guarda nada, para não encher a memória);
 *  - avisa o jogo quando o JNPC deve sair, pelo mesmo caminho de um jogador comum.
 *
 * POR QUE A SAÍDA PRECISA DE CUIDADO: no jogo normal, quem expulsa um jogador manda um pacote de
 * "desconectar" e, quando a rede confirma o envio, a conexão é fechada e o jogo faz a limpeza
 * (salva o arquivo do jogador, tira ele do mundo). Aqui não existe rede, então nada seria
 * confirmado e o JNPC nunca sairia. Por isso sobrescrevemos handleDisconnection() para fazer a
 * limpeza direto.
 *
 * CONEXÕES: criada pelo JnpcManager.spawn; ao sair, chama JnpcManager.onJnpcRemoved.
 */
package dev.istillhere.jnpc;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.jetbrains.annotations.Nullable;

/**
 * Conexão sem rede usada pelo JNPC.
 */
public class JnpcConnection extends Connection {

	/**
	 * Quem "escuta" esta conexão. Para um jogador, é o ServerGamePacketListenerImpl, a classe que
	 * trata os pacotes e que contém a rotina de saída do jogador (onDisconnect).
	 * A classe Connection original guarda isso num campo privado, que não conseguimos ler; por isso
	 * guardamos a nossa própria cópia.
	 */
	private @Nullable PacketListener listener;

	/** Motivo da saída, capturado do pacote de "desconectar" (ex.: "logado de outro lugar"). */
	private @Nullable Component disconnectReason;

	/** Evita fazer a limpeza de saída duas vezes (o que salvaria/removeria o JNPC em dobro). */
	private boolean disconnectionHandled;

	/**
	 * Cria a conexão. SERVERBOUND = "os pacotes que chegam vão para o servidor", que é o sentido
	 * de toda conexão de jogador vista pelo servidor.
	 */
	public JnpcConnection() {
		super(PacketFlow.SERVERBOUND);
	}

	/**
	 * Chamado pelo jogo para enviar um pacote ao "cliente". Descartamos todos.
	 *
	 * <p>Exceção: se for o pacote de "desconectar", guardamos o motivo para o log. Não precisamos
	 * avisar ninguém aqui: logo depois o jogo chama {@link #handleDisconnection()}.
	 *
	 * @param packet   o pacote
	 * @param listener ação a rodar após o envio (nunca roda, porque não enviamos nada)
	 * @param flush    se o pacote deveria ser enviado imediatamente
	 */
	@Override
	public void send(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush) {
		if (packet instanceof ClientboundDisconnectPacket disconnectPacket) {
			this.disconnectReason = disconnectPacket.reason();
		}
	}

	/**
	 * Chamado quando o jogo conecta o "ouvinte" de pacotes (dentro de placeNewPlayer).
	 * O original mexe no canal de rede (que não existe aqui e daria erro); nós só guardamos o ouvinte.
	 *
	 * @param protocolInfo descrição do protocolo (ignorada)
	 * @param packetListener o ouvinte de pacotes do JNPC
	 * @param <T> tipo do ouvinte
	 */
	@Override
	public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T packetListener) {
		this.listener = packetListener;
	}

	/**
	 * Equivalente de saída do método acima. Não há canal de rede para configurar, então não faz nada.
	 *
	 * @param protocolInfo descrição do protocolo (ignorada)
	 */
	@Override
	public void setupOutboundProtocol(ProtocolInfo<?> protocolInfo) {
	}

	/**
	 * Pede para "esvaziar o cano" de pacotes. Sem rede, não há nada a fazer. Sem esta
	 * sobrescrita, a Connection original guardaria um pedido pendente para sempre.
	 */
	@Override
	public void flushChannel() {
	}

	/** @return o ouvinte guardado por setupInboundProtocol (o original devolveria nulo). */
	@Override
	public @Nullable PacketListener getPacketListener() {
		return this.listener;
	}

	/**
	 * Faz a limpeza de saída do JNPC. O jogo chama isto logo depois de mandar o pacote de
	 * "desconectar" (por exemplo, quando o dono entra de novo, ou no /istillhere clear, ou no
	 * desligamento do servidor).
	 *
	 * <p>Ordem (importante):
	 * <ol>
	 *   <li>{@code listener.onDisconnect(...)}: a rotina normal de saída do jogo. Ela SALVA o arquivo
	 *       do jogador (playerdata/&lt;uuid&gt;.dat) com o estado do JNPC e o tira do mundo.</li>
	 *   <li>Só depois avisamos o JnpcManager, que atualiza a lista e escreve no log.</li>
	 * </ol>
	 * Se a ordem fosse invertida, o dono poderia carregar um arquivo antigo.
	 *
	 * <p>Observação: o evento DISCONNECT da Fabric API não é disparado para o JNPC, porque a Fabric
	 * o dispara de dentro da versão original deste método, que substituímos.
	 */
	@Override
	public void handleDisconnection() {
		if (this.disconnectionHandled) {
			return;
		}
		this.disconnectionHandled = true;

		Component reason = this.disconnectReason != null
				? this.disconnectReason
				: Component.translatable("multiplayer.disconnect.generic");

		if (this.listener != null) {
			this.listener.onDisconnect(new DisconnectionDetails(reason));
			if (this.listener instanceof ServerGamePacketListenerImpl gameListener
					&& gameListener.player instanceof JnpcPlayer jnpc) {
				JnpcManager.onJnpcRemoved(jnpc, reason);
			}
		}
	}
}
