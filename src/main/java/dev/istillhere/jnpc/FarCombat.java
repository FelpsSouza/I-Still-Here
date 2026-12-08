/*
 * FarCombat.java: as lutas "esperadas" de um JNPC enquanto ele está longe (Fase 4, etapa 4).
 *
 * Longe, o JNPC é só dados: não há monstros de verdade em volta dele. Este arquivo faz as contas de
 * como teriam sido as lutas, a partir do perigo da área (DangerProfile, etapa 3) e do equipamento do
 * JNPC. O relógio da simulação (FarClock) chama este arquivo em três momentos:
 *  1. no começo do cálculo, {@link #plan} prepara um "plano de luta" para cada monstro possível:
 *     quantos golpes o JNPC precisa para derrotá-lo, quanto dano ele toma enquanto isso, quanto
 *     cansaço (fome) isso custa, quanto a arma e a armadura se gastam e quanto XP ele dá;
 *  2. durante o cálculo, {@link Plan#nextFight} sorteia QUANDO acontece a próxima luta e
 *     {@link Plan#fight} sorteia CONTRA QUEM e quanto dano o JNPC tomou nela;
 *  3. no fim, {@link #apply} aplica no jogador de verdade o que as lutas deixaram: desgaste da arma e
 *     da armadura, drops (pela loot table real de cada monstro) e XP na bolsa de expedição.
 *
 * TUDO PELAS REGRAS DO JOGO (conferido nos fontes da 26.1.2): dano da arma pelos atributos do JNPC com
 * a arma na mão (inclui acessórios do Curios e afixos de mods; veja withWeapon)
 * (como o CombatEquipment escolhe a arma), encantamentos de dano (EnchantmentHelper.modifyDamage),
 * armadura e dureza (CombatRules.getDamageAfterAbsorb), encantamentos de proteção
 * (EnchantmentHelper.getDamageProtection), dano pela dificuldade (o "scaling" do tipo de dano, como
 * em Player.hurtServer), desgaste da armadura (1 por peça a cada 4 de dano, mínimo 1, como em
 * LivingEntity.doHurtEquipment) e cansaço de 0,1 por golpe dado e por golpe levado. Os números de
 * cada monstro (vida, armadura, dano) vêm de uma cópia dele criada só para ler os atributos (nunca
 * entra no mundo), então monstros de outros mods funcionam igual.
 *
 * SORTEIO REPETÍVEL: o sorteio usa uma semente fixa da sessão longe (farSince + UUID). Por isso a
 * PREVISÃO do fim (feita na saída para longe) e o cálculo de verdade (ao voltar) sorteiam as mesmas
 * lutas, nos mesmos momentos.
 *
 * TERRAS DESCONHECIDAS (decisão do usuário, 2026-12-06): se a área não pôde ser olhada (perigo
 * desconhecido), o perigo é sorteado pela dificuldade do mundo entre risk.unknown_danger_min e max,
 * com os monstros da tag i_still_here:jnpc_unknown_lands_mobs, e as recompensas (drops e XP) contam
 * risk.unknown_reward_multiplier vezes.
 *
 * SIMPLIFICAÇÕES (anotadas para nivelar com o uso): o JNPC sempre vence a luta, a não ser que a vida
 * acabe; golpes críticos corpo a corpo, escudo, poções e ataques especiais (explosão do creeper, flechas) não entram;
 * o golpe de cada monstro usa o atributo de dano de ataque dele, um golpe por segundo.
 *
 * ARMA DE LONGE (etapa 8; item 12 das decisões: "a conta do modo longe usa a melhor das duas"): com
 * arco ou besta e munição, cada monstro tem também um plano de luta de longe (flecha com o arco todo
 * puxado ou a besta carregada; Força e outros encantamentos de dano pelo EnchantmentHelper, como
 * AbstractArrow.onHitEntity). O monstro só começa a bater depois de RANGED_APPROACH_TICKS (o tempo de
 * chegar perto). Em cada luta vale o plano que toma MENOS dano, enquanto houver flechas; as flechas
 * gastas saem do inventário no fim (Infinidade vale) e o arco ou a besta leva 1 de desgaste por tiro.
 * A flecha do arco todo puxado (e a da besta disparada por um jogador) sai sempre crítica: o jogo
 * soma um bônus sorteado de 0 a dano/2 + 1 (AbstractArrow.onHitEntity); aqui entra a MÉDIA desse
 * bônus (valor esperado). Sem Perfuração e sem Rajada (conta conservadora).
 *
 * APOTHEOSIS (Fase 5, itens A4 e A5; decisão do usuário em 2026-12-07): com o Apotheosis instalado, cada
 * luta pode ser contra um INVASOR (chefe; chance pelo nível de mundo do dono, com a espera entre um e
 * outro) ou contra um ELITE do monstro sorteado (chance do elite). Os números vêm dos arquivos de dados
 * do Apotheosis (ApothMobs) e os bônus entram na cópia do monstro antes de medir a luta. O invasor
 * derrotado sorteia também as loot tables extras dele (boss_drops) para a bolsa. Sem o Apotheosis, nada
 * disso é sorteado e a conta fica como antes. Config: risk.apotheosis_mobs e
 * risk.apotheosis_chance_multiplier.
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.ai.BlockBreaker;
import dev.istillhere.ai.CombatEquipment;
import dev.istillhere.ai.JnpcCombat;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.task.JnpcTask;
import dev.istillhere.book.ToDoListBook;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.DangerProfile;
import dev.istillhere.data.JnpcRecord;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.jetbrains.annotations.Nullable;

/**
 * Combate esperado do modo longe. Só métodos estáticos e as classes de dados abaixo.
 */
public final class FarCombat {

	/**
	 * Tag de monstros das "terras desconhecidas" ("data/i_still_here/tags/entity_type/
	 * jnpc_unknown_lands_mobs.json"): os monstros usados quando o perigo da área é desconhecido, todos
	 * com a mesma chance. Padrão: zumbi, esqueleto, aranha e creeper. O host pode mudar por datapack.
	 */
	public static final TagKey<EntityType<?>> UNKNOWN_LANDS_MOBS = TagKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_unknown_lands_mobs"));

	/** Ticks entre dois golpes de um monstro (a espera do ataque corpo a corpo comum é de 20 ticks). */
	private static final int MOB_ATTACK_INTERVAL_TICKS = 20;

	/** Cansaço de cada golpe dado (Player.attack: causeFoodExhaustion(0.1)). */
	private static final float EXHAUSTION_PER_ATTACK = 0.1F;

	/** Ticks em uma hora de servidor ligado (20 por segundo). */
	private static final double TICKS_PER_HOUR = 20.0 * 60.0 * 60.0;

	/** Duração de um dia do jogo, em ticks. */
	private static final long DAY_LENGTH = 24000L;

	/**
	 * Início e fim da noite no relógio do dia (0 = nascer do sol). Entre 13000 e 23000 o céu já está
	 * escuro o bastante para monstros nascerem a céu aberto; fora disso vale o perigo "de dia".
	 */
	private static final long NIGHT_START = 13000L;

	/** Ver {@link #NIGHT_START}. */
	private static final long NIGHT_END = 23000L;

	/** Armaduras: as quatro partes do corpo que levam desgaste ao tomar dano. */
	private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

	/** Dano base de uma flecha (AbstractArrow: baseDamage = 2.0). */
	private static final double ARROW_BASE_DAMAGE = 2.0;

	/** Velocidade da flecha com o arco todo puxado (BowItem: força 1,0 x 3,0). */
	private static final float BOW_ARROW_POWER = 3.0F;

	/** Velocidade da flecha da besta (CrossbowItem.ARROW_POWER, privado no jogo). */
	private static final float CROSSBOW_ARROW_POWER = 3.15F;

	/**
	 * Luta de longe: ticks em que o JNPC atira antes de o monstro chegar perto e começar a bater (40 =
	 * 2 s: um monstro andando cobre uns 8 a 10 blocos nesse tempo, do alcance de tiro até o corpo a
	 * corpo). Simplificação, anotada para nivelar com o uso.
	 */
	private static final int RANGED_APPROACH_TICKS = 40;

	/** Valor de {@link Plan#arrowsLeft} para "flechas sem fim" (Infinidade). */
	private static final long INFINITE_ARROWS = Long.MAX_VALUE;

	/** Construtor privado: a classe só tem métodos estáticos. */
	private FarCombat() {
	}

	/**
	 * O plano de luta contra um tipo de monstro (valores médios de UMA luta).
	 *
	 * @param id         o ID do monstro (para o log e a loot table)
	 * @param day        chance por tentativa de dia (do perfil de perigo)
	 * @param night      chance por tentativa de noite
	 * @param damage     dano médio que o JNPC toma na luta, já com dificuldade, armadura e proteção
	 * @param exhaustion cansaço da luta (golpes dados e levados)
	 * @param attacks    golpes que o JNPC dá (cada um gasta 1 de durabilidade da arma)
	 * @param armorWear  desgaste de cada peça de armadura na luta
	 * @param xp         XP que o monstro daria ao ser derrotado
	 * @param label      vazio para um monstro comum; "elite ..." ou "invader ..." para os do Apotheosis (log)
	 * @param bonusLoot  loot tables extras sorteadas quando derrotado (invasores do Apotheosis)
	 */
	public record Foe(Identifier id, double day, double night, float damage, float exhaustion, int attacks, int armorWear, int xp,
			String label, List<Identifier> bonusLoot) {

		/**
		 * Um monstro comum (sem rótulo de elite ou invasor e sem loot extra).
		 *
		 * @param id         o ID do monstro
		 * @param day        chance de dia
		 * @param night      chance de noite
		 * @param damage     dano médio tomado
		 * @param exhaustion cansaço
		 * @param attacks    golpes dados
		 * @param armorWear  desgaste da armadura
		 * @param xp         XP
		 */
		public Foe(Identifier id, double day, double night, float damage, float exhaustion, int attacks, int armorWear, int xp) {
			this(id, day, night, damage, exhaustion, attacks, armorWear, xp, "", List.of());
		}

		/**
		 * Uma cópia marcada como elite ou invasor do Apotheosis (Fase 5, A4).
		 *
		 * @param newLabel     o nome para o log ("elite ...", "invader ...")
		 * @param newBonusLoot loot tables extras quando derrotado
		 * @return a cópia
		 */
		Foe special(String newLabel, List<Identifier> newBonusLoot) {
			return new Foe(this.id, this.day, this.night, this.damage, this.exhaustion, this.attacks, this.armorWear, this.xp,
					newLabel, List.copyOf(newBonusLoot));
		}
	}

	/**
	 * Uma loot table extra a sortear por um monstro derrotado (invasor do Apotheosis: "bonus_loot").
	 *
	 * @param mob   o tipo do monstro (a loot table pode olhar quem morreu)
	 * @param table a loot table
	 */
	public record BonusLoot(Identifier mob, Identifier table) {
	}

