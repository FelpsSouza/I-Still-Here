# I Still Here — histórico de problemas e soluções

Registro, para estudo, dos problemas encontrados desde a Fase 1, com a causa e a solução aplicada. Cada entrada segue o formato:

- **Problema:** o que deu errado ou o que travava o caminho.
- **Causa:** por que acontecia.
- **Solução:** o que foi feito.
- **Lição:** o que levar para os próximos mods ou fases.

Onde ver mais: `PROXIMOS_PASSOS.md` (achados de cada etapa), `GUIA_DO_CODIGO.md` (onde está cada coisa no código) e o próprio código (comentários em português).

Este arquivo é atualizado a cada etapa. Entradas novas entram no fim da fase em andamento.

---

## 0. O começo: versão e loader errados

**Problema:** as Fases 1 a 3 foram feitas em **Fabric** na **Minecraft 1.21.11**, mas o modpack alvo (All The Mods) roda em **NeoForge** na **26.1.2**. O erro só foi descoberto depois.
**Causa:** a versão e o loader não foram conferidos com o modpack antes de começar.
**Solução:** o código Fabric ficou guardado na tag `v0.3.0-mc1.21.11`, como referência de lógica. O mod foi reconstruído em NeoForge 26.1.2, fase por fase, com os mesmos critérios de aceite. O Sinytra Connector (ponte Fabric → NeoForge) foi descartado: o mod mexe a fundo no jogador, na conexão e no salvamento.
**Lição:** antes da primeira linha de código, confira a versão exata do jogo e o loader **do modpack alvo** e fixe os dois no `CLAUDE.md`. Uma API de mod não roda em outro loader.

---

## Fase 1 — JNPC no logout e no login

### Ordem do logout
**Problema:** criar o JNPC no evento de logout fazia ele existir ao mesmo tempo que o jogador real.
**Causa:** o evento de logout dispara **antes** de o jogo gravar o arquivo do jogador (`.dat`) e tirá-lo da lista. Na Fabric, às vezes fora da thread principal.
**Solução:** o JNPC é criado no **tick seguinte**, quando o jogador real já sumiu (`JnpcManager.onServerTick`). No NeoForge, `PlayerLoggedOutEvent` dispara no começo de `PlayerList.remove`, e a mesma solução vale.
**Lição:** num evento, descubra em que momento exato ele roda (antes ou depois de quê) lendo os fontes. "Logout" não quer dizer "já saiu".

### Copiar o estado do jogador
**Problema:** copiar inventário, vida, efeitos etc. à mão perderia dados (e dados de outros mods).
**Solução:** o JNPC **lê e grava o próprio `playerdata/<uuid>.dat`**. No login, o caminho do jogo para "logado de outro lugar" faz a troca. Nunca existem duas entidades com o mesmo UUID.
**Lição:** use o caminho de salvamento do próprio jogo em vez de copiar campo por campo. Assim os dados de outros mods vêm junto.

### JNPC aparecendo no TAB
**Problema:** o JNPC aparecia na lista de jogadores (TAB).
**Causa:** na 1.21.11, `allowsListing()` só esconde da lista de servidores. O campo `listed` do pacote de informações do jogador é sempre verdadeiro.
**Solução:** mixin no pacote (`ClientboundPlayerInfoUpdatePacketMixin`). O limite de jogadores e as mensagens de entrar e sair também precisaram de mixin, porque não há evento equivalente.
**Lição:** um método com nome promissor pode não fazer o que parece; confira nos fontes. Mixin só quando não existe evento.

### Conexão falsa
**Problema 1 (Fabric):** sem canal de rede, a conexão original nunca terminava a desconexão.
**Solução:** `JnpcConnection.handleDisconnection` faz a limpeza direto.
**Problema 2 (NeoForge):** o NeoForge confere todo pacote de mod lendo `connection.channel()`, e o JNPC não tem canal.
**Solução:** sem mixin, com `new EmbeddedChannel(connection)` (como faz o `GameTestHelper` do NeoForge) mais `NetworkRegistry.configureMockConnection`.
**Lição:** quando o loader tem utilitários de teste, procure neles. Eles costumam resolver o problema de "jogador sem cliente".

### O servidor esperando um cliente que não existe
**Problema:** na 26.1.2 o servidor espera o cliente avisar que carregou (`hasClientLoaded()`), e o JNPC nunca avisa.
**Solução:** `markClientLoaded` e `isClientAuthoritative() = false` (resolvido de vez na Fase 2).
**Lição:** um jogador falso precisa "fingir" cada passo que o cliente faria. A cada versão nova, procure novos passos desse tipo.

### Teclado do servidor de teste
**Problema:** os comandos digitados no console do `runServer` não chegavam ao jogo.
**Causa:** o ModDevGradle não repassa o teclado.
**Solução:** `standardInput = System.in` no `build.gradle`. Isso permite o teste automático com `tail -f run/console-in.txt | ./gradlew runServer`.

### Desligamento e crash
**Problema:** `PlayerList.removeAll()` percorre a lista por índice e pode pular um JNPC no desligamento.
**Solução:** sem perda, porque o `saveAll()` já gravou antes. Os JNPCs ativos ficam numa lista salva (`world/data/i_still_here/jnpcs.dat`) e são recriados no início seguinte, inclusive depois de um crash.

---

## Fase 2 — Livro, patrulhar, seguir, pillagers

### O JNPC não andava
**Problema:** o jogador falso ficava parado ou voltava para a posição anterior.
**Causa:** o `tick()` da conexão devolve o jogador à última posição confirmada pelo cliente.
**Solução:** chamar `doTick()` no `tick()` do JNPC, preencher `zza`/`xxa` (frente e lado) e o pulo, como no Carpet. A cada ~10 ticks, atualizar o rastreio de chunks (`getChunkSource().move`).
**Lição:** o jogador do servidor é movido pelo cliente. Sem cliente, é preciso fazer o que o cliente faria.

### Pathfinding sem ser um mob
**Problema:** o pathfinding do jogo (`PathFinder`, `GroundPathNavigation`) exige um `Mob`, e o JNPC é um jogador.
**Solução:** um **mob "fantasma"** do tamanho de um jogador, nunca adicionado ao mundo, posicionado no JNPC só para calcular o caminho. O JNPC segue os nós do caminho.
**Lição:** dá para reaproveitar uma peça do jogo "emprestando" uma entidade que nunca entra no mundo.

### Edição do livro sem evento
**Problema:** não existe evento para "o jogador editou um livro" (nem na Fabric, nem no NeoForge).
**Solução:** mixin no fim de `updateBookContents` (`BookEditMixin`), para validar o texto e avisar os erros no chat.

### Troca de dimensão travada
**Problema:** depois de atravessar um portal, o JNPC ficava "trocando de dimensão" para sempre.
**Causa:** `ServerPlayer.teleport` liga `isChangingDimension` e espera o cliente confirmar.
**Solução:** chamar `hasChangedDimension()` logo após a troca (no `PlayerChangedDimensionEvent`), como o Carpet.

### Distinguir portal de /tp
**Problema:** o JNPC seguindo precisava saber se o alvo entrou num portal ou foi teleportado.
**Solução:** `Entity.portalProcess` diz por qual bloco de portal o alvo entrou. Só a travessia por portal liga a "espera de portal" (`isOnPortalCooldown`).

