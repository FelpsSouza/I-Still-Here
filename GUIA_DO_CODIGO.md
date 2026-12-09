# Guia do Código — I Still Here (NeoForge 26.1.2)

Atualizado no **fechamento da Fase 4 em NeoForge** (2026-12-06). Fases 1 a 3: livro To Do List, patrulhar, seguir com portais,
viagem para casa, combate, poções, fuga de pillagers, Mau Presságio, configuração do host, a fome real, a bolsa de
expedição, quebrar blocos, minerar e coletar, o Baú de Expedição (com baús temporários), colheita e árvores na
patrulha (com a torre de blocos), a caça e as falas do JNPC em datapack.
Fase 4: a **simulação longe** (o JNPC sem jogador real por perto vira "só dados"): o perigo da área, as lutas
esperadas, a morte e a punição, o rendimento da tarefa longe, a viagem para casa com fome, risco e encontro no
caminho, o Baú de Expedição longe e o arco ou a besta.

O mod está sendo **reconstruído em NeoForge 26.1.2**, fase por fase. A versão anterior (Fabric 1.21.11, Fases 1 a 3)
e o guia dela continuam na tag `v0.3.0-mc1.21.11`: `git show v0.3.0-mc1.21.11:GUIA_DO_CODIGO.md`.

Este guia é o mapa do código. Para as regras de design, veja o `DESIGN.md`.

---

## 1. Arquivos e pastas

### Raiz do projeto

| Arquivo | Para que serve |
|---|---|
| `build.gradle` | Receita de build (veio do MDK oficial do NeoForge 26.1.2). Define as execuções de teste (`runServer`, `runClient`, `runClientAlice`, `runClientBob`, `runClientWatcher`) e liga o teclado ao console do servidor. |
| `gradle.properties` | **Versões** (Minecraft 26.1.2, NeoForge 26.1.2.130) e dados do mod: id, nome, licença, versão, pacote. |
| `settings.gradle` | Nome do projeto e onde o Gradle busca plugins. |
| `gradle/gradle-daemon-jvm.properties` | Diz ao Gradle para rodar com **Java 25** (exigido pela 26.1.2). Não é preciso definir `JAVA_HOME`. |
| `gradlew` / `gradlew.bat` | Rodam o Gradle sem instalar nada (`./gradlew build`). |
| `LICENSE` | Licença (CC0, herdada do template antigo). **Troque pela licença que você quiser** (e o `mod_license` do `gradle.properties` junto). |
| `DESIGN.md` / `CLAUDE.md` / `PROXIMOS_PASSOS.md` | Design, instruções do projeto e notas de passagem entre conversas. |
| `FUNCIONALIDADES.md` | Tudo o que o JNPC faz hoje e o que está planejado, em forma de roteiro para a demonstração final com o Watcher. Atualizar a cada etapa. |
| `HISTORICO.md` | Problemas encontrados desde a Fase 1, com causa, solução e lição, para estudo. Atualizar a cada etapa. |

### Pastas de teste (fora do git)

| Pasta | Para que serve |
|---|---|
| `run/` | Servidor de teste: mundo, `eula.txt`, `server.properties` (`online-mode=false`, `spawn-protection=0`). |
| `run/client/`, `run/alice/`, `run/bob/` | Pastas dos clientes de teste (uma por cliente, para dois clientes abertos não brigarem pelos mesmos arquivos). |
| `run-fabric-1.21.11/` | A pasta de testes da versão Fabric, guardada. **Não abra esse mundo na 26.1.2**: ele seria convertido sem volta. |

### `src/main/templates` e `src/main/resources`

| Arquivo | Para que serve |
|---|---|
| `templates/META-INF/neoforge.mods.toml` | "RG" do mod para o NeoForge (substitui o `fabric.mod.json`). É um modelo: os valores vêm do `gradle.properties` no build. Declara os mixins. **Armadilha:** não escreva cifrão + chaves nos comentários dele (o build tenta substituir e falha). |
| `resources/META-INF/accesstransformer.cfg` | **Access transformer**: torna públicos campos privados do jogo: `authenticatedProfile` (do login) e, na Fase 4, `exhaustionLevel` e `tickTimer` da fome (`FoodData`), que o relógio longe lê e grava. O NeoForge o acha sozinho nesse caminho. |
| `resources/i_still_here.mixins.json` | Lista os mixins do mod. **Todo mixin novo precisa entrar aqui**, senão é ignorado. `defaultRequire: 1` = se um mixin não encaixar no jogo, o jogo para com erro (melhor que falhar em silêncio). |
| `resources/data/i_still_here/recipe/to_do_list.json` | Receita do livro To Do List: livro + pena + carne (tag `animal_meat`), sem forma, cabe na grade 2x2. |
| `resources/data/i_still_here/tags/item/animal_meat.json` | Tag "carne de animal": junta as tags `c:foods/raw_meat` e `c:foods/cooked_meat` (carnes de outros mods entram sozinhas). |
| `resources/data/i_still_here/tags/entity_type/jnpc_flee_from.json` | Tag dos mobs dos quais o JNPC foge: `#minecraft:illager` + ravager (a bruxa fica fora) e, desde 2026-12-08, a górgona e o ciclope do Ice and Fire (opcionais). O host muda por datapack. |
| `resources/data/i_still_here/tags/entity_type/jnpc_long_sight_targets.json` | Mobs que o JNPC nota de longe e ataca primeiro (`JnpcCombat.LONG_SIGHT_TARGETS`): ghast e blaze. Ele tenta chegar perto para atirar melhor; sem caminho, atira em parábola. |
| `resources/data/i_still_here/tags/entity_type/jnpc_avoid_gaze.json` | Mobs para cujo rosto o JNPC não olha (`GazeGuard.AVOID_GAZE`): a górgona do Ice and Fire (opcional). |
| `resources/data/i_still_here/tags/entity_type/jnpc_rush_targets.json` | Mobs que o JNPC ataca correndo até eles, só de espada, quando o miram (`JnpcCombat.RUSH_TARGETS`): a cocatriz do Ice and Fire (opcional). |
| `resources/data/i_still_here/tags/entity_type/jnpc_sprint_jump_from.json` | Mobs dos quais o JNPC foge correndo e pulando (`RaiderAvoidance.SPRINT_JUMP_FROM`): o ciclope do Ice and Fire (opcional). |
| `resources/data/i_still_here/tags/entity_type/jnpc_ranged_priority.json` | Mobs contra os quais o JNPC prefere arco ou besta (`JnpcCombat.RANGED_PRIORITY`): blaze, esqueleto wither, ghast. Perto demais, ele recua para atirar; sem arma de longe, luta normal. |
| `resources/data/i_still_here/tags/potion/jnpc_blocked.json` | Tag das poções que o JNPC nunca joga (vazia por padrão). O host acrescenta por datapack. |
| `resources/data/i_still_here/tags/block/jnpc_crops.json`, `jnpc_tall_plants.json`, `jnpc_stem_fruits.json` | Plantas que a patrulha colhe: plantações por idade (trigo, cenoura, batata, beterraba, verruga do Nether), plantas altas cortadas a partir do 2º bloco (cana, bambu, cacto) e frutos de caule (melão, abóbora, só quando presos a um caule). O host muda por datapack. |
| `resources/data/i_still_here/tags/block/jnpc_extra_plants.json`, `jnpc_pickable_plants.json` | Plantas extras, colhidas por último e sem replantio: quebradas (cacau maduro; flor-tocha e jarro só em terra arada) e colhidas com o botão direito (frutas doces e brilhantes, a planta fica). O host muda por datapack. |
| `resources/data/i_still_here/tags/block/jnpc_food_plants.json` | Quais dessas plantas dão comida: com o JNPC sem comida, elas vêm primeiro na colheita. |
| `resources/data/i_still_here/tags/item/jnpc_inedible.json` | Comidas que o JNPC nunca come (maçã dourada, carne podre, olho de aranha...). |
| `resources/data/i_still_here/jnpc_targets/default.json` | Apelidos de minerar/coletar ("carvão" → `#c:ores/coal`, "madeira" → `#minecraft:logs`...). |
| `resources/data/i_still_here/jnpc_messages/default.json` | **Falas do JNPC** no chat, por motivo (`starvation`, `full_bag_leave`, `follow_going_home`, `follow_cannot_go`, `inactivity`). O host soma frases com arquivos em `data/<namespace>/jnpc_messages/` ou troca as do mod com `"replace": true`; `{nick}` vira o nome. Lidas pelo `JnpcMessages`. |
| `resources/data/i_still_here/tags/item/jnpc_no_square_replant.json` | Mudas que **nunca são plantadas em 2x2** (padrão: muda de pinheiro, porque o pinheiro gigante espalha podzol). |
| `resources/data/i_still_here/tags/item/jnpc_pillar_blocks.json` | Itens que o JNPC pode usar para montar a **torre de blocos** (terra, pedregulho, pedregulho de ardósia, netherrack, pedra-negra, pedra do End e, desde a Fase 5, `#minecraft:planks`, pedra, deepslate, andesito, diorito e granito). Saem da bolsa e, se ela não tiver, do inventário; cada um volta para onde saiu. Exemplo de datapack para somar blocos no `README.md`. |
| `resources/data/i_still_here/tags/item/jnpc_tool_containers.json` | Itens que contam como **cinto de ferramentas**: o JNPC pega emprestadas as ferramentas guardadas neles (padrão: `toolbelt:belt`, opcional). |
| `resources/data/i_still_here/jnpc_hunt_targets/default.json` | Apelidos de animais da tarefa "caçar" ("vaca" → `minecraft:cow`, "animais" → `#i_still_here:jnpc_huntable`...). |
| `resources/data/i_still_here/tags/block/jnpc_hand_breakable.json` | Blocos que o JNPC também quebra com a mão (tronco, terra, folhas, plantas), quando não tem ferramenta melhor. |
| `resources/data/i_still_here/tags/block/jnpc_tree_soil.json` | **Solo de árvore**: blocos onde uma base de tronco conta como árvore natural e onde a muda pode ser plantada (padrão `#minecraft:substrate_overworld`, que inclui o podzol do pinheiro gigante). |
| `resources/data/i_still_here/tags/block/jnpc_diggable.json` | Blocos que podem ser "blocos de acesso" (pedras-base, terra, netherrack...): os únicos que o JNPC quebra para alcançar um veio escondido. |
| `resources/data/i_still_here/tags/entity_type/jnpc_huntable.json` | Animais caçáveis (vaca, porco, galinha, ovelha, coelho, coguvaca). |
| `resources/data/i_still_here/tags/entity_type/jnpc_hunt_unavailable.json` | Mobs que o livro recusa com "não é possível caçar ... no momento" (padrão: Phantom). |
| `resources/data/i_still_here/tags/entity_type/jnpc_risk_ignored.json` | Monstros que **não** contam no perigo da área (Fase 4): chefes e o Warden (Wither, Dragão, Warden, Guardião Ancião). |
| `resources/data/i_still_here/tags/worldgen/structure/jnpc_dragon_areas.json` | **Áreas de dragão** (estruturas): ninhos e cavernas de dragão do Ice and Fire (entradas opcionais). Os lugares da área de perigo que caem na planta dessas estruturas viram a "parte dragão" do perfil (`DangerProfile.dragonShare`); `DangerProfile.dragonAreas` guarda a parte de cada estrutura. Longe, há lutas contra dragão (`risk.dragon_encounters_per_hour`) com a mesma conta de dano dos outros monstros, usando o dragão de `jnpc_dragons`. |
| `resources/data/i_still_here/jnpc_dragons/*.json` | **Dragões por estrutura** (Fase 5): para cada ninho ou caverna, o mob (`entity`), o NBT de idade e cor (`AgeTicks`, `Variant`), a loot table do corpo e quantas vezes ela é sorteada (`rolls`, como o jogador que colhe o corpo várias vezes) e itens extras (o coração). Lido por `DragonRules`. |
| `resources/data/i_still_here/tags/entity_type/jnpc_risk_own_rules.json` | Monstros com regras próprias de criação (slime, blaze, ghast, cubo de magma, piglins, hoglin): o perigo os confere com as regras normais do jogo, sem a conta de luz. |
| `resources/data/i_still_here/tags/entity_type/jnpc_unknown_lands_mobs.json` | Monstros das "terras desconhecidas" (área que não pôde ser olhada): zumbi, esqueleto, aranha e creeper. |
| `resources/data/i_still_here/tags/block/jnpc_chest_refused.json` | Tag dos blocos com inventário que **não** servem de Baú de Expedição (fornalhas, funil, suporte de poções, ejetor, compostor, estantes...). O host muda por datapack. |
| `resources/data/i_still_here/tags/block/jnpc_expedition_blocks.json` | Blocos que a **expedição** recolhe no lugar (padrão: troncos e minérios `#c:ores`). |
| `resources/data/i_still_here/tags/worldgen/biome/jnpc_expedition_ignored.json`, `.../structure/jnpc_expedition_ignored.json` | Biomas e estruturas que nunca viram lugar de expedição (padrão: `the_void` e a dimensão de armazenamento do AE2). |

