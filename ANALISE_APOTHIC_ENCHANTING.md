# Apothic Enchanting e o JNPC

Análise pedida no `ANALISES_PENDENTES.md` ("Preciso de uma lista com esses encantamentos e como eles se comportam"). Lida no jar `ApothicEnchanting-26.1.2-2.0.0` (pasta `run/mods`) e nos valores do servidor de teste (`/apoth dump_enchantment_info`), em 2026-12-07. **Nada foi mudado no código por causa desta lista**: ela serve para você decidir o que vale tratar.

## Como ler

- **Ao vivo:** o JNPC perto de um jogador, como entidade de verdade. Ele quebra blocos, luta e toma dano pelos caminhos normais do jogo, então quase tudo que um encantamento faz para um jogador também acontece com ele.
- **Longe:** o JNPC é só dados e o resultado é calculado (`FarWork`, `FarCombat`, `FarClock`). Essas contas usam as regras do jogo (atributos, loot tables, `EnchantmentHelper`), mas **não disparam os eventos do NeoForge** que o Apothic Enchanting usa para os efeitos novos. Então efeito por evento **não conta longe**.
- Conferido no jar: os efeitos novos ficam em `ApothEnchEvents`, ligados aos eventos `BreakBlockEvent`, `BlockDropsEvent`, `LivingDropsEvent`, `LivingHealEvent`, `LivingDamageEvent`, `LivingShieldBlockEvent` e `PlayerEvent.BreakSpeed`.

## 1. Encantamentos do jogo com nível maior

O Apothic Enchanting não muda o que estes encantamentos fazem, só deixa chegar mais alto. Como o mod faz as contas pelas regras do jogo, **o nível novo já vale ao vivo e longe**, sem mudança.

| Encantamento | Nível máximo (jogo → Apothic) | JNPC ao vivo | JNPC longe |
|---|---|---|---|
| Inquebrável | 3 → 8 | vale (desgaste pelo jogo) | vale (`hurtAndBreak` aplica o Inquebrável) |
| Eficiência | 5 → 9 | vale | vale (`FarWork.digTicks` soma o atributo) |
| Fortuna | 3 → 8 | vale | vale (loot table do bloco com a ferramenta) |
| Pilhagem | 3 → 8 | vale | vale (loot table do monstro) |
| Afiação, Julgamento, Ruína dos Artrópodes | 5 → 9 a 10 | vale | vale (`EnchantmentHelper.modifyDamage`) |
| Proteção e as proteções específicas | 4 → 8 a 11 | vale | vale (`getDamageProtection`) |
| Força (arco) | 5 → 9 | vale | vale (conta da flecha) |
| Carga Rápida (besta) | 3 → 5 | vale | vale (`getChargeDuration`) |
| Remendo | 1 | **não repara** | não repara |
| Infinidade | 1 | vale | vale (`processAmmoUse`) |

- **Remendo:** repara com orbes de XP, e o JNPC não pega XP (o XP vai para um jogador real perto, decisão da Fase 5). Por isso o Remendo não age no JNPC. Se quiser, dá para mudar isso, mas o XP é do jogador.
- **Toque Suave, Afinidade Aquática, Encantamentos de botas** e os demais do jogo: sem mudança de comportamento.

## 2. Encantamentos novos do Apothic Enchanting

