/*
 * PillarClimb.java: a TORRE DE BLOCOS do JNPC (fechamento da Fase 3, etapa 9e). Quando um tronco,
 * uma folha ou um bloco pedido pelo "coletar" está alto demais para o braço, o JNPC faz o que um
 * jogador faz: pula e põe um bloco embaixo de si, de novo e de novo, até alcançar. Depois desce
 * quebrando a torre, e cada bloco volta para onde saiu (bolsa ou inventário).
 *
 * REGRAS (decisões do usuário no fechamento da Fase 3):
 *  - Os blocos saem da bolsa de expedição e, quando ela não tem, do inventário do jogador (decisão do
 *    usuário na Fase 5; antes era só a bolsa). Só os da tag de item i_still_here:jnpc_pillar_blocks
 *    (terra, pedregulho, pedras, tábuas...). Sem bloco em nenhum dos dois, sem torre.
 *  - A torre é sempre desmontada depois (pelo caminho normal de quebrar, BlockBreaker), e cada bloco
 *    volta para onde saiu: os do inventário voltam ao inventário (dívida gravada no attachment
 *    PILLAR_BORROWED, no mesmo .dat do inventário), os da bolsa voltam à bolsa. Assim um bloco do
 *    inventário nunca vira item da bolsa (que sofre a punição da morte) nem se duplica.
 *  - Altura máxima: gather.max_pillar_height (padrão 8; 0 desliga a torre).
 *  - Vale na patrulha (corte de árvore e folhas para mudas) e no "coletar".
 *  - Mods que mudam as árvores (ex.: Tree Capitator, que derruba a árvore inteira de uma vez): se a
 *    árvore cair sozinha, os troncos altos somem e a torre nem é construída. O teste com esses mods
 *    fica com o usuário.
 *
 * COMO SOBE (um "degrau" por pulo): o JNPC fica no centro da coluna e "segura a tecla de pular"
 * (setJumping). Quando os pés passam da altura do bloco de cima da torre, ele "clica com o botão
 * direito" na face de cima do bloco de baixo com o bloco da bolsa na mão (Planting.placeFromBag, o
 * mesmo clique do jogador: claims e o evento de pôr bloco valem). Ao cair, pisa no bloco novo.
 *
 * CASOS ANORMAIS (luta, troca de tarefa, saída do mundo, crash): a torre é DESFEITA NA HORA pelo
 * próprio mod (os blocos somem do mundo direto, sem animação de quebra, e voltam para a bolsa), e o
 * JNPC é posto no pé da torre, para não cair de lá de cima. Não usa o caminho normal de quebrar
 * porque não há tempo (ex.: o JNPC está saindo do mundo) e porque os blocos foram postos pelo
 * próprio JNPC. Para o caso do crash, a lista dos blocos é gravada na ficha (JnpcRecord.pillarBlocks)
 * a cada bloco posto ou tirado, e o JNPC desfaz a torre ao renascer.
 *
 * QUEM USA: o JnpcBrain tem UMA torre (pillar()), usada pelo GatherBehavior (troncos e blocos altos)
 * e pelo TreeReplantBehavior (folhas altas). Só um comportamento por vez: o "jogador" (owner). Se o
 * comportamento atual do cérebro deixar de ser o jogador, a torre é desfeita (JnpcBrain.tick).
 */
package dev.istillhere.ai;

import dev.istillhere.IStillHere;
import dev.istillhere.bag.ExpeditionBag;
import dev.istillhere.config.IStillHereConfig;
import dev.istillhere.data.ModAttachments;
import dev.istillhere.jnpc.JnpcManager;
import dev.istillhere.jnpc.JnpcPlayer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/**
 * A torre de blocos de um JNPC: planejar, subir, ficar no topo, descer e desfazer.
 */
public final class PillarClimb {

	/**
	 * Tag de ITEM com os blocos que o JNPC pode usar na torre. TAG: uma lista com nome, editável por
	 * datapack (data/i_still_here/tags/item/jnpc_pillar_blocks.json), para o host trocar os blocos sem
	 * mexer no código. Só blocos simples, que o JNPC consegue quebrar de volta e que não caem (areia e
	 * cascalho cairiam).
	 */
	public static final TagKey<Item> PILLAR_BLOCKS = TagKey.create(Registries.ITEM,
			Identifier.fromNamespaceAndPath(IStillHere.MOD_ID, "jnpc_pillar_blocks"));

	/** Até quantos blocos para os lados do alvo a coluna da torre pode ficar (5x5 em volta dele). */
	private static final int COLUMN_SPREAD = 2;

	/**
	 * Folga (blocos) tirada do alcance do braço ao calcular a altura: o alvo precisa ficar um pouco
	 * DENTRO do alcance, para o teste de visão (BlockReach.canHit) e a quebra não falharem na borda.
	 */
	private static final double REACH_MARGIN = 0.5;

	/** Altura dos olhos do jogador acima dos pés (a mesma do jogo, em pé). */
	private static final double EYE_HEIGHT = 1.62;

	/** Tempo máximo (ticks) para chegar à coluna. 400 ticks = 20 s. */
	private static final int WALK_TIMEOUT_TICKS = 400;