### `src/main/java/dev/istillhere`

Comece a leitura por `IStillHere.java` (liga tudo), depois `jnpc/JnpcManager.java` (nascer e sumir) e `ai/JnpcBrain.java` (o que o JNPC faz a cada tick).

**Raiz, configuração, comandos e rede**

| Arquivo | Papel |
|---|---|
| `IStillHere.java` | **Classe `@Mod` (entrada do mod).** Registra a config e os attachments e liga todos os eventos. Comece a leitura por aqui. |
| `config/IStillHereConfig.java` | **A configuração do host** (`config/i_still_here-server.toml`): todas as chaves das áreas `follow`, `potions`, `patrol`, `raids`, `hunger`, `gather`, `far` e `risk` (as duas últimas da Fase 4), mais `combat`, `hunt`, `balance` e `radar` (Fase 5), com padrão, limites e comentário. |
| `command/IStillHereCommand.java` | Comandos `/istillhere` (e a forma curta `/ish`, a mesma árvore registrada com dois nomes) `list`, `clear` e `debug ...` (tools, tp, walk, restart, hunger, speed, starve, bag, depositfail, fillbag, overflow, break, setchest, huntcheck, pillarblocks, na Fase 4 farclock, risk e combat, e na Fase 5 bagitem e worktime; só OP). |
| `command/ConfigCommand.java` | `/istillhere <área> [chave] [valor]`: mostra e muda a configuração, validando e gravando no arquivo. |
| `network/ModNetwork.java` | Canal de rede obrigatório: é o que impede um cliente sem o mod de entrar. |

**`jnpc/`: o jogador falso**

| Arquivo | Papel |
|---|---|
| `jnpc/JnpcManager.java` | **O gerente.** Cria e remove JNPCs, mantém a lista salva em dia, faz a **viagem para casa** e a **viagem de depósito** (sumir, esperar, reaparecer), as saídas por fome e por bolsa cheia, a morte (`requestDeath`) e grava os relógios na ficha. Ao reaparecer, aplica o tempo passado longe (`FarClock.catchUp`). |
| `jnpc/FarSimulation.java` | **A fronteira perto/longe** (Fase 4): a cada 1 s tira do mundo o JNPC sem jogador real na distância de simulação (vira "só dados") e o traz de volta quando alguém chega perto, na hora prevista do fim ou no meio da viagem para casa (no chão seguro mais perto do ponto do caminho). No login do jogador com o JNPC longe, aplica o cálculo direto no jogador. |
| `jnpc/FarClock.java` | **O relógio longe**: calcula de uma vez, "por eventos", o que o tempo longe fez com a fome (comer, vida, "sem comida", bolsa cheia, viagem) e chama as lutas (`FarCombat`) e o rendimento (`FarWork`). Também prevê quando a sessão longe acaba. |
| `jnpc/DangerScanner.java` | **O perigo da área**: na saída para longe, olha a área da tarefa uma vez e anota a chance de cada monstro de dia e de noite, com as regras de criação do jogo (bioma, estrutura, luz). |
| `jnpc/FarCombat.java` | **As lutas esperadas** (na patrulha pacífica, multiplicadas por `risk.pacific_encounter_multiplier`): plano de luta por monstro (golpes, dano tomado, desgaste, XP; espada ou arco, o que tomar menos dano), sorteio repetível das lutas e, no fim, desgaste, flechas, drops e XP aplicados de verdade. Também "terras desconhecidas". |
| `jnpc/JnpcDeath.java` | **A morte e a punição**: perda de parte da bolsa e desgaste dos itens (regras diferentes com keepInventory ou mod de lápide), sem tela de morte; o jogador volta na base com um aviso. Com mod de lápide, `buryInGrave` faz o JNPC morrer de verdade para o mod criar a lápide (com keepInventory, só com os itens da bolsa). |
| `jnpc/WorkScanner.java` | Na saída para longe, anota o que a tarefa pode render: os blocos-alvo à mostra de minerar/coletar e os animais caçáveis (com as regras da caça). |
| `jnpc/DragonRules.java` | **Regras dos dragões** (Fase 5): lê a pasta `jnpc_dragons` do datapack e diz, para uma estrutura, qual dragão luta ali e o que ele deixa. Usado por `FarCombat`. |
| `jnpc/FarEvents.java` | **Eventos na conta longe** (Fase 5): dispara os eventos do NeoForge de velocidade de quebra, drops do bloco e drops do mob, como o jogo faria, para os efeitos de mods (Apothic Enchanting, gemas do Apotheosis) valerem longe. Põe a ferramenta ou a arma na mão principal só durante o evento. Também lê os tiros extras do Crescendo. |
| `jnpc/FarWork.java` | **O rendimento longe** por valor esperado: cada bloco ou animal anotado vira o sorteio da loot table real, com o tempo de trabalho e o freio anti-farm; bolsa cheia → `FarDeposit`. |
| `jnpc/WorkPace.java` | **Ritmo de trabalho do JNPC** (Fase 5, etapa 4): eficiência de 70% e rendimento decrescente a cada 3 h de sessão, com piso. Marca e apaga o começo da sessão (attachment `work_session_start`) e dá os multiplicadores ao `BlockBreaker`, ao `JnpcBrain` (caça) e ao `FarWork`. |
| `jnpc/ExtraWear.java` | **Desgaste a mais do JNPC** (Fase 5, anti-farm, config `balance.extra_wear`, padrão 15%). Ao vivo, guarda a fração de cada item e só aplica pontos inteiros; longe, a conta já sai arredondada para baixo. Desliga o mixin enquanto aplica o desgaste longe, para não cobrar duas vezes. |
| `jnpc/FarDeposit.java` | A ida ao Baú de Expedição no cálculo longe: tira a ida e volta do tempo de trabalho e guarda a bolsa de verdade (chunk do baú carregado só naquele instante). |
| `jnpc/JnpcPlayer.java` | O JNPC em si: um `ServerPlayer` (jogador falso). Roda a física só quando está "acordado" (com tarefa, luta ou fuga) e chama o cérebro a cada tick. |
| `jnpc/JnpcConnection.java` | A "conexão de mentira" do JNPC: canal embutido de teste, configurado como cliente NeoForge completo; descarta tudo o que o servidor manda. |
| `jnpc/JnpcFoodData.java` | A barra de fome do JNPC: a do jogo (gasta e regenera), com um piso em `hunger.starving_level` para ele nunca morrer de fome. |
| `jnpc/ApothMobs.java` | **Elites e invasores do Apotheosis longe** (Fase 5): lê os dados do Apotheosis (elites, invasores, raridades, chances por nível de mundo) como JSON, lê o nível de mundo do dono pelo nome do attachment e põe os bônus na cópia do monstro que o `FarCombat` mede. Sem o Apotheosis, não faz nada. |
| `jnpc/JnpcMessages.java` | Lê as falas do JNPC dos arquivos `jnpc_messages` (reload listener, também no `/reload`) e sorteia uma frase por motivo. Motivo sem frase = o JNPC fica calado. |
| `jnpc/JnpcPresence.java` | **O JNPC "não está presente"** (Fase 5, etapa 6): nenhum Phantom por causa dele (evento `PlayerSpawnPhantomsEvent`) e a lista sem JNPCs usada pelos mixins do `/list` e do menu de servidores. |
| `jnpc/RadarExport.java` | **O radar** (ferramenta de debug, fora do jogo e do release): com `radar.enabled`, grava a cada `radar.interval_seconds` um retrato em JSON (`<mundo>/i_still_here/radar/radar.json`, troca atômica) com jogadores, JNPCs (ao vivo, longe ou viajando), bases, tarefas e fila; opções de privacidade (coordenadas deslocadas, nomes anônimos) e histórico em `history.jsonl`. A página que desenha é `tools/radar/radar.html`. |
| `jnpc/ActivityLog.java` | **Log de ações do radar:** as últimas 12 ações de cada JNPC, em português, só na memória (troca de ação pelo `JnpcBrain`, itens e mobs mortos pela `ExpeditionBag`, golpes pelo `CombatEvents`, comida pelo `JnpcHunger`, viagens e ida para longe pelo `JnpcManager`, resumo longe pelo `FarClock`, morte pelo `JnpcDeath`). Repetições seguidas com a mesma chave se juntam numa linha. |
| `jnpc/ExpeditionPlaces.java` | **Os lugares da expedição:** desbloqueio quando o jogador real pisa num bioma ou estrutura (a "foto": perigo, blocos, animais e baús, inclusive do Lootr), busca pelo texto do livro, lugar mais perto da base, sorteio das terras desconhecidas, dificuldade e recompensa, a ficha do trabalho e do perigo da linha "expedição", tempo de trabalho e login do dono no meio. |
| `jnpc/JnpcXpOrbs.java` | As orbes de XP ignoram o JNPC e vão para um jogador real próximo (senão ficariam girando em volta dele). `onPickupXp` cancela o XP que chega ao JNPC por ímãs de mods (Simple Magnets), que tocam a orbe direto. |

**`data/`: o que fica salvo**

| Arquivo | Papel |
|---|---|
| `data/JnpcRecord.java` | A "ficha" de um JNPC: perfil (UUID, nome, skin), aparência, hora de criação, linha atual do livro, a viagem (`TravelInfo`), os relógios do "sem comida" e da bolsa cheia, as árvores 2x2 reservadas, os blocos de uma torre em pé (para desfazê-la depois de um crash), a hora da próxima caça e, na Fase 4, a sessão longe: onde (`farPos`), desde quando (`farSince`), o fim previsto (`farEndsAt`), o perigo (`DangerProfile`) e o rendimento possível (`WorkProfile`). **Armadilha:** o codec já tem 16 campos, o máximo; dado novo entra num record aninhado (como o `TravelInfo`). |
| `data/TravelInfo.java` | A viagem para casa ou de depósito: hora da chegada, hora da partida, de onde partiu e quantos ticks dura. Campos soltos na ficha (fichas antigas continuam sendo lidas). |
| `data/DangerProfile.java` | O perigo da área gravado na ficha: cada monstro com a chance de dia, de noite e o tamanho do grupo (ou "desconhecido"). |
| `data/WorkProfile.java` | O que a tarefa pode render longe, gravado na ficha: os blocos-alvo e os animais caçáveis da área, com quantidades. |
| `data/ExpeditionPlace.java` | Um lugar desbloqueado (bioma ou estrutura): onde, quando, perigo, blocos, animais, baús e a hora em que os baús rendem de novo. |
| `data/ExpeditionState.java` | O andamento da expedição em curso (linha, lugar, destino, fase GOING/DONE/RETURNING, tempo trabalhado, se é às terras desconhecidas). Attachment `expedition_state` no `.dat`. |
| `data/ExpeditionCatalog.java` | **Catálogo do mundo** (SavedData `expedition_catalog.dat`): todos os lugares desbloqueados por qualquer jogador; é dele que as terras desconhecidas sorteiam o destino. |
| `data/PendingReplant.java` | Uma árvore 2x2 reservada: onde plantar as 4 mudas e de qual espécie (gravada na ficha até a bolsa ter as mudas; esquecida no login do jogador). |
| `data/JnpcSavedData.java` | A lista de fichas, salva em `world/data/i_still_here/jnpcs.dat`. Também a **fila de JNPCs** (Fase 5, etapa 5): fichas de quem deslogou com o limite cheio, em ordem de chegada. |
| `data/ModAttachments.java` | Os dados que o mod pendura no jogador (gravados no `.dat` dele): "livro já entregue", a bolsa de expedição, os avisos do JNPC ao jogador e a marca da última sessão longe já aplicada (`FAR_CLOCK_APPLIED`, contra cobrança dupla) a árvore em corte (`TREE_CUT`, ver `TreeCut`) e o começo da sessão de trabalho (`WORK_SESSION_START`, ver `WorkPace`). |