	/**
	 * Uma versão especial de um monstro no plano (elite ou invasor do Apotheosis), com os números das
	 * duas lutas (perto e longe) já medidos com os bônus.
	 *
	 * @param weight peso no sorteio entre as versões do mesmo grupo
	 * @param melee  a luta corpo a corpo
	 * @param ranged a luta de longe ({@code null} = sem arma de longe ou a flecha não fere)
	 */
	record Special(double weight, Foe melee, @Nullable Foe ranged) {
	}
	/**
	 * Um dragão possível na área (Fase 5, lutas de dragão pela conta de DPS; regras em DragonRules).
	 *
	 * @param structure a estrutura onde ele mora (chave das regras e dos despojos)
	 * @param fight     os números da luta; o peso é a fração dos lugares olhados dentro da estrutura
	 */
	record DragonFoe(Identifier structure, Special fight) {
	}


	/**
	 * O que as lutas deixaram, somado (fica dentro do FarClock.Result).
	 *
	 * @param fights     quantas lutas aconteceram
	 * @param damage     dano total tomado
	 * @param kills      monstros derrotados por ID, na ordem em que apareceram
	 * @param weaponSlot o espaço do inventário da arma usada, ou -1 (mão vazia)
	 * @param attacks    golpes dados ao todo (desgaste da arma)
	 * @param armorWear  desgaste total de cada peça de armadura
	 * @param xp         XP ganho (já multiplicado nas terras desconhecidas)
	 * @param unknown    {@code true} se foram "terras desconhecidas"
	 * @param killer     o monstro que teria matado o JNPC, ou {@code null} se ele sobreviveu
	 * @param rangedSlot o espaço do arco ou da besta (etapa 8), ou -1 sem arma de longe
	 * @param shots      tiros dados com ela (flechas gastas e desgaste)
	 * @param bonusLoot  loot tables extras a sortear (invasores do Apotheosis derrotados) e quantas vezes
	 * @param specials   elites e invasores enfrentados, pelo rótulo (para o log)
	 * @param dragons    dragões derrotados, pela estrutura onde moravam (despojos em DragonRules)
	 */
	public record Summary(int fights, float damage, Map<Identifier, Integer> kills, int weaponSlot, int attacks, int armorWear, int xp,
			boolean unknown, @Nullable Identifier killer, int rangedSlot, int shots, Map<BonusLoot, Integer> bonusLoot,
			Map<String, Integer> specials, Map<Identifier, Integer> dragons) {

		/** Nada aconteceu (sem lutas). */
		public static final Summary NONE = new Summary(0, 0.0F, Map.of(), CombatEquipment.NOT_FOUND, 0, 0, 0, false, null,
				CombatEquipment.NOT_FOUND, 0, Map.of(), Map.of(), Map.of());

		/** @return resumo de uma linha para o log */
		public String describe() {
			return this.fights + " fight(s)" + (this.unknown ? " in unknown lands" : "") + ", "
					+ String.format(java.util.Locale.ROOT, "%.1f", this.damage) + " damage taken, kills " + this.kills
					+ ", " + this.attacks + " weapon hit(s), " + this.shots + " shot(s), armor wear " + this.armorWear + ", " + this.xp + " XP"
					+ (this.specials.isEmpty() ? "" : ", Apotheosis " + this.specials)
					+ (this.dragons.isEmpty() ? "" : ", dragons defeated " + this.dragons)
					+ (this.killer != null ? ", would have been killed by " + this.killer : "");
		}
	}

	/**
	 * Somas mutáveis durante o cálculo (o FarClock as transforma num {@link Summary} no fim).
	 */
	public static final class Tally {
		/** Lutas até agora. */
		int fights;
		/** Dano tomado até agora. */
		float damage;
		/** Derrotados por ID. */
		final Map<Identifier, Integer> kills = new LinkedHashMap<>();
		/** Golpes dados. */
		int attacks;
		/** Desgaste de cada peça de armadura. */
		int armorWear;
		/** XP ganho. */
		int xp;
		/** Quem teria matado o JNPC. */
		@Nullable Identifier killer;
		/** Tiros dados com a arma de longe (etapa 8). */
		int shots;
		/** Loot tables extras a sortear (invasores derrotados). */
		final Map<BonusLoot, Integer> bonusLoot = new LinkedHashMap<>();
		/** Elites e invasores enfrentados, pelo rótulo. */
		final Map<String, Integer> specials = new LinkedHashMap<>();
		/** Dragões derrotados, pela estrutura. */
		final Map<Identifier, Integer> dragons = new LinkedHashMap<>();
		/**
		 * Desfaz a vitória da última luta (o monstro derrotado, os despojos e o XP), para quando o JNPC
		 * morre nela. {@code null} = nada a desfazer.
		 */
		@Nullable Runnable undoLast;

		/**
		 * A última luta foi perdida (o JNPC morreu nela): o monstro não conta como derrotado, sem despojos
		 * nem XP dele. Os golpes, os tiros e o desgaste ficam (a luta aconteceu). Chamado pelo FarClock.
		 */
		public void loseLastFight() {
			if (this.undoLast != null) {
				this.undoLast.run();
				this.undoLast = null;
			}
		}

		/**
		 * Tira 1 de uma contagem, apagando a chave que chega a zero.
		 *
		 * @param map a contagem
		 * @param key a chave
		 * @param <K> o tipo da chave
		 */
		private static <K> void decrement(Map<K, Integer> map, K key) {
			map.computeIfPresent(key, (k, count) -> count > 1 ? count - 1 : null);
		}

		/**
		 * Fecha as somas.
		 *
		 * @param plan o plano (arma e terras desconhecidas), ou {@code null} sem lutas
		 * @return o resumo
		 */
		public Summary summary(@Nullable Plan plan) {
			if (plan == null || this.fights == 0) {
				return Summary.NONE;
			}
			return new Summary(this.fights, this.damage, Map.copyOf(this.kills), plan.weaponSlot, this.attacks, this.armorWear,
					this.xp, plan.unknown, this.killer, plan.rangedSlot, this.shots, Map.copyOf(this.bonusLoot), Map.copyOf(this.specials),
					Map.copyOf(this.dragons));
		}
	}

	/**
	 * O plano de luta de uma sessão longe: os monstros possíveis, a taxa de lutas e o sorteio.
	 */
	public static final class Plan {
		/** Os monstros possíveis, com os números de uma luta corpo a corpo. */
		final List<Foe> foes;
		/**
		 * Os mesmos monstros, com os números de uma luta de longe (etapa 8), na mesma ordem; {@code null}
		 * numa posição = sem plano de longe para esse monstro (sem arma de longe, ou a flecha não fere).
		 */
		final List<@Nullable Foe> rangedFoes;
		/** Espaço do arco ou da besta (-1 = sem arma de longe). */
		final int rangedSlot;
		/** Flechas que ainda sobram no cálculo ({@link #INFINITE_ARROWS} com Infinidade). */
		long arrowsLeft;
		/** Terras desconhecidas? */
		final boolean unknown;
		/** Espaço da arma usada (-1 = mão vazia). */
		final int weaponSlot;
		/** Sorteio com semente fixa da sessão. */
		final RandomSource random;
		/** Relógio do dia (0 a 23999...) no tick 0 do cálculo. */
		final long clockAtStart;
		/** O relógio do dia anda? (gamerule advance_time) */
		final boolean advanceTime;
		/** Lutas por tick de dia e de noite. */
		final double rateDay;
		/** Ver {@link #rateDay}. */
		final double rateNight;
		/** Variação do dano (risk.damage_variation). */
		final double variation;
		/**
		 * Lutas contra dragão por tick (área de dragão: soma das frações das estruturas com dragão conhecido
		 * x risk.dragon_encounters_per_hour); já somadas em {@link #rateDay} e {@link #rateNight}.
		 */
		final double dragonRate;
		/** Os dragões possíveis (vazio = nenhum), com os números de uma luta. */
		final List<DragonFoe> dragons;
		/**
		 * Elites do Apotheosis (Fase 5, A4): para cada monstro de {@link #foes} (mesma ordem), as versões
		 * elite possíveis; vazio = nenhuma. Preenchido pelo {@link FarCombat#plan} só com o Apotheosis.
		 */
		List<List<Special>> elites = List.of();
		/** Chance de cada monstro de {@link #foes} ser um elite (mesma ordem; vazio = nenhuma). */
		double[] eliteChances = new double[0];
		/** Os invasores possíveis (já abertos por raridade); vazio = nenhum. */
		List<Special> invaders = List.of();
		/** Chance de uma luta ser contra um invasor (nível de mundo do dono). */
		double invaderChance;
		/** Espera mínima entre dois invasores, em ticks. */
		long invaderCooldown;
		/** Tick do último invasor (bem no passado = nenhum ainda; sem passar do limite na subtração). */
		long lastInvader = Long.MIN_VALUE / 2;

		/**
		 * @param foes         os monstros (corpo a corpo)
		 * @param rangedFoes   os mesmos monstros, de longe (ver o campo)
		 * @param rangedSlot   o arco ou a besta (-1 = nenhum)
		 * @param arrows       flechas disponíveis
		 * @param unknown      terras desconhecidas
		 * @param weaponSlot   a arma
		 * @param seed         semente do sorteio
		 * @param clockAtStart relógio do dia no começo
		 * @param advanceTime  se o relógio anda
		 * @param rateFactor   multiplicador das lutas (patrulha pacífica: risk.pacific_encounter_multiplier; senão 1)
		 */
		/**
		 * Resumo dos dragões do plano (para o /istillhere debug combat): cada um com os números de UMA luta.
		 *
		 * @return o texto, ou vazio sem dragões
		 */
		public String describeDragons() {
			StringBuilder text = new StringBuilder();
			for (DragonFoe dragon : this.dragons) {
				Foe melee = dragon.fight().melee();
				Foe ranged = dragon.fight().ranged();
				text.append(text.isEmpty() ? "Dragões:" : ";").append(String.format(java.util.Locale.ROOT,
						" %s em %s (%.0f%% dos lugares): %d golpe(s), %.1f de dano", melee.id(), dragon.structure(),
						dragon.fight().weight() * 100.0, melee.attacks(), melee.damage()));
				if (ranged != null) {
					text.append(String.format(java.util.Locale.ROOT, ", de longe %d tiro(s), %.1f de dano", ranged.attacks(), ranged.damage()));
				}
			}
			return text.toString();
		}

		/**
		 * Os monstros possíveis e os números de UMA luta corpo a corpo contra cada um (para o
		 * /istillhere debug combat mostrar como o equipamento muda cada luta, sem depender do sorteio).
		 *
		 * @return a lista (só leitura)
		 */
		public List<Foe> foes() {
			return this.foes;
		}

