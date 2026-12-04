# Guia do Código — I Still Here

Atualizado na **Fase 2 (Livro)**: o JNPC lê o To Do List e patrulha ou segue um jogador.
A Fase 1 (o JNPC aparece no logout e some no login) continua valendo e está descrita abaixo.

Este guia é o mapa do código. Para as regras de design, veja o `DESIGN.md`.

---

## 1. Arquivos e pastas

### Raiz do projeto

| Arquivo | Para que serve |
|---|---|
| `build.gradle` | Receita de build do Gradle (veio do template oficial do Fabric). Define Minecraft, mappings da Mojang, Fabric Loader e Fabric API. |
| `gradle.properties` | **Versões** (Minecraft, Loader, Loom, Fabric API), versão do mod e o pacote (`group`). |
| `settings.gradle` | Nome do projeto e onde o Gradle busca plugins. |
| `gradle/gradle-daemon-jvm.properties` | Diz ao Gradle para rodar com **Java 25** (exigido pelo Loom 1.19). O mod continua compilado para Java 21. |
| `gradlew` / `gradlew.bat` | Rodam o Gradle sem instalar nada (`./gradlew build`). |
| `LICENSE` | Licença do template (CC0). **Troque pela licença que você quiser.** |
| `DESIGN.md` / `CLAUDE.md` | Design do mod e instruções do projeto. |

### `src/main/resources` (arquivos de dados do mod)

| Arquivo | Para que serve |
|---|---|
| `fabric.mod.json` | "RG" do mod: id `i_still_here`, nome, `environment: "*"` (cliente e servidor), entrypoints e lista de arquivos de mixin. JSON não aceita comentários, por isso a explicação fica aqui. |
| `i_still_here.mixins.json` | Lista os mixins do mod e o pacote onde estão. **Todo mixin novo precisa entrar aqui**, senão é ignorado. `defaultRequire: 1` = se um mixin não encaixar no jogo, o jogo para com erro (melhor que falhar em silêncio). |
| `assets/i_still_here/icon.png` | Ícone do mod (ainda é o do template). |
| `data/i_still_here/recipe/to_do_list.json` | **Receita de reposição** do To Do List: livro + pena + carne, sem formato (cabe em qualquer grade 2x2). O resultado é um Livro e Pena com nome "To Do List" e a marca escondida. |
| `data/i_still_here/tags/item/animal_meat.json` | **Tag "carne de animal"** usada na receita: junta as tags de convenção `c:foods/raw_meat` e `c:foods/cooked_meat` (carnes de outros mods entram sozinhas). |

### `src/main/java/dev/istillhere` (código do servidor e comum)