**`book/` e `task/`: o livro e as tarefas**

| Arquivo | Papel |
|---|---|
| `book/ToDoListBook.java` | O livro To Do List: entrega no primeiro login, jogador gravado no item, Baú de Expedição gravado no item, leitura das tarefas e avisos ao fechar o livro. `warnMissingExpeditionChest` avisa no chat (login e ao fechar o livro) quando há uma linha "expedição" sem Baú de Expedição. |
| `task/JnpcTask.java` | As tarefas que o livro pode ter (`Patrol`, `Follow`, `Gather`, `Hunt`), como dados. |
| `task/TaskParser.java` | Lê o texto do livro, linha por linha, e devolve as tarefas e os problemas (sem acento e sem diferença de maiúsculas; português ou inglês). |
| `task/TargetAliases.java` | Lê os apelidos de minerar/coletar (`data/<namespace>/jnpc_targets/*.json`, ex.: "carvão" → `#c:ores/coal`), ao abrir o mundo e no `/reload`. |
| `task/HuntTarget.java` | O alvo da tarefa "caçar": nenhum (qualquer animal caçável), uma espécie ou uma tag de entidades. |
| `task/HuntTargetAliases.java` | Lê os apelidos de animais (`data/<namespace>/jnpc_hunt_targets/*.json`, ex.: "vaca" → `minecraft:cow`). |

**`ai/`: o cérebro e os comportamentos**

| Arquivo | Papel |
|---|---|
| `ai/JnpcBrain.java` | **O cérebro.** Escolhe a tarefa pela ordem do livro e, a cada tick, roda na ordem: fome → fuga de pillagers → poções → combate → tarefa → quebra de bloco → borda de vila. Guarda os relógios da bolsa cheia e da caça. |
| `ai/JnpcBehavior.java` | O "contrato" de um comportamento (cada tarefa implementa `tick`, `describe` e `workload`). |
| `ai/Workload.java` | O "peso" da atividade (pesada, andar, esperando a caça, parado), que decide o custo de fome. |
| `ai/JnpcHunger.java` | **A fome** (etapa 1): cobra o custo da atividade, faz o JNPC comer (da comida que enche menos para a que enche mais; ferido, come antes para regenerar; em perigo, só abaixo de `hunger.danger_eat_health`, ver `JnpcBrain.isInDanger`) e percebe o "sem comida". |
| `ai/ContainerFood.java` | **Comida dentro de mochilas** (opção B, Fase 5, etapa 8): pela capability de item do NeoForge (`Capabilities.Item.ITEM`), acha e tira comida de dentro de qualquer item com inventário (mochilas de mods, caixa de shulker). Usada pelo `JnpcHunger` (ao vivo) e pelo `FarClock` (na conta longe, chave a partir de `CONTAINER_KEY_BASE`). Também lê os itens vestidos no Curios (capability `curios:item_handler` pelo nome; espaços a partir de `CURIOS_SLOT_BASE` = 1000). |
| `ai/StarvingBehavior.java` | O "sem comida": patrulha a base por `hunger.starving_patrol_time`, fica parado por `hunger.starving_idle_time` e sai do servidor de vez. |
| `ai/PatrolBehavior.java` | Patrulha: pontos aleatórios dentro do raio em volta da base; colhe, corta árvores e caça (só no modo ativo); bolsa cheia → baú ou modo bolsa cheia; evita áreas com pillager e vilas (com Mau Presságio). |
| `ai/FollowBehavior.java` | Seguir: anda atrás do alvo, atravessa o mesmo portal e desiste com aviso (End, `/tp`, logout, longe demais). |
| `ai/GatherBehavior.java` | **Minerar e coletar** (etapa 4): busca os blocos da tag num cubo em volta da base, sem túneis (com a exceção dos blocos de acesso), anda e quebra; bolsa cheia → baú e continua; acabou → baú e próxima linha. Também corta uma árvore da patrulha ("modo árvore"). |
| `ai/HuntBehavior.java` | A tarefa "caçar [alvo] [raio]" (etapa 7c): caça com as regras e o intervalo da patrulha, em qualquer modo; esperando o intervalo, passeia em volta da base (custo de fome `hunger.hunt_wait_cost`); bolsa cheia → guarda e continua; nenhum animal do alvo sobrando → guarda e segue para a próxima linha. |
| `ai/DepositBehavior.java` | O JNPC anda até o Baú de Expedição, guarda a bolsa e volta ao que fazia. Baú cheio, quebrado ou recusado → guarda em **baús temporários** ao lado (`OverflowChests.placeTemporary`); sem solução → próxima linha (ou modo bolsa cheia na patrulha). Baú na mesma dimensão a mais de `gather.chest_max_distance`: **viagem de depósito** (Fase 4): anda um pouco na direção dele, guarda com o clique normal e some pelo tempo de ida e volta. |
| `ai/TreeReplantBehavior.java` | Depois de cortar uma árvore na patrulha: quebra as folhas soltas que alcança (enxada ou mão; pela torre se estiverem altas) para ganhar mudas e replanta com a muda da espécie de folha mais quebrada no lugar do tronco. Sem muda, não replanta; árvore 2x2 com menos de 4 mudas vira uma reserva (`PendingReplant`). Depois volta à patrulha. |
| `ai/ReturnHomeBehavior.java` | Volta para casa: a pé se a base está perto; senão some longe dos jogadores e pede a viagem ao gerente. No fim de uma viagem encontrada no caminho (Fase 4), vai a pé até a base enquanto alguém o vê. |
| `ai/ExpeditionBehavior.java` | A linha "expedição": escolhe o lugar (o mais perto da base, ou o sorteado das terras desconhecidas), pede a viagem ao gerente, volta para casa quando o trabalho acaba e encerra a expedição na chegada (com o depósito da bolsa). |
| `ai/FarCatchUp.java` | A colheita e as árvores que a patrulha teria feito longe, aplicadas **de verdade** quando o JNPC volta ao mundo, em ritmo acelerado e sem o JNPC andar: plantas a `far.blocks_per_tick` por tick, árvores de `far.trees_per_tick` em `far.trees_per_tick` (cada bloco vai para a bolsa como se o jogador o quebrasse), e árvores com mais de `far.big_tree_blocks` blocos somem aos poucos (`far.big_tree_blocks_per_tick`), contra lag. |
| `ai/HomePoint.java` | A base: ponto de respawn (cama, âncora) ou spawn do mundo. |
| `ai/JnpcNavigator.java` | As "pernas": caminho calculado por um zumbi fantasma (nunca colocado no mundo) e as "teclas" de andar, pular e correr. Modo "correr + pular" (`enableSprintJump`) para fugas mais rápidas. |
| `ai/BlockBreaker.java` | **As "mãos"** (etapa 3): quebra um bloco pelo mesmo caminho do servidor para um jogador real (claims, proteção do spawn, loot table, desgaste), escolhendo a melhor ferramenta; folhas não pedidas só com enxada ou mão. |
| `ai/ToolContainers.java` | **Ferramentas do cinto** (ToolBelt e outros da tag `jnpc_tool_containers`): o `BlockBreaker` pergunta se há no cinto (inventário ou Curios) uma ferramenta mais rápida; ela sai do cinto para um espaço vazio, é usada e volta ao mesmo lugar (`returnBorrowed`, chamado pelo `JnpcBrain` e pelo `FarWork`). Lê e grava o componente `minecraft:container` direto, porque a capability do ToolBelt não grava no item. |
| `ai/BlockReach.java` | Contas de "alcançar um bloco" usadas por minerar/coletar, pela colheita e pela torre: face aberta, pontos de mira, linha de visão (`canSee`), onde ficar de pé para quebrar. |
| `ai/TrunkSpiral.java` | **A escada caracol**: em troncos 2x2 altos, o JNPC entra pelo pé do tronco, sobe abrindo degraus (cada um 1 bloco acima, na coluna vizinha) até o topo e corta tudo na descida, inclusive os galhos ao alcance. Interrompida (luta, troca de tarefa, saída do mundo), põe o JNPC no chão da entrada. Usada pelo `GatherBehavior`. Galho ao alcance escondido atrás de folhas: quebra até 3 folhas antes (`hiddenBranch`, com `GatherBehavior.leavesHiding`). |
| `data/TreeCut.java` | A **árvore em corte** (dimensão, troncos e a escada caracol), gravada no jogador para terminar o corte na volta ao mundo. Apagada no fim do corte e no login do jogador. |
| `ai/PillarClimb.java` | **A torre de blocos**: escolhe uma coluna de onde o alvo alto é visível, sobe pulando e colocando blocos embaixo de si (tag `jnpc_pillar_blocks`, até `gather.max_pillar_height`; da bolsa e, se ela não tiver, do inventário, com a "dívida" no attachment `pillar_borrowed`) e depois desmonta quebrando. Interrompida (luta, troca de tarefa, saída, crash), tira os blocos direto. Cada bloco volta para onde saiu. |
| `ai/BridgeBuilder.java` | **A ponte**: planeja uma ponte reta da beira até o chão do outro lado e a constrói agachado, um bloco por vez, clicando na face do bloco embaixo dos pés (`Planting.clickFace`). Mesmos blocos da torre (`PillarClimb.takeMaterial`). Ponte para troncos é temporária: fica anotada para ser desmontada, também no attachment `TEMP_BRIDGES` do .dat (com a origem de cada bloco), para sobreviver a crash, reinício e ida para longe. |
| `ai/BridgeCleanupBehavior.java` | Desmonta as pontes temporárias como um jogador: em pé no bloco vizinho, agachado, tira o último bloco e recua; termina na beira. Chamado no fim do "coletar" e quando a patrulha retoma. |
| `ai/HarvestWork.java` | **Colheita e replantio** (etapa 6) dentro da patrulha: acha plantas maduras num cubo em volta da base, anda, colhe e replanta; anota árvores naturais; com fome, plantas de comida primeiro. |
| `ai/Planting.java` | Planta ou coloca um item da bolsa (semente, muda, bloco da torre) com o clique normal do jogador; usado pela colheita, pelo replantio de árvores e pela torre. |
| `ai/PlantPicking.java` | Colhe frutas doces e brilhantes com o botão direito e a mão vazia; as frutas que o jogo joga no chão vão direto para a bolsa (captura pelo `EntityJoinLevelEvent` só durante o clique). |
| `ai/HuntRules.java` | Regras da caça (etapa 7): quem pode ser caçado. Só animais da tag `jnpc_huntable`; nunca com nome, na guia, domesticado, selado ou filhote; nunca em cercado (teste de saída); nunca deixando a espécie com `patrol.min_adults` adultos ou menos no raio. |
| `ai/HuntWork.java` | A caça dentro da patrulha ativa (etapa 7b) e da tarefa "caçar" (etapa 7c, com o filtro do alvo): a cada segundo procura o animal mais perto que o `HuntRules` libera (só com espaço na bolsa e passado o intervalo `patrol.hunt_interval`), entrega ao combate e vê se o animal morreu (conta e começa o intervalo, gravado na ficha) ou escapou (1 min de lado; na 3ª fuga, ignorado até a patrulha ou a tarefa acabar). |
| `ai/JnpcCombat.java` | **O combate**: autodefesa, defesa do alvo, ajuda no ataque, invasores da patrulha ativa, caça, creepers, escudo e retirada com vida baixa. Com arco ou besta e munição, atira quando o alvo está a mais de 5 blocos e ninguém está na linha de tiro (Fase 4); perto, espada. Passou do limite da perseguição e o alvo está a até 59 blocos: para e atira em parábola (`ballisticPitch`); mais longe, desiste de vez. Contra o homem do Fim, mira as pernas (sorteio). Cocatriz (tag `jnpc_rush_targets`): corre até ela e luta só de espada. Desiste depois de 10 s sem um golpe que **tire vida** (alvo invulnerável ou protegido). |
| `ai/CombatTargets.java` | Quem pode ser atacado (só hostis; nunca jogadores, pets, aldeões e golems) e quem pode ser atacado por iniciativa. |
| `ai/CombatEquipment.java` | Escolhe a melhor arma pelos atributos do item, arco/besta com munição e escudo na mão secundária. |
| `ai/CombatEvents.java` | Eventos de dano: o golpe que mataria é anulado e vira a **morte do JNPC** (Fase 4, `JnpcDeath`); quem bate vira alvo; e a rede de segurança contra raids. |
| `ai/PotionSupport.java` | Poções de arremesso no alvo seguido (cura, fogo, ar, buffs), com mira por simulação do voo. |
| `ai/RaiderAvoidance.java` | Fuga de pillagers e dos mobs da `jnpc_flee_from` (áreas evitadas, encurralado; enquanto o mob persegue o JNPC, a fuga vai até `raids.chased_flee_distance`; do ciclope, correndo e pulando) e Mau Presságio (não entra em vila). |
| `ai/PlayerThreat.java` | Jogador atacando o JNPC (2026-12-08): a cada golpe, a chance de vencer (`FarCombat.winChanceAgainstPlayer`, arma e armadura reais dos dois); com `combat.player_min_win_chance` ou mais, luta (`JnpcCombat.defendAgainstPlayer`); abaixo, foge (`RaiderAvoidance.fleeFromPlayer`) por `combat.player_flee_seconds`. |
| `ai/GazeGuard.java` | Para onde o JNPC **não** olha (2026-12-08): desvia o olhar do rosto da górgona (tag `jnpc_avoid_gaze`) e, com chance de vencer abaixo de `combat.enderman_min_win_chance`, olha para os pés do homem do Fim em vez de encará-lo. Roda no fim de cada tick do JNPC (`JnpcPlayer.tick`), depois da IA. |

