/*
 * JnpcConnection.java: a "conexão de mentira" do JNPC.
 *
 * Todo jogador no servidor está ligado a uma Connection (a conexão de rede com o computador dele).
 * O jogo manda pacotes por ela o tempo todo (movimento de mobs, chat, chunks...). O JNPC não tem
 * computador do outro lado, então esta classe finge ser uma conexão: aceita os pacotes e os joga fora.
 *
 * CONEXÕES:
 *  - JnpcManager cria uma JnpcConnection para cada JNPC e a entrega a PlayerList.placeNewPlayer.
 *  - Quando o JNPC sai do mundo (jogador entrou, /istillhere clear, desligamento), o jogo chama
 *    handleDisconnection, que avisa o JnpcManager.onJnpcRemoved.
 */
package dev.istillhere.jnpc;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

/**
 * Conexão falsa ligada a um JNPC.
 *
 * <p><b>Por que existe um "canal" aqui (diferença do NeoForge para a Fabric):</b> no NeoForge, todo
 * pacote de mod enviado a um jogador passa por uma checagem ({@code NetworkRegistry.checkPacket}) que
 * lê o canal de rede da conexão ({@link #channel()}) para saber quais pacotes o cliente aceita.
 * Uma conexão sem canal faria essa checagem falhar com erro, e os mods do All The Mods mandam pacotes
 * aos jogadores o tempo todo (por exemplo, logo que alguém entra). A solução é a mesma que o próprio
 * jogo usa nos testes automáticos ({@code GameTestHelper.makeMockServerPlayerInLevel}):
 * <ol>
 *   <li>um {@link EmbeddedChannel}: um canal de rede "de mentira" da biblioteca Netty, feito para
 *       testes, que existe só na memória e não abre porta nenhuma;</li>
 *   <li>{@link NetworkRegistry#configureMockConnection}: função pública do NeoForge que faz a conexão
 *       se comportar como um cliente NeoForge com todos os mods (aceita todos os pacotes de mod).</li>
 * </ol>
 * Mesmo com o canal, {@link #send} continua descartando tudo: nada é escrito no canal, para não
 * acumular pacotes na memória.
 *
 * <p><b>Por que a desconexão é tratada aqui:</b> numa conexão real, quem termina a saída do jogador é o
 * laço de rede do servidor ({@code ServerConnectionListener}), que só cuida das conexões que ele mesmo
 * abriu. Esta conexão não está nesse laço; então {@link #handleDisconnection()} faz a limpeza direto.
 */
public class JnpcConnection extends Connection {

	/** Quem recebe os pacotes "vindos do cliente": o ServerGamePacketListenerImpl criado pelo jogo. */
	private @Nullable PacketListener listener;

	/** Protocolo de entrada atual, guardado só para responder {@link #getInboundProtocol()}. */
	private @Nullable ProtocolInfo<?> inboundProtocol;

	/** Motivo da saída, capturado do pacote de desconexão que o jogo "manda" ao JNPC. */
	private @Nullable Component disconnectReason;

	/** Evita fazer a limpeza de saída duas vezes. */
	private boolean disconnectionHandled;