### "Vila" sem aldeão
**Problema:** um sino sozinho não fazia o jogo reconhecer uma vila.
**Causa:** `ServerLevel.isVillage` só conta pontos **ocupados** por aldeões.
**Solução:** usar a mesma regra do jogo. Para o Mau Presságio, `MobEffectEvent.Applicable` com `DO_NOT_APPLY` é a rede de segurança contra raid.

### Vida baixa depois do golpe letal
**Problema (teste manual):** o JNPC voltava para casa com 1/3 de coração e não se curava. Parecia "passivo", e o próximo golpe o mandava para casa de novo.
**Causa:** a fome estava congelada (Fase 2), então não havia regeneração.
**Solução:** aceito até a Fase 3, quando a fome real trouxe a regeneração.
**Lição:** desligar um sistema do jogo (fome) desliga também o que depende dele (cura).

---

## Fase 3 — Coleta, Baú de Expedição, fome

### Capturar os drops do que o JNPC quebra
**Problema (Fabric):** não havia evento para capturar os itens e o XP de um bloco quebrado.
**Solução (Fabric):** mixins em `Block.popResource` e `popExperience`, ativos só enquanto um JNPC quebra.
**Solução (NeoForge):** o `BlockDropsEvent` faz isso sem mixin.
**Lição:** ao trocar de loader, procure de novo os eventos. Um mixin antigo pode virar evento.

### Quebrar "como um jogador"
**Problema:** quebrar o bloco direto (`removeBlock`) ignoraria claims, proteção do spawn e logs.
**Solução:** quebrar pelo `ServerPlayerGameMode` (START, esperar o progresso real da ferramenta, STOP), o mesmo caminho do clique do jogador. Ele dispara `LeftClickBlock` e `BreakBlockEvent` (claims e logs). No ar, a quebra é 5x mais lenta, então o JNPC precisa estar no chão.

### Fome que não descia
**Problema:** o JNPC andando não gastava fome.
**Causa:** andar só gasta fome pelo pacote de movimento do cliente (`checkMovementStatistics`).
**Solução:** um custo-base de fome por tarefa (`hunger.work_cost`, `walk_cost`, `hunt_wait_cost`).

### Crash no meio de um depósito
**Problema:** um crash entre "tirar da bolsa" e "pôr no baú" poderia duplicar ou perder itens.
**Solução:** **não forçar gravações avulsas.** A bolsa (no `.dat`) e o baú (no chunk) são gravados juntos na gravação automática; num crash, os dois voltam ao mesmo ponto.
**Lição:** consistência vem de gravar as duas pontas juntas, não de gravar mais vezes.

---

## Fase 4 — Simulação longe, risco, morte

### O JNPC mantinha o mundo carregado
**Problema:** o JNPC carregava chunks e fazia monstros nascerem em volta dele, como um jogador real.
**Causa:** todo jogador no mundo ganha do jogo (`DistanceManager.addPlayer`) um ticket de carregamento e um de simulação, e conta para o spawn natural.
**Solução:** a simulação preguiçosa. Sem jogador real por perto, o JNPC **sai do mundo** e vira só dados (`FarSimulation`); a conta é feita pelo tempo decorrido.

### JNPC piscando no morro
**Problema:** um jogador 40 blocos acima, num morro, fazia o JNPC aparecer e sumir a cada segundo.
**Causa:** a distância "perto" era medida só na horizontal.
**Solução:** distância em 3D, com uma folga de 4 blocos.
**Lição:** em regras de "perto/longe" com histerese (entrar e sair), use a mesma régua nos dois sentidos e uma folga.

### Previsão e conta de verdade diferentes
**Problema:** o fim previsto na saída e a conta feita na volta precisavam dar o mesmo resultado.
**Solução:** o sorteio usa uma **semente fixa da sessão**.

---

## Fase 5 — Equilíbrio (em andamento)

### Animais longe "sumindo" da conta
**Problema (teste):** a caça longe anotava 0 ou 1 animal, com vacas perto do JNPC.
**Causa:** a contagem mede a distância a partir da **base**, não do JNPC. As vacas estavam a mais de 16 blocos da base.
**Solução:** nenhuma no código (a regra está certa). As vacas do teste foram postas perto da base.
**Lição:** antes de achar um bug, confira de onde a regra mede.

### Itens perdidos com a bolsa de 1 espaço
**Problema (teste):** 2 itens perdidos na luta longe.
**Causa:** o esqueleto solta osso e flecha, e a flecha não cabia nem na bolsa recém-esvaziada (uma ida ao baú só).
**Solução:** `FarDeposit.depositAndInsert`, que repete a ida ao baú enquanto sobrar item e o baú aceitar.
**Lição:** teste com o caso extremo (bolsa de 1 espaço). Ele mostra o que o caso normal esconde.

### Lag com todas as árvores de uma vez
**Problema:** na volta ao mundo, todas as árvores da patrulha longe sumiam no mesmo tick.
**Solução (pedido do usuário):** uma fila de 2 árvores por tick; árvores com mais de 128 blocos somem aos poucos, 32 blocos por tick.

### O pinheiro gigante não era árvore
**Problema (teste):** o pinheiro gigante não era cortado, nem ao vivo nem longe.
**Causa:** na 26.1.2, a tag `#minecraft:dirt` tem só terra, terra grossa e terra enraizada. O pinheiro gigante nasce em **podzol**, que fica em `#minecraft:grass_blocks`.
**Solução:** a tag própria `i_still_here:jnpc_tree_soil` (padrão `#minecraft:substrate_overworld`: terra, grama, podzol, micélio, lama, musgo).
**Lição:** o conteúdo das tags do jogo muda entre versões. Abra o JSON da tag na versão certa em vez de confiar no nome.

### Desgaste 15% maior sem evento
**Problema:** o NeoForge 26.1.2 não tem evento de desgaste de item.
**Solução:** um mixin em `ItemStack.processDurabilityChange`, por onde passa todo desgaste do jogo (`ItemStackWearMixin`). Ao vivo, a fração de cada item fica guardada e só pontos inteiros são aplicados. Longe, a conta já sai arredondada. Enquanto a conta longe aplica o desgaste, o mixin fica desligado, para não cobrar duas vezes.
**Lição:** "15% de 1 ponto" arredondado para baixo é sempre zero. Quando o valor chega aos poucos, acumule a fração.

### Testes atrapalhados pela própria tarefa
**Problema (teste):** comandos `debug break` se perdiam porque o JNPC estava ocupado cortando árvores na patrulha.
**Solução:** testar com uma tarefa controlada e medir pela estatística do próprio jogo ("picareta usada").
**Lição:** num teste, isole o que está medindo e use um contador do jogo como referência.

