/*
 * ExpeditionState.java: o andamento da expedição em curso do JNPC (qual linha, para onde, em que fase).
 *
 * POR QUE GRAVAR: a expedição atravessa várias saídas e voltas do mundo (viagem de ida, trabalho longe,
 * volta para casa). Cada volta cria o JNPC de novo a partir do .dat; sem este registro, ele não saberia
 * se já foi, se já trabalhou ou se está voltando, e começaria outra expedição na mesma linha.
 *
 * Gravado no .dat do jogador (attachment EXPEDITION_STATE). Lido e mudado pelo ExpeditionBehavior, pelo
 * JnpcBrain (chegada em casa), pelo JnpcManager (fim do trabalho longe) e pelo FarClock (linha atual).
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.GlobalPos;

/**
 * O andamento de uma expedição.
 *
 * @param line        a linha do livro da expedição (-1 = nenhuma expedição)
 * @param place       o lugar escolhido (vazio nas terras desconhecidas sem lugar conhecido no mundo)
 * @param destination para onde o JNPC viajou
 * @param phase       a fase (ver {@link Phase})
 * @param worked      ticks de trabalho no lugar já contados (somados a cada sessão longe aplicada)
 * @param unknown     {@code true} numa expedição às terras desconhecidas: o lugar veio do catálogo do
 *                    mundo (ExpeditionCatalog), não da lista do dono; mais risco e mais recompensa
 */
public record ExpeditionState(int line, Optional<ExpeditionPlace> place, Optional<GlobalPos> destination, Phase phase, long worked,
		boolean unknown) {

	/** Nenhuma expedição em curso. */
	public static final ExpeditionState NONE = new ExpeditionState(-1, Optional.empty(), Optional.empty(), Phase.GOING, 0L, false);

	/** As fases de uma expedição. */
	public enum Phase {
		/** Indo ou trabalhando no lugar (a conta longe decide quando o trabalho acaba). */
		GOING,
		/** O trabalho acabou (FarClock: End.EXPEDITION_DONE): o JNPC precisa voltar para a base. */
		DONE,
		/** Voltando para a base: ao chegar, guarda a bolsa no Baú de Expedição e segue o livro. */
		RETURNING
	}

	/** Codec: como o andamento é gravado no .dat. A fase vai como texto ("GOING", "DONE", "RETURNING"). */
	public static final Codec<ExpeditionState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.fieldOf("line").forGetter(ExpeditionState::line),
			ExpeditionPlace.CODEC.optionalFieldOf("place").forGetter(ExpeditionState::place),
			GlobalPos.CODEC.optionalFieldOf("destination").forGetter(ExpeditionState::destination),
			Codec.STRING.xmap(Phase::valueOf, Phase::name).optionalFieldOf("phase", Phase.GOING).forGetter(ExpeditionState::phase),
			Codec.LONG.optionalFieldOf("worked", 0L).forGetter(ExpeditionState::worked),
			// Opcional: andamentos gravados antes deste campo existir abrem como "não desconhecida".
			Codec.BOOL.optionalFieldOf("unknown", false).forGetter(ExpeditionState::unknown)
	).apply(instance, ExpeditionState::new));

	/** @return {@code true} se há uma expedição em curso */
	public boolean active() {
		return this.line >= 0;
	}

	/**
	 * A mesma expedição em outra fase.
	 *
	 * @param next a fase nova
	 * @return a cópia
	 */
	public ExpeditionState withPhase(Phase next) {
		return new ExpeditionState(this.line, this.place, this.destination, next, this.worked, this.unknown);
	}

	/**
	 * A mesma expedição com outro total de trabalho.
	 *
	 * @param ticks o total novo
	 * @return a cópia
	 */
	public ExpeditionState withWorked(long ticks) {
		return new ExpeditionState(this.line, this.place, this.destination, this.phase, ticks, this.unknown);
	}
}
