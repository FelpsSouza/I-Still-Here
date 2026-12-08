/*
 * CombatEvents.java: o dano que o JNPC leva (eventos do NeoForge).
 *
 * Regra: o JNPC leva dano normal, inclusive de queda. Um golpe que o mataria é anulado e vira a MORTE
 * do JNPC (Fase 4, etapa 5): a punição é aplicada pelo mod (JnpcDeath) e ele sai do servidor, sem
 * morrer "pelo jogo" (que soltaria o inventário ou criaria uma lápide).
 *
 * O CAMINHO DO DANO NO NEOFORGE (LivingEntity.actuallyHurt, 26.1.2):
 *  1. o jogo calcula as reduções de armadura e encantamentos;
 *  2. dispara LivingDamageEvent.Pre com o dano final (antes dos corações dourados de absorção);
 *  3. tira o dano da absorção e depois da vida;
 *  4. de volta em hurtServer, se a vida chegou a 0, o JNPC morreria; depois dispara
 *     LivingDamageEvent.Post.
 * Por isso o "golpe que mataria" é pego no passo 2: ali ainda dá para zerar o dano. Um totem da
 * imortalidade no inventário nunca é gasto, porque o golpe nem chega a "matar".
 *
 * Também aqui: a rede de segurança contra raid (onEffectApplicable) e o olhar para os pés do homem
 * do Fim (onEnderManAnger).
 *
 * CONEXÕES: registrado em IStillHere; avisa o JnpcBrain (onLethalHit e onHurtBy).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.jnpc.FarCombat;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.EnderManAngerEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;

/**
 * Ouvintes de eventos de dano. Só métodos estáticos.
 */
public final class CombatEvents {

	/**
	 * Por quanto tempo (ticks) a chance de vencer um homem do Fim fica guardada antes de ser refeita.
	 * O evento de raiva roda a cada tick em que o JNPC "encara" o mob, e a conta cria uma cópia do mob;
	 * 100 ticks (5 s) poupam o servidor e ainda acompanham a vida do JNPC mudando na luta.
	 */
	private static final int WIN_CHANCE_CACHE_TICKS = 100;

	/**
	 * A última chance de vencer calculada para cada JNPC (pelo UUID): o tick do jogo em que foi feita e
	 * o valor. Só um tipo de mob passa por aqui (homem do Fim), então um valor por JNPC basta.
	 */
	private static final Map<UUID, double[]> WIN_CHANCE_CACHE = new HashMap<>();

	/** Classe só de métodos estáticos: ninguém cria um objeto dela. */
	private CombatEvents() {
	}

	/**
	 * Antes de o dano ser aplicado: se ele mataria o JNPC, vira zero e o JNPC morre (etapa 5).
	 *
	 * <p>"Mataria" = dano maior ou igual a vida + absorção. Vale para qualquer fonte: mob, queda, lava,
	 * vazio abaixo do mundo e até /kill (para tirar um JNPC do mundo, use /istillhere clear).
	 *
	 * @param event evento do NeoForge, com a entidade e o dano
	 */
	public static void onLivingDamagePre(LivingDamageEvent.Pre event) {
		if (!(event.getEntity() instanceof JnpcPlayer jnpc)) {
			return;
		}
		if (event.getNewDamage() < jnpc.getHealth() + jnpc.getAbsorptionAmount()) {
			return; // não mata: dano normal
		}
		event.setNewDamage(0.0F);
		// Quem matou: o nome da entidade culpada (mob, jogador), ou o tipo do dano (queda, lava...).
		String killer = event.getSource().getEntity() != null
				? event.getSource().getEntity().getName().getString()
				: event.getSource().type().msgId();
		JnpcBrain brain = jnpc.brain();
		if (brain != null) {
			brain.onLethalHit(killer);
		} else {
			JnpcManager.requestDeath(jnpc, killer); // ainda sem cérebro (não deveria acontecer)
		}
	}

