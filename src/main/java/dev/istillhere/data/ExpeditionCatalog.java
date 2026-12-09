/*
 * ExpeditionCatalog.java: o catálogo de lugares do mundo para as expedições às terras desconhecidas.
 *
 * DE ONDE VÊM OS LUGARES: cada vez que um jogador real desbloqueia um bioma ou estrutura
 * (ExpeditionPlaces.unlock), a "foto" do lugar (perigo, blocos, animais, baús) entra também aqui, além da
 * lista do próprio jogador. Assim o catálogo só tem lugares que já existem no mundo (o jogo já os gerou)
 * e que já têm foto: nenhum chunk é gerado só para a expedição (decisão do usuário: "só lugares gerados").
 *
 * PARA QUE SERVE: a linha "expedição desconhecida" sorteia um lugar daqui, mesmo que o dono do JNPC nunca
 * tenha pisado nele (é isso que a torna "desconhecida"), com mais risco e mais recompensa
 * (expedition.unknown_difficulty_multiplier e expedition.unknown_reward_multiplier). O rendimento é o
 * do lugar de verdade, pela foto. O lugar NÃO fica desbloqueado para o dono: só pisando nele.
 *
 * SavedData: dados guardados junto com o mundo (não com um jogador). Arquivo no disco:
 * world/data/i_still_here/expedition_catalog.dat
 *
 * Lido e mudado pelo ExpeditionPlaces (gravar, sortear, hora dos baús).
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.istillhere.IStillHere;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * A lista de lugares conhecidos do mundo (de qualquer jogador).
 */
public class ExpeditionCatalog extends SavedData {