**`bag/`: a bolsa de expedição e os baús**

| Arquivo | Papel |
|---|---|
| `bag/ExpeditionBag.java` | **A bolsa de expedição** (etapa 2): itens e XP que o JNPC coletou, separados do inventário, num attachment do `.dat`. Recebe os drops de blocos (`BlockDropsEvent`) e de mobs mortos pelo JNPC (`LivingDropsEvent`, `LivingExperienceDropEvent`). |
| `bag/BagDelivery.java` | No login do jogador: mostra os avisos do JNPC e entrega a bolsa (itens no inventário, sobra no baú de sobra, XP somado). |
| `bag/OverflowChests.java` | O "baú de sobra" (criado perto do jogador quando a bolsa não cabe no inventário) e os **baús temporários** (criados pelo JNPC ao lado do Baú de Expedição que recusou, até `gather.max_temporary_chests`): só o jogador abre primeiro, ninguém quebra, somem quando vazios. |
| `bag/ExpeditionChest.java` | **Baú de Expedição** (etapa 5): escolha com Shift + botão direito segurando o livro (o livro nunca abre nesse clique) e o depósito da bolsa pela capability de itens do NeoForge (pela face virada para o JNPC e, se ela recusar, pelo bloco inteiro). Na Fase 4, `depositByEvent`: o depósito com a permissão pelo evento de clique (sem abrir a tela), usado longe e no login do jogador. |
| `bag/DropClaims.java` | "Reserva" por 5 s as posições acima de uma cana/bambu/cacto cortado: os pedaços de cima caem sozinhos (sem "quem quebrou" no evento) e, com a reserva, vão para a bolsa do JNPC. |
| `bag/BackpackNotice.java` | **Aviso da mochila nunca aberta**: uma vez por segundo conta as mochilas sem armazenamento do jogador (`ContainerFood.isUnopenedContainer`) e avisa no chat quando a conta sobe. A mensagem é traduzível (`assets/i_still_here/lang`), para o cliente poder escondê-la. |
| `client/IStillHereClient.java` | **Entrada do mod só no cliente** (`@Mod(dist = Dist.CLIENT)`): registra a config do cliente, liga a tela de config do NeoForge (Esc > Mods > I Still Here > Config) e esconde o aviso da mochila quando a opção está desligada. |
| `client/IStillHereClientConfig.java` | **Config do cliente** (`config/i_still_here-client.toml`, no computador de cada jogador): `show_backpack_notice`. |
| `bag/OwnerNotices.java` | Avisos que o JNPC deixa para o jogador ler no próximo login (no máximo 10), guardados num attachment do `.dat`. |

**`mixin/`: enxertos no código do jogo (só onde não há evento)**

| Arquivo | Papel |
|---|---|
| `mixin/PlayerListMixin.java` | JNPCs fora do limite de jogadores e sem a mensagem "entrou no jogo". |
| `mixin/SleepStatusMixin.java` | O JNPC fora da conta de jogadores dormindo (a noite passa sem ele). |
| `mixin/ListPlayersCommandMixin.java` | O JNPC fora do `/list`. |
| `mixin/MinecraftServerMixin.java` | O JNPC fora do número de jogadores e dos nomes do menu de servidores. |
| `mixin/ServerGamePacketListenerImplMixin.java` | Sem a mensagem "saiu do jogo" quando o JNPC sai. |
| `mixin/ClientboundPlayerInfoUpdatePacketMixin.java` | Esconde os JNPCs do TAB, mantendo a skin. |
| `mixin/BookEditMixin.java` | Avisa o `ToDoListBook` quando um livro é editado ou assinado (não há evento do NeoForge para isso). |
| `mixin/PlayerTouchMixin.java` | O JNPC não pega itens, XP, flechas nem tridentes do chão. |
| `mixin/ItemStackWearMixin.java` | Soma o desgaste a mais (`ExtraWear`) a todo item usado pelo JNPC ao vivo: ferramentas, armas e armadura, inclusive de outros mods. Mixin porque o NeoForge 26.1.2 não tem evento de desgaste de item. |
| `mixin/PlayerAdvancementsMixin.java` | O JNPC não ganha conquistas em nome do jogador. |

---

## 2. Fluxo principal

### Ideia central: o estado viaja pelo arquivo do jogador

O jogo guarda cada jogador em `world/playerdata/<uuid>.dat`: inventário, armadura, itens nas mãos, vida, fome, XP, posição, dimensão, montaria etc.
O mod **nunca copia esse estado à mão**. O JNPC nasce lendo esse arquivo e o grava de novo ao sair.
Como nunca existem duas entidades com o mesmo UUID ao mesmo tempo, **não há como duplicar** itens, XP ou durabilidade.

### Do logout até o JNPC aparecer

```
Jogador A sai do servidor
  │
  ├─ O jogo chama PlayerList.remove(A). Logo no começo, o NeoForge dispara
  │  PlayerLoggedOutEvent  ──►  JnpcManager.onPlayerLoggedOut
  │     • se quem saiu é um JNPC: ignora
  │     • se o servidor está desligando: ignora
  │     • senão: anota um "pedido de criação" (PENDING) com a ficha (JnpcRecord.fromPlayer)
  │
  ├─ Ainda dentro de PlayerList.remove: o jogo SALVA o .dat e tira A da lista
  │
  └─ Fim do tick (ServerTickEvent.Post)  ──►  JnpcManager.onServerTick
        • A ainda na lista?            → espera (até 100 ticks)
        • A já voltou?                 → cancela
        • A está no meio de um login?  → cancela (isLoggingIn, usa o access transformer)
        • senão                        → grava a ficha e chama JnpcManager.spawn:
              1. lê o .dat (loadPlayerData)
              2. descobre dimensão e posição; carrega o chunk
              3. cria o JnpcPlayer com o perfil (skin) de A
              4. jnpc.load(...)  → copia inventário, armadura, vida, XP...
              5. dispara PlayerEvent.LoadFromFile (outros mods carregam os dados deles)
              6. placeNewPlayer com uma JnpcConnection → entra no mundo; os outros o veem
              7. recria montaria e pérolas do Ender
```

**Por que esperar o tick?** O evento de logout dispara **antes** de o jogo salvar o `.dat` e de tirar o jogador da lista.
Se o JNPC fosse criado ali, leria um arquivo velho e ficariam dois jogadores com o mesmo UUID.

Os passos 1 a 7 copiam o login normal da 26.1.2 (classe `PrepareSpawnTask` do jogo), trocando só a conexão.

### A conexão falsa no NeoForge

No NeoForge, todo pacote de mod enviado a um jogador passa por `NetworkRegistry.checkPacket`, que lê o **canal de rede** da conexão.
Sem canal, essa checagem quebraria sempre que um mod mandasse um pacote ao JNPC. Por isso a `JnpcConnection`:

1. cria um `EmbeddedChannel` (canal de teste da biblioteca Netty, só na memória), como o próprio jogo faz nos testes automáticos;
2. chama `NetworkRegistry.configureMockConnection`, que faz a conexão aceitar todos os pacotes de mod, como um cliente NeoForge completo;
3. continua descartando todos os pacotes em `send` (nada é escrito no canal).

### Do login até o JNPC sumir

```
Jogador A conecta de novo
  │
  ├─ Login: o jogo vê que já existe alguém com o UUID de A (o JNPC)
  │     → expulsa o JNPC com "You logged in from another location" (código do próprio Minecraft)
  │     → o login de A espera o JNPC sair da lista
  │
  ├─ JnpcConnection.handleDisconnection
  │     1. rotina normal de saída: SALVA o .dat com o estado do JNPC e o tira do mundo
  │     2. JnpcManager.onJnpcRemoved: tira a ficha da lista e escreve no log
  │     3. fecha o canal embutido
  │
  ├─ O jogo carrega A a partir do .dat (por isso ele volta na posição do JNPC)
  │
  └─ PlayerLoggedInEvent  ──►  JnpcManager.onPlayerLoggedIn: log "state restored from their JNPC"
```

**JNPC longe (Fase 4):** ele não está no mundo, então não há nada para expulsar. O jogador entra normalmente
(o `.dat` tem a posição onde o JNPC saiu) e a `FarSimulation` aplica nele, de uma vez, o tempo passado longe:
fome e comida (`FarClock`), lutas (`FarCombat`), rendimento (`FarWork`, com idas ao baú pelo `FarDeposit`) e,
se a conta terminou em morte, a punição (`JnpcDeath`). Depois a ficha é apagada.

### Desligamento, reinício e crash

- **Desligamento normal:** `ServerStoppingEvent` liga a flag `serverStopping` (dispara antes de o jogo gravar e tirar os jogadores).
  - Quem estava online **não** vira JNPC.
  - Os JNPCs que estavam no mundo viram "só dados" onde estão (com o perigo e o rendimento anotados, Fase 4), gravam o `.dat` e **continuam na lista**.
  - O relógio longe conta o tempo do servidor ligado (ticks do mundo): o tempo com o servidor desligado não conta.