### O JNPC cava embaixo dos próprios pés
**Problema (visto no Watcher):** no "minerar pedra" com chão de pedra, o JNPC quebrava o bloco em que pisava, caía e repetia, até a camada 111.
**Causa:** num chão liso, a única face aberta de cada bloco é a de cima, e o "lugar para ficar de pé" escolhido era em cima do próprio alvo. A regra "não abre buraco para baixo" valia só para os blocos de acesso.
**Solução:** `BlockReach.canHitSafely` recusa o bloco que segura o JNPC (pela caixa de colisão dele, que pode pisar em até 4 blocos), e o `approachPoint` nunca põe o JNPC em cima do alvo: ele fica no bloco vizinho e alcança de lado, como um jogador. Testado: 14 pedras do chão quebradas e o JNPC sempre na mesma altura.
**Lição:** um teste visual (o Watcher) mostra o que o log não mostra; o log só dizia "bloco quebrado".

### Troncos flutuando: árvores altas e cortes interrompidos
**Problema (teste e Watcher):** o JNPC começou a cortar um pinheiro ao vivo e saiu do mundo no meio. Os troncos de cima ficaram flutuando, e o corte não era retomado. Mesmo sem interrupção, a torre de blocos (até 8) não chegava ao topo de troncos de 20 a 30 blocos.
**Causa:** duas. (1) A torre comum foi pensada para galhos e folhas, não para um tronco gigante. (2) Sem a base, a árvore nem era mais reconhecida como "natural" (a regra procura o tronco de baixo e as folhas), então ninguém terminava o resto.
**Solução (decisões do usuário: "caracol e torre de reserva" e "terminar na volta"):** em troncos 2x2 altos o JNPC sobe por uma **escada caracol** aberta dentro do próprio tronco (`TrunkSpiral`: cada degrau sobe 1 bloco e passa para a coluna vizinha) e corta tudo na descida, como um jogador. Se a escada não serve, a torre tem um limite próprio para troncos (`gather.max_tree_pillar_height`, 24). Ao começar o corte, os troncos da árvore são anotados no jogador (`TreeCut`, um attachment gravado no `.dat`); se ele sai do mundo no meio, a escada o põe no chão da entrada antes de gravar, e na volta a patrulha retoma a mesma árvore pelos mesmos degraus. Um degrau que falha duas vezes vira "topo": ele corta dali para baixo. Testado: pinheiro gigante (21 andares, 85 troncos) e árvore da selva gigante interrompida no meio e retomada; nenhum tronco sobrou e o JNPC terminou com a vida cheia.
**Lição:** um estado que só existe na memória (a lista de troncos a cortar) some quando o JNPC sai do mundo; se o trabalho pode ser interrompido, anote o que falta em algo que é gravado.

### Folhas demais e o podzol do pinheiro gigante
**Pedido do usuário (Watcher):** depois de uma árvore grande, o JNPC passava muito tempo quebrando a copa inteira (mais de 250 folhas), e replantar o pinheiro gigante espalha podzol em volta.
**Solução:** numa árvore 2x2, ele para de quebrar folhas assim que tem as 4 mudas; sem mudas suficientes e sem folhas ao alcance, ignora o resto. Mudas da tag `i_still_here:jnpc_no_square_replant` (padrão: muda de pinheiro) nunca são plantadas em 2x2: as mudas ficam na bolsa. O pinheiro comum 1x1 continua sendo replantado.
**Lição:** uma tag no lugar de "se for pinheiro" deixa o host incluir árvores de outros mods que tenham o mesmo problema.

### Rendimento decrescente: medir um tempo pelo console
**Problema (teste):** para conferir os 70% e o cansaço, era preciso cronometrar a quebra de um bloco, e o log do servidor só tem segundos.
**Solução:** um bloco lento (obsidiana com picareta de diamante, 9,4 s para um jogador), um script que pergunta ao servidor a cada 0,25 s se o bloco ainda está lá, e a comparação entre rodadas (o atraso do console, ~1,5 s, é o mesmo em todas). Longe, o freio e o tempo de andar foram mudados só durante o teste, para o tempo (e não a falta de blocos) ser o limite.
**Lição:** num teste de tempo, escolha um caso em que o efeito medido domina o resto (andar, atraso do console) e compare rodadas iguais.

### Baú de teste "quebrado" e Baú de Expedição apagado
**Problema (visto no Watcher):** o baú duplo de teste apareceu partido ao meio, e o JNPC dizia "não há Baú de Expedição" logo depois de ele ser gravado.
**Causa:** erros do teste, não do mod. As metades `type=left/right` estavam invertidas (virado para o norte, a "esquerda" fica a oeste). E o Baú de Expedição fica gravado no próprio livro: trocar o livro por comando logo depois apagou a gravação.
**Solução:** metades certas e `debug setchest` sempre DEPOIS de trocar o livro.
**Lição:** quando o estado mora num item (o livro), substituir o item apaga o estado.

### A palavra "dono"
**Problema (apontado pelo usuário):** falas e avisos do mod chamavam o jogador de "dono" do JNPC. Fora de contexto, isso pode remeter a temas como escravidão.
**Solução:** as falas, os avisos, os comentários da config e os comentários do código passaram a dizer "jogador" ("o Jogador" nas falas do JNPC). Os nomes em inglês do código (`owner`) ficaram, por serem identificadores. O `DESIGN.md` e o `CLAUDE.md` mudam no fechamento da fase. Falta o comando para o jogador escolher como quer ser chamado.
**Lição:** o vocabulário do mod também é design: palavras com peso histórico pedem cuidado mesmo em comentários.

### 24 h longe: o JNPC voltou e continuou trabalhando
**Problema (teste):** o cálculo longe disse "sessão acabou por inatividade", mas o JNPC voltou ao mundo e retomou a patrulha.
**Causa:** o comando de teste `debug farclock` adianta só o relógio longe; a checagem ao vivo usa o começo da sessão, que não andou. Duas contas do mesmo fato discordaram. (Antes disso, o JNPC tinha saído do mundo com o Watcher por perto: espectador não segura o JNPC no mundo, só um jogador "de verdade".)
**Solução:** quando o cálculo longe termina em inatividade, o JNPC fica marcado para sair na volta, sem depender da segunda conta.
**Lição:** quando duas partes do código decidem a mesma coisa, a primeira decisão deve ser levada adiante, não recalculada.


### A noite que não passava
**Problema (teste da etapa 6):** o Watcher deitou à meia-noite com o JNPC no mundo e o relógio não andou: parecia que o JNPC ainda impedia a noite de passar.
**Causa:** a gamerule `advance_time` estava desligada, sobra de testes anteriores. Sem ela, o jogo acorda quem dormiu, mas não pula a noite.
**Solução:** ligar a gamerule só durante o teste (e desligar depois). A noite passou, com o JNPC presente.
**Lição:** antes de concluir que o código falhou, confira o estado do mundo de teste; regras mudadas em testes antigos continuam valendo.
### A patrulha pacífica que lutava cortando árvore
**Problema:** com a patrulha pacífica pronta, o JNPC fugia dos monstros, mas no meio do corte de uma árvore levava flechadas, comia pão para se curar e não fugia.
**Causa:** o corte de árvore da patrulha é outro comportamento (o mesmo do "coletar"), que devolve o controle à patrulha no fim. Enquanto ele rodava, o cérebro perguntava "qual é a patrulha atual?" e a resposta era "nenhuma": as regras do modo pacífico sumiam.
**Solução:** cada comportamento diz quem ele vai retomar (`resumesTo`), e o cérebro segue essa cadeia até achar a patrulha.
**Lição:** um "trabalho de dentro" de outra tarefa precisa herdar as regras dela. Também nesse teste: parar para se defender ao lado de um creeper matou o JNPC; para o creeper, fugir é sempre melhor que lutar encurralado.

