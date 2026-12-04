# Guia do Código — I Still Here

Atualizado na **Fase 1 (MVP)**: o JNPC aparece no logout e some no login.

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

### `src/main/java/dev/istillhere` (código do servidor e comum)

| Arquivo | Papel |
|---|---|
| `IStillHere.java` | **Entrypoint.** Registra os eventos e o comando. Comece a leitura por aqui. |
| `jnpc/JnpcManager.java` | **O cérebro.** Decide quando criar e remover JNPCs, e mantém a lista salva. |
| `jnpc/JnpcPlayer.java` | O JNPC em si: um `ServerPlayer` (jogador falso) invulnerável e parado. |
| `jnpc/JnpcConnection.java` | A "conexão de mentira" do JNPC: descarta pacotes e faz a limpeza de saída. |
| `data/JnpcRecord.java` | A "ficha" de um JNPC: perfil (UUID, nome, skin) e aparência. |
| `data/JnpcSavedData.java` | A lista de fichas, salva em `world/data/i_still_here_jnpcs.dat`. |
| `command/IStillHereCommand.java` | Comandos `/istillhere list` e `/istillhere clear <jogador>`. |
| `mixin/PlayerListMixin.java` | JNPCs fora do limite de jogadores e sem a mensagem "entrou no jogo". |
| `mixin/ServerGamePacketListenerImplMixin.java` | Sem a mensagem "saiu do jogo" quando o JNPC sai. |
| `mixin/ClientboundPlayerInfoUpdatePacketMixin.java` | Esconde os JNPCs do TAB, mantendo a skin. |
| `mixin/ServerLoginPacketListenerImplAccessor.java` | Lê quem está no meio do login (campo privado do jogo). |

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

### Desligamento, reinício e crash

- **Desligamento normal:** `SERVER_STOPPING` liga a flag `serverStopping`.
  - Quem estava online **não** vira JNPC.
  - Os JNPCs que já existiam saem, salvam o `.dat` e **continuam na lista**.
- **Início do servidor:** `SERVER_STARTED` → `onServerStarted` recria cada JNPC da lista. Fichas que não servem mais (sem `.dat`, jogador banido) são apagadas.
- **Crash:** jogadores (falsos ou não) não ficam gravados nos chunks, então não sobra JNPC órfão. No reinício, a lista recria os JNPCs a partir do `.dat`, sem duplicar itens.
- **Pior caso:** o servidor cai entre um logout e a gravação da lista. Aquele JNPC não volta, mas o jogador não perde nada.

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
| Quanto esperar o jogador real sair antes de desistir | `JnpcManager.MAX_WAIT_TICKS_FOR_LOGOUT` |
| Invulnerabilidade do JNPC | `JnpcPlayer.isInvulnerableTo` e `JnpcPlayer.hurtServer` |
| JNPC parado ou se mexendo (física, fome) | comentário da classe `JnpcPlayer` (chamar `doTick()`) |
| Permissão dos comandos | `Commands.LEVEL_GAMEMASTERS` em `IStillHereCommand.register` |
| JNPC no TAB, no limite ou nas mensagens de entrada e saída | apagar o mixin correspondente do `i_still_here.mixins.json` |
| Textos dos comandos | `IStillHereCommand` |

> Ainda não há arquivo de configuração para o host do servidor; os valores acima são constantes no código.
> `TODO(fase5)`: arquivo de config com os limites e percentuais.

---

## 4. Como testar (Fase 1)

1. **Build:** `./gradlew build`
2. **Servidor:** `./gradlew runServer`
   - Na primeira vez, aceite a EULA em `run/eula.txt`.
   - Em `run/server.properties`, ponha `online-mode=false` para testar com contas sem login.
3. **Clientes:** `./gradlew runClient --args="--username Alice"` e, em outro terminal, `--username Bob`.
   - Conecte os dois em `localhost`.
4. **Skins:** no modo offline não há skin própria; o jogo escolhe uma skin padrão pelo UUID. Como o JNPC tem o mesmo UUID, a skin padrão bate. Para conferir uma skin real, use contas originais com `online-mode=true`.

O roteiro completo dos critérios de aceite está no resumo da Fase 1.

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
| **Tag** | Grupo nomeado de blocos ou itens (ex.: "todos os minérios"), definido por datapack. *Usado a partir da Fase 3.* |
| **Loot table** | Tabela que define o que cai de um bloco, mob ou baú. *Usado a partir da Fase 3.* |
| **Brigadier** | Biblioteca de comandos do Minecraft (árvore de `literal` e `argument`). |
| **OP / nível de permissão** | Operador do servidor. Os comandos do mod exigem nível 2, o padrão de OP. |
| **`TODO(faseN)`** | Marcação no código de algo que será feito na fase N. |
