/*
 * ExpeditionBehavior.java: a linha "expedição" do livro (Fase 5, pedido do usuário em 2026-12-07).
 *
 * A EXPEDIÇÃO É QUASE TODA FEITA PELA CONTA (decisão do usuário: "vira dados e viaja pela conta"):
 *  1. PARTIDA (este arquivo): escolhe o destino (o lugar desbloqueado mais perto da base, ou as terras
 *     desconhecidas), grava o andamento (ExpeditionState, no .dat) e pede a viagem ao JnpcManager. O
 *     JNPC some do mundo e a ficha vira "viajando" até o lugar (a mesma viagem da volta para casa, com
 *     fome de andar e risco depois de far.travel_safe_minutes).
 *  2. NO LUGAR (FarClock, FarWork): chegando, ele fica longe, só dados, trabalhando por
 *     expedition.work_minutes. Rendimento por valor esperado: blocos, animais e baús da foto do lugar
 *     (ExpeditionPlaces), com a dificuldade e a recompensa do lugar; lutas pelo perigo do lugar.
 *  3. FIM DO TRABALHO: o FarClock prevê a hora (End.EXPEDITION_DONE); nessa hora o JNPC volta ao mundo
 *     por um instante, no lugar, e este comportamento o manda para casa (ReturnHomeBehavior, que o faz
 *     sumir e viajar, porque não há ninguém perto).
 *  4. CHEGADA EM CASA (JnpcBrain.resumeAt): guarda a bolsa no Baú de Expedição e segue o livro.
 *
 * Se um jogador real chegar perto do lugar enquanto o JNPC trabalha lá, o JNPC volta ao mundo ali e
 * fica parado, olhando em volta (TODO(fase7): trabalhar ao vivo no lugar). Quando o jogador sai, ele
 * volta a ser só dados e o trabalho continua de onde parou (ExpeditionState.worked).
 *
 * PEDIDOS PARA DEPOIS (usuário, 2026-12-07; detalhes e perguntas em aberto no PROXIMOS_PASSOS.md,
 * "Expedição longa, com diário e log"):
 *  - TODO(fase6): guardar um log gravado da expedição (só o da última; a próxima sobrescreve) e
 *    contá-la no Diário de Expedição como uma aventura resumida.
 *  - TODO(futuro): expedição sempre como a última tarefa do livro, mais longa, podendo encher o
 *    inventário inteiro, e esvaziar o inventário no Baú de Expedição antes de partir.
 *
 * CONEXÕES: criado pelo JnpcBrain.createBehavior; usa ExpeditionPlaces (lugares) e
 * JnpcManager.requestExpedition (viagem de ida).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.data.ExpeditionPlace;
import dev.istillhere.data.ExpeditionState;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.jnpc.ExpeditionPlaces;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.task.JnpcTask;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.GlobalPos;

/**
 * Comportamento da linha "expedição".
 */
public final class ExpeditionBehavior implements JnpcBehavior {

	/** O que o JNPC está fazendo, para o /istillhere list e o radar. */
	private final String description;

	/**
	 * Cria o comportamento (só por {@link #tryStart}).
	 *
	 * @param description o texto do describe
	 */
	private ExpeditionBehavior(String description) {
		this.description = description;
	}