### Troncos flutuando e a torre que não subia
**Problema:** coletando madeira, o JNPC pulava troncos altos ("o caminho acabou antes de chegar") e não montava a torre, mesmo com tábuas no inventário.
**Causa:** três coisas juntas. A torre só usava blocos da bolsa, e a bolsa estava vazia. A lista de blocos da torre não tinha tábuas. E, depois de corrigidas essas duas, a conta "quantos blocos a mais para alcançar aquele tronco" começava do chão: encontrava os blocos da própria torre na coluna, achava a coluna "ocupada" e respondia 0. O JNPC descia e montava outra torre baixa.
**Solução:** a torre usa a bolsa e depois o inventário, e cada bloco volta para onde saiu (a "dívida" fica gravada junto com o inventário). A tag ganhou tábuas e pedras. A conta de subir mais começa da altura atual da torre.
**Lição:** um teste novo (bolsa vazia, inventário cheio) revelou um defeito antigo escondido: o "subir mais" nunca tinha funcionado, porque os testes anteriores sempre tinham árvores baixas.

### A ponte que não começava e a ponte que sumia com o JNPC em cima
**Problema (teste e relato do usuário):** o JNPC via a árvore do outro lado do vão, corria até a beira e desistia sem fazer a ponte. Depois de corrigido, desmontou a ponte inteira de uma vez com ele em cima, e caiu.
**Causa:** (1) o machado de ferro do Bob estava quase quebrado (3 de durabilidade, abaixo do mínimo de 10). Sem ferramenta, o JNPC achava que não conseguiria quebrar as tábuas de volta, e um bloco que ele não consegue quebrar não serve para torre nem ponte. As tábuas não estavam na lista de blocos que saem com a mão (os troncos estavam). (2) A desmontagem considerava "chegou à beira" com o JNPC a 1,5 bloco dela, o que incluía o primeiro bloco da ponte, e tirava todos os blocos de uma vez.
**Solução:** tábuas entraram na tag `jnpc_hand_breakable`. A desmontagem agora é como a de um jogador: em pé no bloco vizinho, agachado, tira o último bloco, recua um, tira o próximo, até a beira; nunca tira o bloco em que pisa. O log agora diz por que uma ponte foi recusada.
**Lição:** "não começou" sem mensagem custa caro: toda recusa deve dizer o motivo no log. E uma ação que o jogador faz em passos (desmontar uma ponte) não deve ser feita de uma vez só. Depois disso, a pedido do usuário, os testes passaram a usar ferramentas inquebráveis (`/ish debug tools`): uma ferramenta gasta ao longo de muitos testes muda o comportamento sem ninguém perceber.

### Compatibilidade com o ATM11: o que cada mod fez com o JNPC
**Contexto:** etapa 8 da Fase 5, com 20 jars do All The Mods 11 no servidor de teste.
**Resultado:** quase tudo funcionou sem código novo, porque o JNPC é um jogador e usa os caminhos do jogo: o FTB Chunks recusou quebras, o baú e os baús temporários num claim alheio; os armazenamentos de mods receberam a bolsa pela capability de itens. Só a lápide precisou de uma linha (o id `epitaphs` na config) e a opção B das mochilas, de uma classe nova (`ContainerFood`).
**Surpresas:** as "interfaces" do Refined Storage e do AE2 aceitam só 9 pilhas por vez (o resto vai para um baú temporário, pela regra do baú cheio). A mochila do Sophisticated Backpacks recusou itens pelo comando antes de ser aberta pela primeira vez: o conteúdo dela é criado na primeira abertura. Para separar "defeito nosso" de "jeito do mod", o mesmo teste foi feito numa caixa de shulker, que funcionou.
**Lição:** escolher o caminho do jogo (jogador falso, capabilities) paga em compatibilidade: cada mod já sabe lidar com um jogador. E um teste de controle com um item vanilla separa rápido o que é nosso do que é do outro mod.

### O galho escondido nas folhas e o machado que sumia nos testes
**Problema:** na árvore gigante da selva, a escada caracol cortava 82 troncos e deixava 1: a ponta de um galho coberta de folhas nos 6 lados. No teste seguinte, o usuário viu o JNPC cortando troncos sem a ferramenta certa.
**Causa:** (1) de dentro do tronco o JNPC só corta o que vê, e a busca de "folhas na frente" só considerava faces do tronco que davam para o ar. (2) A ferramenta: o comando de teste que entrega o livro (`item replace ... hotbar.2`) apagava o que estava no espaço 2, e era ali que o JNPC tinha posto o Debug Axe (o espaço selecionado). Sem machado bom, ele cortava com a mão (segurando a enxada). Não era defeito do mod.
**Solução:** a escada destapa um galho escondido ao alcance quebrando até 3 folhas; a busca de folhas aceita faces que dão para folhas. Nos testes, o livro passa a ser entregue com `give`.
**Lição:** um comando de teste que escreve num espaço fixo do inventário briga com o JNPC, que troca itens de lugar. Já tinha apagado o arco antes; agora apagou o machado.

### A lápide que não aparecia na morte do JNPC
**Problema:** com o Epitaphs instalado, o JNPC "morria" sem lápide: a regra antiga guardava os itens com o jogador. O usuário decidiu que a lápide deve aparecer onde o JNPC morreu, com os itens.
**Causa:** o golpe que mataria o JNPC é anulado, e o mod de lápide só age numa morte de verdade (ele escuta o evento de morte do NeoForge). Além disso, com keepInventory ligado os mods de lápide não criam lápide, e o Epitaphs marca o jogador como "morto" até o evento de renascimento, que um jogador falso nunca dispara.
**Solução:** com mod de lápide, o JNPC morre de verdade (`ServerPlayer.die`) depois do desgaste. Para o caso keepInventory (só a bolsa na lápide), o inventário é guardado à parte e a gamerule é desligada só durante a chamada. Depois, o JNPC "renasce" e o evento de renascimento é disparado, para o Epitaphs tirar a marca. Testado nos dois casos e com a morte seguinte do jogador real.
**Lição:** para outro mod reagir a algo, faça a coisa acontecer pelo caminho do jogo, e confira nos `.class` do outro mod o que ele lê e o que ele guarda (aqui, a gamerule e uma marca de "morto").

### A área de dragão que não aparecia
**Problema:** no teste da área de dragão (uma vila no lugar do ninho), o perfil de perigo não marcava nenhum lugar, mesmo com o `/locate` achando a vila pela tag.
**Causa:** três coisas. (1) O `/place structure` monta os blocos, mas não grava a estrutura no chunk; para o jogo, ali não há estrutura. (2) A busca por "peça da estrutura" só aceita um ponto dentro de uma peça (uma casa), não entre elas. (3) A caixa da vila ia só até y=107, e o chão da área ficava em y≈120, num morro.
**Solução:** a área de dragão é a planta (x e z) da caixa da estrutura inteira, lida das referências que o chunk guarda. O `debug risk` mostra as estruturas do chunk do centro, o que revelou o problema da altura.
**Lição:** o `/locate` diz onde uma estrutura PODERIA estar, não o que foi gravado no chunk. Para conferir, liste o que o chunk realmente guarda.

