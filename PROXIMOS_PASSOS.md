# Próximos passos — I Still Here

Atualizado em 2026-12-04: Fase 1 concluída; investigação da Fase 2 concluída. Este arquivo é a ponte entre conversas: leia junto com o `CLAUDE.md` e o `GUIA_DO_CODIGO.md`.

---

## Estado atual

**Fase 1 (MVP) concluída e testada.** Commits no git; `./gradlew build` passa.

| Item | Como foi verificado |
|---|---|
| Logout gera JNPC com estado idêntico | Teste automatizado: `runClient` com `--quickPlayMultiplayer`, depois derrubar o processo do cliente |
| Login remove o JNPC e devolve o estado (posição incluída) | Teste automatizado |
| Reinício normal com JNPC ativo | Teste automatizado |
| Crash (processo morto) com JNPC ativo | Teste automatizado |
| `/istillhere list` e `/istillhere clear <jogador>` | Teste automatizado |
| Visual (skin, equipamento, fora do TAB), dois JNPCs e entra-e-sai rápido | Testes manuais do usuário |

---

## Fase 2: investigação concluída (aguardando confirmação do plano para codar)

Tudo abaixo foi conferido nos fontes decompilados da 1.21.11 e da Fabric API 0.141.7. Nenhum código da Fase 2 foi escrito ainda.

### Achados técnicos

**Andar (movimento)**
- No servidor, `Player.canSimulateMovement()` e `isEffectiveAi()` são `true`. Então `LivingEntity.aiStep()` chama `travel(new Vec3(xxa, yya, zza))`.
- Logo, basta preencher `zza` (frente), `xxa` (lado), `setJumping(...)` e `setYRot`/`yHeadRot`, e rodar `ServerPlayer.doTick()` a cada tick. É a abordagem do Carpet.
- Enquanto anda, atualizar o rastreio de chunks e entidades a cada ~10 ticks com `level().getChunkSource().move(jnpc)`, como faz o Carpet.

**Caminho (pathfinding)**
- `PathFinder`/`WalkNodeEvaluator`/`GroundPathNavigation` exigem um `Mob` (`NodeEvaluator.prepare(region, Mob)`).
- Abordagem escolhida: um **mob "fantasma"** do tamanho de um jogador, nunca adicionado ao mundo, posicionado no JNPC só para chamar `getNavigation().createPath(BlockPos, int)`.
- O JNPC segue os nós do caminho: vira para o próximo nó, anda para frente e pula se o nó estiver mais alto ou se bater de lado.
- O JNPC **não abre portas** na Fase 2.

**Livro**
- O texto chega em `ServerGamePacketListenerImpl.handleEditBook`, que chama `updateBookContents(List<FilteredText>, int slot)` (privado) na thread do servidor; o sign usa `signBook`.
- **Não há evento da Fabric API** para isso. É preciso um mixin `@Inject(at = TAIL)` em `updateBookContents` para validar e avisar erros no chat.
- Componentes usados: `DataComponents.WRITABLE_BOOK_CONTENT` (livro editável) e `WRITTEN_BOOK_CONTENT` (assinado). A marca do dono vai em `DataComponents.CUSTOM_DATA`; o nome em `CUSTOM_NAME`.
- **As tarefas valem pelo livro no inventário no logout.** O JNPC nasce com o inventário e lê o próprio livro; não há armazenamento extra.
  - Livro com dono diferente: ignorado.
  - Sem livro: JNPC parado, como na Fase 1.
- **Dono:** gravado na primeira edição feita pelo jogador.
- **"Livro já entregue":** guardado com a **Fabric Data Attachment API** (attachment persistente no jogador, salvo no `.dat`).
- **Receita:** JSON no datapack do mod, sem código. "Carne de animal" = tag própria do mod que inclui `c:foods/raw_meat` e `c:foods/cooked_meat` (tags de convenção da Fabric, existentes na 0.141.7).

**Física e fome**
- `ServerPlayer.doTick()` chama `super.tick()` (física, efeitos) e `foodData.tick(this)`.
- `Player.foodData` é `protected` e pode ser trocado no construtor do `JnpcPlayer`, **antes** do `load()`, para que o `.dat` seja lido nele.
- Fome congelada: subclasse de `FoodData` com `tick` e `addExhaustion` sem efeito (`TODO(fase3)`).
- **JNPC sem tarefas não roda `doTick()`**: congelado, com estado idêntico, como na Fase 1.

**Portal e dimensões**
- Evento `ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD(player, origin, destination)` da Fabric API.
- `Entity.portalProcess` é **público**, com `getEntryPosition()`: o bloco do portal por onde o alvo entrou.
- **Armadilha:** `ServerPlayer.teleport` liga `isChangingDimension = true` e espera o cliente confirmar (`handleAcceptTeleportPacket` → `hasChangedDimension()`). O JNPC não tem cliente: chamar `hasChangedDimension()` logo após a troca de dimensão, como o Carpet faz.

**Base**
- `ServerPlayer.getRespawnConfig()` → `RespawnConfig(LevelData.RespawnData(GlobalPos, yaw, pitch), forced)`: cama ou âncora.
- Sem ele: `server.getWorldData().overworldData().getRespawnData()`, o spawn do mundo.

**Viagem para casa (simulação preguiçosa mínima)**
- Reaproveita a Fase 1. Sem jogador por perto, o JNPC é levado à base e sai do mundo; o `.dat` é gravado já com a posição da base.
- A ficha fica na lista salva com estado "viajando" e hora de chegada (distância ÷ velocidade de caminhada, com escala 1:8 do Nether).
- Na hora de chegada, o JNPC reaparece pela criação normal da Fase 1.
- Ajuste necessário: `JnpcManager.onJnpcRemoved` não pode apagar a ficha quando a saída é por viagem.

