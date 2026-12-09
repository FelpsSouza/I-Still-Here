/*
 * JnpcRecord.java: a "ficha" de um JNPC.
 *
 * Guarda o mínimo para recriar o JNPC depois de um reinício do servidor: quem ele é (perfil com UUID,
 * nome e skin) e a aparência (camadas da skin e mão principal). O resto do estado (inventário, posição,
 * vida, XP...) NÃO fica aqui: fica no arquivo do próprio jogador (playerdata/<uuid>.dat), que o JNPC
 * lê ao nascer e grava ao sair. Ver JnpcManager.
 *
 * ESTADOS DE UMA FICHA (Fase 4, etapa 1):
 *  - "no mundo": o JNPC existe como jogador falso (farPos vazio, sem viagem);
 *  - "viajando para casa": fora do mundo até a hora da chegada (travel.arrivalAtMillis > 0);
 *  - "longe": fora do mundo porque nenhum jogador real está perto; só dados (farPos preenchido,
 *    sem viagem em curso). Volta ao mundo quando um jogador real chega perto (ver FarSimulation).
 *
 * As fichas são guardadas em lista por JnpcSavedData.
 */
package dev.istillhere.data;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.ChatVisiblity;

/**
 * Ficha de um JNPC (um "record" do Java: uma classe só de dados, que não muda depois de criada).
 *
 * @param profile perfil do jogador: UUID, nome e propriedades (a skin vem daqui)
 * @param modelCustomisation camadas da skin ligadas (chapéu, jaqueta, mangas...), copiadas do cliente do jogador
 * @param mainHand mão principal do jogador (direita ou esquerda)
 * @param createdAtMillis quando o JNPC foi criado (relógio do computador, em milissegundos); usado no /istillhere list
 * @param taskIndex número (a partir de 0) da linha do livro que o JNPC está fazendo; sobrevive a reinícios
 * @param travel a "viagem para casa" (TravelInfo): hora da chegada (0 = não está viajando), de onde e
 *               quando partiu e quanto dura. Etapa 7 da Fase 4; antes era só a hora da chegada
 * @param starvingTicks relógio do "sem comida" (Fase 3): ticks desde que a comida acabou, ou -1 se
 *                      ainda há comida. Gravado para um reinício continuar a contagem de onde parou
 * @param fullBagTicks relógio da "bolsa cheia sem baú" (Fase 3, etapa 6c): ticks patrulhando com a
 *                     bolsa cheia sem conseguir guardá-la, ou -1 fora desse modo. Gravado pelo mesmo
 *                     motivo do starvingTicks
 * @param pendingReplants replantios de árvores 2x2 esperando juntar 4 mudas (fechamento da Fase 3);
 *                        ver PendingReplant
 * @param pillarBlocks blocos da torre que o JNPC está usando agora (etapa 9e; ver PillarClimb), para
 *                     desfazê-la ao renascer depois de um crash. Vazia quase sempre
 * @param huntReadyAt tick do jogo (relógio do mundo, getGameTime) a partir do qual o JNPC pode caçar
 *                    o próximo animal (caça consciente, patrol.hunt_interval); 0 = já pode. Gravado
 *                    para o intervalo sobreviver a um reinício (fechamento da Fase 3)
 * @param farPos onde o JNPC está enquanto é "só dados" (Fase 4): o lugar onde ele saiu do mundo, ou a
 *               base durante e depois de uma viagem para casa. Vazio = no mundo. É o lugar que a
 *               FarSimulation olha para saber se um jogador real chegou perto
 * @param farSince relógio do mundo (getGameTime do Overworld) em que o JNPC virou "só dados". Esse
 *                 relógio para com o servidor desligado: o tempo passado longe só conta com o
 *                 servidor ligado. É também o "número da sessão longe": o FarClock grava no .dat do
 *                 jogador qual sessão já foi aplicada, para nunca aplicar a mesma duas vezes
 * @param farEndsAt relógio do mundo em que a sessão longe ACABA por fome ou bolsa cheia, previsto pelo
 *                  FarClock quando o JNPC sai do mundo (0 = sem fim previsto). Nessa hora a
 *                  FarSimulation traz o JNPC de volta por um instante para ele sair pelo caminho normal
 * @param danger o perigo da área da tarefa (Fase 4, etapa 3), calculado pelo DangerScanner quando o
 *               JNPC virou "só dados"; {@link DangerProfile#UNKNOWN} no mundo ou se a área não pôde ser
 *               olhada. Usado pelo combate esperado (etapa 4)
 * @param work o que a tarefa pode render longe (Fase 4, etapa 6), anotado pelo WorkScanner quando o
 *             JNPC virou "só dados": os blocos-alvo da área do minerar/coletar. {@link WorkProfile#NONE}
 *             no mundo. Usado pelo FarWork (valor esperado)
 */
