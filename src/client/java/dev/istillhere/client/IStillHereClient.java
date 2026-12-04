/*
 * ARQUIVO: IStillHereClient.java
 * PAPEL NO MOD: ponto de entrada do lado do CLIENTE (o jogo que o jogador abre no computador).
 *
 * O mod é "universal" (precisa estar no cliente e no servidor), mas toda a lógica da Fase 1 roda no
 * servidor. Este arquivo existe vazio para já deixar o lugar pronto.
 * TODO(fase7): telas (GUIs) do To Do List e visuais próprios de itens e blocos.
 */
package dev.istillhere.client;

import net.fabricmc.api.ClientModInitializer;

/**
 * Entrypoint de cliente (listado em "client" no fabric.mod.json). Ainda não faz nada.
 */
public class IStillHereClient implements ClientModInitializer {

	/** Chamado uma vez pela Fabric quando o cliente carrega o mod. Vazio nesta fase. */
	@Override
	public void onInitializeClient() {
	}
}
