/*
 * JnpcDeath.java: a morte do JNPC e a punição (Fase 4, etapa 5).
 *
 * REGRAS (decididas pelo usuário em 2026-12-06; ver PROXIMOS_PASSOS.md):
 *  - SEM keepInventory e sem mod de lápide: o JNPC perde de 60% a 80% da bolsa de expedição (itens e
 *    XP) e os itens EQUIPADOS (armadura e mãos) perdem de 75% a 90% da durabilidade que ainda resta;
 *  - COM keepInventory ou mod de lápide: nenhum item se perde, mas TODO item com durabilidade do
 *    inventário perde de 75% a 90% da durabilidade que resta, e o XP da bolsa cai pela metade;
 *  - o desgaste nunca quebra o item (sobra pelo menos 1 de durabilidade);
 *  - COM mod de lápide (decisão do usuário em 2026-12-07): o JNPC morre DE VERDADE e o mod de lápide
 *    cria a lápide onde ele morreu ({@link #buryInGrave}). Sem keepInventory vai TUDO (inventário e
 *    bolsa); com keepInventory vão só os itens da bolsa (o inventário fica com o jogador). O desgaste
 *    e a metade do XP da bolsa continuam valendo;
 *  - o jogador NÃO vê tela de morte: na próxima entrada ele aparece na BASE, com vida e fome cheias
 *    (como um renascimento comum), e lê um aviso de que o JNPC morreu na exploração.
 *
 * POR QUE O JNPC SÓ MORRE "PELO JOGO" COM MOD DE LÁPIDE: sem lápide, se o jogador falso morresse de
 * verdade (ServerPlayer.die), o jogo soltaria o inventário no chão. O golpe letal é anulado
 * (CombatEvents) e este arquivo aplica a punição por conta própria; depois o JNPC sai do servidor e a
 * ficha é apagada. Com mod de lápide, a lápide SÓ aparece numa morte de verdade (o mod escuta o evento
 * de morte do NeoForge), então {@link #buryInGrave} chama ServerPlayer.die no jogador falso. O dono
 * continua sem ver tela de morte: quem morre é o JNPC, e o jogador real ainda não está no servidor.
 *
 * DOIS CAMINHOS LEVAM AQUI:
 *  - ao vivo: um golpe letal (CombatEvents -> JnpcBrain.onLethalHit -> JnpcManager.requestDeath);
 *  - longe: o relógio da simulação acabou em DEATH (FarClock + FarCombat). Se o JNPC reaparece
 *    (jogador perto ou hora do fim), ele passa pelo mesmo requestDeath; se é o jogador que entra, a
 *    FarSimulation chama {@link #punish} e {@link #sendHome} direto no jogador.
 *
 * SEM COBRANÇA DUPLA: a punição muda o inventário e a bolsa do jogador, que são gravados no .dat junto
 * com a marca da sessão longe já aplicada (FAR_CLOCK_APPLIED). Ao vivo, o JNPC sai do servidor no mesmo
 * tick (o .dat é gravado na saída). Num crash antes disso, a punição se perde, mas nada se duplica.
 */
package dev.istillhere.jnpc;

import dev.istillhere.IStillHere;
import dev.istillhere.ai.HomePoint;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.bag.OwnerNotices;
import dev.istillhere.config.IStillHereConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.portal.TeleportTransition;
import net.neoforged.fml.ModList;

/**
 * Punição da morte do JNPC. Só métodos estáticos.
 */
public final class JnpcDeath {

