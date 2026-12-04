/*
 * ARQUIVO: JnpcRecord.java
 * PAPEL NO MOD: é a "ficha" de um JNPC ativo. Guarda só o necessário para recriar o JNPC
 * depois de um reinício ou crash do servidor: o perfil do jogador (UUID, nome e skin) e
 * duas preferências visuais (camadas da skin e mão principal).
 *
 * O QUE ELE NÃO GUARDA: inventário, vida, XP, posição... Isso tudo já fica no arquivo do
 * próprio jogador (world/playerdata/<uuid>.dat), que o jogo salva sozinho. Ter uma cópia
 * aqui seria perigoso: duas cópias do inventário = risco de duplicar itens.
 *
 * FASE 2: a ficha também guarda em que linha do To Do List o JNPC está (taskIndex) e, se ele
 * estiver na "viagem para casa" (fora do mundo), a hora em que chega (arrivalAtMillis).
 *
 * CONEXÕES:
 *  - JnpcSavedData guarda uma lista destas fichas nos dados salvos do mundo.
 *  - JnpcManager cria a ficha no logout e usa a ficha para criar o JnpcPlayer.
 */
package dev.istillhere.data;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.UUID;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.ChatVisiblity;

/**
 * Ficha de um JNPC ativo.
 *
 * <p>É um {@code record} do Java: uma classe só de dados, imutável, em que o Java cria sozinho
 * o construtor e os métodos de leitura ({@code profile()}, {@code mainHand()}, etc.).
 *
 * @param profile            perfil do jogador: UUID, nome e "properties" (onde fica a skin, assinada pela Mojang)
 * @param modelCustomisation camadas visíveis da skin (chapéu, jaqueta, mangas...), como um conjunto de bits
 * @param mainHand           mão principal do jogador (direita ou esquerda), para o item aparecer na mão certa
 * @param createdAtMillis    quando o JNPC foi criado (milissegundos desde 1970), usado no /istillhere list
 * @param taskIndex          linha do To Do List (0 = primeira) por onde o JNPC continua ao ser recriado
 * @param arrivalAtMillis    se for maior que 0, o JNPC está viajando para casa (fora do mundo) e
 *                           reaparece na base nesta hora (milissegundos desde 1970)
 */
public record JnpcRecord(GameProfile profile, int modelCustomisation, HumanoidArm mainHand, long createdAtMillis,
		int taskIndex, long arrivalAtMillis) {

	/**
	 * Distância de visão (em chunks) que o JNPC "pede" ao servidor.
	 *
	 * <p>Um jogador falso mantém carregados os chunks ao redor dele, como qualquer jogador.
	 * 2 é o mínimo que o jogo aceita; assim o JNPC pesa o mínimo possível no servidor.
	 * Para mudar, altere o número (o servidor ainda limita pelo próprio view-distance).
	 * TODO(fase4): na simulação preguiçosa o JNPC longe não deve carregar chunk nenhum.
	 */
	public static final int JNPC_VIEW_DISTANCE = 2;

	/**
	 * CODEC: "receita" que ensina o Minecraft a transformar esta ficha em NBT (o formato
	 * binário dos arquivos salvos do jogo) e a ler de volta. Cada campo ganha um nome no arquivo.
	 *
	 * <p>STORED_GAME_PROFILE é o codec que o próprio jogo usa para salvar perfis (por exemplo, em
	 * cabeças de jogador); ele grava "id", "name" e "properties" (a skin).
	 */
	public static final Codec<JnpcRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ExtraCodecs.STORED_GAME_PROFILE.forGetter(JnpcRecord::profile),
			Codec.INT.fieldOf("model_customisation").forGetter(JnpcRecord::modelCustomisation),
			HumanoidArm.CODEC.fieldOf("main_hand").forGetter(JnpcRecord::mainHand),
			Codec.LONG.fieldOf("created_at").forGetter(JnpcRecord::createdAtMillis),
			// optionalFieldOf: campos novos da Fase 2. Fichas salvas na Fase 1 não os têm; nesse
			// caso valem os padrões (primeira tarefa, sem viagem) e o mundo antigo continua abrindo.
			Codec.INT.optionalFieldOf("task_index", 0).forGetter(JnpcRecord::taskIndex),
			Codec.LONG.optionalFieldOf("arrival_at", 0L).forGetter(JnpcRecord::arrivalAtMillis)
	).apply(instance, JnpcRecord::new));

	/**
	 * Cria a ficha a partir do jogador real que acabou de sair.
	 *
	 * <p>Chamado pelo JnpcManager no evento de desconexão. Nessa hora o servidor ainda tem o
	 * perfil completo do jogador (com a skin), então não precisamos buscar nada na internet.
	 *
	 * @param player o jogador real que está saindo
	 * @return a ficha pronta para criar o JNPC
	 */
	public static JnpcRecord fromPlayer(ServerPlayer player) {
		ClientInformation info = player.clientInformation();
		return new JnpcRecord(player.getGameProfile(), info.modelCustomisation(), info.mainHand(), System.currentTimeMillis(), 0, 0L);
	}

	/**
	 * @param index a nova linha do To Do List
	 * @return uma cópia da ficha com a linha trocada (o record é imutável)
	 */
	public JnpcRecord withTaskIndex(int index) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, index, this.arrivalAtMillis);
	}

	/**
	 * @param arrivalAt hora de chegada da viagem para casa, ou 0 para "não está viajando"
	 * @return uma cópia da ficha com a hora de chegada trocada
	 */
	public JnpcRecord withArrivalAt(long arrivalAt) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, arrivalAt);
	}

	/** @return {@code true} se o JNPC está na viagem para casa (fora do mundo) */
	public boolean isTraveling() {
		return this.arrivalAtMillis > 0L;
	}

	/** @return o UUID do jogador (identificador único e permanente da conta). */
	public UUID uuid() {
		return this.profile.id();
	}

	/** @return o nome do jogador no momento em que o JNPC foi criado. */
	public String name() {
		return this.profile.name();
	}

	/**
	 * Monta as "configurações de cliente" do JNPC.
	 *
	 * <p>Todo jogador manda ao servidor as preferências do cliente dele (idioma, distância de
	 * visão, camadas da skin...). O JNPC não tem cliente, então inventamos um conjunto fixo,
	 * copiando só o que muda a aparência.
	 *
	 * @return as configurações usadas no construtor do JnpcPlayer
	 */
	public ClientInformation clientInformation() {
		return new ClientInformation(
				"en_us",                 // idioma: irrelevante, ninguém lê o chat do JNPC
				JNPC_VIEW_DISTANCE,      // distância de visão mínima (ver constante acima)
				ChatVisiblity.HIDDEN,    // o JNPC não precisa receber chat
				false,                   // cores no chat: irrelevante
				this.modelCustomisation, // camadas da skin iguais às do jogador real
				this.mainHand,           // mão principal igual à do jogador real
				false,                   // filtro de texto: irrelevante
				false,                   // "allowsListing": não aparece na amostra de jogadores da lista de servidores
				ParticleStatus.MINIMAL   // partículas: irrelevante, ninguém vê a tela do JNPC
		);
	}
}
