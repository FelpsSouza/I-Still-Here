/*
 * IStillHere.java: o ponto de entrada do mod.
 *
 * O NeoForge procura, dentro do .jar, a classe marcada com @Mod e cria um objeto dela quando o jogo
 * carrega os mods. O construtor desta classe é o primeiro código do mod a rodar; é daqui que os
 * outros arquivos são ligados ao jogo (eventos, comandos, dados salvos).
 *
 * Comece a leitura do código por aqui.
 */
package dev.istillhere;

import com.mojang.logging.LogUtils;
import dev.istillhere.ai.CombatEvents;
import dev.istillhere.ai.HarvestWork;
import dev.istillhere.ai.PlantPicking;
import dev.istillhere.bag.BackpackNotice;
import dev.istillhere.bag.BagDelivery;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.bag.OverflowChests;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.command.IStillHereCommand;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.jnpc.FarSimulation;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPresence;
import dev.istillhere.jnpc.RadarExport;
import dev.istillhere.jnpc.JnpcMessages;
import dev.istillhere.jnpc.JnpcXpOrbs;
import dev.istillhere.network.ModNetwork;
import dev.istillhere.task.HuntTargetAliases;
import dev.istillhere.task.TargetAliases;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Classe principal do mod I Still Here.
 *
 * <p>A anotação {@code @Mod} diz ao NeoForge que esta é a classe de entrada. O valor entre parênteses
 * precisa ser igual ao {@code modId} do arquivo {@code neoforge.mods.toml} (que vem do
 * {@code mod_id} do {@code gradle.properties}).
 */
@Mod(IStillHere.MOD_ID)
public final class IStillHere {

	/**
	 * Identificador do mod. Usado como "namespace" de tudo o que o mod cria (ex.: {@code i_still_here:jnpcs}).
	 * Se mudar, mude também o {@code mod_id} no {@code gradle.properties}.
	 */
	public static final String MOD_ID = "i_still_here";

	/** Logger do mod: escreve no log do jogo/servidor (logs/latest.log), com o nome da classe na linha. */
	public static final Logger LOGGER = LogUtils.getLogger();