	/**
	 * Tempo máximo (ticks) sem subir nenhum degrau. Um pulo leva uns 12 ticks; 60 (3 s) é folga para
	 * um pulo falhado. Passou disso, o JNPC desiste de subir mais (e fica com a altura que tem).
	 */
	private static final int STEP_TIMEOUT_TICKS = 60;

	/** Ticks máximos esperando o JNPC assentar no topo antes de quebrar o bloco de baixo (descida). */
	private static final int SETTLE_TIMEOUT_TICKS = 40;

	/** O que a torre está fazendo. */
	private enum State {
		/** Sem torre. */
		IDLE,
		/** Andando até o pé da coluna. */
		WALKING,
		/** Subindo, um bloco por pulo. */
		CLIMBING,
		/** Parado no topo: o jogador quebra o que alcança. */
		READY,
		/** Descendo: quebrando o bloco de baixo dos pés, um por vez. */
		DESCENDING
	}

	/** O que {@link #tick()} responde ao jogador. */
	public enum Status {
		/** Andando, subindo ou descendo: o jogador espera. */
		WORKING,
		/** No topo e parado: o jogador pode quebrar o que alcança. */
		READY,
		/** Não deu (sem caminho, bloco recusado, caiu): a torre já foi desfeita. Ver problem(). */
		FAILED,
		/** Desceu e a torre foi desmontada. */
		DONE
	}

	/**
	 * Um plano de torre: onde (o lugar dos pés no chão, que vira o primeiro bloco) e quantos blocos.
	 *
	 * @param column o lugar dos pés no chão, no pé da coluna
	 * @param height quantos blocos a torre precisa ter
	 * @param limit  a altura máxima desta torre (a comum ou a de árvores; ver maxHeight e
	 *               maxTreeHeight), usada também para subir mais (heightToReach)
	 */
	public record Plan(BlockPos column, int height, int limit) {
	}

	/** O cérebro jogador desta torre. */
	private final JnpcBrain brain;

	/** Estado atual. */
	private State state = State.IDLE;

	/** O comportamento que está usando a torre agora (ou {@code null}). */
	private @Nullable JnpcBehavior owner;

	/** O pé da coluna (o primeiro bloco da torre vai aqui). */
	private BlockPos column = BlockPos.ZERO;

	/** Altura desejada (blocos). */
	private int wantedHeight;

	/** Altura máxima desta torre (do plano): a comum ou a de árvores. */
	private int limit;

	/** Os blocos já postos, de baixo para cima. */
	private final List<BlockPos> placed = new ArrayList<>();

	/** Ticks andando, sem subir um degrau ou esperando assentar (conforme o estado). */
	private int ticks;

	/** {@code true} enquanto o BlockBreaker quebra o bloco de cima da torre (descida). */
	private boolean breakingTop;

	/** O item do bloco de cima que está sendo quebrado na descida (para devolvê-lo ao inventário, se era de lá). */
	private @Nullable Item breakingItem;

	/** Por que a última torre falhou (para o log do jogador). */
	private String problem = "";

	/**
	 * Cria a torre (vazia) de um cérebro. Chamado uma vez, pelo construtor do JnpcBrain.
	 *
	 * @param brain o cérebro
	 */
	PillarClimb(JnpcBrain brain) {
		this.brain = brain;
	}

	// ------------------------------------------------------------------------------------------
	// Planejar
	// ------------------------------------------------------------------------------------------

	/**
	 * Altura máxima da torre, lida da config a cada uso (mudar a config vale na hora).
	 *
	 * @return a altura (0 = torre desligada)
	 */
	public static int maxHeight() {
		return IStillHereConfig.GATHER_MAX_PILLAR_HEIGHT.get();
	}

	/**
	 * Altura máxima da torre para TRONCOS (Fase 5), lida da config a cada uso. É a reserva da escada
	 * caracol: árvores altas que não são 2x2 (ou cujo 2x2 não serve) também são cortadas até o topo,
	 * subindo a torre conforme os troncos saem.
	 *
	 * @return a altura (0 = sem torre para troncos)
	 */
	public static int maxTreeHeight() {
		return IStillHereConfig.GATHER_MAX_TREE_PILLAR_HEIGHT.get();
	}

	/**
	 * Diz se um item serve de bloco da torre: está na tag e é um bloco que o JNPC consegue quebrar de
	 * volta (senão a torre ficaria no mundo e o bloco se perderia).
	 *
	 * @param jnpc  o JNPC
	 * @param stack o item
	 * @return {@code true} se serve
	 */
	static boolean isMaterial(JnpcPlayer jnpc, ItemStack stack) {
		return stack.is(PILLAR_BLOCKS) && stack.getItem() instanceof BlockItem blockItem
				&& BlockBreaker.canBreak(jnpc, blockItem.getBlock().defaultBlockState());
	}

	/**
	 * Quantos blocos de torre o JNPC tem: os da bolsa mais os do inventário do jogador.
	 *
	 * @param jnpc o JNPC
	 * @return a quantidade
	 */
	public static int materialCount(JnpcPlayer jnpc) {
		return bagMaterialCount(jnpc) + inventoryMaterialCount(jnpc);
	}