| Arquivo | Papel |
|---|---|
| `IStillHere.java` | **Entrypoint.** Lê a config, registra os eventos e o comando. Comece a leitura por aqui. |
| `jnpc/JnpcManager.java` | **O gerente.** Decide quando criar e remover JNPCs, mantém a lista salva e cuida da viagem para casa. |
| `jnpc/JnpcPlayer.java` | O JNPC em si: um `ServerPlayer` (jogador falso) invulnerável. Sem tarefas fica congelado; com tarefas roda a física e o cérebro. |
| `jnpc/FrozenFoodData.java` | Barra de fome congelada: o JNPC anda sem gastar comida (Fase 2). |
| `jnpc/JnpcConnection.java` | A "conexão de mentira" do JNPC: descarta pacotes e faz a limpeza de saída. |
| `data/JnpcRecord.java` | A "ficha" de um JNPC: perfil (UUID, nome, skin) e aparência. |
| `data/JnpcSavedData.java` | A lista de fichas, salva em `world/data/i_still_here_jnpcs.dat`. |
| `command/IStillHereCommand.java` | Comandos `/istillhere list` (com o estado de cada JNPC) e `/istillhere clear <jogador>`. |
| `config/IStillHereConfig.java` | Configuração do host (`config/i_still_here.json`): raios, distâncias, tempos e dimensões. |
| `book/ToDoListBook.java` | O livro To Do List: criar, reconhecer, marcar o dono, ler o texto, entregar no primeiro login, avisar erros ao editar. |
| `task/JnpcTask.java` | Os tipos de tarefa: `Patrol` (patrulhar) e `Follow` (seguir). |
| `task/TaskParser.java` | Lê o texto do livro e devolve as tarefas válidas e os avisos de erro. |
| `ai/JnpcBrain.java` | **O cérebro do JNPC.** Escolhe a tarefa pela prioridade, troca quando uma não pode começar ou é abandonada. |
| `ai/JnpcNavigator.java` | As "pernas": calcula o caminho com um mob fantasma e aperta as "teclas" do JNPC para segui-lo. |
| `ai/JnpcBehavior.java` | O contrato de um comportamento (o que todo comportamento precisa ter). |
| `ai/PatrolBehavior.java` | Patrulhar: pontos aleatórios em volta da base, com pausas. |
| `ai/FollowBehavior.java` | Seguir: anda atrás do alvo, atravessa o portal do Nether atrás dele e desiste nos casos da regra. |
| `ai/ReturnHomeBehavior.java` | Voltar para casa: a pé se a base está perto; senão anda até ninguém ver e some (viagem). |
| `ai/HomePoint.java` | A base: cama, âncora ou spawn do mundo (mesmo cálculo do respawn do jogo). |
| `mixin/PlayerListMixin.java` | JNPCs fora do limite de jogadores e sem a mensagem "entrou no jogo". |
| `mixin/ServerGamePacketListenerImplMixin.java` | Sem a mensagem "saiu do jogo" quando o JNPC sai. |
| `mixin/ClientboundPlayerInfoUpdatePacketMixin.java` | Esconde os JNPCs do TAB, mantendo a skin. |
| `mixin/ServerLoginPacketListenerImplAccessor.java` | Lê quem está no meio do login (campo privado do jogo). |
| `mixin/BookEditMixin.java` | Avisa o `ToDoListBook` quando um livro é editado ou assinado (não há evento da Fabric para isso). |
| `mixin/PlayerAdvancementsMixin.java` | O JNPC não ganha conquistas em nome do dono (nem anúncio no chat). |
| `mixin/PlayerMixin.java` | O JNPC não pega itens, XP nem flechas do chão (o dono precisa voltar com inventário e XP idênticos). |

### `src/client/java/dev/istillhere/client`

| Arquivo | Papel |
|---|---|
| `client/IStillHereClient.java` | Entrypoint do cliente. Vazio até a Fase 7. |

---

## 2. Fluxo principal

### Ideia central: o estado viaja pelo arquivo do jogador

O jogo guarda cada jogador em `world/playerdata/<uuid>.dat`: inventário, armadura, itens nas mãos, vida, fome, XP, posição, dimensão, montaria, etc.
O mod **nunca copia esse estado à mão**. O JNPC nasce lendo esse arquivo, e o salva de novo ao sair.
Como nunca existem duas entidades com o mesmo UUID ao mesmo tempo, **não há como duplicar** itens, XP ou durabilidade.

### Do logout até o JNPC aparecer

```
Jogador A sai do servidor
  │
  ├─ Fabric dispara DISCONNECT  ──►  JnpcManager.onPlayerDisconnect
  │     • se quem saiu é um JNPC: ignora
  │     • se o servidor está desligando: ignora (regra da pergunta d)
  │     • senão: anota um "pedido de criação" (PENDING) com a ficha (JnpcRecord.fromPlayer)
  │
  ├─ O jogo termina a saída: SALVA o .dat e tira A da lista de jogadores
  │
  └─ Fim do tick  ──►  JnpcManager.onServerTick
        • A ainda na lista?            → espera (até 100 ticks)
        • A já voltou?                 → cancela
        • A está no meio de um login?  → cancela (isLoggingIn)
        • senão                        → JnpcManager.spawn:
              1. lê o .dat (loadPlayerData)
              2. descobre dimensão e posição
              3. cria o JnpcPlayer com o perfil (skin) de A
              4. jnpc.load(...)  → copia inventário, armadura, vida, XP...
              5. placeNewPlayer  → entra no mundo pela "porta normal"; os outros o veem
              6. recria montaria e pérolas do Ender
              7. grava a ficha em JnpcSavedData e pede salvamento imediato
```

**Por que esperar o tick?** A Fabric dispara o DISCONNECT **antes** de o jogo salvar o `.dat`. Se o JNPC fosse criado ali, leria um arquivo velho.

### Do login até o JNPC sumir