| Encantamento (nome no jogo) | Em quê | O que faz | JNPC ao vivo | JNPC longe | Observação |
|---|---|---|---|---|---|
| **Fervor do Minerador** (Miner's Fervor) I–V | picareta e ferramentas de minerar | mineração muito rápida, nunca instantânea | **vale** (evento de velocidade de quebra) | **não conta** (a conta longe usa a velocidade da ferramenta e a Eficiência) | longe ele mineraria mais devagar do que ao vivo |
| **Dádiva da Terra** (Boon of the Earth) I–V | picareta | ao quebrar pedra, chance de dar minério (1,5% por nível) | **vale** (evento dos drops do bloco) | **não conta** | longe sem os minérios extras |
| **Motosserra** (Chainsaw) | machado | quebrar um tronco derruba a árvore inteira, aos poucos; não age agachado | **age** (o JNPC nunca se agacha) | não conta | ⚠️ pode atrapalhar o corte de árvore da patrulha (a lógica do JNPC conta tronco a tronco e replanta). **Não testado.** Dá para o JNPC evitar machado com Motosserra ou ficar "agachado" ao cortar |
| **Pés Firmes** (Stable Footing) | botas | tira a lentidão de minerar no ar | vale (no topo da torre de blocos) | não conta (longe o JNPC está "de pé no chão") | sem efeito prático |
| **Saqueador** (Scavenger) I–III | espada | monstro morto pode sortear os drops duas vezes (2,5% por nível) | **vale** | **não conta** | longe, um pouco menos despojos |
| **Conhecimento das Eras** (Knowledge of the Ages) I–III | espada | os drops do inimigo viram XP | **age**: os drops viram orbes de XP, e o JNPC não pega XP | **não conta** (os drops vão para a bolsa) | ⚠️ ao vivo a bolsa não recebe os drops e o XP fica no chão para um jogador perto |
| **Remendo Vital** (Life-Mending) I–III | qualquer item com durabilidade | a cura recebida vira reparo dos itens | **age**: a cura do JNPC (comer, regenerar) repara e **ele cura menos** | não conta (a vida longe é calculada) | ⚠️ ao vivo ele pode precisar comer mais |
| **Fúria do Berserker** (Berserker's Fury) I–III | peitoral | ao tomar dano, gasta vida e ganha força e velocidade (espera de 45 s) | **age** (evento de dano) | não conta | ao vivo o gasto de vida pode pesar com pouca vida |
| **Espinhos Gelados** (Icy Thorns) I–V | peitoral | deixa lento quem o ataca | vale | não conta | |
| **Rebote** (Rebounding) I–V | peitoral e calças | empurra para longe quem ataca de perto | vale | não conta | |
| **Defesas Refletoras** (Reflective Defenses) I–VII | escudo | ataque bloqueado pode ferir o atacante | vale (o JNPC usa escudo) | não conta (longe não há escudo) | |
| **Pancada de Escudo** (Shield Bash) I–VII | escudo | mais dano ao bater com o escudo | não usa (o JNPC não ataca com escudo) | não usa | |
| **Crescendo de Virotes** (Crescendo of Bolts) I–V | besta | mais tiros por carga | vale | **não conta** (conta conservadora, como Rajada) | |
| **Aljava Infinita** (Endless Quiver) | arco | flechas infinitas (como Infinidade, para todas) | vale | **vale** (`processAmmoUse`) | |
| **Bênção da Natureza** (Nature's Blessing) | enxada | enxada como farinha de osso | não usa (o JNPC não usa a enxada assim) | não usa | |
| **Tentação** (Tempting) | enxada | atrai animais de fazenda | só se o JNPC estiver com a enxada na mão | não usa | pode puxar animais na caça; sem efeito conhecido |
| **Aberração Cromática**, **Exploração de Trabalhador**, **Soro de Crescimento** | tesoura | lã de cor aleatória, lã em dobro com dano, lã volta na hora | não usa (o JNPC não tosquia) | não usa | |
| **Infusão** | — | só um marcador de receita | — | — | |

Golpe Montado, Perdição dos Illagers, Aversão Oculta e Pesca com Lança aparecem só no arquivo de tradução do mod: não existem como encantamento nesta versão (o servidor não os lista).

## 3. Resumo para decidir

1. **Contar longe os efeitos por evento** (Fervor do Minerador, Dádiva da Terra, Saqueador, Crescendo de Virotes)? Hoje longe rende um pouco menos que ao vivo com esses encantamentos. Contar exige ler os números do encantamento e repetir o efeito na conta, um por um (o mod não oferece uma forma geral).
2. **Motosserra:** deixar como está e testar, fazer o JNPC "se agachar" ao cortar árvores (a Motosserra não age) ou fazer o JNPC evitar machados com ela?
3. **Conhecimento das Eras:** ao vivo os drops viram XP que o JNPC não pega. Deixar (o XP vai para um jogador perto) ou fazer o JNPC evitar essa espada?
4. **Remendo Vital:** ao vivo a cura vira reparo e o JNPC fica com menos vida. Deixar?
5. **Remendo:** continua sem efeito no JNPC (ele não pega XP). Deixar?
