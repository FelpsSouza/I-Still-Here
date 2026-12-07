/*
 * MinecraftServerMixin.java: o JNPC não conta no menu de servidores do jogo (Fase 5, etapa 6).
 *
 * No menu "Multijogador", cada servidor mostra quantos jogadores estão online (ex.: 3/20) e, ao passar o
 * mouse, alguns nomes. O servidor monta essa resposta no método buildPlayerStatus da MinecraftServer, a
 * partir de PlayerList.getPlayers(), que inclui os JNPCs. Decisão do usuário: quem olha o servidor de fora
 * vê só os jogadores reais, como no TAB e no /list.
 *
 * POR QUE MIXIN: o NeoForge 26.1.2 não tem evento para mudar a resposta do "ping" do servidor.
 *
 * ARMADILHA: só a resposta do menu muda. A contagem que decide se o servidor "pausa vazio"
 * (pause-when-empty-seconds) continua contando os JNPCs, de propósito: com um JNPC trabalhando, o servidor
 * não pode pausar.
 *
 * CONEXÕES: listado em i_still_here.mixins.json; usa JnpcPresence.withoutJnpcs.
 */
package dev.istillhere.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.istillhere.jnpc.JnpcPresence;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Mixin na {@link MinecraftServer}: o número e os nomes de jogadores do menu de servidores ficam sem os
 * JNPCs.
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {

	/**
	 * Em {@code buildPlayerStatus}, troca o resultado de {@code playerList.getPlayers()} por uma cópia sem
	 * os JNPCs. O número online e a amostra de nomes saem dessa lista.
	 *
	 * @param playerList a lista de jogadores do servidor
	 * @param original   a chamada original ({@code playerList.getPlayers()})
	 * @return os jogadores reais
	 */
	@WrapOperation(method = "buildPlayerStatus", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;getPlayers()Ljava/util/List;"))
	private List<ServerPlayer> istillhere$hideJnpcsFromServerList(PlayerList playerList, Operation<List<ServerPlayer>> original) {
		return JnpcPresence.withoutJnpcs(original.call(playerList));
	}
}