```
Jogador A conecta de novo
  │
  ├─ O jogo vê que já existe alguém com o UUID de A (o JNPC)
  │     → expulsa o JNPC com "logado de outro lugar" (código do próprio Minecraft)
  │
  ├─ JnpcConnection.handleDisconnection
  │     1. rotina normal de saída: SALVA o .dat com o estado do JNPC e o tira do mundo
  │     2. JnpcManager.onJnpcRemoved: tira a ficha da lista e escreve no log
  │
  ├─ O jogo carrega A a partir do .dat (por isso ele volta na posição do JNPC)
  │
  └─ JOIN  ──►  JnpcManager.onPlayerJoin: log "state restored from their JNPC"
```

### Fase 2: o livro To Do List

```
Primeiro login do jogador (evento JOIN)
  └─ ToDoListBook.onPlayerJoin: se o attachment "to_do_list_received" não existe,
     entrega o livro (ou solta no chão se o inventário estiver cheio) e grava o attachment

Jogador fecha a tela do livro (ou assina)
  └─ o jogo grava o texto (updateBookContents / signBook)
       └─ BookEditMixin (no FIM desses métodos) → ToDoListBook.onBookEdited
             • livro sem dono → grava o UUID de quem editou ("Este To Do List agora é seu.")
             • livro de outro dono → avisa e para
             • TaskParser.parse → avisa cada linha com erro (em vermelho) e lista as tarefas válidas
```

**Formato do texto:** uma tarefa por linha; a ordem é a prioridade.
`patrulhar 16` / `patrol 16` (o número é opcional; padrão 16, máximo da config 64) e `seguir Bob` / `follow Bob`.
Linha com erro é avisada e ignorada; as outras valem.

### Fase 2: do nascimento do JNPC às tarefas

```
JnpcManager.spawn (o mesmo da Fase 1) ...
  8. ToDoListBook.readTasks(jnpc): procura no inventário o livro cujo dono é o próprio jogador
       • sem livro ou sem tarefa válida → sem cérebro: JNPC congelado, igual à Fase 1
       • com tarefas → new JnpcBrain(...) → brain.resumeAt(linha salva na ficha)

A cada tick, JnpcPlayer.tick():
  super.tick()                (manutenção do ServerPlayer)
  a cada 10 ticks: ChunkMap.move  (carrega os chunks em volta enquanto anda)
  brain.tick()                → comportamento escolhe o destino; JnpcNavigator aperta as "teclas"
  doTick()                    → física de jogador: anda, pula, cai, nada; fome congelada
```

**Prioridade (JnpcBrain.resumeAt):** tenta a linha atual; se não pode começar (ex.: `seguir Bob` com o Bob offline,
em outra dimensão ou a mais de 48 blocos), passa para a próxima. Sem linha sobrando: fica parado.
Uma tarefa abandonada (desistiu de seguir) não é tentada de novo até o dono relogar.

**Seguir pelo portal:**

```
Bob entra no portal do Nether e troca de dimensão
  └─ evento AFTER_PLAYER_CHANGE_WORLD → JnpcManager.onPlayerChangedWorld → brain → FollowBehavior
       • destino fora da lista (End, mods) → "<Alice> Não posso ir para lá." → volta para casa
       • sem portal do Nether (/tp, morte) → "<Alice> Estou voltando para casa." → volta para casa
       • pelo portal → anda até o bloco do portal (prazo: 10 s) → fica parado dentro dele
           → o jogo faz a travessia (4 s) → evento do próprio JNPC: hasChangedDimension()
           → continua seguindo do outro lado
```

### Fase 2: viagem para casa (primeira peça da simulação preguiçosa)

```
ReturnHomeBehavior
  ├─ base perto (mesma dimensão, até 64 blocos) → anda até ela e continua a próxima tarefa
  └─ base longe ou em outra dimensão:
       anda (para a base, ou para longe de quem está vendo) até não haver jogador real a 48 blocos
       (ou até 60 s) → brain.travelHome → JnpcManager.requestTravelHome

Fim do tick → JnpcManager.processTravelRequests
  1. calcula a base (HomePoint) e a distância (escala 1:8 do Nether)
  2. grava na ficha a hora de chegada (distância ÷ 4,317 blocos/s)
  3. jnpc.setTravelDestination(base) → a gravação do .dat troca Pos/Dimension pelas da base
  4. disconnect → salva o .dat (já na base) → onJnpcRemoved MANTÉM a ficha

A cada 1 s → JnpcManager.checkArrivals: chegou a hora? → spawn normal (já nasce na base)
Dono entra durante a viagem → onPlayerJoin apaga a ficha; ele aparece na base (o .dat já diz isso)
```

