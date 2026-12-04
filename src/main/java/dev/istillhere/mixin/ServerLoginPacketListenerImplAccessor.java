/*
 * ARQUIVO: ServerLoginPacketListenerImplAccessor.java
 * PAPEL NO MOD: dá acesso de leitura a um campo privado do jogo: o perfil (UUID) de quem está no
 * meio do login. Usado por JnpcManager.isLoggingIn.
 *
 * MIXIN: é um jeito de "enxertar" código dentro de classes do Minecraft enquanto o jogo carrega.
 * Um mixin do tipo "accessor" (como este) não muda nenhum comportamento: ele só cria um método
 * para ler um campo que o jogo deixou privado. É o tipo de mixin mais seguro que existe.
 *
 * POR QUE PRECISA: não há evento da Fabric API que diga "fulano está no meio do login".
 */
package dev.istillhere.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Accessor do campo {@code authenticatedProfile} da classe que trata a fase de login.
 * Para usar: {@code ((ServerLoginPacketListenerImplAccessor) loginListener).istillhere$getAuthenticatedProfile()}.
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public interface ServerLoginPacketListenerImplAccessor {

	/**
	 * O prefixo "istillhere$" evita conflito com métodos de mesmo nome de outros mods.
	 *
	 * @return o perfil já autenticado, ou {@code null} se o login ainda não chegou nessa etapa
	 */
	@Accessor("authenticatedProfile")
	@Nullable GameProfile istillhere$getAuthenticatedProfile();
}