	/**
	 * Chamado pelo NeoForge uma única vez, ao carregar o mod (no cliente e no servidor).
	 *
	 * <p>O NeoForge entrega dois parâmetros automaticamente:
	 * <ul>
	 *   <li>{@code modEventBus}: o "event bus do mod". Um event bus é um quadro de avisos: o jogo publica
	 *       eventos ("o servidor ligou", "um jogador saiu") e quem se inscreveu é chamado. O bus do mod
	 *       só recebe eventos do CARREGAMENTO (registros, configuração). Os eventos do JOGO em si
	 *       chegam por outro quadro, o {@code NeoForge.EVENT_BUS}.</li>
	 *   <li>{@code modContainer}: informações do próprio mod (id, versão, config).</li>
	 * </ul>
	 *
	 * @param modEventBus event bus de carregamento do mod
	 * @param modContainer dados do mod carregado
	 */
	public IStillHere(IEventBus modEventBus, ModContainer modContainer) {
		// Config do servidor (world/serverconfig/i_still_here-server.toml). O NeoForge cria e lê o arquivo
		// sozinho, pouco antes de o servidor ligar. Ver IStillHereConfig.
		modContainer.registerConfig(ModConfig.Type.SERVER, IStillHereConfig.SPEC);

		// Registros (bus do mod): os attachments (dados extras presos ao jogador, como "livro já entregue").
		ModAttachments.register(modEventBus);

		// Evento de CARREGAMENTO (bus do mod): registra o canal de rede que torna o mod obrigatório no cliente.
		modEventBus.addListener(ModNetwork::onRegisterPayloads);

		// Eventos do JOGO (NeoForge.EVENT_BUS). addListener descobre qual evento ouvir pelo tipo do
		// parâmetro do método (ex.: onServerStarting recebe ServerStartingEvent).

		// Ciclo de vida do servidor: ligando, ligado, desligando.
		NeoForge.EVENT_BUS.addListener(JnpcManager::onServerStarting);
		NeoForge.EVENT_BUS.addListener(JnpcManager::onServerStarted);
		NeoForge.EVENT_BUS.addListener(JnpcManager::onServerStopping);

		// Jogadores saindo e entrando.
		NeoForge.EVENT_BUS.addListener(JnpcManager::onPlayerLoggedOut);
		NeoForge.EVENT_BUS.addListener(JnpcManager::onPlayerLoggedIn);
		// Prioridade ALTA: aplica o tempo passado longe no jogador antes da entrega da bolsa (BagDelivery).
		NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, FarSimulation::onPlayerLoggedIn);
		// Troca de dimensão: o JNPC precisa avisar o jogo de que terminou; o "seguir" usa a do alvo.
		NeoForge.EVENT_BUS.addListener(JnpcManager::onPlayerChangedDimension);
		// Dano no JNPC: o golpe que mataria vira viagem para casa; quem bate vira alvo da autodefesa.
		NeoForge.EVENT_BUS.addListener(CombatEvents::onLivingDamagePre);
		NeoForge.EVENT_BUS.addListener(CombatEvents::onLivingDamagePost);
		// Sem raid com o jogador offline: o JNPC recusa o Presságio de Raid.
		NeoForge.EVENT_BUS.addListener(CombatEvents::onEffectApplicable);
		// Homem do Fim: com pouca chance de vencer, o JNPC olha para os pés dele em vez de provocá-lo.
		NeoForge.EVENT_BUS.addListener(CombatEvents::onEnderManAnger);
		// Orbes de XP não voam até o JNPC (ele não as pega; ficariam girando em volta dele).
		NeoForge.EVENT_BUS.addListener(JnpcXpOrbs::onXpOrbTargeting);
		// ...e nenhuma coleta de orbe dá XP ao JNPC, nem a de ímãs de mods que pulam o PlayerTouchMixin.
		NeoForge.EVENT_BUS.addListener(JnpcXpOrbs::onPickupXp);
		// Fase 5, etapa 6: nenhum Phantom nasce por causa de um JNPC.
		NeoForge.EVENT_BUS.addListener(JnpcPresence::onSpawnPhantoms);
		// Primeiro login: entrega do livro To Do List.
		NeoForge.EVENT_BUS.addListener(ToDoListBook::onPlayerLoggedIn);
		// Bolsa de expedição (Fase 3): o que o JNPC quebra vai para a bolsa; o jogador a recebe no login;
		// o que não couber vai para um baú de sobra, que só o jogador abre primeiro e ninguém quebra.
		NeoForge.EVENT_BUS.addListener(ExpeditionBag::onBlockDrops);
		// Drops e XP dos mobs que o JNPC mata (etapa 7b): também para a bolsa.
		NeoForge.EVENT_BUS.addListener(ExpeditionBag::onLivingDrops);
		NeoForge.EVENT_BUS.addListener(ExpeditionBag::onLivingExperienceDrop);
		NeoForge.EVENT_BUS.addListener(BagDelivery::onPlayerLoggedIn);
		// Aviso da mochila nunca aberta (o JNPC só usa a mochila depois da primeira abertura).
		NeoForge.EVENT_BUS.addListener(BackpackNotice::onPlayerTick);
		NeoForge.EVENT_BUS.addListener(BackpackNotice::onPlayerLoggedOut);
		// Expedição (Fase 5): biomas e estruturas são desbloqueados quando o jogador real pisa neles.
		NeoForge.EVENT_BUS.addListener(dev.istillhere.jnpc.ExpeditionPlaces::onPlayerTick);
		NeoForge.EVENT_BUS.addListener(OverflowChests::onRightClickBlock);
		NeoForge.EVENT_BUS.addListener(OverflowChests::onBreakBlock);
		NeoForge.EVENT_BUS.addListener(OverflowChests::onServerTick);
		// Escolha do Baú de Expedição (Shift + botão direito com o livro). Prioridade BAIXA: os mods de
		// claim, na prioridade normal, cancelam o clique antes, e um clique cancelado não chega aqui.
		NeoForge.EVENT_BUS.addListener(EventPriority.LOW, ExpeditionChest::onRightClickBlock);
		// Colheita da patrulha: o JNPC não pisoteia a terra arada.
		NeoForge.EVENT_BUS.addListener(HarvestWork::onFarmlandTrample);
		// Frutas colhidas com o botão direito vão para a bolsa (ver PlantPicking).
		NeoForge.EVENT_BUS.addListener(PlantPicking::onEntityJoinLevel);
		// Arquivo de apelidos de minerar/coletar ("carvão" = #c:ores/coal), lido com os dados do
		// mundo e de novo a cada /reload.
		NeoForge.EVENT_BUS.addListener(TargetAliases::onAddReloadListeners);
		// Apelidos de animais da tarefa "caçar" (etapa 7c).
		NeoForge.EVENT_BUS.addListener(HuntTargetAliases::onAddReloadListeners);
		// Falas do JNPC (saídas por fome e bolsa cheia, desistência do "seguir"), em datapack.
		NeoForge.EVENT_BUS.addListener(JnpcMessages::onAddReloadListeners);
		// Elites e invasores do Apotheosis nas lutas longe (Fase 5, A4): lê os dados dele, se existirem.
		NeoForge.EVENT_BUS.addListener(dev.istillhere.jnpc.ApothMobs::onAddReloadListeners);
		// Dragões por estrutura (Fase 5): idade, despojos; data/<namespace>/jnpc_dragons/.
		NeoForge.EVENT_BUS.addListener(dev.istillhere.jnpc.DragonRules::onAddReloadListeners);

		// Fim de cada tick do servidor (20 por segundo): onde os JNPCs são criados com segurança.
		NeoForge.EVENT_BUS.addListener(JnpcManager::onServerTick);
		// Radar (fora do jogo): arquivo com o estado dos JNPCs, com radar.enabled ligado.
		NeoForge.EVENT_BUS.addListener(RadarExport::onServerTick);

		// Comandos de depuração /istillhere (só OPs).
		NeoForge.EVENT_BUS.addListener(IStillHereCommand::onRegisterCommands);

		LOGGER.info("I Still Here loaded");
	}
}
