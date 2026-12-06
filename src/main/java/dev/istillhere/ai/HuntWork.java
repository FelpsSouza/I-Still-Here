/*
 * HuntWork.java: a caça (Fase 3, etapa 7b). Roda DENTRO da patrulha ativa (e da patrulha ativa do
 * "sem comida"): quando a patrulha não tem planta para colher nem árvore para cortar, pergunta aqui se
 * há um animal para caçar. Se houver, entrega o animal ao combate (JnpcCombat.startHunt), que corre
 * atrás e bate, como numa luta.
 *
 * REGRAS:
 *  - quem pode ser caçado: HuntRules (tag jnpc_huntable, protegidos, cercado, população mínima);
 *  - só com espaço na bolsa de expedição (a carne e o couro vão para ela; ExpeditionBag.onLivingDrops);
 *  - caça consciente (decisão do usuário): depois de cada animal caçado, o próximo só depois de
 *    patrol.hunt_interval minutos (o relógio fica no JnpcBrain);
 *  - só animais dentro do raio da patrulha em volta da base (e até HUNT_VERTICAL_RANGE blocos acima
 *    ou abaixo dela).
 *
 * COMO SABE SE CAÇOU: o combate não avisa. Quando a luta acaba e a patrulha volta a chamar o tick,
 * este arquivo olha o animal que entregou: morto = caçado (conta e começa o intervalo); vivo = a caça
 * falhou (fugiu do raio, inalcançável, outra luta passou na frente) e o animal fica de lado por
 * SKIP_TICKS para o JNPC não insistir nele.
 *
 * CUSTO: o teste de cercado do HuntRules é caro (até 4096 blocos). Por isso a busca roda só a cada
 * SCAN_INTERVAL_TICKS, só quando a caça está liberada, e testa no máximo MAX_CHECKS_PER_SCAN animais.
 *
 * CONEXÕES: criado pela PatrolBehavior (um por patrulha); usa HuntRules, JnpcCombat e o relógio da
 * caça do JnpcBrain. TODO(fase3): a tarefa "caçar" (etapa 7c) também usa.
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * A caça dentro da patrulha.
 */
public class HuntWork {

	/** De quantos em quantos ticks procurar um animal (20 = 1 s). */
	private static final int SCAN_INTERVAL_TICKS = 20;

	/** Quantos animais (os mais perto) passam pelo teste caro do HuntRules em cada busca. */
	private static final int MAX_CHECKS_PER_SCAN = 3;

	/**
	 * Altura (blocos, para cima e para baixo da base) em que procura animais. Como nos invasores: sem
	 * limite, um animal numa caverna embaixo da base viraria um alvo inalcançável.
	 */
	private static final int HUNT_VERTICAL_RANGE = 8;

	/** Por quantos ticks um animal que escapou fica de lado (1200 = 1 min). */
	private static final long SKIP_TICKS = 1200L;

	/** O animal entregue ao combate, ou {@code null} se não está caçando. */
	private @Nullable Animal prey;

	/** Animais que escaparam: UUID → tick do jogo até quando ficam de lado. */
	private final Map<UUID, Long> skipped = new HashMap<>();

	/** Tick do jogo da próxima busca. */
	private long nextScanAt;

	/** Quantos animais foram caçados nesta patrulha (para o /istillhere list). */
	private int huntedCount;

	/**
	 * Um tick da caça (chamado pela patrulha quando não há colheita nem árvore). Só é chamado com o
	 * combate parado: enquanto o combate caça, a patrulha não roda.
	 *
	 * @param brain  o cérebro
	 * @param radius o raio da patrulha (em volta da base)
	 * @return {@code true} se começou uma caça neste tick (a patrulha não anda)
	 */
	public boolean tick(JnpcBrain brain, int radius) {
		JnpcPlayer jnpc = brain.jnpc();
		long now = jnpc.level().getGameTime();
		this.checkLastHunt(brain, now);
		if (now < this.nextScanAt || !brain.isHuntReady() || !brain.combat().canStartHunt() || ExpeditionBag.of(jnpc).isFull()) {
			return false;
		}
		this.nextScanAt = now + SCAN_INTERVAL_TICKS;
		Animal found = this.findPrey(brain, radius, now);
		if (found == null || !brain.combat().startHunt(found, radius)) {
			return false;
		}
		this.prey = found;
		brain.navigator().stop();
		IStillHere.LOGGER.info("JNPC of {} is hunting {} at {}", jnpc.getPlainTextName(), found.getName().getString(),
				found.blockPosition().toShortString());
		return true;
	}

	/**
	 * Confere como acabou a última caça (ver o cabeçalho, "COMO SABE SE CAÇOU").
	 *
	 * @param brain o cérebro
	 * @param now   o tick do jogo
	 */
	private void checkLastHunt(JnpcBrain brain, long now) {
		Animal last = this.prey;
		if (last == null || brain.combat().isActive()) {
			return;
		}
		this.prey = null;
		if (!last.isAlive()) {
			this.huntedCount++;
			brain.startHuntInterval();
			IStillHere.LOGGER.info("JNPC of {} hunted {} ({} in this patrol)", brain.jnpc().getPlainTextName(),
					last.getName().getString(), this.huntedCount);
		} else {
			this.skipped.put(last.getUUID(), now + SKIP_TICKS);
			// Motivos comuns: o animal fugiu para fora do raio (a distância da base ajuda a ver), outra
			// luta passou na frente, ou o JNPC não conseguiu acertar em 10 s.
			IStillHere.LOGGER.info("JNPC of {} gave up hunting {} at {} ({} blocks from the base)", brain.jnpc().getPlainTextName(),
					last.getName().getString(), last.blockPosition().toShortString(), Math.round(brain.home().horizontalDistanceTo(last)));
		}
	}

	/**
	 * Procura o animal mais perto do JNPC que pode ser caçado.
	 *
	 * @param brain  o cérebro
	 * @param radius o raio em volta da base
	 * @param now    o tick do jogo
	 * @return o animal, ou {@code null}
	 */
	private @Nullable Animal findPrey(JnpcBrain brain, int radius, long now) {
		JnpcPlayer jnpc = brain.jnpc();
		HomePoint home = brain.home();
		if (home.level() != jnpc.level()) {
			return null;
		}
		this.skipped.values().removeIf(until -> until <= now);
		AABB area = new AABB(home.blockPos()).inflate(radius, HUNT_VERTICAL_RANGE, radius);
		// Primeiro o filtro barato (tag, proteções, fora da lista de "escapou"), depois o caro.
		List<Animal> animals = jnpc.level().getEntitiesOfClass(Animal.class, area, animal ->
				animal.isAlive()
						&& animal.is(HuntRules.HUNTABLE)
						&& !this.skipped.containsKey(animal.getUUID())
						&& home.horizontalDistanceTo(animal) <= radius
						&& HuntRules.protectionReason(animal) == null);
		animals.sort(Comparator.comparingDouble(jnpc::distanceToSqr));
		int checks = 0;
		for (Animal animal : animals) {
			if (checks++ >= MAX_CHECKS_PER_SCAN) {
				break;
			}
			if (HuntRules.problem(animal) == null) {
				return animal;
			}
		}
		return null;
	}

	/**
	 * @return quantos animais foram caçados nesta patrulha
	 */
	public int huntedCount() {
		return this.huntedCount;
	}
}
