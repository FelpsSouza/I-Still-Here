/*
 * IStillHereClientConfig.java: as opções do mod que cada jogador escolhe no PRÓPRIO jogo.
 *
 * Diferente da IStillHereConfig (servidor, regras do JNPC, ajustada pelo host), esta config fica no
 * computador do jogador, no arquivo config/i_still_here-client.toml, e aparece na tela
 * Esc > Mods > I Still Here > Config. Os nomes dos botões vêm dos arquivos de idioma
 * (chave "i_still_here.configuration.<nome da opção>").
 *
 * CONEXÕES: registrada em IStillHereClient. Lida pelo filtro do chat do mesmo arquivo.
 */
package dev.istillhere.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Config do cliente. Só campos estáticos, criados uma vez ao carregar a classe.
 */
public final class IStillHereClientConfig {

	/** Construtor das opções: cada chamada define uma opção, com comentário e valor inicial. */
	private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

	/**
	 * Mostrar no chat o aviso "abra a mochila pelo menos uma vez" (BackpackNotice). Começa ligado;
	 * desligado, o aviso que o servidor manda é escondido.
	 */
	public static final ModConfigSpec.BooleanValue SHOW_BACKPACK_NOTICE = BUILDER
			.comment("Mostrar o aviso de que um item com armazenamento (mochila, cinto...) precisa ser aberto uma vez para o JNPC usá-lo.")
			.define("show_backpack_notice", true);

	/**
	 * Mostrar no chat o aviso "região desbloqueada para expedições" (ExpeditionPlaces), que aparece a
	 * cada bioma ou estrutura nova que o jogador pisa. Começa ligado.
	 */
	public static final ModConfigSpec.BooleanValue SHOW_EXPEDITION_UNLOCK = BUILDER
			.comment("Mostrar o aviso de bioma ou estrutura desbloqueada para a tarefa \"expedição\" do livro.")
			.define("show_expedition_unlock", true);

	/** A especificação pronta, registrada em IStillHereClient. */
	public static final ModConfigSpec SPEC = BUILDER.build();

	/** Construtor privado: a classe só tem campos estáticos. */
	private IStillHereClientConfig() {
	}
}