### A luva que não contava longe
**Problema (teste com equipamentos de mods):** com a Feral Claws (Artifacts) no Curios, a velocidade de ataque do JNPC subia de 4,0 para 5,2, mas a conta das lutas longe dava o mesmo resultado.
**Causa:** a conta partia do valor BASE do atributo e somava só os bônus da arma. Tudo o que vem de outra fonte (acessórios, poções, outros mods) ficava de fora.
**Solução:** `FarCombat.withWeapon` copia o atributo de verdade do JNPC, tira os bônus do item que está na mão e põe os da arma escolhida. O `debug combat` passou a mostrar os números de uma luta por monstro, que não dependem do sorteio, para comparar equipamentos.
**Lição:** valor base é "o jogador pelado". Para saber o que o personagem faz, parta do valor final e troque só a peça que muda. E alguns mods (Power Glove) nem usam atributo: somam o dano na hora do golpe, e só uma simulação do golpe veria isso.

### Nomes anônimos que trocavam de lugar no radar
**Problema (teste do radar):** com `radar.show_names false`, o Watcher virou "Jogador 1" e o JNPC do Bob virou "JNPC 2": uma só contagem para os dois tipos, refeita a cada retrato.
**Causa:** a lista de nomes anônimos nascia vazia a cada gravação. Se a ordem dos jogadores mudasse, os números trocariam de dono, e os rastros e o replay da página iriam ligar pontos de pessoas diferentes.
**Solução:** uma contagem por tipo, guardada na memória enquanto o servidor estiver ligado (zerada ao desligar).
**Lição:** o que identifica alguém numa série de dados precisa ser estável no tempo, mesmo quando é anônimo.

### Um mod que vai virar base de outros mods
**Problema:** o usuário decidiu que o I Still Here vai ser a base de uma família de mods (dele e de outros desenvolvedores), mas o código foi escrito só para o JNPC: as tarefas são uma lista fechada (`sealed interface JnpcTask` e um `switch` fixo no `JnpcBrain`), as peças de IA recebem o cérebro do JNPC e um `ServerPlayer`, e o mod não dispara eventos próprios.
**Causa:** a ideia de reaproveitar o mod surgiu depois de cinco fases; até ali, nada pedia uma API.
**Solução:** nada é reescrito. Depois da Fase 7, uma fase própria separa um mod-biblioteca (ISH Core) com API pública, por refatoração aos poucos, sem mudar o comportamento e repetindo os testes de aceite. Até lá, código novo já nasce separado. Detalhes no `PROXIMOS_PASSOS.md`.
**Lição:** se um mod pode virar base de outros, decida cedo o que é "público e estável" e o que é interno. Uma API mudando sem aviso quebra todos os mods que dependem dela; por isso ela só deve ser aberta quando as regras estiverem firmes.

### A pirâmide sem baús
**Problema (tarefa expedição):** a foto da pirâmide do deserto saía com zero baús, mesmo com o jogador dentro dela.
**Causa:** eram três coisas juntas. (1) Logo depois de um teleporte, os chunks em volta ainda não existiam, e a foto era tirada vazia. (2) Um chunk recém-carregado guarda os baús numa lista "em espera" (só os dados), e `getBlockEntities()` só mostra os já montados. (3) O **Lootr** troca os baús das estruturas pelos dele (`lootr:chest`); cada jogador tem o próprio loot, então o campo do jogo com a loot table fica vazio e a tabela fica num campo do Lootr. E (4) a caixa que o jogo guarda para a pirâmide começa no chão: a sala dos baús fica uns 20 blocos abaixo dela.
**Solução:** a foto espera os chunks em volta carregarem; os baús vêm de `getBlockEntitiesPos()` (inclui os "em espera"); a loot table do Lootr é lida pelo método `getDataLootTable` por reflexão (o Lootr não é dependência do mod); a busca desce 24 blocos além da caixa (`CHEST_SEARCH_MARGIN_BELOW`). Resultado: 4 baús e 7 blocos de areia suspeita.
**Lição:** para descobrir o que existe num lugar, confira no próprio mundo (`clone ... filtered <bloco>` e `data get block` mostram o bloco e os dados de verdade). A caixa de uma estrutura não garante que tudo o que ela construiu está dentro.

### A mansão que nunca combinava
**Problema:** a dificuldade padrão da mansão (`minecraft:woodland_mansion=2.5`) nunca se aplicava.
**Causa:** o ID da estrutura no jogo é `minecraft:mansion`; "woodland mansion" é só o nome em inglês.
**Solução:** a lista dos lugares possíveis foi tirada dos próprios jars (as pastas `worldgen/biome` e `worldgen/structure`), e o padrão foi corrigido.
**Lição:** IDs se conferem nos arquivos do jogo, não pelo nome que aparece na tela.

### Terras desconhecidas na própria base
**Problema:** a primeira `expedição desconhecida` sorteou a selva onde o JNPC morava: viagem de 0 blocos.
**Causa:** o sorteio usava todos os lugares do catálogo do mundo, e o bioma da base é o primeiro lugar que qualquer jogador desbloqueia.
**Solução:** o sorteio prefere as regiões que o dono ainda não desbloqueou; só se ele conhece todas vale qualquer uma.
**Lição:** "sortear qualquer coisa" quase nunca é o que o jogador espera; pense no que dá sentido ao nome da regra ("desconhecida").

### Ações que piscavam no log do radar
**Problema (log de ações):** ao escolher a tarefa, o radar mostrava "patrulhando", "cortando uma árvore", "quebrando folhas" e "patrulhando" de novo, tudo no mesmo segundo.
**Causa:** o JNPC testa as ações possíveis em sequência (a patrulha acha uma árvore, a árvore pede as folhas, a primeira tentativa volta para a patrulha), e cada troca virava uma linha.
**Solução:** uma ação nova só entra no log depois de durar 1 s (`ACTION_LOG_STABLE_TICKS`), e a chave da ação ignora números e o que está entre parênteses (contadores que mudam a cada planta colhida).
**Lição:** um log para pessoas lerem precisa filtrar o "ruído" do código: anote o que durou, não cada passo intermediário.

### Ímã dava o XP das orbes ao JNPC
**Problema (teste com Simple Magnets):** com um ímã ligado no inventário do JNPC, as orbes de XP em volta iam para ele e somavam no XP do jogador.
**Causa:** o mixin `PlayerTouchMixin` só bloqueia o toque normal da orbe. O ímã puxa a orbe e chama o toque direto (`ExperienceOrb.playerTouch`), e aí o XP entra pelo caminho do jogo.
**Solução:** o `JnpcXpOrbs.onPickupXp` cancela o evento `PlayerXpEvent.PickupXp` quando quem pega é o JNPC. O evento dispara dentro de `playerTouch`, então vale para qualquer mod que use esse caminho. Os itens soltos não eram problema: o JNPC já não pega itens do chão.
**Lição:** bloquear "o jeito normal" de algo acontecer não basta com mods; bloqueie no evento mais perto do resultado (aqui, ganhar o XP).

