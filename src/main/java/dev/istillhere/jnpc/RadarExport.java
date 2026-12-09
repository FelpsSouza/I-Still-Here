/*
 * RadarExport.java: grava o arquivo de dados do radar, uma FERRAMENTA DE DEBUG (decisão do usuário em
 * 2026-12-07: não faz parte do release; serve para ver o que os JNPCs longe dos jogadores estão
 * fazendo). Desligado por padrão; a página fica só no repositório (tools/radar), fora do jar.
 *
 * O QUE É: a cada radar.interval_seconds, com radar.enabled ligado, o servidor escreve um arquivo JSON
 * com o estado de todos os JNPCs (no mundo, longe, viajando, na fila) e dos jogadores reais. A página
 * tools/radar/radar.html do repositório lê esse arquivo e desenha um "radar" fora do jogo. Nada aqui
 * muda o jogo: é só leitura do estado e escrita de um arquivo.
 *
 * JSON: um formato de texto para dados estruturados ({"nome": valor, "lista": [...]}), que qualquer
 * página web lê sem biblioteca. O Minecraft já traz a biblioteca Gson, usada aqui para montá-lo.
 *
 * ONDE: <pasta do mundo>/i_still_here/radar/radar.json (o estado atual) e, com radar.history ligado,
 * history.jsonl na mesma pasta (uma linha JSON por gravação, para o replay da página).
 *
 * PRIVACIDADE (config radar): desligado por padrão; radar.hide_coordinates desloca X e Z por um valor
 * sorteado a cada início do servidor (as distâncias continuam certas, as coordenadas reais não
 * aparecem); radar.show_names troca os nomes por "JNPC 1", "Jogador 1"; radar.include_players tira os
 * jogadores reais.
 *
 * ARMADILHAS:
 *  - a escrita acontece na thread do servidor, mas o arquivo é pequeno (alguns KB) e só a cada 2 s;
 *  - o arquivo é escrito primeiro num ".tmp" e depois trocado de uma vez, para a página nunca ler um
 *    arquivo pela metade; no Windows a troca pode falhar se outro programa estiver com o arquivo aberto,
 *    e aí ele é copiado por cima (a página só lê de novo 2 s depois);
 *  - qualquer erro de disco vira um aviso no log (uma vez por minuto no máximo) e o jogo continua.
 *
 * CONEXÕES: registrado em IStillHere (evento ServerTickEvent.Post); lê JnpcSavedData, JnpcPlayer,
 * JnpcBrain, ExpeditionBag e WorkPace (os mesmos dados do /istillhere list), e o ActivityLog (as últimas
 * ações de cada JNPC).
 */
package dev.istillhere.jnpc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.istillhere.IStillHere;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.ai.JnpcBrain;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.JnpcRecord;
import dev.istillhere.data.JnpcSavedData;
import dev.istillhere.task.JnpcTask;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Gravação periódica do arquivo do radar.
 */
public final class RadarExport {

	/** Versão do formato do arquivo; a página confere e avisa se não souber ler. Suba ao mudar o formato. */
	private static final int FORMAT_VERSION = 1;

	/** Ticks do jogo por hora (20 por segundo x 3600), para as horas de sessão. */
	private static final double TICKS_PER_HOUR = 72000.0;

	/**
	 * Maior deslocamento sorteado (blocos, para cada lado) com radar.hide_coordinates. Grande o bastante
	 * para não dar para "adivinhar" a coordenada real; múltiplo de 16 para os chunks continuarem alinhados.
	 */
	private static final int MAX_OFFSET_CHUNKS = 6250; // 6250 x 16 = 100 000 blocos

	/** Intervalo mínimo entre dois avisos de erro de disco no log (ms), para não encher o log. */
	private static final long ERROR_LOG_INTERVAL_MILLIS = 60_000L;

	/** Gson com saída compacta (o arquivo é lido por programa, não por gente). */
	private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

	/** Ticks desde a última gravação. */
	private static int ticksSinceWrite;

	/** Deslocamento sorteado em X e Z (hide_coordinates). Sorteado de novo a cada início do servidor. */
	private static int offsetX;

	/** Deslocamento sorteado em Z. */
	private static int offsetZ;

	/** Se o deslocamento já foi sorteado neste início do servidor. */
	private static boolean offsetReady;

	/** Hora (ms) do último aviso de erro no log. */
	private static long lastErrorLogMillis;

