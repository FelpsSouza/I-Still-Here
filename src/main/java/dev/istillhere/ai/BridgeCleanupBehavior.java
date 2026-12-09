/*
 * BridgeCleanupBehavior.java: o JNPC volta à beira de cada PONTE TEMPORÁRIA (as feitas para alcançar
 * troncos; ver BridgeBuilder) e a desmonta, devolvendo os blocos para onde saíram. É um "trabalho de
 * dentro": quando acaba, chama o que vem depois (a patrulha, ou a próxima linha do livro).
 *
 * POR QUE DEPOIS E NÃO NA HORA: logo depois de cortar a árvore, o JNPC ainda replanta e quebra as
 * folhas do outro lado. Desmontar antes o deixaria sem caminho de volta. Por isso a patrulha (ao
 * retomar) e o fim do "coletar" chamam este comportamento, com o JNPC já livre.
 *
 * COMO UM JOGADOR (correção do teste de 2026-12-07, quando a ponte sumia inteira com o JNPC em cima):
 * o JNPC vai até o bloco da ponte vizinho do último, agacha, tira o último bloco, recua um bloco,
 * tira o próximo, e assim até a beira. Nunca tira o bloco em que está pisando, e termina em chão firme
 * do lado de onde a ponte saiu. Sem caminho ou sem chegar a tempo, o resto da ponte fica no mundo
 * (BridgeBuilder.keepAt), para o JNPC não ficar preso tentando.
 *
 * CONEXÕES: criado por PatrolBehavior.tick e GatherBehavior.finish; usa BridgeBuilder (brain.bridge()).
 */
package dev.istillhere.ai;

import java.util.function.Consumer;
import dev.istillhere.jnpc.JnpcPlayer;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * Desmonta as pontes temporárias do JNPC, uma por vez.
 */
final class BridgeCleanupBehavior implements JnpcBehavior {

	/** Tempo máximo (ticks) para chegar ao lugar de tirar um bloco (30 s). */
	private static final int WALK_TIMEOUT_TICKS = 600;

	/**
	 * Pausa (ticks) entre chegar ao lugar, agachado, e tirar o bloco: o ritmo de um jogador (e dá tempo
	 * de o JNPC parar de deslizar). 5 ticks = 0,25 s.
	 */
	private static final int REMOVE_DELAY_TICKS = 5;

	/** O que vem depois (retomar a patrulha, ou seguir para a próxima linha do livro). */
	private final Consumer<JnpcBrain> then;

	/** O comportamento "de fora" (a patrulha), para as regras dela valerem aqui; ou {@code null}. */
	private final @Nullable JnpcBehavior outer;

	/** O lugar (dos pés) de onde o próximo bloco sai, os ticks andando até ele e os ticks parado lá. */
	private @Nullable BlockPos current;
	private int ticks;
	private int waitTicks;

	/**
	 * Cria o comportamento.
	 *
	 * @param outer o comportamento de fora (a patrulha), ou {@code null}
	 * @param then  o que fazer quando não houver mais ponte para desmontar
	 */
	BridgeCleanupBehavior(@Nullable JnpcBehavior outer, Consumer<JnpcBrain> then) {
		this.outer = outer;
		this.then = then;
	}

	/**
	 * Um bloco por vez: anda até o lugar de tirar o próximo (BridgeBuilder.nextRemovalStand), agacha,
	 * espera um instante e tira. Sem mais pontes, solta o agachar e chama o "depois".
	 *
	 * @param brain o cérebro
	 */
	@Override
	public void tick(JnpcBrain brain) {
		BridgeBuilder bridge = brain.bridge();
		BlockPos stand = bridge.nextRemovalStand();
		if (stand == null) {
			bridge.releaseCrouch();
			this.then.accept(brain);
			return;
		}
		if (!stand.equals(this.current)) {
			this.current = stand;
			this.ticks = 0;
			this.waitTicks = 0;
		}
		JnpcPlayer jnpc = brain.jnpc();
		if (jnpc.blockPosition().equals(stand) && jnpc.onGround()) {
			brain.navigator().stop();
			// Agachado: o jogo não deixa o jogador agachado cair da beira (vale para o JNPC também).
			jnpc.setShiftKeyDown(true);
			if (++this.waitTicks >= REMOVE_DELAY_TICKS) {
				bridge.removeNext(); // o próximo lugar é um bloco para trás (ver nextRemovalStand)
				this.waitTicks = 0;
			}
			return;
		}
		this.waitTicks = 0;
		if (++this.ticks > WALK_TIMEOUT_TICKS
				|| (!brain.navigator().isMoving() && !brain.navigator().moveTo(stand, 0, false))) {
			brain.navigator().stop();
			bridge.releaseCrouch();
			BlockPos start = bridge.nextRemovalStart();
			if (start != null) {
				bridge.keepAt(start);
			}
		}
	}

	@Override
	public String describe() {
		return "desmontando ponte";
	}

	@Override
	public @Nullable JnpcBehavior resumesTo() {
		return this.outer;
	}
}