### Plano curto da Fase 2 (um commit por etapa)

1. **Física e fome congelada:** `doTick` só com tarefas, `FoodData` congelado, atualização de chunks enquanto anda.
2. **Livro:** entrega no primeiro login (attachment), nome e marca do dono, receita no datapack com tag de carnes, mixin de edição com validação e erros no chat.
3. **Leitura das tarefas** do livro no nascimento do JNPC (português e inglês; ordem das linhas = prioridade).
4. **Movimento:** mob fantasma para o caminho; o JNPC segue os nós.
5. **Patrulhar:** pontos aleatórios dentro do raio, em volta da base.
6. **Seguir:**
   - andar atrás do alvo e atravessar o portal do Nether;
   - desistir no End, em dimensão fora da lista, com `/tp`, pérola, morte, logout ou 10 s sem chegar ao portal;
   - mensagem do JNPC para o jogador seguido.
7. **Viagem para casa:** sair do mundo sem ninguém ver, hora de chegada, reaparecer na base.
8. **Config mínima do servidor:** dimensões permitidas para seguir (padrão: mundo normal e Nether), raio máximo da patrulha, 10 s do portal, velocidade de viagem.
9. **Fechamento:** `/istillhere list` com tarefa e estado (parado, patrulhando, seguindo, viajando), logs, comentários, `GUIA_DO_CODIGO.md` e testes.

**Mixins novos:** edição do livro (obrigatório). Talvez um accessor, se algum campo não for acessível.

### Critérios de aceite propostos

1. **Livro:** entregue no primeiro login e não de novo; erro de texto avisado no chat; a receita de reposição funciona.
2. **Patrulha:** com `patrulhar 16`, o JNPC anda em volta da cama sem sair do raio; sem cama, em volta do spawn do mundo; com âncora, no Nether.
3. **Seguir:** com `seguir Bob`, o JNPC segue o Bob, inclusive pelo portal do Nether.
4. **Desistir:** Bob no End ou usando `/tp` → o JNPC avisa o Bob e viaja para casa.
5. **Estado do dono:** volta com inventário, XP e fome idênticos; a posição é a do JNPC, ou a base se ele estava viajando.
6. **Fase 1 intacta:** reinício, crash e entra-e-sai rápido continuam funcionando, inclusive com JNPC viajando.
7. **Build e documentação:** `./gradlew build` passa, commits pequenos, tudo comentado e `GUIA_DO_CODIGO.md` atualizado.

---

## Decisões da Fase 2 (confirmadas pelo usuário)

Todas registradas no `DESIGN.md` (seções "Livro To Do List" e "Regras de patrulha e seguir").

1. Livro: Livro e Pena comum com nome e marca escondida (UUID do dono).
2. Texto: uma tarefa por linha, português ou inglês, ordem = prioridade.
3. Base: ponto de respawn (cama ou âncora); sem ele, spawn do mundo.
4. Seguir: atravessa portal do Nether atrás do alvo; End e dimensões fora da lista configurável = desiste e avisa; desistência leva à "viagem para casa" pela simulação preguiçosa (mínima, antecipada da Fase 4).
5. Fome congelada na Fase 2.

---

## Pendências conhecidas (para fases futuras)

- **Sono:** JNPCs contam para o sono (`playersSleepingPercentage`) e podem impedir pular a noite. Proposto: Fase 5.
- **`/list` do vanilla:** o JNPC aparece e conta (ex.: "1 of a max of 20"); o limite de entrada não é afetado. Proposto: Fase 5.
- **Chunks:** o JNPC mantém chunks carregados ao redor dele (distância 2). A simulação preguiçosa da Fase 4 deve eliminar isso.
- **Evento DISCONNECT da Fabric:** não dispara quando um JNPC sai, porque a `JnpcConnection` substitui o método onde a Fabric o dispara. Só importa se outro mod depender dele (Fase 5, compatibilidade).
- **Pasta `run/` compartilhada:** cliente e servidor de teste usam a mesma pasta. Dá para separar no `build.gradle`, se incomodar.
- **Pequenos itens:** `LICENSE` (CC0 do template), ícone do template e pacote provisório `dev.istillhere`; o usuário decide.

---

## Lições técnicas da Fase 1 (não esquecer)

- **Ordem do logout:** a Fabric dispara `ServerPlayConnectionEvents.DISCONNECT` **antes** de o jogo salvar o `.dat` e tirar o jogador da lista, às vezes fora da thread principal. Por isso o JNPC é criado no tick seguinte, depois que o jogador real sumiu (`JnpcManager.onServerTick`).
- **Estado do jogador:** nunca copiar à mão. O JNPC lê e grava `playerdata/<uuid>.dat`; o login vanilla com "logado de outro lugar" faz a troca.
- **TAB:** na 1.21.11, `allowsListing()` não esconde do TAB (só da lista de servidores). O campo `listed` do `ClientboundPlayerInfoUpdatePacket` é sempre `true`; por isso existe um mixin.
- **Saved data:** `SavedDataType` com `DataFixTypes` nulo funciona porque a Fabric API trata esse caso.
- **Conexão falsa:** sem canal de rede, a `Connection` original nunca termina a desconexão; a `JnpcConnection.handleDisconnection` faz a limpeza direto.