	/**
	 * Quantos blocos de torre a bolsa tem.
	 *
	 * @param jnpc o JNPC
	 * @return a quantidade
	 */
	private static int bagMaterialCount(JnpcPlayer jnpc) {
		int count = 0;
		for (ItemStack stack : ExpeditionBag.of(jnpc).items()) {
			if (isMaterial(jnpc, stack)) {
				count += stack.getCount();
			}
		}
		return count;
	}

	/**
	 * Quantos blocos de torre o inventário do jogador tem (só as 36 casas comuns: armadura e a mão
	 * secundária ficam de fora).
	 *
	 * @param jnpc o JNPC
	 * @return a quantidade
	 */
	private static int inventoryMaterialCount(JnpcPlayer jnpc) {
		int count = 0;
		for (ItemStack stack : jnpc.getInventory().getNonEquipmentItems()) {
			if (isMaterial(jnpc, stack)) {
				count += stack.getCount();
			}
		}
		return count;
	}

	/**
	 * Põe um bloco de torre em {@code pos}: da bolsa, se ela tiver; senão, do inventário, anotando a
	 * dívida (PILLAR_BORROWED) para o bloco voltar ao inventário depois.
	 *
	 * @param jnpc o JNPC
	 * @param pos  onde o bloco vai ficar
	 * @return o resultado (NO_ITEM = sem bloco nos dois lugares)
	 */
	private static Planting.Result placeMaterial(JnpcPlayer jnpc, BlockPos pos) {
		if (bagMaterialCount(jnpc) > 0) {
			return Planting.placeFromBag(jnpc, pos, stack -> isMaterial(jnpc, stack));
		}
		BlockState state = jnpc.level().getBlockState(pos);
		if (!state.isAir() && !state.canBeReplaced()) {
			return Planting.Result.REFUSED;
		}
		NonNullList<ItemStack> items = jnpc.getInventory().getNonEquipmentItems();
		for (ItemStack stack : items) {
			if (!isMaterial(jnpc, stack)) {
				continue;
			}
			Item item = stack.getItem();
			// split tira 1 da pilha do inventário (a pilha que fica vazia é tratada pelo jogo como casa vazia).
			ItemStack one = stack.split(1);
			jnpc.getInventory().setChanged();
			ItemStack left = Planting.click(jnpc, pos, one);
			if (!left.isEmpty()) {
				giveToInventory(jnpc, left); // recusado (claim, lugar ocupado): volta ao inventário
				return Planting.Result.REFUSED;
			}
			changeBorrowed(jnpc, item, 1);
			return Planting.Result.PLANTED;
		}
		return Planting.Result.NO_ITEM;
	}

	/**
	 * Um bloco de material tirado para uso (pela ponte, BridgeBuilder), com a origem anotada para ele
	 * poder voltar ao mesmo lugar.
	 *
	 * @param stack         o bloco (quantidade 1)
	 * @param fromInventory {@code true} se saiu do inventário do jogador; {@code false}, da bolsa
	 */
	record Taken(ItemStack stack, boolean fromInventory) {
	}

	/**
	 * Tira um bloco de material: da bolsa e, se ela não tiver, do inventário (a mesma ordem da torre).
	 * Usado pela ponte, que guarda a origem de cada bloco ela mesma (sem a dívida PILLAR_BORROWED).
	 *
	 * @param jnpc o JNPC
	 * @return o bloco e a origem, ou {@code null} se não há material
	 */
	static @Nullable Taken takeMaterial(JnpcPlayer jnpc) {
		ItemStack fromBag = ExpeditionBag.takeOne(jnpc, stack -> isMaterial(jnpc, stack));
		if (!fromBag.isEmpty()) {
			return new Taken(fromBag, false);
		}
		for (ItemStack stack : jnpc.getInventory().getNonEquipmentItems()) {
			if (isMaterial(jnpc, stack)) {
				ItemStack one = stack.split(1);
				jnpc.getInventory().setChanged();
				return new Taken(one, true);
			}
		}
		return null;
	}

	/**
	 * Devolve um bloco para onde ele saiu: inventário (o que não couber vai para a bolsa e depois para
	 * o chão) ou bolsa (o que não couber cai no chão). Nunca some.
	 *
	 * @param jnpc          o JNPC
	 * @param stack         o bloco (diminui conforme entra)
	 * @param fromInventory a origem
	 */
	static void giveBack(JnpcPlayer jnpc, ItemStack stack, boolean fromInventory) {
		if (fromInventory) {
			giveToInventory(jnpc, stack);
			return;
		}
		ExpeditionBag.insert(jnpc, stack);
		if (!stack.isEmpty()) {
			Block.popResource(jnpc.level(), jnpc.blockPosition(), stack);
		}
	}

	/**
	 * Põe uma pilha no inventário do jogador; o que não couber vai para a bolsa e, por último, para o
	 * chão (nunca some).
	 *
	 * @param jnpc  o JNPC
	 * @param stack a pilha (diminui conforme entra)
	 */
	private static void giveToInventory(JnpcPlayer jnpc, ItemStack stack) {
		jnpc.getInventory().add(stack);
		ExpeditionBag.insert(jnpc, stack);
		if (!stack.isEmpty()) {
			Block.popResource(jnpc.level(), jnpc.blockPosition(), stack);
		}
	}

