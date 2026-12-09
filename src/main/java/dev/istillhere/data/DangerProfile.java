/*
 * DangerProfile.java: o "perigo da área" de um JNPC, guardado na ficha (Fase 4, etapa 3).
 *
 * Quando o JNPC sai do mundo para virar "só dados" (longe), o mod olha a área da tarefa dele uma vez
 * (DangerScanner) e anota aqui quais monstros podem aparecer ali e com que chance, de dia e de noite.
 * Longe, os chunks não estão carregados: a etapa 4 (combate esperado) vai usar só estes números, sem
 * olhar o mundo de novo.
 *
 * Este arquivo só guarda e grava os números (record + codec). O cálculo fica em
 * jnpc/DangerScanner.java. A ficha (JnpcRecord) leva um DangerProfile no campo "danger".
 */
package dev.istillhere.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;

/**
 * Perigo da área da tarefa: a lista de monstros possíveis e quantos lugares foram olhados.
 *
 * <p>COMO LER OS NÚMEROS: o jogo cria monstros "tentando" lugares ao acaso perto dos jogadores. Para
 * cada monstro, {@code day} e {@code night} dizem a chance de uma tentativa feita num lugar ao acaso
 * da área virar AQUELE monstro (já contando o sorteio da lista do bioma, a luz, o chão e o espaço).
 * A soma de todos é a chance de uma tentativa virar algum monstro. É uma medida relativa ("o pântano é
 * 3x mais perigoso que a planície"), não a quantidade de monstros por minuto: a etapa 4 converte isso
 * em combates.
 *
 * @param spots   quantos lugares (em chunks carregados) entraram na conta; 0 = área não pôde ser
 *                olhada (chunks descarregados): perigo desconhecido, não "zero"
 * @param entries um item por tipo de monstro com chance maior que zero, do mais provável (de noite)
 *                para o menos
 * @param dragonShare fração dos lugares olhados que fica dentro de uma "área de dragão" (estruturas da
 *                tag i_still_here:jnpc_dragon_areas, ex.: ninhos e cavernas de dragão do Ice and Fire);
 *                0 = nenhuma. Longe, aumenta as lutas contra dragão (ver FarCombat). Pedido do usuário
 *                em 2026-12-07.
 * @param dragonAreas a mesma fração separada por estrutura (ex.: iceandfire:fire_dragon_roost → 0,25):
 *                diz QUAL dragão mora ali (regras em DragonRules). Fase 5, lutas de dragão pela conta
 *                de DPS (2026-12-07). Fichas antigas: vazio (sem lutas de dragão até a próxima saída).
 */
public record DangerProfile(int spots, List<Entry> entries, float dragonShare, Map<Identifier, Float> dragonAreas) {

	/** Perfil vazio: nada olhado ainda (fichas antigas e JNPCs no mundo). */
	public static final DangerProfile UNKNOWN = new DangerProfile(0, List.of());

	/**
	 * Perfil sem área de dragão (fichas antigas, terras desconhecidas).
	 *
	 * @param spots   lugares olhados
	 * @param entries os monstros
	 */
	public DangerProfile(int spots, List<Entry> entries) {
		this(spots, entries, 0.0F, Map.of());
	}

	/**
	 * Um tipo de monstro possível na área.
	 *
	 * @param mob   o ID do tipo de entidade (ex.: minecraft:zombie); ID e não o tipo em si, para que um
	 *              mob de um mod removido não quebre a leitura da ficha
	 * @param day   chance por tentativa, com o céu de meio-dia
	 * @param night chance por tentativa, com o céu de meia-noite
	 * @param group tamanho médio do grupo quando ele aparece (média de mínimo e máximo da lista do bioma)
	 */
	public record Entry(Identifier mob, float day, float night, float group) {

		/** Codec de um item: os nomes ("mob", "day"...) são os que aparecem no arquivo. */
		public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Identifier.CODEC.fieldOf("mob").forGetter(Entry::mob),
				Codec.FLOAT.fieldOf("day").forGetter(Entry::day),
				Codec.FLOAT.fieldOf("night").forGetter(Entry::night),
				Codec.FLOAT.fieldOf("group").forGetter(Entry::group)
		).apply(instance, Entry::new));
	}

	/**
	 * Codec do perfil. "lenient" na lista: se um item não puder ser lido, a lista inteira vale vazia em
	 * vez de a ficha falhar (a próxima saída para longe calcula de novo).
	 */
	public static final Codec<DangerProfile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.optionalFieldOf("spots", 0).forGetter(DangerProfile::spots),
			Entry.CODEC.listOf().lenientOptionalFieldOf("mobs", List.of()).forGetter(DangerProfile::entries),
			// optionalFieldOf com padrão 0: fichas gravadas antes deste campo continuam lendo.
			Codec.FLOAT.optionalFieldOf("dragon_share", 0.0F).forGetter(DangerProfile::dragonShare),
			// Também opcional (fichas antigas). "lenient": um nome ruim zera o mapa em vez de a ficha falhar.
			Codec.unboundedMap(Identifier.CODEC, Codec.FLOAT).lenientOptionalFieldOf("dragon_areas", Map.of())
					.forGetter(DangerProfile::dragonAreas)
	).apply(instance, DangerProfile::new));

	/**
	 * Diz se a área foi olhada (algum lugar em chunk carregado).
	 *
	 * @return {@code false} se o perigo é desconhecido
	 */
	public boolean isKnown() {
		return this.spots > 0;
	}

	/**
	 * Soma das chances de todos os monstros: a chance de uma tentativa de criar monstro na área dar
	 * certo, com o céu de dia ou de noite.
	 *
	 * @param night {@code true} para a noite
	 * @return a soma (de 0 a 1)
	 */
	public float total(boolean night) {
		float sum = 0.0F;
		for (Entry entry : this.entries) {
			sum += night ? entry.night : entry.day;
		}
		return sum;
	}

	/**
	 * Resumo de uma linha para o log do servidor (em inglês, como o resto do log), ex.:
	 * {@code 32 spots, day 0.0%, night 9.1% (minecraft:zombie 3.2%/x1.0, ...)}.
	 *
	 * @return o resumo
	 */
	public String summary() {
		if (!this.isKnown()) {
			return "unknown (no loaded spot)";
		}
		StringBuilder text = new StringBuilder();
		text.append(this.spots).append(" spots, day ").append(percent(this.total(false)))
				.append(", night ").append(percent(this.total(true)));
		if (!this.entries.isEmpty()) {
			text.append(" (");
			for (int i = 0; i < this.entries.size(); i++) {
				Entry entry = this.entries.get(i);
				if (i > 0) {
					text.append(", ");
				}
				text.append(entry.mob()).append(' ').append(percent(entry.day())).append('/')
						.append(percent(entry.night())).append(" x").append(String.format(java.util.Locale.ROOT, "%.1f", entry.group()));
			}
			text.append(')');
		}
		if (this.dragonShare > 0.0F) {
			text.append(", dragon area ").append(percent(this.dragonShare)).append(' ').append(this.dragonAreas.keySet());
		}
		return text.toString();
	}

	/**
	 * Formata uma chance (0 a 1) como porcentagem com uma casa ("9.1%"). Locale.ROOT: ponto decimal
	 * sempre, seja qual for o idioma do computador do servidor.
	 *
	 * @param chance a chance
	 * @return o texto
	 */
	public static String percent(float chance) {
		return String.format(java.util.Locale.ROOT, "%.1f%%", chance * 100.0F);
	}
}