	/** As partes do corpo que contam como "equipadas" (armadura e as duas mãos). */
	private static final EquipmentSlot[] EQUIPPED = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
			EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};

	/** Construtor privado: a classe só tem métodos estáticos. */
	private JnpcDeath() {
	}

	/**
	 * Diz se a morte "guarda os itens": gamerule keepInventory ligada ou algum mod de lápide da lista
	 * risk.grave_mods carregado (prioridade do DESIGN.md: lápide > keepInventory > padrão; as duas dão
	 * a mesma regra agora).
	 *
	 * @param player o jogador (mundo e gamerules)
	 * @return {@code true} se os itens não se perdem
	 */
	public static boolean keepsItems(ServerPlayer player) {
		return player.level().getGameRules().get(GameRules.KEEP_INVENTORY) || graveModLoaded();
	}

	/**
	 * Diz se algum mod de lápide da lista risk.grave_mods está carregado.
	 *
	 * @return {@code true} se há mod de lápide
	 */
	public static boolean graveModLoaded() {
		for (String modId : IStillHereConfig.RISK_GRAVE_MODS.get()) {
			if (ModList.get().isLoaded(modId)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Morte DE VERDADE do JNPC, para o mod de lápide criar a lápide onde ele está (decisão do usuário em
	 * 2026-12-07). Chamado pelo JnpcManager.processDeaths DEPOIS de {@link #punish} (os itens já vão
	 * desgastados) e ANTES de o JNPC "renascer" e sair do servidor.
	 *
	 * <p>O QUE VAI PARA A LÁPIDE:
	 * <ul>
	 *   <li>sem keepInventory: tudo. Os itens da bolsa de expedição entram nos espaços livres do
	 *       inventário e o mod de lápide guarda o inventário inteiro;</li>
	 *   <li>com keepInventory: só a bolsa. O inventário do jogador é guardado à parte, esvaziado, recebe
	 *       os itens da bolsa e volta depois da morte.</li>
	 * </ul>
	 * O que da bolsa não couber no inventário continua na bolsa e é entregue no login, como sempre.
	 *
	 * <p>ARMADILHAS:
	 * <ul>
	 *   <li>com keepInventory, os mods de lápide não criam lápide (o Epitaphs confere a gamerule). Por
	 *       isso a gamerule é desligada SÓ durante a chamada de die (sem avisar os clientes) e volta no
	 *       {@code finally}, mesmo se der erro;</li>
	 *   <li>sem keepInventory o jogo solta o XP do jogador (regra padrão); com keepInventory o XP do
	 *       jogador é zerado durante a morte, para não cair no chão, e volta depois;</li>
	 *   <li>o Epitaphs marca o jogador como "morto" e só tira a marca no evento de renascimento. Como o
	 *       JNPC não renasce pelo jogo, o evento PlayerRespawnEvent é disparado aqui, depois de a vida
	 *       voltar; sem isso, a próxima morte do jogador real não criaria lápide;</li>
	 *   <li>itens em espaços de outros mods (Curios, cinto de ferramentas) também vão para a lápide, como
	 *       numa morte comum, mesmo com keepInventory (o mod de lápide os lê direto);</li>
	 *   <li>num crash entre a morte e a gravação do .dat, a lápide pode existir e os itens também voltarem
	 *       com o jogador. Por isso o JnpcManager grava tudo no mesmo tick.</li>
	 * </ul>
	 *
	 * @param jnpc o JNPC que morreu
	 * @return {@code true} se a morte de verdade aconteceu (havia mod de lápide)
	 */
	public static boolean buryInGrave(JnpcPlayer jnpc) {
		if (!graveModLoaded()) {
			return false;
		}
		GameRules rules = jnpc.level().getGameRules();
		boolean keepInventory = rules.get(GameRules.KEEP_INVENTORY);
		Inventory inventory = jnpc.getInventory();
		List<ItemStack> kept = new ArrayList<>();
		int xpLevel = jnpc.experienceLevel;
		float xpProgress = jnpc.experienceProgress;
		int xpTotal = jnpc.totalExperience;
		if (keepInventory) {
			// Guarda o inventário inteiro (inclui armadura e mão secundária) e esvazia, para a lápide
			// receber só a bolsa.
			for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
				kept.add(inventory.removeItemNoUpdate(slot));
			}
			jnpc.experienceLevel = 0;
			jnpc.experienceProgress = 0.0F;
			jnpc.totalExperience = 0;
		}
		int moved = moveBagIntoInventory(jnpc);
		// Fonte do dano para a mensagem de morte do chat: o último monstro que o machucou, se houver.
		net.minecraft.world.damagesource.DamageSource source = jnpc.getLastHurtByMob() != null
				? jnpc.damageSources().mobAttack(jnpc.getLastHurtByMob())
				: jnpc.damageSources().generic();
		net.minecraft.core.BlockPos where = jnpc.blockPosition();
		try {
			if (keepInventory) {
				rules.set(GameRules.KEEP_INVENTORY, false, null); // null: não avisa os clientes
			}
			jnpc.die(source);
		} finally {
			if (keepInventory) {
				rules.set(GameRules.KEEP_INVENTORY, true, null);
			}
		}
		if (keepInventory) {
			// O que sobrou no inventário (o mod de lápide normalmente esvazia tudo) volta para a bolsa,
			// para nada se perder; depois o inventário original volta.
			for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
				ItemStack left = inventory.removeItemNoUpdate(slot);
				if (!left.isEmpty()) {
					ExpeditionBag.insert(jnpc, left);
				}
				inventory.setItem(slot, kept.get(slot));
			}
			jnpc.experienceLevel = xpLevel;
			jnpc.experienceProgress = xpProgress;
			jnpc.totalExperience = xpTotal;
		} else {
			// Regra padrão do jogo: o XP do jogador caiu no chão (ou foi para a lápide).
			jnpc.experienceLevel = 0;
			jnpc.experienceProgress = 0.0F;
			jnpc.totalExperience = 0;
		}
		reviveLikeRespawn(jnpc);
		net.neoforged.neoforge.event.EventHooks.firePlayerRespawnEvent(jnpc, false);
		IStillHere.LOGGER.info("JNPC of {} really died at {} for the grave mod ({}): {} bag stack(s) moved into the inventory",
				jnpc.getPlainTextName(), where.toShortString(), keepInventory ? "keepInventory: bag only" : "everything", moved);
		OwnerNotices.add(jnpc, "Uma lápide com " + (keepInventory ? "os itens da bolsa de expedição" : "os seus itens")
				+ " ficou onde o JNPC morreu: " + where.toShortString() + " em " + jnpc.level().dimension().identifier() + ".");
		return true;
	}

	/**
	 * Tira da bolsa de expedição as pilhas que cabem nos espaços livres do inventário principal e as põe
	 * lá (para irem para a lápide). O que não couber fica na bolsa.
	 *
	 * @param jnpc o JNPC
	 * @return quantas pilhas foram movidas
	 */
	private static int moveBagIntoInventory(JnpcPlayer jnpc) {
		ExpeditionBag bag = ExpeditionBag.of(jnpc);
		Inventory inventory = jnpc.getInventory();
		List<ItemStack> rest = new ArrayList<>();
		int moved = 0;
		for (ItemStack stack : bag.items()) {
			ItemStack copy = stack.copy();
			int free = inventory.getFreeSlot();
			if (free >= 0) {
				inventory.setItem(free, copy);
				moved++;
			} else {
				rest.add(copy);
			}
		}
		ExpeditionBag.set(jnpc, new ExpeditionBag(rest, bag.xp()));
		return moved;
	}

	/**
	 * Aplica a punição da morte no jogador (o JNPC ao vivo, o JNPC que acabou de reaparecer ou o jogador
	 * que entrou) e deixa o aviso para o jogador.
	 *
	 * @param player o jogador
	 * @param killer quem matou, já em texto (ex.: "Zombie"), para o aviso e o log
	 */
	public static void punish(ServerPlayer player, String killer) {
		punish(player, killer, false);
	}

	/**
	 * Igual a {@link #punish(ServerPlayer, String)}, dizendo se uma lápide vem logo depois
	 * ({@link #buryInGrave}); nesse caso o aviso fala da lápide em vez de "a bolsa ficou inteira".
	 *
	 * @param player      o jogador
	 * @param killer      quem matou, em texto
	 * @param graveFollows {@code true} se o JNPC vai morrer de verdade e deixar uma lápide
	 */
	public static void punish(ServerPlayer player, String killer, boolean graveFollows) {
		RandomSource random = player.getRandom();
		boolean keep = keepsItems(player);
		double wearMin = IStillHereConfig.RISK_DEATH_WEAR_MIN.get();
		double wearMax = Math.max(wearMin, IStillHereConfig.RISK_DEATH_WEAR_MAX.get());
		int worn = 0;
		String bagText;
		if (keep) {
			// Todo item com durabilidade do inventário (inclui armadura e mão secundária: na 26.1.2 o
			// Inventory também cobre os espaços de equipamento).
			Inventory inventory = player.getInventory();
			for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
				worn += wear(inventory.getItem(slot), wearMin + random.nextDouble() * (wearMax - wearMin)) ? 1 : 0;
			}
			ExpeditionBag bag = ExpeditionBag.of(player);
			int xp = (int) Math.floor(bag.xp() * IStillHereConfig.RISK_DEATH_KEEP_XP_FACTOR.get());
			ExpeditionBag.set(player, new ExpeditionBag(bag.items(), xp));
			bagText = (graveFollows ? "os itens vão para a lápide" : "a bolsa ficou inteira") + ", mas o XP da bolsa caiu de "
					+ bag.xp() + " para " + xp;
		} else {
			for (EquipmentSlot slot : EQUIPPED) {
				worn += wear(player.getItemBySlot(slot), wearMin + random.nextDouble() * (wearMax - wearMin)) ? 1 : 0;
			}
			double lossMin = IStillHereConfig.RISK_DEATH_BAG_LOSS_MIN.get();
			double loss = lossMin + random.nextDouble() * (Math.max(lossMin, IStillHereConfig.RISK_DEATH_BAG_LOSS_MAX.get()) - lossMin);
			bagText = loseBag(player, loss, random);
		}
		String reason = keep ? "keepInventory ou lápide" : "sem keepInventory";
		IStillHere.LOGGER.info("JNPC of {} died (killed by {}; {}): {} item(s) worn, {}", player.getPlainTextName(), killer, reason, worn, bagText);
		ActivityLog.add(player.getUUID(), "death", "morreu (morto por " + killer + "): " + bagText);
		OwnerNotices.add(player, "Seu JNPC morreu na exploração (morto por " + killer + "). " + capitalize(bagText) + "; "
				+ worn + " item(ns) perderam durabilidade.");
	}

	/**
	 * Tira uma fração da bolsa: de cada pilha, essa fração dos itens (arredondada por sorteio, para
	 * pilhas pequenas também perderem às vezes), e a mesma fração do XP.
	 *
	 * @param player o jogador da bolsa
	 * @param loss   fração perdida (0,6 a 0,8)
	 * @param random sorteio
	 * @return texto do que aconteceu, para o aviso
	 */
	private static String loseBag(ServerPlayer player, double loss, RandomSource random) {
		ExpeditionBag bag = ExpeditionBag.of(player);
		List<ItemStack> kept = new ArrayList<>();
		int before = 0;
		int after = 0;
		for (ItemStack stack : bag.items()) {
			before += stack.getCount();
			double lost = stack.getCount() * loss;
			int lostCount = (int) Math.floor(lost) + (random.nextDouble() < lost - Math.floor(lost) ? 1 : 0);
			ItemStack copy = stack.copy();
			copy.shrink(lostCount);
			if (!copy.isEmpty()) {
				after += copy.getCount();
				kept.add(copy);
			}
		}
		int xp = (int) Math.floor(bag.xp() * (1.0 - loss));
		ExpeditionBag.set(player, new ExpeditionBag(kept, xp));
		return String.format(java.util.Locale.ROOT, "a bolsa perdeu %d%% (itens %d -> %d, XP %d -> %d)",
				Math.round(loss * 100.0), before, after, bag.xp(), xp);
	}

	/**
	 * Gasta uma fração da durabilidade que ainda resta num item, sem quebrá-lo (sobra pelo menos 1).
	 * Usa setDamageValue direto: é uma punição, não um uso, então o encantamento Inquebrável não ajuda.
	 *
	 * @param stack    o item (itens sem durabilidade são ignorados)
	 * @param fraction fração da durabilidade restante a gastar (0,75 a 0,9)
	 * @return {@code true} se o item perdeu durabilidade
	 */
	static boolean wear(ItemStack stack, double fraction) {
		if (stack.isEmpty() || !stack.isDamageableItem()) {
			return false;
		}
		int max = stack.getMaxDamage();
		int remaining = max - stack.getDamageValue();
		int newRemaining = Math.max(1, remaining - Mth.floor(remaining * fraction));
		if (newRemaining >= remaining) {
			return false;
		}
		stack.setDamageValue(max - newRemaining);
		return true;
	}

	/**
	 * "Renasce" o jogador sem morrer: vida, fome e saturação cheias, sem efeitos, sem fogo e sem queda.
	 * O que um renascimento comum daria (o efeito Mau Presságio também sai, sem raid na volta).
	 *
	 * @param player o jogador
	 */
	public static void reviveLikeRespawn(ServerPlayer player) {
		player.removeAllEffects();
		player.setHealth(player.getMaxHealth());
		player.getFoodData().setFoodLevel(FoodConstants.MAX_FOOD);
		player.getFoodData().setSaturation(FoodConstants.START_SATURATION);
		player.getFoodData().exhaustionLevel = 0.0F;
		player.clearFire();
		player.resetFallDistance();
		player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
	}

	/**
	 * Leva o JOGADOR (que acabou de entrar) para a base, como um renascimento. Usado quando ele entra e o
	 * JNPC tinha morrido longe (ele apareceria onde o JNPC saiu do mundo).
	 *
	 * @param player o jogador
	 */
	public static void sendHome(ServerPlayer player) {
		HomePoint home = HomePoint.of(player);
		player.teleport(new TeleportTransition(home.level(), home.position(), net.minecraft.world.phys.Vec3.ZERO, home.yaw(), 0.0F,
				TeleportTransition.DO_NOTHING));
	}

	/**
	 * Nome de um monstro a partir do ID (ex.: minecraft:zombie -> "Zombie"), para o aviso. Usa o nome
	 * do tipo de entidade no idioma do servidor; um ID de mod removido aparece como está.
	 *
	 * @param id o ID do tipo de entidade, ou {@code null}
	 * @return o nome
	 */
	public static String killerName(net.minecraft.resources.@org.jetbrains.annotations.Nullable Identifier id) {
		if (id == null) {
			return "um perigo desconhecido";
		}
		if (id.equals(FarCombat.DRAGON_KILLER)) {
			return "um dragão"; // luta longe numa área de dragão (não é um tipo de entidade)
		}
		return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(id)
				.map(type -> type.getDescription().getString()).orElse(id.toString());
	}

	/**
	 * Primeira letra maiúscula (o texto da bolsa vira começo de frase no aviso).
	 *
	 * @param text o texto
	 * @return o texto com a primeira letra maiúscula
	 */
	private static String capitalize(String text) {
		return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}
}