### Mochila vestida no Curios
**Problema (teste com Sophisticated Backpacks):** com a mochila no espaço de costas do Curios e nenhuma comida solta, o JNPC dizia "sem comida", mesmo com bifes dentro dela.
**Causa:** o `ContainerFood` só olhava os 36 espaços do inventário do jogador. Os espaços do Curios ficam em outro inventário, ligado à entidade.
**Solução:** o `ContainerFood` também lê os itens do Curios pela capability de entidade `curios:item_handler`, criada só pelo nome (sem depender do Curios para compilar; sem o mod, ela volta vazia). Esses espaços recebem números a partir de 1000 (`CURIOS_SLOT_BASE`). Testado: "comeu Steak de um item no espaço 1002".
**Lição:** capabilities por nome deixam o mod conversar com outro sem colocá-lo como dependência.

### Cinto do ToolBelt "duplicava" a ferramenta
**Problema (ferramentas do cinto):** na primeira versão, o JNPC tirava a picareta do cinto pela capability de item do NeoForge. A picareta aparecia na mão dele, mas o cinto continuava mostrando a mesma picareta dentro. Na volta, a picareta gasta sumia.
**Causa:** o cinto do ToolBelt responde à capability ("tirei 1", "pus 1"), mas a mudança não é gravada no item: o jogo entrega ao mod uma cópia do cinto, e é a cópia que muda. Com a mochila do Sophisticated Backpacks isso não aparecia, porque o conteúdo dela fica guardado fora do item.
**Solução:** o `ToolContainers` lê e grava direto o componente `minecraft:container` do cinto (o mesmo da caixa de shulker), sempre nesta ordem: primeiro o cinto, depois o inventário. Testado no inventário e no Curios: a picareta sai, gasta 1 de durabilidade e volta, sem cópia.
**Lição:** "a operação disse que deu certo" não basta para inventários de outros mods. Confira o item depois (`/data get entity`), principalmente quando a regra é nunca duplicar.

### Aviso "antes do logout"
**Problema (pedido do usuário):** avisar o jogador, antes de ele sair, que o livro tem uma expedição e não há Baú de Expedição escolhido.
**Causa:** o servidor só fica sabendo do logout depois que ele aconteceu, quando o jogador já não lê o chat.
**Solução:** por enquanto, o aviso vai pelo chat nos momentos em que o jogador está olhando: ao entrar no servidor e ao fechar o livro (`ToDoListBook.warnMissingExpeditionChest`). Uma tela de confirmação ao clicar em "Desconectar" fica para a Fase 7, no cliente.
**Lição:** um aviso precisa chegar quando o jogador ainda pode agir; se o servidor não vê o momento certo, avise antes e mais de uma vez.

### "Minerar" pulando pedra por pedra com a picareta no cinto
**Problema (teste do baú infinito):** com o inventário do Bob cheio de pedregulho, o JNPC no "minerar pedra" pulava um bloco atrás do outro com "sem ferramenta adequada", mesmo com uma picareta no cinto do ToolBelt.
**Causa:** para usar a ferramenta do cinto, ela precisa sair para um espaço vazio do inventário. A pergunta "consegue quebrar?" (usada pelas tarefas para escolher o bloco) dizia que sim, mas na hora de quebrar não havia espaço.
**Solução:** a pergunta só conta o cinto quando há um espaço vazio (`ToolContainers.canBorrow`). Agora a tarefa diz uma vez que não tem ferramenta e o JNPC fica parado.
**Lição:** a pergunta "dá para fazer?" e a ação "fazer" precisam usar as mesmas condições; senão o JNPC escolhe trabalho que não consegue fazer.

### Estatísticas do jogo e mods que leem o jogador
**Problema (ANALISES_PENDENTES.md):** o JNPC somava as estatísticas do jogo (blocos minerados, distância andada) para o jogador, e missões de estatística do FTB Quests avançavam sozinhas com o jogador offline.
**Causa:** o JNPC é um jogador de verdade para o jogo; tudo que ele faz conta como do jogador.
**Solução:** `JnpcPlayer.awardStat` e `resetStat` ficaram vazios (o NeoForge não tem evento de estatística, mas o JNPC é uma classe do mod). Para o Spice of Life, bastou conferir no jar qual evento ele escuta: o JNPC já não passa por ele.
**Lição:** antes de bloquear algo de outro mod, descubra por onde ele "ouve" o jogador (evento, mixin, estatística); às vezes o JNPC já está fora desse caminho.

### Elites e invasores do Apotheosis nas lutas longe
**Problema (ANALISES_PENDENTES.md):** longe, a conta de perigo via só monstros comuns, mas com o Apotheosis alguns nascem como elites ou invasores (chefes), muito mais fortes.
**Causa:** o FarCombat cria uma cópia "pura" de cada monstro para medir a luta; os bônus do Apotheosis só entram quando o monstro nasce de verdade no mundo.
**Solução:** `ApothMobs` lê os mesmos arquivos de dados do Apotheosis (como JSON, sem usar classes dele) e o nível de mundo do dono pelo nome do attachment. O FarCombat sorteia em cada luta se ela é contra um invasor ou um elite e põe os bônus na cópia antes de medir. No primeiro teste, alguns arquivos não foram lidos: `entities` às vezes é um texto só, `weights` às vezes é um peso único para todos os níveis, e o nome do Craig é um componente de texto. O leitor passou a aceitar as três formas.
**Lição:** ao ler dados de outro mod, abra vários arquivos dele antes de escrever o leitor (não só o primeiro), e faça o leitor pular um arquivo com aviso no log em vez de parar.

### Lista do Apothic Enchanting: nomes que não existem
**Problema:** a primeira versão da lista trazia quatro encantamentos (Golpe Montado, Perdição dos Illagers, Aversão Oculta, Pesca com Lança) que não existem nesta versão do mod.
**Causa:** os nomes foram tirados do arquivo de tradução, que guarda textos de versões antigas.
**Solução:** a lista foi conferida com o comando do próprio mod no servidor (`/apoth dump_enchantment_info`, que lista os encantamentos carregados) e com a pasta `enchantment` dos dados.
**Lição:** a tradução não prova que algo existe; confira no registro do jogo (comando, dados carregados).

### Ponte temporária esquecida depois de um crash
**Problema:** a lista das pontes temporárias ficava só na memória; depois de um crash ou reinício, a ponte ficava no mundo e as tábuas não voltavam.
**Causa:** a ficha do JNPC já estava no limite de 16 campos do codec, então a lista não foi gravada na Fase 5 de início.
**Solução:** a lista vai para um attachment do jogador (`TEMP_BRIDGES`), no mesmo .dat do inventário, como a dívida da torre. O primeiro teste de crash não provou nada: o JNPC cortou a árvore e desmontou a ponte antes de o servidor cair. O teste certo derrubou o servidor durante a construção.
**Lição:** num teste de crash, derrube o servidor no meio da ação que você quer provar (e confira no .dat o que ficou gravado), senão o teste passa sem testar.

### Teste só com o ISH sem estragar o mundo de teste
**Problema (pergunta do usuário):** confirmar que, sem os mods do ATM, o I Still Here segue funcionando.
**Causa:** abrir o mundo de teste sem os mods apagaria para sempre os blocos e itens deles.
**Solução:** um mundo novo (`level-name=ish_only` no `server.properties`) e as pastas `mods` do servidor e do Bob trocadas por pastas vazias só durante o teste; depois tudo voltou e o mundo novo foi apagado.
**Lição:** antes de tirar mods de um servidor, troque de mundo; um mundo aberto sem um mod perde o conteúdo daquele mod.

