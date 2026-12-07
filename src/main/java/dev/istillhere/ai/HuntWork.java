/*
 * HuntWork.java: a caça (Fase 3, etapa 7). Roda DENTRO da patrulha ativa (e da patrulha ativa do
 * "sem comida"; etapa 7b) e da tarefa "caçar" (HuntBehavior; etapa 7c): pergunta aqui se há um
 * animal para caçar. Se houver, entrega o animal ao combate (JnpcCombat.startHunt), que corre atrás
 * e bate, como numa luta.
 *
 * ALVO: a patrulha caça qualquer animal (HuntTarget.ANY); a tarefa "caçar vaca" só vacas.
 *
 * REGRAS:
 *  - quem pode ser caçado: HuntRules (tag jnpc_huntable, protegidos, cercado, população mínima);
 *  - só com espaço na bolsa de expedição (a carne e o couro vão para ela; ExpeditionBag.onLivingDrops);
 *  - caça consciente (decisão do usuário): depois de cada animal caçado, o próximo só depois de
 *    patrol.hunt_interval minutos (o relógio fica no JnpcBrain);
 *  - só animais dentro do raio da patrulha em volta da base (e até hunt.vertical_range blocos acima
 *    ou abaixo dela).
 *
 * COMO SABE SE CAÇOU: o combate não avisa. Quando a luta acaba e a patrulha volta a chamar o tick,
 * este arquivo olha o animal que entregou: morto = caçado (conta e começa o intervalo); vivo = a caça
 * falhou (fugiu do raio, inalcançável, outra luta passou na frente) e o animal fica de lado por
 * hunt.escape_retry_seconds para o JNPC não insistir nele. Um animal que escapa hunt.max_escapes vezes é ignorado até a
 * patrulha ou a tarefa acabar (decisão do usuário no fechamento da Fase 3).
 *
 * "SOBROU ALGUM ANIMAL?" (emptyScans, usado pela tarefa "caçar" para acabar): conta os animais do
 * alvo no raio que ainda podem ser caçados, INCLUSIVE os deixados de lado por um tempo depois de
 * escapar (decisão do usuário: a tarefa só acaba quando não sobra nenhum). Não contam os protegidos,
 * os recusados pelo HuntRules (cercado, população mínima) e os ignorados por escapar demais.
 *
 * CUSTO: o teste de cercado do HuntRules é caro (até 4096 blocos). Por isso a busca roda só a cada
 * SCAN_INTERVAL_TICKS, só quando a caça está liberada, e testa no máximo MAX_CHECKS_PER_SCAN animais.
 * Um animal recusado pelo HuntRules fica hunt.rejected_seconds sem ser testado de novo: assim a busca
 * seguinte testa os próximos da fila, e "não sobrou nada para caçar" (emptyScans) só vale
 * depois de todos terem sido testados.
 *
 * CONEXÕES: criado pela PatrolBehavior (um por patrulha); usa HuntRules, JnpcCombat e o relógio da
 * caça do JnpcBrain. Também criado pelo HuntBehavior (tarefa "caçar").
 */
package dev.istillhere.ai;