	/** Nomes anônimos dados nesta sessão do servidor, por tipo ("JNPC", "Jogador"). Só na memória. */
	private static final Map<String, Map<UUID, String>> ANONYMOUS = new HashMap<>();

	/** Classe só de métodos estáticos: não é instanciada. */
	private RadarExport() {
	}

	/**
	 * Evento "fim do tick do servidor" (20 vezes por segundo). Conta o tempo e, com o radar ligado,
	 * grava o arquivo a cada radar.interval_seconds.
	 *
	 * @param event o evento (dá o servidor)
	 */
	public static void onServerTick(ServerTickEvent.Post event) {
		if (!IStillHereConfig.RADAR_ENABLED.get()) {
			ticksSinceWrite = 0;
			return;
		}
		if (++ticksSinceWrite < IStillHereConfig.ticks(IStillHereConfig.RADAR_INTERVAL_SECONDS)) {
			return;
		}
		ticksSinceWrite = 0;
		MinecraftServer server = event.getServer();
		if (!offsetReady) {
			// Sorteio uma vez por início do servidor (o deslocamento fica só na memória: nunca vai para disco).
			RandomSource random = RandomSource.create();
			offsetX = (random.nextInt(2 * MAX_OFFSET_CHUNKS + 1) - MAX_OFFSET_CHUNKS) * 16;
			offsetZ = (random.nextInt(2 * MAX_OFFSET_CHUNKS + 1) - MAX_OFFSET_CHUNKS) * 16;
			offsetReady = true;
		}
		String json = GSON.toJson(snapshot(server));
		write(server, json);
	}

	/**
	 * Esquece o deslocamento sorteado (chamado quando o servidor para, para o próximo início sortear outro).
	 */
	public static void reset() {
		offsetReady = false;
		ticksSinceWrite = 0;
		ANONYMOUS.clear();
	}