- **Início do servidor:** `ServerStartedEvent` → `onServerStarted` recria cada JNPC da lista. Fichas que não servem mais (sem `.dat`, jogador banido) são apagadas.
- **Crash:** jogadores (falsos ou não) não ficam gravados nos chunks, então não sobra JNPC órfão. No reinício, a lista recria os JNPCs a partir do `.dat`, sem duplicar itens.
- **Pior caso:** o servidor cai entre um logout e a gravação da lista. Aquele JNPC não volta, mas o jogador não perde nada.

### `/istillhere clear <jogador>`

Usa o mesmo caminho de saída: `disconnect` → `handleDisconnection` → grava o `.dat` → tira da lista. O jogador recebe o estado no próximo login.

### O livro To Do List

- **Primeiro login** (`ToDoListBook.onPlayerLoggedIn`): se o attachment "livro já entregue" está falso, entrega um Livro e Pena com nome próprio e o jogador já gravado no item (componente `custom_data`), e marca o attachment.
- **Ao editar ou assinar** (`BookEditMixin` → `ToDoListBook.onBookEdited`): confere o jogador, lê o texto com o `TaskParser` e manda no chat os problemas (em vermelho) e um resumo das tarefas.
- **No logout:** o JNPC nasce com o inventário do jogador; o `JnpcManager.spawn` lê as tarefas do livro do jogador (`ToDoListBook.readTasks`) e cria o cérebro.

### O tick do JNPC

```
JnpcPlayer.tick()  (o mundo chama 20 vezes por segundo)
  ├─ super.tick(): manutenção normal do ServerPlayer
  ├─ dormindo? (sem tarefa, sem luta, sem fuga, parado) → para aqui (congelado, como na Fase 1)
  ├─ a cada 10 ticks: atualiza os chunks e quem vê o JNPC
  ├─ JnpcBrain.tick()
  │     0. JnpcHunger.tick       → cobra a fome da atividade, come; sem comida → StarvingBehavior
  │     1. RaiderAvoidance.tick  → foge de pillager / sai da vila (com Mau Presságio)
  │     2. PotionSupport.tick    → joga uma poção no alvo seguido (um arremesso ocupa o tick)
  │     3. JnpcCombat.tick       → luta ou caça (a tarefa espera; a quebra de bloco é cancelada)
  │     4. comportamento da tarefa (patrulhar, seguir, minerar, caçar, guardar a bolsa, voltar para casa...)
  │     5. BlockBreaker.tick     → avança a quebra do bloco pedido pela tarefa
  │     6. RaiderAvoidance.guardVillageBorder → com Mau Presságio, não dá o passo para dentro de vila
  │     (o primeiro de 1 a 3 que "assume" o tick pula o 4)
  ├─ JnpcNavigator.tick(): escolhe as "teclas" deste tick pelo caminho
  └─ doTick(): física, efeitos e fome, como um jogador com cliente
```

**Armadilha:** nunca chamar o `tick()` da conexão para rodar a física. Ele devolve o jogador à última posição confirmada pelo cliente (que o JNPC nunca manda).

### Escolha de tarefa (`JnpcBrain.resumeAt`)

A ordem das linhas do livro é a prioridade. Uma tarefa que não pode começar agora (ex.: "seguir" com o alvo offline ou a mais de 48 blocos) passa para a próxima linha.
Tarefa abandonada (ex.: o alvo foi para o End) não volta até o jogador relogar: o JNPC volta para casa e segue para a linha de baixo.
O número da linha atual fica na ficha (`JnpcRecord.taskIndex`), então um reinício retoma a mesma tarefa.

### Fome e "sem comida" (Fase 3, etapa 1)

```
JnpcHunger.tick (a cada tick, antes de tudo)
  ├─ custo da atividade (Workload): pesada 1 ponto a cada hunger.work_cost min; andar, a cada hunger.walk_cost min; parado, nada
  ├─ come: da comida que enche menos para a que enche mais, quando cabe inteira (nunca a tag jnpc_inedible)
  │     ferido: come antes, até a fome 18, para a vida voltar
  └─ sem comida aceita e fome até hunger.starving_level (6) → JnpcBrain.onStarving
        StarvingBehavior: patrulha a base (colhe comida primeiro, caça) → parado → JnpcManager.requestStarvationLeave
        relógio gravado na ficha (JnpcRecord.starvingTicks): reinício continua de onde parou
```

### Bolsa de expedição e entrega no login (Fase 3, etapa 2)

```
Tudo que o JNPC quebra (BlockDropsEvent) ou mata (LivingDropsEvent / LivingExperienceDropEvent) → ExpeditionBag
  (attachment no .dat do jogador: a bolsa e o inventário são sempre gravados juntos; o que não cabe cai no chão)
Login do jogador → BagDelivery
  1. avisos do JNPC (OwnerNotices) no chat
  2. itens da bolsa → inventário; o que não cabe → OverflowChests (baú de sobra perto do jogador)
  3. XP da bolsa → XP do jogador; bolsa apagada
```

### Quebrar blocos, minerar e coletar (Fase 3, etapas 3 e 4)

```
GatherBehavior ("minerar/coletar <alvo> [raio]")
  1. busca no cubo do raio em volta da base os blocos da tag (aos poucos, por tick)
  2. só vale bloco com face aberta e visível de onde o JNPC fica de pé ("sem túneis")
       exceção (gather.access_blocks, 2): até N blocos de acesso (tag jnpc_diggable ou folhas naturais)
       para o resto de um veio já começado ou para um tronco atrás de folhas; travas contra água, lava,
       areia em cima, buraco embaixo e poço fundo
  3. anda até perto (JnpcNavigator) e quebra (BlockBreaker → ServerPlayerGameMode, como um jogador)
     alvo alto demais (fora do alcance do chão)? → PillarClimb: torre com blocos da bolsa numa coluna de onde o
     alvo é visível do topo (troncos: as folhas do caminho são quebradas), quebra o que alcança lá de cima e
     desmonta a torre (os blocos voltam para a bolsa); no máximo 8 torres por tarefa
  4. bolsa cheia → depositThen(esta tarefa) | sem mais blocos ou sem ferramenta → depositThen(próxima linha)
```

### Baú de Expedição (Fase 3)

```
Escolha: jogador real, Shift + botão direito num bloco segurando o To Do List
  ExpeditionChest.onRightClickBlock  (prioridade BAIXA: os claims cancelam antes, e evento cancelado não chega aqui)
    ├─ cliente: só cancela o clique (a tela do livro não abre); quem decide é o servidor
    ├─ storageProblem: tem a capability de itens? não está na tag jnpc_chest_refused? não é baú de sobra?
    ├─ jogador do livro (livro sem jogador passa a ser de quem clicou)
    ├─ accessProblem: área protegida (mayInteract) e tranca (canOpen)
    └─ grava dimensão e posição no custom_data do livro (mesmo baú de novo = desmarca)

Depósito: GatherBehavior com a bolsa cheia (ou ao terminar) → JnpcBrain.depositThen
    ├─ bolsa sem itens → segue direto; sem baú no livro → próxima linha (bolsa cheia: aviso ao jogador)
    └─ DepositBehavior: mesma dimensão? até gather.chest_max_distance? anda até o alcance do braço
          ExpeditionChest.deposit: abre o baú com gameMode.useItemOn (claims, tranca)
            → tela abriu? → Transaction: insertStacking de cada pilha → commit → troca a bolsa → fecha o baú
          deu certo → volta ao MESMO comportamento (continua de onde parou) ou à linha seguinte
          face recusou → tenta de novo pelo bloco inteiro (sem lado)
          cheio, destruído ou recusado → baús temporários ao lado: os que já existem, depois um novo
            (OverflowChests.placeTemporary, colocado pelo caminho normal: claims podem recusar; até 3 por jogador)
            → aviso ao jogador e segue como se o depósito tivesse dado certo
          sem solução (longe, outra dimensão, sem lugar, limite de baús) → OwnerNotices.add + próxima linha
          com fome e bolsa cheia: guarda primeiro, depois procura comida
Login do jogador: BagDelivery mostra os avisos (amarelo) e depois entrega a bolsa
Reinício no meio do caminho: resumeAt vê "minerar/coletar com a bolsa cheia" e deposita antes de começar
```

### Colheita na patrulha (Fase 3, etapa 6)

```
PatrolBehavior.tick (patrulha pacífica, ativa e a patrulha "sem comida")
  └─ HarvestWork.tick: tem planta madura no cubo em volta da base (raio da patrulha)?
       procura aos poucos (4096 blocos por tick, de novo a cada 30 s); sem comida → plantas de comida primeiro
       anda até ficar ao alcance → BlockBreaker quebra (caminho normal do jogador: claims e logs)
       drops → bolsa (BlockDropsEvent; a coluna de cana/bambu/cacto pela reserva do DropClaims)
       plantação → replant: pega a semente da bolsa, põe na mão, "clica" no solo (useItemOn), devolve a mão
       (sem plantas comuns: plantas extras, por último: cacau, flor-tocha e jarro quebrados; frutas doces e brilhantes
        colhidas com o botão direito pelo PlantPicking, que manda as frutas soltas para a bolsa)
  └─ sem planta pronta: árvore natural na área? (HarvestWork.takeTree; não na patrulha "sem comida")
       GatherBehavior.forPatrolTree: corta UMA árvore, começando pelo tronco de baixo e seguindo os troncos ligados
         (troncos altos: torre de blocos, PillarClimb; o cubo de trabalho cresce até a árvore inteira, expandAreaTo)
       TreeReplantBehavior: folhas soltas ao alcance (enxada ou mão, nunca tesoura; altas: torre) → mudas na bolsa
         (sem mudas suficientes: outras folhas naturais em volta, nunca de árvore vizinha de pé)
         → muda da espécie de folha mais quebrada no lugar do tronco (Planting) → volta à patrulha
         sem muda: não replanta | 2x2 com menos de 4: reserva (PendingReplant, na ficha) até a bolsa ter 4
  └─ nada: patrulha ativa? caça (HuntWork → JnpcCombat motivo HUNT: corre atrás e bate sem escudo)
       drops e XP de QUALQUER mob morto pelo JNPC → bolsa (ExpeditionBag.onLivingDrops / onLivingExperienceDrop)
  └─ nada: patrulha normal
Com fome ("sem comida"): plantas de comida e frutas → caça → resto da colheita → patrulha normal
  (com uma linha "caçar" no livro: essa caça vem antes de tudo, em qualquer modo)
Tarefa "caçar [alvo] [raio]" (HuntBehavior): HuntWork com o filtro do alvo → combate → bolsa
  esperando o intervalo (gravado na ficha): passeia em volta da base, sem colher (Workload.HUNT_WAIT)
  bolsa cheia → depositThen(esta tarefa) | nenhum animal do alvo sobrando (os de lado por fuga contam;
  recusados pelas regras e fora do raio não) → depositThen(próxima linha) | 3 fugas → animal ignorado
```

### Bolsa cheia na patrulha (Fase 3, etapa 6c)

```
PatrolBehavior.checkFullBag (a cada tick, antes da colheita; não na patrulha "sem comida")
  ├─ já no modo bolsa cheia → JnpcBrain.tickFullBagMode: relógio +1 (gravado na ficha a cada segundo), só patrulha
  │     passou patrol.full_bag_patrol_time (15 min) → aviso ao jogador + JnpcManager.requestFullBagLeave
  │     fim do tick: fala sorteada de jnpc_messages, motivo full_bag_leave ({nick} = nome), e o JNPC sai
  ├─ bolsa com espaço → colhe, corta árvores e patrulha normalmente
  └─ bolsa acabou de encher → entra no modo (relógio 0) ANTES de tentar guardar
        sem baú no livro → aviso ao jogador, só patrulha
        com baú → depositThen(esta patrulha): deu certo → modo acaba, a mesma patrulha continua
                                              (baú recusado: baús temporários resolvem e contam como sucesso)
                                              falhou → aviso ao jogador, a patrulha recomeça já no modo (sem tentar de novo)
Login do jogador: avisos e bolsa entregues (BagDelivery), como sempre
```

