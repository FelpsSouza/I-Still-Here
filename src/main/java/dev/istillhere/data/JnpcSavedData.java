/*
 * ARQUIVO: JnpcSavedData.java
 * PAPEL NO MOD: a lista de JNPCs ativos, gravada nos "dados salvos do mundo".
 *
 * DADOS SALVOS DO MUNDO (SavedData): é o mecanismo do Minecraft para um mod guardar informações
 * próprias junto com o mundo. Vira um arquivo em world/data/i_still_here_jnpcs.dat, em formato
 * NBT. O jogo salva esse arquivo no salvamento automático (a cada 5 minutos, por padrão) e ao
 * desligar. Nós também pedimos um salvamento logo após cada mudança, para reduzir o que se
 * perde num crash (ver JnpcManager.saveNow).
 *
 * POR QUE PRECISAMOS DELE: ao reiniciar o servidor, nenhum jogador falso existe mais (jogadores
 * não ficam gravados nos chunks). Esta lista diz quais JNPCs recriar.
 *
 * CONEXÕES: usado pelo JnpcManager (adiciona/remove fichas) e pelo IStillHereCommand (lista).
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Lista persistente de JNPCs ativos (uma ficha {@link JnpcRecord} por jogador).
 */
public class JnpcSavedData extends SavedData {

	/**
	 * Receita de leitura/escrita em NBT. O arquivo fica assim: { jnpcs: [ ficha, ficha, ... ] }.
	 * Usamos um campo com nome ("jnpcs") em vez de uma lista solta para poder acrescentar
	 * outros campos em fases futuras sem quebrar mundos já salvos.
	 */
	public static final Codec<JnpcSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			JnpcRecord.CODEC.listOf().fieldOf("jnpcs").forGetter(data -> List.copyOf(data.records.values()))
	).apply(instance, JnpcSavedData::new));

	/**
	 * "Tipo" dos dados salvos: o nome do arquivo (id), como criar uma lista vazia e o codec.
	 *
	 * <p>O último argumento (DataFixTypes) serve para o jogo converter arquivos de versões antigas.
	 * Mods não têm conversores próprios, então passamos {@code null}; a Fabric API trata esse caso
	 * (mixin DimensionDataStorageMixin do módulo fabric-object-builder-api).
	 */
	public static final SavedDataType<JnpcSavedData> TYPE =
			new SavedDataType<>(IStillHere.MOD_ID + "_jnpcs", JnpcSavedData::new, CODEC, null);

	/** Fichas indexadas pelo UUID do jogador. LinkedHashMap mantém a ordem de criação (útil no /list). */
	private final Map<UUID, JnpcRecord> records = new LinkedHashMap<>();

	/** Cria uma lista vazia (usado quando o mundo ainda não tem o arquivo). */
	public JnpcSavedData() {
	}

	/**
	 * Cria a lista a partir das fichas lidas do arquivo (chamado pelo CODEC ao carregar o mundo).
	 *
	 * @param loaded fichas lidas do disco
	 */
	private JnpcSavedData(List<JnpcRecord> loaded) {
		for (JnpcRecord record : loaded) {
			this.records.put(record.uuid(), record);
		}
	}

	/**
	 * Pega (ou cria, se não existir) a lista deste mundo.
	 *
	 * <p>Os dados ficam no "overworld" (o mundo normal), que existe enquanto o servidor estiver
	 * ligado. Só chame com o servidor já iniciado.
	 *
	 * @param server o servidor
	 * @return a lista única de JNPCs deste mundo
	 */
	public static JnpcSavedData get(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	/**
	 * Adiciona (ou substitui) a ficha de um jogador e marca os dados como "sujos"
	 * (setDirty = "mudou, precisa ser salvo no próximo salvamento").
	 *
	 * @param record a ficha do JNPC
	 */
	public void put(JnpcRecord record) {
		this.records.put(record.uuid(), record);
		this.setDirty();
	}

	/**
	 * Remove a ficha de um jogador, se existir.
	 *
	 * @param uuid UUID do jogador
	 * @return a ficha removida, ou vazio se não havia ficha
	 */
	public Optional<JnpcRecord> remove(UUID uuid) {
		JnpcRecord removed = this.records.remove(uuid);
		if (removed != null) {
			this.setDirty();
		}
		return Optional.ofNullable(removed);
	}

	/**
	 * @param uuid UUID do jogador
	 * @return a ficha do jogador, ou vazio se ele não tem JNPC registrado
	 */
	public Optional<JnpcRecord> get(UUID uuid) {
		return Optional.ofNullable(this.records.get(uuid));
	}

	/**
	 * Procura uma ficha pelo nome do jogador, sem diferenciar maiúsculas e minúsculas.
	 * Usado pelo comando /istillhere clear.
	 *
	 * @param name nome digitado
	 * @return a ficha, ou vazio se não encontrar
	 */
	public Optional<JnpcRecord> findByName(String name) {
		return this.records.values().stream().filter(record -> record.name().equalsIgnoreCase(name)).findFirst();
	}

	/** @return todas as fichas, só para leitura (não dá para alterar a lista por aqui). */
	public Collection<JnpcRecord> all() {
		return Collections.unmodifiableCollection(this.records.values());
	}
}