	/**
	 * Muda a dívida de um item com o inventário (ver PILLAR_BORROWED). O mapa do attachment é
	 * imutável: cada mudança grava um mapa novo.
	 *
	 * @param jnpc  o JNPC
	 * @param item  o item
	 * @param delta +1 (pegou do inventário) ou -1 (devolveu)
	 */
	private static void changeBorrowed(JnpcPlayer jnpc, Item item, int delta) {
		Map<Item, Integer> borrowed = new HashMap<>(jnpc.getData(ModAttachments.PILLAR_BORROWED));
		int count = borrowed.getOrDefault(item, 0) + delta;
		if (count > 0) {
			borrowed.put(item, count);
		} else {
			borrowed.remove(item);
		}
		jnpc.setData(ModAttachments.PILLAR_BORROWED, Map.copyOf(borrowed));
	}

	/**
	 * Um bloco da torre acabou de voltar para a BOLSA (quebrado pelo caminho normal ou tirado na hora).
	 * Se aquele item foi emprestado do inventário, passa um dele da bolsa para o inventário e baixa a
	 * dívida. Se o bloco não chegou à bolsa (bolsa cheia: caiu no chão), a dívida fica como está.
	 *
	 * @param jnpc o JNPC
	 * @param item o item do bloco
	 */
	private static void repay(JnpcPlayer jnpc, Item item) {
		if (jnpc.getData(ModAttachments.PILLAR_BORROWED).getOrDefault(item, 0) <= 0) {
			return;
		}
		ItemStack one = ExpeditionBag.takeOne(jnpc, stack -> stack.is(item));
		if (one.isEmpty()) {
			return;
		}
		changeBorrowed(jnpc, item, -1);
		giveToInventory(jnpc, one);
	}

	/**
	 * Esquece a dívida com o inventário. Chamado quando a torre acabou: o que ainda constar é de bloco
	 * que outro jogador quebrou (o item caiu no mundo), e uma dívida velha mandaria para o inventário
	 * blocos da bolsa de uma torre futura.
	 *
	 * @param jnpc o JNPC
	 */
	private static void clearBorrowed(JnpcPlayer jnpc) {
		if (!jnpc.getData(ModAttachments.PILLAR_BORROWED).isEmpty()) {
			jnpc.setData(ModAttachments.PILLAR_BORROWED, Map.of());
		}
	}

	/**
	 * Procura onde pôr uma torre para alcançar um bloco alto: colunas até COLUMN_SPREAD blocos para os
	 * lados (embaixo dele primeiro), com chão firme e espaço livre para a torre e o corpo do JNPC.
	 *
	 * <p>Só devolve planos que PRECISAM de torre (do chão daquela coluna o braço não alcança), cabem
	 * na altura máxima e nos blocos da bolsa e, se pedido, de cujo topo o JNPC VÊ o bloco (folhas ou
	 * outro bloco na frente tornariam a torre inútil). A ordem é: menos blocos primeiro; empate, mais
	 * perto.
	 *
	 * @param jnpc     o JNPC (para o alcance do braço e os blocos da bolsa)
	 * @param target   o bloco alto
	 * @param needSight {@code true} = exige visão do topo; {@code false} para troncos, cujas folhas
	 *                  na frente o JNPC quebra lá de cima (GatherBehavior)
	 * @return os planos possíveis (vazio = a torre não ajuda)
	 */
	public static List<Plan> plansFor(JnpcPlayer jnpc, BlockPos target, boolean needSight) {
		return plansFor(jnpc, target, needSight, maxHeight());
	}

	/**
	 * Como {@link #plansFor(JnpcPlayer, BlockPos, boolean)}, com outra altura máxima (a de troncos,
	 * maxTreeHeight).
	 *
	 * @param jnpc      o JNPC
	 * @param target    o bloco alto
	 * @param needSight {@code true} = exige visão do topo
	 * @param limit     a altura máxima da torre
	 * @return os planos possíveis (vazio = a torre não ajuda)
	 */
	public static List<Plan> plansFor(JnpcPlayer jnpc, BlockPos target, boolean needSight, int limit) {
		int max = Math.min(limit, materialCount(jnpc));
		List<Plan> plans = new ArrayList<>();
		if (max <= 0) {
			return plans;
		}
		ServerLevel level = jnpc.level();
		double reach = jnpc.blockInteractionRange() - REACH_MARGIN;
		for (int dx = -COLUMN_SPREAD; dx <= COLUMN_SPREAD; dx++) {
			for (int dz = -COLUMN_SPREAD; dz <= COLUMN_SPREAD; dz++) {
				BlockPos feet = findFeet(level, target.offset(dx, 0, dz), max);
				if (feet == null) {
					continue;
				}
				int height = heightFor(level, feet, target, 0, max, reach, needSight ? CollisionContext.of(jnpc) : null);
				if (height > 0) {
					plans.add(new Plan(feet, height, limit));
				}
			}
		}
		plans.sort(Comparator.comparingInt(Plan::height)
				.thenComparingDouble(plan -> plan.column().distSqr(target)));
		return plans;
	}