	/**
	 * Cria a conexão falsa, já com o canal embutido e configurada como um cliente NeoForge completo.
	 *
	 * <p>Ordem importante: {@code new EmbeddedChannel(this)} registra esta conexão no canal e dispara
	 * {@code channelActive}, que é quando a Connection guarda o canal. Só depois disso o
	 * {@code configureMockConnection} pode gravar as informações de rede no canal.
	 */
	public JnpcConnection() {
		// SERVERBOUND = esta conexão "recebe" pacotes que iriam do cliente para o servidor (o lado do servidor).
		super(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(this);
		NetworkRegistry.configureMockConnection(this);
	}

	/**
	 * Chamado pelo jogo para enviar um pacote ao "cliente". O JNPC não tem cliente: o pacote é
	 * descartado. Só o pacote de desconexão é olhado, para guardar o motivo da saída.
	 *
	 * @param packet   o pacote
	 * @param listener ação a executar depois do envio (ignorada: o envio nunca acontece)
	 * @param flush    se o envio seria imediato (ignorado)
	 */
	@Override
	public void send(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush) {
		if (packet instanceof ClientboundDisconnectPacket disconnectPacket) {
			this.disconnectReason = disconnectPacket.reason();
		}
	}

	/**
	 * Chamado por {@code placeNewPlayer} para dizer quem processa os pacotes recebidos.
	 * Só guardamos o ouvinte; a versão original mexeria no canal de rede, que aqui não transmite nada.
	 *
	 * @param protocolInfo   protocolo (fase da conexão: login, configuração, jogo)
	 * @param packetListener ouvinte do protocolo (no jogo, o ServerGamePacketListenerImpl do JNPC)
	 */
	@Override
	public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T packetListener) {
		this.inboundProtocol = protocolInfo;
		this.listener = packetListener;
	}

	/**
	 * Troca do protocolo de saída: nada a fazer, nenhum pacote sai daqui.
	 *
	 * @param protocolInfo protocolo novo (ignorado)
	 */
	@Override
	public void setupOutboundProtocol(ProtocolInfo<?> protocolInfo) {
	}

	/** Esvaziar o canal: nada a fazer, nenhum pacote é escrito nele. */
	@Override
	public void flushChannel() {
	}

	/** @return o ouvinte guardado em {@link #setupInboundProtocol} (a versão original lê um campo privado que nunca é preenchido aqui) */
	@Override
	public @Nullable PacketListener getPacketListener() {
		return this.listener;
	}

	/** @return o protocolo guardado em {@link #setupInboundProtocol} (mesmo motivo do método acima) */
	@Override
	public ProtocolInfo<?> getInboundProtocol() {
		if (this.inboundProtocol == null) {
			throw new IllegalStateException("JNPC connection has no inbound protocol yet");
		}
		return this.inboundProtocol;
	}

	/**
	 * Termina a saída do JNPC do mundo.
	 *
	 * <p>Quando o jogo quer tirar um jogador (ex.: "logado de outro lugar", servidor desligando,
	 * {@code /istillhere clear}), ele chama {@code connection.disconnect(...)} no ouvinte, que agenda
	 * esta função na thread principal do servidor. Aqui chamamos {@code onDisconnect} do ouvinte, que
	 * é o caminho normal do jogo: grava o .dat do jogador, tira o JNPC do mundo e da lista. Depois
	 * avisamos o JnpcManager e fechamos o canal embutido.
	 *
	 * <p>Pode ser chamada mais de uma vez pelo jogo; a variável {@code disconnectionHandled} garante
	 * que a limpeza roda uma vez só.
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
			// ORDEM IMPORTA: a torre de blocos (se houver) é desfeita ANTES de onDisconnect, que grava o
			// .dat: assim os blocos já voltaram para a bolsa e a posição gravada é o pé da torre, não o
			// ar onde ela estava (ver PillarClimb).
			if (this.listener instanceof ServerGamePacketListenerImpl gameListener
					&& gameListener.player instanceof JnpcPlayer jnpc && jnpc.brain() != null) {
				jnpc.brain().pillar().abort("saindo do mundo");
				jnpc.brain().spiral().abort("saindo do mundo"); // o JNPC desce para a entrada do tronco
			}
			this.listener.onDisconnect(new DisconnectionDetails(reason));
			if (this.listener instanceof ServerGamePacketListenerImpl gameListener
					&& gameListener.player instanceof JnpcPlayer jnpc) {
				JnpcManager.onJnpcRemoved(jnpc, reason);
			}
		}
		// Fecha o canal de teste (libera a memória dele). Depois disso a conexão conta como desconectada.
		this.channel().close();
	}
}
