/*
 * HuntTarget.java: o ALVO da tarefa "caçar" (Fase 3, etapa 7c): quais animais o JNPC procura.
 *
 * Três formas, vindas do livro (TaskParser) ou do arquivo de apelidos (HuntTargetAliases):
 *  - nenhum alvo ("caçar"): qualquer animal caçável (ANY);
 *  - uma espécie ("caçar vaca" → minecraft:cow): só aquele tipo de entidade;
 *  - uma tag de entidades ("caçar #c:animals"): os tipos da tag.
 *
 * ARMADILHA: o alvo só ESTREITA a escolha. Quem decide se um animal pode ser caçado continua sendo o
 * HuntRules (tag jnpc_huntable, protegidos, cercado, população mínima): "caçar #c:animals" nunca
 * caça um lobo domesticado nem um animal fora da jnpc_huntable.
 *
 * CONEXÕES: guardado em JnpcTask.Hunt; usado pelo HuntWork (pacote ai) para filtrar os animais.
 */
package dev.istillhere.task;

import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.jetbrains.annotations.Nullable;

/**
 * Quais animais a tarefa "caçar" procura.
 *
 * @param tag  a tag de entidades do alvo, ou {@code null}
 * @param type a espécie do alvo, ou {@code null}
 */
public record HuntTarget(@Nullable TagKey<EntityType<?>> tag, @Nullable EntityType<?> type) {

	/** Sem alvo: qualquer animal (o HuntRules ainda exige a tag jnpc_huntable). */
	public static final HuntTarget ANY = new HuntTarget(null, null);

	/**
	 * Diz se a entidade é do alvo.
	 *
	 * @param entity a entidade
	 * @return {@code true} se combina (sempre, para ANY)
	 */
	public boolean matches(Entity entity) {
		if (this.tag != null) {
			return entity.is(this.tag); // "is": a entidade é de um tipo que está na tag
		}
		return this.type == null || entity.getType() == this.type;
	}
}