### Desligamento, reinício e crash

- **Desligamento normal:** `SERVER_STOPPING` liga a flag `serverStopping`.
  - Quem estava online **não** vira JNPC.
  - Os JNPCs que já existiam saem, salvam o `.dat` e **continuam na lista**.
- **Início do servidor:** `SERVER_STARTED` → `onServerStarted` recria cada JNPC da lista. Fichas que não servem mais (sem `.dat`, jogador banido) são apagadas.
- **Crash:** jogadores (falsos ou não) não ficam gravados nos chunks, então não sobra JNPC órfão. No reinício, a lista recria os JNPCs a partir do `.dat`, sem duplicar itens.
- **Pior caso:** o servidor cai entre um logout e a gravação da lista. Aquele JNPC não volta, mas o jogador não perde nada.
- **Fase 2:** a ficha guarda a linha do To Do List (`task_index`) e, se o JNPC estiver viajando, a hora de chegada (`arrival_at`).
  No início do servidor, JNPCs viajando não são recriados na hora: esperam a hora de chegada.

### `/istillhere clear <jogador>`

Usa o mesmo caminho de saída: `disconnect` → `handleDisconnection` → salva o `.dat` → tira da lista. O dono recebe o estado no próximo login.

---

## 3. Onde mudar cada coisa

| Quero mudar... | Onde |
|---|---|
| Versão do Minecraft, Fabric API ou Loader | `gradle.properties` |
| Pacote Java (hoje provisório `dev.istillhere`) | `group` em `gradle.properties`, as pastas em `src/*/java/`, o `package` de cada arquivo, os entrypoints no `fabric.mod.json` e o `package` no `i_still_here.mixins.json` |
| Nome, descrição e autores do mod | `src/main/resources/fabric.mod.json` |
| Quantos chunks o JNPC mantém carregados | `JnpcRecord.JNPC_VIEW_DISTANCE` (mínimo 2) |
| Raios, distâncias, tempos e dimensões do seguir | **`config/i_still_here.json`** (tabela abaixo) |
| Palavras aceitas no livro (sinônimos) | `TaskParser.PATROL_WORDS` e `TaskParser.FOLLOW_WORDS` |
| Mensagens do livro e do JNPC | `ToDoListBook` (livro), `FollowBehavior.CANNOT_GO_MESSAGE` e `GOING_HOME_MESSAGE` |
| Receita de reposição do livro | `data/i_still_here/recipe/to_do_list.json` (o nome "To Do List" também está em `ToDoListBook.BOOK_NAME`) |
| Quais carnes servem na receita | `data/i_still_here/tags/item/animal_meat.json` |
| Distância que o JNPC mantém de quem segue, quando corre | `FollowBehavior.KEEP_DISTANCE`, `SPRINT_DISTANCE` |
| Pausa entre pontos da patrulha | `PatrolBehavior.MIN_PAUSE_TICKS`, `MAX_PAUSE_TICKS` |
| Tamanho máximo de um caminho | `JnpcNavigator.MAX_PATH_LENGTH` |
| Quanto esperar o jogador real sair antes de desistir | `JnpcManager.MAX_WAIT_TICKS_FOR_LOGOUT` |
| Invulnerabilidade do JNPC | `JnpcPlayer.isInvulnerableTo` e `JnpcPlayer.hurtServer` |
| JNPC parado ou se mexendo (física, fome) | `JnpcPlayer.tick()`: só roda a física se o JNPC tiver cérebro (tarefas); fome em `FrozenFoodData` |
| Permissão dos comandos | `Commands.LEVEL_GAMEMASTERS` em `IStillHereCommand.register` |
| JNPC no TAB, no limite, nas mensagens de entrada e saída ou ganhando conquistas | apagar o mixin correspondente do `i_still_here.mixins.json` |
| Textos dos comandos | `IStillHereCommand` |

### `config/i_still_here.json` (configuração do host)

