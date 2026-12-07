/*
 * ActivityLog.java: o "diário curto" de cada JNPC para o radar: as últimas ações, em português.
 *
 * PARA QUE SERVE: o radar (RadarExport → tools/radar/radar.html) mostra, no cartão de cada JNPC, o que ele
 * fez agora há pouco: mudou de ação, coletou itens, lutou, apanhou, comeu, viajou, voltou de uma sessão
 * longe. É uma ferramenta de debug: fica só na memória do servidor (some ao desligar) e não muda nada no
 * jogo.
 *
 * QUEM ESCREVE AQUI: JnpcBrain (troca de ação), ExpeditionBag (itens que entraram na bolsa e mobs mortos),
 * CombatEvents (golpes dados e levados), JnpcHunger (comida), JnpcManager (viagem e saída para longe),
 * FarClock (resumo da sessão longe) e JnpcDeath (morte).
 *
 * JUNTAR REPETIÇÕES: dez golpes no mesmo zumbi viram uma linha "atacou Zumbi (x10)", e cinco troncos
 * seguidos viram "coletou 5 Tronco de Carvalho". Duas entradas com a mesma "chave" seguidas, a menos de
 * MERGE_SECONDS uma da outra, viram uma só, com a contagem somada e a hora atualizada.
 */
package dev.istillhere.jnpc;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * As últimas ações de cada JNPC, pelo UUID do jogador.
 */
public final class ActivityLog {

	/** Quantas linhas cada JNPC guarda (as mais antigas saem). 12 cabem no cartão do radar sem rolar muito. */
	private static final int MAX_ENTRIES = 12;

	/**
	 * Até quantos segundos depois da última, uma entrada com a mesma chave se junta a ela (em vez de abrir
	 * uma linha nova). 10 s: os golpes de uma luta e os itens de uma árvore ficam juntos; a mesma ação
	 * minutos depois vira outra linha.
	 */
	private static final long MERGE_SECONDS = 10L;

	/**
	 * Uma linha do log.
	 *
	 * @param millis quando aconteceu (a última vez, se juntou repetições), em milissegundos do relógio do computador
	 * @param key    o que identifica "a mesma ação" para juntar repetições (ex.: "hit:minecraft:zombie")
	 * @param format o texto; com "%d" a contagem entra no lugar dele ("coletou %d Pedregulho"); sem, a
	 *               contagem aparece no fim como "(x3)" quando passa de 1
	 * @param count  quantas vezes (ou quantos itens) foram juntados
	 */
	public record Entry(long millis, String key, String format, int count) {

		/**
		 * O texto pronto para mostrar.
		 *
		 * @return o texto com a contagem
		 */
		public String text() {
			if (this.format.contains("%d")) {
				return this.format.replace("%d", Integer.toString(this.count));
			}
			return this.count > 1 ? this.format + " (x" + this.count + ")" : this.format;
		}
	}

	/** Os logs, por UUID. ConcurrentHashMap: o radar lê na thread do servidor, mas por segurança. */
	private static final Map<UUID, Deque<Entry>> LOGS = new ConcurrentHashMap<>();

	private ActivityLog() {
	}

	/**
	 * Registra uma ação que conta 1 (golpe, troca de ação, refeição...).
	 *
	 * @param owner  UUID do jogador dono do JNPC
	 * @param key    a chave para juntar repetições
	 * @param format o texto (ver {@link Entry#format})
	 */
	public static void add(UUID owner, String key, String format) {
		add(owner, key, format, 1);
	}

	/**
	 * Registra uma ação com quantidade (itens coletados). Junta com a última linha se a chave for a mesma
	 * e ela tiver acontecido há menos de MERGE_SECONDS.
	 *
	 * @param owner  UUID do jogador dono do JNPC
	 * @param key    a chave para juntar repetições
	 * @param format o texto (ver {@link Entry#format})
	 * @param count  a quantidade
	 */
	public static void add(UUID owner, String key, String format, int count) {
		if (count <= 0) {
			return;
		}
		long now = System.currentTimeMillis();
		Deque<Entry> log = LOGS.computeIfAbsent(owner, uuid -> new ArrayDeque<>());
		synchronized (log) {
			Entry last = log.peekLast();
			if (last != null && last.key().equals(key) && now - last.millis() <= MERGE_SECONDS * 1000L) {
				log.pollLast();
				log.addLast(new Entry(now, key, format, last.count() + count));
				return;
			}
			log.addLast(new Entry(now, key, format, count));
			while (log.size() > MAX_ENTRIES) {
				log.pollFirst();
			}
		}
	}

	/**
	 * As linhas guardadas, da mais nova para a mais antiga (o radar mostra nessa ordem).
	 *
	 * @param owner UUID do jogador
	 * @return cópia da lista (vazia se não houver nada)
	 */
	public static List<Entry> recent(UUID owner) {
		Deque<Entry> log = LOGS.get(owner);
		if (log == null) {
			return List.of();
		}
		synchronized (log) {
			List<Entry> copy = new ArrayList<>(log);
			java.util.Collections.reverse(copy);
			return copy;
		}
	}

	/**
	 * Apaga o log de um jogador (ele entrou no servidor: o JNPC dele acabou).
	 *
	 * @param owner UUID do jogador
	 */
	public static void clear(UUID owner) {
		LOGS.remove(owner);
	}
}