	/**
	 * Monta o retrato atual: hora, jogadores, JNPCs e fila.
	 *
	 * @param server o servidor
	 * @return o objeto JSON
	 */
	private static JsonObject snapshot(MinecraftServer server) {
		boolean hide = IStillHereConfig.RADAR_HIDE_COORDINATES.get();
		boolean names = IStillHereConfig.RADAR_SHOW_NAMES.get();
		long gameTime = server.overworld().getGameTime();
		long nowMillis = System.currentTimeMillis();

		JsonObject root = new JsonObject();
		root.addProperty("format", FORMAT_VERSION);
		root.addProperty("time", nowMillis);
		root.addProperty("gameTime", gameTime);
		root.addProperty("hiddenCoordinates", hide);
		root.addProperty("maxJnpcs", IStillHereConfig.BALANCE_MAX_JNPCS.get());
		root.addProperty("bagSlots", IStillHereConfig.GATHER_BAG_SLOTS.get());

		JsonArray players = new JsonArray();
		if (IStillHereConfig.RADAR_INCLUDE_PLAYERS.get()) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (player instanceof JnpcPlayer) {
					continue;
				}
				JsonObject entry = new JsonObject();
				entry.addProperty("name", names ? player.getPlainTextName() : anonymousName(player.getUUID(), "Jogador"));
				entry.addProperty("dimension", player.level().dimension().identifier().toString());
				entry.addProperty("spectator", player.isSpectator());
				addPosition(entry, "pos", player.position(), hide);
				players.add(entry);
			}
		}
		root.add("players", players);

		JnpcSavedData data = JnpcSavedData.get(server);
		JsonArray jnpcs = new JsonArray();
		for (JnpcRecord record : data.all()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("name", names ? record.name() : anonymousName(record.uuid(), "JNPC"));
			ServerPlayer player = server.getPlayerList().getPlayer(record.uuid());
			if (player instanceof JnpcPlayer jnpc) {
				describeLive(entry, jnpc, gameTime, hide);
			} else if (record.isTraveling()) {
				entry.addProperty("state", "traveling");
				entry.addProperty("arrivesInSeconds", Math.max(0L, (record.arrivalAtMillis() - nowMillis) / 1000L));
				record.travel().from().ifPresent(from -> addGlobal(entry, "pos", from, hide));
				// Destino da viagem: a base, o lugar de uma expedição ou o Baú de Expedição (a ficha guarda em
				// farPos onde o JNPC estará ao chegar). Sem ele, a página diria sempre "chega em casa".
				record.farPos().ifPresent(to -> {
					entry.addProperty("destinationDimension", to.dimension().identifier().toString());
					addPosition(entry, "destination", Vec3.atBottomCenterOf(to.pos()), hide);
				});
			} else if (record.isFar()) {
				entry.addProperty("state", "far");
				addGlobal(entry, "pos", record.farPos().orElseThrow(), hide);
				entry.addProperty("farMinutes", Math.max(0L, (gameTime - record.farSince()) / 1200L));
				if (record.farEndsAt() > 0L) {
					entry.addProperty("farEndsInMinutes", Math.max(0L, (record.farEndsAt() - gameTime) / 1200L));
				}
			} else {
				entry.addProperty("state", "unknown"); // ficha sem JNPC no mundo (não deveria acontecer)
			}
			// Log de ações (ActivityLog): as últimas linhas, da mais nova para a mais antiga, com a idade em
			// segundos (a página mostra "há N s"). Vale para todos os estados: longe e viajando, o log
			// guarda o que aconteceu antes e o resumo da sessão longe.
			JsonArray log = new JsonArray();
			for (ActivityLog.Entry line : ActivityLog.recent(record.uuid())) {
				JsonObject item = new JsonObject();
				item.addProperty("secondsAgo", Math.max(0L, (nowMillis - line.millis()) / 1000L));
				item.addProperty("text", line.text());
				log.add(item);
			}
			entry.add("log", log);
			jnpcs.add(entry);
		}
		root.add("jnpcs", jnpcs);

		JsonArray queue = new JsonArray();
		for (JnpcRecord record : data.queued()) {
			queue.add(names ? record.name() : anonymousName(record.uuid(), "JNPC"));
		}
		root.add("queue", queue);
		return root;
	}

	/**
	 * Preenche os dados de um JNPC que está no mundo: posição, base, tarefa, vida, fome, bolsa e ritmo.
	 *
	 * @param entry    o objeto JSON do JNPC
	 * @param jnpc     o JNPC
	 * @param gameTime o relógio do mundo agora
	 * @param hide     se as coordenadas são deslocadas
	 */
	private static void describeLive(JsonObject entry, JnpcPlayer jnpc, long gameTime, boolean hide) {
		entry.addProperty("state", "live");
		entry.addProperty("dimension", jnpc.level().dimension().identifier().toString());
		addPosition(entry, "pos", jnpc.position(), hide);
		entry.addProperty("health", jnpc.getHealth());
		entry.addProperty("maxHealth", jnpc.getMaxHealth());
		entry.addProperty("food", jnpc.getFoodData().getFoodLevel());
		entry.addProperty("bag", ExpeditionBag.of(jnpc).items().size());
		long session = WorkPace.sessionTicks(jnpc, gameTime);
		entry.addProperty("pacePercent", WorkPace.percentOfPlayer(jnpc, gameTime));
		entry.addProperty("sessionHours", session / TICKS_PER_HOUR);
		long untilLeave = WorkPace.ticksUntilInactivity(session);
		if (untilLeave != Long.MAX_VALUE) {
			entry.addProperty("leavesInHours", untilLeave / TICKS_PER_HOUR);
		}
		JnpcBrain brain = jnpc.brain();
		if (brain == null) {
			entry.addProperty("activity", "parado");
			return;
		}
		entry.addProperty("activity", brain.describe());
		HomePoint home = brain.home();
		JsonObject base = new JsonObject();
		base.addProperty("dimension", home.level().dimension().identifier().toString());
		addPosition(base, "pos", home.position(), hide);
		entry.add("base", base);
		JnpcTask task = brain.currentTask();
		if (task != null) {
			entry.addProperty("task", taskType(task));
			Integer radius = taskRadius(task);
			if (radius != null) {
				entry.addProperty("radius", radius);
			}
		}
	}

	/**
	 * Tipo da tarefa em uma palavra (para a cor e o ícone da página).
	 *
	 * @param task a tarefa
	 * @return "patrol", "follow", "gather", "hunt" ou "expedition"
	 */
	private static String taskType(JnpcTask task) {
		return switch (task) {
			case JnpcTask.Patrol ignored -> "patrol";
			case JnpcTask.Follow ignored -> "follow";
			case JnpcTask.Gather ignored -> "gather";
			case JnpcTask.Hunt ignored -> "hunt";
			case JnpcTask.Expedition ignored -> "expedition";
		};
	}

	/**
	 * Raio da tarefa em volta da base, se ela tiver um.
	 *
	 * @param task a tarefa
	 * @return o raio em blocos, ou {@code null} no "seguir" e na expedição (longe da base)
	 */
	private static @Nullable Integer taskRadius(JnpcTask task) {
		return switch (task) {
			case JnpcTask.Patrol patrol -> patrol.radius();
			case JnpcTask.Gather gather -> gather.radius();
			case JnpcTask.Hunt hunt -> hunt.radius();
			case JnpcTask.Follow ignored -> null;
			case JnpcTask.Expedition ignored -> null;
		};
	}

	/**
	 * Escreve uma posição no JSON como {"x":..,"y":..,"z":..}, com o deslocamento de privacidade.
	 *
	 * @param entry onde escrever
	 * @param key   o nome do campo
	 * @param pos   a posição
	 * @param hide  se desloca X e Z
	 */
	private static void addPosition(JsonObject entry, String key, Vec3 pos, boolean hide) {
		JsonObject out = new JsonObject();
		// Uma casa decimal basta para o desenho e deixa o arquivo menor.
		out.addProperty("x", Math.round((pos.x + (hide ? offsetX : 0)) * 10.0) / 10.0);
		out.addProperty("y", Math.round(pos.y * 10.0) / 10.0);
		out.addProperty("z", Math.round((pos.z + (hide ? offsetZ : 0)) * 10.0) / 10.0);
		entry.add(key, out);
	}

	/**
	 * Escreve uma posição de ficha (dimensão + bloco) no JSON, com a dimensão no mesmo objeto do JNPC.
	 *
	 * @param entry onde escrever
	 * @param key   o nome do campo
	 * @param pos   a posição global
	 * @param hide  se desloca X e Z
	 */
	private static void addGlobal(JsonObject entry, String key, GlobalPos pos, boolean hide) {
		entry.addProperty("dimension", pos.dimension().identifier().toString());
		addPosition(entry, key, Vec3.atBottomCenterOf(pos.pos()), hide);
	}

	/**
	 * Nome anônimo ("JNPC 1", "Jogador 2"...) para radar.show_names desligado. Cada tipo tem a própria
	 * contagem, e o número fica o mesmo enquanto o servidor estiver ligado (os rastros e o replay da
	 * página dependem disso). O jogador e o JNPC dele recebem números sem relação, de propósito: assim o
	 * radar não revela quem é o dono de cada JNPC.
	 *
	 * @param uuid   de quem é
	 * @param prefix "JNPC" ou "Jogador"
	 * @return o nome
	 */
	private static String anonymousName(UUID uuid, String prefix) {
		Map<UUID, String> names = ANONYMOUS.computeIfAbsent(prefix, unused -> new HashMap<>());
		return names.computeIfAbsent(uuid, unused -> prefix + " " + (names.size() + 1));
	}

	/**
	 * Grava o arquivo (e uma linha do histórico, se ligado). Erros viram aviso no log.
	 *
	 * @param server o servidor (dá a pasta do mundo)
	 * @param json   o texto a gravar
	 */
	private static void write(MinecraftServer server, String json) {
		Path folder = server.getWorldPath(LevelResource.ROOT).resolve(IStillHere.MOD_ID).resolve("radar");
		try {
			Files.createDirectories(folder);
			Path file = folder.resolve("radar.json");
			Path temporary = folder.resolve("radar.json.tmp");
			Files.writeString(temporary, json, StandardCharsets.UTF_8);
			try {
				Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicFailed) {
				// Windows com o arquivo aberto por outro programa: copia por cima (ver o cabeçalho).
				Files.copy(temporary, file, StandardCopyOption.REPLACE_EXISTING);
				Files.deleteIfExists(temporary);
			}
			if (IStillHereConfig.RADAR_HISTORY.get()) {
				Files.writeString(folder.resolve("history.jsonl"), json + "\n", StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			}
		} catch (IOException error) {
			long now = System.currentTimeMillis();
			if (now - lastErrorLogMillis > ERROR_LOG_INTERVAL_MILLIS) {
				lastErrorLogMillis = now;
				IStillHere.LOGGER.warn("Could not write the JNPC radar file in {}: {}", folder, error.toString());
			}
		}
	}
}