	/**
	 * Começa (ou continua) a expedição da linha {@code index}.
	 *
	 * <p>Três casos, pelo andamento gravado no .dat:
	 * <ul>
	 *   <li>trabalho acabado (DONE): passa a "voltando" e devolve a volta para casa;</li>
	 *   <li>em curso (GOING) e o JNPC já está no lugar: fica ali, parado (um jogador chegou perto);</li>
	 *   <li>nenhum (ou de outra linha), ou em curso mas o JNPC não está no lugar (ex.: reinício antes da
	 *       viagem): escolhe o destino e pede a viagem.</li>
	 * </ul>
	 *
	 * @param brain o cérebro
	 * @param index a linha do livro
	 * @param task  a tarefa
	 * @return o comportamento (nunca {@code null}: a expedição sempre pode começar, no pior caso às terras
	 *         desconhecidas)
	 */
	static JnpcBehavior tryStart(JnpcBrain brain, int index, JnpcTask.Expedition task) {
		JnpcPlayer jnpc = brain.jnpc();
		ExpeditionState state = jnpc.getData(ModAttachments.EXPEDITION_STATE);
		if (state.active() && state.line() == index) {
			if (state.phase() == ExpeditionState.Phase.DONE) {
				jnpc.setData(ModAttachments.EXPEDITION_STATE, state.withPhase(ExpeditionState.Phase.RETURNING));
				IStillHere.LOGGER.info("JNPC of {} finished its expedition; going home", jnpc.getPlainTextName());
				return new ReturnHomeBehavior(index + 1);
			}
			if (state.phase() == ExpeditionState.Phase.GOING && state.destination().isPresent()
					&& ExpeditionPlaces.atDestination(jnpc, state.destination().get())) {
				return new ExpeditionBehavior("em expedição (" + where(state) + "), parado porque há alguém por perto");
			}
		}
		// Escolhe o destino.
		Optional<ExpeditionPlace> place = Optional.empty();
		boolean unknown = true;
		if (!task.isUnknown()) {
			List<ExpeditionPlace> found = ExpeditionPlaces.find(jnpc, task.target());
			if (found.isEmpty()) {
				// O livro é conferido ao ser editado (ToDoListBook), mas um livro antigo, ou um lugar que
				// saiu da lista (limite expedition.max_places), cai aqui: vira terras desconhecidas.
				IStillHere.LOGGER.info("JNPC of {}: expedition target \"{}\" is not unlocked; going to unknown lands",
						jnpc.getPlainTextName(), task.target());
			} else {
				place = Optional.of(ExpeditionPlaces.nearest(jnpc, found));
				unknown = false;
			}
		}
		if (unknown) {
			// Terras desconhecidas: um lugar real sorteado do catálogo do mundo (qualquer lugar que algum
			// jogador já pisou). Catálogo vazio: um ponto sorteado longe da base, só com lutas.
			place = ExpeditionPlaces.pickUnknown(jnpc);
		}
		GlobalPos destination = place.map(ExpeditionPlace::pos).orElseGet(() -> ExpeditionPlaces.unknownDestination(jnpc));
		ExpeditionState going = new ExpeditionState(index, place, Optional.of(destination), ExpeditionState.Phase.GOING, 0L, unknown);
		jnpc.setData(ModAttachments.EXPEDITION_STATE, going);
		IStillHere.LOGGER.info("JNPC of {} leaves on an expedition to {} at {} in {}", jnpc.getPlainTextName(), where(going),
				destination.pos().toShortString(), destination.dimension().identifier());
		// A viagem acontece no fim do tick (JnpcManager): tirar um jogador do mundo no meio do tick dele
		// é arriscado. Até lá, este comportamento não faz nada.
		JnpcManager.requestExpedition(jnpc, destination);
		return new ExpeditionBehavior("partindo em expedição (" + where(going) + ")");
	}

	/**
	 * Nome do destino para os textos.
	 *
	 * @param state o andamento
	 * @return o ID do lugar, ou "terras desconhecidas" (com o lugar sorteado, se houver)
	 */
	private static String where(ExpeditionState state) {
		if (state.unknown()) {
			// O lugar sorteado aparece entre parênteses (comandos de debug e log): o jogador vê "terras
			// desconhecidas" no livro, mas o host precisa saber para onde o JNPC foi.
			return state.place().map(place -> "terras desconhecidas: " + place.id()).orElse("terras desconhecidas");
		}
		return state.place().map(place -> place.id().toString()).orElse("terras desconhecidas");
	}

	/**
	 * Nada a fazer a cada tick: a viagem e o trabalho são feitos pela conta. Parado no lugar, o JNPC só
	 * espera o jogador ir embora (a FarSimulation o tira do mundo).
	 *
	 * @param brain o cérebro
	 */
	@Override
	public void tick(JnpcBrain brain) {
	}

	@Override
	public String describe() {
		return this.description;
	}

	/**
	 * Chegada em casa depois de uma expedição (chamado pelo JnpcBrain.resumeAt, antes de qualquer
	 * tarefa): encerra a expedição e diz se a bolsa deve ser guardada agora.
	 *
	 * @param brain o cérebro
	 * @return {@code true} se havia uma expedição voltando (o cérebro então guarda a bolsa)
	 */
	static boolean finishReturn(JnpcBrain brain) {
		JnpcPlayer jnpc = brain.jnpc();
		ExpeditionState state = jnpc.getData(ModAttachments.EXPEDITION_STATE);
		if (!state.active() || state.phase() != ExpeditionState.Phase.RETURNING) {
			return false;
		}
		jnpc.setData(ModAttachments.EXPEDITION_STATE, ExpeditionState.NONE);
		IStillHere.LOGGER.info("JNPC of {} is back home from its expedition to {}", jnpc.getPlainTextName(), where(state));
		return true;
	}
}