	/** Receita de gravação: a lista de lugares, na ordem em que entraram. */
	public static final Codec<ExpeditionCatalog> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ExpeditionPlace.CODEC.listOf().fieldOf("places").forGetter(data -> List.copyOf(data.places))
	).apply(instance, ExpeditionCatalog::new));

	/** Tipo do SavedData: nome do arquivo, como criar um vazio e a receita. */
	public static final SavedDataType<ExpeditionCatalog> TYPE = new SavedDataType<>(
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "expedition_catalog"), ExpeditionCatalog::new, CODEC);

	/** Os lugares. O mais antigo fica no começo (é o primeiro a sair quando o limite enche). */
	private final List<ExpeditionPlace> places = new ArrayList<>();

	/** Catálogo vazio (mundo novo). */
	public ExpeditionCatalog() {
	}

	/**
	 * Catálogo lido do arquivo.
	 *
	 * @param loaded os lugares gravados
	 */
	private ExpeditionCatalog(List<ExpeditionPlace> loaded) {
		this.places.addAll(loaded);
	}

	/**
	 * O catálogo do mundo.
	 *
	 * @param server o servidor
	 * @return o catálogo
	 */
	public static ExpeditionCatalog get(MinecraftServer server) {
		return server.getDataStorage().computeIfAbsent(TYPE);
	}

	/**
	 * Diz se o catálogo quer um lugar novo aqui: não há outro da mesma região perto dele e a região ainda
	 * não tem lugares demais. Separado do {@link #add} porque tirar a foto do lugar custa (olha blocos e
	 * baús em volta): ela só é tirada se alguém (o jogador ou o catálogo) quiser o lugar.
	 *
	 * @param kind        bioma ou estrutura
	 * @param id          o ID do bioma ou estrutura
	 * @param pos         onde o jogador está
	 * @param minDistance distância mínima entre dois lugares da mesma região (expedition.min_place_distance)
	 * @param perRegion   quantos lugares da mesma região cabem (expedition.places_per_region)
	 * @return {@code true} se o lugar deve entrar
	 */
	public boolean wants(String kind, Identifier id, GlobalPos pos, double minDistance, int perRegion) {
		int sameRegion = 0;
		for (ExpeditionPlace known : this.places) {
			if (!known.kind().equals(kind) || !known.id().equals(id)) {
				continue;
			}
			sameRegion++;
			if (known.pos().dimension().equals(pos.dimension()) && known.pos().pos().closerThan(pos.pos(), minDistance)) {
				return false; // já conhecido aqui perto
			}
		}
		return sameRegion < perRegion;
	}

	/**
	 * Grava um lugar (depois de {@link #wants} dizer que sim).
	 *
	 * @param place     o lugar (foto recém-tirada)
	 * @param maxPlaces limite total do catálogo (expedition.catalog_max_places); ao passar, sai o mais antigo
	 */
	public void add(ExpeditionPlace place, int maxPlaces) {
		this.places.add(place);
		while (this.places.size() > maxPlaces) {
			this.places.removeFirst();
		}
		this.setDirty(); // avisa o jogo que o arquivo precisa ser regravado no próximo salvamento
	}

	/**
	 * Sorteia um lugar do catálogo para as terras desconhecidas.
	 *
	 * <p>Prefere as regiões (bioma ou estrutura) que o dono do JNPC ainda não desbloqueou: é isso que
	 * torna a expedição "desconhecida", e evita sortear a própria base (o bioma onde o dono vive é sempre
	 * desbloqueado). Se o dono já conhece todas as regiões do catálogo, vale qualquer lugar. Dentro de cada
	 * grupo todos têm a mesma chance: cada região tem no máximo expedition.places_per_region lugares,
	 * então nenhum bioma comum domina o sorteio.
	 *
	 * @param random a fonte de sorteio
	 * @param known  as regiões que o dono já desbloqueou (os lugares da lista dele)
	 * @return o lugar, ou vazio se o catálogo está vazio
	 */
	public Optional<ExpeditionPlace> random(RandomSource random, List<ExpeditionPlace> known) {
		if (this.places.isEmpty()) {
			return Optional.empty();
		}
		List<ExpeditionPlace> unknown = new ArrayList<>();
		for (ExpeditionPlace place : this.places) {
			if (known.stream().noneMatch(mine -> sameRegion(mine, place))) {
				unknown.add(place);
			}
		}
		List<ExpeditionPlace> pool = unknown.isEmpty() ? this.places : unknown;
		return Optional.of(pool.get(random.nextInt(pool.size())));
	}

	/**
	 * A versão gravada agora de um lugar (a hora dos baús muda depois de uma expedição).
	 *
	 * @param place a cópia guardada na expedição
	 * @return a versão atual, ou a própria cópia se o lugar saiu do catálogo
	 */
	public ExpeditionPlace current(ExpeditionPlace place) {
		for (ExpeditionPlace known : this.places) {
			if (samePlace(known, place)) {
				return known;
			}
		}
		return place;
	}

	/**
	 * Marca a hora em que os baús de um lugar voltam a render (freio anti-farm, expedition.loot_cooldown_hours).
	 * Vale para o mundo todo: os baús de verdade são os mesmos para todos (sem o Lootr).
	 *
	 * @param place   o lugar
	 * @param readyAt hora do jogo (ticks) em que os baús rendem de novo
	 */
	public void markLootUsed(ExpeditionPlace place, long readyAt) {
		for (int i = 0; i < this.places.size(); i++) {
			if (samePlace(this.places.get(i), place)) {
				this.places.set(i, this.places.get(i).withLootReadyAt(readyAt));
				this.setDirty();
			}
		}
	}

	/**
	 * Quantos lugares o catálogo tem (comando de debug).
	 *
	 * @return o tamanho
	 */
	public int size() {
		return this.places.size();
	}

	/**
	 * Apaga o catálogo (comando de debug).
	 */
	public void clear() {
		this.places.clear();
		this.setDirty();
	}

	/**
	 * Mesmo bioma ou estrutura (o tipo e o ID).
	 *
	 * @param a um lugar
	 * @param b outro
	 * @return {@code true} se são da mesma região
	 */
	private static boolean sameRegion(ExpeditionPlace a, ExpeditionPlace b) {
		return a.kind().equals(b.kind()) && a.id().equals(b.id());
	}

	/**
	 * Mesmo lugar: mesma região e mesma posição.
	 *
	 * @param a um lugar
	 * @param b outro
	 * @return {@code true} se são o mesmo lugar
	 */
	private static boolean samePlace(ExpeditionPlace a, ExpeditionPlace b) {
		return sameRegion(a, b) && a.pos().equals(b.pos());
	}
}