	/**
	 * Depois do dano: avisa o combate de quem machucou o JNPC (autodefesa) e anota os golpes, dados e
	 * levados, no log do radar.
	 *
	 * <p>{@code getEntity()} da fonte de dano é o "culpado": quem bateu, ou quem atirou a flecha
	 * (a flecha em si é a {@code getDirectEntity()}).
	 *
	 * @param event evento do NeoForge, com a entidade e a fonte do dano
	 */
	public static void onLivingDamagePost(LivingDamageEvent.Post event) {
		// Log do radar (ActivityLog): golpe dado por um JNPC. Golpes seguidos no mesmo tipo de mob viram
		// uma linha só, com a contagem.
		if (event.getSource().getEntity() instanceof JnpcPlayer hitter && event.getEntity() != hitter) {
			dev.istillhere.jnpc.ActivityLog.add(hitter.getUUID(), "hit:" + event.getEntity().getType().builtInRegistryHolder().getRegisteredName(),
					"atacou " + logName(event.getEntity()));
		}
		if (!(event.getEntity() instanceof JnpcPlayer jnpc) || jnpc.brain() == null) {
			return;
		}
		// Log do radar: golpe levado (de um mob, ou do ambiente: queda, lava, fome...).
		String from = event.getSource().getEntity() != null ? logName(event.getSource().getEntity())
				: event.getSource().type().msgId();
		dev.istillhere.jnpc.ActivityLog.add(jnpc.getUUID(), "hurt:" + from, "levou dano de " + from);
		if (event.getSource().getEntity() instanceof LivingEntity attacker && attacker != jnpc) {
			jnpc.brain().onHurtBy(attacker);
		}
	}

	/**
	 * Antes de um efeito ser aplicado: recusa o Presságio de Raid no JNPC.
	 *
	 * <p>Rede de segurança do Mau Presságio. O JNPC evita vilas enquanto tem o efeito
	 * (RaiderAvoidance), mas se mesmo assim ficar dentro de uma (ex.: empurrado), o jogo tentaria
	 * trocar o Mau Presságio pelo Presságio de Raid, que começa a raid. Recusado aqui, a raid não
	 * acontece. Efeito colateral: nesse caso raro o jogo também tira o Mau Presságio.
	 *
	 * @param event evento do NeoForge, com a entidade e o efeito
	 */
	public static void onEffectApplicable(MobEffectEvent.Applicable event) {
		if (event.getEntity() instanceof JnpcPlayer jnpc && event.getEffectInstance().is(MobEffects.RAID_OMEN)) {
			event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
			IStillHere.LOGGER.info("Blocked Raid Omen on the JNPC of {}: no raids while the owner is offline", jnpc.getPlainTextName());
		}
	}

	/**
	 * Antes de um homem do Fim ficar bravo por ser encarado: se quem encara é um JNPC com pouca chance de
	 * vencê-lo, a raiva é cancelada e o JNPC olha para os pés do mob (Fase 5, pedido do usuário em
	 * 2026-12-08).
	 *
	 * <p>COMO O JOGO FAZ: o homem do Fim fica bravo com o jogador que olha direto para a cabeça dele. A
	 * cada checagem, o NeoForge dispara o {@code EnderManAngerEvent}; cancelado, o olhar não conta. Um
	 * jogador de verdade evita a briga olhando para os pés do mob, e o JNPC faz o mesmo: o cancelamento é
	 * a garantia, e virar o rosto é o que quem assiste vê.
	 *
	 * <p>"Pouca chance" = abaixo de {@code combat.enderman_min_win_chance} (55%), pela conta das lutas
	 * longe ({@link FarCombat#winChance}). Com chance maior, nada muda: ele pode provocar e lutar.
	 *
	 * @param event evento do NeoForge, com o homem do Fim e o jogador que o encara
	 */
	public static void onEnderManAnger(EnderManAngerEvent event) {
		if (!(event.getPlayer() instanceof JnpcPlayer jnpc)) {
			return;
		}
		double minimum = IStillHereConfig.COMBAT_ENDERMAN_MIN_WIN_CHANCE.get();
		if (minimum <= 0.0) {
			return;
		}
		long now = jnpc.level().getGameTime();
		double[] cached = WIN_CHANCE_CACHE.get(jnpc.getUUID());
		if (cached == null || now - (long) cached[0] > WIN_CHANCE_CACHE_TICKS) {
			double chance = FarCombat.winChance(jnpc, BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()));
			cached = new double[] {now, chance};
			WIN_CHANCE_CACHE.put(jnpc.getUUID(), cached);
			IStillHere.LOGGER.info("JNPC of {} has a {}% chance against an enderman", jnpc.getPlainTextName(), Math.round(chance * 100.0));
		}
		if (cached[1] >= minimum) {
			return; // chance boa: olha à vontade (e luta, se o mob ficar bravo)
		}
		event.setCanceled(true);
		// position() de uma entidade = o ponto no chão, entre os pés.
		jnpc.lookAt(EntityAnchorArgument.Anchor.EYES, event.getEntity().position());
	}

	/**
	 * Nome de uma entidade para o log do radar. Jogadores (e outros JNPCs) viram "um jogador": o radar
	 * pode estar com os nomes escondidos (radar.show_names), e o log não pode revelá-los.
	 *
	 * @param entity a entidade
	 * @return o nome
	 */
	private static String logName(net.minecraft.world.entity.Entity entity) {
		return entity instanceof net.minecraft.world.entity.player.Player ? "um jogador" : entity.getName().getString();
	}
}
