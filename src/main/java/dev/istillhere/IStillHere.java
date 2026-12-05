/*
 * ARQUIVO: IStillHere.java
 * PAPEL NO MOD: o ponto de entrada (entrypoint) do mod no servidor e no cliente.
 *
 * ENTRYPOINT: a Fabric lê o arquivo fabric.mod.json, encontra esta classe na lista "main" e chama
 * onInitialize() uma vez, quando o jogo está carregando os mods. É aqui que "inscrevemos" o mod nos
 * eventos que ele precisa ouvir.
 *
 * EVENTO: um aviso que a Fabric API dispara quando algo acontece no jogo (servidor ligou, jogador
 * saiu, passou um tick...). Registrar um evento = dizer "quando isso acontecer, chame este método".
 * Preferimos eventos a mixins porque são uma API estável, mantida pela Fabric.
 *
 * CONEXÕES: liga os eventos aos métodos do JnpcManager, do ToDoListBook e da bolsa de expedição
 * (BagDelivery, OverflowChests), registra a leitura do arquivo de apelidos (TargetAliases) e o
 * comando IStillHereCommand.
 */
package dev.istillhere;

import dev.istillhere.bag.BagDelivery;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.ExpeditionChest;
import dev.istillhere.bag.OwnerNotices;
import dev.istillhere.bag.OverflowChests;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.command.IStillHereCommand;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.task.TargetAliases;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.server.packs.PackType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Classe principal do mod I Still Here.
 */
public class IStillHere implements ModInitializer {

	/**
	 * Identificador do mod. Precisa ser igual ao "id" do fabric.mod.json. Também é usado como prefixo
	 * de nomes do mod (ex.: o arquivo de dados salvos i_still_here_jnpcs.dat).
	 */
	public static final String MOD_ID = "i_still_here";

	/**
	 * Logger: escreve mensagens no console e em logs/latest.log, com o nome do mod na frente.
	 * Use LOGGER.info para eventos normais, LOGGER.warn para algo estranho e LOGGER.error para falhas.
	 */
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/**
	 * Chamado uma vez pela Fabric ao carregar o mod. Só registra eventos e comandos; nenhum
	 * jogador ou mundo existe ainda neste momento.
	 */
	@Override
	public void onInitialize() {
		// Lê config/i_still_here.json (limites e tempos do host do servidor).
		IStillHereConfig.load();

		// Registra o attachment "livro já entregue". Precisa vir antes de qualquer mundo carregar.
		ToDoListBook.init();
		// Registra o attachment "bolsa de expedição" (Fase 3). Mesma regra: antes de qualquer mundo.
		ExpeditionBag.init();
		OwnerNotices.init();
		// Arquivo de apelidos de minerar/coletar (data/<namespace>/jnpc_targets/*.json), lido ao abrir
		// o mundo e a cada /reload. SERVER_DATA = arquivos de datapack (não de resource pack).
		ResourceLoader.get(PackType.SERVER_DATA).registerReloader(TargetAliases.ID, new TargetAliases());

		// Ciclo de vida do servidor: ligando, ligado, desligando.
		ServerLifecycleEvents.SERVER_STARTING.register(JnpcManager::onServerStarting);
		ServerLifecycleEvents.SERVER_STARTED.register(JnpcManager::onServerStarted);
		ServerLifecycleEvents.SERVER_STOPPING.register(JnpcManager::onServerStopping);

		// Jogadores entrando e saindo do mundo.
		ServerPlayConnectionEvents.DISCONNECT.register(JnpcManager::onPlayerDisconnect);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			JnpcManager.onPlayerJoin(handler, server);
			// Entrega do To Do List no primeiro login (só para jogadores reais, nunca para o JNPC).
			if (!(handler.player instanceof JnpcPlayer)) {
				ToDoListBook.onPlayerJoin(handler.player);
				// Fase 3: o que o JNPC coletou chega ao dono (inventário, baú de sobra e XP).
				BagDelivery.onPlayerJoin(handler.player);
			}
		});

		// Jogador trocou de dimensão (portal, /tp...): o "seguir" do JNPC precisa saber.
		ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register(JnpcManager::onPlayerChangedWorld);

		// Fim de cada tick do servidor (20 por segundo): onde os JNPCs são criados com segurança.
		ServerTickEvents.END_SERVER_TICK.register(JnpcManager::onServerTick);
		// Fase 3: a cada segundo, some com os baús de sobra vazios.
		ServerTickEvents.END_SERVER_TICK.register(OverflowChests::tick);

		// Fase 3: regras do baú de sobra (só o dono abre primeiro; ninguém quebra).
		UseBlockCallback.EVENT.register(OverflowChests::onUseBlock);
		// Escolha do Baú de Expedição (Shift + botão direito com o livro). FASE DE EVENTO: os
		// listeners de um evento rodam em fases; addPhaseOrdering(A, B) diz "B roda depois de A".
		// Nossa fase "late" roda depois da padrão, onde os mods de claim recusam cliques.
		UseBlockCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, ExpeditionChest.LATE_PHASE);
		UseBlockCallback.EVENT.register(ExpeditionChest.LATE_PHASE, ExpeditionChest::onUseBlock);
		PlayerBlockBreakEvents.BEFORE.register(OverflowChests::onBreakBlock);

		// Comandos de depuração /istillhere.
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> IStillHereCommand.register(dispatcher));

		LOGGER.info("I Still Here initialized");
	}
}
