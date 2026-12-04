/*
 * ARQUIVO: PatrolBehavior.java
 * PAPEL NO MOD: a tarefa "patrulhar <raio>": o JNPC anda por pontos aleatórios em volta da base,
 * parando um pouco em cada um, sem sair do raio.
 *
 * REGRAS (decididas na Fase 2):
 *  - O centro é sempre a base (cama, âncora ou spawn do mundo; ver HomePoint).
 *  - Se o JNPC estiver em outra dimensão ou a mais de homeWalkDistance blocos da base (config,
 *    padrão 64), ele não anda até lá: faz a "viagem para casa" e continua patrulhando ao chegar.
 *  - Mais perto que isso, ele simplesmente anda até a área da patrulha.
 *
 * CONEXÕES: criado pelo JnpcBrain; usa JnpcNavigator e HomePoint.
 */
package dev.istillhere.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Comportamento de patrulha.
 */
public class PatrolBehavior implements JnpcBehavior {

	/** Menor pausa (em ticks) num ponto antes de ir ao próximo. 40 ticks = 2 s. */
	private static final int MIN_PAUSE_TICKS = 40;

	/** Maior pausa (em ticks) num ponto. 120 ticks = 6 s. */
	private static final int MAX_PAUSE_TICKS = 120;

	/**
	 * Folga (em blocos) além do raio antes de o JNPC ser considerado "fora da área". O caminho às
	 * vezes contorna um obstáculo e passa um pouco do limite; fora disso, ele volta para a base.
	 */
	private static final int RADIUS_TOLERANCE = 3;

	/** "Chegou" ao ponto quando está a até esta distância dele (blocos). */
	private static final int POINT_ACCURACY = 1;

	/** Quantos pontos tenta sortear num tick antes de desistir e esperar a próxima pausa. */
	private static final int POINT_ATTEMPTS = 5;

	/** Raio da patrulha, em blocos. */
	private final int radius;

	/** Ticks restantes de pausa antes de escolher o próximo ponto. */
	private int pauseTicks;

	/** {@code true} enquanto o JNPC anda de volta para dentro do raio. */
	private boolean returningInside;

	/**
	 * @param radius raio em blocos (já validado pelo TaskParser)
	 */
	public PatrolBehavior(int radius) {
		this.radius = radius;
	}

	@Override
	public void tick(JnpcBrain brain) {
		HomePoint home = brain.home();
		double distance = home.horizontalDistanceTo(brain.jnpc());

		// Longe demais ou em outra dimensão: viagem para casa, continuando esta mesma tarefa depois.
		if (distance > brain.config().homeWalkDistance) {
			brain.goHome(brain.taskIndex());
			return;
		}

		JnpcNavigator navigator = brain.navigator();
		// Fora do raio (nasceu fora dele ou o caminho desviou): volta para o centro.
		if (distance > this.radius + RADIUS_TOLERANCE) {
			if (!this.returningInside || !navigator.isMoving()) {
				this.returningInside = navigator.moveTo(home.blockPos(), POINT_ACCURACY, false);
			}
			return;
		}
		this.returningInside = false;

		if (navigator.isMoving()) {
			return; // ainda indo ao ponto atual
		}
		if (this.pauseTicks > 0) {
			this.pauseTicks--;
			return;
		}
		RandomSource random = brain.jnpc().getRandom();
		this.pauseTicks = Mth.nextInt(random, MIN_PAUSE_TICKS, MAX_PAUSE_TICKS);
		for (int attempt = 0; attempt < POINT_ATTEMPTS; attempt++) {
			if (navigator.moveTo(this.randomPoint(home, random), POINT_ACCURACY, false)) {
				return;
			}
		}
		// Nenhum ponto alcançável agora (ex.: chunk ainda carregando): tenta de novo depois da pausa.
	}

	/**
	 * Sorteia um ponto dentro do círculo do raio, em volta da base.
	 *
	 * <p>A altura usada é a da base; o navegador ajusta para a superfície ao calcular o caminho
	 * (desce se for ar, sobe se for bloco sólido). Isso funciona também no Nether, onde "o bloco
	 * mais alto" seria o teto de bedrock.
	 *
	 * @param home   a base
	 * @param random o gerador de números aleatórios do JNPC
	 * @return o bloco sorteado
	 */
	private BlockPos randomPoint(HomePoint home, RandomSource random) {
		// Raiz quadrada no sorteio da distância: espalha os pontos por igual na área do círculo
		// (sem ela, os pontos se amontoariam perto do centro).
		double distance = Math.sqrt(random.nextDouble()) * this.radius;
		double angle = random.nextDouble() * Math.PI * 2.0;
		BlockPos center = home.blockPos();
		return center.offset((int) Math.round(Math.cos(angle) * distance), 0, (int) Math.round(Math.sin(angle) * distance));
	}

	@Override
	public String describe() {
		return "patrulhando (raio " + this.radius + ")";
	}
}
