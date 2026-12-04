/*
 * ARQUIVO: BookEditMixin.java
 * PAPEL NO MOD: avisa o ToDoListBook sempre que um jogador termina de editar ou assina um livro,
 * para marcar o dono do To Do List e mostrar no chat os erros do texto.
 *
 * COMO O JOGO FAZ: ao fechar a tela de um Livro e Pena, o cliente manda o texto ao servidor
 * (pacote ServerboundEditBookPacket). O servidor o recebe em handleEditBook, passa o texto pelo
 * filtro de palavrões e, já na thread principal, chama um destes métodos privados:
 *   - updateBookContents(textos, slot): grava o texto (livro continua editável);
 *   - signBook(título, textos, slot): troca o livro por um livro assinado.
 * Injetamos no FIM (TAIL) de cada um: o texto já está gravado no item quando nosso código roda.
 *
 * POR QUE MIXIN: a Fabric API não tem evento para "livro editado" (conferido na 0.141.7).
 *
 * CONEXÕES: chama ToDoListBook.onBookEdited.
 */
package dev.istillhere.mixin;

import dev.istillhere.book.ToDoListBook;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin na classe {@link ServerGamePacketListenerImpl} (a que trata os pacotes de cada jogador).
 * Fica separado do ServerGamePacketListenerImplMixin porque cuida de outro assunto.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class BookEditMixin {

	/** O jogador dono desta conexão (campo do jogo, acessado com @Shadow). */
	@Shadow
	public ServerPlayer player;

	/**
	 * Depois de gravar o texto de um livro editável.
	 *
	 * @param pages o texto de cada página (não usado: lemos do próprio item)
	 * @param slot  o slot do inventário onde está o livro
	 * @param ci    controle da injeção (não usado)
	 */
	@Inject(method = "updateBookContents", at = @At("TAIL"))
	private void istillhere$afterBookEdited(List<FilteredText> pages, int slot, CallbackInfo ci) {
		ToDoListBook.onBookEdited(this.player, slot);
	}

	/**
	 * Depois de assinar um livro (ele vira um livro escrito, que não pode mais ser editado).
	 *
	 * @param title o título escolhido (não usado)
	 * @param pages o texto de cada página (não usado)
	 * @param slot  o slot do inventário onde está o livro
	 * @param ci    controle da injeção (não usado)
	 */
	@Inject(method = "signBook", at = @At("TAIL"))
	private void istillhere$afterBookSigned(FilteredText title, List<FilteredText> pages, int slot, CallbackInfo ci) {
		ToDoListBook.onBookEdited(this.player, slot);
	}
}