Criado com os padrões no primeiro início. Para mudar: pare o servidor, edite e ligue de novo.
JSON quebrado = o mod usa os padrões e avisa no log (o arquivo não é apagado).

| Chave | Padrão | O que faz |
|---|---|---|
| `followDimensions` | `["minecraft:overworld", "minecraft:the_nether"]` | Dimensões para onde o JNPC segue alguém pelo portal. Outras = "Não posso ir para lá." |
| `defaultPatrolRadius` | `16` | Raio de `patrulhar` sem número. |
| `maxPatrolRadius` | `64` | Maior raio aceito; acima disso o livro avisa e usa este. |
| `followStartDistance` | `48` | `seguir` só começa com o alvo a até esta distância (blocos). |
| `followLoseDistance` | `64` | Seguindo, se o alvo ficar mais longe que isto, o JNPC desiste. |
| `portalTimeoutSeconds` | `10` | Prazo para chegar ao portal por onde o alvo passou. |
| `homeWalkDistance` | `64` | Base até esta distância: o JNPC vai a pé. Mais longe (ou outra dimensão): viagem. |
| `nearbyPlayerDistance` | `48` | Jogador real a até esta distância conta como "por perto" na hora de sumir. |
| `vanishTimeoutSeconds` | `60` | Se ainda houver alguém por perto depois deste tempo, o JNPC some assim mesmo. |
| `travelSpeedBlocksPerSecond` | `4.317` | Velocidade usada para calcular a duração da viagem (andar normal do jogador). |

> `TODO(fase5)`: percentuais e limites do anti-farm entram neste mesmo arquivo.

---

## 4. Como testar

1. **Build:** `./gradlew build`
2. **Servidor:** `./gradlew runServer`
   - Na primeira vez, aceite a EULA em `run/eula.txt`.
   - Em `run/server.properties`, ponha `online-mode=false` para testar com contas sem login.
3. **Clientes:** `./gradlew runClient --args="--username Alice"` e, em outro terminal, `--username Bob`.
   - Conecte os dois em `localhost`.
4. **Skins:** no modo offline não há skin própria; o jogo escolhe uma skin padrão pelo UUID. Como o JNPC tem o mesmo UUID, a skin padrão bate. Para conferir uma skin real, use contas originais com `online-mode=true`.

O roteiro completo dos critérios de aceite está no resumo da Fase 1.

### Roteiro da Fase 2 (dois clientes: Alice e Bob)

1. **Livro:** Alice entra pela primeira vez → recebe o "To Do List". Sai e entra de novo → não recebe outro.
2. **Validação:** Alice escreve `patrulhar 16`, `seguir`, `dançar` e fecha o livro → o chat mostra "Este To Do List agora é seu.", dois avisos em vermelho e a lista com 1 tarefa.
3. **Receita:** com livro + pena + carne (crua ou assada) na grade 2x2 do inventário sai um "To Do List".
4. **Patrulha:** Alice dorme numa cama (vira a base), escreve `patrulhar 16`, sai. Bob vê o personagem dela andando em volta da cama sem passar de 16 blocos. `/istillhere list` mostra "patrulhando (raio 16)".
5. **Seguir:** Alice escreve `seguir Bob` e sai perto do Bob → o personagem anda atrás do Bob. Bob entra num portal do Nether → o personagem vai até o portal e aparece do outro lado alguns segundos depois.
6. **Desistir:** Bob usa `/tp` para longe ou entra num portal do End → Bob recebe "<Alice> Estou voltando para casa." (ou "Não posso ir para lá.") e o personagem some quando ninguém estiver a 48 blocos (ou depois de 60 s). `/istillhere list` mostra "viajando para casa, chega em N s".
7. **Dono volta:** Alice entra → inventário, XP e fome iguais aos do logout; posição = onde o personagem estava, ou a base se ele estava viajando.

---

## 5. Mini glossário

