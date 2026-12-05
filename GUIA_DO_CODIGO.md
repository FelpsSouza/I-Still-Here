# Guia do Código — I Still Here (NeoForge 26.1.2)

Atualizado na **Fase 1 em NeoForge** (2026-12-05): o JNPC aparece no logout e some no login.

O mod está sendo **reconstruído em NeoForge 26.1.2**, fase por fase. A versão anterior (Fabric 1.21.11, Fases 1 a 3)
e o guia dela continuam na tag `v0.3.0-mc1.21.11`: `git show v0.3.0-mc1.21.11:GUIA_DO_CODIGO.md`.
As Fases 2 e 3 serão descritas aqui à medida que forem refeitas.

Este guia é o mapa do código. Para as regras de design, veja o `DESIGN.md`.

---

## 1. Arquivos e pastas

### Raiz do projeto

| Arquivo | Para que serve |
|---|---|
| `build.gradle` | Receita de build (veio do MDK oficial do NeoForge 26.1.2). Define as execuções de teste (`runServer`, `runClient`, `runClientAlice`, `runClientBob`) e liga o teclado ao console do servidor. |
| `gradle.properties` | **Versões** (Minecraft 26.1.2, NeoForge 26.1.2.130) e dados do mod: id, nome, licença, versão, pacote. |
| `settings.gradle` | Nome do projeto e onde o Gradle busca plugins. |
| `gradle/gradle-daemon-jvm.properties` | Diz ao Gradle para rodar com **Java 25** (exigido pela 26.1.2). Não é preciso definir `JAVA_HOME`. |
| `gradlew` / `gradlew.bat` | Rodam o Gradle sem instalar nada (`./gradlew build`). |
| `LICENSE` | Licença (CC0, herdada do template antigo). **Troque pela licença que você quiser** (e o `mod_license` do `gradle.properties` junto). |
| `DESIGN.md` / `CLAUDE.md` / `PROXIMOS_PASSOS.md` | Design, instruções do projeto e notas de passagem entre conversas. |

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
| `resources/META-INF/accesstransformer.cfg` | **Access transformer**: torna público um campo privado do jogo (`authenticatedProfile`, do login). O NeoForge o acha sozinho nesse caminho. |
| `resources/i_still_here.mixins.json` | Lista os mixins do mod. **Todo mixin novo precisa entrar aqui**, senão é ignorado. `defaultRequire: 1` = se um mixin não encaixar no jogo, o jogo para com erro (melhor que falhar em silêncio). |

### `src/main/java/dev/istillhere`

| Arquivo | Papel |
|---|---|
| `IStillHere.java` | **Classe `@Mod` (entrada do mod).** Liga os eventos ao `JnpcManager`, o comando e o canal de rede. Comece a leitura por aqui. |
| `jnpc/JnpcManager.java` | **O gerente.** Decide quando criar e remover JNPCs e mantém a lista salva em dia. |
| `jnpc/JnpcPlayer.java` | O JNPC em si: um `ServerPlayer` (jogador falso), invulnerável e parado nesta fase. |
| `jnpc/JnpcConnection.java` | A "conexão de mentira" do JNPC: canal embutido de teste, configurado como cliente NeoForge completo; descarta pacotes e faz a limpeza de saída. |
| `data/JnpcRecord.java` | A "ficha" de um JNPC: perfil (UUID, nome, skin), aparência e hora de criação. |
| `data/JnpcSavedData.java` | A lista de fichas, salva em `world/data/i_still_here/jnpcs.dat`. |
| `command/IStillHereCommand.java` | Comandos `/istillhere list` e `/istillhere clear <jogador>` (só OP). |
| `network/ModNetwork.java` | Canal de rede obrigatório: é o que impede um cliente sem o mod de entrar. |
| `mixin/PlayerListMixin.java` | JNPCs fora do limite de jogadores e sem a mensagem "entrou no jogo". |
| `mixin/ServerGamePacketListenerImplMixin.java` | Sem a mensagem "saiu do jogo" quando o JNPC sai. |
| `mixin/ClientboundPlayerInfoUpdatePacketMixin.java` | Esconde os JNPCs do TAB, mantendo a skin. |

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

### Desligamento, reinício e crash

- **Desligamento normal:** `ServerStoppingEvent` liga a flag `serverStopping` (dispara antes de o jogo gravar e tirar os jogadores).
  - Quem estava online **não** vira JNPC.
  - Os JNPCs que já existiam saem, gravam o `.dat` e **continuam na lista**.
- **Início do servidor:** `ServerStartedEvent` → `onServerStarted` recria cada JNPC da lista. Fichas que não servem mais (sem `.dat`, jogador banido) são apagadas.
- **Crash:** jogadores (falsos ou não) não ficam gravados nos chunks, então não sobra JNPC órfão. No reinício, a lista recria os JNPCs a partir do `.dat`, sem duplicar itens.
- **Pior caso:** o servidor cai entre um logout e a gravação da lista. Aquele JNPC não volta, mas o jogador não perde nada.

### `/istillhere clear <jogador>`

Usa o mesmo caminho de saída: `disconnect` → `handleDisconnection` → grava o `.dat` → tira da lista. O dono recebe o estado no próximo login.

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
| Invulnerabilidade do JNPC | `JnpcPlayer.isInvulnerableTo` e `JnpcPlayer.hurtServer` |
| Permissão dos comandos | `Commands.LEVEL_GAMEMASTERS` em `IStillHereCommand.register` |
| Textos dos comandos | `IStillHereCommand` |
| JNPC no TAB, no limite ou nas mensagens de entrada e saída | apagar o mixin correspondente do `i_still_here.mixins.json` |
| Exigir ou não o mod no cliente | `ModNetwork` (um pacote `optional()` deixaria entrar sem o mod) |
| Versão do protocolo de rede do mod | `ModNetwork.PROTOCOL_VERSION` |

---

## 4. Como testar

1. **Build:** `./gradlew build` (o `.jar` fica em `build/libs/i_still_here-<versão>.jar`).
2. **Servidor:** `./gradlew runServer`. Na primeira vez, aceite a EULA em `run/eula.txt`; para contas sem login, `online-mode=false` em `run/server.properties`.
3. **Clientes:** `./gradlew runClientAlice` e `./gradlew runClientBob` entram sozinhos em `localhost` com esses nomes. `./gradlew runClient` abre um cliente comum, no menu.
4. **Skins:** no modo offline não há skin própria; o jogo escolhe uma skin padrão pelo UUID. Como o JNPC tem o mesmo UUID, a skin padrão bate.

### Teste automático (console por arquivo)

O servidor lê comandos de um arquivo, e derrubar o processo do cliente simula o logout:

```
tail -f run/console-in.txt | ./gradlew runServer      # num terminal (Git Bash)
echo "istillhere list" >> run/console-in.txt           # manda um comando ao servidor
```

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
| **`TODO(faseN)`** | Marcação no código de algo que será feito na fase N. |