		/**
		 * Resumo dos elites e invasores do Apotheosis no plano (para o /istillhere debug combat): chance
		 * de invasor, espera e cada versão com os números de UMA luta.
		 *
		 * @return o texto, ou vazio sem o Apotheosis
		 */
		public String describeApotheosis() {
			if (this.invaders.isEmpty() && this.elites.stream().allMatch(List::isEmpty)) {
				return "";
			}
			StringBuilder text = new StringBuilder(String.format(java.util.Locale.ROOT,
					"Apotheosis: chance de invasor %.3f por luta, espera %d ticks", this.invaderChance, this.invaderCooldown));
			for (int i = 0; i < this.elites.size(); i++) {
				for (Special elite : this.elites.get(i)) {
					text.append(String.format(java.util.Locale.ROOT, "; %s (chance %.3f): %d golpe(s), %.1f de dano",
							elite.melee().label(), this.eliteChances[i], elite.melee().attacks(), elite.melee().damage()));
				}
			}
			for (Special invader : this.invaders) {
				text.append(String.format(java.util.Locale.ROOT, "; %s (peso %.1f): %d golpe(s), %.1f de dano",
						invader.melee().label(), invader.weight(), invader.melee().attacks(), invader.melee().damage()));
			}
			return text.toString();
		}

		Plan(List<Foe> foes, List<@Nullable Foe> rangedFoes, int rangedSlot, long arrows, boolean unknown, int weaponSlot, long seed,
				long clockAtStart, boolean advanceTime, double rateFactor, List<DragonFoe> dragons) {
			this.foes = foes;
			this.dragons = dragons;
			this.rangedFoes = rangedFoes;
			this.rangedSlot = rangedSlot;
			this.arrowsLeft = arrows;
			this.unknown = unknown;
			this.weaponSlot = weaponSlot;
			this.random = RandomSource.create(seed);
			this.clockAtStart = clockAtStart;
			this.advanceTime = advanceTime;
			double perTick = IStillHereConfig.RISK_ENCOUNTERS_PER_HOUR.get() * rateFactor / TICKS_PER_HOUR;
			double day = 0.0;
			double night = 0.0;
			for (Foe foe : foes) {
				day += foe.day;
				night += foe.night;
			}
			double dragonShare = 0.0;
			for (DragonFoe dragon : dragons) {
				dragonShare += dragon.fight().weight();
			}
			this.dragonRate = dragonShare * IStillHereConfig.RISK_DRAGON_ENCOUNTERS_PER_HOUR.get() * rateFactor / TICKS_PER_HOUR;
			this.rateDay = day * perTick + this.dragonRate;
			this.rateNight = night * perTick + this.dragonRate;
			this.variation = IStillHereConfig.RISK_DAMAGE_VARIATION.get();
		}

		/**
		 * Diz se é noite num tick do cálculo.
		 *
		 * @param t tick do cálculo (0 = começo da sessão)
		 * @return {@code true} de noite
		 */
		boolean isNight(long t) {
			long clock = Math.floorMod(this.clockAtStart + (this.advanceTime ? t : 0L), DAY_LENGTH);
			return clock >= NIGHT_START && clock < NIGHT_END;
		}

		/**
		 * O próximo tick (depois de {@code t}) em que muda de dia para noite ou de noite para dia.
		 *
		 * @param t tick do cálculo
		 * @return o tick da troca, ou {@link Long#MAX_VALUE} se o relógio está parado
		 */
		private long nextPhaseChange(long t) {
			if (!this.advanceTime) {
				return Long.MAX_VALUE;
			}
			long clock = Math.floorMod(this.clockAtStart + t, DAY_LENGTH);
			long target = clock < NIGHT_START ? NIGHT_START : clock < NIGHT_END ? NIGHT_END : DAY_LENGTH + NIGHT_START;
			return t + (target - clock);
		}

		/**
		 * Sorteia o tick da próxima luta depois de {@code t}.
		 *
		 * <p>COMO: as lutas chegam "ao acaso, numa taxa média" (como clientes numa fila): o tempo até a
		 * próxima segue a distribuição exponencial, {@code -ln(sorteio) / taxa}. A taxa muda entre dia e
		 * noite; se o sorteio passa da troca, recomeça a partir da troca com a taxa nova (essa
		 * distribuição "não tem memória", então recomeçar é correto).
		 *
		 * @param t tick atual do cálculo
		 * @return o tick da próxima luta (sempre maior que {@code t}), ou {@link Long#MAX_VALUE} se nunca
		 */
		public long nextFight(long t) {
			if (this.rateDay <= 0.0 && this.rateNight <= 0.0) {
				return Long.MAX_VALUE;
			}
			long now = t;
			// Limite de voltas só por segurança (um dia tem 2 trocas; 1000 voltas = 500 dias sem luta).
			for (int i = 0; i < 1000; i++) {
				double rate = this.isNight(now) ? this.rateNight : this.rateDay;
				long change = this.nextPhaseChange(now);
				if (rate > 0.0) {
					double gap = -Math.log(1.0 - this.random.nextDouble()) / rate;
					if (now + gap < change) {
						return Math.max(t + 1L, now + (long) Math.ceil(gap));
					}
				}
				if (change == Long.MAX_VALUE) {
					return Long.MAX_VALUE;
				}
				now = change;
			}
			return Long.MAX_VALUE;
		}

		/**
		 * Uma luta no tick {@code t}: sorteia o monstro (pela chance dele na hora do dia) e o dano
		 * tomado (média do plano, variando {@code risk.damage_variation} para cima ou para baixo), e soma
		 * tudo no {@code tally}. Quem chama tira a vida e soma o cansaço.
		 *
		 * @param t     tick do cálculo
		 * @param tally as somas
		 * @return o monstro sorteado e o dano desta luta
		 */
		public Fight fight(long t, Tally tally) {
			boolean night = this.isNight(t);
			// Área de dragão: a parte das lutas que é contra dragão (taxa do dragão / taxa total da hora).
			double rate = night ? this.rateNight : this.rateDay;
			if (this.dragonRate > 0.0 && this.random.nextDouble() * rate < this.dragonRate) {
				return this.dragonFight(tally);
			}
			double total = 0.0;
			for (Foe foe : this.foes) {
				total += night ? foe.night : foe.day;
			}
			double roll = this.random.nextDouble() * total;
			int index = this.foes.size() - 1;
			for (int i = 0; i < this.foes.size(); i++) {
				Foe foe = this.foes.get(i);
				roll -= night ? foe.night : foe.day;
				if (roll < 0.0) {
					index = i;
					break;
				}
			}
			Foe chosen = this.foes.get(index);
			Foe ranged = this.rangedFoes.get(index);
			// Fase 5, A4: a luta pode ser contra um invasor ou um elite do Apotheosis (troca os números).
			Special special = this.rollSpecial(t, index);
			if (special != null) {
				chosen = special.melee();
				ranged = special.ranged();
			}
			// Etapa 8: a melhor das duas armas (a que toma menos dano), enquanto houver flechas.
			boolean shoot = ranged != null && ranged.damage < chosen.damage && this.arrowsLeft >= ranged.attacks;
			if (shoot) {
				chosen = ranged;
				if (this.arrowsLeft != INFINITE_ARROWS) {
					this.arrowsLeft -= ranged.attacks;
				}
			}
			float damage = (float) (chosen.damage * (1.0 + (this.random.nextDouble() * 2.0 - 1.0) * this.variation));
			tally.fights++;
			tally.damage += damage;
			if (shoot) {
				tally.shots += chosen.attacks;
			} else {
				tally.attacks += chosen.attacks;
			}
			tally.armorWear += chosen.armorWear;
			tally.kills.merge(chosen.id, 1, Integer::sum);
			if (!chosen.label().isEmpty()) {
				tally.specials.merge(chosen.label(), 1, Integer::sum);
				for (Identifier table : chosen.bonusLoot()) {
					tally.bonusLoot.merge(new BonusLoot(chosen.id(), table), 1, Integer::sum);
				}
			}
			int xp = chosen.xp * (this.unknown ? IStillHereConfig.RISK_UNKNOWN_REWARD_MULTIPLIER.get() : 1);
			tally.xp += xp;
			Foe won = chosen;
			tally.undoLast = () -> {
				Tally.decrement(tally.kills, won.id);
				if (!won.label().isEmpty()) {
					Tally.decrement(tally.specials, won.label());
					for (Identifier table : won.bonusLoot()) {
						Tally.decrement(tally.bonusLoot, new BonusLoot(won.id(), table));
					}
				}
				tally.xp -= xp;
			};
			return new Fight(chosen, damage);
		}

		/**
		 * Sorteia se a luta é contra uma versão especial do Apotheosis (Fase 5, A4). Primeiro o invasor
		 * (chance do nível de mundo, só depois da espera desde o último), depois o elite do monstro
		 * sorteado (chance dele). Sem o Apotheosis as listas são vazias e nada é sorteado (o sorteio da
		 * sessão fica igual ao de antes).
		 *
		 * @param t     tick do cálculo
		 * @param index o monstro sorteado em {@link #foes}
		 * @return a versão especial, ou {@code null} para o monstro comum
		 */
		private @Nullable Special rollSpecial(long t, int index) {
			if (!this.invaders.isEmpty() && this.invaderChance > 0.0 && t - this.lastInvader >= this.invaderCooldown
					&& this.random.nextDouble() < this.invaderChance) {
				this.lastInvader = t;
				return pickSpecial(this.invaders, this.random);
			}
			if (index < this.eliteChances.length && this.eliteChances[index] > 0.0 && !this.elites.get(index).isEmpty()
					&& this.random.nextDouble() < this.eliteChances[index]) {
				return pickSpecial(this.elites.get(index), this.random);
			}
			return null;
		}

		/**
		 * Uma luta contra dragão (área de dragão; Fase 5, decisão do usuário de 2026-12-07: "use os
		 * cálculos de DPS que usamos para todas as criaturas"). O dragão é sorteado pelo peso (a parte
		 * dos lugares dentro de cada estrutura) e a luta segue a mesma conta dos outros monstros: a arma
		 * que toma menos dano (espada, ou arco/besta enquanto houver flechas), dano com a variação da
		 * config. Vencendo (o FarClock não vê a vida acabar), os despojos do dragão vão para a bolsa no
		 * fim (apply, com as regras de DragonRules).
		 *
		 * @param tally as somas
		 * @return a luta
		 */
		private Fight dragonFight(Tally tally) {
			double total = 0.0;
			for (DragonFoe dragon : this.dragons) {
				total += dragon.fight().weight();
			}
			double roll = this.random.nextDouble() * total;
			DragonFoe picked = this.dragons.get(this.dragons.size() - 1);
			for (DragonFoe dragon : this.dragons) {
				roll -= dragon.fight().weight();
				if (roll < 0.0) {
					picked = dragon;
					break;
				}
			}
			Foe chosen = picked.fight().melee();
			Foe ranged = picked.fight().ranged();
			boolean shoot = ranged != null && ranged.damage < chosen.damage && this.arrowsLeft >= ranged.attacks;
			if (shoot) {
				chosen = ranged;
				if (this.arrowsLeft != INFINITE_ARROWS) {
					this.arrowsLeft -= ranged.attacks;
				}
			}
			float damage = (float) (chosen.damage * (1.0 + (this.random.nextDouble() * 2.0 - 1.0) * this.variation));
			tally.fights++;
			tally.damage += damage;
			if (shoot) {
				tally.shots += chosen.attacks;
			} else {
				tally.attacks += chosen.attacks;
			}
			tally.armorWear += chosen.armorWear;
			tally.xp += chosen.xp;
			// O dragão NÃO entra em kills (a loot table "comum" do tipo não é a dos despojos): entra em
			// dragons, pela estrutura, e o apply sorteia as tabelas e itens da regra.
			tally.dragons.merge(picked.structure(), 1, Integer::sum);
			Identifier structure = picked.structure();
			int xp = chosen.xp;
			tally.undoLast = () -> {
				Tally.decrement(tally.dragons, structure);
				tally.xp -= xp;
			};
			return new Fight(chosen, damage);
		}
	}

