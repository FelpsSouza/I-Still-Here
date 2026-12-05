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
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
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
		LOGGER.info("I Still Here loaded");
	}
}