import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.task.HuntTarget;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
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

	/** Quais animais procurar. */
	private final HuntTarget target;

	/** O animal entregue ao combate, ou {@code null} se não está caçando. */
	private @Nullable Animal prey;

	/** Animais que escaparam: UUID → tick do jogo até quando ficam de lado. */
	private final Map<UUID, Long> escaped = new HashMap<>();

	/** Quantas vezes cada animal escapou. */
	private final Map<UUID, Integer> escapes = new HashMap<>();

	/** Animais que escaparam hunt.max_escapes vezes: ignorados até esta caça acabar. */
	private final Set<UUID> ignored = new HashSet<>();

	/** Animais recusados pelo HuntRules: UUID → tick do jogo até quando não são testados de novo. */
	private final Map<UUID, Long> rejected = new HashMap<>();

	/** Buscas seguidas que não acharam nenhum animal do alvo para testar (ver emptyScans). */
	private int emptyScans;

	/**
	 * Cria a caça.
	 *
	 * @param target quais animais procurar (HuntTarget.ANY na patrulha)
	 */
	public HuntWork(HuntTarget target) {
		this.target = target;
	}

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
			IStillHere.LOGGER.info("JNPC of {} hunted {} ({} so far)", brain.jnpc().getPlainTextName(),
					last.getName().getString(), this.huntedCount);
		} else {
			int count = this.escapes.merge(last.getUUID(), 1, Integer::sum);
			if (count >= IStillHereConfig.HUNT_MAX_ESCAPES.get()) {
				this.ignored.add(last.getUUID());
			} else {
				this.escaped.put(last.getUUID(), now + (long) IStillHereConfig.ticks(IStillHereConfig.HUNT_ESCAPE_RETRY_SECONDS));
			}
			// Motivos comuns: o animal fugiu para fora do raio (a distância da base ajuda a ver), outra
			// luta passou na frente, ou o JNPC não conseguiu acertar em 10 s.
			IStillHere.LOGGER.info("JNPC of {} gave up hunting {} at {} ({} blocks from the base, escape {} of {}{})",
					brain.jnpc().getPlainTextName(), last.getName().getString(), last.blockPosition().toShortString(),
					Math.round(brain.home().horizontalDistanceTo(last)), count, IStillHereConfig.HUNT_MAX_ESCAPES.get(), count >= IStillHereConfig.HUNT_MAX_ESCAPES.get() ? ", now ignored" : "");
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
		this.escaped.values().removeIf(until -> until <= now);
		this.rejected.values().removeIf(until -> until <= now);
		AABB area = new AABB(home.blockPos()).inflate(radius, IStillHereConfig.HUNT_VERTICAL_RANGE.get(), radius);
		// Primeiro o filtro barato (tag, proteções, ignorados), depois o caro.
		List<Animal> animals = jnpc.level().getEntitiesOfClass(Animal.class, area, animal ->
				animal.isAlive()
						&& animal.is(HuntRules.HUNTABLE)
						&& this.target.matches(animal)
						&& !this.ignored.contains(animal.getUUID())
						&& home.horizontalDistanceTo(animal) <= radius
						&& HuntRules.protectionReason(animal) == null);
		animals.sort(Comparator.comparingDouble(jnpc::distanceToSqr));
		int checks = 0;
		for (Animal animal : animals) {
			UUID id = animal.getUUID();
			if (this.escaped.containsKey(id) || this.rejected.containsKey(id)) {
				continue; // de lado por um tempo
			}
			if (checks++ >= MAX_CHECKS_PER_SCAN) {
				break;
			}
			if (HuntRules.problem(animal) == null) {
				this.emptyScans = 0;
				return animal;
			}
			this.rejected.put(id, now + (long) IStillHereConfig.ticks(IStillHereConfig.HUNT_REJECTED_SECONDS)); // recusado: a próxima busca testa outros
		}
		// Sobrou algum? Os de lado depois de escapar contam; os recusados pelo HuntRules não (ver o
		// cabeçalho). ORDEM IMPORTA: conta DEPOIS dos testes desta busca, para um animal recém-recusado
		// (ex.: num cercado) não manter a tarefa viva para sempre.
		boolean anyLeft = animals.stream().anyMatch(animal -> !this.rejected.containsKey(animal.getUUID()));
		this.emptyScans = anyLeft ? 0 : this.emptyScans + 1;
		return null;
	}

	/**
	 * Quantas buscas seguidas não acharam nenhum animal do alvo que ainda possa ser caçado: dentro do
	 * raio, todos os animais do alvo estão protegidos, recusados pelo HuntRules, ignorados por
	 * escapar demais, ou não existem (os de lado por um tempo depois de escapar ainda contam). A tarefa
	 * "caçar" usa isso para saber que acabou. Só conta buscas de verdade (durante o intervalo da caça
	 * consciente não há busca, e o número não muda).
	 *
	 * @return o número de buscas vazias seguidas
	 */
	public int emptyScans() {
		return this.emptyScans;
	}

	/**
	 * Diz se uma caça está em andamento (o animal foi entregue ao combate e a luta não acabou).
	 *
	 * @return {@code true} caçando
	 */
	public boolean isHunting() {
		return this.prey != null;
	}

	/**
	 * @return quantos animais foram caçados nesta patrulha ou tarefa
	 */
	public int huntedCount() {
		return this.huntedCount;
	}
}