	/**
	 * Desce pela coluna, a partir da altura do alvo, até achar o chão: o primeiro bloco que não é
	 * "livre" (ver isFree). Devolve o lugar dos pés em cima dele.
	 *
	 * @param level o mundo
	 * @param top   a coluna, na altura do alvo
	 * @param max   altura máxima da torre (limita quanto descer)
	 * @return o lugar dos pés no chão, ou {@code null} se o chão é ruim (água, folhas, longe demais)
	 */
	private static @Nullable BlockPos findFeet(ServerLevel level, BlockPos top, int max) {
		// Do chão, o JNPC já alcança uns 6 blocos acima dos pés; com a torre, mais "max". Abaixo disso,
		// nem adianta procurar.
		int lowest = top.getY() - max - 7;
		for (BlockPos pos = top.below(); pos.getY() >= lowest; pos = pos.below()) {
			BlockState state = BlockReach.loadedState(level, pos);
			if (state == null) {
				return null; // chunk descarregado
			}
			if (isFree(level, pos, state)) {
				continue;
			}
			// Achou o chão. Precisa ser firme por cima, sem líquido, e não pode ser folha (as folhas
			// soltas somem sozinhas, e a torre ficaria pendurada).
			if (state.is(BlockTags.LEAVES) || !state.isFaceSturdy(level, pos, Direction.UP)) {
				return null;
			}
			return pos.above();
		}
		return null;
	}

	/**
	 * Diz se um lugar está "livre" para a torre ou para o corpo do JNPC: ar ou algo que um bloco posto
	 * substitui (grama alta, neve fina), sem líquido.
	 *
	 * @param level o mundo
	 * @param pos   o lugar
	 * @param state o bloco ali
	 * @return {@code true} se está livre
	 */
	static boolean isFree(ServerLevel level, BlockPos pos, BlockState state) {
		return (state.isAir() || state.canBeReplaced()) && state.getFluidState().isEmpty()
				&& state.getCollisionShape(level, pos).isEmpty();
	}

	/**
	 * Calcula quantos blocos de torre, nesta coluna, deixam o alvo ao alcance do braço E à vista (por
	 * uma face aberta, sem nada sólido no meio; BlockReach.canSee). Confere também que a coluna
	 * inteira (torre + corpo do JNPC no topo) está livre.
	 *
	 * @param level  o mundo
	 * @param feet   o pé da coluna
	 * @param target o bloco alto
	 * @param from   a primeira altura a testar: 0 para uma torre nova; a altura atual para subir mais
	 *               (abaixo dela a coluna está ocupada pela própria torre, e o teste de "livre" falharia)
	 * @param max    altura máxima
	 * @param reach    alcance do braço (já com a folga)
	 * @param collider o contexto de colisão do JNPC (para o teste de visão), ou {@code null} para não
	 *                 testar a visão
	 * @return a altura (1 ou mais), ou 0 se do chão já alcança ou se nenhuma altura serve
	 */
	private static int heightFor(ServerLevel level, BlockPos feet, BlockPos target, int from, int max, double reach,
			@Nullable CollisionContext collider) {
		AABB box = new AABB(target);
		for (int height = from; height <= max; height++) {
			// O corpo no topo ocupa os 2 lugares acima da torre: eles precisam estar livres.
			BlockPos body = feet.above(height);
			for (BlockPos cell : List.of(body, body.above())) {
				BlockState state = BlockReach.loadedState(level, cell);
				if (cell.equals(target) || state == null || !isFree(level, cell, state)) {
					return 0;
				}
			}
			Vec3 eyes = new Vec3(feet.getX() + 0.5, feet.getY() + height + EYE_HEIGHT, feet.getZ() + 0.5);
			// Ao alcance mas sem visão: tenta mais alto (de cima, a linha pode passar por cima das folhas).
			if (box.distanceToSqr(eyes) < reach * reach && (collider == null || BlockReach.canSee(level, eyes, target, collider))) {
				return height; // 0 = do chão já alcança e vê: aí não é caso de torre
			}
		}
		return 0;
	}