### Seguir e portais

1. O alvo atravessa um portal: o NeoForge dispara `PlayerChangedDimensionEvent` → `JnpcManager.onPlayerChangedDimension` avisa o cérebro de cada JNPC.
2. O `FollowBehavior` confere: dimensão na lista `follow.dimensions`? O alvo passou mesmo por um portal (o jogo liga a "espera de portal" só na travessia, não num `/tp`)?
3. O JNPC anda até o bloco de portal por onde o alvo entrou (`portalProcess.getEntryPosition()`), fica parado dentro e o **jogo** faz a travessia, com o atraso normal.
4. Ao chegar, o evento dispara de novo, agora para o JNPC: `hasChangedDimension()` (o aviso que um cliente real daria) e o "seguir" continua.

### Viagem para casa

```
ReturnHomeBehavior: base longe (> patrol.home_walk_distance) ou em outra dimensão
  ├─ anda para longe de quem está vendo; some quando não há jogador real a até 48 blocos (ou após 60 s)
  └─ JnpcBrain.travelHome → JnpcManager.requestTravelHome  (fila; processada no fim do tick)
        1. calcula a base e o tempo: distância ÷ patrol.travel_speed (entre dimensões, com a escala do Nether)
        2. grava na ficha a hora da chegada (antes de sair: um crash logo depois não perde nada)
        3. desce da montaria; marca o destino no JnpcPlayer
        4. disconnect → o jogo grava o .dat; JnpcPlayer.saveWithoutId troca a posição pela da base
        5. onJnpcRemoved: viajando → a ficha FICA na lista
JnpcManager.checkArrivals (a cada 1 s): hora chegou e o jogador não está online
        → jogador real perto da base: spawn (lê o .dat: nasce na base)
        → ninguém perto: continua "só dados" na base (Fase 4), na mesma sessão longe
Jogador entra durante a viagem → aparece na base (o .dat já diz isso) e a ficha é apagada
Reinício durante a viagem → a ficha guarda a hora; o JNPC chega no horário (relógio do computador)
```

**Fase 4:** a viagem é o começo de uma sessão longe (`farSince` = partida). Ela gasta a fome de andar e, depois de
`far.travel_safe_minutes`, tem lutas esperadas. Na mesma dimensão o JNPC "está" num ponto da linha reta da partida
até a base (`FarSimulation.travelPoint`); um jogador real perto desse ponto o faz reaparecer ali e terminar a pé.
A **viagem de depósito** (baú longe, ao vivo) usa o mesmo caminho, com destino no próprio lugar, e não pode ser encontrada.

### Longe dos jogadores: a simulação preguiçosa (Fase 4)

```
JnpcManager.onServerTick → FarSimulation (a cada 1 s)
  ├─ JNPC no mundo, nenhum jogador real na distância de simulação por far.vanish_delay s
  │     1. DangerScanner.scan → DangerProfile (monstros da área, dia e noite)
  │     2. WorkScanner        → WorkProfile (blocos-alvo e animais da área)
  │     3. FarClock.simulate  → prevê o fim (fome, bolsa cheia, morte) → farEndsAt
  │     4. ficha gravada (farPos, farSince) e o JNPC sai do mundo (os chunks descarregam)
  ├─ jogador real chega perto de farPos (ou chega a hora do fim, ou do ponto da viagem)
  │     → JnpcManager.spawn → FarClock.catchUp: fome e comida, FarCombat (lutas), FarWork (rendimento)
  │       → patrulha: FarCatchUp faz a colheita e as árvores de verdade, acelerado
  │       → acabou em morte: JnpcDeath; acabou por fome ou bolsa cheia: sai com a fala de sempre
  └─ jogador entra com o JNPC longe → o mesmo cálculo aplicado direto no jogador (sem o FarCatchUp)
```

- **Sem cobrança dupla:** a sessão aplicada fica marcada no attachment `FAR_CLOCK_APPLIED` do jogador, gravado no `.dat` junto com o inventário.
- **Sorteio repetível:** as lutas usam uma semente fixa da sessão; a previsão do fim e o cálculo de verdade dão o mesmo resultado.
- **Valor esperado:** longe, nenhum bloco é quebrado e nenhum animal morre. A lista anotada na saída vira sorteios das loot tables reais, com o freio anti-farm (`far.work_time_multiplier`, `far.hunt_interval_multiplier`), porque os blocos e animais reais continuam lá.

### Expedição (Fase 5)

```
jogador real pisa num bioma/estrutura → ExpeditionPlaces.onPlayerTick (a cada expedition.check_seconds)
  └─ unlock → snapshot (DangerScanner, WorkScanner, chestsIn) → lista do jogador + ExpeditionCatalog
JNPC chega à linha "expedição" → ExpeditionBehavior.tryStart
  ├─ lugar: ExpeditionPlaces.find + nearest, ou pickUnknown (catálogo) nas terras desconhecidas
  ├─ ExpeditionState (GOING) → JnpcManager.requestExpedition → startTrip (pela conta, sem encontro)
  ├─ longe no lugar: FarClock conta até expedition.work_minutes (End.EXPEDITION_DONE);
  │    FarWork.applyExpedition = blocos + caça + baús (loot tables reais), FarCombat x dificuldade
  ├─ DONE → ReturnHomeBehavior (viagem para casa, encontrável) → RETURNING
  └─ chegada: JnpcBrain.resumeAt → ExpeditionBehavior.finishReturn → depósito → próxima linha
dono entra no meio → ExpeditionPlaces.onOwnerLogin → aparece na base
```

- **Livro:** `ToDoListBook.checkExpeditions` confere cada linha "expedição <lugar>" ao editar; lugar não desbloqueado → erro no chat e a linha vira "expedição desconhecida".
- **Baús do Lootr:** `ExpeditionPlaces.lootTableOf` lê a tabela do jogo e, se vazia, a do Lootr (`getDataLootTable`, por reflexão: o Lootr não é dependência).

### Combate e dano

- **Dano no JNPC:** normal (mobs, queda, lava). `CombatEvents.onLivingDamagePre` pega o golpe que mataria (dano ≥ vida + absorção) e zera o dano; desde a Fase 4 isso é a **morte do JNPC** (`JnpcManager.requestDeath` → `JnpcDeath`: punição na bolsa e nos itens, saída do servidor, o jogador volta na base). Um totem nunca é gasto.
- **Quem o JNPC ataca:** quem o machucou (`CombatEvents.onLivingDamagePost` → `JnpcBrain.onHurtBy`), quem machucou o alvo seguido ou foi atacado por ele (anotações do próprio jogo: `getLastHurtByMob`, `getLastHurtMob`) e os invasores da patrulha ativa.
- **Como:** melhor arma pela "nota" dano × velocidade; golpe só com a barra cheia (`Player.attack`, o mesmo do clique de um jogador); escudo levantado enquanto a barra enche; creeper só de longe (arco/besta) ou fugindo; vida abaixo de 30% → retirada.
- **Arco e besta (Fase 4):** alvo a mais de 5 blocos (até 20), com munição, linha de visão e ninguém que não seja inimigo no caminho → para e atira. Longe, a conta (`FarCombat`) compara espada e arco e usa o que toma menos dano, enquanto houver flechas.
- **Pillagers:** `RaiderAvoidance` os vê a até 24 blocos e foge (para o alvo seguido ou a base); a área fica evitada por 5 min; perto por 2 s seguidos mesmo fugindo = encurralado → luta por 10 s.
- **Mau Presságio:** continua no JNPC; o JNPC não entra em vila (`ServerLevel.isVillage`); se a base fica numa vila, espera fora (a viagem também para fora da vila). Rede de segurança: `CombatEvents.onEffectApplicable` recusa o Presságio de Raid.

---

## 3. Onde mudar cada coisa