### Efeitos de encantamento que só existiam ao vivo
**Problema:** com o JNPC longe, a Dádiva da Terra, o Fervor do Minerador, o Saqueador e o Crescendo não contavam, e o rendimento longe ficava menor que ao vivo.
**Causa:** esses efeitos não estão nas loot tables. O mod os aplica nos eventos que o jogo dispara ao quebrar um bloco ou matar um mob, e a conta longe sorteava as loot tables direto, sem eventos. Pior: a Pilhagem longe lia a arma da mão do jogador no login, que podia ser qualquer coisa.
**Solução:** `jnpc/FarEvents.java` dispara os mesmos eventos (velocidade de quebra, drops do bloco, drops do mob) com itens que nunca entram no mundo. A ferramenta ou a arma vai para a mão principal só durante o evento e volta no mesmo instante. A espada com Conhecimento das Eras, que troca os drops por XP no chão, passou a ser evitada fora do seguir. Testado: 193 pedras longe com Dádiva da Terra alta deram 699 itens; 2 zumbis com Saqueador deram 8 carnes podres (o máximo sem ele é 4); a espada evitada ficou sem desgaste.
**Lição:** quando um efeito de mod não aparece na conta longe, procure o evento em que ele age e dispare o evento, em vez de copiar a regra de cada mod.

### JNPC sem reação contra creeper, neutros e golem
**Problema (teste dos monstros, 2026-12-08):** sem arco, o JNPC ficava parado e o creeper explodia ao lado dele; lobo, urso polar, abelha e golem de ferro bravos o atacavam sem resposta (o golem o matou).
**Causa:** o creeper só virava alvo com arma de longe. A autodefesa aceitava só monstros "hostis" (`Enemy`), e esses mobs não são.
**Solução:** creeper vindo para cima vira alvo em qualquer tarefa, com "bate e recua". A autodefesa aceita qualquer mob que tem o JNPC como alvo (`CombatTargets.isSelfDefenseTarget`), menos jogadores, aldeões e pets.
**Lição:** "hostil" no código do jogo (`Enemy`) não é o mesmo que "está me atacando"; para revidar, pergunte ao mob quem é o alvo dele.

### Testar o olhar de um jogador falso
**Problema:** para testar o homem do Fim, teleportar o JNPC "olhando para ele" não provocava nada; com o Watcher, sim.
**Causa:** a IA do JNPC escolhe para onde ele olha a cada tick, e desfaz o olhar do teleporte antes de o homem do Fim conferir.
**Solução:** um cenário de verdade: um zumbi parado na frente e o homem do Fim num buraco logo atrás, na linha do olhar do JNPC enquanto ele luta. O evento do NeoForge (`EnderManAngerEvent`) disparou e a regra pôde ser testada.
**Lição:** para testar o que o JNPC faz, monte a situação; comandos que mexem nele direto são desfeitos pela IA dele.

### JNPC batendo rápido demais
**Problema (usuário, teste dos monstros em 2026-12-08):** o JNPC batia muito rápido.
**Causa:** ele batia assim que a barra de ataque enchia, todo golpe no ritmo máximo da arma. Um jogador de verdade quase nunca faz isso.
**Solução:** depois da barra cheia, o JNPC espera mais `combat.melee_extra_delay_seconds` (0,75 s; primeiro 1,5 s, reduzido pelo usuário). A conta longe soma a mesma espera ao intervalo dos golpes, para os dois lados darem o mesmo resultado.
**Lição:** um ritmo "perfeito" fica artificial; ao mudar um ritmo ao vivo, mude também a conta longe.

### Armadura ignorada na conta feita no login
**Problema:** no teste do dragão, o JNPC que saía para longe logo no login levava cerca de 36 de dano por luta; o mesmo equipamento, no `debug combat`, levava 13.
**Causa:** os bônus de atributo da armadura e da arma (armadura, vida, dano) não ficam gravados no jogador: o jogo os aplica de novo no primeiro tick, quando compara o equipamento com o do tick anterior. A conta longe do login rodava antes desse tick, com armadura zero.
**Solução:** `FarCombat.syncEquipmentAttributes` aplica os bônus do equipamento vestido antes da conta, do mesmo jeito que o jogo faria. Testado: 11 lutas com 152,9 de dano no total (cerca de 14 por luta).
**Lição:** atributo vindo de equipamento é passageiro; antes de ler um atributo de um jogador recém-carregado, confira se o jogo já aplicou o equipamento.

### Despojos da luta fatal
**Problema:** a luta em que o JNPC morria contava como vitória: o monstro entrava na lista de derrotados e dava despojos e XP.
**Causa:** a luta era somada antes de a conta descobrir que a vida tinha acabado.
**Solução:** cada luta guarda como se desfazer (`Tally.loseLastFight`); a morte desfaz a última. Testado: a luta fatal ficou sem XP e sem despojos.
**Lição:** quando um resultado só se sabe no fim, deixe o passo anterior reversível.

### Dragão com chance fixa
**Problema (pedido do usuário):** a luta contra dragão era um sorteio fixo de 10%, e o equipamento não mudava nada.
**Causa:** ler os números do próprio dragão não funcionava: um dragão criado só para leitura nasce filhote (20 de vida, 1 de dano). A idade vem do ninho, na geração do mundo.
**Solução:** a pasta `jnpc_dragons` diz, para cada estrutura, o dragão com a idade e a cor (NBT gravado na cópia antes da conta) e a loot table do corpo. A luta usa a mesma conta de dano dos outros monstros. A cor precisou ir no NBT: sem ela, um dragão elétrico deixava escamas vermelhas.
**Lição:** quando um mob depende de dados da geração do mundo, crie a cópia com esses dados (NBT) antes de ler os atributos.

### JNPC desistindo da fuga
**Problema (usuário, 3ª rodada, 2026-12-08):** fugindo do ciclope, o JNPC "desistia de correr e avançava em direção a ele".
**Causa:** a fuga só valia com o mob a até `raids.flee_distance` (24) e à vista. Nos 24 blocos o JNPC esquecia a ameaça, a patrulha o levava de volta para a base, onde estava o ciclope, e ele era alcançado.
**Solução:** enquanto o mob tem o JNPC como alvo (está perseguindo), a fuga continua até `raids.chased_flee_distance` (64), mesmo sem vê-lo.
**Lição:** "fora de perigo" não é só distância: pergunte ao mob se ele ainda está atrás de você.

### Correr + pular mais lento que correr
**Problema:** com o pulo contínuo ligado, o JNPC ficava parado de tempos em tempos e o ciclope o alcançava.
**Causa:** correndo e pulando ele anda ~0,35 bloco por tick e passa metade do tempo no ar. O ponto do caminho só contava como "alcançado" a 0,5 bloco e perto do chão: ele passava por cima, voltava para pegá-lo e perdia terreno.
**Solução:** no modo correr + pular, o ponto conta como alcançado a 1,5 bloco e 2 de altura. Velocidade medida: ~7 blocos por segundo, contra 5,4 do ciclope.
**Lição:** ao mudar a velocidade de quem segue um caminho, revise também a tolerância de chegada em cada ponto.