	/**
	 * Quantos blocos a MAIS a torre atual precisaria para alcançar outro alvo (para subir mais, em
	 * vez de descer e construir outra). Só faz sentido no topo (READY).
	 *
	 * @param target o bloco
	 * @return a altura TOTAL nova, ou 0 se não dá (ou se não precisa)
	 */
	public int heightToReach(BlockPos target) {
		if (this.state != State.READY) {
			return 0;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		int max = Math.min(this.limit, this.placed.size() + materialCount(jnpc));
		// Começa da altura atual: os lugares abaixo são os blocos da própria torre (ver heightFor).
		int height = heightFor(jnpc.level(), this.column, target, this.placed.size(), max, jnpc.blockInteractionRange() - REACH_MARGIN,
				CollisionContext.of(jnpc));
		return height > this.placed.size() ? height : 0;
	}

	// ------------------------------------------------------------------------------------------
	// Usar
	// ------------------------------------------------------------------------------------------

	/**
	 * Começa uma torre: o JNPC anda até o pé da coluna e sobe.
	 *
	 * @param plan  onde e quantos blocos
	 * @param owner o comportamento que vai usar a torre
	 * @return {@code false} se nem dá para começar (já há torre, sem blocos, sem caminho)
	 */
	public boolean begin(Plan plan, JnpcBehavior owner) {
		if (this.state != State.IDLE) {
			return false;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		if (materialCount(jnpc) <= 0) {
			this.problem = "sem blocos de torre na bolsa nem no inventário";
			return false;
		}
		this.owner = owner;
		this.column = plan.column().immutable();
		this.wantedHeight = plan.height();
		this.limit = plan.limit();
		this.placed.clear();
		this.breakingTop = false;
		this.ticks = 0;
		this.problem = "";
		if (jnpc.blockPosition().equals(this.column)) {
			this.startClimbing();
		} else if (this.brain.navigator().moveTo(this.column, 0, false)) {
			this.state = State.WALKING;
		} else {
			this.owner = null;
			this.problem = "sem caminho até " + this.column.toShortString();
			return false;
		}
		IStillHere.LOGGER.info("JNPC of {} building a {}-block pillar at {}", jnpc.getPlainTextName(), this.wantedHeight,
				this.column.toShortString());
		return true;
	}

	/**
	 * Sobe mais (a partir do topo), até a nova altura total. Usado quando cortar um bloco revelou outro
	 * mais alto que dá para alcançar da mesma coluna.
	 *
	 * @param height a nova altura total (de heightToReach)
	 */
	public void raiseTo(int height) {
		if (this.state == State.READY && height > this.placed.size()) {
			this.wantedHeight = height;
			this.startClimbing();
		}
	}

	/** Começa a descer (desmontando a torre). Chamado pelo jogador quando acabou o que alcança dali. */
	public void descend() {
		if (this.state == State.READY || this.state == State.CLIMBING) {
			this.brain.jnpc().setJumping(false);
			this.state = State.DESCENDING;
			this.ticks = 0;
			this.breakingTop = false;
		}
	}

	/**
	 * Um tick da torre. O jogador chama a cada tick enquanto usa a torre, e age conforme a resposta.
	 *
	 * @return o que está acontecendo (ver Status)
	 */
	public Status tick() {
		return switch (this.state) {
			case IDLE -> Status.DONE;
			case WALKING -> this.tickWalking();
			case CLIMBING -> this.tickClimbing();
			case READY -> this.isOnTop() ? Status.READY : this.fail("caiu da torre");
			case DESCENDING -> this.tickDescending();
		};
	}

	/** @return {@code true} se há uma torre em uso (o JNPC está indo, subindo, no topo ou descendo) */
	public boolean isActive() {
		return this.state != State.IDLE;
	}

	/** @return o comportamento que está usando a torre, ou {@code null} */
	public @Nullable JnpcBehavior owner() {
		return this.owner;
	}

	/** @return por que a última torre falhou */
	public String problem() {
		return this.problem;
	}

	/** @return quantos blocos a torre tem agora */
	public int height() {
		return this.placed.size();
	}

	/**
	 * Andando até a coluna: quando o JNPC chega e está no chão, centraliza e começa a subir.
	 *
	 * @return WORKING, ou FAILED se não chegou
	 */
	private Status tickWalking() {
		JnpcPlayer jnpc = this.brain.jnpc();
		this.ticks++;
		if (jnpc.blockPosition().equals(this.column) && jnpc.onGround()) {
			this.brain.navigator().stop();
			this.startClimbing();
			return Status.WORKING;
		}
		if (!this.brain.navigator().isMoving() || this.ticks > WALK_TIMEOUT_TICKS) {
			this.brain.navigator().stop();
			return this.fail("não chegou ao pé da torre em " + this.column.toShortString());
		}
		return Status.WORKING;
	}

	/**
	 * Começa (ou volta) a subir. Põe o JNPC no centro da coluna: um pulo reto, sem andar, cai no mesmo
	 * lugar, em cima do bloco novo. O ajuste é de menos de meio bloco (o JNPC já está no lugar).
	 */
	private void startClimbing() {
		JnpcPlayer jnpc = this.brain.jnpc();
		jnpc.snapTo(this.column.getX() + 0.5, jnpc.getY(), this.column.getZ() + 0.5);
		jnpc.setDeltaMovement(Vec3.ZERO);
		this.state = State.CLIMBING;
		this.ticks = 0;
	}

	/**
	 * Subindo: segura o pulo; no alto do pulo, põe o próximo bloco embaixo dos pés.
	 *
	 * @return WORKING, READY quando chegou à altura (ou não dá para subir mais), FAILED se nem o
	 *         primeiro bloco foi posto
	 */
	private Status tickClimbing() {
		JnpcPlayer jnpc = this.brain.jnpc();
		ServerLevel level = jnpc.level();
		if (!this.isOverColumn()) {
			return this.fail("saiu de cima da coluna ao subir");
		}
		int height = this.placed.size();
		if (height >= this.wantedHeight) {
			jnpc.setJumping(false);
			if (jnpc.onGround()) {
				this.state = State.READY;
				return Status.READY;
			}
			return Status.WORKING; // caindo no bloco novo
		}
		BlockPos next = this.column.above(height);
		// Cabeça: o próximo degrau leva o corpo um bloco acima; esse lugar precisa estar livre.
		BlockPos head = next.above(2);
		BlockState headState = BlockReach.loadedState(level, head);
		if (headState == null || !isFree(level, head, headState)) {
			return this.stopClimbing("sem espaço acima da cabeça");
		}
		this.ticks++;
		if (this.ticks > STEP_TIMEOUT_TICKS) {
			return this.stopClimbing("não conseguiu subir o degrau");
		}
		jnpc.setJumping(true);
		if (jnpc.getY() < next.getY() + 1.0) {
			return Status.WORKING; // ainda subindo no pulo
		}
		Planting.Result result = placeMaterial(jnpc, next);
		if (result != Planting.Result.PLANTED) {
			return this.stopClimbing(result == Planting.Result.NO_ITEM ? "acabaram os blocos de torre" : "o bloco foi recusado (área protegida?)");
		}
		this.placed.add(next);
		this.ticks = 0;
		this.save();
		return Status.WORKING;
	}

	/**
	 * Para de subir antes da altura desejada. Com algum bloco já posto, fica com o que tem (o jogador vê
	 * se alcança dali); sem nenhum, a torre falhou.
	 *
	 * @param reason o motivo, para o log
	 * @return READY ou FAILED
	 */
	private Status stopClimbing(String reason) {
		JnpcPlayer jnpc = this.brain.jnpc();
		jnpc.setJumping(false);
		if (this.placed.isEmpty()) {
			return this.fail(reason);
		}
		IStillHere.LOGGER.info("JNPC of {} stopped the pillar at {} block(s): {}", jnpc.getPlainTextName(), this.placed.size(), reason);
		this.wantedHeight = this.placed.size();
		this.state = State.READY;
		return jnpc.onGround() ? Status.READY : Status.WORKING;
	}

	/**
	 * Descendo: espera o JNPC pisar no bloco de cima da torre e o quebra (caminho normal: o bloco cai
	 * na bolsa; se era do inventário, repay o passa de volta para lá). Repete até o chão.
	 *
	 * <p>ARMADILHA: com a bolsa totalmente cheia, o bloco quebrado cai no chão (é a regra da bolsa).
	 * Os jogadores descem antes de a bolsa encher de vez, mas um tronco grande pode lotá-la no último golpe.
	 *
	 * @return WORKING ou DONE
	 */
	private Status tickDescending() {
		JnpcPlayer jnpc = this.brain.jnpc();
		BlockBreaker breaker = this.brain.breaker();
		if (this.breakingTop) {
			if (breaker.isBusy()) {
				return Status.WORKING;
			}
			this.breakingTop = false;
			BlockPos top = this.placed.getLast();
			if (jnpc.level().getBlockState(top).isAir()) {
				if (this.breakingItem != null) {
					repay(jnpc, this.breakingItem);
				}
				this.placed.removeLast();
				this.save();
				this.ticks = 0;
			} else {
				// Não quebrou (luta, recusa): desfaz o resto na hora, para não deixar torre no mundo.
				IStillHere.LOGGER.info("JNPC of {} could not break pillar block at {} ({}): removing the rest directly",
						jnpc.getPlainTextName(), top.toShortString(), breaker.problem());
				this.removeAll();
				return Status.DONE;
			}
		}
		if (this.placed.isEmpty()) {
			this.finishDescent();
			return Status.DONE;
		}
		BlockPos top = this.placed.getLast();
		// Espera assentar em cima do bloco (depois de quebrar o de cima, o JNPC cai um bloco).
		boolean standing = jnpc.onGround() && jnpc.blockPosition().equals(top.above());
		if (!standing && ++this.ticks < SETTLE_TIMEOUT_TICKS) {
			return Status.WORKING;
		}
		if (!standing && !this.isOverColumn()) {
			this.removeAll(); // empurrado para fora da torre: desfaz o resto
			return Status.DONE;
		}
		// Anota o item ANTES de quebrar: depois o bloco já virou ar.
		this.breakingItem = jnpc.level().getBlockState(top).getBlock().asItem();
		if (!breaker.start(top)) {
			IStillHere.LOGGER.info("JNPC of {} could not start breaking pillar block at {} ({}): removing the rest directly",
					jnpc.getPlainTextName(), top.toShortString(), breaker.problem());
			this.removeAll();
			return Status.DONE;
		}
		this.breakingTop = true;
		return Status.WORKING;
	}

	/** Torre desmontada pelo caminho normal: volta ao estado sem torre. */
	private void finishDescent() {
		IStillHere.LOGGER.info("JNPC of {} took the pillar at {} down", this.brain.jnpc().getPlainTextName(), this.column.toShortString());
		this.reset();
	}

	/**
	 * A torre falhou: desfaz o que foi posto e anota o motivo.
	 *
	 * @param reason o motivo
	 * @return FAILED
	 */
	private Status fail(String reason) {
		this.problem = reason;
		IStillHere.LOGGER.info("JNPC of {} pillar failed at {}: {}", this.brain.jnpc().getPlainTextName(), this.column.toShortString(), reason);
		this.removeAll();
		return Status.FAILED;
	}

	/**
	 * Desfaz a torre NA HORA (casos anormais: luta, fuga, troca de tarefa, saída do mundo, troca de
	 * dimensão). Ver o cabeçalho do arquivo. Não faz nada sem torre.
	 *
	 * @param reason o motivo, para o log
	 */
	public void abort(String reason) {
		if (this.state == State.IDLE) {
			return;
		}
		IStillHere.LOGGER.info("JNPC of {} pillar at {} undone ({} block(s)): {}", this.brain.jnpc().getPlainTextName(),
				this.column.toShortString(), this.placed.size(), reason);
		this.brain.navigator().stop();
		this.removeAll();
	}

	/**
	 * Tira do mundo, de cima para baixo, os blocos da torre que ainda estão lá, devolve-os à bolsa e
	 * põe o JNPC no pé da torre, se ele estava em cima dela. Depois volta ao estado sem torre.
	 */
	private void removeAll() {
		JnpcPlayer jnpc = this.brain.jnpc();
		boolean wasOnTop = !this.placed.isEmpty() && this.isOverColumn() && jnpc.getY() > this.column.getY();
		for (int i = this.placed.size() - 1; i >= 0; i--) {
			takeBack(jnpc, jnpc.level(), this.placed.get(i));
		}
		if (wasOnTop) {
			dropToGround(jnpc, this.column);
		}
		jnpc.setJumping(false);
		this.reset();
	}

	/** Volta ao estado "sem torre", limpa a lista gravada na ficha e a dívida com o inventário. */
	private void reset() {
		boolean hadBlocks = !this.placed.isEmpty();
		this.placed.clear();
		this.breakingItem = null;
		clearBorrowed(this.brain.jnpc());
		this.state = State.IDLE;
		this.owner = null;
		this.breakingTop = false;
		if (hadBlocks) {
			this.save();
		}
	}

	/**
	 * Depois de um crash: desfaz a torre que ficou no mundo (lista da ficha). Chamado pelo JnpcManager
	 * logo depois de o JNPC renascer. Só mexe em blocos que ainda são de torre (tag) na dimensão do
	 * JNPC.
	 *
	 * @param blocks os blocos gravados na ficha (vazia quase sempre)
	 */
	public void undoAfterCrash(List<GlobalPos> blocks) {
		if (blocks.isEmpty()) {
			return;
		}
		JnpcPlayer jnpc = this.brain.jnpc();
		ServerLevel level = jnpc.level();
		BlockPos lowest = null;
		for (int i = blocks.size() - 1; i >= 0; i--) {
			GlobalPos global = blocks.get(i);
			if (global.dimension() != level.dimension()) {
				continue;
			}
			takeBack(jnpc, level, global.pos());
			if (lowest == null || global.pos().getY() < lowest.getY()) {
				lowest = global.pos();
			}
		}
		if (lowest != null && jnpc.getBlockX() == lowest.getX() && jnpc.getBlockZ() == lowest.getZ() && jnpc.getY() > lowest.getY()) {
			dropToGround(jnpc, lowest);
		}
		clearBorrowed(jnpc);
		IStillHere.LOGGER.info("JNPC of {} undid a pillar of {} block(s) left by a crash", jnpc.getPlainTextName(), blocks.size());
		JnpcManager.savePillarBlocks(jnpc, List.of());
	}

	/**
	 * Tira um bloco de torre do mundo direto (sem animação) e o devolve para onde saiu: à bolsa e, se
	 * era do inventário, de lá para o inventário (repay). O que não couber cai no chão ali mesmo (nunca
	 * some). Um bloco que já não é de torre (alguém trocou) fica.
	 *
	 * @param jnpc  o JNPC
	 * @param level o mundo
	 * @param pos   o bloco
	 */
	private static void takeBack(JnpcPlayer jnpc, ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		ItemStack item = new ItemStack(state.getBlock().asItem());
		if (state.isAir() || !item.is(PILLAR_BLOCKS)) {
			return;
		}
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		Item kind = item.getItem();
		ExpeditionBag.insert(jnpc, item);
		if (!item.isEmpty()) {
			Block.popResource(level, pos, item);
		}
		repay(jnpc, kind);
	}

	/**
	 * Põe o JNPC no pé da torre (o lugar dos pés no chão), parado e sem altura de queda.
	 *
	 * @param jnpc o JNPC
	 * @param feet o pé da torre
	 */
	private static void dropToGround(JnpcPlayer jnpc, BlockPos feet) {
		// snapTo (e não teleportTo): o teleporte do jogador espera a confirmação de um cliente, que o
		// JNPC não tem.
		jnpc.snapTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
		jnpc.setDeltaMovement(Vec3.ZERO);
		jnpc.resetFallDistance();
	}

	/** @return {@code true} se o JNPC está em cima da coluna (mesmo x e z) */
	private boolean isOverColumn() {
		JnpcPlayer jnpc = this.brain.jnpc();
		return jnpc.getBlockX() == this.column.getX() && jnpc.getBlockZ() == this.column.getZ();
	}

	/** @return {@code true} se o JNPC está em pé no topo da torre */
	private boolean isOnTop() {
		JnpcPlayer jnpc = this.brain.jnpc();
		return this.isOverColumn() && jnpc.getBlockY() == this.column.getY() + this.placed.size();
	}

	/** Grava na ficha a lista atual dos blocos (para desfazer a torre depois de um crash). */
	private void save() {
		JnpcPlayer jnpc = this.brain.jnpc();
		List<GlobalPos> blocks = new ArrayList<>(this.placed.size());
		for (BlockPos pos : this.placed) {
			blocks.add(GlobalPos.of(jnpc.level().dimension(), pos));
		}
		JnpcManager.savePillarBlocks(jnpc, blocks);
	}
}