	/**
	 * ID usado como "quem matou" quando um dragão vencia na conta antiga (chance fixa, antes de
	 * 2026-12-07). Fica só para fichas gravadas naquela época: o aviso usa JnpcDeath.killerName, que o
	 * traduz para "um dragão". Hoje quem mata é o próprio tipo do dragão.
	 */
	public static final Identifier DRAGON_KILLER = Identifier.fromNamespaceAndPath(dev.istillhere.IStillHere.MOD_ID, "dragon");


	/**
	 * O resultado de uma luta.
	 *
	 * @param foe    o monstro
	 * @param damage o dano tomado
	 */
	public record Fight(Foe foe, float damage) {
	}

	// ------------------------------------------------------------------------------------------
	// Preparação
	// ------------------------------------------------------------------------------------------

	/**
	 * Prepara o plano de luta de uma sessão longe.
	 *
	 * @param player       quem luta (o JNPC, ou o jogador no login: mesmo inventário e mesma armadura)
	 * @param record       a ficha (perfil de perigo e começo da sessão)
	 * @param clockAtStart relógio do dia do Overworld no começo do cálculo
	 * @return o plano, ou {@code null} se não há luta possível (Pacífico, taxa 0, nenhum monstro)
	 */
	public static @Nullable Plan plan(ServerPlayer player, JnpcRecord record, long clockAtStart) {
		ServerLevel level = player.level();
		syncEquipmentAttributes(player);
		if (level.getDifficulty() == Difficulty.PEACEFUL || IStillHereConfig.RISK_ENCOUNTERS_PER_HOUR.get() <= 0.0) {
			return null;
		}
		long seed = record.farSince() ^ record.uuid().getMostSignificantBits();
		DangerProfile profile = record.danger();
		boolean unknown = !profile.isKnown();
		if (unknown) {
			profile = unknownLands(level, seed);
		}
		int weaponSlot = CombatEquipment.bestMeleeSlot(player);
		ItemStack weapon = weaponSlot == CombatEquipment.NOT_FOUND ? ItemStack.EMPTY : player.getInventory().getItem(weaponSlot);
		// Arma de longe (etapa 8): a mesma escolha do combate ao vivo (arco ou besta com munição).
		int rangedSlot = CombatEquipment.rangedSlot(player);
		ItemStack bow = rangedSlot == CombatEquipment.NOT_FOUND ? ItemStack.EMPTY : player.getInventory().getItem(rangedSlot);
		long arrows = bow.isEmpty() ? 0L : arrowsFor(player, bow);
		List<Foe> foes = new ArrayList<>();
		List<@Nullable Foe> rangedFoes = new ArrayList<>();
		for (DangerProfile.Entry entry : profile.entries()) {
			Foe foe = foe(player, level, weapon, entry, List.of());
			if (foe != null) {
				foes.add(foe);
				rangedFoes.add(bow.isEmpty() ? null : rangedFoe(player, level, bow, entry, List.of()));
			}
		}
		// Dragões (Fase 5): um por estrutura de dragão vista, com a regra de DragonRules (idade, despojos).
		// Estrutura sem regra (mod sem arquivo) não gera luta. A luta é a mesma conta dos outros monstros.
		List<DragonFoe> dragons = new ArrayList<>();
		for (Map.Entry<Identifier, Float> area : profile.dragonAreas().entrySet()) {
			DragonRules.Rule rule = DragonRules.forStructure(area.getKey());
			if (rule == null || area.getValue() <= 0.0F) {
				continue;
			}
			DangerProfile.Entry entry = new DangerProfile.Entry(rule.entity(), 1.0F, 1.0F, 1.0F);
			Foe melee = foe(player, level, weapon, entry, List.of(), rule.nbt());
			if (melee == null) {
				// A arma não fere o dragão: o JNPC o evita, como faz com os outros monstros.
				IStillHere.LOGGER.info("Far fights of {}: the dragon {} cannot be hurt with this weapon; avoided",
						player.getPlainTextName(), rule.entity());
				continue;
			}
			Foe ranged = bow.isEmpty() ? null : rangedFoe(player, level, bow, entry, List.of(), rule.nbt());
			dragons.add(new DragonFoe(area.getKey(), new Special(area.getValue(), melee, ranged)));
		}
		// Sem monstros comuns, só há luta se a área tiver dragão (todas as lutas serão contra ele).
		if (foes.isEmpty() && dragons.isEmpty()) {
			return null;
		}
		boolean advanceTime = level.getGameRules().get(GameRules.ADVANCE_TIME);
		double rateFactor = isPacificPatrol(player, record) ? IStillHereConfig.RISK_PACIFIC_ENCOUNTER_MULTIPLIER.get() : 1.0;
		if (rateFactor <= 0.0) {
			return null; // o host desligou as lutas da patrulha pacífica longe
		}
		// Expedição (Fase 5): a dificuldade própria do lugar multiplica as lutas (nas outras tarefas, 1).
		rateFactor *= Math.max(0.0F, record.work().difficulty());
		Plan plan = new Plan(List.copyOf(foes), java.util.Collections.unmodifiableList(rangedFoes), rangedSlot, arrows, unknown, weaponSlot, seed,
				clockAtStart, advanceTime, rateFactor, List.copyOf(dragons));
		if (ApothMobs.active()) {
			addApotheosis(plan, player, level, weapon, bow);
		}
		return plan;
	}

	/**
	 * Põe no plano os elites e invasores do Apotheosis (Fase 5, A4 e A5), pelo nível de mundo do dono
	 * (o JNPC carrega os mesmos dados dele). Cada versão é medida como uma luta normal, com os bônus na
	 * cópia do monstro (ApothMobs.boost). Uma versão que a arma não consegue derrotar fica de fora (o
	 * JNPC a evita, como os monstros comuns).
	 *
	 * @param plan   o plano a completar
	 * @param player o JNPC (ou o jogador)
	 * @param level  a dimensão
	 * @param weapon a arma de perto
	 * @param bow    a arma de longe (ou vazio)
	 */
	private static void addApotheosis(Plan plan, ServerPlayer player, ServerLevel level, ItemStack weapon, ItemStack bow) {
		String tier = ApothMobs.tier(player);
		List<List<Special>> elites = new ArrayList<>();
		double[] chances = new double[plan.foes.size()];
		for (int i = 0; i < plan.foes.size(); i++) {
			Foe base = plan.foes.get(i);
			List<Special> versions = new ArrayList<>();
			for (ApothMobs.Variant variant : ApothMobs.elitesFor(base.id(), level, tier)) {
				Special special = special(player, level, weapon, bow, new DangerProfile.Entry(base.id(), (float) base.day(), (float) base.night(), 1.0F), variant);
				if (special != null) {
					versions.add(special);
				}
			}
			elites.add(List.copyOf(versions));
			chances[i] = versions.isEmpty() ? 0.0 : ApothMobs.eliteChance(base.id(), level, tier);
		}
		List<Special> invaders = new ArrayList<>();
		for (ApothMobs.Variant variant : ApothMobs.invadersFor(level, tier)) {
			Special special = special(player, level, weapon, bow, new DangerProfile.Entry(variant.entity(), 1.0F, 1.0F, 1.0F), variant);
			if (special != null) {
				invaders.add(special);
			}
		}
		plan.elites = List.copyOf(elites);
		plan.eliteChances = chances;
		plan.invaders = List.copyOf(invaders);
		plan.invaderChance = invaders.isEmpty() ? 0.0 : ApothMobs.invaderChance(level, tier);
		plan.invaderCooldown = ApothMobs.invaderCooldown(level);
		IStillHere.LOGGER.debug("Far fights of {}: Apotheosis tier {}, {} elite version(s), {} invader version(s), invader chance {}",
				player.getPlainTextName(), tier, versionsCount(elites), invaders.size(), plan.invaderChance);
	}

	/**
	 * Conta as versões elite de todos os monstros (só para o log).
	 *
	 * @param elites as listas
	 * @return o total
	 */
	private static int versionsCount(List<List<Special>> elites) {
		int total = 0;
		for (List<Special> list : elites) {
			total += list.size();
		}
		return total;
	}

	/**
	 * Mede uma versão especial (elite ou invasor) de um monstro: as duas lutas com os bônus dela.
	 *
	 * @param player  o JNPC
	 * @param level   a dimensão
	 * @param weapon  a arma de perto
	 * @param bow     a arma de longe (ou vazio)
	 * @param entry   o monstro (tipo e chances, que só seguem para o registro da luta)
	 * @param variant a versão
	 * @return a versão medida, ou {@code null} se a arma não a derrota
	 */
	private static @Nullable Special special(ServerPlayer player, ServerLevel level, ItemStack weapon, ItemStack bow,
			DangerProfile.Entry entry, ApothMobs.Variant variant) {
		Foe melee = foe(player, level, weapon, entry, variant.modifiers());
		if (melee == null) {
			return null;
		}
		Foe ranged = bow.isEmpty() ? null : rangedFoe(player, level, bow, entry, variant.modifiers());
		return new Special(variant.weight(), melee.special(variant.label(), variant.bonusLoot()),
				ranged == null ? null : ranged.special(variant.label(), variant.bonusLoot()));
	}

	/**
	 * Sorteia uma versão especial pelo peso.
	 *
	 * @param options as versões (não vazia)
	 * @param random  o sorteio da sessão
	 * @return a escolhida
	 */
	private static Special pickSpecial(List<Special> options, RandomSource random) {
		double total = 0.0;
		for (Special option : options) {
			total += option.weight();
		}
		double roll = random.nextDouble() * total;
		for (Special option : options) {
			roll -= option.weight();
			if (roll < 0.0) {
				return option;
			}
		}
		return options.get(options.size() - 1);
	}

	/**
	 * Diz se a tarefa atual (a linha do livro na ficha) é uma patrulha PACÍFICA. Lê o livro do mesmo
	 * jeito que o FarClock (sem escrever no log); o modo vazio vale o padrão da config (effectiveMode).
	 *
	 * @param player o JNPC ou o jogador (mesmo livro)
	 * @param record a ficha (linha atual)
	 * @return {@code true} se é patrulha pacífica
	 */
	private static boolean isPacificPatrol(ServerPlayer player, JnpcRecord record) {
		List<JnpcTask> tasks = ToDoListBook.readTasksQuietly(player);
		int index = record.taskIndex();
		return index >= 0 && index < tasks.size() && tasks.get(index) instanceof JnpcTask.Patrol patrol
				&& patrol.effectiveMode() == IStillHereConfig.PatrolMode.PEACEFUL;
	}

