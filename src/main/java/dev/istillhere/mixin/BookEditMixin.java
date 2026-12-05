/*
 * BookEditMixin.java: avisa o mod quando um jogador termina de editar (ou assina) um livro.
 *
 * POR QUE MIXIN: o texto do livro chega ao servidor no pacote de edição. O jogo o trata em
 * ServerGamePacketListenerImpl.handleEditBook, que chama os métodos privados updateBookContents
 * (livro editado) ou signBook (livro assinado). O NeoForge 26.1.2 não tem evento para isso
 * (conferido nos fontes), então o mod se pendura no fim desses dois métodos.
 * Ver a explicação de mixin em PlayerListMixin.
 *
 * QUANDO RODA: na thread principal do servidor (o jogo já trocou de thread antes de chamar esses
 * métodos), depois de o texto novo ter sido gravado no livro.
 *
 * CONEXÕES: chama ToDoListBook.onBookEdited, que ignora livros que não são To Do List.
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
 * Mixin no {@link ServerGamePacketListenerImpl}: validação do To Do List ao fechar o livro.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class BookEditMixin {

	/** {@code @Shadow}: dá acesso ao campo {@code player} da classe original (quem editou). */
	@Shadow
	public ServerPlayer player;

	/**
	 * Roda no fim ({@code TAIL}) de {@code updateBookContents}: o livro editável já tem o texto novo.
	 *
	 * @param pages texto recebido (não usado: o mod relê o livro)
	 * @param slot  espaço do inventário do livro
	 * @param ci    controle da injeção (exigido pelo Mixin; não usado)
	 */
	@Inject(method = "updateBookContents", at = @At("TAIL"))
	private void istillhere$afterBookEdited(List<FilteredText> pages, int slot, CallbackInfo ci) {
		ToDoListBook.onBookEdited(this.player, slot);
	}

	/**
	 * Roda no fim de {@code signBook}: o livro já virou "livro escrito" (assinado), no mesmo espaço.
	 *
	 * @param title título dado pelo jogador (não usado)
	 * @param pages texto recebido (não usado)
	 * @param slot  espaço do inventário do livro
	 * @param ci    controle da injeção
	 */
	@Inject(method = "signBook", at = @At("TAIL"))
	private void istillhere$afterBookSigned(FilteredText title, List<FilteredText> pages, int slot, CallbackInfo ci) {
		ToDoListBook.onBookEdited(this.player, slot);
	}
}
