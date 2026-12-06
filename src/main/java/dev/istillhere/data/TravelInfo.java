/*
 * TravelInfo.java: os dados da "viagem para casa" do JNPC, guardados dentro da ficha (JnpcRecord).
 *
 * POR QUE UM RECORD SEPARADO: o codec da ficha aceita no máximo 16 campos, e ela já tem 16. Este
 * grupo ocupa o lugar do antigo campo "arrival_at" (hora da chegada) e junta a ele o resto da viagem
 * (Fase 4, etapa 7): de onde o JNPC partiu, quando, e quantos ticks a viagem dura.
 *
 * TRUQUE DE COMPATIBILIDADE: o codec daqui é um "MapCodec", que escreve os campos SOLTOS dentro da
 * ficha (arrival_at, travel_from, ...), e não um bloco aninhado. Assim uma ficha antiga, que só tinha
 * "arrival_at", continua sendo lida: os campos novos faltam e valem o padrão.
 *
 * CONEXÕES: campo "travel" do JnpcRecord; preenchido pelo JnpcManager no começo da viagem; lido pelo
 * FarClock (fome e risco da viagem), pela FarSimulation (JNPC encontrável no caminho) e pelo
 * /istillhere list.
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.GlobalPos;

/**
 * Dados de uma viagem para casa.
 *
 * @param arrivalAtMillis 0 se o JNPC não está viajando; senão, a hora (relógio do computador, em
 *                        milissegundos) em que ele termina a viagem e reaparece na base
 * @param departedAtMillis hora (relógio do computador, em milissegundos) em que a viagem começou; 0
 *                         numa ficha antiga. Usado para saber onde o JNPC está no caminho (etapa 7b)
 * @param from de onde o JNPC partiu (dimensão + bloco); vazio numa ficha antiga
 * @param ticks quanto a viagem dura, em ticks (20 = 1 s). Fica guardado mesmo depois da chegada,
 *              enquanto a sessão longe continua: o FarClock cobra a fome de andar nos primeiros
 *              {@code ticks} da sessão (que começa na partida) e não os conta como trabalho
 */
public record TravelInfo(long arrivalAtMillis, long departedAtMillis, Optional<GlobalPos> from, long ticks) {

	/** Sem viagem nenhuma: o valor de uma ficha "no mundo". */
	public static final TravelInfo NONE = new TravelInfo(0L, 0L, Optional.empty(), 0L);

	/**
	 * Codec "solto" (MapCodec): os quatro campos ficam lado a lado com os outros campos da ficha. Todos
	 * opcionais, para fichas antigas (que só têm "arrival_at", ou nem isso) continuarem abrindo.
	 */
	public static final MapCodec<TravelInfo> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
			Codec.LONG.optionalFieldOf("arrival_at", 0L).forGetter(TravelInfo::arrivalAtMillis),
			Codec.LONG.optionalFieldOf("travel_departed_at", 0L).forGetter(TravelInfo::departedAtMillis),
			GlobalPos.CODEC.optionalFieldOf("travel_from").forGetter(TravelInfo::from),
			Codec.LONG.optionalFieldOf("travel_ticks", 0L).forGetter(TravelInfo::ticks)
	).apply(instance, TravelInfo::new));

	/**
	 * Diz se a viagem ainda está em curso (o JNPC está fora do mundo, a caminho da base).
	 *
	 * @return {@code true} até a chegada
	 */
	public boolean inProgress() {
		return this.arrivalAtMillis > 0L;
	}

	/**
	 * Cópia marcada como "chegou": a hora da chegada vira 0, mas a duração fica (o FarClock ainda
	 * precisa dela para cobrar a fome da viagem na sessão longe que continua na base).
	 *
	 * @return a viagem terminada
	 */
	public TravelInfo arrived() {
		return new TravelInfo(0L, this.departedAtMillis, this.from, this.ticks);
	}
}