	/**
	 * Monta o perfil das "terras desconhecidas": os monstros da tag, com a mesma chance cada, e o
	 * perigo total sorteado pela dificuldade (sorteio com a semente da sessão: repetível).
	 *
	 * @param level a dimensão (dificuldade)
	 * @param seed  semente da sessão
	 * @return o perfil sorteado
	 */
	private static DangerProfile unknownLands(ServerLevel level, long seed) {
		RandomSource random = RandomSource.create(seed ^ 0x5DEECE66DL);
		double min = IStillHereConfig.RISK_UNKNOWN_DANGER_MIN.get();
		double max = Math.max(min, IStillHereConfig.RISK_UNKNOWN_DANGER_MAX.get());
		double factor = switch (level.getDifficulty()) {
			case EASY -> IStillHereConfig.RISK_UNKNOWN_EASY_FACTOR.get();
			case HARD -> IStillHereConfig.RISK_UNKNOWN_HARD_FACTOR.get();
			default -> 1.0;
		};
		double night = Math.min(1.0, (min + random.nextDouble() * (max - min)) * factor);
		List<Identifier> mobs = new ArrayList<>();
		for (Holder<EntityType<?>> holder : BuiltInRegistries.ENTITY_TYPE.getTagOrEmpty(UNKNOWN_LANDS_MOBS)) {
			mobs.add(BuiltInRegistries.ENTITY_TYPE.getKey(holder.value()));
		}
		if (mobs.isEmpty()) {
			return DangerProfile.UNKNOWN;
		}
		List<DangerProfile.Entry> entries = new ArrayList<>();
		for (Identifier mob : mobs) {
			float share = (float) (night / mobs.size());
			entries.add(new DangerProfile.Entry(mob, (float) (share * IStillHereConfig.RISK_UNKNOWN_DAY_FACTOR.get()), share, 1.0F));
		}
		// spots = 1 só para o perfil contar como "conhecido" daqui para frente; não vai para a ficha.
		return new DangerProfile(1, entries);
	}

	/**
	 * Põe nos atributos do jogador os bônus das peças que ele está usando (armadura, escudo, mão), como
	 * o jogo faz a cada tick (LivingEntity.collectEquipmentChanges): para cada peça, tira o bônus com o
	 * mesmo nome e põe de novo. Repetir não muda nada.
	 *
	 * <p>POR QUE: a conta longe roda também no LOGIN do dono (FarClock), antes do primeiro tick dele. Os
	 * bônus das peças não são salvos com o jogador (são "transitórios"); o jogo só os põe de volta no
	 * primeiro tick. Sem isto, no login a armadura e a resistência da armadura valiam zero e o JNPC
	 * tomava o dano de quem luta sem armadura (achado no teste dos dragões, 2026-12-07). A Proteção já
	 * contava, porque é lida direto dos itens.
	 *
	 * <p>Limite conhecido: bônus que outros mods aplicam no próprio tick (ex.: acessórios do Curios)
	 * podem continuar de fora no login.
	 *
	 * @param player o jogador (ou o JNPC, em que isto não muda nada)
	 */
	static void syncEquipmentAttributes(ServerPlayer player) {
		for (EquipmentSlot slot : EquipmentSlot.VALUES) {
			ItemStack stack = player.getItemBySlot(slot);
			if (stack.isEmpty() || stack.isBroken()) {
				continue; // item quebrado não dá bônus (como no jogo)
			}
			stack.forEachModifier(slot, (attribute, modifier) -> {
				AttributeInstance instance = player.getAttributes().getInstance(attribute);
				if (instance != null) {
					instance.removeModifier(modifier.id());
					instance.addTransientModifier(modifier);
				}
			});
		}
	}

	/**
	 * Valor de um atributo do JNPC (dano ou velocidade de ataque) como se ele segurasse esta arma.
	 *
	 * <p>POR QUE NÃO SÓ O VALOR BASE: o valor do atributo junta vários bônus (o "modificador" de cada
	 * fonte): a arma na mão, mas também acessórios de mods (Curios: luva do Artifacts, anéis do Iron's
	 * Jewelry), efeitos de poção e bônus de outros mods. A conta antiga partia do valor base e somava só a
	 * arma, então a Power Glove (+dano) não contava longe. Agora: copia o atributo de verdade do JNPC,
	 * tira os bônus do item que está na mão agora (ele pode não ser a arma escolhida) e põe os da arma.
	 * A cópia não mexe no JNPC.
	 *
	 * <p>Os bônus da arma vêm de {@code getAttributeModifiers()}, que no NeoForge dispara o evento
	 * ItemAttributeModifierEvent: assim os afixos do Apotheosis e as peças do Silent Gear entram.
	 *
	 * @param player    o JNPC
	 * @param weapon    a arma escolhida (ou vazio = mão)
	 * @param attribute o atributo
	 * @return o valor final do atributo com essa arma
	 */
	static double withWeapon(ServerPlayer player, ItemStack weapon, Holder<Attribute> attribute) {
		AttributeInstance live = player.getAttribute(attribute);
		if (live == null) {
			return weapon.getAttributeModifiers().compute(attribute, player.getAttributeBaseValue(attribute), EquipmentSlot.MAINHAND);
		}
		AttributeInstance copy = new AttributeInstance(attribute, changed -> { });
		copy.replaceFrom(live);
		player.getMainHandItem().getAttributeModifiers().forEach(EquipmentSlot.MAINHAND, (which, modifier) -> {
			if (which.value() == attribute.value()) {
				copy.removeModifier(modifier.id());
			}
		});
		weapon.getAttributeModifiers().forEach(EquipmentSlot.MAINHAND, (which, modifier) -> {
			if (which.value() == attribute.value()) {
				copy.removeModifier(modifier.id());
				copy.addTransientModifier(modifier);
			}
		});
		return copy.getValue();
	}

	/**
	 * Calcula os números de uma luta contra um monstro.
	 *
	 * @param player o JNPC (ou o jogador)
	 * @param level  a dimensão
	 * @param weapon a arma (ou vazio = mão)
	 * @param entry  o monstro no perfil de perigo
	 * @param boost  bônus de atributo do Apotheosis (elite ou invasor); vazio = monstro comum
	 * @return o plano da luta, ou {@code null} se o monstro não existe mais (mod removido), não é um ser
	 *         vivo ou não pode ser derrotado com essa arma (o JNPC o evita)
	 */
	private static @Nullable Foe foe(ServerPlayer player, ServerLevel level, ItemStack weapon, DangerProfile.Entry entry,
			List<ApothMobs.Modifier> boost) {
		return foe(player, level, weapon, entry, boost, null);
	}