| Quero mudar... | Onde |
|---|---|
| Versão do Minecraft ou do NeoForge | `gradle.properties` (as duas precisam combinar; veja https://projects.neoforged.net/neoforged/neoforge) |
| Pacote Java (hoje provisório `dev.istillhere`) | `mod_group_id` no `gradle.properties`, as pastas em `src/main/java/`, o `package` de cada arquivo e o `package` no `i_still_here.mixins.json` |
| Id do mod | `mod_id` no `gradle.properties` **e** `IStillHere.MOD_ID` |
| Nome, descrição e licença do mod | `gradle.properties` (nome, licença) e `templates/META-INF/neoforge.mods.toml` (descrição) |
| Nomes e pastas dos clientes de teste | bloco `runs` do `build.gradle` |
| Quantos chunks o JNPC mantém carregados | `JnpcRecord.JNPC_VIEW_DISTANCE` (mínimo 2) |
| Quanto esperar o jogador real sair antes de desistir | `JnpcManager.MAX_WAIT_TICKS_FOR_LOGOUT` |
| **Qualquer número das regras** (alcances, vida, cooldown, raio, velocidade da viagem, fuga) | `config/i_still_here-server.toml` (comentado), ou no jogo: `/istillhere <área> <chave> <valor>`. Os padrões e faixas ficam em `IStillHereConfig` |
| Custo de fome por atividade e o "sem comida" | config `hunger.work_cost`, `walk_cost`, `hunt_wait_cost`, `starving_level`, `starving_patrol_time`, `starving_idle_time` |
| Comidas que o JNPC nunca come | datapack: tag `item/jnpc_inedible.json` |
| Mobs que o livro avisa que não podem ser caçados no momento | datapack: tag `entity_type/jnpc_hunt_unavailable.json` |
| Raio de minerar/coletar/caçar, blocos de acesso, ferramenta mínima, espaços da bolsa | config `gather.default_radius`, `max_radius`, `access_blocks`, `min_tool_durability`, `bag_slots` |
| Apelidos de minerar/coletar | datapack: `data/<namespace>/jnpc_targets/*.json` |
| O que pode ser bloco de acesso / o que a mão quebra | datapack: tags `block/jnpc_diggable.json` e `block/jnpc_hand_breakable.json` |
| Raio do baú de sobra | config `gather.overflow_chest_radius` |
| Golpe que mataria (hoje: morte do JNPC) | `CombatEvents.onLivingDamagePre` e `JnpcDeath` |
| Quando o JNPC vira "só dados" e quanto ele rende longe | config `far.vanish_delay`, `work_time_multiplier`, `walk_seconds_per_block`, `hunt_interval_multiplier`, `blocks_per_tick`, `trees_per_tick`, `big_tree_blocks`, `big_tree_blocks_per_tick`, `travel_safe_minutes` |
| Lutas longe, terras desconhecidas e punição da morte | config `risk.encounters_per_hour`, `damage_variation`, `unknown_danger_min`, `unknown_danger_max`, `unknown_reward_multiplier`, `death_bag_loss_min`, `death_bag_loss_max`, `death_wear_min`, `death_wear_max`, `death_keep_xp_factor`, `grave_mods` |
| Desgaste a mais dos itens do JNPC (anti-farm) | config `balance.extra_wear` (0.15 = 15%; 0 = desgaste normal) |
| Velocidade de trabalho do JNPC comparada a um jogador | config `balance.efficiency` (0.7 = 70%) |
| Rendimento decrescente (a cada quantas horas, quanto a mais, piso) | config `balance.fatigue_step_hours` (3), `balance.fatigue_per_step` (0.15), `balance.min_performance` (0.4) |
| Combate do JNPC (autodefesa, desistir, creeper, arco, escudo, invasores, espera depois da barra de ataque cheia, espera entre flechas, rebater bola de fogo, chance mínima contra o homem do Fim, pernas do homem do Fim, tiro em parábola, ghast e blaze de longe) | config `combat.*` (Fase 5, etapa 7; `melee_extra_delay_seconds`, `ranged_shot_cooldown_seconds`, `fireball_deflect_chance`, `enderman_min_win_chance`, `enderman_leg_aim_chance`, `long_shot_max_distance` e `long_sight_distance` em 2026-12-08); datapack `jnpc_ranged_priority`, `jnpc_long_sight_targets`, `jnpc_avoid_gaze` |
| Fuga (distância, perseguido, correr + pular, espera depois da fuga, beira alta) | config `raids.flee_distance`, `raids.chased_flee_distance`, `raids.after_flee_wait_seconds`, `raids.after_flee_max_wait_seconds`, `raids.edge_drop_blocks` (2026-12-08); datapack `jnpc_flee_from`, `jnpc_sprint_jump_from` |
| Jogador atacando o JNPC (lutar ou fugir) e mobs atacados correndo (cocatriz) | config `combat.player_min_win_chance`, `combat.player_flee_seconds`, `combat.rush_distance` (2026-12-08); datapack `jnpc_rush_targets` |
| Regras da caça (fugas, recusas, fim da tarefa, altura, intervalo mínimo longe) | config `hunt.*` (Fase 5, etapa 7) |
| Pausas da patrulha, procura de plantações, raios mínimos do livro | config `patrol.pause_min_seconds`, `pause_max_seconds`, `harvest_scan_seconds`, `harvest_retry_minutes`, `patrol.min_radius`, `gather.min_radius` |
| Escada caracol, torres, folhas do replantio, depósito, avisos guardados | config `gather.max_pillars`, `max_spiral_attempts`, `spiral_min_height`, `spiral_branch_radius`, `leaf_max_height`, `leaf_spread`, `leaves_max_seconds`, `max_pending_replants`, `deposit_timeout_seconds`, `max_notices` |
| Fuga dos pillagers e "encurralado"; poções; distâncias do seguir | config `raids.flee_step`, `cornered_*`; `potions.throw_max_distance`, `low_air_fraction`; `follow.keep_distance`, `sprint_distance` |
| Terras desconhecidas e raio do perigo | config `risk.unknown_day_factor`, `unknown_easy_factor`, `unknown_hard_factor`, `danger_radius` |
| Horas de sessão até o JNPC ir embora de vez | config `balance.inactivity_hours` (24; 0 = nunca) |
| Máximo de JNPCs ao mesmo tempo (o resto espera na fila) | config `balance.max_jnpcs` (5) |
| Monstros que não contam no perigo / com regras próprias / das terras desconhecidas | datapack: tags de entidade `jnpc_risk_ignored`, `jnpc_risk_own_rules`, `jnpc_unknown_lands_mobs` |
| Elites e invasores do Apotheosis nas lutas longe | config `risk.apotheosis_mobs` e `risk.apotheosis_chance_multiplier`; os números vêm dos dados do próprio Apotheosis |
| Áreas de dragão, o dragão de cada área e o que ele deixa | datapack: tag de estrutura `jnpc_dragon_areas` e pasta `jnpc_dragons`; config `risk.dragon_encounters_per_hour` |
| Expedição: tempo no lugar, dificuldade por lugar, recompensa, cooldown dos baús, terras desconhecidas | config área `expedition` (`work_minutes`, `place_difficulty`, `danger_reward_bonus`, `loot_cooldown_hours`, `unknown_difficulty_multiplier`, `unknown_reward_multiplier`, `catalog_max_places`...); datapack: tags `jnpc_expedition_blocks` e `jnpc_expedition_ignored` |
| Blocos recusados como Baú de Expedição (fornalhas, funil, baús do Lootr) | datapack: tag de bloco `jnpc_chest_refused` |
| Quantos lugares o perigo olha e o tamanho da área | constantes no topo de `DangerScanner` (`SPOTS`...) |
| Distância mínima e máxima do tiro de arco ao vivo | `JnpcCombat.RANGED_MIN_DISTANCE` (5) e `RANGED_MAX_DISTANCE` (20) |
| Tempo de aproximação de graça na luta de arco longe | `FarCombat.RANGED_APPROACH_TICKS` (40 = 2 s) |
| Margem do encontro no meio da viagem e busca do chão seguro | `FarSimulation.MEET_MARGIN`, `SAFE_GROUND_RADIUS`, `SAFE_GROUND_VERTICAL` |
| Quem o JNPC pode atacar | `CombatTargets` |
| De quem o JNPC foge | datapack: `data/i_still_here/tags/entity_type/jnpc_flee_from.json` |
| Poções que o JNPC nunca joga | datapack: `data/i_still_here/tags/potion/jnpc_blocked.json` |
| Blocos recusados como Baú de Expedição | datapack: `data/i_still_here/tags/block/jnpc_chest_refused.json` |
| Distância máxima até o Baú de Expedição | config `gather.chest_max_distance` (padrão 64) |
| Animais caçáveis | datapack: tag de entidade `jnpc_huntable` |
| Apelidos de animais da tarefa "caçar" | datapack: `data/<namespace>/jnpc_hunt_targets/*.json` |
| Raio do teste de cercado e da contagem de adultos (padrão 16) | config `patrol.pen_radius` |
| Adultos que sempre ficam de cada espécie (padrão 2) | config `patrol.min_adults` |
| Intervalo entre uma caça e a próxima (padrão 2 min) | config `patrol.hunt_interval` |
| Plantas extras (última prioridade) | datapack: tags `jnpc_extra_plants` e `jnpc_pickable_plants` |
| Plantas que a patrulha colhe | datapack: tags `jnpc_crops`, `jnpc_tall_plants`, `jnpc_stem_fruits` (e `jnpc_food_plants` para a prioridade com fome) |
| Ferramenta das folhas não pedidas (hoje: enxada sem Toque Suave, senão a mão) | `BlockBreaker.isFoliageTool` |
| Tempo só patrulhando com a bolsa cheia sem baú (padrão 15 min) | config `patrol.full_bag_patrol_time` |
| Falas do JNPC (saída por fome, saída com a bolsa cheia, desistência do seguir, saída depois de 24 h) | datapack: `data/<namespace>/jnpc_messages/*.json` (`{nick}` = o nome; `"replace": true` troca as anteriores) |
| Quantos baús temporários por jogador (padrão 3; 0 = nunca) | config `gather.max_temporary_chests` |
| Altura máxima da torre de blocos (padrão 8; 0 = nunca) | config `gather.max_pillar_height` |
| Altura máxima da torre para troncos, reserva da escada caracol (padrão 24; 0 = nunca) | config `gather.max_tree_pillar_height` |
| Mudas que nunca são plantadas em 2x2 | datapack: tag `item/jnpc_no_square_replant.json` |
| Solo onde a árvore nasce e a muda é plantada | datapack: tag `block/jnpc_tree_soil.json` |
| Blocos que a torre pode usar | datapack: tag `item/jnpc_pillar_blocks.json` |
| Cintos de ferramentas que o JNPC usa | datapack: tag `item/jnpc_tool_containers.json` |
| Quantas torres por tarefa | `GatherBehavior.MAX_PILLARS` |
| Custo de fome esperando o intervalo da caça (padrão 8 min por ponto) | config `hunger.hunt_wait_cost` |
| Fugas até um animal ser ignorado (3) | `HuntWork.MAX_ESCAPES` |
| Altura e largura das folhas procuradas para mudas | config `gather.leaf_max_height` e `gather.leaf_spread` (a busca vai também até o tronco cortado mais alto + `leaf_spread`) |
| Folha alta demais para o chão (vai direto para a torre) | `TreeReplantBehavior.GROUND_LEAF_HEIGHT` (5) |
| Folga do cubo de trabalho em volta de uma árvore | `GatherBehavior.TREE_AREA_MARGIN` (2) |
| Folhas de mods sem `persistent` (propriedade `natural`) | `GatherBehavior.isNaturalLeaves` (`NATURAL_PROPERTY`) |
| Frequência e tamanho da busca de plantas | constantes no topo de `HarvestWork` (`SCAN_INTERVAL_TICKS`, `SCAN_BLOCKS_PER_TICK`...) |
| Quantos avisos guardar para o jogador | `OwnerNotices.MAX_NOTICES` (10, decidido no `DESIGN.md`) |
| Ingredientes do livro To Do List | `data/i_still_here/recipe/to_do_list.json` e a tag `item/animal_meat.json` |
| Palavras do livro (patrulhar, seguir, minerar, coletar, caçar...) | `TaskParser` |
| Ordem do que o JNPC faz a cada tick | `JnpcBrain.tick` |
| Tempos fixos menores (pausa da patrulha, distância do creeper, mira) | constantes no topo de cada classe de `ai/`, cada uma com comentário |
| Permissão dos comandos | `Commands.LEVEL_GAMEMASTERS` em `IStillHereCommand.register` |
| Textos dos comandos | `IStillHereCommand` e `ConfigCommand` |
| JNPC no TAB, no limite ou nas mensagens de entrada e saída | apagar o mixin correspondente do `i_still_here.mixins.json` |
| Exigir ou não o mod no cliente | `ModNetwork` (um pacote `optional()` deixaria entrar sem o mod) |
| Versão do protocolo de rede do mod | `ModNetwork.PROTOCOL_VERSION` |

---

## 4. Como testar

1. **Build:** `./gradlew build` (o `.jar` fica em `build/libs/i_still_here-<versão>.jar`).
2. **Servidor:** `./gradlew runServer`. Na primeira vez, aceite a EULA em `run/eula.txt`; para contas sem login, `online-mode=false` em `run/server.properties`.
3. **Clientes:** `./gradlew runClientAlice` e `./gradlew runClientBob` entram sozinhos em `localhost` com esses nomes. `./gradlew runClient` abre um cliente comum, no menu. `./gradlew runClientWatcher` (Fase 5) entra como "Watcher" só para assistir: no console, `gamerule spectators_generate_chunks false` e `gamemode spectator Watcher` (assim ele não carrega chunks nem conta como "perto"). Não feche a janela do Watcher com o servidor ligado: ele viraria um JNPC (remova com `/istillhere clear Watcher`).
4. **Skins:** no modo offline não há skin própria; o jogo escolhe uma skin padrão pelo UUID. Como o JNPC tem o mesmo UUID, a skin padrão bate.

### Teste automático (console por arquivo)

O servidor lê comandos de um arquivo, e derrubar o processo do cliente simula o logout:

```
tail -f run/console-in.txt | ./gradlew runServer      # num terminal (Git Bash)
echo "istillhere list" >> run/console-in.txt           # manda um comando ao servidor
```

Comandos de teste do mod: `/istillhere debug walk <jogador> <x y z>` (anda até um bloco) e `/istillhere debug restart <jogador>` (relê o livro e recomeça da primeira linha, sem relogar o jogador). `/istillhere debug huntcheck <jogador>` lista os animais perto do JNPC e diz se cada um pode ser caçado ou por que não (não caça nada).

Comandos de teste da Fase 4:
- `/istillhere debug risk <jogador>`: mostra o perigo da área (calculado agora, ou o gravado na ficha se o JNPC está longe).
- `/istillhere debug combat <jogador> <minutos> [unknown]`: simula as lutas de N minutos com o JNPC no mundo, sem aplicar nada (com `unknown`, como terras desconhecidas). No fim, mostra os números de UMA luta contra cada monstro (golpes, dano tomado, desgaste), que não dependem do sorteio: troque um equipamento e rode de novo para comparar.
- `/istillhere debug farclock <jogador> <minutos>`: adianta o relógio de um JNPC longe (como se tivesse passado esse tempo).

**Armadilhas de teste:** com o relógio do mundo parado (`gamerule advance_time false`), o perigo só noturno nunca gera lutas; mob com `NoAI` não cai (flutua onde nasceu).

### Roteiro da Fase 4 (critérios de aceite)

1. **Fronteira:** Bob longe do JNPC da Alice → depois de `far.vanish_delay` s ele sai do mundo ("now data only"); Bob volta → ele reaparece onde estava e `istillhere list` mostra a tarefa.
2. **Relógio:** `debug farclock Alice 60` com o JNPC longe e o Bob voltando → a comida comida sai do inventário, na ordem certa.
3. **Perigo e lutas:** `debug risk Alice` e `debug combat Alice 120` → monstros, chances, lutas e dano; à noite, a sessão longe aplica desgaste, drops e XP na bolsa.
4. **Morte:** `debug combat` ou uma sessão longe longa sem armadura → "died ... a bolsa perdeu N%"; a Alice entra na base, com o aviso.
5. **Rendimento:** "minerar carvão 8" longe por 30 min → blocos "minerados" viram carvão na bolsa; com a bolsa pequena, idas ao Baú de Expedição.
6. **Viagem:** base longe → viagem com fome; o Bob no caminho → o JNPC aparece no chão perto dele e termina a pé.
7. **Arco:** husk a 11 blocos → o JNPC atira; alguém na linha de tiro → não atira; sem flechas → espada.

### Roteiro da Fase 2 (critérios de aceite)

1. **Livro:** Bob entra pela primeira vez → recebe o To Do List (uma vez só, mesmo morrendo). Escreve `patrulhar 8 ativo` e `seguir Alice` → o chat mostra o resumo; uma linha errada aparece em vermelho.
2. **Patrulha:** com o livro do Bob, Bob sai → o JNPC anda dentro do raio em volta da cama; `/istillhere list` mostra "patrulhando (raio 8, ativo)".
3. **Seguir:** livro com `seguir Alice`, Alice online e perto → o JNPC anda atrás dela; ela entra num portal do Nether → ele atravessa o mesmo portal.
4. **Desistência:** Alice vai para o End → "Não posso ir para lá."; Alice usa `/tp` longe → "Estou voltando para casa."; o JNPC volta a pé (perto) ou some e reaparece na base (longe).
5. **Viagem:** `/istillhere list` mostra "viajando para casa (chega em N s)"; reinício no meio da viagem → chega no horário; o jogador entra durante a viagem → aparece na base.
6. **Chão e conquistas:** itens, XP e flechas jogados no pé do JNPC ficam no chão; uma conquista dada ao JNPC não é gravada.
7. **Combate:** zumbi dentro do raio da patrulha ativa → o JNPC pega a melhor espada e o mata; `damage <jnpc> 100` → o golpe é anulado e ele viaja para casa; vida abaixo de 30% → "recuando de ..."; creeper → flechas de longe (com arco) ou fuga.
8. **Poções:** alvo seguido com pouca vida, pegando fogo ou no começo de uma luta → poção certa jogada nele; poção de veneno nunca é jogada.
9. **Pillagers:** pillager à vista → "fugindo de Pillager"; preso numa caixa com ele → "cornered" no log e luta.
10. **Mau Presságio:** JNPC com o efeito anda até uma vila → para na borda, mantém o efeito e não começa raid.
11. **Config:** `/istillhere follow defend_range 20` muda e grava o arquivo; valor fora da faixa é recusado.

### Roteiro da Fase 1 (critérios de aceite)

1. **Logout:** Alice entra, recebe itens e XP (`/give`, `/xp`), fecha o jogo → o log mostra "JNPC created for Alice" e `/data get entity Alice Inventory` mostra os mesmos itens.
2. **Login:** Alice entra de novo → log "JNPC of Alice removed (You logged in from another location)" e "state restored"; inventário, XP e posição iguais.
3. **Reinício:** com o JNPC ativo, `stop` e `runServer` → "JNPC ... saved for server shutdown" e depois "Restoring 1 JNPC(s)".
4. **Crash:** mate o processo do servidor com o JNPC ativo e ligue de novo → o JNPC volta.
5. **Comandos:** `/istillhere list` mostra os JNPCs; `/istillhere clear Bob` remove o do Bob.
6. **Limite:** com `max-players=1` e um JNPC ativo, um jogador real ainda entra.
7. **Mensagens:** o JNPC não gera "joined/left the game".
8. **Visual (manual):** skin e equipamento visíveis para o Bob; o JNPC fora do TAB; dois JNPCs; entra e sai rápido.

---

## 5. Mini glossário

| Termo | O que é |
|---|---|
| **NeoForge** | Carregador de mods (loader) usado pelo modpack All The Mods: lê os mods e os injeta no Minecraft. |
| **MDK** | "Mod Development Kit": o projeto-modelo oficial do NeoForge, de onde este projeto partiu. |
| **ModDevGradle** | Plugin do Gradle que baixa o Minecraft, aplica os patches do NeoForge, gera os fontes do jogo e cria as tarefas `run...`. |
| **Nomes oficiais da Mojang** | Desde a 26.1, o jogo vem com os nomes legíveis das classes (`ServerPlayer`, não `class_3222`). |
| **Classe `@Mod`** | A classe de entrada do mod (`IStillHere`). O NeoForge cria um objeto dela ao carregar o jogo. |
| **Evento / event bus** | Um evento é um aviso de que algo aconteceu (jogador saiu, tick, servidor ligou). O event bus é o "quadro de avisos": o mod se inscreve com `addListener`. O `NeoForge.EVENT_BUS` traz os eventos do jogo; o bus do mod, os do carregamento (registros). |
| **Tick** | Uma "batida" do servidor; são 20 por segundo. |
| **Thread principal** | A linha de execução que roda os ticks. Mexer no mundo fora dela causa erros. A rede usa outras threads. |
| **Mixin** | Código enxertado dentro de um método do Minecraft. Mais poderoso e mais frágil que um evento; só usado quando não há evento. |
| **@WrapOperation / @WrapWithCondition** | Injetores da biblioteca MixinExtras (já vem com o NeoForge): embrulham uma chamada do jogo para mudar o resultado ou cancelá-la. |
| **Access transformer (AT)** | Arquivo que pede ao NeoForge para tornar público um campo ou método privado do jogo. Mais simples que um mixin quando só é preciso ler um valor. |
| **Jogador falso** | Um `ServerPlayer` sem pessoa conectada. Para o jogo e para outros mods, é um jogador comum. (O `FakePlayer` do NeoForge é outra coisa: um jogador invisível para máquinas de mods.) |
| **ServerPlayer** | A classe do jogo que representa um jogador no servidor. |
| **Connection** | A "linha" de rede entre servidor e cliente. O JNPC usa uma falsa (`JnpcConnection`). |
| **EmbeddedChannel** | Canal de rede "de mentira" da biblioteca Netty, feito para testes; existe só na memória. |
| **Pacote / payload** | Mensagem enviada pela rede. "Payload" é um pacote de mod, registrado no `RegisterPayloadHandlersEvent`. |
| **Negociação de rede** | Na conexão, servidor e cliente comparam os pacotes de mod que conhecem; faltando um obrigatório, a conexão é recusada. |
| **GameProfile** | Perfil do jogador: UUID, nome e "properties", onde fica a skin assinada pela Mojang. |
| **UUID** | Identificador único e permanente de uma conta (o nome pode mudar; o UUID não). |
| **NBT** | Formato binário dos arquivos salvos do Minecraft (uma árvore de nomes e valores). |
| **`.dat` do jogador** | `world/playerdata/<uuid>.dat`: todo o estado do jogador, em NBT. |
| **SavedData** | Dados de um mod salvos junto com o mundo. Na 26.1.2, o servidor tem um armazenamento próprio (`server.getDataStorage()`), em `world/data/<namespace>/<nome>.dat`. |
| **Codec** | "Receita" que converte um objeto Java em NBT (ou JSON) e de volta. |
| **Brigadier** | Biblioteca de comandos do Minecraft (árvore de `literal` e `argument`). |
| **OP / nível de permissão** | Operador do servidor. Os comandos do mod exigem o nível padrão de OP. |
| **Config do NeoForge (`ModConfigSpec`)** | Arquivo `.toml` comentado que o NeoForge cria e relê sozinho quando é editado. "SERVER" = vale para o servidor; uma cópia em `world/serverconfig/` vale só para aquele mundo. |
| **Attachment** | Dado extra que um mod "pendura" numa entidade (aqui, no jogador) e que é salvo junto com ela. |
| **Capability** | "Serviço" que um bloco, entidade ou item oferece a outros mods por um nome comum. `Capabilities.Item.BLOCK` é o inventário de itens de um bloco: baús de qualquer mod respondem do mesmo jeito. |
| **Transação** | Grupo de mudanças num inventário que só valem no `commit()`; sem ele, tudo é desfeito (tudo ou nada). Evita duplicar ou perder itens. |
| **Tag** | Lista com nome, definida em arquivos de dados (datapack): `#minecraft:illager` junta todos os illagers. Usar tags em vez de IDs fixos deixa o host e outros mods mudarem as listas. |
| **Datapack** | Pasta de arquivos de dados (receitas, tags, loot tables) que o host pode trocar sem mexer no código. |
| **Componente de dados** | Informação guardada num item (nome, jogador, efeitos de poção...). Ex.: `custom_data`, `potion_contents`, `blocks_attacks` (escudo). |
| **Atributo** | Número de uma entidade (dano, velocidade de ataque, vida máxima). Itens trazem modificadores que mudam esses números na mão. |
| **Pathfinding (caminho)** | Cálculo da rota de um ponto a outro. O JNPC usa o de um zumbi "fantasma", que nunca entra no mundo. |
| **Simulação preguiçosa** | Em vez de rodar o JNPC longe dos jogadores, o mod calcula o resultado pelo tempo passado (Fase 4: `FarSimulation`, `FarClock`). |
| **"Só dados" / sessão longe** | O JNPC fora do mundo, existindo só na ficha. A sessão começa quando ele sai (ou na partida de uma viagem) e termina quando o tempo é aplicado. |
| **Ticket (de chunk)** | "Pedido" que mantém um chunk carregado. Todo jogador no mundo, o JNPC também, ganha um; por isso o JNPC sai do mundo quando ninguém está perto. |
| **Distância de simulação** | Até quantos chunks em volta de um jogador o mundo "roda" (mobs, plantas). É a régua de "perto" da Fase 4. |
| **Valor esperado** | A média do que aconteceria se a mesma coisa se repetisse muitas vezes. Longe, o mod usa médias e sorteios em vez de rodar o mundo. |
| **Semente (do sorteio)** | Número que fixa a sequência de um sorteio: a mesma semente dá sempre os mesmos resultados. |
| **Terras desconhecidas** | Área cujo perigo não pôde ser olhado: o perigo é sorteado pela dificuldade, e as recompensas contam em dobro. |
| **MapCodec** | Variante do codec que grava os campos soltos dentro de outro objeto (usado pelo `TravelInfo` para não passar do limite de 16 campos da ficha). |
| **Mau Presságio / Presságio de Raid** | Efeitos do jogo: com Mau Presságio, entrar numa vila troca o efeito pelo Presságio de Raid, que começa uma raid. |
| **Vila (para o jogo)** | Área perto de pontos ocupados por aldeões (camas, sinos, locais de trabalho). Teste: `ServerLevel.isVillage`. |
| **Heightmap** | Para cada coluna do mundo, a altura do bloco mais alto de cada tipo (usado para achar o chão). |
| **Exaustão** | O "cansaço" do jogo: cada 4,0 de exaustão gasta 1 de saturação ou, sem ela, 1 de fome. O mod cobra a fome do JNPC em exaustão. |
| **Loot table** | Tabela do jogo (arquivo de dados) que decide o que um bloco ou mob solta, levando em conta a ferramenta (Fortuna, Toque Suave). |
| **Torre de blocos (pillar)** | Truque de jogador: pular e colocar um bloco embaixo de si, várias vezes, para subir. O JNPC usa para alcançar troncos e folhas altos e desmonta depois. |
| **Reload listener** | "Leitor" de arquivos de dados que o jogo chama ao abrir o mundo e no `/reload` (os apelidos usam um). |
| **`TODO(faseN)`** | Marcação no código de algo que será feito na fase N. |