| Termo | O que é |
|---|---|
| **Fabric / Fabric Loader** | Carregador de mods: lê os mods e os injeta no Minecraft. |
| **Fabric API** | Biblioteca de ganchos estáveis (eventos, comandos...) para mods Fabric. |
| **Loom** | Plugin do Gradle que baixa o Minecraft, aplica os nomes legíveis e monta o mod. |
| **Mappings da Mojang** | Nomes legíveis das classes do jogo (o jogo publicado vem com nomes embaralhados). Por isso escrevemos `ServerPlayer`, e não `class_3222`. |
| **Entrypoint** | Classe que a Fabric chama ao carregar o mod (`IStillHere.onInitialize`). |
| **Evento** | Aviso da Fabric API quando algo acontece (jogador saiu, tick, servidor ligou). O mod "se inscreve" com `.register(...)`. |
| **Tick** | Uma "batida" do servidor; são 20 por segundo. |
| **Thread principal** | A linha de execução que roda os ticks. Mexer no mundo fora dela causa erros. A rede usa outras threads. |
| **Mixin** | Código enxertado dentro de um método do Minecraft. Mais poderoso e mais frágil que um evento; só usamos quando não há evento. |
| **Accessor** | Tipo de mixin que só lê ou escreve um campo privado do jogo, sem mudar comportamento. |
| **@WrapOperation / @WrapWithCondition** | Injetores da biblioteca MixinExtras: embrulham uma chamada do jogo para mudar o resultado ou cancelá-la. |
| **Jogador falso** | Um `ServerPlayer` sem pessoa conectada. Para o jogo e para outros mods, é um jogador comum. |
| **ServerPlayer** | A classe do jogo que representa um jogador no servidor. |
| **Connection** | A "linha" de rede entre servidor e cliente. O JNPC usa uma falsa (`JnpcConnection`). |
| **Pacote** | Mensagem enviada pela rede (ex.: "este jogador entrou", "mova esta entidade"). |
| **GameProfile** | Perfil do jogador: UUID, nome e "properties", onde fica a skin assinada pela Mojang. |
| **UUID** | Identificador único e permanente de uma conta (o nome pode mudar; o UUID não). |
| **NBT** | Formato binário dos arquivos salvos do Minecraft (uma árvore de nomes e valores). |
| **`.dat` do jogador** | `world/playerdata/<uuid>.dat`: todo o estado do jogador, em NBT. |
| **SavedData** | Dados de um mod salvos junto com o mundo (`world/data/*.dat`). |
| **Codec** | "Receita" que converte um objeto Java em NBT (ou JSON) e de volta. |
| **Registro (registry)** | Lista oficial do jogo com tudo que existe (blocos, itens...), cada um com um id. |
| **Tag** | Grupo nomeado de blocos ou itens (ex.: "todos os minérios"), definido por datapack. Na Fase 2: a tag `animal_meat` da receita. |
| **Tags de convenção (`c:`)** | Tags comuns entre mods (ex.: `c:foods/raw_meat`). Mods que as preenchem funcionam com o nosso sem código extra. |
| **Receita (datapack)** | Arquivo JSON em `data/<mod>/recipe/` que o jogo lê sozinho; não precisa de código Java. |
| **Componente de item** | Dado guardado num item (nome, texto do livro, encantamentos...). `CUSTOM_DATA` é livre para mods: guarda a marca do To Do List. |
| **Attachment (Data Attachment API)** | Valor extra que um mod "pendura" numa entidade e que é salvo junto com ela. Usado para "livro já entregue". |
| **Pathfinding / caminho / nó** | Cálculo do caminho entre dois pontos; o resultado é uma lista de blocos (nós) por onde passar. |
| **Mob fantasma** | Zumbi criado só para pedir caminhos ao jogo, nunca colocado no mundo (ver `JnpcNavigator`). |
| **zza / xxa / jumping** | As "teclas" de um jogador: frente/trás, lados e pulo. O JNPC as preenche como se fosse um cliente. |
| **Base** | Ponto de respawn: cama, âncora de renascimento ou spawn do mundo. |
| **Viagem para casa** | O JNPC sai do mundo e reaparece na base depois de distância ÷ velocidade. Primeira peça da simulação preguiçosa. |
| **Gson / JSON** | Formato de texto da config e a biblioteca que o lê. |
| **Loot table** | Tabela que define o que cai de um bloco, mob ou baú. *Usado a partir da Fase 3.* |
| **Brigadier** | Biblioteca de comandos do Minecraft (árvore de `literal` e `argument`). |
| **OP / nível de permissão** | Operador do servidor. Os comandos do mod exigem nível 2, o padrão de OP. |
| **`TODO(faseN)`** | Marcação no código de algo que será feito na fase N. |