	/**
	 * Igual a {@link #foe(ServerPlayer, ServerLevel, ItemStack, DangerProfile.Entry, List)}, com dados
	 * postos na cópia do monstro antes da conta (a idade de um dragão; ver DragonRules).
	 *
	 * @param player o JNPC (ou o jogador)
	 * @param level  a dimensão
	 * @param weapon a arma (ou vazio = mão)
	 * @param entry  o monstro
	 * @param boost  bônus do Apotheosis; vazio = nenhum
	 * @param nbt    dados para a cópia; {@code null} = nenhum
	 * @return o plano da luta, ou {@code null} (ver o outro método)
	 */
	private static @Nullable Foe foe(ServerPlayer player, ServerLevel level, ItemStack weapon, DangerProfile.Entry entry,
			List<ApothMobs.Modifier> boost, @Nullable CompoundTag nbt) {
		Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(entry.mob());
		if (type.isEmpty() || (entry.day() <= 0.0F && entry.night() <= 0.0F)) {
			return null;
		}
		LivingEntity mob = createMob(level, type.get(), player, nbt);
		if (mob == null) {
			return null;
		}
		if (!boost.isEmpty()) {
			ApothMobs.boost(mob, boost); // elite ou invasor: mais vida, dano, armadura...
		}
		// --- Golpes do JNPC: dano da arma (atributos do JNPC com esta arma na mão, veja withWeapon) e
		// encantamentos de dano contra este monstro, depois a armadura do monstro.
		float baseDamage = (float) withWeapon(player, weapon, Attributes.ATTACK_DAMAGE);
		double speed = withWeapon(player, weapon, Attributes.ATTACK_SPEED);
		DamageSource playerHit = level.damageSources().playerAttack(player);
		float withEnchants = weapon.isEmpty() ? baseDamage : EnchantmentHelper.modifyDamage(level, weapon, mob, playerHit, baseDamage);
		float perHit = CombatRules.getDamageAfterAbsorb(mob, withEnchants, playerHit, mob.getArmorValue(),
				(float) mob.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		if (perHit <= 0.0F) {
			return null;
		}
		// Um golpe com força total a cada 20 / velocidade ticks (o "carregar" da arma), mais a espera
		// a mais depois da barra cheia (combat.melee_extra_delay_seconds), a mesma do JNPC ao vivo.
		int attackInterval = Math.max(1, Mth.ceil(20.0 / Math.max(0.1, speed))) + JnpcCombat.extraDelayTicks();
		return fight(player, level, mob, entry, perHit, attackInterval, 0, EXHAUSTION_PER_ATTACK);
	}

	/**
	 * Calcula os números de uma luta DE LONGE contra um monstro (etapa 8): flechas com o arco todo
	 * puxado (ou a besta carregada), um tiro a cada puxada ou carga.
	 *
	 * <p>DANO DA FLECHA: a mesma conta de AbstractArrow.onHitEntity, arredondada para cima: velocidade x
	 * (dano base 2 com os encantamentos de dano da arma, como a Força). Para os encantamentos, a fonte de
	 * dano é uma flecha criada só para a conta (nunca entra no mundo), porque a Força só vale quando
	 * quem acerta "diretamente" é uma flecha.
	 *
	 * @param player quem atira
	 * @param level  a dimensão
	 * @param weapon o arco ou a besta
	 * @param entry  o monstro no perfil de perigo
	 * @param boost  bônus de atributo do Apotheosis; vazio = monstro comum
	 * @return o plano da luta, ou {@code null} se o monstro não existe mais ou a flecha não o fere
	 */
	private static @Nullable Foe rangedFoe(ServerPlayer player, ServerLevel level, ItemStack weapon, DangerProfile.Entry entry,
			List<ApothMobs.Modifier> boost) {
		return rangedFoe(player, level, weapon, entry, boost, null);
	}

	/**
	 * Igual a {@link #rangedFoe(ServerPlayer, ServerLevel, ItemStack, DangerProfile.Entry, List)}, com
	 * dados postos na cópia do monstro (a idade de um dragão).
	 *
	 * @param player o JNPC (ou o jogador)
	 * @param level  a dimensão
	 * @param weapon o arco ou a besta
	 * @param entry  o monstro
	 * @param boost  bônus do Apotheosis
	 * @param nbt    dados para a cópia; {@code null} = nenhum
	 * @return o plano da luta, ou {@code null}
	 */
	private static @Nullable Foe rangedFoe(ServerPlayer player, ServerLevel level, ItemStack weapon, DangerProfile.Entry entry,
			List<ApothMobs.Modifier> boost, @Nullable CompoundTag nbt) {
		Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(entry.mob());
		if (type.isEmpty() || (entry.day() <= 0.0F && entry.night() <= 0.0F)) {
			return null;
		}
		LivingEntity mob = createMob(level, type.get(), player, nbt);
		if (mob == null) {
			return null;
		}
		if (!boost.isEmpty()) {
			ApothMobs.boost(mob, boost); // elite ou invasor: mais vida, dano, armadura...
		}
		boolean crossbow = weapon.getItem() instanceof CrossbowItem;
		Arrow arrow = new Arrow(EntityType.ARROW, level); // só para a fonte de dano; nunca entra no mundo
		DamageSource arrowHit = level.damageSources().arrow(arrow, player);
		float base = EnchantmentHelper.modifyDamage(level, weapon, mob, arrowHit, (float) ARROW_BASE_DAMAGE);
		int hit = Mth.ceil((crossbow ? CROSSBOW_ARROW_POWER : BOW_ARROW_POWER) * base);
		// Crítico garantido (arco todo puxado; besta na mão de jogador): o jogo soma random.nextInt(hit / 2 + 2),
		// um número de 0 a hit / 2 + 1. A média dele é (hit / 2 + 1) / 2 (divisão inteira em hit / 2, como no jogo).
		float raw = hit + (hit / 2 + 1) / 2.0F;
		float perHit = CombatRules.getDamageAfterAbsorb(mob, raw, arrowHit, mob.getArmorValue(),
				(float) mob.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		if (perHit <= 0.0F) {
			return null;
		}
		// Um tiro por puxada completa (20 ticks) ou por carga da besta (Carga Rápida diminui), mais 1 tick
		// para soltar, mais a espera depois de cada flecha (combat.ranged_shot_cooldown_seconds), a
		// mesma do JNPC ao vivo.
		int interval = 1 + (crossbow ? CrossbowItem.getChargeDuration(weapon, player) : BowItem.MAX_DRAW_DURATION)
				+ JnpcCombat.shotCooldownTicks();
		if (crossbow) {
			// Crescendo (Apothic Enchanting): cada carga dá tiros extras, que saem logo em seguida, sem
			// carregar de novo. A carga se divide entre os tiros (arredondado para cima, mínimo 1 tick).
			int extra = FarEvents.crescendoShots(level, weapon);
			if (extra > 0) {
				interval = Math.max(1, Mth.ceil(interval / (float) (1 + extra)));
			}
		}
		// Atirar não cansa (só o golpe corpo a corpo gasta 0,1).
		return fight(player, level, mob, entry, perHit, interval, RANGED_APPROACH_TICKS, 0.0F);
	}

	/**
	 * A parte comum das duas contas de luta: quantos golpes, quanto tempo, quanto o monstro bate.
	 *
	 * @param player         o JNPC (ou o jogador)
	 * @param level          a dimensão
	 * @param mob            a cópia do monstro
	 * @param entry          o monstro no perfil de perigo
	 * @param perHit         dano de cada golpe ou tiro do JNPC, já com a armadura do monstro
	 * @param attackInterval ticks entre dois golpes ou tiros
	 * @param freeTicks      ticks do começo em que o monstro ainda não bate (luta de longe)
	 * @param exhaustionHit  cansaço de cada golpe ou tiro do JNPC
	 * @return o plano da luta
	 */
	private static Foe fight(ServerPlayer player, ServerLevel level, LivingEntity mob, DangerProfile.Entry entry, float perHit,
			int attackInterval, int freeTicks, float exhaustionHit) {
		int attacks = Mth.ceil(mob.getMaxHealth() / perHit);
		int fightTicks = attacks * attackInterval;

		// --- Golpes do monstro: um a cada segundo depois dos ticks livres (perto, o primeiro chega junto
		// com o JNPC; de longe, só depois de o monstro se aproximar).
		int mobHits = fightTicks > freeTicks ? 1 + (fightTicks - freeTicks - 1) / MOB_ATTACK_INTERVAL_TICKS : 0;
		float mobDamage = mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) ? (float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE) : 0.0F;
		DamageSource mobHit = level.damageSources().mobAttack(mob);
		// Dificuldade: a mesma função que Player.hurtServer usa (Fácil diminui, Difícil aumenta).
		float scaled = mobHit.type().scaling().getScalingFunction().scaleDamage(mobHit, player, mobDamage, level.getDifficulty());
		float afterArmor = CombatRules.getDamageAfterAbsorb(player, scaled, mobHit, player.getArmorValue(),
				(float) player.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		float afterProtection = CombatRules.getDamageAfterMagicAbsorb(afterArmor, EnchantmentHelper.getDamageProtection(level, player, mobHit));
		float damage = Math.max(0.0F, afterProtection) * mobHits;
		int armorWear = scaled > 0.0F ? mobHits * (int) Math.max(1.0F, scaled / 4.0F) : 0;
		float exhaustion = attacks * exhaustionHit + (scaled > 0.0F ? mobHits * mobHit.getFoodExhaustion() : 0.0F);
		int xp = mob.getExperienceReward(level, player);
		return new Foe(entry.mob(), entry.day(), entry.night(), damage, exhaustion, attacks, armorWear, xp);
	}

	/**
	 * Cria uma cópia de um monstro só para ler os atributos e sortear os drops. Ela NUNCA é adicionada
	 * ao mundo (o mesmo que o NaturalSpawner faz antes de decidir se cria o monstro). Erros de mods são
	 * registrados no log e o monstro é pulado.
	 *
	 * @param level  a dimensão
	 * @param type   o tipo
	 * @param player o JNPC (a cópia é posta no lugar dele, para loot tables que olham o lugar)
	 * @return a cópia, ou {@code null} se não é um ser vivo ou deu erro
	 */
	private static @Nullable LivingEntity createMob(ServerLevel level, EntityType<?> type, ServerPlayer player) {
		return createMob(level, type, player, null);
	}

	/**
	 * Igual a {@link #createMob(ServerLevel, EntityType, ServerPlayer)}, pondo dados na cópia (como o
	 * /data merge): a cópia é gravada, os dados novos são somados por cima e ela é lida de volta. Assim
	 * o próprio mod do monstro recalcula o que depende deles (ex.: a vida e o dano de um dragão do Ice
	 * and Fire crescem com a idade "AgeTicks"). A vida fica cheia no fim.
	 *
	 * <p>NBT (lembrete): o formato de dados salvos do jogo, em "etiquetas" com nome e valor; o texto
	 * {@code {AgeTicks:1320000}} é o mesmo formato do /summon.
	 *
	 * @param level  a dimensão
	 * @param type   o tipo
	 * @param player o JNPC (a cópia é posta no lugar dele)
	 * @param nbt    os dados; {@code null} ou vazio = nenhum
	 * @return a cópia, ou {@code null} se não é um ser vivo ou deu erro
	 */
	private static @Nullable LivingEntity createMob(ServerLevel level, EntityType<?> type, ServerPlayer player, @Nullable CompoundTag nbt) {
		try {
			Entity entity = type.create(level, EntitySpawnReason.NATURAL);
			if (entity instanceof LivingEntity living) {
				if (nbt != null && !nbt.isEmpty()) {
					TagValueOutput saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
					living.saveWithoutId(saved);
					CompoundTag merged = saved.buildResult().merge(nbt);
					living.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), merged));
					living.setHealth(living.getMaxHealth());
				}
				living.setPos(player.position());
				return living;
			}
		} catch (RuntimeException e) {
			IStillHere.LOGGER.warn("Could not create {} to measure a far fight: {}", BuiltInRegistries.ENTITY_TYPE.getKey(type), e.toString());
		}
		return null;
	}

	// ------------------------------------------------------------------------------------------
	// Aplicação
	// ------------------------------------------------------------------------------------------

	/**
	 * Aplica no jogador o que as lutas deixaram: desgaste da arma (nunca abaixo do limite
	 * gather.min_tool_durability, porque ao vivo o JNPC para de usar a arma nesse ponto) e da
	 * armadura (pode quebrar, como ao vivo), e drops e XP na bolsa de expedição.
	 *
	 * <p>Os drops são sorteados aqui, um sorteio da loot table real por monstro derrotado (vezes o
	 * multiplicador das terras desconhecidas).
	 *
	 * <p>BOLSA CHEIA (Fase 5, etapa 2): quando os drops de um monstro não cabem, o JNPC "vai" ao Baú de
	 * Expedição (FarDeposit, a mesma ida do minerar e da caça longe) e a sobra entra na bolsa depois do
	 * depósito. Se não der para guardar (sem baú, baú em outra dimensão, recusado ou cheio), a sobra se
	 * perde, como itens que ficariam no chão longe, e não se tenta mais o baú nesta conta. A bolsa
	 * cheia segue para quem a recebe: o JNPC que volta ao mundo cuida dela ao vivo (leva ao baú ou entra
	 * no "modo bolsa cheia" da patrulha); o jogador que entra recebe a bolsa no inventário.
	 *
	 * <p>ARMADILHA: os drops são sorteados só aqui, no fim da conta; o relógio longe (FarClock) não sabe
	 * em que momento a bolsa encheu. Por isso o modo bolsa cheia não começa no meio da sessão longe,
	 * e sim quando o JNPC volta ao mundo.
	 *
	 * @param player  quem recebe (o JNPC que reaparece ou o jogador no login)
	 * @param summary o resumo das lutas
	 * @param record  a ficha da sessão longe (para o depósito: mudas reservadas)
	 * @return os ticks gastos nas idas ao baú (quem chama os tira do tempo de trabalho longe)
	 */
	public static long apply(ServerPlayer player, Summary summary, JnpcRecord record) {
		if (summary.fights() == 0) {
			return 0L;
		}
		ServerLevel level = player.level();
		// Arma: só até o limite de durabilidade da config.
		if (summary.weaponSlot() != CombatEquipment.NOT_FOUND && summary.attacks() > 0) {
			ItemStack weapon = player.getInventory().getItem(summary.weaponSlot());
			if (weapon.isDamageableItem() && BlockBreaker.hasDurabilityLeft(weapon)) {
				int allowed = weapon.getMaxDamage() - weapon.getDamageValue() - IStillHereConfig.GATHER_MIN_TOOL_DURABILITY.get();
				// Com o desgaste a mais do JNPC (balance.extra_wear, arredondado para baixo), sem passar do limite.
				ExtraWear.hurtFar(weapon, summary.attacks(), allowed, level, player);
			}
		}
		// Arma de longe (etapa 8): 1 de desgaste por tiro (até o limite da config) e as flechas gastas.
		if (summary.rangedSlot() != CombatEquipment.NOT_FOUND && summary.shots() > 0) {
			ItemStack bow = player.getInventory().getItem(summary.rangedSlot());
			if (bow.isDamageableItem() && BlockBreaker.hasDurabilityLeft(bow)) {
				int allowed = bow.getMaxDamage() - bow.getDamageValue() - IStillHereConfig.GATHER_MIN_TOOL_DURABILITY.get();
				ExtraWear.hurtFar(bow, summary.shots(), allowed, level, player);
			}
			spendArrows(player, level, bow, summary.shots());
		}
		// Armadura: cada peça vestida perde o desgaste somado, mais o extra do JNPC.
		if (summary.armorWear() > 0) {
			for (EquipmentSlot slot : ARMOR_SLOTS) {
				ItemStack armor = player.getItemBySlot(slot);
				if (armor.isDamageableItem()) {
					ExtraWear.hurtFarArmor(armor, summary.armorWear(), player, slot);
				}
			}
		}
		// Drops: a loot table real de cada monstro derrotado.
		int rolls = summary.unknown() ? IStillHereConfig.RISK_UNKNOWN_REWARD_MULTIPLIER.get() : 1;
		int lost = 0;
		int deposits = 0;
		long tripTicks = 0L;
		boolean chestUsable = true; // vira false na primeira ida ao baú que falha
		List<ItemStack> overflow = new ArrayList<>();
		// Fase 5, A4: as loot tables extras dos invasores do Apotheosis (boss_drops) entram depois dos
		// drops comuns, na mesma fila (com a mesma ida ao baú quando a bolsa enche).
		List<Runnable> rollsInOrder = new ArrayList<>();
		for (Map.Entry<Identifier, Integer> kill : summary.kills().entrySet()) {
			for (int i = 0; i < kill.getValue(); i++) {
				rollsInOrder.add(() -> rollLoot(player, kill.getKey(), rolls, overflow));
			}
		}
		for (Map.Entry<BonusLoot, Integer> bonus : summary.bonusLoot().entrySet()) {
			for (int i = 0; i < bonus.getValue(); i++) {
				rollsInOrder.add(() -> rollBonusLoot(player, bonus.getKey(), rolls, overflow));
			}
		}
		// Fase 5: os despojos dos dragões derrotados (regras de DragonRules: loot tables e itens).
		for (Map.Entry<Identifier, Integer> dragon : summary.dragons().entrySet()) {
			DragonRules.Rule rule = DragonRules.forStructure(dragon.getKey());
			if (rule == null) {
				continue; // a regra sumiu num /reload: sem despojos
			}
			for (int i = 0; i < dragon.getValue(); i++) {
				rollsInOrder.add(() -> rollDragonLoot(player, rule, overflow));
			}
		}
		// Um sorteio por vez: a ida ao baú acontece logo depois do monstro que encheu a bolsa.
		for (Runnable roll : rollsInOrder) {
			roll.run();
			if (overflow.isEmpty()) {
				continue;
			}
			if (chestUsable) {
				long trip = FarDeposit.depositAndInsert(player, record, overflow); // a sobra entra na bolsa
				if (trip == FarDeposit.NOT_DEPOSITED) {
					chestUsable = false;
				} else {
					tripTicks += trip;
					deposits++;
				}
			}
			for (ItemStack drop : overflow) {
				lost += drop.getCount(); // o que sobrou (sem baú, ou o baú encheu) se perde
			}
			overflow.clear();
		}
		ExpeditionBag.addXp(player, summary.xp());
		if (deposits > 0) {
			IStillHere.LOGGER.info("Far fights of {}: {} trip(s) to the expedition chest for the drops", player.getPlainTextName(), deposits);
		}
		if (lost > 0) {
			IStillHere.LOGGER.info("Far fights of {}: {} dropped item(s) did not fit in the bag and were lost", player.getPlainTextName(), lost);
		}
		return tripTicks;
	}

	/**
	 * Quantas flechas a arma de longe pode atirar (etapa 8): todas as do inventário que ela aceita, ou
	 * {@link #INFINITE_ARROWS} se a munição que ela usaria agora não se gasta (Infinidade).
	 *
	 * @param player o jogador
	 * @param weapon o arco ou a besta
	 * @return o número de flechas
	 */
	private static long arrowsFor(ServerPlayer player, ItemStack weapon) {
		if (!(weapon.getItem() instanceof ProjectileWeaponItem projectileWeapon)) {
			return 0L;
		}
		ItemStack ammo = player.getProjectile(weapon);
		// processAmmoUse: quantas unidades um tiro gasta, com os encantamentos (Infinidade = 0).
		if (!ammo.isEmpty() && EnchantmentHelper.processAmmoUse(player.level(), weapon, ammo, 1) == 0) {
			return INFINITE_ARROWS;
		}
		long total = 0L;
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (projectileWeapon.getAllSupportedProjectiles(weapon).test(stack)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	/**
	 * Tira do inventário as flechas dos tiros longe (etapa 8), uma por tiro, pela mesma escolha do jogo
	 * (Player.getProjectile: a da mão primeiro, depois a primeira do inventário). Infinidade: nada sai.
	 *
	 * @param player o jogador
	 * @param level  a dimensão
	 * @param weapon o arco ou a besta
	 * @param shots  tiros dados
	 */
	private static void spendArrows(ServerPlayer player, ServerLevel level, ItemStack weapon, int shots) {
		for (int i = 0; i < shots; i++) {
			ItemStack ammo = player.getProjectile(weapon);
			if (ammo.isEmpty()) {
				return;
			}
			int use = EnchantmentHelper.processAmmoUse(level, weapon, ammo, 1);
			if (use <= 0) {
				return; // Infinidade: as flechas não se gastam
			}
			ammo.shrink(use);
		}
	}

	/**
	 * Sorteia a loot table real de um ser vivo derrotado pelo jogador, {@code rolls} vezes, e põe os
	 * itens na bolsa de expedição. Usado pelas lutas esperadas (monstros) e pela caça longe (etapa 6b,
	 * animais; ver FarWork). O que não couber na bolsa se perde (como itens no chão longe).
	 *
	 * @param player quem derrotou (o JNPC ou o jogador)
	 * @param id     o ID do tipo de entidade
	 * @param rolls  quantas vezes sortear
	 * @return {itens que entraram na bolsa, itens que não couberam}; {0, 0} se o tipo não existe mais
	 */
	public static int[] rollLoot(ServerPlayer player, Identifier id, int rolls) {
		return rollLoot(player, id, rolls, null);
	}

	/**
	 * Igual a {@link #rollLoot(ServerPlayer, Identifier, int)}, mas guarda numa lista o que não coube
	 * na bolsa em vez de perder. Usado pela caça longe (FarWork, ajuste 7c.6 da Fase 5): com a bolsa
	 * cheia, o JNPC "vai" ao Baú de Expedição e a sobra do animal entra na bolsa depois do depósito.
	 *
	 * @param player   quem derrotou (o JNPC ou o jogador)
	 * @param id       o ID do tipo de entidade
	 * @param rolls    quantas vezes sortear
	 * @param overflow onde pôr as pilhas que não couberam; {@code null} = perder (como antes)
	 * @return {itens que entraram na bolsa, itens que não couberam}; {0, 0} se o tipo não existe mais
	 */
	public static int[] rollLoot(ServerPlayer player, Identifier id, int rolls, @Nullable List<ItemStack> overflow) {
		int[] result = {0, 0};
		Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
		if (type.isEmpty() || rolls <= 0) {
			return result;
		}
		Optional<ResourceKey<LootTable>> key = type.get().getDefaultLootTable();
		if (key.isEmpty()) {
			return result;
		}
		return rollTable(player, type.get(), key.get(), rolls, overflow);
	}

	/**
	 * Sorteia uma loot table extra de um monstro derrotado (invasor do Apotheosis: "bonus_loot", como a
	 * apotheosis:entity/boss_drops), com os mesmos parâmetros dos drops comuns.
	 *
	 * @param player   quem derrotou
	 * @param bonus    o monstro e a loot table
	 * @param rolls    quantas vezes sortear
	 * @param overflow onde pôr o que não coube
	 * @return {itens que entraram na bolsa, itens que não couberam}
	 */
	private static int[] rollBonusLoot(ServerPlayer player, BonusLoot bonus, int rolls, List<ItemStack> overflow) {
		Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(bonus.mob());
		if (type.isEmpty() || rolls <= 0) {
			return new int[] {0, 0};
		}
		return rollTable(player, type.get(), ResourceKey.create(Registries.LOOT_TABLE, bonus.table()), rolls, overflow);
	}

	/**
	 * Os despojos de um dragão derrotado longe (Fase 5): as loot tables da regra (com a idade do dragão
	 * na cópia, para as quantidades certas) e os itens extras (ex.: o coração), na bolsa.
	 *
	 * @param player   quem derrotou
	 * @param rule     a regra do dragão
	 * @param overflow onde pôr o que não coube
	 */
	private static void rollDragonLoot(ServerPlayer player, DragonRules.Rule rule, List<ItemStack> overflow) {
		Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(rule.entity());
		if (type.isEmpty()) {
			return;
		}
		for (DragonRules.LootRolls loot : rule.loot()) {
			rollTable(player, type.get(), ResourceKey.create(Registries.LOOT_TABLE, loot.table()), loot.rolls(), overflow, rule.nbt());
		}
		for (Identifier id : rule.items()) {
			BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> {
				ItemStack stack = new ItemStack(item);
				ExpeditionBag.insert(player, stack); // deixa na pilha só o que não coube
				if (!stack.isEmpty()) {
					overflow.add(stack);
				}
			});
		}
	}

	/**
	 * O sorteio de uma loot table de um monstro derrotado pelo jogador (a parte comum de
	 * {@link #rollLoot(ServerPlayer, Identifier, int, List)} e {@link #rollBonusLoot}).
	 *
	 * @param player   quem derrotou
	 * @param type     o tipo do monstro (a cópia vira o "THIS_ENTITY" da loot table)
	 * @param key      a loot table (uma que não existe sorteia nada)
	 * @param rolls    quantas vezes sortear
	 * @param overflow onde pôr o que não coube; {@code null} = perder
	 * @return {itens que entraram na bolsa, itens que não couberam}
	 */
	private static int[] rollTable(ServerPlayer player, EntityType<?> type, ResourceKey<LootTable> key, int rolls,
			@Nullable List<ItemStack> overflow) {
		return rollTable(player, type, key, rolls, overflow, null);
	}

	/**
	 * Igual a {@link #rollTable(ServerPlayer, EntityType, ResourceKey, int, List)}, com dados na cópia do
	 * monstro (a idade do dragão: a loot table do Ice and Fire aumenta as escamas com a idade).
	 *
	 * @param player   quem derrotou
	 * @param type     o tipo do monstro
	 * @param key      a loot table
	 * @param rolls    quantas vezes sortear
	 * @param overflow onde pôr o que não coube; {@code null} = perder
	 * @param nbt      dados para a cópia; {@code null} = nenhum
	 * @return {itens que entraram na bolsa, itens que não couberam}
	 */
	private static int[] rollTable(ServerPlayer player, EntityType<?> type, ResourceKey<LootTable> key, int rolls,
			@Nullable List<ItemStack> overflow, @Nullable CompoundTag nbt) {
		int[] result = {0, 0};
		ServerLevel level = player.level();
		LivingEntity mob = createMob(level, type, player, nbt);
		if (mob == null) {
			return result;
		}
		LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
		DamageSource source = level.damageSources().playerAttack(player);
		// A arma de perto vai para a mão principal durante o sorteio (FarEvents.withMainHand): a Pilhagem
		// da loot table e os mods que agem no LivingDropsEvent (Catador do Apothic Enchanting, gemas do
		// Apotheosis) leem a arma da mão. Simplificação: a arma de perto mesmo quando a luta foi com o arco.
		int weaponSlot = CombatEquipment.bestMeleeSlot(player);
		ItemStack weapon = weaponSlot == CombatEquipment.NOT_FOUND ? ItemStack.EMPTY : player.getInventory().getItem(weaponSlot);
		return FarEvents.withMainHand(player, weapon, () -> rollTableInHand(player, level, mob, table, source, rolls, overflow));
	}

	/**
	 * Os sorteios de {@link #rollTable}, já com a arma na mão principal. Cada sorteio passa pelo
	 * LivingDropsEvent (FarEvents.livingDrops), como a morte de verdade, e o que sobra vai para a bolsa.
	 *
	 * @param player   quem derrotou
	 * @param level    a dimensão
	 * @param mob      a cópia do monstro (nunca entra no mundo)
	 * @param table    a loot table
	 * @param source   a causa da morte (ataque do jogador)
	 * @param rolls    quantas vezes sortear
	 * @param overflow onde pôr o que não coube; {@code null} = perder
	 * @return {itens que entraram na bolsa, itens que não couberam}
	 */
	private static int[] rollTableInHand(ServerPlayer player, ServerLevel level, LivingEntity mob, LootTable table, DamageSource source,
			int rolls, @Nullable List<ItemStack> overflow) {
		int[] result = {0, 0};
		for (int i = 0; i < rolls; i++) {
			// Os mesmos parâmetros de LivingEntity.dropFromLootTable, com o jogador como quem derrotou
			// (LAST_DAMAGE_PLAYER: drops "só se morto por jogador" valem, e a Pilhagem da arma conta).
			LootParams params = new LootParams.Builder(level)
					.withParameter(LootContextParams.THIS_ENTITY, mob)
					.withParameter(LootContextParams.ORIGIN, player.position())
					.withParameter(LootContextParams.DAMAGE_SOURCE, source)
					.withParameter(LootContextParams.ATTACKING_ENTITY, player)
					.withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, player)
					.withParameter(LootContextParams.LAST_DAMAGE_PLAYER, player)
					.withLuck(player.getLuck())
					.create(LootContextParamSets.ENTITY);
			for (ItemStack drop : FarEvents.livingDrops(player, mob, source, table.getRandomItems(params))) {
				int count = drop.getCount();
				ExpeditionBag.insert(player, drop); // insert deixa na pilha só o que não coube
				result[0] += count - drop.getCount();
				result[1] += drop.getCount();
				if (overflow != null && !drop.isEmpty()) {
					overflow.add(drop); // a sobra espera o depósito (quem chamou decide)
				}
			}
		}
		return result;
	}

	/**
	 * Os números de uma caça longe (etapa 6b): a mesma conta de uma luta ({@link #foe}), com a melhor
	 * arma de perto do inventário, contra um animal. Animais sem ataque não causam dano.
	 *
	 * @param player o JNPC (ou o jogador)
	 * @param animal o ID do tipo do animal
	 * @return golpes, cansaço e XP da caça, ou {@code null} se o animal não existe mais ou não pode ser
	 *         derrotado com essa arma
	 */
	public static @Nullable Foe huntFoe(ServerPlayer player, Identifier animal) {
		return meleeFoe(player, animal);
	}

	/**
	 * A chance (0 a 1) de o JNPC vencer agora uma luta corpo a corpo contra um mob do tipo dado
	 * (Fase 5, pedido do usuário em 2026-12-08; usado para não provocar o homem do Fim).
	 *
	 * <p>A CONTA: a mesma das lutas longe. O dano tomado numa luta é a média do plano ({@code D}) vezes
	 * {@code 1 + u x variação}, com {@code u} sorteado por igual entre -1 e 1
	 * ({@code risk.damage_variation}). O JNPC vence se esse dano ficar abaixo da vida atual {@code H}.
	 * Então a chance é a parte do intervalo de {@code u} em que {@code D x (1 + u x v) < H}:
	 * {@code ((H / D - 1) / v + 1) / 2}, presa entre 0 e 1. Sem dano ({@code D = 0}) a chance é 1; um mob
	 * que a arma não fere dá 0. Bônus de elite do Apotheosis no mob vivo não entram (é a conta do tipo).
	 *
	 * @param player o JNPC
	 * @param type   o ID do tipo do mob
	 * @return a chance de vencer, de 0 a 1
	 */
	public static double winChance(ServerPlayer player, Identifier type) {
		Foe foe = meleeFoe(player, type);
		if (foe == null) {
			return 0.0;
		}
		return chanceFromDamage(player.getHealth(), foe.damage());
	}

	/**
	 * A chance (0 a 1) de vencer uma luta em que se espera tomar {@code damage} de dano tendo
	 * {@code health} de vida, com a variação {@code risk.damage_variation} (a conta está em
	 * {@link #winChance}).
	 *
	 * @param health a vida atual
	 * @param damage o dano esperado na luta
	 * @return a chance, de 0 a 1
	 */
	private static double chanceFromDamage(float health, float damage) {
		if (damage <= 0.0F) {
			return 1.0;
		}
		double ratio = health / damage;
		double variation = IStillHereConfig.RISK_DAMAGE_VARIATION.get();
		if (variation <= 0.0) {
			return ratio > 1.0 ? 1.0 : 0.0;
		}
		return Mth.clamp(((ratio - 1.0) / variation + 1.0) / 2.0, 0.0, 1.0);
	}

	/**
	 * A chance (0 a 1) de o JNPC vencer agora uma luta corpo a corpo contra um JOGADOR que o atacou
	 * (pedido do usuário em 2026-12-08: fugir ou lutar "com base nas chances de DPS"). Usada por
	 * {@code PlayerThreat}.
	 *
	 * <p>A CONTA, com os dois de verdade (não uma cópia, como nos mobs):
	 * <ol>
	 *   <li>golpes do JNPC: a melhor arma de perto, com os encantamentos de dano contra o jogador e a
	 *       armadura e a proteção do jogador; quantos golpes para tirar a vida ATUAL do jogador, um a cada
	 *       carga da arma + a espera a mais do JNPC (combat.melee_extra_delay_seconds);</li>
	 *   <li>golpes do jogador: a arma que ele tem na mão agora (atributos dele), contra a armadura e a
	 *       proteção do JNPC, um a cada carga da arma (um jogador real não espera a mais), durante o tempo
	 *       que o JNPC leva para vencê-lo;</li>
	 *   <li>a mesma chance das lutas longe ({@link #chanceFromDamage}).</li>
	 * </ol>
	 * Simplificações: supõe luta corpo a corpo (um jogador de arco não entra na conta) e golpes sempre
	 * acertando. Jogador que o JNPC não fere (criativo, invulnerável, armadura que absorve tudo) dá 0.
	 *
	 * @param jnpc     o JNPC
	 * @param attacker o jogador que o atacou
	 * @return a chance de vencer, de 0 a 1
	 */
	public static double winChanceAgainstPlayer(ServerPlayer jnpc, net.minecraft.world.entity.player.Player attacker) {
		if (attacker.getAbilities().invulnerable || attacker.isInvulnerable() || attacker.isSpectator()) {
			return 0.0;
		}
		ServerLevel level = jnpc.level();
		// --- Golpes do JNPC no jogador.
		int weaponSlot = CombatEquipment.bestMeleeSlot(jnpc);
		ItemStack weapon = weaponSlot == CombatEquipment.NOT_FOUND ? ItemStack.EMPTY : jnpc.getInventory().getItem(weaponSlot);
		float baseDamage = (float) withWeapon(jnpc, weapon, Attributes.ATTACK_DAMAGE);
		double speed = withWeapon(jnpc, weapon, Attributes.ATTACK_SPEED);
		DamageSource jnpcHit = level.damageSources().playerAttack(jnpc);
		float withEnchants = weapon.isEmpty() ? baseDamage : EnchantmentHelper.modifyDamage(level, weapon, attacker, jnpcHit, baseDamage);
		float afterArmor = CombatRules.getDamageAfterAbsorb(attacker, withEnchants, jnpcHit, attacker.getArmorValue(),
				(float) attacker.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		float perHit = CombatRules.getDamageAfterMagicAbsorb(afterArmor, EnchantmentHelper.getDamageProtection(level, attacker, jnpcHit));
		if (perHit <= 0.0F) {
			return 0.0;
		}
		int attacks = Mth.ceil(attacker.getHealth() / perHit);
		int jnpcInterval = Math.max(1, Mth.ceil(20.0 / Math.max(0.1, speed))) + JnpcCombat.extraDelayTicks();
		int fightTicks = attacks * jnpcInterval;
		// --- Golpes do jogador no JNPC (atributos dele com a arma que está na mão).
		DamageSource playerHit = level.damageSources().playerAttack(attacker);
		float attackerBase = (float) attacker.getAttributeValue(Attributes.ATTACK_DAMAGE);
		ItemStack attackerWeapon = attacker.getMainHandItem();
		float attackerWithEnchants = attackerWeapon.isEmpty() ? attackerBase
				: EnchantmentHelper.modifyDamage(level, attackerWeapon, jnpc, playerHit, attackerBase);
		float attackerAfterArmor = CombatRules.getDamageAfterAbsorb(jnpc, attackerWithEnchants, playerHit, jnpc.getArmorValue(),
				(float) jnpc.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		float attackerPerHit = CombatRules.getDamageAfterMagicAbsorb(attackerAfterArmor, EnchantmentHelper.getDamageProtection(level, jnpc, playerHit));
		int attackerInterval = Math.max(1, Mth.ceil(20.0 / Math.max(0.1, attacker.getAttributeValue(Attributes.ATTACK_SPEED))));
		int attackerHits = 1 + (fightTicks - 1) / attackerInterval; // o primeiro golpe dele chega junto
		return chanceFromDamage(jnpc.getHealth(), Math.max(0.0F, attackerPerHit) * attackerHits);
	}

	/**
	 * A luta corpo a corpo contra um tipo de mob, com a melhor arma de perto do inventário.
	 *
	 * @param player o JNPC (ou o jogador)
	 * @param type   o ID do tipo
	 * @return os números da luta, ou {@code null} se o tipo não existe ou a arma não o fere
	 */
	private static @Nullable Foe meleeFoe(ServerPlayer player, Identifier type) {
		int weaponSlot = CombatEquipment.bestMeleeSlot(player);
		ItemStack weapon = weaponSlot == CombatEquipment.NOT_FOUND ? ItemStack.EMPTY : player.getInventory().getItem(weaponSlot);
		return foe(player, player.level(), weapon, new DangerProfile.Entry(type, 1.0F, 1.0F, 1.0F), List.of());
	}
}