### Cocatriz que troca de alvo
**Problema:** o JNPC corria até a cocatriz e, no meio do caminho, voltava para a patrulha.
**Causa:** a cocatriz troca de alvo a toda hora (o alvo dela fica vazio e volta, visto com um log de teste). A autodefesa só vale enquanto o mob mira o JNPC, então a luta acabava sozinha.
**Solução:** para os mobs da tag `jnpc_rush_targets`, depois de começada, a luta continua mesmo sem o mob mirar o JNPC naquele instante (desde que não seja domesticado).
**Lição:** o "alvo" de um mob de outro mod pode piscar; quando a regra depende dele, olhe por um tempo, não só no tick atual.

### Voltar ao trabalho com o perigo à vista
**Problema:** com a espera depois da fuga, o JNPC esperava 5 s e voltava para a base, onde o ciclope ainda estava, e era pego.
**Causa:** a espera tinha tempo fixo e não olhava se o perigo ainda estava lá.
**Solução:** enquanto o perigo está vivo e à vista, a espera se renova, até um teto (`raids.after_flee_max_wait_seconds`).
**Lição:** "esperar e observar" (nota do usuário) é olhar de verdade, não só contar o tempo.

### Piglins provocados pelo JNPC de ouro
**Problema:** a patrulha ativa atacava qualquer piglin, mesmo com o JNPC vestindo ouro, e provocava o bando.
**Causa:** para o código, o piglin é um monstro hostil comum (`Enemy`, não `NeutralMob`); a regra do ouro fica no cérebro do piglin.
**Solução:** com uma peça que acalma piglins vestida (`PiglinAi.isWearingSafeArmor`, a regra do próprio jogo), o piglin só é alvo se já estiver atrás do JNPC.
**Lição:** "hostil" no código nem sempre é hostil no jogo; quando o jogo tem uma regra pronta, use a dele.

### Copa fora do cubo da patrulha
**Problema:** nas árvores altas ou largas dos mods (bordo e bétula alta do Terralith, árvores do Regions Unexplored), o JNPC subia e descia a torre várias vezes e a copa ficava de pé.
**Causa:** no modo árvore, o corte só aceitava troncos dentro do cubo da patrulha (raio em volta da base, inclusive na altura); a copa saía do cubo e virava "invisível". A lista de troncos da árvore também parava na primeira folha achada.
**Solução:** a árvore é uma unidade: o cubo de trabalho cresce até cobrir todos os troncos ligados à base, mais 2 blocos de folga (`GatherBehavior.expandAreaTo`, `collectTreeLogs`, `TREE_AREA_MARGIN`).
**Lição:** um limite pensado para "onde procurar" não serve para "até onde terminar"; quando o trabalho começa dentro da área, decida se ele pode terminar fora dela.

### Copa alta sem folhas para mudas
**Problema:** depois de cortar árvores altas, o JNPC dizia que não havia folhas, com muitas à vista.
**Causa:** a busca das folhas ia só até 14 blocos acima da base (6 + a torre comum de 8), e a torre das folhas também parava em 8. Na kapok, ele ainda gastava os 60 s tentando andar até folhas fora do alcance do chão.
**Solução:** a busca vai até o tronco cortado mais alto + `gather.leaf_spread`; a torre das folhas sobe até `gather.max_tree_pillar_height`; folhas a mais de 5 blocos da base vão direto para a torre (`TreeReplantBehavior.GROUND_LEAF_HEIGHT`).
**Lição:** números pensados para as árvores do jogo base viram tetos escondidos com árvores de mods.

### Folhas de mod sem as marcas do jogo
**Problema:** a árvore de Joshua (Regions Unexplored) não era reconhecida como árvore.
**Causa:** as Joshua Leaves estão na tag de folhas, mas não têm `persistent` nem `distance`; usam uma propriedade própria `natural`. O código só aceitava `persistent=false`.
**Solução:** sem `persistent`, vale a propriedade booleana `natural`; sem nenhuma das duas, a folha conta como natural. Folha que não seca é "solta" quando não há tronco encostado nela (`GatherBehavior.isNaturalLeaves`, `TreeReplantBehavior.isLooseLeaf`).
**Lição:** "estar na tag" não garante as mesmas propriedades; confira os estados do bloco de cada mod.

### Teste que se confunde com o mod
**Problema:** no teste das árvores, o JNPC parecia ignorar árvores ou repetir o mesmo corte.
**Causa:** todas as árvores nasciam no mesmo ponto, e uma posição já entregue fica anotada por 5 min (`patrol.harvest_retry_minutes`); o script também colocava a árvore seguinte antes de o JNPC terminar a anterior.
**Solução:** no teste, `harvest_retry_minutes` em 0,1 (depois voltou a 5) e o script espera o JNPC voltar a patrulhar.
**Lição:** antes de chamar algo de defeito, confira se o próprio teste não está criando a situação.

### Log que dizia "árvore cortada" sem cortar nada
**Problema:** o log dizia "stopped cutting after 0 log(s): árvore cortada" quando a árvore nem tinha sido alcançada.
**Causa:** o motivo do fim do modo árvore era sempre o mesmo texto, qualquer que fosse o resultado.
**Solução:** sem nenhum bloco quebrado, o motivo é "a árvore não pôde ser alcançada"; senão, "nada mais da árvore ao alcance" (`GatherBehavior`).
**Lição:** um log que mente atrasa a investigação; o texto do motivo precisa vir do que de fato aconteceu.

### Entregas esquecidas no fechamento
**Problema:** a Fase 5 foi dada como fechada sem a lista de bloqueio e o baú duplo, que estavam nas entregas da fase no `DESIGN.md`.
**Causa:** o fechamento olhou o plano de etapas da fase, não as entregas do roteiro; as pendências ficavam espalhadas pelo `PROXIMOS_PASSOS.md`.
**Solução:** os dois itens foram para "Atualizações futuras" (decisão do usuário) e o `DESIGN.md` ganhou a seção "Acompanhamento das fases", com o que ficou para depois em cada fase.
**Lição:** no fechamento, confira as entregas do roteiro e mantenha um lugar só para as pendências.

---

## Lições gerais

1. **Não invente API.** Toda classe e método foi conferido nos fontes da 26.1.2 (`build/moddev/artifacts/minecraft-patched-*-sources.jar`) e na lista de eventos do jar do NeoForge.
2. **Evento primeiro, mixin por último.** Cada mixin do mod explica no cabeçalho por que não há evento.
3. **Orientado a dados.** Nada de ID fixo no código: tags, loot tables e config. O podzol mostrou por quê: uma tag do mod corrigiu o problema sem mexer na regra.
4. **Teste de verdade, com casos extremos.** Bolsa de 1 espaço, baú quebrado, servidor reiniciado no meio, jogador num morro. A maioria dos problemas acima só apareceu assim.
5. **Ver o que acontece.** O cliente Watcher (espectador) mostrou problemas que o log não mostrava: o JNPC cavando embaixo dos pés, os troncos flutuando e a copa inteira sendo quebrada.