public record JnpcRecord(GameProfile profile, int modelCustomisation, HumanoidArm mainHand, long createdAtMillis,
		int taskIndex, TravelInfo travel, double starvingTicks, double fullBagTicks, List<PendingReplant> pendingReplants,
		List<GlobalPos> pillarBlocks, long huntReadyAt, Optional<GlobalPos> farPos, long farSince, long farEndsAt, DangerProfile danger,
		WorkProfile work) {

	/** Valor de {@link #starvingTicks} que quer dizer "ainda há comida" (igual a JnpcHunger.NOT_STARVING). */
	public static final double NOT_STARVING = -1.0;

	/** Valor de {@link #fullBagTicks} que quer dizer "fora do modo bolsa cheia" (igual a JnpcBrain.NOT_FULL_BAG). */
	public static final double NOT_FULL_BAG = -1.0;

	/**
	 * Distância de visão (em chunks) que o JNPC "pede" ao servidor, como um cliente pediria.
	 *
	 * <p>ATENÇÃO (conferido nos fontes da 26.1.2 na Fase 4): este valor só limita quais chunks seriam
	 * ENVIADOS a um cliente (que o JNPC nem tem). Ele NÃO diminui o que o JNPC mantém carregado: ao
	 * entrar no mundo, todo jogador (o JNPC também) ganha do jogo um ticket de carregamento com a
	 * distância de visão do servidor e um ticket de simulação com a distância de simulação do servidor
	 * ({@code DistanceManager.addPlayer}). Por isso a Fase 4 tira o JNPC do mundo quando nenhum jogador
	 * real está perto (ver FarSimulation): só assim ele deixa de carregar chunks. 2 é o mínimo aceito.
	 */
	public static final int JNPC_VIEW_DISTANCE = 2;

	/**
	 * Codec da ficha: a "receita" para transformar a ficha em NBT (dados salvos) e de volta.
	 * Um codec descreve cada campo (nome no arquivo e tipo) uma vez só, e serve tanto para salvar
	 * quanto para ler. Os nomes dos campos ("model_customisation"...) são os que aparecem no arquivo.
	 */
	public static final Codec<JnpcRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			// STORED_GAME_PROFILE guarda UUID, nome e propriedades (skin) no formato padrão do jogo.
			ExtraCodecs.STORED_GAME_PROFILE.forGetter(JnpcRecord::profile),
			Codec.INT.fieldOf("model_customisation").forGetter(JnpcRecord::modelCustomisation),
			HumanoidArm.CODEC.fieldOf("main_hand").forGetter(JnpcRecord::mainHand),
			Codec.LONG.fieldOf("created_at").forGetter(JnpcRecord::createdAtMillis),
			// optionalFieldOf: campo novo da Fase 2. Fichas salvas na Fase 1 não o têm; nesse caso vale
			// 0 (primeira tarefa) e o mundo antigo continua abrindo sem erro.
			Codec.INT.optionalFieldOf("task_index", 0).forGetter(JnpcRecord::taskIndex),
			// Etapa 7 da Fase 4: a viagem para casa virou um grupo (TravelInfo) com o antigo "arrival_at"
			// e os dados novos da viagem. É um MapCodec: os campos ficam soltos na ficha, e uma ficha
			// antiga (só com "arrival_at") continua sendo lida.
			TravelInfo.MAP_CODEC.forGetter(JnpcRecord::travel),
			// Campo novo da Fase 3: fichas antigas não o têm e começam "com comida".
			Codec.DOUBLE.optionalFieldOf("starving_ticks", NOT_STARVING).forGetter(JnpcRecord::starvingTicks),
			// Campo novo da etapa 6c: fichas antigas não o têm e começam fora do modo bolsa cheia.
			Codec.DOUBLE.optionalFieldOf("full_bag_ticks", NOT_FULL_BAG).forGetter(JnpcRecord::fullBagTicks),
			// Campo novo do fechamento da Fase 3. "lenient": se a lista não puder ser lida (muda de um
			// mod removido), vale a lista vazia em vez de a ficha inteira falhar.
			PendingReplant.CODEC.listOf().lenientOptionalFieldOf("pending_replants", List.of()).forGetter(JnpcRecord::pendingReplants),
			// Campo novo da etapa 9e (torre de blocos). GlobalPos = posição + dimensão.
			GlobalPos.CODEC.listOf().lenientOptionalFieldOf("pillar_blocks", List.of()).forGetter(JnpcRecord::pillarBlocks),
			// Campo novo do fechamento da Fase 3: fichas antigas começam com a caça liberada.
			Codec.LONG.optionalFieldOf("hunt_ready_at", 0L).forGetter(JnpcRecord::huntReadyAt),
			// Campos novos da Fase 4: fichas antigas não os têm e começam "no mundo". Sem valor padrão,
			// optionalFieldOf devolve um Optional (vazio quando o campo não está no arquivo).
			GlobalPos.CODEC.optionalFieldOf("far_pos").forGetter(JnpcRecord::farPos),
			Codec.LONG.optionalFieldOf("far_since", 0L).forGetter(JnpcRecord::farSince),
			// Campo novo da etapa 2 da Fase 4: fichas sem ele não têm fim previsto.
			Codec.LONG.optionalFieldOf("far_ends_at", 0L).forGetter(JnpcRecord::farEndsAt),
			// Campo novo da etapa 3 da Fase 4: fichas sem ele têm perigo desconhecido.
			DangerProfile.CODEC.optionalFieldOf("danger", DangerProfile.UNKNOWN).forGetter(JnpcRecord::danger),
			// Campo novo da etapa 6 da Fase 4: fichas sem ele não rendem nada longe.
			// ATENÇÃO: o codec aceita no máximo 16 campos num grupo, e com este são 16. Um campo novo
			// precisa entrar dentro de um dos records (ex.: WorkProfile) ou num grupo aninhado.
			WorkProfile.CODEC.optionalFieldOf("work", WorkProfile.NONE).forGetter(JnpcRecord::work)
	).apply(instance, JnpcRecord::new));

	/**
	 * Monta a ficha a partir do jogador real que está saindo.
	 * Chamado no evento de logout (JnpcManager), enquanto o jogador ainda está no mundo.
	 *
	 * @param player jogador real que está saindo
	 * @return ficha com perfil e aparência do jogador, marcada com a hora atual
	 */
	public static JnpcRecord fromPlayer(ServerPlayer player) {
		ClientInformation info = player.clientInformation();
		return new JnpcRecord(player.getGameProfile(), info.modelCustomisation(), info.mainHand(), System.currentTimeMillis(), 0, TravelInfo.NONE, NOT_STARVING, NOT_FULL_BAG,
				List.of(), List.of(), 0L, Optional.empty(), 0L, 0L, DangerProfile.UNKNOWN, WorkProfile.NONE);
	}

	/**
	 * Cópia da ficha com outra tarefa atual (records não mudam: "mudar" é criar uma cópia).
	 *
	 * @param index número da linha do livro (a partir de 0)
	 * @return a ficha nova
	 */
	public JnpcRecord withTaskIndex(int index) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, index, this.travel, this.starvingTicks,
				this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha com outros dados de viagem para casa (Fase 4, etapa 7).
	 *
	 * @param travel a viagem ({@link TravelInfo#NONE} = sem viagem; {@link TravelInfo#arrived()} = chegou)
	 * @return a ficha nova
	 */
	public JnpcRecord withTravel(TravelInfo travel) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, travel, this.starvingTicks,
				this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Hora da chegada da viagem para casa (atalho para {@code travel().arrivalAtMillis()}).
	 *
	 * @return 0 se o JNPC não está viajando; senão, a hora da chegada em milissegundos
	 */
	public long arrivalAtMillis() {
		return this.travel.arrivalAtMillis();
	}

	/**
	 * Cópia da ficha com outro valor no relógio do "sem comida".
	 *
	 * @param ticks ticks desde que a comida acabou, ou {@link #NOT_STARVING}
	 * @return a ficha nova
	 */
	public JnpcRecord withStarvingTicks(double ticks) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel, ticks,
				this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha com outro valor no relógio da bolsa cheia.
	 *
	 * @param ticks ticks patrulhando com a bolsa cheia, ou {@link #NOT_FULL_BAG}
	 * @return a ficha nova
	 */
	public JnpcRecord withFullBagTicks(double ticks) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, ticks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha com outra lista de replantios reservados.
	 *
	 * @param pending a lista nova
	 * @return a ficha nova
	 */
	public JnpcRecord withPendingReplants(List<PendingReplant> pending) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, this.fullBagTicks, List.copyOf(pending), this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha com outra lista de blocos da torre.
	 *
	 * @param blocks a lista nova (vazia quando a torre foi desmontada)
	 * @return a ficha nova
	 */
	public JnpcRecord withPillarBlocks(List<GlobalPos> blocks) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, this.fullBagTicks, this.pendingReplants, List.copyOf(blocks), this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha com outro fim do intervalo da caça.
	 *
	 * @param readyAt tick do jogo a partir do qual pode caçar de novo
	 * @return a ficha nova
	 */
	public JnpcRecord withHuntReadyAt(long readyAt) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, this.fullBagTicks, this.pendingReplants, this.pillarBlocks, readyAt, this.farPos, this.farSince, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha marcada como "só dados" (longe) num lugar, desde um instante do relógio do mundo.
	 * Também usada no começo de uma viagem para casa, com a base como lugar (ver JnpcManager). O fim
	 * previsto não muda (use {@link #withFarEndsAt}).
	 *
	 * @param pos   onde o JNPC está (dimensão + bloco)
	 * @param since relógio do mundo (getGameTime do Overworld) em que ele virou "só dados"
	 * @return a ficha nova
	 */
	public JnpcRecord withFar(GlobalPos pos, long since) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, Optional.of(pos), since, this.farEndsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha com outro fim previsto da sessão longe.
	 *
	 * @param endsAt relógio do mundo do fim previsto, ou 0 para "sem fim previsto"
	 * @return a ficha nova
	 */
	public JnpcRecord withFarEndsAt(long endsAt) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, endsAt, this.danger, this.work);
	}

	/**
	 * Cópia da ficha com outro perfil de perigo.
	 *
	 * @param danger o perfil novo (DangerScanner)
	 * @return a ficha nova
	 */
	public JnpcRecord withDanger(DangerProfile danger) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt, danger, this.work);
	}

	/**
	 * Cópia da ficha com outra anotação do que a tarefa pode render longe.
	 *
	 * @param work a anotação nova (WorkScanner)
	 * @return a ficha nova
	 */
	public JnpcRecord withWork(WorkProfile work) {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, this.travel,
				this.starvingTicks, this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, this.farPos, this.farSince, this.farEndsAt,
				this.danger, work);
	}

	/**
	 * Cópia da ficha de volta ao estado "no mundo" (sem lugar de "só dados"). O perfil de perigo e a
	 * anotação do rendimento também são apagados: no mundo o JNPC luta e trabalha de verdade, e a
	 * próxima saída para longe calcula outros. A viagem (TravelInfo) também é apagada: a duração dela só
	 * importa para o FarClock da sessão longe que acaba aqui.
	 *
	 * @return a ficha nova
	 */
	public JnpcRecord withoutFar() {
		return new JnpcRecord(this.profile, this.modelCustomisation, this.mainHand, this.createdAtMillis, this.taskIndex, TravelInfo.NONE,
				this.starvingTicks, this.fullBagTicks, this.pendingReplants, this.pillarBlocks, this.huntReadyAt, Optional.empty(), 0L, 0L, DangerProfile.UNKNOWN, WorkProfile.NONE);
	}

	/**
	 * Diz se o JNPC está fora do mundo, "viajando" para a base.
	 *
	 * @return {@code true} durante a viagem
	 */
	public boolean isTraveling() {
		return this.travel.inProgress();
	}

	/**
	 * Diz se o JNPC está "longe": fora do mundo, só dados, esperando um jogador real chegar perto.
	 * Uma ficha viajando NÃO conta como longe, mesmo já tendo o lugar da base em {@link #farPos}.
	 *
	 * @return {@code true} se é só dados e não está viajando
	 */
	public boolean isFar() {
		return this.farPos.isPresent() && !this.isTraveling();
	}

	/** @return UUID do jogador jogador do JNPC (o JNPC usa o mesmo UUID) */
	public UUID uuid() {
		return this.profile.id();
	}

	/** @return nome do jogador jogador do JNPC */
	public String name() {
		return this.profile.name();
	}

	/**
	 * Monta as "informações de cliente" do JNPC. Um jogador real manda isso ao entrar (idioma,
	 * distância de visão, camadas da skin...). O JNPC não tem cliente, então o mod inventa valores,
	 * copiando só o que muda a aparência.
	 *
	 * @return informações de cliente para criar o JnpcPlayer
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
