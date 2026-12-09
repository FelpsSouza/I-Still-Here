# Próximos passos — I Still Here

Atualizado em 2026-12-08. **Fase 5 concluída em 2026-12-08; próxima: Fase 6 (Eventos)**, ver a seção logo abaixo. **Mudança de rumo:** o mod é para o modpack **All The Mods**, que roda em **NeoForge na Minecraft 26.1.2**. As Fases 1, 2 e 3 foram concluídas e testadas em **Fabric na 1.21.11** (tag `v0.3.0-mc1.21.11`) e **refeitas em NeoForge** (concluídas em 2026-12-06). A **Fase 4** (design novo, branch `neoforge-fase4`) foi **concluída em 2026-12-06**; decisões, plano, etapas e pendências na seção abaixo. **Próxima: Fase 5** (equilíbrio). Este arquivo é a ponte entre conversas: leia junto com o `CLAUDE.md`, o `DESIGN.md` e o `GUIA_DO_CODIGO.md`.

---

## Fase 6 em NeoForge: próxima (Eventos)

Escopo do `DESIGN.md`: Pedido de Socorro (só ao vivo, onde o JNPC já estaria; aviso com fogos ou chifre; recompensa por loot table para quem ajuda; cooldown de 360 min por ajudante), Diário de Expedição (relato da sessão ao entrar; a árvore grande pela metade, `TODO(fase6)`; a expedição contada em forma de aventura) e os outros eventos propostos (encontro entre JNPCs, achado de exploração, contratempos, presença na base).

Antes do plano da Fase 6:
1. ~~Questionário das decisões "confirmar" ainda abertas (Fases 4 e 5)~~ **feito em 2026-12-08** (ver abaixo).
2. Plano curto da Fase 6, esperando a confirmação.
3. Pergunta em aberto do `DESIGN.md`: teto de sucesso do Pedido de Socorro (sugestão: 95%).

### Respostas do questionário das decisões "confirmar" (2026-12-08)

- **Aceitas como estão:** árvores grandes (escada caracol, 4 itens); fila e 24 h (etapa 5, 3 itens); árvores de mods (3 itens); dragões do Ice and Fire (5 itens); log do radar (5 itens); expedição (valores e regras, 7 itens); encantamentos do Apothic Enchanting (1), (3) e (4).
- **Lutas longe enchendo a bolsa (etapa 2):** as duas aceitas; a (2), drops que se perdem longe quando não há onde guardar, fica **anotada para avaliação e mudança no futuro** (`DESIGN.md`, "Atualizações futuras").
- **Apotheosis longe (simplificações):** explicado ao usuário que elites e invasores longe já recebem os bônus de atributo (vida, dano, armadura, velocidade); ficam de fora só o equipamento com afixos, bioma e superfície como condição, poções, montaria, encantamentos e o tiro dos arqueiros. **Aceitas, com observação em "Atualizações futuras"** (os monstros longe ficam um pouco mais fracos que ao vivo).
- **Apothic Enchanting (2), pedido do usuário:** sem outra arma além da evitada (Conhecimento das Eras), o JNPC usa qualquer outro item melhor que a mão vazia (machado, picareta, pá...). **Conferido no código: já é assim.** `CombatEquipment.bestMeleeSlot` compara todos os itens do inventário pelo dano x velocidade de ataque contra a mão vazia (picareta e pá de ferro ganham da mão; enxada não); só quando nada ganha da mão vazia o JNPC luta de mão vazia (`putAwayAvoided`). O texto da decisão antiga estava incompleto. Longe vale a mesma escolha.

## Fase 5 em NeoForge: concluída (2026-12-08, branch `neoforge-fase5`, criado de `neoforge-fase4`)

**Fechamento (2026-12-08):** `DESIGN.md` e `CLAUDE.md` atualizados com as decisões da Fase 5 (pedido do usuário: "atualize todos os documentos necessários"), inclusive "jogador" no lugar de "dono"; `README.md`, `FUNCIONALIDADES.md` e `GUIA_DO_CODIGO.md` revistos (todos os arquivos de código estão no guia e têm cabeçalho). A mensagem "árvore cortada" do log, que enganava quando nenhum tronco era quebrado, foi corrigida. Ficaram para a fase de testes visuais: as árvores vanilla (e as vinhas da selva), o perigo longe e mais testes contra jogadores.

### Respostas do usuário às decisões "confirmar" da Fase 4 (2026-12-06)

- **Aceitas como estão** (levar ao `DESIGN.md` no fechamento): 4.1 a 4.3, 5.1 a 5.6, 6a.1 a 6a.4, 6b.1 a 6b.3, 6c.1 a 6c.4, 7c.1 a 7c.5, 8.1 a 8.4. Sobre o 8.1 (tiro bloqueado por quem não é alvo): é o comportamento natural do jogo, sem correção.
- **6b.4 (corrigir):** quando o JNPC volta ao mundo depois de caçar longe, o intervalo da caça ao vivo deve continuar de onde a conta longe parou.
- **6c.5 (mudar):** na volta ao mundo, a árvore da patrulha longe é removida inteira de uma vez, e os itens que ela daria vão para o JNPC. Conferir que a muda continua sendo plantada. Os itens vão para a **bolsa**, como se o jogador tivesse colhido a árvore.
- **7c.6 (corrigir, como recomendado):** na caça longe, a sobra do último animal antes do depósito fica guardada e entra na bolsa depois do depósito, como no minerar.

### Decisões do usuário para a Fase 5 (2026-12-06)

1. **Rendimento decrescente:** a cada 3 h de JNPC funcionando, cada bloco ou animal leva 15% mais tempo, ao vivo e longe, até um piso configurável.
2. **Eficiência de 70%:** o JNPC trabalha a 70% da velocidade de um jogador; a qualidade da ferramenta (nível, Eficiência) continua contando. Soma com o freio longe (`far.work_time_multiplier`), que fica.
3. **Desgaste 15% maior:** frações arredondadas para baixo, com acumulador por item (ao vivo, 0,15 por ponto; só os pontos inteiros são aplicados; longe, a conta de uma vez, ex.: 29 × 0,15 = 4,35 → 4).
4. **24 h de inatividade:** contam 24 h de servidor ligado (o relógio da Fase 4).
5. **Limite de JNPCs:** padrão **5**. Acima do limite, quem desloga entra numa **fila**: na fila nada acontece com o personagem (não come, não trabalha); quando abre uma vaga, o primeiro da fila vira JNPC na hora; relogar tira o jogador da fila; o tempo na fila **não** conta para as 24 h de inatividade. Ideia futura (só depois do projeto completo e testado): o JNPC na fila fica dormindo na cama.
6. **Itens raros (esclarecido):** são os drops raros dos **monstros** derrotados pelo JNPC nas expedições (não os minérios). **Sem restrição:** a sorte do jogador, inclusive a de mods (atributo `luck`, modificadores globais de loot), vale para o JNPC; o exagero faz parte da diversão. Conferido no código: ao vivo o jogo já usa a sorte do JNPC (ele é um jogador); longe, `FarCombat.rollLoot` passa `withLuck(player.getLuck())` e `LootTable.getRandomItems` aplica os modificadores globais do NeoForge (`CommonHooks.modifyLoot`). A linha "Itens raros restritos" do anti-farm do `DESIGN.md` sai no fechamento.
7. **Sono e `/list`:** o JNPC não conta para o sono (evita Phantoms indesejados) e não aparece no `/list`.
8. **Phantoms:** não aparecem para o JNPC.
9. **Mochilas:** opção A agora (a mochila é só um item; o JNPC não mexe no conteúdo); opção B (comer a comida de dentro) quando começarem os testes com os mods.
10. **Testes com mods:** o usuário tem uma instalação local com os mods do ATM.
10b. **Mods do ATM11 que servem de teste** (instalação 0.11.1-beta; IDs lidos dos jars): lápide = `epitaphs` (Epitaphs; nenhum dos três IDs da lista atual `risk.grave_mods` está no pack); claim = `ftbchunks`; mochilas = `sophisticatedbackpacks`; armazenamentos = `sophisticatedstorage`, `functionalstorage`, Refined Storage, AE2; sorte = Apotheosis/Apothic Attributes; loot por jogador = Lootr.
11. **Área de config nova `balance`** (desgaste, rendimento por tempo, eficiência, 24 h, limite e fila de JNPCs).
12. **Plano de 9 etapas aceito** (registrado abaixo, com as etapas concluídas).

### Atualizações futuras pedidas durante a Fase 5 (levar à seção "Atualizações futuras" do `DESIGN.md` no fechamento)

- ~~**Espectador não vira JNPC (pedido do usuário em 2026-12-06)**~~ **Feito na etapa 7 (2026-12-07), junto com o criativo:** ver "Criativo e espectador não viram JNPC".
- **Safe Zones (pedido do usuário em 2026-12-06):** áreas marcadas pelo jogador em que o JNPC nunca quebra bloco nenhum, mesmo que o bloco esteja no alvo de uma tarefa do livro. Ideia surgida nos testes com o Watcher.
- **Tarefas cotidianas de base (pedido do usuário em 2026-12-06):** o JNPC na base faz coisas do dia a dia: assar comida ou minério na fornalha, olhar os animais da fazenda, brincar e interagir com os pets, ler livros em frente às estantes, tomar um balde de leite com biscoitos. **Primeiro só estética e visual** (animações e posições, sem mexer em itens, blocos ou animais); as funções "físicas" (assar de verdade, etc.) entram depois.
- **O JNPC dormir sozinho (pedido do usuário em 2026-12-07, analisar):** à noite, perto da cama, o JNPC deitaria de verdade (`startSleepInBed`, o mesmo caminho do clique), o que zeraria a "insônia" do jogador e mostraria o personagem dormindo. A analisar: se ele volta a contar para o sono quando está deitado, quanto tempo de trabalho ele perde, e o que acontece longe (dormir "pela conta"). Por enquanto: nenhum Phantom nasce por causa do JNPC e o livro recusa "caçar phantom".
- **Tarefa para caçar mobs hostis (pedido do usuário em 2026-12-07, análise):** é possível e reaproveita quase tudo que já existe: a busca e a perseguição do `HuntBehavior`, o combate da patrulha ativa (espada, arco e besta, distância do creeper) e, longe, as lutas esperadas do `FarCombat` (drops pela loot table real e XP na bolsa). Pontos a decidir antes: (1) a palavra da linha (uma nova, como `combater [alvo] [raio]`, ou `caçar monstros`), para não misturar com a caça de animais, que tem proteções que não servem aqui (cercado, 2 adultos, filhotes); (2) quais mobs: uma tag nova (ex.: `jnpc_huntable_hostile`), sempre sem os da `jnpc_flee_from` (pillagers), da `jnpc_risk_ignored` (chefes, Warden) e sem provocar neutros (enderman, piglin zumbificado); (3) **anti-farm**: o JNPC é um jogador falso, então monstros nascem em volta dele como em volta de um jogador; uma tarefa de caçar hostis vira uma "farm" de drops e XP, e precisa de freio (intervalo, teto por hora, ritmo da etapa 4) e da regra de morte da Fase 4; (4) longe: mais lutas por hora do que o `risk.encounters_per_hour`, só com os mobs do alvo. Sugestão: depois da Fase 5 (ou na beta 0.2), junto com os testes de mobs hostis e neutros.
- **XP da bolsa como bolinhas de XP (pedido do usuário em 2026-12-07):** hoje, no login, o XP da bolsa entra direto no jogador (`BagDelivery`, `giveExperiencePoints`, como o `/xp`): chega na hora, mas o Remendo (Mending) não conserta nada, porque ele só age quando uma bolinha é recolhida. Ideia: entregar o XP como bolinhas nos pés do jogador (o mesmo que `/summon experience_orb ~ ~ ~ {Value:N}`, que continua existindo na 26.1.2; em código, `ExperienceOrb.award`, que já divide o total em bolinhas de tamanhos do jogo). Assim o Remendo e o Life-Mending agem como num jogo normal. A analisar: muitas bolinhas de uma vez (o Clumps, do ATM, junta as bolinhas), o jogador entrando em lugar perigoso (lava, vazio) e o caso de morte do JNPC (XP pela metade).
- **Esvaziar a bolsa antes de tarefas longas (pedido do usuário em 2026-12-06):** sempre que o JNPC começa uma tarefa que o levaria para muito longe, ou que tem grande chance de encher a bolsa, ele leva a bolsa ao Baú de Expedição antes de começar.
- **Expedição longa, com diário e log (pedidos do usuário em 2026-12-07; "atualizações futuras"):**
  - **Diário:** quando uma expedição for registrada no Diário de Expedição (Fase 6), ela é **resumida e contada em forma de aventura** (texto narrativo: a viagem, o lugar, as lutas, os achados, a volta), não como uma lista de números.
  - **Log da expedição:** guardar um log próprio da expedição (gravado, não só na memória como o log do radar), que é **sobrescrito pela expedição seguinte** (só o da última). É a matéria-prima do texto do diário.
  - **Duração longa:** a expedição deve durar bastante tempo. Hoje são 60 min de trabalho no lugar (`expedition.work_minutes`, de 1 a 1440), mais a viagem de ida e de volta.
  - **Sempre a última tarefa:** a expedição roda depois de todas as outras linhas do livro, **qualquer que seja a posição dela na lista**. Hoje ela segue a ordem do livro.
  - **Encher o inventário inteiro:** na expedição, o JNPC pode encher o inventário por completo (não só a bolsa de 27 espaços, `gather.bag_slots`).
  - **Esvaziar antes de sair:** antes de partir, o JNPC esvazia o inventário atual (no Baú de Expedição), para ter espaço. Liga com o item "Esvaziar a bolsa antes de tarefas longas" acima.
  - **Respostas do usuário (2026-12-07):**
    1. **"Esvaziar o inventário" = esvaziar a BOLSA do JNPC** no Baú de Expedição antes de partir (o inventário do jogador fica como está: armadura, armas, ferramentas, comida, livro, Curios e mochila continuam com ele).
    2. **Tarefa padrão = "Stand By"** (o JNPC parado na base) ou, mais para frente, as tarefas cotidianas da base. Hoje, quando o livro acaba, o JNPC já fica parado. A expedição entra por último, depois das outras tarefas.
    3. **Duração: no mínimo 45 minutos**, seguindo as regras de comida (a comida do inventário continua limitando o tempo offline).
    4. **Inventário (bolsa) cheio na expedição = a expedição se encerra** e o JNPC volta para casa. **Analisar no futuro:** usar as mochilas de mods como espaço extra para os itens coletados.
    5. Punição na morte: explicada ao usuário em termos simples (ver abaixo). **Decisão do usuário (2026-12-07): manter a regra de hoje, sem mudança** (sugestão do Claude, abaixo).
    6. **Sem Baú de Expedição, a expedição é recusada.**
    7. **Novo:** antes do logout, avisar o jogador que ele não tem um Baú de Expedição escolhido (a forma do aviso está em aberto: ver abaixo).
  - **Dúvida 5, abstraída:** o JNPC leva dois "bolsos": (A) as coisas do jogador (o que ele tinha ao sair) e (B) a bolsa (tudo que o JNPC juntou na sessão). Na morte, (B) perde de 60% a 80%; (A) só perde durabilidade. Com as respostas 1 e 4, a expedição só enche (B): a regra de morte continua igual. A dúvida só existia se os achados fossem para os espaços livres de (A), misturados com as coisas do jogador. Quando as mochilas entrarem como espaço para coletáveis (resposta 4), o que estiver nelas por causa do JNPC terá de contar como (B).
  - **Respostas do usuário às dúvidas (2026-12-07):**
    - (a) Sim: trabalha pelo menos 45 min e depois continua enquanto houver comida. **O jogador precisa se preparar:** sem comida para no mínimo 50 minutos de expedição, a expedição não começa (é recusada).
    - (b) Avisar pelo cliente (tela ao clicar em "Desconectar", Fase 7); **por enquanto, pelo chat. Feito:** `ToDoListBook.warnMissingExpeditionChest` avisa (em amarelo) ao entrar no servidor e ao fechar o livro, quando o livro tem uma linha "expedição" e não há Baú de Expedição. Testado: o Bob leu o aviso ao entrar. O texto ainda não diz "a expedição será recusada", porque a recusa ainda não existe (TODO no código).
  - **Dúvida 5 (morte), sugestão do Claude aceita pelo usuário em 2026-12-07 ("Sim, manter"):** manter a regra de hoje, porque a expedição agora só enche a bolsa: na morte, a bolsa perde de 60% a 80% e as coisas do jogador só perdem durabilidade. O risco maior da expedição já vem de mais lutas (dificuldade do lugar) e de a viagem ser longa. Quando as mochilas guardarem coletáveis, o JNPC anota quanto pôs em cada uma, e só isso conta como bolsa na morte; o que já era do jogador nunca é punido além da durabilidade.
- **Átrio de Expedição (nome provisório; pedido do usuário em 2026-12-07):** um lugar (bloco ou estrutura) onde o jogador deposita o livro To Do List e o edita ali, para gerenciar as tarefas do JNPC. A detalhar: se o livro fica guardado no Átrio (e o JNPC o lê de lá, em vez do inventário), se o Átrio também guarda o Baú de Expedição, e a tela própria (código de cliente, Fase 7).
- **Família de mods: ISH Core + API pública (decisão do usuário em 2026-12-07):** o I Still Here vai ser a base de uma família de mods do próprio usuário, que dependem uns dos outros e se complementam, e de mods de outros desenvolvedores que queiram funcionar junto. Formato: um mod-biblioteca **ISH Core** com as partes reaproveitáveis (navegação, quebra e alcance de blocos, torre, ponte e escada caracol, combate, arco, poções, fuga, bolsa e baús, relógio e contas da simulação longe) e uma **API pública e estável** (registro de tarefas com comportamento ao vivo + conta longe, eventos próprios como "JNPC apareceu/morreu/terminou a tarefa", interfaces); o I Still Here passa a ser mais um usuário do Core (jogador falso, logout/login, fila, mixins, livro, morte e punição ficam nele). Outros mods declaram o Core/ISH como dependência obrigatória ou opcional.
  - **Quando:** uma fase própria de reorganização **depois da Fase 7**, antes do primeiro mod da família. O código atual não é reescrito: é **refatorado aos poucos** (abrir o `sealed` do `JnpcTask` e o `switch` do `JnpcBrain` num registro de tarefas; soltar as peças do `JnpcBrain`/`ServerPlayer`; criar os eventos; mover para o módulo Core), um commit por passo, sem mudar o comportamento, repetindo os testes de aceite das fases a cada passo.
  - **Até lá (regra para o código novo):** tarefas e mecânicas novas já nascem separadas, em arquivos próprios e com o mínimo de ligação com o resto do cérebro, para a pilha a reorganizar não crescer.
  - **Antes da fase:** levantamento arquivo por arquivo do que vai para o Core, do que fica no ISH e do que está amarrado demais.

### Versão beta 0.2 (depois do primeiro grande release; pedidos do usuário em 2026-12-06)

1. **Falas na voz do JNPC:** as mensagens do JNPC contam a perspectiva dele, como um ser vivo daquele mundo.
2. **"Jogador", não "jogador":** nas mensagens, o JNPC se refere ao jogador como "Jogador" (evitar a palavra "jogador"). Um comando deixa o jogador escolher como quer ser chamado.
3. **Blocos de interação:** blocos para chamar, invocar ou negociar com o JNPC (a ser mais elaborado).
4. **Saída com Ender Pearl:** quando o JNPC some ao ir embora, ele para e joga uma Ender Pearl só visual (mesmo sem ter uma no inventário), para justificar o "sumiço".
5. **Interação jogador × JNPC:** por enquanto, ver a bolsa do JNPC e o estado atual dele.
6. **Debug no nome:** junto do nick do JNPC, mostrar a tarefa atual, os espaços do inventário ocupados/livres, a fome e a vida.

### Comportamento a corrigir (visto no Watcher em 2026-12-06)

- ~~**O JNPC cava o bloco embaixo dos próprios pés**~~ **Corrigido antes da etapa 4 (pedido do usuário):** `BlockReach.canHitSafely`/`isUnderFeet` recusam o bloco em que o JNPC pisa (a "caixa" dele pode pisar em até 4 blocos), e o `approachPoint` nunca escolhe ficar de pé em cima do alvo: com só a face de cima aberta, ele fica no bloco vizinho e alcança de lado. Vale para minerar/coletar, colheita e folhas do replantio. Testado: "minerar pedra 4" em chão de pedra quebrou 14 blocos e o JNPC ficou o tempo todo na altura 120 (antes, desceu até a 111).
- ~~Corte de árvore **ao vivo** interrompido: troncos flutuando~~ **Corrigido antes da etapa 4** (ver "Ajuste antes da etapa 4: árvores grandes").

### Ajuste antes da etapa 4: árvores grandes (pedidos do usuário em 2026-12-06)

Decisões do usuário:
- **"Caracol e torre de reserva":** tronco 2x2 alto (8 andares ou mais) → escada caracol dentro do tronco (`ai/TrunkSpiral.java`), subindo até o topo e cortando na descida. Quando a escada não serve, a torre de blocos tem um limite próprio para troncos: `gather.max_tree_pillar_height` (padrão 24, 0 a 64); a torre comum continua em `gather.max_pillar_height` (8).
- **"Terminar na volta":** a árvore em corte fica anotada no jogador (`data/TreeCut.java`, attachment `tree_cut` no `.dat`). Saindo do mundo no meio, a escada põe o JNPC no chão da entrada antes de gravar; na volta (ou depois de um reinício), a patrulha retoma primeiro essa árvore, pela mesma escada. Bolsa cheia no meio: a anotação fica e a árvore é retomada depois do depósito. O login do jogador apaga a anotação. Se o jogador entrar antes, o Diário de Expedição (Fase 6) deve avisar. `TODO(fase6)`.
- **Folhas:** numa árvore 2x2, quebrar folhas só até ter as 4 mudas; sem mudas suficientes e sem folhas ao alcance, ignorar o resto. **Pinheiro gigante nunca é replantado** (espalha podzol): tag de item `i_still_here:jnpc_no_square_replant` (padrão `minecraft:spruce_sapling`); as mudas ficam na bolsa, sem reserva. O pinheiro 1x1 continua sendo replantado.

Decisões do Claude (**a confirmar com o usuário**):
- A escada é tentada até 3 vezes no mesmo tronco por corte (a primeira e as retomadas). Um degrau que falha 2 vezes seguidas vira o "topo": o JNPC corta dali para baixo.
- De dentro do tronco, ele também corta os galhos naturais da mesma árvore que alcança (até 4 blocos para os lados).
- Na retomada, os troncos anotados contam como naturais mesmo sem a base (senão a árvore pela metade não seria reconhecida).
- Se a base já tinha sido cortada antes da interrupção, o replantio usa o andar mais baixo cortado depois da volta (caso raro; a escada corta a base por último).

**Pedido do usuário (2026-12-07):** nas árvores da selva, **rever** se o JNPC deve cortar as vinhas com a ferramenta certa (tesoura) para coletá-las. A decidir junto com o teste de corte de todas as árvores (ver "Testes para o fechamento da Fase 5").

Teste do replantio da selva (pedido do usuário), numa plataforma de arenito com grama no meio e folhas naturais baixas ao alcance; as plataformas de podzol e terra dos testes anteriores foram desfeitas (voltaram a ser grama). Comando novo `/istillhere debug bagitem <jogador> "<item>" <quantidade>` para completar as mudas na bolsa (o JNPC não pega itens do chão). Na primeira tentativa, 74 folhas sem nenhuma muda de selva (2,5% por folha): sem muda caída **desta** árvore, a regra não replanta, mesmo com mudas de selva na bolsa. Na segunda, com enxada com Fortuna III só para o teste: caiu uma muda na 9ª folha, a bolsa já tinha mudas suficientes, ele parou as folhas e plantou as 4 mudas de selva (conferidas no chão). Para acelerar os testes, o machado da Alice ganhou Eficiência 10 (pedido do usuário).

Testado com servidor + Bob + Watcher: pinheiro gigante de 21 andares (85 troncos; um degrau no topo falhou na primeira tentativa e deu certo na segunda); árvore da selva gigante com Bob e Watcher levados para longe no meio da subida (29 troncos cortados, JNPC gravado na entrada a y 120), retomada na volta pela mesma escada (24 troncos) sem nenhum tronco sobrando; segundo pinheiro gigante (77 troncos) com as mudas já na bolsa: parou as folhas e não replantou. Vida cheia (20) no fim de todos.

### Plano da Fase 5 (um commit por etapa)

1. Ajustes da Fase 4 (6b.4, 6c.5, 7c.6).
2. Drops das lutas longe enchendo a bolsa (`TODO(fase5)` em `FarCombat.apply`).
3. Desgaste 15% maior (ao vivo com acumulador, longe na conta) e área de config `balance`.
4. Eficiência de 70% e rendimento -15% a cada 3 h, ao vivo e longe.
5. 24 h de inatividade e limite de JNPCs (5) com fila.
6. Phantoms, sono e `/list`.
7. Configuração completa: as regras fixas no código vão para a config.
8. ~~Compatibilidade com o ATM11~~ **concluída** (ver "Etapa 8 concluída").
9. Fechamento.

### "Jogador", não "dono" (pedido do usuário em 2026-12-07: "o quanto antes")

Nenhum texto do mod usa mais "dono": a fala de fome do datapack ("Volto quando o Jogador lembrar de mim."), o aviso do Baú de Expedição, o erro do livro ao "seguir" o próprio nome ("o JNPC não pode seguir a si mesmo"), o `/istillhere debug bag`, os comentários da config e os comentários e documentos de estudo. Os identificadores em inglês (`owner`, `OwnerNotices`) ficaram. **Pendentes:** `DESIGN.md` e `CLAUDE.md` (no fechamento, com a confirmação do usuário) e o comando para o jogador escolher como ser chamado (o usuário o pôs em "Atualização antes do release final" do `FUNCIONALIDADES.md`).

### Testes para o fechamento da Fase 5 (pedidos do usuário)

**Teste dos monstros, 1ª rodada (2026-12-08, mundo plano de arenito `flat_sandstone`, planície sem estruturas, `spawn_mobs` desligado, noite fixa, dificuldade normal).** Bob com armadura e espada de ferro, sem arco, "patrulhar 10 ativo". Cada mob invocado a 4–8 blocos.

| Mob | Esperado | Aconteceu |
|---|---|---|
| Zumbi | Atacar (invasor) e matar | ✅ Matou em ~9 s, levou 4 de dano |
| Esqueleto | Atacar e matar | ✅ Matou em ~3 s |
| Aranha | Atacar e matar | ✅ Matou em ~4 s |
| Creeper (sem arco) | Manter distância (`combat.creeper_safe_distance`) | ❌ Ficou parado a ~3,7 blocos; o creeper explodiu em 3 s (4–5 de dano, cratera). O afastamento só existe quando o creeper é o alvo, e sem arco ele nunca vira alvo |
| Bruxa | Atacar e matar (fora da lista de fuga) | 🟡 Atacou e baixou a vida a 4; ela bebeu poção de cura e recuou para fora do raio da patrulha; o Bob voltou para a base e levou dano de poção de longe (até 8,2 de vida) |
| Enderman, piglin zumbi, lobo, lhama, golem de ferro, urso polar, abelha (calmos) | Não provocar | ✅ Nenhum foi atacado nem ficou bravo em 15 s |
| Os mesmos, provocados | Defender-se | ⚠️ Não testado: `damage ... by Bob` não deixou nenhum bravo com o Bob. Pelo código, lobo, urso, abelha, lhama e golem nunca seriam atacados de volta (só mobs `Enemy` são alvos) |

**Teste dos monstros, 2ª rodada (2026-12-08).** Mudanças feitas antes e durante a rodada, todas configuráveis: espera de 0,75 s depois da barra cheia (`combat.melee_extra_delay_seconds`); 2 s entre flechas (`combat.ranged_shot_cooldown_seconds`); creeper "bate e recua" e creeper vindo para cima vira alvo em qualquer tarefa; autodefesa contra qualquer mob que tem o JNPC como alvo (`CombatTargets.isSelfDefenseTarget`: neutros bravos e golem; jogadores, aldeões e pets ficam de fora); homem do Fim: abaixo de 55% de chance (`combat.enderman_min_win_chance`, conta `FarCombat.winChance`) o evento `EnderManAngerEvent` é cancelado e o JNPC olha para os pés dele; arco primeiro contra blaze, esqueleto wither e ghast (tag `jnpc_ranged_priority`); bola de fogo de ghast rebatida com 50% de chance (`combat.fireball_deflect_chance`). Morte do JNPC no teste: "ressurreição" pelo cliente do Bob (entra, refaz o equipamento, sai), autorizada pelo usuário.

| Mob | Esperado | Aconteceu |
|---|---|---|
| Creeper com arco | Atirar de longe | ✅ Abatido de 17–20 blocos, sem dano |
| Creeper sem arco | Golpe e recuo, repetindo | ✅ 4 golpes, distância entre 4,7 e 7,4 blocos, sem dano |
| Zumbi, esqueleto, aranha (arco) | Atirar e matar | ✅ Mortos em 4–8 s |
| Bruxa (arco) | Matar | ✅ Morta em 22 s, o JNPC caiu a 13,6 de vida |
| Flechas | 2 s entre tiros | ✅ Um tiro a cada 2,5–3 s (1 s puxando + 2 s) |
| Homem do Fim, chance 72% (armadura de ferro) | Pode provocar | ✅ Ficou bravo |
| Homem do Fim, chance 0% (sem armadura) | Olhar para os pés, sem provocar | ✅ Ficou calmo; o JNPC baixou o olhar |
| Lobo, urso polar, piglin zumbi bravos | Revidar | ✅ Derrotados |
| Abelha brava | Revidar | 🟡 Ela picou e voou para longe antes do golpe |
| Lhama brava | Revidar | 🟡 Não chegou a atacar (cuspe não acertou) |
| Golem de ferro bravo | Revidar | ✅ Revidou (100 → 58 em 14 s). Na 1ª tentativa, antes da correção, ele matou o JNPC sem reação |
| Blaze sem arco | Lutar | 🟡 Dois golpes; ele subiu e atirou fogo de longe |
| Blaze com arco | Arco primeiro | ✅ Abatido, ~6 s |
| Esqueleto wither sem arco | Lutar | ✅ Morto; o JNPC ficou com o efeito Wither |
| Esqueleto wither com arco | Arco primeiro, sem Wither | ✅ Morto, 0 de dano |
| Cubo de magma, piglin, piglin bruto, hoglin | Matar | ✅ Mortos (bruto e hoglin tiraram 5–6 de vida) |
| Ghast com arco | Arco e rebater bola | ✅ Abatido duas vezes; uma bola rebatida. Ghast mais de 4 blocos acima do JNPC não o vê e foge |

**Monstros de mods (Ice and Fire e Artifacts), JNPC com arco.** Classes conferidas no jar (`javap`). Habilidades: conhecimento geral do mod, não conferido no código.

| Mob | Tipo (classe) | Habilidade especial | Com o JNPC | Esperado do JNPC | Aconteceu |
|---|---|---|---|---|---|
| Dread Thrall | hostil (Monster) | soldado morto-vivo, invocado pelo Lich | ataca | matar | ✅ morto, 0 de dano |
| Dread Ghoul | hostil | corpo a corpo rápido | ataca | matar | ✅ morto, JNPC a 7,8 de vida |
| Dread Scuttler | hostil | aranha grande | ficou a 14–19 blocos | atirar | ✅ levou flechas (40 → 20 em 18 s) |
| Dread Knight | hostil | armadura e escudo, monta o Dread Horse | ataca | lutar | ✅ lutando (40 → 21 em 18 s) |
| Dread Lich | hostil, ataque de longe | magia de longe, invoca thralls | ataca | matar | ✅ morto em ~17 s |
| Troll | hostil | grande, com arma; vira pedra no sol | ataca | lutar | ✅ lutando (50 → 24 em 18 s), JNPC a 19 |
| Ciclope | hostil | gigante, agarra e come o jogador | matou o JNPC em ~3 s | — | ❌ morte. Agora: fugir (tag `jnpc_flee_from`) |
| Górgona | hostil | olhar que vira pedra | matou o JNPC em ~3 s | — | ❌ morte. Agora: fugir (tag `jnpc_flee_from`) |
| Pássaro estinfálio | hostil (Enemy) | voa e atira penas | ataca de longe | atirar | ✅ morto em ~15 s |
| Fantasma | hostil | atravessa blocos | ataca | matar | ✅ morto em ~13 s |
| Cocatriz | neutro (animal domesticável) | olhar que causa Wither | não lutou; o JNPC perdeu 1,5 de vida | não provocar; revidar se atacado | 🟡 a investigar na 3ª rodada |
| Pixie | pacífico (animal domesticável) | rouba itens e foge | ignorou | ignorar | ✅ |
| Hipogrifo | neutro (montaria voadora) | voa | voou para longe | ignorar | ✅ |
| Anfíptero | neutro (montaria voadora) | voa | ignorou | ignorar | ✅ |
| Mímico (Artifacts) | hostil | baú que morde | ataca | matar | ✅ morto, 0 de dano |
| Dread Beast, Dread Horse, Dread Queen, verme da morte, sereia, hidra, serpente marinha, hipocampo | — | — | — | — | ⬜ não testados (água, deserto ou chefe) |

**Pedidos do usuário para a 3ª rodada (2026-12-08; feitos):** testes específicos da górgona e do ciclope (fuga).

**Teste dos monstros, 3ª rodada (2026-12-08).** Mudanças, todas configuráveis:
- **Homem do Fim (correção do usuário):** abaixo de 55% de chance o JNPC só **evita provocar** (olha para os pés, `GazeGuard`); o evento de raiva não é mais cancelado, ele pode ficar bravo se provocado.
- **Pernas do homem do Fim:** 75% dos golpes miram as pernas (`combat.enderman_leg_aim_chance`).
- **Górgona:** não olhar para o rosto dela (tag `jnpc_avoid_gaze`).
- **Ciclope:** fuga correndo e pulando (tag `jnpc_sprint_jump_from`).
- **Fuga perseguida:** continua até `raids.chased_flee_distance` (64).
- **Tiro em parábola**, na regra do usuário: o JNPC precisa ter sido provocado (ou estar lutando contra um invasor). Persegue até o limite de sempre: raio da patrulha + 4 para invasores, `combat.self_defense_range` (16) na autodefesa; os valores 16/32 do exemplo do usuário eram fictícios. Passou do limite (ou sem caminho, ou o alvo foge mais rápido): está a até 59 blocos (`combat.long_shot_max_distance`)? Se sim, para e atira em parábola. Se não, desiste daquele inimigo de vez.
- **Ghast e blaze:** notados até `combat.long_sight_distance` (59) e atacados primeiro; o JNPC tenta se aproximar para atirar melhor (tag `jnpc_long_sight_targets`).

| Teste | Esperado | Aconteceu |
|---|---|---|
| Górgona (2 vezes) | fugir, sem olhar | ✅ fugiu, vida cheia |
| Ciclope, antes das mudanças (2 vezes) | fugir | ❌ encurralado, morto (golpe e queda) |
| Ciclope, só correr + pular | fugir | ❌ largava a fuga aos 24 blocos e voltava à base; morto |
| Ciclope, fuga perseguida | fugir | ❌ fuga contínua, mas lenta (passava dos pontos do caminho); agarrado e morto |
| Ciclope, tolerância do pulo corrigida | fugir | ✅ ~7 blocos/s, abriu 33–39 blocos, vida cheia por 30 s |
| Cocatriz (2 vezes) | não provocar; revidar | 🟡 não lutou; o olhar a 18–40 blocos tirou 6 a 10 de vida |
| Bruxa levada a 42 blocos | parar e atirar em parábola | ✅ parado, um acerto a cada ~3 s (19 → 7; ela se curava) |
| Bruxa levada a 72 blocos | desistir de vez | ✅ desistiu na hora e não voltou a ela |
| Ghast a 45 blocos | notar, atacar primeiro, aproximar | ✅ notado e acertado (10 → 3); fugiu voando, o JNPC desistiu a 59 blocos (aceito pelo usuário) |
| Homem do Fim bravo, com armadura | mirar as pernas às vezes | ✅ olhando 14° a 67° para baixo na maioria dos golpes; abatido |
| Homem do Fim calmo, JNPC sem armadura (0%) | olhar para os pés | ✅ olhou para baixo (11°), o homem do Fim ficou calmo |
| Jogador (Watcher) bate no JNPC, pvp ligado | sem reação | ✅ levou o dano (20 → 13), não revidou, seguiu a patrulha e comeu para se curar |

**Achado:** enquanto o JNPC olha para os pés de um homem do Fim que está na linha de tiro, ele não consegue mirar outro alvo na mesma direção (a mira e o olhar são a mesma coisa). Aceitável por enquanto.

**Cocatriz, por que o JNPC não reage:** o olhar dela só funciona a mais de 5 blocos e é bloqueado por blocos ou por cegueira; perto, ela morde (40 de vida, golpe fraco). O dano do olhar vem sem um "atacante" que o JNPC reconheça, então a autodefesa não dispara. Sugestões levadas ao usuário: (1) correr para perto dela (o olhar para) e lutar de espada; (2) sair da linha de visão (um bloco na frente basta); (3) fugir; (4) arco só perto, nunca de longe.

**Atualizações futuras pedidas na 3ª rodada:**
- **Caçar outros jogadores** (pedido do usuário).
- **Esconder-se do ghast** construindo paredes antes de revidar ou atacar primeiro (pedido do usuário).
- **Reação a jogador que ataca o JNPC:** hoje ele não reage (jogadores estão fora da autodefesa).
- **Telemetria antes do release** (pergunta do usuário): coleta de eventos do jogo enviada a uma plataforma online, para análises. Ver a resposta dada ao usuário; decidir antes do release.
- Observação do usuário: o JNPC não precisa estar sendo perseguido por um inimigo para acertá-lo em parábola de longe, basta já estar lutando com ele.
- **Limitação do homem do Fim aceita (2026-12-08), a rever:** olhando para os pés de um homem do Fim, o JNPC não mira outro alvo na mesma direção.
- **Telemetria (respostas do usuário em 2026-12-08), resolver antes do release final:** só eventos e comportamento dos JNPCs; os dados ficam num **repositório público** para análise; nomes de jogadores e dados protegidos não são compartilhados e são **descartados antes de serem exibidos**. A conferir antes: as regras atuais da Mojang, do CurseForge e da Modrinth; a LGPD e o GDPR (UUID e IP também contam como dados pessoais); a escolha de ligar ou desligar (de preferência desligado por padrão, ou decidido pelo host).

**Teste dos monstros, 4ª rodada (2026-12-08).** Pedidos do usuário: cocatriz, opção 1 (correr até ela e lutar de espada; correr + pular fica só no ciclope); jogador atacando: o JNPC usa as regras de preservar a vida (fugir ou lutar pela chance); notas do `PRIORIDADES.md` nos itens 6 (esperar e observar depois de fugir) e 7 (beira alta = encurralado). **Testes com jogadores: esperar um jogador real agir** (não simular com `/damage`).

| Teste | Esperado | Aconteceu |
|---|---|---|
| Cocatriz mirando o JNPC | correr até ela, espada | ✅ depois da correção do alvo que pisca: abatida até 1,7 de vida; o JNPC caiu para 5,3 |
| Ciclope com a espera depois da fuga (1ª versão, 5 s fixos) | não voltar ao perigo | ❌ voltou à base, foi pego |
| Ciclope com a espera renovada enquanto o vê | ficar longe observando | ✅ 45–50 blocos, vida cheia por 45 s |
| Pillager, JNPC numa plataforma 3x3 a 5 blocos do chão | beira = encurralado, defender | ✅ abatido com o arco, sem dano, sem queda |
| Jogador real ataca o JNPC (usuário com o Watcher, espada de netherite) | lutar (chance ≥ 55%) ou fugir | 🟡 0% em todos os golpes, com e sem armadura (a espada de netherite na mão já vence o Bob de ferro, que espera 0,75 s a mais por golpe): fugiu, encurralado deu 2 golpes, e ficou parado na espera depois da fuga (que se renova com o jogador à vista). O usuário achou o JNPC "confuso"; **mais testes contra jogadores nos próximos releases** |
| Piglin, JNPC sem ouro | lutar | ✅ abatido em ~3 s |
| Piglin, JNPC com capacete de ouro | não provocar | ✅ calmo a 3 blocos por 12 s, o JNPC não o atacou (antes do ajuste, a patrulha ativa atacava piglins sempre) |
| Piglin, ouro só no inventário | lutar (no jogo, só vestir acalma) | ✅ o piglin atacou e foi abatido |
| Piglin bruto, JNPC com capacete de ouro | lutar (o bruto ignora o ouro) | ✅ abatido; o JNPC ficou com 10,4 de vida |

**Ajuste dos piglins:** `CombatTargets.isInvader` deixa de fora o piglin quando o JNPC veste uma peça que acalma piglins (`PiglinAi.isWearingSafeArmor`, a mesma regra do jogo; no NeoForge aceita itens de mods), a não ser que o piglin já esteja atrás dele.

**Teste das árvores de mods (2026-12-08, mundo plano `flat_sandstone`).** Pedido do usuário: "todas em que as árvores aparecem de forma natural no mundo". 22 mods do ATM11 copiados para `run/mods`, `run/bob/mods` e `run/watcher/mods` (Terralith, Regions Unexplored, Croptopia, EvilCraft, Forbidden Arcanus, Integrated Dynamics, Occultism, Ars Magica Legacy, Thaumaturge, Aether II, The Undergarden, Allthemodium, Nullscape e as dependências). Uma árvore por tipo de tronco, colocada com `place feature` a 9 blocos da base do Bob ("patrulhar 10 ativo", 32 de terra na bolsa para a torre), no chão do próprio bioma. No teste, `patrol.harvest_retry_minutes` ficou em 0,1, porque todas as árvores nascem no mesmo ponto (voltou a 5 no fim). Resultados com as correções abaixo:

| Árvore | Troncos | Resultado |
|---|---|---|
| Terralith: bétula alta, carvalho escuro grosso, bordo, selva curvada | 15, 49, 17, 12 | ✅ inteiras e replantadas (4 mudas no 2x2) |
| Croptopia: macieira, canela | 6, 4 | ✅ inteiras e replantadas |
| Integrated Dynamics: menril; Ars Magica: witchwood (2x2) | 27, 53 | ✅ inteiras e replantadas |
| Occultism: otherworld | 4 | ✅ replantada com muda de carvalho (a árvore se disfarça de carvalho sem a "terceira visão") |
| EvilCraft: morta-viva | 6 | 🟡 inteira; 46 folhas, nenhuma muda (sorte) |
| Thaumaturge: silverwood | 77 | ✅ inteira e replantada |
| Thaumaturge: greatwood (2x2, gigante) | 296 de 370 | 🟡 replantada (4 mudas); 74 troncos acima dos limites (256 troncos por árvore, torre de 24) |
| Regions Unexplored: alpha oak, ashen, blackwood, cipreste, morta, eucalipto, lariço, magnólia, bordo, palmeira, pinheiro, bétula prateada, salgueiro, glicínia, cobalt (Nether) | 4 a 39 | ✅ inteiras e replantadas |
| Regions Unexplored: bambu | 20 | 🟡 inteira; 41 folhas, nenhuma muda (chance de 5% por folha) |
| Regions Unexplored: baobá gigante (2x2) | 40 | ✅ inteira; 1 de 4 mudas, replantio reservado (regra) |
| Regions Unexplored: kapok | 79 de 82 | 🟡 replantada; 3 troncos escondidos no miolo (mais de `gather.access_blocks`) |
| Regions Unexplored: socotra grande | 49 de 53 | 🟡 4 troncos atrás das folhas da copa densa; várias torres de 1–2 blocos sem acertar; sem muda |
| Regions Unexplored: sequoia grande | 284 de 410 | 🟡 gigante, acima dos limites; 1 muda replantada |
| Regions Unexplored: Joshua | 27 | 🟡 inteira (depois da correção das folhas); as folhas caem como itens quando o tronco sai, então não há folha para quebrar e as mudas ficam no chão |
| Regions Unexplored: carvalho pequeno | – | ⚪ o jogo recusou a colocação (`Failed to place feature`) |
| Regions Unexplored: bioshroom azul e rosa | – | ⚪ ignoradas (blocos de cogumelo; decisão do usuário abaixo) |
| Forbidden Arcanus: edelwood | – | ❌ não reconhecida: árvore sem folhas (só troncos ocos), e a regra exige folha natural |
| Aether II: amberoot, skyroot, skyplane, wisptop (chão do Aether) | 11, 5, 16, 16 | ✅ inteiras e replantadas |
| Undergarden: smogstem, grongle (2x2) (deepturf) | 24, 103 | ✅ inteiras; grongle com 3 de 4 mudas, reservado |
| Undergarden: wigglewood | 9 | 🟡 inteira; 16 folhas, nenhuma muda |
| Allthemodium: ancient (ancient grass) | 6 de 7 | 🟡 1 tronco escondido; nenhuma folha "solta" achada |
| Allthemodium: demonic (netherrack), soul (soul soil) | 4, 13 | 🟡 inteiras; o chão do teste recusou a muda (ela ficou na bolsa) |
| Nullscape: árvore de ossos | – | ✅ ignorada (não tem troncos) |

**Correções feitas no teste:**
- **Árvore inteira:** no modo árvore, o cubo de trabalho cresce até cobrir todos os troncos ligados à base, mais 2 blocos (`GatherBehavior.expandAreaTo`, `collectTreeLogs`, `TREE_AREA_MARGIN`). Antes, a copa fora do raio da patrulha ficava de pé e o JNPC subia e descia a torre sem terminar (visto pelo usuário).
- **Folhas da copa alta (pedido do usuário: "expandir o raio de visão para cima"):** a busca das folhas vai até o tronco cortado mais alto + `gather.leaf_spread`; a torre das folhas sobe até `gather.max_tree_pillar_height`; folhas a mais de 5 blocos da base vão direto para a torre (`TreeReplantBehavior.GROUND_LEAF_HEIGHT`).
- **Folhas de mod sem `persistent`/`distance` (Joshua Leaves):** vale a propriedade `natural`; sem nenhuma marca, a folha conta como natural; folha que não seca é solta quando não há tronco encostado.
- **Log:** muda recusada pelo chão diz "could not plant ... the ground refused it" (antes, "replanted 0").

**Decisões do Claude neste teste (confirmar com o usuário):**
- O cubo de trabalho cresce até a árvore inteira, mesmo passando do raio da patrulha (a árvore é uma unidade; a base continua tendo de estar dentro).
- Folha de mod sem nenhuma marca de "natural" conta como natural (risco: uma construção com essa folha pode ser vista como árvore).
- Folhas a mais de 5 blocos acima da base vão direto para a torre.

**Decisão do usuário (2026-12-08):** árvores com blocos de cogumelo (bioshroom do Regions Unexplored, cogumelos gigantes do Undergarden) ficam de fora por enquanto e precisam de **validação manual em atualizações futuras**.

**Achados para atualizações futuras (a decidir com o usuário):**
- **Recolher mudas caídas:** quando as folhas caem sozinhas (Joshua, ou a copa que secou durante um corte demorado), as mudas ficam no chão como itens; o JNPC poderia recolhê-las em volta da árvore antes de desistir do replantio.
- **Árvores sem folhas** (edelwood): precisam de outra regra para "natural", por exemplo uma tag de troncos que sempre contam como árvore.
- **Árvores gigantes** (sequoia, greatwood): passam de 256 troncos e da torre de 24; decidir se sobem os limites ou se ficam pela metade de propósito.
- **Copas densas** (socotra, kapok, ancient): troncos escondidos atrás de folhas ou no miolo; o JNPC monta várias torres pequenas sem acertar.
- **Mudas recusadas pelo chão** (demonic, soul): conferir no mundo real, no solo da dimensão do mod.

**Para os próximos releases (jogadores):** rever a espera depois da fuga quando o perigo é um jogador (parado olhando para quem acabou de bater parece "confuso"); a conta supõe luta corpo a corpo e o JNPC esperando 0,75 s a mais por golpe, o que pesa muito contra ele; a ideia de caçar jogadores.

**Atualizações futuras pedidas nesta rodada (levar ao `DESIGN.md` no fechamento):**
- **Kiting:** sempre tentar manter uma distância segura do monstro, com uma chance sorteada de o JNPC não fazer isso, para a luta continuar justa (o monstro precisa poder acertá-lo).
- **"Fator medo"** contra monstros que não estavam previstos e precisam de comportamento próprio (górgona: não olhar; ciclope: não ser agarrado). Por enquanto o JNPC foge deles.
- ~~**Flechas mais longe com compensação de queda**~~ **Feito na 3ª rodada (tiro em parábola).** Pergunta original: sim, é possível. Hoje o JNPC já mira um pouco acima para compensar a queda, mas só atira até `combat.ranged_max_distance` (20 blocos). Um arco todo puxado alcança bem mais (cerca de 60 blocos em parábola); seria preciso calcular o ângulo de tiro em arco (conta de balística) e aceitar a pontaria pior de longe.

**Pedidos do usuário para a 2ª rodada (2026-12-08; feitos):** espera depois da barra cheia em 0,75 s (feito); dar uma arma de longe ao JNPC; creeper no corpo a corpo: um golpe e recuar correndo, repetindo até abater; enderman: se a chance de vitória for menor que 55%, olhar para os pés do enderman (não provocá-lo).

**Próxima etapa (pedido do usuário em 2026-12-07):** depois do teste do baú infinito, uma **fase de testes visuais** de todas as funcionalidades feitas até agora (o usuário olhando no jogo). Os testes abaixo que ainda faltam entram nela.

- ~~**"Baú infinito" (pedido em 2026-12-07)**~~ **Testado em 2026-12-07** (Baú de Expedição em 739, 73, 1038; funil embaixo levando para um baú duplo):
  - **Reconhece o baú?** Sim, simples e duplo. O funil embaixo não muda nada para o JNPC.
  - **Acha que o baú encheu?** Sim, quando volta antes de o funil esvaziar. O funil tira 2,5 itens por segundo (uma bolsa cheia de 1728 itens leva cerca de 11,5 min). Baú simples: na segunda bolsa seguida, ele guardou o que cabia (751) e pôs o resto (977) num baú temporário ao lado, como num baú cheio comum. Baú duplo: duas bolsas cheias seguidas couberam (3456 itens), sem baú temporário.
  - **Longe:** o funil **para** enquanto não há jogador perto (o chunk não está carregado): o baú de baixo ficou parado nos ~55 s em que o JNPC estava longe. O depósito longe (`FarDeposit`) guardou só o que cabia (132 itens), e o resto ficou na bolsa (longe não há baú temporário).
  - **Conclusão para o jogador:** o "baú infinito" funciona, mas só esvazia com alguém por perto; um Baú de Expedição duplo dá mais folga.
  - **Achado (o usuário decidiu resolver depois, 2026-12-07):** o limite de 3 baús temporários conta os baús do jogador no mundo todo. O Bob tinha 3 cheios de um teste antigo, longe da base, e por isso não pôs nenhum ao lado do baú novo; o aviso dizia "os 3 baús temporários estão cheios". Opções: contar só os baús perto do Baú de Expedição atual, ou avisar onde estão os antigos.
  - **Corrigido no teste:** com o inventário cheio, a picareta do cinto (ToolBelt) não tem para onde sair, mas a pergunta "consegue quebrar?" dizia que sim, e o "minerar" pulava pedra por pedra com "sem ferramenta adequada". Agora o cinto só conta com um espaço vazio (`ToolContainers.canBorrow`): a tarefa diz "sem ferramenta" uma vez e o JNPC fica parado. Também visto: o minerar longe usou a picareta do cinto (desgaste 52 pontos) e ela voltou ao cinto vestido.
- **Árvores de mods: testadas em 2026-12-08** (ver a tabela no começo desta seção).
- **Corte de todas as árvores do Minecraft vanilla (agendado em 2026-12-07):** carvalho (pequeno e grande), bétula (e a alta), pinheiro (1x1 e gigante 2x2), selva (1x1 e gigante 2x2, com as vinhas), acácia, carvalho escuro (2x2), mangue (raízes e propágulo), cerejeira, carvalho pálido (2x2) e os fungos gigantes do Nether (carmesim e distorcido). Para cada uma: reconhece como natural, corta tudo (sem troncos flutuando), quebra só as folhas necessárias e replanta a espécie certa (ou não, pelas regras). Ao vivo e longe (`FarCatchUp`).
- **Comportamento com mobs hostis e neutros (agendado em 2026-12-07):** hostis (zumbi, esqueleto, aranha, creeper, enderman provocado, bruxa) e neutros (enderman, lobo, abelha, lhama, golem de ferro, piglin zumbificado, urso polar, golfinho). O JNPC nunca deve provocar um neutro sem motivo (olhar o enderman, bater num piglin zumbificado e atrair o grupo), deve se defender quando atacado e não deve entrar em brigas que não são dele.
- **Piglins e armadura de ouro (agendado em 2026-12-07):** o comportamento dos piglins com o JNPC **vestindo** alguma peça de ouro (no jogo normal, ficam neutros) e com ouro só **no inventário**, sem vestir (no jogo normal, atacam). Conferir se o JNPC provoca piglins (abrir baú, minerar ouro perto deles) e se, longe, o perigo da área leva isso em conta.

### Etapa 1 concluída (ajustes da Fase 4)

- **6b.4:** `FarWork.applyHunts` grava na ficha, depois da caça longe, o fim do intervalo da caça AO VIVO (`continueHuntInterval`): a fração que faltava do intervalo longe (`hunt_interval` x `far.hunt_interval_multiplier`) vira a mesma fração do intervalo ao vivo. O `JnpcManager.spawn` lê o `hunt_ready_at` da ficha atual (não da cópia de antes do cálculo).
- **7c.6:** `FarCombat.rollLoot` ganhou uma versão que devolve a sobra numa lista; na caça longe, a sobra do animal entra na bolsa depois da ida ao Baú de Expedição (como no minerar). As lutas longe continuam perdendo a sobra (etapa 2).
- **6c.5:** `FarCatchUp.removeTree`: a árvore sai inteira de uma vez. Antes, a permissão de todos os blocos (clique esquerdo `LeftClickBlock` + evento de quebra `BreakBlockEvent`, novos `BlockBreaker.clickAllowed` e `breakAllowed`); um recusado = a árvore fica de pé. Depois, bloco a bloco: ferramenta na mão (`BlockBreaker.equipToolFor`), drops da loot table real na bolsa (o que não couber cai no chão), XP, desgaste (`ItemStack.mineBlock`), estatística "minerado" e o bloco vira ar. A muda é a que mais caiu das folhas da árvore e é plantada como antes (2x2 precisa de 4). A árvore conta como 1 no `far.blocks_per_tick`. A colheita das plantas (`breakInstantly`) também passou a perguntar o clique esquerdo.

Testado com servidor + clientes Alice e Bob ("patrulhar 16 pacifico", machado de ferro; 2 carvalhos, 1 bétula e 1 carvalho escuro 2x2 colocados com o JNPC longe; 30 min adiantados e o Bob chegando):
- 4 árvores, 324 blocos de uma vez; na área, nenhum tronco, nenhuma folha e nenhum item no chão depois; mudas plantadas nos 4 troncos de baixo (as 4 do carvalho escuro também); bolsa com troncos, gravetos, maçãs e as mudas que sobraram; machado com 50 de desgaste.
- JNPC em modo aventura (quebra proibida): "may not break ... the whole tree stays", a bétula ficou inteira.
- "caçar vaca 16" com 10 vacas perto da base, bolsa de 1 espaço e baú a 5 blocos, 27 min adiantados: 5 vacas, 16 itens, 4 idas ao baú (2+2+2+9 guardados) e 1 item guardado ao vivo logo depois: nenhum item perdido. Na volta, "próxima caça em 1.0 min" e "esperando o intervalo" (antes caçaria na hora).

**Não testado:** mod de claim de verdade recusando (etapa 8, FTB Chunks); bolsa cheia no meio da árvore (o resto cai no chão).
**Observação do teste:** a contagem dos animais longe mede a distância a partir da BASE (aqui 23 120 23); vacas a mais de 16 blocos dela não entram, mesmo perto do JNPC (o `debug huntcheck` mede a partir do JNPC).

Decisões tomadas pelo Claude na etapa 1 (**confirmar com o usuário**):
- Bolsa cheia no meio da árvore inteira: o que não cabe cai no chão no lugar do bloco (como os drops de caça ao vivo), e a colheita longe para depois dela.
- A remoção da árvore não dispara o `BlockDropsEvent` (mods que mexem nos drops por esse evento, como ímãs, não veem a árvore) nem a animação de quebra; os modificadores globais de loot valem.
- A permissão da árvore inteira dispara o evento de quebra de todos os blocos antes de tirar algum. Se um bloco do meio for recusado, um mod de log pode ter anotado quebras que não aconteceram (raro).

**Confirmadas pelo usuário em 2026-12-06** (as três acima).

### Etapa 2 concluída (drops das lutas longe enchendo a bolsa)

- `FarCombat.apply` sorteia os drops monstro a monstro; quando os de um monstro não cabem, o JNPC "vai" ao Baú de Expedição (`FarDeposit`, a mesma ida do minerar e da caça longe) e a sobra entra na bolsa depois. Se a ida falha (sem baú, outra dimensão, recusado, cheio), a sobra se perde e o baú não é tentado de novo nesta conta. As idas saem do tempo de trabalho longe (o `FarClock` passa ao `FarWork` o tempo menos as idas das lutas).
- Novo `FarDeposit.depositAndInsert`: repete a ida ao baú enquanto sobrar item e o baú aceitar (achado no teste: com a bolsa de 1 espaço, o esqueleto solta osso e flecha e a flecha não cabia nem na bolsa recém-esvaziada). Usado também pelo minerar e pela caça longe.
- **Modo bolsa cheia:** os drops só são sorteados no fim da conta, então o relógio longe não sabe quando a bolsa encheu. A bolsa cheia segue para quem a recebe: o JNPC que volta ao mundo cuida dela ao vivo (leva ao baú, baú temporário, ou o modo bolsa cheia da patrulha); o jogador que entra recebe a bolsa no inventário.

Testado com servidor + cliente Bob ("patrulhar 8 pacifico", armadura e espada de diamante, meia-noite, Normal, bolsa de 1 espaço, 90 min adiantados):
- Com o baú: 10 lutas, 4 idas ao baú (uma repetida pela flecha), nenhum item perdido.
- Baú quebrado: "nothing stored", 21 itens perdidos, o JNPC voltou com a bolsa cheia e, ao vivo, pôs um baú temporário no lugar do baú quebrado e guardou nele (regra da Fase 3).

**Não testado:** o jogador entrando com a bolsa cheia de drops (mesma conta; a bolsa vai para o inventário dele).

Decisões tomadas pelo Claude na etapa 2 (**confirmar com o usuário**):
- O modo bolsa cheia não começa no meio da sessão longe por causa dos drops das lutas (o relógio não sabe quando encheu); ele começa, se for o caso, quando o JNPC volta ao mundo.
- Sem poder guardar, os drops que não cabem se perdem (como itens no chão longe), como antes.

### Ajuste antes da etapa 3: fila de árvores (pedido do usuário, contra lag)

- Na volta ao mundo, as árvores da patrulha longe somem **de 2 em 2 por tick** (`far.trees_per_tick`, padrão 2), em vez de todas de uma vez.
- **Árvore grande** (vanilla ou de mod) com mais de `far.big_tree_blocks` blocos (padrão 128) some aos poucos, `far.big_tree_blocks_per_tick` blocos por tick (padrão 32). Ordem: folhas primeiro, depois os troncos de cima para baixo. A muda é plantada quando o último bloco sai.
- Cada bloco vai para a bolsa como se o jogador o tivesse quebrado (drops reais com a ferramenta, XP, desgaste, estatística). O que não cabe cai no chão ao lado.
- **Achado:** na 26.1.2, `#minecraft:dirt` não tem podzol, grama nem micélio, então o pinheiro gigante (que nasce em podzol) não era reconhecido como árvore, nem ao vivo nem longe. Nova tag `i_still_here:jnpc_tree_soil` (padrão `#minecraft:substrate_overworld`: terra, grama, podzol, micélio, lama, musgo), usada para achar a base da árvore e para plantar a muda. `#minecraft:grass_blocks` entrou em `jnpc_hand_breakable` e `jnpc_diggable`.

Testado com servidor + Bob + Watcher (10 min adiantados): pinheiro gigante no podzol (400 blocos) e árvore grande da selva (299 blocos) sumiram aos poucos, a bétula sumiu de uma vez, as três mudas foram plantadas e a bolsa recebeu 308 itens (troncos e mudas).

**Observação do teste (comportamento que já existia):** um pinheiro que o JNPC começou a cortar **ao vivo** ficou com troncos flutuando quando ele saiu do mundo no meio do corte (Bob se afastou). O corte ao vivo interrompido não era retomado. **Resolvido antes da etapa 4** (escada caracol e "terminar na volta").

Decisões tomadas pelo Claude neste ajuste (**confirmadas pelo usuário em 2026-12-06**):
- Uma árvore grande que já começou a sumir termina de sumir mesmo se o tempo longe acabar ou a bolsa encher nesse meio-tempo (o custo foi pago antes de começar).
- Se o JNPC sair do mundo no meio de uma árvore grande, o resto dela fica como está. **Pedido do usuário:** quando o Diário de Expedição existir (Fase 6), ele deve trazer uma nota avisando o jogador dessa árvore pela metade (onde ficou). `TODO(fase6)`.

### Pendências de desenvolvimento (2026-12-07)

O `PRIORIDADES.md` é a ordem de decisão do JNPC no jogo (o usuário reorganiza). O trabalho de desenvolvimento pendente fica aqui:
- Pontes agachado: **feitas e testadas** (ver a seção do modo pacífico e pontes). **Pontes temporárias gravadas (item B7, 2026-12-07):** no attachment `TEMP_BRIDGES` do .dat (o mesmo arquivo do inventário, como a dívida da torre), com a beira, os blocos e a origem de cada um; não na ficha (codec no limite e o inventário precisa seguir junto). Gravado a cada bloco posto, ao terminar e ao desmontar. Testado: `save-all` e servidor derrubado à força com a ponte de 5 tábuas de pé; ao religar, o JNPC leu "1 temporary bridge left from before", desmontou a ponte no fim do "coletar", as 64 tábuas voltaram ao inventário e a lista saiu do .dat. A ponte também segue com o jogador quando ele entra (o próximo JNPC a desmonta).
- Oscilação depois da fuga (volta ao trabalho por 1 s e foge de novo) e queda de beira alta na fuga: propostas marcadas com 🆕 no `PRIORIDADES.md`.
- Testes do fechamento da Fase 5 (baú infinito, todas as árvores e as vinhas da selva, mobs hostis e neutros, piglins e ouro, perigo longe).
- Etapa 8 (compatibilidade ATM11): **concluída** (ver "Etapa 8 concluída"); a mochila Sophisticated aberta pelo jogador também foi testada (comeu da mochila ao vivo); lápide e aviso da mochila em "Lápide e aviso da mochila".
- Fechamento da Fase 5: `DESIGN.md` e `CLAUDE.md` (perguntar antes).
- Perguntas abertas: decisões "confirmar" das árvores grandes e da etapa 5.
- **Respostas do usuário (2026-12-07), já aplicadas:**
  - Modo pacífico: só na patrulha (como já era).
  - Patrulha pacífica longe: menos lutas, mas não nenhuma (evento raro): `risk.pacific_encounter_multiplier` (0,25) em `FarCombat.plan`.
  - Comer só em segurança, salvo com menos de 6 corações: `hunger.danger_eat_health` (12) e `JnpcBrain.isInDanger` (fugindo, lutando contra inimigo, ou golpe de mob nos últimos 5 s).
  - Radar: ferramenta de debug, fora do release (desligado por padrão; a página fica só no repositório).
  - Ponte permanente: blocos da bolsa primeiro; os do inventário do jogador só quando a bolsa não basta (último caso). É o que `PillarClimb.takeMaterial` já faz.
  - `/ish list` sem o UUID.
  - Ferramentas de teste: `/ish debug tools <jogador>` (Debug Pickaxe, Axe, Shovel, Hoe e Shears: itens do jogo, de ferro, Eficiência V e inquebráveis); `finite`/`infinite` para testar o desgaste. Os testes passam a usar essas ferramentas.
- **Teste da árvore grande com galhos (2026-12-07):** árvore gigante da selva gerada (`place feature minecraft:mega_jungle_tree`). O JNPC subiu pela escada caracol (19 andares) e cortou 82 troncos de dentro, incluindo os galhos ao alcance (`gather.spiral_branch_radius`). **Ponte: não**, a ponte é no nível dos pés, a partir do chão; os galhos ficam no ar. Sobrou 1 tronco (128, 152, 131): a ponta de um galho toda coberta de folhas (as 6 faces), invisível de dentro do tronco. **Feito (pedido do usuário):** a escada quebra as folhas que escondem um galho ao alcance (até 3 por galho, `TrunkSpiral.hiddenBranch`); o coletar também passou a enxergar troncos cobertos de folhas nos 6 lados (`GatherBehavior.leavesHiding`). **Testado:** duas árvores gigantes da selva, galho escondido destapado (1 e 2 folhas) e nenhum tronco sobrando; com o Debug Axe, 50 troncos em 24 s.

### Torre de blocos: inventário, tábuas e "subir mais" (relato do usuário em 2026-12-07)

**Relato:** coletando madeira, o JNPC via troncos flutuando, mas não montava a torre, mesmo com blocos no inventário.
**Causas:** (1) a torre só usava blocos da BOLSA (regra da Fase 3), e a bolsa estava vazia; (2) a tag não tinha tábuas nem pedra lisa; (3) defeito: a conta de "subir mais" do topo da torre começava do chão e esbarrava nos próprios blocos da torre, então ele nunca subia mais (descia e montava outra, e os troncos mais altos ficavam).
**Decisões do usuário:** a torre usa a bolsa e depois o inventário, e cada bloco volta para onde saiu (dívida no attachment `pillar_borrowed`, no mesmo `.dat` do inventário); a tag ganha `#minecraft:planks`, pedra, deepslate, andesito, diorito e granito (troncos fora), com o caminho do datapack mostrado no README.
**Testado:** Bob com 256 tábuas e bolsa vazia: antes, 32 troncos e 40 deixados; depois da correção, torres de até 10 blocos, 92 troncos, 0 deixados; as 256 tábuas voltaram ao inventário e nenhuma foi para a bolsa.
**Sobre a escada caracol nesse teste:** os troncos eram restos flutuantes de testes antigos (sem a base no chão). A escada só vale para tronco 2x2 inteiro com entrada no chão (`TrunkSpiral.plan`), então a torre era o caminho certo.

### Modo pacífico e pontes (pedido do usuário em 2026-12-07; plano a confirmar)

**Respostas do usuário:**
- **Patrulha pacífica:** foge de monstros que o veem ou o têm como alvo. Se um monstro o atacar primeiro, luta só com quem atacou e foge se a vida cair (como no seguir); depois volta a evitar os outros. Se quem atacou foi um esqueleto (ou outro atirador): com arco e flechas, revida; sem eles, foge e só luta encurralado.
- **Pontes:** o JNPC põe blocos agachado na beira, como um jogador. Ponte feita só para quebrar troncos de árvore é desmontada depois; ponte para chegar a outro lugar (ex.: o outro lado de uma ravina) fica no mundo.

**Feito (modo pacífico):** `RaiderAvoidance` foge também de monstros na patrulha pacífica (config nova `patrol.pacific_flee_distance`, padrão 10): de quem o vê dentro dessa distância e de quem o tem como alvo (`Mob.getTarget`). Quem ataca primeiro vira o "agressor" (`revengeTarget`) e é enfrentado pela autodefesa do `JnpcCombat`; atirador sem arco do JNPC = fuga. Creeper nunca deixa o JNPC "encurralado" (o JNPC morreu num teste por parar ao lado de um). `JnpcBrain.currentPatrol` agora enxerga a patrulha por trás do corte de árvore e do replantio (`JnpcBehavior.resumesTo`): antes, o corte "esquecia" que a patrulha era pacífica.
**Testado:** zumbi (fuga, depois revide quando acertado), esqueleto sem arco (fuga), creeper (fuga sem parar), esqueleto com arco durante a escada caracol (larga a árvore, foge e revida quando acertado).
**Regra geral do usuário (2026-12-07):** "o JNPC age como um ser vivo; caso haja uma agressão contra o JNPC, toda ação que ajuda a preservar sua vida é prioridade". A ordem do cérebro já é fuga → poções → combate → tarefa; a revisão caso a caso está no `PRIORIDADES.md`.
**Feito (pontes):** `BridgeBuilder` + `BridgeCleanupBehavior`, config `gather.max_bridge_length` (12; 0 desliga). Uma ponte começa quando um bloco do "coletar"/"minerar" não foi alcançado e há vão reto (ar, água, plantas; nunca lava) até chão firme mais perto do alvo, dentro da área. Ponte para troncos = temporária, desmontada um bloco por vez do lado de lá para a beira. Tábuas agora saem com a mão (`jnpc_hand_breakable`), para um JNPC sem machado poder usar tábuas na torre e na ponte.
**Testado:** duas plataformas no ar com vão de 5 e uma árvore do outro lado: ponte de 5 tábuas, travessia, 4 troncos cortados, desmontagem a pé (3 s), JNPC na beira, as 256 tábuas de volta ao inventário e o vão vazio.
**A confirmar:** ponte permanente gasta os blocos do inventário (hoje gasta).
**`/ish` e `/ish debug tp` (pedido do usuário em 2026-12-07):** forma curta de todos os comandos e um teleporte de debug para trazer o JNPC de volta à área de testes (desfaz torre e escada, larga luta e caminho). Testado pelo usuário no Watcher.

### Radar dos JNPCs, caminho 1 (pedido do usuário em 2026-12-07)

O usuário pediu uma visão de radar dos JNPCs fora do jogo, para acompanhamento e material de divulgação; se o público gostar, vira funcionalidade com configurações de privacidade. **Caminho 1 (feito):** o servidor grava `<mundo>/i_still_here/radar/radar.json` (`jnpc/RadarExport.java`, troca atômica do arquivo) e a página `tools/radar/radar.html` desenha o radar sem internet e sem servidor web (ao vivo no Chrome/Edge, replay do `history.jsonl`, modo demonstração). Área nova `radar`: `enabled` (padrão desligado), `interval_seconds`, `hide_coordinates` (padrão ligado: desloca tudo por um valor sorteado a cada início do servidor, guardado só na memória), `show_names`, `include_players` e `history`. Nomes anônimos têm contagem separada por tipo e ficam iguais enquanto o servidor estiver ligado; o jogador e o JNPC dele recebem números sem relação.
**Testado:** JNPC longe, JNPC ao vivo (tarefa, base, raio, ritmo, vida, fome), jogadores, `show_names false`, `history true` (uma linha por retrato) e `hide_coordinates false`; a página desenhou o retrato real.
**Caminho 2 (futuro):** marcadores no BlueMap/Dynmap.
**Confirmar com o usuário:** se o radar entra no release (e com quais padrões de privacidade) ou fica como ferramenta de divulgação.

### Criativo e espectador não viram JNPC (pergunta do usuário em 2026-12-07)

O usuário notou que o Bob saiu no criativo e o JNPC continuou no criativo (o modo de jogo vem do `.dat`): invencível, sem fome, sem desgaste e sem drops (bolsa vazia), e longe a conta o trataria como sobrevivência. **Decisão do usuário:** quem sai no criativo ou no espectador **não vira JNPC**. Feito em `JnpcManager.onPlayerLoggedOut` e conferido de novo no `JnpcManager.spawn` (fichas antigas, reinício, fila, volta do "longe"): a ficha é apagada e o `.dat` fica como estava. Testado: depois do reinício, a ficha do Bob (salvo no criativo) foi recusada ("saved player is in creative mode"); o Watcher saiu no criativo e nenhum JNPC foi criado.

### Lápide e aviso da mochila (decisões do usuário em 2026-12-07)

- **Lápide na morte do JNPC** (muda a regra da Fase 4; atualizar o `DESIGN.md` no fechamento): com mod de lápide, o JNPC morre de verdade (`JnpcDeath.buryInGrave`, chamado pelo `JnpcManager.processDeaths`) e o mod cria a lápide onde ele morreu.
  - keepInventory **desligado**: vai tudo (inventário e bolsa; a bolsa entra nos espaços livres do inventário antes da morte, e o que não couber continua na bolsa e é entregue no login).
  - keepInventory **ligado**: só os itens da bolsa. O inventário é guardado à parte durante a morte e volta depois; a gamerule é desligada só durante a chamada (sem avisar os clientes), porque os mods de lápide não criam lápide com keepInventory.
  - O desgaste de 75% a 90% da durabilidade que resta e a metade do XP da bolsa continuam valendo.
  - Morte longe: a lápide fica onde o JNPC estava, quando ele volta ao mundo na hora prevista da morte (o chunk carrega).
  - Depois da morte, o evento de renascimento (`PlayerRespawnEvent`) é disparado: o Epitaphs só tira a marca de "morto" nele, e sem isso a próxima morte do jogador real não teria lápide (testado: tem).
  - **Decisões do Claude, confirmadas pelo usuário em 2026-12-08 ("Podem ficar"):** (1) se o jogador entra antes de o JNPC morto longe voltar ao mundo (raro), não há lápide e vale a regra "guarda os itens", porque matar o jogador real mostraria a tela de morte; (2) sem keepInventory, o XP do jogador segue a regra do jogo (cai no chão onde o JNPC morreu); (3) com mod de lápide, itens em espaços de outros mods (Curios) vão para a lápide mesmo com keepInventory, porque o mod de lápide os lê direto; (4) a mensagem de morte aparece no chat para todos ("Bob died").
- **Waypoint:** a morte do JNPC não marca waypoint. Mods de mapa (Xaero, JourneyMap) marcam a morte no cliente do jogador, e o cliente dele não está conectado quando o JNPC morre. O aviso do login dá as coordenadas da lápide.
- **Aviso da mochila nunca aberta** (`BackpackNotice`): ao pegar uma mochila nova que ainda não foi aberta, o jogador recebe um aviso no chat. "Nunca aberta" = o item tem inventário pela capability de itens, mas com 0 espaços (`ContainerFood.isUnopenedContainer`). A conta é feita uma vez por segundo; o aviso sai quando ela sobe (a primeira conta depois do login não avisa). O aviso pode ser desligado em Esc > Mods > I Still Here > Config: primeira config de cliente do mod (`client/IStillHereClientConfig`, arquivo `config/i_still_here-client.toml`), com a tela pronta do NeoForge. Adiantado da Fase 7 em tamanho mínimo, com a aprovação do usuário.

### Mods de prioridade alta do ATM11 (decisões do usuário em 2026-12-07)

Jars copiados para `run/mods`, `run/watcher/mods` e `run/bob/mods`: Simple Magnets, Item Collectors (e as bibliotecas supermartijn642), Clumps, Artifacts, Iron's Jewelry (e Iron's Lib, GeckoLib), Baubley Heart Canisters, ToolBelt, Silent Gear (e Silent Lib), Just Dire Things, FTB Quests. Curios, Lootr e Apotheosis já estavam.

- **Lootr:** baús do Lootr bloqueados como Baú de Expedição (`#lootr:containers` e `lootr:inventory` na tag `jnpc_chest_refused`, opcionais). Testado: o baú do Lootr foi recusado ("este bloco não guarda itens": ele nem expõe inventário pela capability) e um baú comum ao lado, aceito.
- **Aviso de armazenamento:** o texto usa o nome do próprio item (variável), não "mochila". Testado: o cinto do ToolBelt tem 2 espaços sem ser aberto e não recebe aviso; a mochila nova, sim.
- **Missões:** o JNPC não deve completar nem avançar missões, como já não ganha conquistas. O FTB Quests já o ignora: a biblioteca FTB (`Misc.isFakePlayer`) trata como falso qualquer jogador cuja classe não é exatamente `ServerPlayer`, e o FTB Quests usa isso em matar, itens, dimensão, tarefas automáticas e abrir baú. O Apotheosis libera os níveis de mundo por conquistas (bloqueadas pelo `PlayerAdvancementsMixin`).
  - **Pergunta ao usuário:** as estatísticas do jogo (blocos minerados, distância andada) continuam contando para o jogador, por decisão da Fase 5, etapa 6 ("são trabalho de verdade do personagem"). As missões de estatística do FTB Quests as leem quando o jogador volta, então avançam pelo trabalho do JNPC. Bloquear as estatísticas do JNPC também?
  - **Resposta do usuário (ANALISES_PENDENTES.md): "não contar mais para as estatísticas do jogo". Feito (2026-12-07):** `JnpcPlayer.awardStat` e `resetStat` não fazem nada: nenhuma estatística (nem o placar ligado a ela) muda enquanto o JNPC age.
- **Dragões:** tag de estrutura `jnpc_dragon_areas` (`#iceandfire:dragon_roost` e `#iceandfire:dragon_cave`, opcionais). O `DangerScanner` conta os lugares da área que caem na planta (x e z, sem a altura: o dragão voa) dessas estruturas: `DangerProfile.dragonShare`, gravado na ficha. Longe, lutas contra dragão a `risk.dragon_encounters_per_hour` (2) x a parte dragão (x `risk.pacific_encounter_multiplier` na patrulha pacífica); o JNPC vence só com `risk.dragon_win_chance` (10%), sem despojos; perdeu, morre ("morto por um dragão"). Ao vivo, os dragões de verdade lutam como qualquer mob. Testado com uma vila no lugar do ninho (datapack de teste): perfil com 100% de área de dragão, morte prevista em 9 min, lápide criada. `debug risk` passou a mostrar a área de dragão e as estruturas do chunk do centro.
  - **Decisões do Claude (confirmar):** valores 2 lutas/h e 10%; a área é a planta inteira da estrutura (sem margem em volta); a vitória não dá despojos nem XP.
- **Teste com o Ice and Fire de verdade (2026-12-07):** o servidor abriu com o Ice and Fire (e Uranus, Jupiter). Ninho de dragão elétrico em 720, 1040: `debug risk` achou `iceandfire:lightning_dragon_roost` e 37,5% de área de dragão na patrulha de raio 16. `debug combat 600`: morte "por um dragão" aos 127 min, igual com ferro, diamante ou espada mítica. **O equipamento não muda a luta contra dragão:** ela é um sorteio fixo (`risk.dragon_win_chance`). Ler os números do próprio dragão não serve: um dragão criado só para ler atributos nasce filhote (20 de vida, 1 de dano; a idade vem do ninho).
  - **Pergunta ao usuário:** a chance de vencer o dragão deve subir com o equipamento (por exemplo, pelo dano por golpe e pela armadura)?
  - **Decisão do usuário (2026-12-07): trocar os 10% fixos pela mesma conta de dano (DPS) de todas as criaturas, com os despojos do dragão. Feito (2026-12-08):**
    - Pasta de datapack nova `jnpc_dragons` (`jnpc/DragonRules.java`): para cada estrutura (ninho e caverna de fogo, gelo e raio), o mob, o NBT da cópia (`AgeTicks` = idade, `Variant` = cor), a loot table do corpo, quantas vezes ela é sorteada e itens extras (o coração). Entradas de mods ausentes são ignoradas.
    - O `DangerScanner` guarda a parte de cada estrutura (`DangerProfile.dragonAreas`); longe, o dragão da luta é sorteado pelo peso de cada área e luta com a conta normal (corpo a corpo ou arco, variação de dano). Config `risk.dragon_win_chance` removida.
    - **Correções achadas no teste:** (a) a luta fatal contava como vitória (monstro na lista, despojos e XP): agora a morte desfaz a última luta (`Tally.loseLastFight`); (b) a conta feita no login ignorava a armadura (os bônus de atributo do equipamento só entram no primeiro tick): `FarCombat.syncEquipmentAttributes` os aplica antes da conta.
    - **Testado (ninho elétrico em 720, 1040):** netherite Proteção IV + espada Afiação V: 42 golpes e 28 de dano por dragão, morte; com Afiação 30: 19 golpes e 13 de dano. Login longe com 8 lutas/h: 11 dragões derrotados, escamas elétricas, carne, 11 corações e 1650 de XP; a luta fatal ficou sem XP e sem despojos; com a armadura no login, 152,9 de dano em 11 lutas.
    - **Decisões do Claude (confirmar):** (1) idade média do ninho (55 dias) e da caverna (100 dias), já que a idade real do dragão daquele ninho não é conhecida longe; (2) a cor é a primeira de cada tipo (vermelho, azul, elétrico); (3) o corpo é sorteado 9 vezes (ninho) e 18 vezes (caverna), como o jogador que colhe o corpo (idade / 5); o crânio, o ovo e o sangue ficam de fora (pedem ferramenta própria ou uma fêmea adulta); (4) um dragão que o equipamento não consegue ferir é evitado (sem luta), com aviso no log; (5) o sopro (fogo, gelo, raio) não entra na conta: o dano é o do ataque do dragão, um golpe por segundo.
- **Equipamento de mods na conta longe (2026-12-07):** a conta partia do valor BASE do jogador e somava só a arma, então bônus de acessórios do Curios não contavam. Agora (`FarCombat.withWeapon`) ela copia o atributo de verdade do JNPC, tira o item da mão e põe a arma escolhida. Números de uma luta por monstro (`debug combat`, linhas "por luta contra", terras desconhecidas, dificuldade normal):

  | Equipamento | Zumbi: golpes / dano tomado | Esqueleto | Aranha | Creeper |
  |---|---|---|---|---|
  | Espada de ferro, sem armadura | 4 / 7,5 | 4 / 6,0 | 3 / 4,0 | 4 / 6,0 |
  | Espada e armadura de ferro | 4 / 3,0 | 4 / 2,4 | 3 / 1,6 | 4 / 2,4 |
  | Diamante Afiação V + Proteção IV (netherite deu o mesmo) | 3 / 1,0 | 2 / 0,8 | 2 / 0,8 | 2 / 0,8 |
  | Mesma armadura + espada mítica do Apotheosis (afixos violent, graceful) | 2 / 0,5 | 2 / 0,4 | 1 / 0,4 | 2 / 0,4 |
  | + Feral Claws e Crystal Heart (Artifacts, no Curios) | 2 / 0,5 | 2 / 0,4 | 1 / 0,4 | 2 / 0,4 |

  - Contam: encantamentos, afixos do Apotheosis que mudam atributos (o NeoForge passa os afixos pelo evento de atributos do item), armadura e vida de acessórios (Crystal Heart: vida 30). Velocidade de ataque das Feral Claws (4,0 → 5,2) conta, mas com 1 ou 2 golpes por luta quase não muda o resultado.
  - **Não contam (limite conhecido):** bônus que o mod aplica na hora do golpe, por evento de dano, e não por atributo: Power Glove (+dano), afixos de dano de fogo, raio e veneno do Apotheosis (infernal, thunderstruck, caustic), crítico. Para contá-los seria preciso simular o golpe pelo evento de dano do NeoForge; fica para a análise do grupo de atributos (`ANALISES_PENDENTES.md`).
- **Escolher uma região para explorar (pergunta do usuário):** hoje não. As tarefas giram em volta da base, num raio. Uma tarefa com coordenadas seria funcionalidade nova (anotada no `ANALISES_PENDENTES.md`).
- **Análises longas em outros chats:** `ANALISES_PENDENTES.md` (atributos e vida: Apotheosis, Apothic Attributes, AttributeFix, MaxHealthFix, Baubley Heart Canisters; Spice of Life: Carrot Edition).
- **Respostas do usuário no `ANALISES_PENDENTES.md`, aplicadas em 2026-12-07:**
  - **Spice of Life: Carrot Edition** ("a comida do JNPC não conta"): conferido no jar (`solcarrot-26.1-1.19.0`): o mod só registra pelo evento `LivingEntityUseItemEvent.Finish`, que o jogo dispara em `LivingEntity.completeUsingItem` (comer segurando o botão). O JNPC come por `ItemStack.finishUsingItem` direto (ao vivo) ou pela conta (longe), sem esse evento: o diário de comidas não registra nada. Sem mudança de código (comentário no `JnpcHunger`). Não testado no jogo (o jar não está em `run/mods`).
  - **Vida acima de 20** ("proporcionalmente de 6 e 20"): `hunger.danger_eat_health` (12 = 6 corações) vale para a vida 20 e cresce na mesma proporção (`JnpcHunger.dangerEatHealth`: vida 40 → 24). Os outros limites de vida (`follow.retreat_health`, `potions.heal_below`) já eram porcentagens da vida máxima. O "18" da regeneração é da fome, não da vida.
  - **Monstros e níveis de mundo do Apotheosis** ("devem ser levados em conta para cálculos de expedições e viagens longe"; recomendações aceitas com "Sim, seguir"). Feito (2026-12-07), `jnpc/ApothMobs.java` + `FarCombat`:
    - Lê os arquivos de dados do próprio Apotheosis como JSON comum (sem usar classes dele): `apotheosis/apothic_elites`, `apotheosis/apothic_invaders`, `apotheosis/rarities` e o data map `apotheosis:data_maps/dimension_type/invader_spawn_rules.json` (com as condições do NeoForge). A espera entre invasores vem do config dele (`Boss Spawn Cooldown`, 3600 ticks) ou do data map. Sem o Apotheosis, nada muda.
    - Nível de mundo: o do dono (attachment `apotheosis:world_tier`, lido pelo nome; o JNPC carrega os dados do dono). Haven = sem invasores.
    - Cada luta longe: primeiro a chance de invasor do nível na dimensão (só depois da espera desde o último), escolhido pelo peso do nível e com a raridade sorteada pelos pesos do nível (presa entre a menor e a maior que o invasor tem); senão a chance de elite do monstro sorteado (média ponderada dos elites possíveis). Os bônus de atributo (média do mínimo e do máximo) entram na cópia do monstro antes de medir a luta. O invasor derrotado sorteia também as loot tables `bonus_loot` dele (`boss_drops`) para a bolsa, na mesma fila dos drops (com ida ao baú se a bolsa encher). A condição de nível de mundo das loot tables do Apotheosis usa quem derrotou (o JNPC, com o nível do dono).
    - Config `risk.apotheosis_mobs` (true) e `risk.apotheosis_chance_multiplier` (1). `debug combat` mostra a chance de invasor e cada versão (golpes e dano de uma luta).
    - Testado (Apotheosis 9.0.3, multiplicador 10 só no teste): nível Summit → invasor vindicator raro matou o JNPC (morte com lápide do Epitaphs); nível Frontier com netherite → 4 invasores derrotados (husk incomum, lobo raro), 4 gemas e um Sigil of Malice na bolsa.
    - **Simplificações (confirmar):** o equipamento com afixos de elites e invasores não entra na força deles (montá-lo exige código interno do Apotheosis); das condições de nascimento, só a dimensão é conferida (bioma, superfície e tipo de nascimento não); efeitos de poção, montaria e encantamentos dos monstros não entram; o tiro dos invasores arqueiros usa a mesma conta dos monstros comuns (golpe pelo dano de ataque).
  - **Teste só com o ISH (pergunta do usuário, 2026-12-07):** nenhuma classe de outro mod é usada (Curios, ToolBelt, lápides e Apotheosis entram por nome, tag opcional ou `ModList`). Testado num mundo novo (`ish_only`, apagado depois) com `run/mods` e `run/bob/mods` vazios: servidor sem erros, livro entregue, patrulha com corte de árvore, ida para longe, 3 lutas longe sem elites nem invasores, bolsa entregue no login.
  - **Encantamentos do Apothic Enchanting** ("preciso de uma lista"): feita em `ANALISE_APOTHIC_ENCHANTING.md` (2026-12-07), sem mudança de código. Os níveis maiores dos encantamentos do jogo já valem ao vivo e longe; os efeitos novos agem por eventos do NeoForge e só valem ao vivo. Decisões pendentes no fim do arquivo (efeitos longe, Motosserra, Conhecimento das Eras, Remendo Vital, Remendo).
  - **Decisões do usuário sobre o Apothic Enchanting (2026-12-07), feitas:** (1) aplicar os efeitos longe em todos os casos: `jnpc/FarEvents.java` dispara na conta longe os eventos de velocidade de quebra, drops do bloco e drops do mob, com a ferramenta ou a arma na mão só durante o evento; aviso no README. **Revisão a cada atualização do Apothic Enchanting** (efeitos nos mesmos eventos?). (2) Motosserra: testada na patrulha da selva; o usuário viu que ela não age no JNPC, nada muda (a ideia de cortar agachado foi descartada). (3) A espada com Conhecimento das Eras é evitada fora do seguir (tag `jnpc_avoided_weapon_enchantments`). (4) Remendo Vital: deixar, rever no futuro. (5) Remendo: fica como está (o XP da bolsa entra no login).
    - **Decisões do Claude (confirmar):** nos drops de monstros longe, a arma na mão é sempre a melhor arma de perto, mesmo quando a luta foi com arco ou besta; sem outra arma além da evitada, o JNPC luta de mão vazia (a espada sai da mão); com o Crescendo, a carga da besta se divide entre os tiros, e cada tiro longe gasta uma flecha (no jogo, as extras não se gastam); um mod que proíba a quebra no evento de velocidade faz o bloco contar como inquebrável longe.
    - Consequência: com o Apotheosis, monstros comuns derrotados longe agora também soltam gemas (como ao vivo).
    - Testado (servidor + Watcher + Bob): mineração longe sem encantamentos igual à de antes; Dádiva da Terra alta, 193 pedras → 699 itens; lutas longe com besta e Saqueador (2 zumbis → 8 carnes podres) e espada evitada sem desgaste; árvore 2x2 da selva cortada pela escada caracol (103 troncos).
    - **Achado do teste das árvores:** a mensagem "stopped cutting after 0 log(s): árvore cortada" aparece também quando a árvore não pode ser alcançada (sem blocos para a ponte ou a torre). O motivo escrito engana; corrigir o texto no fechamento da Fase 5.
  - **Outras respostas do usuário (2026-12-07):** fila de JNPCs: "Sim para todos" (as regras da fila ficam como estão); padrões da expedição (item 9): em análise com o usuário; vinhas e testes de árvores (item 10) e testes do fechamento na fase de testes visuais (item 11): de acordo.
- **Testes de prioridade alta (2026-12-07):**
  - Ímãs (Simple Magnets, básico e avançado, ligados) e Clumps: o ímã não traz itens ao JNPC (ele não pega nada do chão), mas dava a ele o XP das orbes. Corrigido: `JnpcXpOrbs.onPickupXp` cancela o `PlayerXpEvent.PickupXp` do JNPC. O Item Collectors só junta itens do chão em blocos, sem passar pelo JNPC (não testado à parte).
  - Mochila vestida no Curios: o `ContainerFood` agora lê também os itens do Curios (capability de entidade `curios:item_handler`, espaços a partir de 1000). Testado ao vivo: come do espaço 1002. A conta longe usa o mesmo `ContainerFood`.
  - Ferramentas: picareta Ferricore (Just Dire Things) e picareta de ferro do Silent Gear usadas e gastas. Picaretas do Silent Gear de material fraco (slime, lã) são recusadas porque o próprio mod as faz mais lentas que a mão ou sem drop na pedra.
  - **ToolBelt (decisão do usuário em 2026-12-07: "Sim, o JNPC pode usar o cinto do ToolBelt"):** feito (`ai/ToolContainers.java`). Quando uma ferramenta do cinto é mais rápida que as soltas, ela sai do cinto para um espaço vazio do inventário, é usada e volta ao mesmo lugar do cinto quando a quebra acaba (ao vivo: a cada tick sem quebra; longe: no fim do minerar). Cintos = tag `jnpc_tool_containers` (padrão `toolbelt:belt`, opcional). Testado: cinto no inventário e vestido no Curios, picareta de diamante gasta 1 de durabilidade e volta ao cinto, sem cópia.
    - **Achado:** pela capability de item do NeoForge, o ToolBelt 2.9.5 diz que tirou/pôs mas não grava no item (a picareta ficava no cinto e na mão ao mesmo tempo). Por isso o conteúdo é lido e gravado direto no componente `minecraft:container` do cinto.
    - **Limites:** o espaço de cinto próprio do ToolBelt (usado sem o Curios; attachment `toolbelt:belt`) não é lido; só ferramentas de quebrar blocos (armas do cinto não entram no combate); sem espaço vazio no inventário, o cinto não é usado. Não testado: uma tarefa de minerar inteira com o cinto e o minerar longe.

### Log de ações no radar (pedido do usuário em 2026-12-07)

**Pedido:** "No radar, mostre um log da atual ação do JNPC naquele momento, se coletou um item, está lutando com um monstro, andando etc."

**Como ficou:** `jnpc/ActivityLog` guarda as últimas 12 ações de cada JNPC (só na memória); o `radar.json` traz o campo `log` (texto e idade em segundos) e a página mostra até 8 linhas no cartão. Testado com patrulha ativa à noite: troca de ação, "coletou 7 Jungle Log", "comeu Bread (x2)", "lutando contra Zombie", "atacou Zombie (x2)", "matou Zombie", "saiu do mundo... (simulação longe)" e "longe por 1 min: comeu 0, 0 luta(s), 0 item(ns) na bolsa".

Decisões tomadas pelo Claude (**confirmar com o usuário**):
1. Uma ação nova só entra no log depois de durar 1 s (ao escolher a tarefa o JNPC passa por duas ou três ações no mesmo segundo).
2. Repetições com a mesma chave a menos de 10 s se juntam ("atacou Zombie (x3)", "coletou 12 Pedregulho").
3. Jogadores aparecem como "um jogador" (o radar pode estar com nomes escondidos).
4. Os nomes de itens e mobs saem no idioma do servidor (inglês no teste).
5. O log some ao reiniciar o servidor e quando o jogador entra.

### Tarefa "expedição" (2026-12-07)

**Pedido e decisões do usuário:** nova linha do livro `expedição <bioma|estrutura|desconhecida>`. Cada lugar tem a sua dificuldade; biomas e estruturas (inclusive de mods) são desbloqueados quando o jogador real pisa neles. Lugar não desbloqueado: erro no chat e o livro é corrigido para `expedição desconhecida`. Viagem: "vira dados e viaja pela conta". Destino: "o lugar exato que o jogador pisou" (o mais perto da base). Recompensa: "valor esperado do lugar"; dificuldade = perigo calculado + multiplicador do lugar. **Terras desconhecidas** = explorar qualquer área, mesmo bloqueada, com mais risco e mais recompensa, e recompensas equivalentes às do local real; **só lugares já gerados** (nenhum chunk é criado para a expedição).

**Como ficou:**
- Desbloqueio (`ExpeditionPlaces.onPlayerTick`): bioma dos pés e estruturas cuja caixa contém o jogador. A foto (`ExpeditionPlace`) guarda perigo, blocos da tag `jnpc_expedition_blocks`, animais e baús fechados por loot table. Vai para a lista do jogador (attachment `expedition_places`) e para o **catálogo do mundo** (`ExpeditionCatalog`, `world/data/i_still_here/expedition_catalog.dat`).
- Expedição: viagem de ida pela conta (não encontrável no caminho), trabalho longe até `expedition.work_minutes` (`FarClock`: `EXPEDITION_DONE`), volta para casa (encontrável), depósito no Baú de Expedição e próxima linha. Andamento no attachment `expedition_state`.
- Rendimento longe (`FarWork.applyExpedition`): blocos e caça pela foto, com a recompensa do lugar dividindo o tempo; baús sorteados uma vez por expedição (recompensa arredondada = número de sorteios), com `expedition.loot_cooldown_hours`.
- Terras desconhecidas: sorteio no catálogo, de preferência regiões que o dono ainda não desbloqueou; dificuldade x`expedition.unknown_difficulty_multiplier` (1,5) e recompensa x`expedition.unknown_reward_multiplier` (2). O lugar não fica desbloqueado para o dono. Catálogo vazio: ponto sorteado a `expedition.unknown_distance` blocos, só lutas.
- Baús do Lootr lidos (`getDataLootTable`, por reflexão) e busca 24 blocos abaixo da caixa da estrutura (sala da pirâmide).
- Tags de exclusão: `jnpc_expedition_ignored` (bioma: `the_void`, `ae2:spatial_storage`; estrutura: vazia).
- Radar: viagens mostram o destino; `radar.html?src=...` abre ao vivo por servidor web local.

**Testado (2026-12-07):** desbloqueio de selva, ninho elétrico do Ice and Fire, deserto, pirâmide (4 baús + 7 areias suspeitas) e floresta escura. `expedição desconhecida` sorteou o deserto (719 blocos): ida em 11 s, 2 min de trabalho (nada a recolher no deserto em volta; dificuldade x1,5, recompensa x3,4), volta encontrada pelo Watcher e patrulha na sequência. `expedição desert_pyramid`: 5 minérios, os 4 baús e as 7 areias sorteados 2 vezes (recompensa x1,6) = 162 itens, 1 luta (creeper); bolsa cheia e sem Baú de Expedição → segue patrulhando com a bolsa (regra da Fase 3).

**Não testado:** a correção do livro ao editar (precisa do cliente escrevendo no livro); o login do dono no meio da expedição; expedição em outra dimensão.

**Lugares possíveis com os mods de teste (2026-12-07):** 63 biomas do jogo (fora `the_void`), 34 estruturas do jogo, 13 do Ice and Fire (ninhos e cavernas dos três dragões, ciclope, górgona, hidra, cemitério, mausoléu, vila de pixies, ilha da sereia), 4 torres do Apotheosis e o meteorito do AE2. Mods de biomas entram sozinhos.

Decisões tomadas pelo Claude (**confirmar com o usuário**):
1. Valores padrão: `work_minutes` 60, `scan_radius` 24, `places_per_region` 3, `min_place_distance` 256, `max_places` 300 por jogador, `catalog_max_places` 2000, `danger_reward_bonus` 4, `loot_cooldown_hours` 24, dificuldades por lugar (Deep Dark e cidade ancestral 3; fortaleza do End 2; mansão, bastião e cidade do End 2,5; fortaleza do Nether 2; Nether e End 1,5).
2. Recompensa = dificuldade x (1 + `danger_reward_bonus` x perigo à noite).
3. Baús: sorteados uma vez por expedição, não por tempo; a hora dos baús das terras desconhecidas é do mundo todo (sem o Lootr, os baús de verdade são os mesmos para todos).
4. Areia suspeita entra como "baú" (a tabela de arqueologia é sorteada como a de um baú; dá o mesmo resultado).
5. Longe e sem Baú de Expedição, o loot que não cabe na bolsa não é recolhido (mesma regra dos blocos).
6. O desbloqueio exige estar dentro da caixa da estrutura (a sala de baixo da pirâmide fica fora dela, mas a entrada desbloqueia).
7. Terras desconhecidas usam o perigo da foto do lugar (não o perigo sorteado), vezes a dificuldade extra.

### Etapa 8 concluída (compatibilidade com o ATM11, 2026-12-07)

**Permissão do usuário:** copiar só os jars de teste da instalação do ATM11 (0.11.1-beta) para `run/mods`, `run/bob/mods` e `run/watcher/mods` (pastas ignoradas pelo git): Epitaphs; FTB Chunks, Library e Teams; Architectury; Sophisticated Backpacks, Storage e Core; Functional Storage e Titanium; Refined Storage; AE2 e GuideMe; Apotheosis, Apothic Attributes/Spawners/Enchanting e Placebo; Lootr; Curios (20 jars). Servidor e clientes abriram sem erro.
- **Lápide:** `epitaphs` entrou na lista padrão de `risk.grave_mods`. Testado: morte do JNPC (dano 1000) seguiu a regra da lápide (bolsa inteira, 3 itens desgastados, XP 50 → 25); nenhuma lápide (`epitaphs:grave`) nem item no chão.
- **FTB Chunks:** Watcher fez claim de um chunk com uma árvore. O "coletar" pulou os troncos ("a quebra foi recusada"), a patrulha tentou a árvore uma vez e desistiu (sem repetir). Baú de Expedição dentro do claim: não abriu, os 10 baús temporários foram recusados e a bolsa ficou com o JNPC (regra do "sem solução").
- **Armazenamentos:** bolsa de 1728 itens. Baú e barril do Sophisticated Storage, gaveta `oak_1` do Functional Storage e barril vanilla: 1728 depositados. Interface do Refined Storage (controlador criativo + bloco de 64k) e do AE2 (célula de energia criativa): 576 por vez (9 pilhas), o resto num baú temporário. ME Chest do AE2: o teste não conseguiu pôr a célula de armazenamento por comando (0 depositados, comportamento certo para um ME Chest vazio).
- **Mochilas, opção B (decisão do usuário nesta etapa):** `ai/ContainerFood.java`. Sem comida solta, o JNPC come de dentro de itens com inventário (capability de item), ao vivo (`JnpcHunger`) e na conta longe (`FarClock`, chave a partir de `CONTAINER_KEY_BASE`). Comando novo `/ish debug packitem`. Testado com uma caixa de shulker (10 bifes): comeu 1 ao vivo (fome 6 → 14), a conta longe previu 851 min e, em 300 min longe, comeu 3; sobraram 6 na caixa (sem duplicar nem perder). **Pendente:** a mochila do Sophisticated Backpacks recusou a inserção pelo comando (0 itens), provavelmente porque ainda não tinha sido aberta (o conteúdo dela é criado na primeira abertura); falta o teste com o jogador abrindo a mochila e pondo comida.
- Não testados ainda: sorte do Apotheosis nos drops longe (já conferido no código, decisão 6) e Lootr.

### Etapa 7 concluída (configuração completa)

Decisões do usuário (2026-12-07): só as **regras de jogo** vão para a config (física, mira, desempenho e tempos de segurança ficam como constantes comentadas no código); duas **áreas novas**, `combat` e `hunt`.

41 chaves novas, com os mesmos valores de antes como padrão (nada muda no comportamento sem o host mexer). Tempos em segundos (ou minutos) no arquivo, convertidos para ticks por `IStillHereConfig.ticks`:

| Área | Chaves (padrão) |
|---|---|
| `combat` (nova) | `self_defense_range` 16, `give_up_seconds` 10, `creeper_safe_distance` 7, `ranged_min_distance` 5, `ranged_max_distance` 20, `shield_raise_distance` 5, `invader_vertical_range` 8 |
| `hunt` (nova) | `max_escapes` 3, `escape_retry_seconds` 60, `rejected_seconds` 30, `empty_scans_to_finish` 3, `vertical_range` 8, `far_min_interval_seconds` 30 |
| `follow` | `keep_distance` 3, `sprint_distance` 8 |
| `potions` | `throw_max_distance` 6, `low_air_fraction` 0.5 |
| `patrol` | `min_radius` 2, `pause_min_seconds` 2, `pause_max_seconds` 6, `harvest_scan_seconds` 30, `harvest_retry_minutes` 5 |
| `raids` | `flee_step` 16, `cornered_distance` 6, `cornered_after_seconds` 2, `cornered_seconds` 10 |
| `gather` | `min_radius` 2, `max_pillars` 8, `max_spiral_attempts` 3, `spiral_min_height` 8, `spiral_branch_radius` 4, `leaf_max_height` 6, `leaf_spread` 3, `leaves_max_seconds` 60, `max_pending_replants` 4, `deposit_timeout_seconds` 60, `max_notices` 10 |
| `risk` | `danger_radius` 32, `unknown_day_factor` 0.4, `unknown_easy_factor` 0.6, `unknown_hard_factor` 1.3 |

Ficaram no código, de propósito: o raio do respingo das poções (é o do próprio jogo), física e mira (arco, poção, pulo), tempos-limite de segurança (caminho, alvo, torre), limites de busca por tick e de desempenho (a opção "regras + desempenho" não foi escolhida).

Testado com servidor + Watcher + Bob: o arquivo de config ganhou as áreas `combat` e `hunt` e as chaves novas nas outras áreas, sem perder os valores já gravados (`balance.max_jnpcs` continuou 5); `/istillhere combat` lista as chaves; `/istillhere hunt max_escapes 5` gravou e voltou a 3; o livro recusou "patrulhar 1" pelo `patrol.min_radius`; o JNPC do Bob patrulhou com as pausas novas sem erro no log.

### Etapa 6 concluída (Phantoms, sono, `/list` e menu de servidores)

Decisões do usuário (2026-12-07): o tempo do JNPC acordado **não conta** na "insônia" do jogador; o JNPC também **some do menu de servidores** (número online e nomes); por enquanto nenhum Phantom nasce por causa do JNPC, e o livro avisa que não é possível caçar Phantoms.

- **Phantoms:** `JnpcPresence.onSpawnPhantoms` responde `DENY` ao evento `PlayerSpawnPhantomsEvent` do NeoForge para o JNPC. `JnpcPlayer.awardStat` pula a estatística `TIME_SINCE_REST`: o jogador volta com a mesma insônia de quando saiu.
- **Sono:** mixin `SleepStatusMixin` (o NeoForge não tem evento para tirar alguém da conta): na conta da porcentagem de jogadores dormindo, o JNPC é tratado como espectador.
- **`/list` e menu de servidores:** mixins `ListPlayersCommandMixin` e `MinecraftServerMixin` trocam a lista lida por uma cópia sem os JNPCs (`JnpcPresence.withoutJnpcs`). A pausa do servidor vazio continua contando o JNPC, de propósito.
- **Livro:** tag nova `i_still_here:jnpc_hunt_unavailable` (padrão: Phantom) e apelidos `phantom`, `phantoms`, `fantasma`, `fantasmas`; a linha é recusada com "não é possível caçar Phantom no momento".
- Comando de teste novo `/istillhere debug sleep <jogador> <x y z>` (o jogador real deita na cama pelo caminho do clique).

Testado com servidor + Watcher + Bob (JNPC do Bob no mundo):
- `/list` e `/list uuids`: "1 of a max of 20 players online: Watcher". Menu de servidores (consulta de status pela rede, como o jogo faz): `online 1`, só o Watcher na amostra.
- Insônia: o placar de `time_since_rest` do Bob subiu até ele sair (328) e ficou em 328 enquanto o JNPC trabalhou.
- Sono: com o JNPC do Bob no mundo e 100% exigido, o Watcher deitou à meia-noite e a noite passou (relógio de 762000 para 768081).
- Livro com "caçar phantom" e "caçar fantasmas": as duas linhas recusadas com o aviso; o "patrulhar" seguinte valeu.
- **Não testado em jogo:** o `DENY` dos Phantoms (precisaria de um jogador com 3 dias sem dormir; o evento é direto). Fica para os testes de mobs.

### Etapa 5 concluída (24 h de inatividade e limite de JNPCs com fila)

- **24 h:** `WorkPace.ticksUntilInactivity` usa o mesmo relógio de sessão da etapa 4 (servidor ligado, desde o logout). Ao vivo, `JnpcManager.processInactivityLeaves` (1 vez por segundo) faz o JNPC dizer uma fala do motivo novo `inactivity` (datapack `jnpc_messages`) e sair do servidor; a bolsa fica para o jogador, como numa saída por fome. Longe, o `FarClock` tem o fim novo `INACTIVITY`: o JNPC volta na hora prevista (ou quando alguém chega perto) e sai na mesma checagem, mesmo que o relógio ao vivo discorde (lista `INACTIVITY_DUE`).
- **Limite e fila:** no logout, com `balance.max_jnpcs` JNPCs já existindo, o jogador entra na fila (`JnpcSavedData`, campo `queue`, salvo no mundo). Na fila nada acontece com o personagem. A cada segundo, `processQueue` transforma o primeiro da fila em JNPC enquanto houver vaga. Entrar no servidor tira o jogador da fila, com uma mensagem no chat. O tempo na fila não conta para as 24 h (a sessão só começa quando ele vira JNPC).
- **Config `balance`:** `inactivity_hours` 24 (0 = nunca), `max_jnpcs` 5 (0 = nenhum JNPC). `/istillhere list` mostra "JNPCs ativos: n de max", a fila e "vai embora em X h".

Testado com servidor + Watcher + Bob:
- `max_jnpcs 1` com o JNPC da Alice no mundo: Bob deslogou e entrou na fila (posição 1). A fila sobreviveu a um reinício do servidor.
- Ao vivo, `inactivity_hours 1` e `debug worktime Alice 0.995`: ~18 s depois a Alice disse a fala e saiu; na mesma hora Bob saiu da fila e virou JNPC.
- Longe: `debug farclock Bob 70` → "session ended: INACTIVITY", o JNPC voltou, disse a fala e saiu.
- `max_jnpcs 0`, Bob entrou, saiu (fila) e entrou de novo: saiu da fila. Config devolvida a 5 e 24.
- **Observação do teste:** o `debug farclock` adianta só o relógio longe, não o começo da sessão; por isso o primeiro teste longe (antes da lista `INACTIVITY_DUE`) voltou a patrulhar. No uso real o tempo longe passa de verdade e as duas contas batem; a lista deixa a saída garantida nos dois casos.

**Decisão do usuário (2026-12-07):** quem sai da fila vira JNPC **perto da cama** (até 1 bloco), não onde deslogou. Feito: o JNPC nasce pelo `.dat` e logo vai à base pelo renascimento do jogo (`JnpcDeath.sendHome`): com cama, o jogo escolhe um lugar livre encostado nela; com âncora, perto dela; sem nenhuma, o spawn do mundo; a dimensão também muda se a cama estiver em outra. Testado: Bob deslogou em 20 120 40 com a cama em 28 120 26–27; ao abrir a vaga, o JNPC apareceu em 27 120 27, ao lado da cabeceira.

Decisões tomadas pelo Claude na etapa 5 (**a confirmar com o usuário**):
- O jogador que entra estando na fila recebe a mensagem "seu personagem ficou esperando na fila e não fez nenhuma tarefa".
- Baixar `max_jnpcs` não tira JNPCs que já existem: só os próximos logouts entram na fila.
- Mudar `inactivity_hours` vale para os JNPCs ao vivo no próximo segundo; para um JNPC longe, o fim previsto foi calculado com o valor antigo e só é refeito quando ele volta.

### Etapa 4 concluída (eficiência de 70% e rendimento decrescente)

- Classe nova **`jnpc/WorkPace.java`** com a conta: tempo por bloco = tempo de um jogador / `balance.efficiency` × cansaço; cansaço = mínimo(1 + `balance.fatigue_per_step` × degraus, 1 / `balance.min_performance`); degraus = horas de sessão / `balance.fatigue_step_hours`, arredondado para baixo.
- **Relógio da sessão:** attachment `work_session_start` (no `.dat`), marcado quando o JNPC nasce depois do logout, mantido nas idas para longe e nos reinícios, apagado no login do jogador (depois do cálculo longe). Usa o relógio de jogo da Overworld, que só anda com o servidor ligado.
- **Ao vivo:** o `BlockBreaker` divide o progresso da rachadura pelo multiplicador, fixado no começo de cada bloco. O intervalo entre animais caçados (`JnpcBrain.startHuntInterval`) cresce com o cansaço.
- **Longe:** o `FarWork` cobra cada bloco com o ritmo daquele instante (sessão até a saída + trabalho já gasto) e alonga o intervalo da caça pelo cansaço.
- **Config `balance`:** `efficiency` 0.7, `fatigue_step_hours` 3, `fatigue_per_step` 0.15, `min_performance` 0.4.
- `/istillhere list` mostra "ritmo N% (sessão X h)"; comando de teste `/istillhere debug worktime <jogador> <horas>`.

Testado com servidor + Bob + Watcher:
- Obsidiana com picareta de diamante sem encantamento (um jogador leva 9,4 s), descontando ~1,5 s de atraso do console: sessão 0 h → ~13,6 s (esperado 13,4); 7 h → ~17,3 s (esperado 17,4); 3 degraus → ~19,7 s (esperado 19,6). O "100 h" ficou em ~10 h porque o mundo de teste é novo (o começo da sessão não fica antes do relógio do mundo).
- Piso: com `fatigue_per_step` 1 e 7 h, o ritmo ficou em 28% (= 40% × 70%).
- Longe, 2 min adiantados (andar 0 e freio 30 só para o teste, depois voltaram a 3 e 3): 9 pedras com 0 h e 7 com 7 h, exatamente a conta; parou por tempo.

Decisões tomadas pelo Claude na etapa 4 (**resposta do usuário em 2026-12-07: ok por enquanto; faltam testes de campo para decidir se algo muda**):
- O piso padrão é 40% (no máximo 2,5x o tempo por bloco ou animal).
- Os degraus são inteiros: o rendimento cai de uma vez a cada 3 h (não aos poucos).
- A eficiência de 70% vale só para quebrar blocos; o intervalo da caça só sente o cansaço (ele já é um tempo fixo da config, não a velocidade de um jogador). O andar não fica mais lento.
- Blocos que quebram na hora (plantações maduras, grama alta) continuam instantâneos ao vivo.
- O cansaço é da sessão: só zera quando o jogador entra. Ficar parado sem tarefa não descansa o JNPC.
- A colheita e as árvores da patrulha feitas na volta ao mundo (aceleradas) não passam pelo ritmo.

### Etapa 3 concluída (desgaste 15% maior e área `balance`)

- Nova área de config **`balance`** (Fase 5, anti-farm), com `extra_wear` (padrão 0.15; 0 = desgaste normal). As próximas chaves de equilíbrio (etapas 4 e 5) entram nela.
- **Ao vivo:** o mixin `ItemStackWearMixin` intercepta `ItemStack.processDurabilityChange`, por onde passa todo desgaste do jogo. O NeoForge 26.1.2 não tem evento de desgaste de item, por isso o mixin. Para o JNPC, `ExtraWear` soma 15% numa fração guardada por item e só aplica pontos inteiros (arredonda para baixo): a cada ~7 usos, 1 ponto a mais. Vale para ferramentas, armas, arco, armadura e itens de outros mods.
- **Longe:** `FarCombat` (arma, arco, armadura) e `FarWork` (arma da caça; ferramenta do minerar, sobre o total da conta) aplicam `total + piso(total × 0,15)`, sem passar do limite `gather.min_tool_durability`. Enquanto isso o mixin fica desligado, para não cobrar duas vezes.
- O Inquebrável age antes do extra ao vivo (o extra é sobre o desgaste que sobrou); longe, o extra entra antes e o Inquebrável decide ponto a ponto. O modo criativo não gasta nada.

Testado com servidor + Bob + Watcher:
- Com 100%, 4 pedras deram 8 de desgaste na picareta.
- Com 15%, 36 usos da picareta (estatística do jogo) deram 41 de desgaste (36 + 5,4 → 5).
- Longe, 59 pedras deram "59 point(s) + 8 extra" (8,85 → 8).

**Não testado em jogo:** o desgaste longe da arma, do arco e da armadura nas lutas (mesma função, `ExtraWear.hurtFar`/`hurtFarArmor`).

Decisões tomadas pelo Claude na etapa 3 (**confirmadas pelo usuário em 2026-12-06**):
- A fração guardada de cada item fica só na memória: num reinício do servidor ou quando o item volta para o jogador, a sobra (menos de 1 ponto) se perde, a favor do jogador.
- O extra vale para todo item que o JNPC desgasta, não só armas e ferramentas: armadura, arco, isqueiro, tesoura, enxada.

---

## Fase 4 em NeoForge: concluída (2026-12-06, branch `neoforge-fase4`)

### Fechamento (etapa 9)

- **Revisão dos comentários:** todos os arquivos da fase com cabeçalho, Javadoc em toda classe e método (17 métodos `@Override` sem Javadoc, alguns de fases anteriores, foram documentados) e nenhum `TODO(fase4)` sobrando.
- **`GUIA_DO_CODIGO.md`** atualizado: arquivos novos, fluxo "longe dos jogadores", viagem, morte, onde mudar (`far`, `risk`, tags novas), comandos de teste e roteiro da Fase 4, glossário.
- **Teste final** com servidor + clientes Alice e Bob: logout com o Bob perto → JNPC patrulhando; Bob longe → "só dados" com o perigo anotado; `debug farclock` 30 min; **reinício do servidor com o JNPC longe** → continuou "só dados"; a Alice entrando → tempo longe aplicado nela (fome 20 → 18), inventário intacto, ficha apagada; logout e login de novo com o Bob perto → JNPC criado, "logged in from another location", estado de volta (mesmos 20 pães).

### Pendências para a Fase 5 (ou depois)

- **Decisões do Claude a confirmar com o usuário** no começo da próxima conversa: as listas "confirmar com o usuário" das etapas 4, 5, 6a, 6b, 6c, 7c e 8 (abaixo). As que o usuário mudar viram ajustes; as aceitas vão para o `DESIGN.md`.
- **Drops das lutas longe enchendo a bolsa** não ligam o modo bolsa cheia (o que não cabe se perde): `TODO(fase5)` em `FarCombat.apply`.
- Anti-farm da Fase 5 (desgaste 15% maior, -15% a cada 3 h): os freios da Fase 4 (`far.work_time_multiplier`, `far.hunt_interval_multiplier`) são só da simulação longe.
- **Não testados** (listados em cada etapa): mod de claim e de lápide de verdade, Nether na busca do chão seguro, besta e Infinidade, baú cheio, trancado ou em outra dimensão longe, árvore 2x2 longe.
- Atualizações futuras pedidas nesta fase (Warden, tarefa "expedição"): ver a subseção abaixo; vão para "Atualizações futuras" do `DESIGN.md`.

Fase de design novo (não existe na versão Fabric). Perguntas respondidas pelo usuário em 2026-12-06; **levar ao `DESIGN.md` no fechamento da fase** (perguntando antes de commitar).

### Decisões do usuário (2026-12-06)

1. **Fronteira perto/longe:** sem jogador real na distância de simulação do servidor, o JNPC sai do mundo sem efeito visível (como na viagem para casa) e vira dados na ficha; quando um jogador chega perto, reaparece onde estaria, com o resultado calculado. Com isso ele deixa de manter chunks carregados.
2. **O que roda longe:** patrulha, colheita, caça, invasores e minerar/coletar, calculados pelo tempo que passou. O "seguir" nunca roda longe (o alvo é um jogador, sempre perto).
3. **Minerar/coletar longe (opção B):** ao reaparecer, o mod quebra **de verdade**, pelo caminho normal do jogador falso (claims valem), os blocos-alvo da área que ele teria alcançado, até a quantidade calculada. Nada sai do nada.
4. **Colheita longe:** igual: ao reaparecer, colhe e replanta de verdade o que estiver maduro, com teto. O crescimento das plantas fica com o próprio jogo.
5. **Mobs prováveis:** listas de spawn do bioma do próprio jogo (e as listas das estruturas quando o JNPC está dentro de uma), ajustadas por luz, hora e profundidade; funciona com mobs de outros mods. Uma tag de datapack (ex.: `i_still_here:jnpc_risk_ignored`, padrão: wither, ender dragon, warden, guardião ancião) tira da conta os mobs que o host achar exagerados.
6. **Falha da expedição = só a morte do JNPC** (sem "sorteio ruim" sem morte).
7. **Itens na morte (resolve a contradição do `DESIGN.md`):** perde só a parte da bolsa da punição (60% a 80%; 30% a 80% com keepInventory; 100% com mod de lápide, e a parte perdida vai para a lápide). O inventário original fica com o jogador, só com o desgaste do item 8.
**Revisão do usuário em 2026-12-06 (substitui os itens 7 e 8 abaixo; detalhar na etapa 5):** morte do JNPC = perde 60% a 80% da bolsa. Com keepInventory ligado ou mod de lápide, os itens não se perdem, mas o dano na durabilidade dos itens fica entre 75% e 90% e o ganho de XP fica 50% menor (se já estiver reduzido, reduz mais 50%). O jogador **não vê tela de morte**: entra normalmente, como num logout e login comuns, só com uma mensagem de que o JNPC morreu na exploração (no futuro, um registro no Diário de Expedição).
**Detalhes respondidos pelo usuário em 2026-12-06:** (1) "dano de 75% a 90%" = cada item perde de 75% a 90% da durabilidade que **ainda resta**, sem quebrar; (2) com keepInventory ou lápide, o desgaste vale para **todo o inventário** (todo item com durabilidade); (3) "XP 50% menor" = o **XP da bolsa da sessão** chega ao jogador pela metade, o XP que o jogador já tinha fica intacto; (4) **sem** keepInventory e sem lápide: perde 60% a 80% da bolsa **e** os itens equipados também levam o desgaste de durabilidade (Claude: mesmo desgaste de 75% a 90% do que resta; confirmar na etapa 5).
8. **Efeito no jogador:** perde 50% do XP e os itens equipados perdem 25% da durabilidade máxima, sem quebrar (configurável). No login ele é eliminado sem soltar nada de novo, com a tela "Morto durante a expedição por ...".
9. **Morte ao vivo:** o golpe letal deixa de ser anulado (fim da viagem para casa por golpe letal): vira morte de verdade, com as mesmas regras dos itens 7 e 8.
10. **Baú de Expedição longe ou em outra dimensão:** no modo longe, o depósito leva o tempo da caminhada e acontece no chunk do baú carregado só naquele instante; permissão checada pelo clique normal do jogador falso; sem portal conhecido, a bolsa fica para o login (baú de sobra).
11. **Viagem para casa:** gasta fome (custo de andar); risco só se a viagem passar de alguns minutos.
12. **Arma de longe:** ao vivo, arco ou besta com munição com o alvo a mais de 5 blocos, espada perto; a conta do modo longe (DPS) usa a melhor das duas.

Propostas do Claude **aceitas pelo usuário em 2026-12-06** (levar ao `DESIGN.md` no fechamento): duas áreas novas de config, **`far`** (simulação longe: fronteira perto/longe, teto de blocos, viagem) e **`risk`** (risco, morte e punição), ajustáveis por `/istillhere far ...` e `/istillhere risk ...`; **teto de 4 blocos aplicados por tick** ao reaparecer (configurável em `far`), com o resto entrando nos ticks seguintes.

### Plano proposto (um commit por etapa; esperar a confirmação do usuário antes da etapa 1)

Antes de cada etapa, conferir nos fontes da 26.1.2 as classes usadas (listas de spawn do bioma e das estruturas, luz, carregar chunk por um instante, morte do jogador falso).

1. **Fronteira perto/longe:** virar dados, reaparecer onde estaria, fim dos chunks carregados pelo JNPC.
2. **Relógio da simulação:** tempo passado, fome gasta e comida comida na ordem certa, fim por fome ou por bolsa cheia (o mesmo fim de hoje, calculado).
3. **Perigo da área:** mobs prováveis (bioma, estrutura, luz, hora, profundidade, menos a tag de exclusão); comando `debug risk <jogador>`.
4. **Combate esperado:** armadura (dureza, encantamentos) contra o DPS da melhor arma; dano recebido, encontros por hora, durabilidade gasta, drops na bolsa, sorteio em volta da média.
5. **Morte e punição:** itens 6 a 9 acima, com lápide e keepInventory; sem cobrança dupla.
6. **Resultados longe aplicados no mundo:** minerar/coletar e colheita de verdade ao reaparecer; caça e invasores por valor esperado com as regras dos animais protegidos.
7. **Baú longe e viagem:** itens 10 e 11. Mais a decisão do usuário de 2026-12-06: **JNPC encontrável no meio da viagem** (mesma dimensão): a posição dele nos dados avança a cada segundo numa linha reta da partida até a base, pela velocidade da viagem; um jogador real chegando perto desse ponto faz o JNPC reaparecer ali (no chão seguro mais próximo) e terminar o caminho a pé, visível. Entre dimensões continua aparecendo só na base.
8. **Arma de longe ao vivo:** item 12.
9. **Fechamento:** `DESIGN.md` (perguntar antes de commitar), `CLAUDE.md`, `GUIA_DO_CODIGO.md`, este arquivo, revisão dos comentários, testes com servidor e clientes.

### Atualizações futuras pedidas durante a Fase 4 (levar à seção "Atualizações futuras" do `DESIGN.md` no fechamento)

- **Comportamento específico com o Warden (pedido do usuário em 2026-12-06):** hoje o Warden está na tag `jnpc_risk_ignored` e não conta no perigo. Atualização futura: um comportamento próprio do JNPC perto do Warden (ex.: silêncio, fuga, evitar a Cidade Ancestral).
- **Tarefa "expedição" (pedido do usuário em 2026-12-06):** mandar o JNPC explorar lugares longe da base atrás de recursos mais raros, com risco maior. Hoje todas as tarefas acontecem em volta da base (patrulha até `patrol.max_radius`, minerar/coletar até `gather.max_radius`; mais longe que `patrol.home_walk_distance` ele viaja de volta). Ela aproveitaria a simulação longe e o risco da Fase 4. A definir: como o jogador escolhe o destino (direção, distância, coordenada, estrutura), o que conta como "raro", o tempo de ida e volta e a punição.

### Etapa 1 concluída (fronteira perto/longe)

**Achado nos fontes da 26.1.2:** todo jogador no mundo (o JNPC também) ganha do jogo, em `DistanceManager.addPlayer`, um ticket de carregamento com a distância de visão **do servidor** e um ticket de simulação (`PLAYER_SIMULATION`) com a distância de simulação do servidor, e conta para o spawn natural. O `JNPC_VIEW_DISTANCE = 2` da ficha só limita os chunks *enviados* a um cliente (comentário corrigido). Por isso o único jeito de o JNPC não carregar chunks é sair do mundo.

**O que foi feito:** `FarSimulation` (pacote `jnpc`, chamada pelo `JnpcManager.onServerTick` a cada 1 s). "Perto" = jogador real (não JNPC, não espectador), na mesma dimensão, a até `PlayerList.getSimulationDistance()` chunks em distância de tabuleiro (a mesma conta do `ChunkTracker`: o ticket se espalha para os 8 vizinhos). Sem ninguém perto por `far.vanish_delay` segundos (padrão 5), a ficha vira "longe" (`far_pos` + `far_since`, relógio do mundo do Overworld, que para com o servidor desligado) e o JNPC sai pelo caminho normal (torre desfeita, `.dat` gravado, montaria junto, tickets apagados). Com um jogador real perto, nasce lendo o `.dat`, no lugar onde saiu. Viagem para casa: a ficha guarda a base em `far_pos`; na chegada sem ninguém perto, vira "longe" na base sem nascer. Início do servidor: fichas que estavam no mundo viram "longe" direto, na posição do `.dat` (só nasce quem tem torre de crash para desfazer). Jogador entra com o JNPC longe: a ficha é apagada e ele aparece onde o JNPC saiu. `/istillhere list` mostra "longe, só dados, em x y z há N min". Área nova `far` na config e no comando. **Nesta etapa o tempo fica congelado longe** (`TODO(fase4)` na `FarSimulation.comeBack`).

Testado com servidor + clientes Bob e Alice: início do servidor com o JNPC da Alice salvo → "restored as data", sem nascer; Bob entra perto → o JNPC volta; Bob vai a 600 blocos → sai do mundo em ~4 s e `execute if loaded` no chunk dele deu "Test failed" (descarregado); Bob volta → JNPC no mesmo lugar, inventário (3 leituras iguais), XP e posição idênticos; Alice entra com o JNPC longe → aparece no lugar dele, mesmo inventário, ficha apagada; Alice sai com o Bob longe → JNPC criado e logo vira dados; golpe letal com o Bob saindo → viagem para casa e chegada como dados ("arrived home with no real player nearby"), Bob volta → JNPC na base; golpe letal com o Bob perto → nasce na base normalmente; reinício com o JNPC longe → continua longe.
**Não testado:** torre de crash no início do servidor (o caminho é o mesmo de antes); espectador perto (não conta).
Decisões tomadas pelo Claude nesta etapa (**confirmadas pelo usuário em 2026-12-06**): espectador não conta como "perto"; a contagem dos 5 s fica só na memória (um reinício a zera); o que só existe na memória do cérebro (lista de recusados do minerar, depósito em andamento) se perde na saída, como num reinício; o JNPC que **está no mundo** continua carregando chunks com a distância de visão do servidor (mudar exigiria mixin, e isso só acontece com um jogador real perto); o comando `debug far` previsto no plano não foi feito (os testes usam `/tp` do Bob e o `far.vanish_delay`).

### Etapa 2 concluída (relógio da simulação)

**O que foi feito:** `FarClock` (pacote `jnpc`) calcula de uma vez, "por eventos" (pula de um ponto de fome, uma cura ou um fim de relógio ao próximo; horas custam algumas centenas de passos), o que o tempo longe fez com a fome, com as mesmas regras de quando o JNPC está no mundo: custo da linha atual do livro (minerar/coletar = `work_cost`, patrulhar = `walk_cost`, caçar = `hunt_wait_cost`, seguir = linha pulada), cansaço → saturação → fome com o piso do "sem comida", come da comida mais fraca para a mais forte (ferido e abaixo de 18 come antes), vida volta como na `FoodData.tick` da 26.1.2 (lenta com fome ≥ 18, rápida com 20 e saturação; regra `naturalRegeneration` e Pacífico respeitados), relógios do "sem comida" e da bolsa cheia com o mesmo fim de hoje. Access transformer novo: `FoodData.exhaustionLevel` e `tickTimer`.
Onde é aplicado: (1) ao reaparecer, dentro do `JnpcManager.spawn`, antes do cérebro (que recebe os relógios calculados; sessão vencida → o JNPC sai pelo caminho normal no primeiro segundo); (2) no login do jogador (`FarSimulation.onPlayerLoggedIn`, prioridade ALTA, antes da entrega da bolsa); (3) na hora do fim previsto: ao sair do mundo o `FarClock` prevê o fim (ficha: `far_ends_at`, horizonte de 30 dias) e nessa hora o JNPC volta por um instante, mesmo sem ninguém perto, só para sair. A comida comida sai da pilha; o recipiente (tigela) fica no mesmo espaço ou vai para o inventário/chão.
**Anti-duplicação:** attachment `far_clock_applied` no `.dat` do jogador guarda qual sessão (o `far_since`) já foi aplicada, gravado junto com o inventário; a mesma sessão nunca é aplicada duas vezes.
**Mudança na etapa 1:** num desligamento normal, os JNPCs no mundo viram "só dados" ali mesmo (`saveLiveJnpcsAsFar`, com o fim previsto); no início do servidor uma ficha ainda "no mundo" quer dizer crash, e o JNPC nasce (desfaz torre de crash) e sai sozinho depois. Viagem para casa: o fim é previsto a partir da chegada (a viagem em si só gasta fome na etapa 7). Comando novo `/istillhere debug farclock <jogador> <minutos>` (adianta o relógio de um JNPC longe); `/istillhere list` mostra o fim previsto.

Testado com servidor + clientes Bob e Alice (patrulha 8, biscoito/pão/bife/ensopado, JNPC ferido com 14 de vida): 30 min longe → comeu os 2 biscoitos e 1 pão (o mais fraco primeiro) e voltou com vida 20 (conta de fome conferida: 12 pontos gastos = 7,5 da patrulha + 4,5 da cura); Alice entrou com o JNPC 120 min longe → comeu 2 pães, fome 17 (30 pontos conferidos), o ensopado ficou porque ainda não cabia inteiro; 2000 min longe e o Bob chegando → comeu ensopado e bifes, "sem comida" vencido, o JNPC voltou, falou a frase da fome e saiu; no login, tigela no espaço do ensopado e fome 6; desligamento com o JNPC no mundo → "saved as data for server shutdown" → reinício: longe com fim previsto em 181 min; `farclock 1000` sem ninguém perto → "reached the predicted end", voltou, falou e saiu. Correção achada no teste: num mundo novo o `farclock` deixava o fim previsto negativo (agora mínimo 1).
**Não testado:** fim por bolsa cheia longe (mesmo caminho do fim por fome, com o relógio da bolsa); crash entre a gravação do `.dat` e a da ficha (a proteção está no código).
Decisões tomadas pelo Claude nesta etapa (**confirmadas pelo usuário em 2026-12-06**): efeitos de comer não acontecem longe (veneno do baiacu, teleporte da fruta do coro); longe, a linha "seguir" é pulada e a "caçar" gasta como a espera da caça; JNPC sem tarefa (parado) não gasta fome nem se cura longe, como ao vivo; o fim previsto olha no máximo 30 dias à frente; a fala de fim longe vai para o chat de todos os jogadores online, como hoje.

### Etapa 3 concluída (perigo da área)

**O que foi feito:** `DangerScanner` (pacote `jnpc`) olha 32 lugares da área da tarefa quando o JNPC vira "só dados" (`goFar`, desligamento do servidor e começo da viagem para casa) e grava na ficha um `DangerProfile` (campo `danger`): para cada monstro, a chance por tentativa de criação de dia e de noite e o tamanho médio do grupo. Mesma conta do `NaturalSpawner` (lista da fortaleza ou do bioma + evento `PotentialSpawns` do NeoForge, `canSummon`, `isSpawnPositionOk`, colisão, regras do monstro) com a luz calculada pela fórmula de `Monster.isDarkEnoughToSpawn` para céu de meio-dia e de meia-noite. Comando novo `/istillhere debug risk <jogador>` (no mundo: calcula agora; longe: mostra o da ficha).

Testado com servidor + clientes Alice e Bob: planície (patrulha 8) dia 0% / noite ~25%, igual com a hora atual de dia ou de noite; área toda iluminada 0%; mineração com sala escura fechada dia 15,5% / noite 35%; Pacífico 0%; pântano com bogged e slime; fortaleza do Nether com blaze e esqueleto wither (dia = noite); perfil gravado no desligamento e lido depois do reinício; JNPC voltou com Bob perto e, com Bob longe, saiu com o perigo no log e na ficha.
**Não testado:** a viagem para casa (usa a mesma conta; com a base descarregada o perfil sai "desconhecido").

Decisões tomadas pelo Claude nesta etapa (**confirmadas pelo usuário em 2026-12-06**, com um ajuste):
- Patrulha e caça olham lugares perto da superfície (até 16 blocos acima/abaixo da base); minerar/coletar olha o cubo inteiro; sem tarefa (ou só seguir), um cubo de raio 32 em volta do JNPC. **Ajuste do usuário:** os valores sugeridos (8 e 16) foram dobrados para analisar o comportamento.
- Tag nova `i_still_here:jnpc_risk_own_rules` (slime, blaze, ghast, cubo de magma, piglin, piglin zumbi, hoglin): monstros conferidos com as próprias regras de criação, sem a fórmula de luz (para eles a hora atual entra na conta). Os outros usam as regras de spawner de desafio (ignoram luz) + a fórmula de luz.
- Monstros da tag `jnpc_risk_ignored` (wither, dragão, warden, guardião ancião) ocupam espaço no sorteio da lista, mas não contam como perigo.
- Só chunks carregados contam; sem nenhum lugar carregado o perigo fica "desconhecido". Tempestade não entra. **Decisão do usuário para a etapa 4:** perigo desconhecido = "exploração em terras desconhecidas": perigo maior e recompensas maiores, com valores sorteados pela dificuldade do mundo, a nivelar com o uso.
- Ao voltar ao mundo, o perfil é apagado da ficha (a próxima saída calcula outro).

### Etapa 4 concluída (combate esperado)

**O que foi feito:** `FarCombat` (pacote `jnpc`) faz as lutas "esperadas" enquanto o JNPC está longe. No começo do cálculo, um plano por monstro do perigo da área: golpes para derrotá-lo (dano da melhor arma pelos atributos do item, encantamentos de dano e armadura do monstro), dano tomado (dano de ataque do monstro, dificuldade, armadura, dureza e encantamentos de proteção do JNPC, um golpe por segundo de luta), cansaço (0,1 por golpe dado e levado), desgaste e XP. Tudo pelas regras do jogo, com uma cópia do monstro criada só para ler os atributos (mobs de outros mods funcionam). O `FarClock` ganhou o acontecimento "luta": a hora da próxima luta é sorteada (taxa média, diferente de dia e de noite pelo relógio do dia; com `advance_time` desligado a hora fica parada), o monstro é sorteado pela chance dele e o dano varia em volta da média. Sorteio com semente da sessão: a previsão do fim e o cálculo de verdade sorteiam as mesmas lutas. Vida no fim → fim `DEATH` (até a etapa 5 o JNPC volta com 1 de vida; `TODO(fase4)`). Ao aplicar: desgaste da arma (nunca abaixo de `gather.min_tool_durability`) e da armadura (pode quebrar, como ao vivo), drops pela loot table real de cada monstro derrotado e XP na bolsa. **Terras desconhecidas** (decisão do usuário): perigo desconhecido → monstros da tag nova `i_still_here:jnpc_unknown_lands_mobs` (zumbi, esqueleto, aranha, creeper), perigo à noite sorteado entre `risk.unknown_danger_min` e `max` (Fácil x0,6, Difícil x1,3, de dia 40%), drops e XP x`risk.unknown_reward_multiplier`. Área de config nova `risk`: `encounters_per_hour` (40), `damage_variation` (0,25), `unknown_danger_min` (0,30), `unknown_danger_max` (0,50), `unknown_reward_multiplier` (2). Comando novo `/istillhere debug combat <jogador> <minutos> [unknown]` (simula sem mudar nada). `CombatEquipment.bestMeleeSlot` passou a aceitar qualquer jogador (o jogador, no login).

Testado com servidor + clientes Alice e Bob (patrulha 8 na planície, mundo de teste com `advance_time` desligado, então "noite" é noite sem fim): ao meio-dia nenhuma luta; à meia-noite, sem arma nem armadura, morte em 49 min (zumbi); armadura de ferro e espada de ferro, 9 lutas em 60 min e morte em 124 min; espada de diamante Afiação V e peitoral Proteção IV, 101 lutas em 10 h sem morrer; Difícil, morte em 8 h; Fácil, 135 de dano em 10 h contra 165 no Normal. Sessão longe de verdade (30 min adiantados): 6 lutas, na bolsa 4 linhas, 2 carnes podres, 1 osso, 2 pólvoras e 30 de XP, peitoral com desgaste 12. Terras desconhecidas em 2 h: 45 lutas e 450 de XP (contra 20 lutas e 100 de XP na área conhecida).
**Não testado:** o caminho natural até o perigo desconhecido (a base do mundo de teste fica no spawn, sempre carregado; testado pelo `debug combat ... unknown`).
**Observação do teste:** a base da Alice no mundo de teste virou um `spawnpoint` em 23 120 23 (antes era o spawn do mundo), por causa de um teste.

Decisões tomadas pelo Claude nesta etapa (**confirmar com o usuário**; valores para nivelar com o uso):
- Uma luta = um monstro; o JNPC sempre vence se a vida não acabar. Lutas por hora = `encounters_per_hour` x soma das chances do perigo (planície à noite: ~11 por hora).
- Fora da conta por enquanto: golpe crítico, escudo, poções, explosão do creeper (usa o dano de ataque comum), flechas (arma de longe na etapa 8) e o tamanho do grupo.
- Noite = relógio do dia entre 13000 e 23000. JNPC sem tarefa (parado, "dormindo") não luta longe.
- Drops que não cabem na bolsa se perdem (como itens no chão longe); a bolsa cheia por drops ainda não liga o "modo bolsa cheia" (`TODO(fase4)`).
- A morte (fim `DEATH`) por enquanto só traz o JNPC de volta com 1 de vida; a morte de verdade é a etapa 5.

### Etapa 5 concluída (morte e punição)

**O que foi feito:** `JnpcDeath` (pacote `jnpc`). O golpe letal continua anulado (`CombatEvents`), mas agora vira a **morte do JNPC**: `JnpcBrain.onLethalHit(killer)` → `JnpcManager.requestDeath` → no fim do tick `processDeaths` aplica a punição, "renasce" o JNPC (vida, fome e saturação cheias, sem efeitos, fogo ou queda; o Mau Presságio também sai), marca a base como posição no `.dat` (`JnpcPlayer.markDead`, como a viagem) e tira o JNPC do servidor; a ficha é apagada. O JNPC não morre "pelo jogo" (não solta itens, não cria lápide, o jogador não vê tela de morte). Punição: sem keepInventory e sem lápide, perde de 60% a 80% da bolsa (cada pilha e o XP; arredondamento sorteado) e os itens equipados (armadura e mãos) perdem de 75% a 90% da durabilidade restante; com keepInventory ou mod de lápide (lista `risk.grave_mods`), nada se perde, todo item com durabilidade do inventário perde de 75% a 90% da durabilidade restante e o XP da bolsa cai pela metade. O desgaste nunca quebra (sobra 1). Aviso ao jogador pelo `OwnerNotices` ("Seu JNPC morreu na exploração (morto por ...)" com o que perdeu). Morte longe: o fim `DEATH` da etapa 4 passa pelo mesmo `requestDeath` quando o JNPC reaparece; se o jogador entra com o JNPC morto longe, a `FarSimulation` pune o jogador, "renasce" e o leva para a base. Config nova em `risk`: `death_bag_loss_min/max` (0,6/0,8), `death_wear_min/max` (0,75/0,9), `death_keep_xp_factor` (0,5), `grave_mods`.

Testado com servidor + clientes Alice e Bob: morte ao vivo sem keepInventory (`damage Alice 1000`): bolsa 1728 → 523 itens, XP 50 → 15, 4 itens equipados desgastados (peitoral de ferro com 200 restantes ficou com 32), picareta guardada intacta; no login a Alice apareceu na base (23 120 23) com 20 de vida e o aviso no chat. Com keepInventory: bolsa inteira, XP 50 → 25, 6 itens desgastados. Morte longe (JNPC desarmado, meia-noite sem fim, relógio adiantado 230 min): 32 lutas, morto por zumbi, drops entraram e depois a bolsa perdeu 71%, JNPC saiu; de novo com creeper, e no login a Alice apareceu na base com o aviso.
**Não testado:** o jogador entrando com o JNPC morto longe (a volta no fim previsto sempre acontece antes: só ocorre se o jogador entrar no mesmo segundo); mod de lápide de verdade.

Decisões tomadas pelo Claude nesta etapa (**confirmar com o usuário**):
- Sem keepInventory, os itens equipados levam o mesmo desgaste (75% a 90% do restante); "equipados" = armadura e as duas mãos (uma arma guardada no inventário não conta).
- A perda da bolsa vale também para o XP da bolsa (mesma fração).
- O JNPC que morre "renasce" com vida, fome e saturação cheias e sem efeitos (como um renascimento comum).
- Lista padrão de mods de lápide: `gravestone`, `tombstone`, `yigd` (IDs a conferir nos mods do ATM).
- O "morto por" usa o nome da entidade em inglês (idioma do servidor) ou o tipo do dano (ex.: `generic`, `fall`); traduzir fica para a Fase 7 (Diário de Expedição).
- Se o jogador entra no mesmo tick em que o JNPC morreu ao vivo, a morte não é aplicada (o JNPC já saiu).

### Etapa 6: decisões do usuário (2026-12-06; substituem os itens 3 e 4 das decisões e o plano da etapa 6)

- **Minerar/coletar longe = valor esperado, sempre** (substitui a opção B do item 3): longe nenhum bloco é quebrado no mundo. Ao sair do mundo, o mod anota os blocos-alvo da área (tag da tarefa, mesmas regras de segurança e de árvore natural, à mostra ou ligados a um bloco à mostra); longe, cada bloco "minerado" sai dessa lista e vira drops pela loot table real do bloco, com a ferramenta do inventário (Fortuna e Toque Suave valem), XP na bolsa e desgaste da ferramenta. Os blocos reais continuam no mundo.
- **Freio anti-farm:** longe, o tempo por bloco é 3x o normal (tempo de quebra com a ferramenta + caminhada), configurável em `far`.
- **Caça longe = valor esperado** (lista de animais caçáveis anotada ao sair, pelas regras do `HuntRules`; nenhum animal real morre), com o intervalo entre animais 3x o `patrol.hunt_interval` (configurável em `far`).
- **Invasores:** já são as lutas esperadas da etapa 4.
- **Árvores da patrulha (decisão D):** na volta ao mundo, o JNPC corta e replanta as árvores naturais da área de verdade, sem simular a caminhada nem a torre, em ritmo acelerado (teto de blocos por tick, `far`) para não pesar no chunk que acabou de carregar. Colheita das plantações: também de verdade na volta (o crescimento fica com o jogo).
- **Sobra (B):** o tempo longe conta só para a linha atual do livro; se a lista da área acaba antes, a sobra se perde e a próxima linha começa ao vivo.

**Etapa 6a concluída (minerar/coletar longe por valor esperado).** `WorkScanner` (pacote `jnpc`) anota na ficha (campo novo `work`, `WorkProfile`) os blocos-alvo da área quando o JNPC sai do mundo (as mesmas três saídas do perigo): cubo da tarefa em volta da base, só chunks carregados, seções sem o alvo puladas; regras do `GatherBehavior` (agora em `passesTargetRules`, compartilhada) e árvore natural; contam os blocos à mostra e os ligados a eles pelo mesmo tipo de bloco (o "veio começado"); teto de 4096. O `FarClock` passou a contar `taskTicks` (tempo fazendo a linha, sem "sem comida" e sem modo bolsa cheia) e o `FarWork` gasta esse tempo: cada bloco custa (tempo de quebra com a ferramenta, pela conta do jogo com a Eficiência + `far.walk_seconds_per_block`) x `far.work_time_multiplier`; o tipo de bloco é sorteado pelo tamanho da pilha; drops pela loot table real com a ferramenta (`BlockBreaker.toolFor`, mesma escolha do mundo), XP pelo mesmo cálculo do evento de drops do NeoForge, 1 de desgaste por bloco. Para quando acaba o tempo, a lista, a ferramenta ou a bolsa. Config nova em `far`: `work_time_multiplier` (3) e `walk_seconds_per_block` (3).

Testado com servidor + clientes Alice e Bob (48 minérios de carvão num bloco 4x3x4, "minerar carvão 8"): 45 anotados ao sair (3 já minerados ao vivo); 5 min adiantados e a Alice entrando → 29 blocos (conta conferida: picareta de ferro, 15 ticks de quebra + 60 de caminhada, x3 = 11,25 s por bloco), 29 carvões e 15 de XP na bolsa, picareta com desgaste 32 (3 ao vivo + 29 longe), blocos do mundo intactos; picareta de diamante com Fortuna III e Eficiência V, 60 min adiantados e o Bob chegando perto → o JNPC voltou com 20 blocos → 45 carvões (Fortuna) e 17 de XP, "no target left in the area"; ao voltar, bolsa cheia sem baú e linha pulada, como ao vivo.
**Não testado:** a parada por bolsa cheia longe (o que não cabe se perde) e por ferramenta no limite; bloco de mod removido na lista (é ignorado).

Decisões tomadas pelo Claude na etapa 6a (**confirmar com o usuário**):
- Longe, o JNPC é tratado como de pé no chão, sem efeitos (Pressa, Fadiga, água não contam no tempo de quebra).
- Os blocos de acesso do veio (pedra quebrada para chegar ao minério escondido) não rendem longe; só os blocos-alvo.
- O que não cabe na bolsa longe se perde (como os drops das lutas); a ida ao baú longe é a etapa 7.
- A anotação vale só para a linha anotada: se o livro mudou, nada rende.

**Etapa 6b concluída (caça longe por valor esperado).** O `WorkScanner` também anota, para a linha "caçar" e a patrulha ativa, os animais em volta da base que as regras deixam caçar (tag `jnpc_huntable` e alvo da linha, sem proteção, fora de cercado, no raio e até 8 blocos acima/abaixo da base; de cada espécie, `patrol.min_adults` adultos ficam de fora; teto de 64 animais examinados). Campo novo `animals` no `WorkProfile`. O `FarWork` caça um animal a cada `patrol.hunt_interval` x `far.hunt_interval_multiplier` (padrão 3) minutos de trabalho, começando quando acaba o intervalo que já corria ao sair: sorteio da loot table real do animal (com a Pilhagem da arma), XP dele e desgaste da arma pelos golpes necessários (a conta das lutas esperadas, `FarCombat.huntFoe`; nunca abaixo de `gather.min_tool_durability`). Nenhum animal real morre. O `FarCombat` ganhou `rollLoot` (usado pelas lutas e pela caça). `debug farclock` agora adianta também o fim do intervalo da caça. Config nova em `far`: `hunt_interval_multiplier` (3).

Testado com servidor + clientes Alice e Bob: "caçar vaca 16" com 6 vacas (3 num cercado antigo, recusadas): 1 caçada ao vivo, 1 anotada (população mínima 2), 20 min longe e a Alice entrando → 1 vaca, 4 itens e 2 de XP, espada com +2 de desgaste (2 golpes de espada de ferro numa vaca de 10 de vida), as vacas reais continuaram vivas; "patrulhar 16 ativo" com mais 6 vacas, 30 min longe e o Bob chegando → 5 vacas (uma a cada 6 min), 12 itens e 10 de XP, "no animal left in the area".
**Não testado:** bolsa cheia na caça longe; animal de mod removido na lista.

Decisões tomadas pelo Claude na etapa 6b (**confirmar com o usuário**):
- A patrulha pacífica não caça longe (como ao vivo); a patrulha "sem comida" também não (o tempo dela não conta como trabalho).
- Os animais presos em cercado contam na população mínima da espécie, mas não são caçados.
- Intervalo mínimo de 30 s entre caças longe, para o caso de `patrol.hunt_interval` = 0.
- **Limitação conhecida:** quando o JNPC volta ao mundo depois de caçar longe, o intervalo da caça ao vivo não é reiniciado (ele pode caçar logo na volta).

**Etapa 6c concluída (colheita e árvores da patrulha, de verdade na volta).** `FarCatchUp` (pacote `ai`, dentro da `PatrolBehavior`, antes da colheita normal): quando o JNPC volta ao mundo, o `JnpcManager` entrega ao cérebro o tempo de trabalho da patrulha longe (`FarClock` `taskTicks`, só se a linha anotada é patrulhar e a sessão não acabou). No primeiro tick, uma busca de uma vez no cubo da patrulha (seções sem planta nem tronco puladas) acha as plantas prontas (regras da `HarvestWork.isReady`) e as árvores naturais (tronco de baixo sobre terra ligado a folhas naturais); plantas primeiro, depois árvores, da mais perto da base. Cada uma custa `far.walk_seconds_per_block` + o tempo de quebra de cada bloco (conta do jogo, `FarWork.digTicks`); sem multiplicador (é trabalho de verdade). Quebra acelerada nova `BlockBreaker.breakInstantly` (ferramenta da mão + `gameMode.destroyBlock`: evento de quebra, loot, desgaste e drops na bolsa valem; não espera a rachadura nem confere o alcance), no máximo `far.blocks_per_tick` (padrão 4) blocos por tick, sem o JNPC andar. Plantações replantadas (`HarvestWork.replantCrop`, agora estático); cana, bambu e cacto com a coluna reservada; frutas pelo botão direito. Árvore: troncos ligados (com diagonais), depois as folhas naturais da copa (folha a folha a partir dos troncos, até 6 passos, sem passar para folhas encostadas no tronco de outra árvore); a árvore inteira é paga antes de começar (nunca fica pela metade); a muda é a que mais caiu das folhas e é plantada no lugar do tronco de baixo (2x2 precisa de 4). Com fome, só plantas. Config nova em `far`: `blocks_per_tick` (4).

Testado com servidor + clientes Alice e Bob ("patrulhar 16 pacifico", machado de ferro, 4 sementes): com o JNPC longe, 16 trigos maduros em terra arada, 1 bétula e 2 carvalhos colocados; 30 min adiantados e o Bob chegando → "1836 s of work: 14 targets", em 2 s: 11 plantas (5 trigos tinham caído antes, a terra arada da montagem secou: artefato do teste), 3 árvores, 195 blocos; trigo replantado (idade 0) e as 3 mudas plantadas no lugar dos troncos.
**Não testado:** árvore 2x2; bolsa cheia no meio; claim recusando a quebra; o tempo acabando antes da lista.

Decisões tomadas pelo Claude na etapa 6c (**confirmar com o usuário**):
- Na entrada do JOGADOR (o JNPC não volta ao mundo), a colheita e as árvores da patrulha longe não acontecem: as plantas e as árvores ficam para ele.
- Na volta só para sair (fim previsto por fome ou bolsa cheia), também não acontecem (o JNPC sai logo).
- Árvore 2x2 com menos de 4 mudas na volta: não planta (as mudas ficam na bolsa); a reserva de replantio (PendingReplant) é só ao vivo.
- O tempo que sobra depois da lista se perde (decisão B); a patrulha continua normal depois.
- A quebra acelerada não dispara o evento de clique esquerdo (LeftClickBlock), só o de quebra (BreakBlockEvent); mods de claim que só olham o clique não recusam. Ao vivo continua o caminho completo.

### Etapa 7: decisões do usuário (2026-12-06)

- **Risco da viagem para casa:** os primeiros **3 minutos** são seguros (config nova `far.travel_safe_minutes`, padrão 3). Numa viagem mais longa, **só o tempo além disso** tem lutas esperadas, com o perigo da área da base (o caminho não é olhado).
- **Baú longe ou em outra dimensão com o JNPC ao vivo:** **viagem de depósito**. Na mesma dimensão, ele some como na viagem para casa, guarda no baú (chunk carregado só naquele instante) e reaparece onde estava depois do tempo de ida e volta. Em outra dimensão (sem portal conhecido), a bolsa fica para o login, como hoje.
- **Depósito longe quando o jogador entra:** o mod dispara para o jogador o **mesmo evento de clique com o botão direito** que os mods de claim escutam, sem abrir a tela. Se ninguém negar, guarda pela capability do baú, e o trabalho longe continua rendendo depois de cada depósito.

**Etapa 7a concluída (fome e risco da viagem para casa).** A ficha chegou ao limite de 16 campos, então a viagem virou um grupo, `TravelInfo` (pacote `data`). Ele fica no lugar do antigo `arrival_at`, com campos soltos (`MapCodec`), e fichas antigas continuam abrindo. Guarda a hora da chegada, a hora e o lugar da partida e a duração em ticks. A sessão longe de uma viagem agora começa **na partida** (`farSince` = partida). No `FarClock`, os primeiros `travel.ticks` da sessão gastam a fome de andar (`hunger.walk_cost`), não rendem trabalho e não andam o relógio da bolsa cheia. Lutas só depois de `min(duração, far.travel_safe_minutes)`. Ao chegar sem ninguém perto, a sessão continua a mesma (antes ela recomeçava na chegada). Ao chegar com alguém perto, o JNPC nasce aplicando a sessão da viagem. Se o jogador entra no meio da viagem, a fome do caminho até ali é aplicada nele. Depois da viagem, sem tarefa, o relógio para (ele fica parado e "dormindo" na base). Config nova em `far`: `travel_safe_minutes` (3). Testado com servidor + clientes Alice e Bob (Bob na base, "patrulhar 8 pacifico", meia-noite):
- `/tp` do JNPC a 977 blocos → viagem de 226 s; com `travel_safe_minutes` 1 e `risk.encounters_per_hour` 1000 (só no teste), na chegada: "3 min away, ate 1 item", 4 lutas e morte por zumbi (ele estava sem armadura), punição aplicada.
- Viagem de 156 s com `travel_safe_minutes` 3 e `walk_cost` 0,5 (só no teste): 0 lutas; saturação de 5,4 para 0,4 (cansaço esperado de 1,9 + 20,8 = 5 quedas de saturação, igual à conta).

**Não testado:** reinício do servidor no meio da viagem; o jogador entrando no meio da viagem (mesmo caminho do login com o JNPC longe).

**Etapa 7b concluída (JNPC encontrável no meio da viagem).** A `FarSimulation` (parte 3 do tick, a cada 1 s) calcula onde o JNPC estaria: numa linha reta da partida até a base, na fração do tempo de viagem já passado (`travelPoint`; a altura também vai em linha reta, só como palpite). Só vale para viagens na mesma dimensão; entre dimensões ele continua aparecendo só na base. Se um jogador real está perto desse ponto, o mod procura o chão seguro mais perto (anéis de até 8 blocos, só em chunks carregados): pelo heightmap no mundo normal, subindo e descendo 24 blocos a partir da altura-palpite numa dimensão com teto. Achado o chão, o JNPC nasce ali (`JnpcManager.spawn` com posição escolhida), já com a fome do caminho feito (sessão da viagem no `FarClock`), e termina o caminho a pé (`JnpcBrain.goHomeOnFoot`: `ReturnHomeBehavior` sem o prazo do `vanish_timeout`). Quando não há mais ninguém perto, ele volta a viajar dali.
- **"Perto" usa a mesma régua do sumiço:** `patrol.nearby_player_distance` em 3D, medida do chão achado, menos uma folga de 4 blocos. Não é a régua da simulação.
- **Achado no teste:** com só a distância horizontal, um jogador 40 blocos acima, num morro, fazia o JNPC aparecer e sumir a cada segundo. Corrigido com a régua 3D.

Testado com servidor + clientes Alice e Bob:
- O JNPC foi mandado de x=1000 para a base, com o Bob perto de x=470. Ele reapareceu em x=492 (chão no heightmap), andou visível até x=426 e, a mais de 48 blocos do Bob, voltou a viajar dali (397 blocos, 92 s).
- Na chegada sem ninguém perto, ficou "longe, só dados" na base, com a sessão contando desde a partida ("há 1 min").
- Com o Bob na base, voltou ao mundo com "8 s of work" (100 s longe menos 92 s de viagem).

**Não testado:** Nether (busca com teto); nenhum chão seguro em volta (a viagem segue).

**Etapa 7c concluída (Baú de Expedição longe).** Três casos:
- **Bolsa cheia no cálculo longe (`FarWork`, minerar/coletar e caça).** A classe nova `FarDeposit` (pacote `jnpc`) acha o baú no livro. Se ele está na mesma dimensão, carrega o chunk do baú na hora (`level.getChunk`, sem ticket), guarda a bolsa e desconta do tempo de trabalho a ida e volta (`2 x distância / patrol.travel_speed`). O trabalho continua depois, e o que não coube no último bloco entra na bolsa após o depósito. Baú em outra dimensão, sem baú, recusado ou cheio: para como antes ("bag full"). A permissão é o evento de clique sem abrir a tela (`ExpeditionChest.depositByEvent`, novo), com as checagens de bloco, área (`mayInteract`) e tranca (`canOpen`).
- **Jogador entrando:** o mesmo `depositByEvent`, disparado para o jogador (decisão do usuário).
- **Ao vivo, baú na mesma dimensão a mais de `gather.chest_max_distance` (64) blocos: viagem de depósito (decisão do usuário).** O JNPC anda na direção do baú enquanto um jogador real o vê (até `patrol.vanish_timeout`). Depois guarda a bolsa com o clique normal, ainda no mundo, com o chunk do baú carregado só naquele instante, e some (`JnpcBrain.depositTrip` → `JnpcManager.requestDepositTrip`). Volta ao mesmo lugar depois do tempo de ida e volta, pelo caminho da viagem para casa: ficha "viajando", fome de andar, risco depois de `far.travel_safe_minutes`. Ele não pode ser encontrado no meio do caminho, porque está no baú. Baú em outra dimensão: falha comum, e a bolsa fica para o login.

Ajustes no código desta etapa:
- `JnpcManager.processTravelRequests` foi dividido; a partida das duas viagens fica em `startTrip`.
- `ExpeditionChest.deposit` foi dividido; a passagem da bolsa para o baú ficou em `moveBag`.
- Correção achada no teste: o `FarWork` dizia "no target left" quando parava por falta de ferramenta (a picareta tinha chegado ao limite). Agora diz "no usable tool left".

Testado com servidor + clientes Alice e Bob (`gather.bag_slots` 1 ou 2 e `patrol.vanish_timeout` 10 só no teste):
- **JNPC voltando ao mundo:** "minerar carvão 8", Baú de Expedição a 7 blocos, 30 min adiantados e o Bob chegando → 1 ida ao baú (65 itens guardados), 67 blocos.
- **Jogador entrando:** 60 min adiantados e a Alice entrando → 3 idas ao baú pelo evento (64 itens cada), 194 blocos, e o baú com os carvões.
- **Ao vivo:** "patrulhar 8 pacifico", baú a 173 blocos num chunk descarregado, `debug fillbag` com o Bob perto → andou 10 s, guardou 128 itens, viagem de 80 s. Voltou ao mesmo lugar (26, 117, 26) com a patrulha retomada e a bolsa 0/2; o baú longe ficou com os 128 pedregulhos.

**Não testado:** mod de claim recusando (não há um no ambiente de teste); baú cheio ou trancado longe; baú em outra dimensão; bolsa cheia na caça longe (mesmo `FarDeposit`).

Decisões tomadas pelo Claude na etapa 7c (**confirmar com o usuário**):
- **JNPC voltando ao mundo:** no cálculo longe ele também usa o evento de clique, e não o clique de verdade, porque nesse momento do spawn ele ainda não tem conexão (o clique abre a tela e manda pacotes). O clique de verdade só é usado ao vivo.
- **Tempo de ida e volta ao baú:** usa `patrol.travel_speed`, sem o freio anti-farm (`far.work_time_multiplier`), porque andar não é trabalho.
- **Baús temporários:** longe e na viagem de depósito não há baús temporários (o JNPC não está ao lado do baú). Baú cheio ou recusado = falha comum, e a bolsa fica.
- **Volta da viagem de depósito no meio de minerar/coletar:** a mesma linha recomeça (o progresso da busca é refeito), em vez de continuar exatamente de onde parou.
- **Tranca, quando quem guarda é o jogador:** vale o item da mão principal dele ao entrar (mesma regra da escolha do baú).
- **Caça longe:** o que não coube na bolsa no último animal antes do depósito se perde (o sorteio da loot table não guarda o que sobrou).


### Etapa 8 concluída (arma de longe)

- **Ao vivo (`JnpcCombat`):** com arco ou besta e munição (`CombatEquipment.rangedSlot`), quando o alvo está a mais de 5 blocos (`RANGED_MIN_DISTANCE`) e até 20, com linha de visão e tiro livre, o JNPC baixa o escudo, para de andar, pega a arma de longe e atira (`fightRanged`). Perto, ou sem tiro livre, luta com a espada como antes. **Tiro livre** (`isClearShot`): nenhum ser vivo que não seja alvo válido (jogador, animal, aldeão, outro JNPC) cruza a linha do olho até o alvo, com uma folga de 0,5 bloco.
- **Longe (`FarCombat`):** cada monstro ganha também um plano de luta de longe: flecha com o arco todo puxado (força 3,0, um tiro a cada 21 ticks) ou com a besta carregada (força 3,15; o tempo de carga vem de `CrossbowItem.getChargeDuration`, então Carga Rápida conta). Os encantamentos de dano entram pelo `EnchantmentHelper`, como no `AbstractArrow`. O crítico garantido entra pela média (0 a dano/2 + 1, conferido no `AbstractArrow.onHitEntity` da 26.1.2). O monstro só começa a bater depois de 2 s (`RANGED_APPROACH_TICKS`, o tempo de chegar perto). Em cada luta vale o plano que toma **menos** dano, enquanto houver flechas para a luta inteira. No fim, as flechas gastas saem do inventário (`processAmmoUse`, então Infinidade não gasta) e a arma leva 1 de desgaste por tiro (com o limite `min_tool_durability`). O resumo das lutas e o `debug combat` mostram os tiros.

Testado com servidor + clientes Alice e Bob, "patrulhar 16 ativo", espada de ferro, arco e flechas:
- **Ao vivo:** husk sem IA a 11 blocos → arco (espaço 1), 3 flechas, morta sem o JNPC sair do lugar. Com o Bob na linha de tiro, nenhum tiro; com o Bob fora da linha, atirou na hora. Sem flechas, com a husk no chão a 4 blocos, foi de espada e matou em ~3 s. (Num teste anterior o JNPC "parou": a husk sem IA flutuava 9 blocos acima dele, porque mob sem IA não cai. Era falha do teste, não do código.)
- **Longe:** `debug combat Alice 120 unknown` → 5 lutas, 12 tiros, 0 golpes de espada (o arco, com 8 de média, ganha da espada de ferro, com 6); com a espada de madeira, só tiros também. Sessão longe de verdade à noite (180 min adiantados, 10 flechas) → 10 tiros e depois 34 golpes de espada (as flechas acabaram no meio). As 10 flechas saíram do inventário e o arco foi de 6 para 16 de desgaste. (De dia e com o relógio parado, nenhuma luta: o perigo dessa área é só noturno.)

**Não testado:** besta (mesma conta, outra força e outro tempo de carga); Infinidade; ao vivo com o alvo correndo em zigue-zague.

Decisões tomadas pelo Claude na etapa 8 (**confirmar com o usuário**):
- **Tiro livre:** qualquer ser vivo que não seja alvo válido bloqueia o tiro (jogador, animal, aldeão, outro JNPC). Não atira por cima deles: chega perto e usa a espada.
- **Conta longe:** crítico do arco pela média; sem Perfuração e sem Rajada; 2 s de aproximação de graça; escolhe a arma que toma menos dano (no empate, a espada, que não gasta flechas).
- **Caça longe:** continua só com a espada. Ao vivo, a caça usa o mesmo combate e pode atirar.
- **Flechas atiradas ao vivo:** ficam no chão como as de um jogador (podem ser recolhidas por quem passar); o JNPC não volta para pegá-las.

---

## Fase 3 em NeoForge: concluída (2026-12-06, branch `neoforge-fase3`)

As decisões "confirmar" desta fase e a dúvida dos blocos de fungo foram resolvidas com o usuário no início da conversa da Fase 4 (2026-12-06) e viraram a **etapa 9** (ajustes, abaixo). Todas as decisões das Fases 2 e 3 estão no `DESIGN.md`; o que não mudou foi aceito como estava.

### Etapa 9 (ajustes pedidos pelo usuário no fechamento, um commit por parte)

- **9a (falas em datapack):** as frases da saída por fome, da saída com a bolsa cheia e da desistência do seguir saíram da config para `data/<ns>/jnpc_messages/*.json` (`JnpcMessages`; somadas entre arquivos, `"replace": true` troca, `{nick}` = nome). Aparecem como fala do JNPC ("<Nick> frase").
- **9b (livro):** Shift + botão direito com o livro nunca abre a tela e não faz nada num bloco que não serve (armazenamento recusado pela tag ainda avisa); linha `caçar` depois de patrulha pacífica é recusada; `coletar` ignora blocos de verruga e de fungo do Nether; as tarefas lidas do livro vão para o log.
- **9c (depósito):** pela face e, se ela recusar, pelo bloco inteiro; baú cheio, quebrado ou recusado → **baús temporários** ao lado (máx. `gather.max_temporary_chests` = 3, mesmas regras do baú de sobra; colocados pelo caminho normal, claims podem recusar); com fome e bolsa cheia, guarda antes de procurar comida.
- **9d/9e (árvores e torre):** sem muda, não replanta; nunca quebra folhas de árvore vizinha de pé; muda da espécie de folha mais quebrada; árvore 2x2 com menos de 4 mudas vira reserva (`PendingReplant`, na ficha; mudas guardadas na bolsa; esquecida no login). **Torre de blocos** (`PillarClimb`): blocos da bolsa (tag `jnpc_pillar_blocks`), até `gather.max_pillar_height` = 8, na patrulha e no coletar, só onde o alvo é visível do topo (exceto troncos), desmontada no fim; interrompida (luta, troca de tarefa ou de cérebro, saída, crash) os blocos são tirados direto e voltam para a bolsa, com o JNPC na base. Comando `debug pillarblocks`.
- **Combate:** só um golpe que tira vida zera o relógio de 10 s de desistência (o JNPC larga alvos invulneráveis).
- **9f (caça):** intervalo gravado na ficha (`hunt_ready_at`); 3 fugas → animal ignorado; a tarefa acaba quando não sobra animal do alvo (os de lado por fuga contam; recusados e fora do raio não); esperando o intervalo, passeia na base com o custo `hunger.hunt_wait_cost` (8 min por ponto). `/istillhere list` mostra a próxima caça.
- **9g:** `DESIGN.md` (decisões das Fases 2 e 3, patrulha padrão "ativo", seção "Atualizações futuras"), `CLAUDE.md`, este arquivo e o `GUIA_DO_CODIGO.md`.

Testes da etapa 9 (servidor + JNPC da Alice): torre num carvalho escuro (43 troncos, 32 terras de volta à bolsa); torre para folhas; reserva 2x2 com 3 mudas plantada depois com 4; torre desfeita depois de crash, troca de cérebro e desligamento do servidor; lã cercada por folhas recusada (sem visão do topo) e lã com visão coletada; intervalo da caça sobreviveu a um reinício; vaca fugindo para fora do raio encerrou a tarefa; vaca invulnerável (NoAI) ignorada depois de 3 fugas; população mínima poupou as 2 últimas vacas. **Fica com o usuário:** Tree Capitator com a torre; baús temporários com mods de claim.

### Decisões do usuário (2026-12-05, para levar ao `DESIGN.md`)

1. **Vida baixa:** ferido e com comida, o JNPC come mesmo desperdiçando um pouco, para a fome chegar a 18 e a vida voltar (regeneração normal do jogo). Sem descanso forçado na base.
2. **Área nova `gather`** na config e no comando: raio padrão (16) e máximo (32) de minerar/coletar, durabilidade mínima da ferramenta (10) e espaços da bolsa (27).
3. **Caça:** tag `i_still_here:jnpc_huntable` (vaca, porco, galinha, ovelha, coelho, coguvaca), mudável por datapack.
4. **Árvores na patrulha:** nas duas patrulhas (pacífica e ativa); a muda é replantada no lugar do tronco original.
5. **Bolsa cheia na patrulha:** leva ao Baú de Expedição e continua patrulhando enquanto houver comida. **Sem baú (ou baú cheio):** para de colher e caçar, só patrulha, **no máximo 1 hora**, e depois sai do servidor com uma mensagem dramática no chat ("<nick> saiu em busca de materiais em terras distantes para criar um lugar onde pudesse guardar seus pertences", com variações).
6. **Relógio do "sem comida" gravado na ficha:** um reinício continua a contagem de onde parou.

### Plano (um commit por etapa)

**Etapa 1 concluída (fome real).** Testado com servidor + cliente Alice: comeu biscoito → pão → bife e pulou maçã dourada e carne podre; ferido, comeu antes da hora ("eaten early to heal") e a vida foi de 6,7 a 18,9 em ~20 s; fome 6 sem comida → "sem comida"; o relógio ("sem comida há 3 min") sobreviveu a um desligamento e reinício; com `debug speed 120` terminou a patrulha e a parada, falou a frase no chat e saiu; no login a Alice tinha fome 6, maçã dourada, carne podre e o livro, na posição do JNPC. A config ganhou a área `hunger` (o NeoForge corrigiu o arquivo sozinho). O ritmo natural (4 min por ponto) não foi cronometrado em tempo real.
Decisões tomadas pelo Claude (confirmar): o "sem comida" usa o raio e o modo da patrulha em andamento (ou os padrões da config se o JNPC fazia outra coisa); lutar conta como atividade pesada e fugir de pillagers como andar; as frases da saída por fome (`hunger.starvation_messages`) ficam só no arquivo de config, fora do comando (o comando separa listas por espaço).

**Etapa 2 concluída (bolsa de expedição).** Testado com servidor + cliente Alice: `debug fillbag` encheu a bolsa do JNPC (27/27 espaços, 1728 itens, 50 de XP); ela sobreviveu a um desligamento e reinício; no login, com o inventário cheio de terra, as 27 pilhas foram para um baú de sobra ao lado da Alice e o XP foi de 0 para 50 pontos (nível 4); o attachment da bolsa sumiu do jogador; ao esvaziar o baú, ele virou ar e saiu da lista. A área `gather` ganhou `bag_slots` e `overflow_chest_radius`.

**Etapa 3 concluída (quebra de blocos).** O `BlockBreaker` quebra pelo `ServerPlayerGameMode.handleBlockBreakAction` (o mesmo caminho do jogador: `LeftClickBlock`, `BreakBlockEvent`, proteção do spawn, modo aventura) e espera o progresso real da ferramenta antes do STOP. Escolhe a melhor ferramenta do inventário; tronco e terra (tag `i_still_here:jnpc_hand_breakable`) também vão na mão. Ferramenta ou arma com `gather.min_tool_durability` (padrão 10) ou menos de durabilidade restante não é usada (o combate passou a usar a mesma chave). Combate, fuga e troca de tarefa cancelam a quebra. Testado com servidor + cliente Alice e `/istillhere debug break`: minério de carvão e pedra com picareta (Fortuna III), tronco com machado, terra na mão; drops e o XP do carvão foram para a bolsa pelo `BlockDropsEvent` (carvão, tronco, terra, pedregulho, 1 de XP); desgaste conferido (picareta 2, machado 1); picareta com 10 restantes recusada ("sem ferramenta adequada"), com 11 aceita; em modo aventura a quebra foi recusada.

**Etapa 4 concluída (minerar e coletar).** `minerar/coletar <alvo> [raio]` (inglês: mine, collect) com alvo por apelido (`data/<namespace>/jnpc_targets/*.json`, lidos pelo `AddServerReloadListenersEvent` e de novo no `/reload`; 50 apelidos no arquivo do mod) ou por tag com `#`. Nova config em `gather`: `default_radius` 16 e `max_radius` 32. Busca em cubo em volta da base, 4096 blocos por tick, só em chunks carregados; sem túneis (face aberta e visível); nada encostado em lava; troncos só de árvore natural (folhas `persistent=false`). O motivo de cada bloco deixado para trás vai para o log. Bolsa cheia ou fim da tarefa chamam `JnpcBrain.depositThen`, que até a etapa 5 só passa para a próxima linha (`TODO(fase3)`). Uma luta no meio da quebra devolve o bloco à lista (novo resultado `CANCELLED` no `BlockBreaker`). Testado com servidor + JNPC da Alice: 3 carvões expostos minerados e o escondido na pedra deixado; árvore com tronco exposto cortada inteira (o tronco de cima entrou na lista quando o de baixo saiu); tronco de construção (folhas colocadas) intacto; `mine #c:ores/coal 50` virou raio 32; linhas inválidas ignoradas; sem picareta a tarefa foi pulada ("no suitable tool"), com picareta de madeira funcionou. Os avisos do livro (alvo desconhecido, tag inexistente, raio reduzido) aparecem ao editar o livro no cliente: teste manual.

**Dúvida de design aberta (etapa 4): árvores com folhas baixas.** No carvalho pequeno (`place feature minecraft:oak`), as folhas começam no 2º bloco do tronco: o tronco de baixo só é visto através das folhas e os de cima ficam cercados de folhas. Pela regra "sem túneis", o JNPC não corta nada dessa árvore (log: "o caminho acabou antes de chegar"). Proposta a levar ao usuário: permitir quebrar folhas naturais que bloqueiam o acesso a um tronco de árvore natural (elas vão para a bolsa e dão mudas, que a etapa 6 usa para replantar).

**Decisão do usuário (2026-12-05, para levar ao `DESIGN.md`): exceção à regra "sem túneis" (etapa 4b).** O JNPC pode quebrar até 2 blocos de acesso (configurável) para alcançar (1) um bloco escondido de um veio já começado (só depois de quebrar um bloco do mesmo veio; nunca um minério isolado e escondido) e (2) um tronco de árvore natural atrás de folhas naturais. Os blocos de acesso vão para a bolsa (forçando idas ao baú, como um jogador). Todas as travas: não abre caminho para lava nem água, não quebra bloco que derrube areia ou cascalho, não abre buraco para baixo (caverna embaixo ou poço onde poderia cair).

**Etapa 4b concluída (blocos de acesso).** Config `gather.access_blocks` (padrão 2; 0 = "sem túneis" puro) e tag `i_still_here:jnpc_diggable` (pedras-base do Overworld e do Nether, terra, `c:stones`, `c:netherracks`, `c:end_stones`); folhas entram na tag `jnpc_hand_breakable`. Veio: depois de quebrar um bloco-alvo, os da mesma tag em volta (com diagonais) que estão escondidos entram numa lista; uma busca em largura acha o caminho de acesso mais curto até um lugar onde o JNPC caiba de pé (com espaço para a cabeça e chão a até 4 blocos) e que ele enxergue do chão (na altura dos olhos qualquer profundidade; um acima da cabeça até 2 para dentro; na altura dos pés só 1, senão vira um túnel de 2 de altura, dentro do limite). Caminho que falha: até 3 caminhos diferentes, evitando o bloco que falhou. Árvores: o JNPC examina as linhas de visão até o tronco (centro e quinas de cada face) e quebra as folhas da linha com menos folhas, dentro do limite por tronco. Mira em 5 pontos de cada face (antes só o centro). Testado com servidor + JNPC da Alice: veio numa parede com carvão à mostra, um escondido na diagonal (1 bloco de acesso), um na altura dos pés 2 blocos para dentro (túnel de 2 de altura) e um de 3º nível (deixado: "escondido demais"); carvão isolado escondido intacto; carvão de veio encostado em lava intacto; dois carvalhos e uma bétula cortados inteiros (16 troncos, 11 folhas, 4 mudas na bolsa). Não testados por console: trava da água, da areia/cascalho e do buraco (estão no código, conferir num mundo normal). Observação para a etapa 6: com tesoura no inventário, o JNPC usa a tesoura nas folhas (mais rápida) e elas caem como folhas, sem muda.
**Etapa 5 concluída (Baú de Expedição, 2 commits).** 5a: escolha com Shift + botão direito segurando o livro (`ExpeditionChest`, ouvinte do `RightClickBlock` com prioridade baixa para os claims recusarem antes; no cliente o clique é só cancelado, para a tela do livro não abrir); baú gravado no `custom_data` do livro; tag `i_still_here:jnpc_chest_refused`; comando `debug setchest`. 5b: `DepositBehavior` + `ExpeditionChest.deposit` (abre pelo `useItemOn`, insere com `ResourceHandlerUtil.insertStacking` numa `Transaction`), `OwnerNotices` (attachment, até 10, mostrados no login antes da bolsa), config `gather.chest_max_distance` (64), comando `debug depositfail` e o baú e os avisos no `debug bag`. Testado com servidor + JNPC da Alice e `bag_slots` 2 só no teste: `minerar minerios 12` com 6 minérios, a bolsa encheu 3 vezes e o JNPC guardou no baú e **retomou a mesma tarefa** (contador 2 → 4 → 6 blocos, sem esquecer os recusados); no fim, bolsa vazia → direto para a linha seguinte. Falhas, cada uma com o aviso e a próxima linha: `depositfail`, baú trancado (`lock`), baú cheio (64 entraram, 64 ficaram), baú destruído, longe (`chest_max_distance` 4) e bolsa cheia sem baú. Reinício real com o JNPC a caminho do baú: ele voltou, guardou os 128 itens e só então começou o minerar. No login (cliente Alice) os 6 avisos apareceram no chat, depois a bolsa; o attachment sumiu. `debug setchest` recusou fornalha (tag) e pedra (sem inventário).
Propostas do Claude aceitas pelo usuário no "Confirmo" do plano (2026-12-05, para levar ao `DESIGN.md`): tag de blocos recusados como Baú de Expedição; `gather.chest_max_distance` = 64 (em linha reta, do JNPC ao baú); clicar de novo no mesmo baú desmarca; bolsa cheia sem baú gera aviso no login; o baú de sobra não pode ser Baú de Expedição. A decisão 5 (bolsa cheia na patrulha, 1 h sem baú e saída dramática) fica para a etapa 6, quando a colheita passar a encher a bolsa na patrulha.
Decisões tomadas pelo Claude nesta etapa (confirmar): na escolha, o inventário é pedido sem lado (`null`); no depósito, pelo lado virado para o JNPC. Na escolha, um clique com o livro num bloco sem BlockEntity segue normal (o livro abre); num bloco com BlockEntity que não guarda itens, só aparece a mensagem.
**Teste manual do usuário (etapa 5):** Shift + botão direito com o livro num baú, num barril, num baú duplo, numa fornalha (recusada), num baú trancado, num baú de sobra; livro sem jogador (passa a ser seu); livro de outro jogador (recusado); clicar de novo no mesmo baú (desmarca); confirmar que a tela do livro não abre nesses cliques; mods de claim.

**Decisões do usuário para a etapa 6 (2026-12-05, para levar ao `DESIGN.md`):** (1) nunca usar tesoura em folhas; o JNPC só quebra folhas geradas naturalmente e só as guarda como bloco se a tarefa pedir explicitamente folhas ou blocos de fungo do Nether; (2) depois dos troncos, quebra as folhas naturais alcançáveis para ganhar mudas, com enxada ou na mão, e replanta no lugar do tronco (árvore 2x2 precisa de 4 mudas); (3) plantas extras (cacau, frutas doces e brilhantes, flor-tocha, jarro, alga, coro) são coletadas por último, sem replantio por enquanto; (4) o tempo da patrulha sem baú cai de 1 h para **15 min**, com o relógio gravado na ficha; (5) a busca da colheita é um cubo em volta da base.
**Etapa 6a concluída (colheita e replantio).** `HarvestWork` dentro da patrulha (pacífica, ativa e "sem comida"); tags `jnpc_crops`, `jnpc_tall_plants`, `jnpc_stem_fruits` e `jnpc_food_plants` (comida primeiro quando faminto); replantio com a semente da bolsa pelo `useItemOn`; o JNPC não pisoteia terra arada (`FarmlandTrampleEvent`); `DropClaims` leva para a bolsa a coluna de cana/bambu/cacto que cai sozinha; `BlockReach` saiu do `GatherBehavior` para ser compartilhado. Testado com servidor + JNPC da Alice (`patrulhar 8`): trigo, cenoura, batata e verruga maduros colhidos e replantados (o trigo verde ficou), cana e cacto cortados mantendo a base (2 de cada na bolsa), bambu cortado mantendo a base, melão preso ao caule colhido (caule intacto) e melão decorativo intacto; com `debug starve`, a patrulha "sem comida" também colheu. Não conferido no log: a ordem "comida primeiro". Bolsa cheia na patrulha ainda só para de colher (etapa 6c).
**Etapa 6b concluída (árvores na patrulha).** A busca da colheita também anota troncos de baixo de árvores naturais (tronco sobre `#minecraft:dirt`, ligado a folhas naturais). Sem planta pronta, a patrulha corta uma árvore por vez com o `GatherBehavior` no "modo árvore" (`forPatrolTree`: começa no tronco de baixo, segue os troncos ligados, inclusive na diagonal, sem busca no cubo) e passa ao `TreeReplantBehavior`: quebra as folhas soltas ao alcance (distância 7, sem tronco perto), anota qual muda caiu delas e replanta essa muda no lugar do tronco (`Planting`, o mesmo clique do replantio de plantações). `BlockBreaker`: folhas e blocos de fungo do Nether não pedidos só com enxada sem Toque Suave ou com a mão; tesoura e Toque Suave só quando a tarefa pede folhas (e só folhas naturais). Correção no minerar/coletar: um bloco escondido de veio que precisaria de acesso demais não fica mais recusado para sempre (o miolo de um tronco 2x2 era deixado para trás). Testado com servidor + JNPC da Alice: carvalho (6 troncos, 42 folhas, muda replantada), carvalho com bétula no mesmo lugar (muda de carvalho replantada), carvalho escuro 2x2 (37 troncos; nenhuma folha solta porque a copa ficou presa, então a segunda rodada quebrou 34 folhas, caiu 1 muda e ele plantou 1 no canto), com tesoura no inventário (nenhum bloco de folha na bolsa), tronco de construção com folhas colocadas intacto.
Decisões tomadas pelo Claude na etapa 6b (confirmar): (a) sem mudas suficientes nas folhas soltas, o JNPC quebra outras folhas naturais em volta dos troncos cortados, só até ter as mudas (pode tirar algumas folhas de uma árvore vizinha); (b) árvore 2x2 com menos de 4 mudas: planta 1 no canto (pinheiro e selva crescem pequenos; o carvalho escuro não cresce com 1); (c) a patrulha "sem comida" não corta árvores (a prioridade é comida); (d) troncos acima do alcance do braço ficam (o JNPC não sobe em blocos); (e) árvore só conta se o tronco de baixo estiver sobre terra (`#minecraft:dirt`); (f) se duas árvores se misturam, vale a primeira muda que caiu.
**Etapa 6c concluída (bolsa cheia na patrulha).** `PatrolBehavior.checkFullBag`: bolsa cheia → leva ao Baú de Expedição e a mesma patrulha continua. Sem baú, ou com o depósito falhando, entra no "modo bolsa cheia" do `JnpcBrain`: só patrulha (sem colher nem cortar árvores) por `patrol.full_bag_patrol_time` (padrão 15 min), com o relógio gravado na ficha (`JnpcRecord.fullBagTicks`, campo novo opcional), e depois sai do servidor com uma frase sorteada de `patrol.full_bag_leave_messages` (só no arquivo; `{nick}` vira o nome; a primeira é a frase do usuário) e um aviso ao jogador. Só um depósito que dá certo encerra o modo. O `/istillhere list` mostra "sem onde guardar a bolsa há N min". Testado com servidor + JNPC da Alice (`bag_slots` 2 e `full_bag_patrol_time` 3 só no teste): bolsa cheia → 147 itens guardados → "back to normal patrol"; `debug depositfail` + `debug fillbag` → depósito recusado e modo bolsa cheia; reinício do servidor no meio (voltou com "há 1 min"); aos 3 min a frase no chat e a saída; no login da Alice, os dois avisos e a bolsa (65 itens, 50 de XP); ao sair de novo, JNPC novo com o relógio zerado. Não testado: bolsa cheia sem baú no livro (mesmo caminho, só troca o aviso).
Decisões tomadas pelo Claude na etapa 6c (confirmar): depois de uma falha, o JNPC não tenta guardar de novo durante o modo (nem depois de um reinício); a patrulha "sem comida" ignora o modo bolsa cheia (o relógio da fome já encerra o dia dele); a frase da saída aparece em amarelo, como as mensagens de entrada e saída do jogo, e não como fala do JNPC.
**Etapa 6d concluída (plantas extras).** Tags `jnpc_extra_plants` (cacau, flor-tocha, jarro: quebrados; cacau só maduro, flor-tocha e jarro só em terra arada) e `jnpc_pickable_plants` (frutas doces e brilhantes: botão direito com a mão vazia pelo `PlantPicking`; as frutas que o jogo joga no chão vão para a bolsa, capturadas pelo `EntityJoinLevelEvent` só durante o clique; o que não couber cai no chão). Elas só entram quando não sobrou planta comum; frutas doces e brilhantes também entram na tag de comida. Sem replantio (decisão do usuário: update futuro, `TODO(futuro)` no `HarvestWork`). Alga e coro ficaram de fora (debaixo d'água e no End). Testado com servidor + JNPC da Alice: cacau maduro colhido (3 sementes) e o verde intacto; arbusto maduro colhido e ficou no lugar (idade 1), o novo intacto; frutas brilhantes colhidas (videira ficou sem fruta); flor-tocha e jarro em terra arada colhidos e a flor-tocha de enfeite na grama intacta; nenhum item solto no chão.
**Etapa 7a concluída (regras da caça).** `HuntRules.problem(animal)`: tag de entidade `i_still_here:jnpc_huntable` (vaca, porco, galinha, ovelha, coelho, coguvaca); protegidos: nome, guia, domesticado ou com jogador, selado, filhote; teste de saída (busca pelos blocos como o animal anda: sobe degrau de até 1 bloco, desce até 3; cerca, muro e portão fechado bloqueiam; não chegar a `patrol.pen_radius` blocos = cercado; chunk descarregado conta como barreira); população mínima (só caça se houver mais de `patrol.min_adults` adultos da espécie no raio, o próprio animal incluído). Config nova em `patrol`: `min_adults` (2), `pen_radius` (16), `hunt_interval` (2 min, usado na 7b), todas no comando `/istillhere patrol`. Comando de teste `/istillhere debug huntcheck <jogador>`. Testado com servidor + JNPC da Alice: vacas, ovelhas e galinhas soltas "pode caçar"; ovelha com nome, galinha filhote, vaca na guia, cavalo domesticado (fora da tag) recusados; 2 coelhos "população mínima"; porcos no cercado de cerca recusados, com um buraco ou portão aberto liberados, com portão fechado ou muro recusados de novo; vaca num buraco de 2 blocos "cercado".
**Etapa 7b concluída (caça na patrulha ativa).** `HuntWork` dentro da `PatrolBehavior`, só no modo ativo, com espaço na bolsa e fora do modo bolsa cheia: escolhe o animal mais perto liberado pelo `HuntRules` (até 3 testes de cercado por segundo) e entrega ao `JnpcCombat` (motivo novo `HUNT`: sem escudo, para não ficar lento; desiste se o animal sai do raio + 4, com vida baixa ou 10 s sem acertar; autodefesa e invasores passam na frente). Animal morto: começa o intervalo `patrol.hunt_interval` (relógio no `JnpcBrain`, não gravado na ficha: um reinício zera); escapou: fica de lado 1 min. Drops e XP de qualquer mob morto pelo JNPC vão para a bolsa (`LivingDropsEvent` e `LivingExperienceDropEvent`; o que não cabe cai no chão). Ordem: sem fome, colher → árvores → caçar → andar; com fome, plantas de comida e frutas (`HarvestWork.tick(..., foodOnly)`) → caçar → o resto. Correção achada no teste: a busca de plantas agora avança também durante caças seguidas (antes ficava parada e o trigo não era achado). `/istillhere list` mostra "N caçados". Testado com servidor + JNPC da Alice: 4 vacas → 2 caçadas com 15 s entre elas (`hunt_interval` 0.25 só no teste) e as 2 últimas poupadas; porco com nome poupado; couro, carne e XP na bolsa, nenhum item nem orbe no chão; com fome e intervalo 0: 4 vacas caçadas em seguida, depois o trigo (comida) e por último a flor-tocha. Não visto no teste: trigo já conhecido e vaca disponível ao mesmo tempo (a busca só achou o trigo depois das caças); o código escolhe a planta de comida primeiro.
Decisões tomadas pelo Claude na etapa 7b (confirmar): o intervalo da caça não sobrevive a um reinício; o animal que escapa fica 1 min de lado; com vida baixa o JNPC larga a caça; a patrulha pacífica não caça (só a tarefa "caçar", etapa 7c).
**Etapa 7c concluída (tarefa "caçar").** Linha `caçar [alvo] [raio]` (ou `hunt`): sem alvo, qualquer animal caçável; alvo por apelido (arquivo novo `jnpc_hunt_targets`, com vaca, porco, galinha, ovelha, coelho, coguvaca e "animais", no singular e no plural, em português e inglês), tipo de entidade ou tag com `#`; uma espécie fora da `jnpc_huntable` é recusada já no livro. Raio: padrão e máximo do minerar/coletar. `HuntBehavior`: mesmas regras e intervalo da patrulha, em qualquer modo; espera o intervalo na base; bolsa cheia → guarda e continua; 3 buscas seguidas sem animal do alvo → guarda e segue para a próxima linha. Com fome, a primeira linha "caçar" do livro vem antes das plantas de comida, em qualquer modo de patrulha. O `HuntWork` agora deixa de lado por 30 s os animais recusados pelo `HuntRules`, para testar os próximos da fila. Testado com servidor + JNPC da Alice: `caçar vaca 12` caçou 2 de 4 vacas (porcos ignorados), terminou, guardou no baú e passou para `patrulhar 8`, que caçou porcos; `caçar lobo` e `caçar xyz` recusados, `caçar #minecraft:skeletons 10` terminou na hora, `hunt 20` começou; com fome e `patrulhar 8 pacifico` + `caçar galinha 10`, ele caçou galinhas (e não as vacas) logo ao ficar sem comida.
Decisões tomadas pelo Claude na etapa 7c (confirmar): com fome vale só a PRIMEIRA linha "caçar" do livro; a tarefa espera o intervalo parada na base; um animal que escapou (1 min de lado) pode fazer a tarefa terminar antes da hora; sem baú, com a bolsa cheia, a tarefa passa para a próxima linha.
**Etapa 8 (fechamento da Fase 3).** `GUIA_DO_CODIGO.md` completo para as etapas 1 a 7 (tabela de arquivos por pacote, fluxos de fome, bolsa, minerar/coletar, colheita e caça, onde mudar cada regra, glossário); `README.md` atualizado (tarefas minerar, coletar e caçar, fome, bolsa, Baú de Expedição, áreas `hunger` e `gather`, datapacks); revisão de comentários (cabeçalhos do `JnpcBehavior` e do `JnpcBrain`, Javadoc dos construtores privados). Teste das travas do minerar (Alice, `minerar carvão 12`, picareta de ferro; carvão à mostra + carvão escondido em diagonal, limite de 2 blocos de acesso): **controle** isolado sem perigo → abriu 2 blocos de acesso e minerou o escondido; **água** acima do caminho → escondido deixado ("too deep"), nenhum bloco de acesso aberto; **areia** em cima → o carvão à mostra com areia logo acima não foi minerado e o escondido foi deixado; **buraco** (ar embaixo dos blocos de acesso mais curtos) → o JNPC abriu o caminho por cima (altura da cabeça) e os blocos sobre os buracos continuam no lugar. Observação do teste: o primeiro controle ficava encostado na água do caso vizinho e foi recusado pela trava da água (certo); o controle válido foi refeito longe.
**Dúvida resolvida (2026-12-06):** blocos de fungo do Nether não têm a marca "natural/colocado"; `coletar` passou a ignorá-los (etapa 9b) e reconhecer os naturais ficou em "Atualizações futuras" no `DESIGN.md`.

**Ainda não testado:** a captura dos drops pelo `BlockDropsEvent` (depende da quebra de blocos, etapa 3). **Teste manual do usuário:** outro jogador tentando abrir o baú de sobra antes do jogador (deve ser recusado) e qualquer jogador tentando quebrá-lo (deve ser impedido).
Limitação: blocos que caem "de tabela" quando o JNPC quebra um bloco (ex.: a tocha em cima dele) não têm "quem quebrou" no evento e caem no chão.

1. Fome real · 2. Bolsa de expedição · 3. Quebrar blocos · 4. Minerar e coletar · 5. Baú de Expedição · 6. Colheita e replantio · 7. Caça · 8. Fechamento.

Achados da investigação: o NeoForge tem o `BlockDropsEvent` (drops e XP com quem quebrou), que substitui o mixin `BlockMixin` da versão Fabric; a quebra pelo `ServerPlayerGameMode` dispara `LeftClickBlock` e `BreakBlockEvent` (claims e logs); baús por `Capabilities.Item.BLOCK` (`ResourceHandler<ItemResource>`) com `Transaction`.

---

## Fase 2 em NeoForge: concluída (2026-12-05)

Branch `neoforge-fase2`, um commit por etapa: config e comando → física e caminho → livro → tarefas e patrulha → seguir e viagem para casa → regras do jogador falso → combate → poções → pillagers e Mau Presságio → documentação.

### Testes automáticos feitos (servidor com console por arquivo + clientes `runClientAlice`/`runClientBob`)

| Critério | Resultado |
|---|---|
| Livro entregue uma vez no primeiro login; jogador gravado no item | OK |
| Texto do livro lido no logout; linhas inválidas ignoradas | OK (`/istillhere list` mostra a tarefa) |
| Patrulha pacífica e ativa dentro do raio, em volta da cama | OK |
| Seguir o Bob a pé; tarefa pulada com o Bob offline ou longe | OK |
| Seguir através de portal do Nether | OK (o JNPC atravessou o mesmo portal atrás do Bob) |
| End / `/tp` → aviso no chat e volta para casa (a pé ou por viagem) | OK |
| Viagem para casa: chegada no horário, jogador entra no meio da viagem | OK |
| Itens, XP e flechas no pé do JNPC continuam no chão | OK |
| Combate: zumbi na patrulha ativa, autodefesa, melhor arma, escudo, arco | OK |
| Golpe letal (`/damage`) anulado → viagem para casa; retirada com vida baixa | OK |
| Poções de cura, resistência ao fogo e buffs no Bob; veneno nunca | OK |
| Fuga de pillager; encurralado numa caixa → luta | OK |
| Mau Presságio: para na borda da vila, efeito mantido, sem raid | OK (vila de teste com aldeões, depois removida) |
| `/istillhere <área> <chave> <valor>` valida e grava o arquivo | OK |

**Fica com o usuário (manual):** a tela de edição do livro (escrever e assinar à mão); "ajudar no ataque" (o Bob bate num mob e o JNPC entra na luta: `/damage ... by Bob` não marca o alvo do Bob, então não deu para automatizar); escudo e poções vistos por outro jogador; skin e TAB com o JNPC andando; **reiniciar o servidor no meio de uma viagem** (o JNPC deve chegar no horário: a lógica existe, mas não foi conferida num reinício real).

### Achados técnicos da 26.1.2 / NeoForge (conferidos nos fontes)

- **Física do jogador falso:** chamar `doTick()` no `tick()` do JNPC; o `tick()` da conexão não serve (devolve o jogador à última posição confirmada pelo cliente). `isClientAuthoritative()` = false e `markClientLoaded` resolvem o `hasClientLoaded` da Fase 1.
- **Edição do livro:** não há evento no NeoForge; continua mixin (`BookEditMixin`).
- **Pegar do chão e conquistas:** um mixin só (`PlayerTouchMixin`) cobre itens, XP e flechas; conquistas, `PlayerAdvancementsMixin`.
- **Portais:** o campo `Entity.portalProcess` diz por qual bloco o alvo entrou. Só a travessia por portal liga a "espera de portal" (`isOnPortalCooldown`), e é assim que um `/tp` é distinguido.
- **Troca de dimensão do JNPC:** o jogo espera o cliente confirmar; no JNPC, `hasChangedDimension()` é chamado no `PlayerChangedDimensionEvent`.
- **Dano:** `LivingDamageEvent.Pre` ainda permite zerar o dano antes da absorção e da vida; um totem nunca é gasto.
- **Vila:** `ServerLevel.isVillage` só conta pontos **ocupados** por aldeões (um sino sozinho não é vila). O Mau Presságio vira Presságio de Raid em `BadOmenMobEffect.applyEffectTick`; `MobEffectEvent.Applicable` com `DO_NOT_APPLY` é a rede de segurança.

### Decisões novas (para o usuário levar ao `DESIGN.md`)

- `debug` também é palavra reservada do comando (`debug walk`, `debug restart`).
- Armas com 10 ou menos de durabilidade restante não são usadas (para não quebrarem).
- Encurralado = pillager a até 6 blocos por 2 s seguidos durante a fuga → 10 s de luta.
- As áreas evitadas por causa de pillagers ficam só na memória (somem num reinício).
- Caso raro: se o JNPC for empurrado para dentro de uma vila com Mau Presságio, a rede de segurança recusa o Presságio de Raid e o jogo também tira o Mau Presságio.
- As chaves da viagem para casa (`home_walk_distance`, `nearby_player_distance`, `vanish_timeout`, `travel_speed`) ficaram na área `patrol`.
- Fome congelada até a Fase 3: o JNPC não gasta comida, mas também não regenera vida pela fome.
- As estatísticas do jogo (blocos andados, mobs mortos) contam para o jogador.
- O modo padrão da patrulha passou a ser **ativo** (`patrol.default_mode = ACTIVE`), decidido em 2026-12-05 depois do teste manual.

### Pendências conhecidas

- As da Fase 1 continuam (`/list` e sono contam o JNPC; chunks carregados em volta dele).
- Fome real, colheita, replantio e caça da patrulha ativa: Fase 3 (`TODO(fase3)`).
- **Vida baixa depois do golpe letal (achado no teste manual):** o JNPC chega em casa com a vida que tinha (ex.: 1/3 de coração) e não se cura, porque a fome está congelada. Abaixo de `follow.retreat_health` ele só recua, então parece "passivo" e o próximo golpe o manda para casa de novo. Decidido em 2026-12-05: fica assim até a Fase 3, quando a fome real trouxer a regeneração.
- Risco, morte de verdade e simulação longe completa: Fase 4 (`TODO(fase4)`).
- **Phantoms (pedido do usuário em 2026-12-05):** acordado, o JNPC soma o "tempo sem dormir" do jogador (estatística `TIME_SINCE_REST`, dentro do `doTick()`); depois de 3 dias sem dormir, Phantoms podem aparecer para ele. Mantido por enquanto; a regra deve mudar no futuro (proposto: Fase 5, `TODO(fase5)` em `JnpcPlayer`). O NeoForge tem o evento `PlayerSpawnPhantomsEvent`, que permite isso sem mixin.
- Mochilas e compatibilidade com mods do ATM: Fase 5.

### Próximo passo: Fase 3 em NeoForge

Investigar antes de codar: fome real (`FoodData` e ordem de consumo), quebra de blocos pelo caminho do jogador (`ServerPlayerGameMode.destroyBlock`), capabilities de itens do NeoForge para o Baú de Expedição (`Capabilities.Item.BLOCK`?), checagem de permissão ao abrir o baú, bolsa de expedição, `minerar`/`coletar` por tag, colheita, replantio e caça. Depois, plano curto e esperar a confirmação.

---

## Fase 1 em NeoForge: concluída (2026-12-05)

Branch `neoforge`, um commit por etapa: projeto do MDK → ficha e lista salva → jogador falso e gerente → mixins, access transformer e canal obrigatório → comandos → documentação.

### Testes automáticos feitos (servidor com console por arquivo + clientes `runClientAlice`/`runClientBob`)

| Critério | Resultado |
|---|---|
| Logout gera JNPC com estado idêntico | OK: 5 diamantes, peitoral de ferro, nível 23 e posição iguais (`/data get entity`) |
| Login remove o JNPC e devolve o estado (posição incluída) | OK: "You logged in from another location" → "state restored from their JNPC"; inventário, XP e posição iguais |
| Reinício normal com JNPC ativo | OK: "saved for server shutdown" → "Restoring 1 JNPC(s)" |
| Crash (processo morto) com JNPC ativo | OK: o JNPC voltou no início seguinte |
| `/istillhere list` e `/istillhere clear <jogador>` | OK (nome sem diferença de maiúsculas; nome inexistente avisa) |
| Limite de jogadores | OK: com `max-players=1` e um JNPC ativo, o Bob entrou ("2 of a max of 1") |
| Mensagens de entrada e saída do JNPC | OK: nenhuma no log (o jogador real continua anunciado) |
| Cliente com o mod passa na negociação de rede | OK (Alice e Bob entraram) |

**Fica com o usuário (manual):** skin e equipamento visíveis para outro jogador; JNPC fora do TAB; dois JNPCs ao mesmo tempo; entra e sai rápido (login no meio da criação); cliente **sem** o mod (ou vanilla) sendo recusado.

### Achados técnicos da 26.1.2 / NeoForge (conferidos nos fontes)

- **Ordem do logout:** `PlayerEvent.PlayerLoggedOutEvent` dispara no começo de `PlayerList.remove`, antes de gravar o `.dat` e de tirar o jogador da lista, na thread principal. Continua valendo criar o JNPC no tick seguinte (`ServerTickEvent.Post`).
- **Conexão falsa:** o NeoForge confere todo pacote de mod em `NetworkRegistry.checkPacket`, que lê `connection.channel()`. Solução sem mixin: `new EmbeddedChannel(connection)` (como `GameTestHelper`) + `NetworkRegistry.configureMockConnection(connection)`. O `send` continua descartando tudo.
- **Criação do JNPC:** igual ao login da 26.1.2 (`PrepareSpawnTask`), incluindo o evento `PlayerEvent.LoadFromFile` depois do `load`. `CommonListenerCookie` ganhou o campo `ConnectionType` (usado `NEOFORGE`).
- **SavedData:** armazenamento do servidor (`server.getDataStorage()`), id é `Identifier`; arquivo `world/data/i_still_here/jnpcs.dat`. `DataFixTypes` nulo é aceito oficialmente pelo NeoForge.
- **Mixins:** TAB, limite e mensagens continuam precisando de mixin (sem evento equivalente). O accessor do login virou **access transformer**. MixinExtras 0.5.5 vem com o NeoForge.
- **Cliente obrigatório:** um pacote de rede não opcional (`ModNetwork`) faz a negociação recusar clientes sem o mod.
- **stdin do servidor de teste:** o ModDevGradle não repassa o teclado ao jogo; o `build.gradle` liga `standardInput = System.in` no `runServer`.
- **`hasClientLoaded()`:** na 26.1.2 o servidor espera o cliente avisar que carregou; no JNPC isso nunca acontece. Hoje só afeta o tratamento de pacotes e a invulnerabilidade (já sobrescrita). **Conferir na Fase 2**, quando o JNPC passar a se mexer (`doTick`).

### Pendências conhecidas (herdadas da versão Fabric, a reconferir)

- `/list` do vanilla e o sono contam o JNPC (Fase 5).
- `PlayerList.removeAll()` percorre a lista por índice e pode pular um JNPC no desligamento com jogador real online (sem perda: o `saveAll()` já gravou).
- O JNPC mantém chunks carregados em volta dele (distância 2) até a simulação preguiçosa (Fase 4).

---

## Reconstruir o mod em NeoForge 26.1.2 (plano geral)

### Por que recomeçar

- Fabric e NeoForge são loaders diferentes: um mod de um não roda no outro. O Sinytra Connector (ponte Fabric → NeoForge) existe, mas não é recomendado para este mod, que mexe a fundo no jogador, na conexão e no salvamento.
- A versão do jogo também muda (1.21.11 → 26.1.2), e a Mojang mudou coisas por dentro, principalmente no jogador e na rede.

### Como fazer

1. **Branch novo `neoforge`**, criado a partir do `master`. O código Fabric fica preservado na tag `v0.3.0-mc1.21.11` e no `master`. Quando o NeoForge alcançar a Fase 3, o `neoforge` vira o branch principal.
2. **Projeto novo a partir do MDK oficial** (https://github.com/NeoForgeMDKs/MDK-26.1.2-ModDevGradle; conferido em 2026-12-04: `minecraft_version=26.1.2`, `neo_version=26.1.2.130`). Mod id `i_still_here`, pacote `dev.istillhere`, cliente e servidor obrigatórios. No branch `neoforge`, o código e o build da Fabric são substituídos; os documentos (`*.md`) continuam.
3. **Refazer as fases na ordem 1, 2, 3**, com os mesmos critérios de aceite (registrados neste arquivo, mais abaixo) e um plano curto aprovado pelo usuário antes de cada fase.
4. Para cada parte: ler a versão Fabric (tag) como referência de lógica, conferir as classes nos fontes da 26.1.2 e na documentação do NeoForge e reescrever. **Não copiar chamadas de API sem conferir.**
5. Ao fim de cada fase: atualizar `GUIA_DO_CODIGO.md`, `README.md` (hoje ainda descreve Fabric 1.21.11) e este arquivo.

### O que se aproveita

- Todo o design e as decisões (`DESIGN.md`, decisões das Fases 1 a 3 neste arquivo).
- A lógica de jogo: jogador falso com conexão falsa; estado viajando pelo `playerdata/<uuid>.dat`; remoção pelo caminho vanilla do "logado de outro lugar"; livro e parser de tarefas; cérebro, mob fantasma para o caminho, patrulha, seguir, viagem para casa; fome; bolsa e entrega no login; quebra de blocos pelo caminho normal; árvores naturais; Baú de Expedição.
- Os arquivos de dados (receita, tags, traduções, apelidos `jnpc_targets`), conferindo o formato na 26.1.2.
- As lições técnicas (seção no fim deste arquivo), que precisam ser **conferidas de novo** no NeoForge (ex.: a ordem do logout e o problema do TAB podem ser diferentes).

### O que muda (conferir cada item na documentação)

| Fabric (código antigo) | NeoForge |
|---|---|
| `fabric.mod.json`, Loom | `neoforge.mods.toml`, ModDevGradle |
| `ModInitializer` | Classe com `@Mod` |
| `ServerLifecycleEvents`, `ServerTickEvents`, `ServerPlayConnectionEvents`, `ServerEntityWorldChangeEvents` | Eventos do servidor, do tick e do jogador no `NeoForge.EVENT_BUS` |
| `UseBlockCallback` com fase "late", `PlayerBlockBreakEvents` | Eventos de interação e de quebra de bloco do NeoForge, com prioridade |
| `CommandRegistrationCallback`, `ResourceLoader` | Eventos de registro de comandos e de recarga de dados |
| Data Attachments (livro entregue, bolsa, avisos) | Data attachments do NeoForge |
| Transfer API (`ItemStorage.SIDED`, `Transaction`) | Capabilities de itens |
| `SavedDataType` com `DataFixTypes` nulo (tratado pela Fabric) | Conferir como o NeoForge trata |
| Tags de convenção `c:` da Fabric | Tags `c:` também existem no NeoForge; conferir os nomes |
| Mixins (TAB, login, mensagens, livro, drops, pegar itens, conquistas) | Primeiro procurar evento do NeoForge (ex.: pegar itens, drops); mixin só se não houver |

### Primeira conversa da reconstrução (Fase 1 em NeoForge, já feita)

Investigar antes de codar e responder ao usuário: o MDK (Java, Gradle, tarefas de execução, onde ficam os fontes), os eventos de logout, login e tick do NeoForge e em que ordem disparam, se o jogador falso da Fase 1 ainda funciona igual na 26.1.2 (`ServerPlayer`, `Connection`, `PlayerList.placeNewPlayer`, leitura do `.dat`) e quais mixins ainda são necessários. Depois, plano curto e esperar a confirmação.

---

## Estado da versão Fabric 1.21.11 (referência, tag `v0.3.0-mc1.21.11`)

**Fase 1 (MVP) concluída e testada.**

| Item | Como foi verificado |
|---|---|
| Logout gera JNPC com estado idêntico | Teste automatizado: `runClient` com `--quickPlayMultiplayer`, depois derrubar o processo do cliente |
| Login remove o JNPC e devolve o estado (posição incluída) | Teste automatizado |
| Reinício normal com JNPC ativo | Teste automatizado |
| Crash (processo morto) com JNPC ativo | Teste automatizado |
| `/istillhere list` e `/istillhere clear <jogador>` | Teste automatizado |
| Visual (skin, equipamento, fora do TAB), dois JNPCs e entra-e-sai rápido | Testes manuais do usuário |

Os mesmos testes valem como critérios de aceite da Fase 1 em NeoForge.

---

## Fase 3: concluída (2026-12-04)

Todas as 6 etapas feitas, uma por commit, cada uma testada com servidor + cliente (resultados abaixo, no plano). As decisões novas que surgiram durante a fase foram confirmadas pelo usuário e já estão no `DESIGN.md`. O `GUIA_DO_CODIGO.md` descreve os arquivos e os fluxos novos.

### Pendências para a Fase 4 (marcadas com `TODO(fase4)` no código)

- Baú de Expedição em outra dimensão ou a mais de `homeWalkDistance` blocos: hoje conta como falha de depósito. O `DESIGN.md` pede simular a caminhada, forçar o chunk e gerar um baú no login.
- Minerar e coletar só existem "ao vivo" (perto). A simulação longe, e como aplicar no mundo os blocos minerados, continua uma questão em aberto.
- O relógio do "sem comida" não é salvo; num reinício ele recomeça do zero.

### Limitações conhecidas (aceitas na Fase 3)

- Caules do Nether nunca contam como árvore natural (as "folhas" do Nether não têm a marca `persistent`).
- Armazenamento de outro mod sem tela conta como depósito recusado.
- Uma tarefa de minerar/coletar que recomeça depois de um depósito esquece os blocos recusados e zera o contador do `/istillhere list`.
- Depois de cortar uma árvore alta, o JNPC pode ficar em cima das folhas.

### Testes manuais que ficaram com o usuário

- Shift + botão direito com o livro: baú, barril, baú trancado, livro sem jogador, livro de outro jogador, bloco que não guarda itens.
- Proteção do spawn com um jogador que não é OP; mods de claim; mods tipo Tree Capitator.
- Outro jogador tentando abrir o baú de sobra antes do jogador, e tentando quebrá-lo.

---

## Fase 3: decisões, investigação e plano (2026-12-04)

Decisões respondidas pelo usuário no formulário `Fase3_Questoes.docx` e confirmadas na conversa. **Plano aprovado: pode começar pela etapa 1.**

### Decisões da Fase 3 (confirmadas pelo usuário)

**Fome**
1. Custo-base por minuto, além dos gastos normais do jogo: minerar e coletar, 1 ponto de fome a cada 1,5 min; patrulhar e seguir, 1 ponto a cada 4 min. Configurável pelo host, **com o arquivo de config comentado** para edições futuras.
2. Comer assim que a comida couber inteira na barra (sem desperdício), da que enche menos para a que enche mais.
3. Tag de comidas que o JNPC nunca come (datapack): maçã dourada, maçã dourada encantada, fruta do coro, carne podre, olho de aranha, baiacu, ensopado suspeito.
4. "Sem comida" = nenhuma comida no inventário e fome ≤ 6. A fome nunca desce abaixo de 6.
5. Sem comida: patrulha em volta da base por 10 min (configurável, comentado), só andando. Depois **fica 2 min parado e desloga de vez** (o JNPC sai do mundo e a ficha é apagada; o jogador volta onde o JNPC estava). Ao sair, o JNPC fala **só no chat** (para quem estiver online) uma mensagem dramática sobre a fome, sorteada de uma lista.
   - **Muda o DESIGN.md:** a opção B ("desloga de vez") volta, depois da opção A.

**Bolsa de expedição**
6. Guardada num attachment persistente no `.dat` do jogador (gravada junto com o inventário).
7. 27 espaços (configurável, comentado).
8. O que sobrar quando o jogador loga vai para o inventário dele. O que não couber vai para um **baú de sobra**:
   - gerado no bloco livre mais próximo, num raio de 5 blocos;
   - **só o jogador abre na primeira vez; depois disso, qualquer um**;
   - some (sem dropar o bloco) só quando for fechado vazio; com itens dentro, continua lá. Nenhum item se perde.
   - sem bloco livre no raio: a sobra cai aos pés do jogador (padrão do Claude; confirmar se surgir dúvida).
9. XP dos minérios guardado na bolsa e entregue ao jogador no login.

**Baús**
10. Bolsa e Baú de Expedição cheios, baú destruído ou depósito recusado: o JNPC passa para a próxima tarefa. Baú duplo construído fica para a Fase 5.
11. O baú escolhido fica gravado no livro. Só o jogador escolhe; livro sem jogador passa a ser de quem escolheu.
12. Vale qualquer armazenamento que a Transfer API reconhece (baú, barril, baús de outros mods).
13. Depósito recusado (tranca, claim): aviso no chat no próximo login do jogador.

**Tarefas novas**
14. `minerar <alvo> [raio]` e `coletar <alvo> [raio]` (inglês: `mine`, `collect`), centro na base.
15. Alvo: apelido (minérios, carvão, ferro, madeira, carvalho...) num arquivo de dados que liga apelido a tag, ou tag direta (`#c:ores/iron`).
16. Sem túneis: só blocos-alvo alcançáveis andando (superfície e cavernas).
17. Árvores: troncos ao alcance, sem replantar, e **só de árvores naturais**:
   - não quebrar troncos de construções nem "árvores feitas à mão";
   - abordagem técnica: o tronco precisa estar ligado a folhas naturais (folhas com `persistent=false`; folhas colocadas por jogador têm `persistent=true`);
   - compatibilidade com mods tipo "Tree Capitator" (cortam a árvore inteira) e com mods em que é preciso golpear várias vezes: o JNPC quebra pelo caminho normal e confere se o bloco ainda existe antes de seguir. Teste com esses mods fica com o usuário.
18. Usa a melhor ferramenta do inventário para cada bloco; sem ferramenta adequada, a tarefa não começa. Troncos e **terra e suas variantes** podem ser quebrados com a mão.
19. Para de usar a ferramenta com durabilidade ≤ 10 (configurável).
20. Comandos de teste (só operadores), em `/istillhere debug`:
   - `hunger <jogador> <valor>`: muda a fome do JNPC;
   - `speed <jogador> <fator>`: multiplica o gasto de fome e os tetos de tempo;
   - `bag <jogador>`: lista bolsa, XP guardado e Baú de Expedição, e deposita na hora;
   - `starve`, `depositfail`, `overflow <jogador>`: forçam a saída por fome, uma recusa de depósito e o baú de sobra.

**Config comentada:** o `config/i_still_here.json` passa a ser escrito com um comentário (`//`) acima de cada chave. O Gson no modo tolerante (lenient) lê comentários; o mod reescreve o arquivo comentado ao criar os padrões.

### Achados técnicos (fontes da 1.21.11 e Fabric API 0.141.7)

**Quebrar blocos**
- Caminho normal: `ServerPlayerGameMode.handleBlockBreakAction(pos, START_DESTROY_BLOCK / STOP_DESTROY_BLOCK, direção, level.getMaxY(), 0)`, como o Carpet.
  - Confere sozinho: alcance (`isWithinBlockInteractionRange(pos, 1.0)`), `mayInteract` (proteção do spawn, borda), `blockActionRestricted` (aventura) e `canDestroyBlock`.
  - `destroyBlock` dispara `PlayerBlockBreakEvents.BEFORE/AFTER/CANCELED` da Fabric (mods de claim e log).
- Progresso: `blockState.getDestroyProgress(player, level, pos)` por tick; STOP com progresso ≥ 0,7 quebra. O JNPC precisa estar no chão (no ar é 5x mais lento) e é mais lento debaixo d'água.
- Desgaste real: `ItemStack.mineBlock`. Ferramenta certa: `player.hasCorrectToolForDrops(state)`; velocidade: `player.getDestroySpeed(state)`.
- Trocar a ferramenta: `Inventory.setSelectedSlot` (só hotbar; para itens fora da hotbar, trocar de lugar dentro do inventário).

**Drops e XP**
- `Block.playerDestroy` → `dropResources(state, level, pos, be, player, tool)` (loot table com a ferramenta: Fortuna e Toque Suave funcionam) → `popResource` (item no chão) e `spawnAfterBreak` → `popExperience` → `ExperienceOrb.award`.
- **Sem evento da Fabric para capturar drops.** Mixins em `Block.popResource(Level, Supplier, ItemStack)` (privado estático) e em `Block.popExperience`, ativos só enquanto um JNPC está quebrando (variável "quem está quebrando agora"). O item vai direto para a bolsa e não aparece no mundo.

**Baú de Expedição**
- `ItemStorage.SIDED.find(level, pos, null)`: qualquer inventário (baú duplo já vem combinado). Inserção com `Transaction` + `StorageUtil` (tudo ou nada).
- Seleção: `UseBlockCallback` (Fabric), registrado numa fase posterior para que mods de claim possam recusar antes; mais `mayInteract` e `BaseContainerBlockEntity.canOpen` (tranca). O ouvinte ignora JNPCs.
- Depósito pelo caminho normal: o JNPC abre o baú com `gameMode.useItemOn` (dispara `UseBlockCallback`, tranca, baú bloqueado em cima); se `containerMenu` mudou, tem permissão: insere pela Transfer API e fecha (`closeContainer`).
- **Não forçar gravações avulsas** no depósito: a bolsa (`.dat`) e o baú (chunk) são gravados juntos na gravação automática; num crash os dois voltam ao mesmo ponto.

**Fome**
- `FoodData` normal no lugar de `FrozenFoodData`. Andar só gasta fome via `checkMovementStatistics`, chamado pelo pacote de movimento do cliente: o JNPC não gasta sozinho, por isso o custo-base por tarefa.
- Comer: `ItemStack.finishUsingItem(level, jnpc)` (aplica `FoodProperties` e efeitos). Nutrição em `DataComponents.FOOD`.

**Tags úteis:** `c:ores`, `c:ores/coal`... (`ConventionalBlockTags`), `minecraft:logs` (`BlockTags.LOGS`).

### Plano da Fase 3 (um commit por etapa)

**Etapa 1 concluída (commit 5cdc04c).** Testado com servidor + cliente: come o pão antes do bife e pula maçã dourada e carne podre; fome 6 sem comida → "sem comida"; com `debug speed 120` patrulhou 5 s, parou 1 s, falou no chat e saiu; no login a Alice tinha fome 6, maçã dourada e carne podre; com o efeito Fome no máximo, a saturação foi a 0 e a fome ficou em 6 (piso). Config regravada com comentários e lida de novo sem erro. O ritmo natural (4 min por ponto) não foi cronometrado em tempo real.
Observação: o relógio do "sem comida" não é salvo; num reinício ele recomeça do zero.

**Etapa 2 concluída (commit f7bd56c).** Testado com servidor + cliente: `debug overflow` num jogador real criou o baú de sobra com 27 pilhas; ao esvaziar, o baú sumiu sozinho (virou ar) e saiu da lista. Bolsa do JNPC cheia (27 pilhas, 1728 itens, 50 de XP) sobreviveu a um desligamento e reinício; no login, com o inventário cheio, as 27 pilhas foram para um baú de sobra e o XP subiu de nível 8 para 10.
**Ainda não testado:** a captura dos drops pelo mixin (depende da quebra de blocos, etapa 3). **Teste manual do usuário:** outro jogador tentando abrir o baú de sobra antes do jogador (deve ser recusado) e qualquer jogador tentando quebrá-lo (deve ser impedido).

**Etapa 3 concluída (commit c14e7f0).** Testado com `debug break` num JNPC: minério de carvão com picareta Fortuna III deu 2 carvões e 2 de XP direto na bolsa (confirma a captura do mixin da etapa 2); tronco de carvalho e terra quebrados com a mão (sem machado); pedra deu pedregulho; com machado de ferro no inventário, o JNPC escolheu o machado para o tronco (quebra mais rápida, durabilidade gasta 1). Picareta com 10 de durabilidade restante foi recusada; com 11, quebrou e parou em 10. Em modo aventura a quebra foi recusada e o bloco ficou intacto (mesmo caminho que bloqueia claims e proteção de spawn).
**Teste manual do usuário:** proteção de spawn com um jogador que não é op (ops ignoram a proteção).

**Etapa 4 concluída (commit 50dda34).** Testado com servidor + cliente num campo de teste (base da Alice movida para 180 63 -120):
- `minerar carvao 16`: quebrou os 2 carvões expostos (2 carvões na bolsa); o carvão enterrado e o carvão encostado em lava ficaram intactos; sem mais nada ao alcance, passou para a linha seguinte.
- `coletar madeira 16`: cortou a árvore natural (carvalho de `place feature`) e um pinheiro natural do mundo (27 troncos, todos na bolsa); a "árvore" de troncos com folhas `persistent=true` ficou de pé. Machado e picareta gastaram durabilidade de verdade.
- Livro com `minerar xyz`, `minerar #c:ore/iron` (tag inexistente), `minerar pedra 99` e `coletar terra 2`: as duas primeiras foram descartadas, o raio 99 virou 32; sem picareta, `minerar pedra` não começou e o JNPC passou para `coletar terra`.
- Em modo aventura, `coletar terra 2` não quebrou nada e terminou sozinha.
- Em sobrevivência, `coletar terra 2` quebrou com a mão; servidor desligado no meio (24 terras) e religado: a tarefa continuou e terminou com exatamente 25 terras na bolsa para os 25 blocos do campo (nada duplicado nem perdido).

Decisões tomadas pelo Claude nesta etapa (confirmar com o usuário):
- Minerar e coletar **terminam sozinhas** quando não há mais nada ao alcance, quando a bolsa enche (até a etapa 5) ou quando acabam as ferramentas; o JNPC passa para a linha seguinte.
- A área é um **cubo** com o raio da tarefa em volta da base (também para cima e para baixo). Config nova: `defaultGatherRadius` 16 e `maxGatherRadius` 32.
- Bloco "alcançável" = tem uma face aberta (sem colisão e sem líquido) e o JNPC o vê dali (raycast), como um jogador. Blocos encostados em lava são ignorados.
- Apelidos sem acento e sem diferença de maiúsculas (`carvao` = `Carvão`); arquivo em `data/<namespace>/jnpc_targets/*.json` (o host acrescenta apelidos por datapack).
- Troncos do Nether (caules) nunca contam como árvore natural: as "folhas" do Nether (blocos de verruga) não têm a marca `persistent`.

**Teste manual do usuário:** mods tipo Tree Capitator e mods de claim com `coletar madeira`; o JNPC às vezes fica em cima das folhas de uma árvore alta depois de cortar o tronco (anda por cima delas como um jogador).

**Etapa 5 concluída (commit 69ff1eb).** Testado com servidor + cliente, com `bagSlots` reduzido a 2 só no teste (o baú gravado no livro por comando, porque o clique com Shift precisa de alguém jogando):
- `minerar minerios 8` com 5 minérios diferentes e um barril como Baú de Expedição: a bolsa encheu duas vezes no meio; nas duas o JNPC guardou tudo no barril e voltou à mesma tarefa; no fim guardou o resto. O barril ficou com os 5 tipos de item; o XP continuou na bolsa.
- Falhas, cada uma com o aviso certo no log: `debug depositfail` (falha forçada), baú trancado (componente `lock`), baú destruído e baú cheio (128 itens ficaram na bolsa). Em todas a bolsa ficou intacta.
- No login seguinte, a Alice recebeu no chat os 4 avisos ("Seu personagem não conseguiu guardar a bolsa no Baú de Expedição...") e a bolsa (128 itens e 53 de XP).

Decisões tomadas pelo Claude nesta etapa (confirmar com o usuário):
- O JNPC leva a bolsa ao baú quando ela **enche** (depois volta à mesma tarefa) e **ao terminar** cada minerar/coletar (depois, a linha seguinte).
- Nesta fase ele só vai a pé até um baú na mesma dimensão e a até `homeWalkDistance` blocos; mais longe ou em outra dimensão conta como falha (TODO fase 4).
- Avisos no login valem para todas as falhas (cheio, destruído, recusado, inalcançável), não só para a recusa. Guardados no `.dat` do jogador (no máximo 10).
- O XP não vai para o baú: fica na bolsa até o login.
- Armazenamento de outro mod **sem tela** conta como recusado (a tela aberta é a prova de permissão).
- Na escolha, um baú trancado é sempre recusado, mesmo que o jogador tenha a chave (a mão está com o livro; o JNPC também não teria a chave).

**Teste manual do usuário:** Shift + botão direito com o livro num baú, num barril e num baú trancado; livro sem jogador (passa a ser de quem escolheu); livro de outro jogador (recusado); clique com o livro num bloco que não guarda itens (só uma dica na barra); mods de claim.

1. **Fome real:** `FoodData` normal, custo por tarefa, ordem de consumo, tag de exclusão, piso de 6, patrulha sem comida (10 min) → parado 2 min → sai de vez com mensagem dramática; config comentada.
2. **Bolsa de expedição:** attachment no `.dat`, mixins de captura de drops e XP, entrega no login com baú de sobra.
3. **Quebrar blocos:** quebra pelo caminho normal, escolha da ferramenta, limite de durabilidade, braço balançando.
4. **Minerar e coletar:** leitura no livro, arquivo de apelidos, busca de blocos alcançáveis, árvores naturais, comportamento no cérebro.
5. **Baú de Expedição:** seleção com o livro, depósito abrindo o baú pela Transfer API, cheio ou recusado → próxima tarefa, aviso no login.
6. **Fechamento:** `/istillhere list` com fome e bolsa, comandos `debug`, comentários, `GUIA_DO_CODIGO.md`, `DESIGN.md` e testes.

### Critérios de aceite

1. `minerar carvão 16` quebra minérios de carvão alcançáveis perto da base com a picareta do jogador; com Fortuna o drop aumenta; nada cai no chão, tudo vai para a bolsa.
2. `coletar madeira` corta troncos de árvores naturais e ignora troncos de construções.
3. A ferramenta gasta durabilidade de verdade e é poupada no limite.
4. Na proteção do spawn o JNPC não quebra nada (mods de claim: teste do usuário).
5. Shift + botão direito com o livro seleciona baú e barril; baú trancado é recusado; o JNPC deposita; tudo cheio → próxima tarefa.
6. A fome cai no ritmo configurado; ele come na ordem certa e nunca os itens excluídos; sem comida, patrulha 10 min, para 2 min, fala no chat e sai.
7. Ao logar, o jogador tem o inventário original menos a comida e o desgaste, mais a sobra da bolsa e o XP; o que não couber vai para o baú de sobra (só o jogador abre primeiro; some quando esvaziado).
8. Crash no meio da mineração e reinício não duplicam nem perdem itens; Fases 1 e 2 continuam funcionando.
9. `./gradlew build` passa; tudo comentado em português.

---

## Fase 2: concluída (2026-12-04)

Commits da Fase 2: física e fome congelada → livro → cérebro (tarefas, caminho, patrulhar, seguir, viagem) → config e `/istillhere list` → documentação.

### Testes automáticos feitos (servidor com console por arquivo + dois clientes com `--quickPlayMultiplayer`)

| Critério | Resultado |
|---|---|
| 1. Livro entregue no primeiro login e não de novo | OK (log "Gave the To Do List book" uma vez por jogador) |
| 1. Receita de reposição | Carregada (`/recipe give` desbloqueou `i_still_here:to_do_list`); craft na grade não testado |
| 2. `patrulhar 8` em volta da base | OK: 18 amostras, distância máxima 8,6 blocos (arredondamento da posição de pé) |
| 3. `seguir Bob`, inclusive pelo portal do Nether | OK: foi até o portal, esperou e apareceu no Nether seguindo o Bob |
| 4. Desistir: `/tp` longe e ida ao End | OK: Bob recebeu "<Alice> Estou voltando para casa." e "<Alice> Não posso ir para lá." |
| 4. Viagem para casa e retomada | OK: sumiu sem ninguém perto, reapareceu na base e seguiu a próxima linha (`patrulhar 8`) |
| 5. Estado do jogador | OK: fome 17, XP 23 e inventário idênticos após patrulha, Nether, viagem e reinício; posição = JNPC, ou a base se viajando |
| 6. Reinício com JNPC ativo e com JNPC viajando | OK: retoma a mesma linha do livro; viajando, só reaparece na hora de chegada |
| 6. Fichas da Fase 1 | OK: abriram sem erro (campos novos opcionais) |

**Não testado automaticamente (fica com o usuário):** editar o livro na tela (aviso de erros e marca do jogador), craftar o livro na grade, ver o JNPC andando (animação, pulo), âncora no Nether, entra-e-sai rápido com JNPC ativo.

### Decisões tomadas durante a Fase 2 (já no DESIGN.md)

- Linha com erro no livro: avisada e ignorada; raio opcional (16), acima do máximo (64) é reduzido.
- Prioridade: tarefa que não pode começar passa para a próxima; "seguir" só começa com o alvo a até 48 blocos; abandonada não volta até relogar.
- Patrulha longe da base (outra dimensão ou mais de 64 blocos): viagem para casa.
- Sumir: "perto" = 48 blocos; após 60 s some mesmo assim.
- O JNPC não pega itens, XP nem flechas do chão (mixin `PlayerMixin`).
- O JNPC não ganha conquistas em nome do jogador (mixin `PlayerAdvancementsMixin`).

### Pendências novas da Fase 2

- **Conquistas: resolvido.** O JNPC não ganha conquistas (mixin `PlayerAdvancementsMixin`, testado: conquista dada ao JNPC pelo console não foi gravada). Observação: o `/advancement grant` no JNPC ainda responde "Granted", porque o comando conta antes de o jogo aplicar. As **estatísticas** (tempo de jogo, distância andada) continuam somando para o jogador; decidir na Fase 5 se isso incomoda.
- **Desligamento com jogador real e JNPC:** `PlayerList.removeAll()` percorre a lista por índice e pode pular o JNPC (a lista encolhe quando o jogador real sai). Sem perda: o jogo já gravou todos com `saveAll()` antes, e a ficha fica na lista. Só falta a linha "saved for server shutdown" no log.
- **Portas:** o JNPC não abre portas (decidido para a Fase 2).
- **Seguir:** o JNPC às vezes contorna obstáculos com um desvio de alguns blocos (o caminho do mob fantasma).
- **Viagem curta:** se a base estiver a poucos blocos mas o JNPC precisar viajar (ex.: outra dimensão), a viagem dura o mínimo de 1 s.

---

## Fase 2: investigação (histórico)

Tudo abaixo foi conferido nos fontes decompilados da 1.21.11 e da Fabric API 0.141.7 antes de codar.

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
- Componentes usados: `DataComponents.WRITABLE_BOOK_CONTENT` (livro editável) e `WRITTEN_BOOK_CONTENT` (assinado). A marca do jogador vai em `DataComponents.CUSTOM_DATA`; o nome em `CUSTOM_NAME`.
- **As tarefas valem pelo livro no inventário no logout.** O JNPC nasce com o inventário e lê o próprio livro; não há armazenamento extra.
  - Livro com jogador diferente: ignorado.
  - Sem livro: JNPC parado, como na Fase 1.
- **Jogador:** gravado na primeira edição feita pelo jogador.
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
2. **Livro:** entrega no primeiro login (attachment), nome e marca do jogador, receita no datapack com tag de carnes, mixin de edição com validação e erros no chat.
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
5. **Estado do jogador:** volta com inventário, XP e fome idênticos; a posição é a do JNPC, ou a base se ele estava viajando.
6. **Fase 1 intacta:** reinício, crash e entra-e-sai rápido continuam funcionando, inclusive com JNPC viajando.
7. **Build e documentação:** `./gradlew build` passa, commits pequenos, tudo comentado e `GUIA_DO_CODIGO.md` atualizado.

---

## Decisões da Fase 2 (confirmadas pelo usuário)

Todas registradas no `DESIGN.md` (seções "Livro To Do List" e "Regras de patrulha e seguir").

1. Livro: Livro e Pena comum com nome e marca escondida (UUID do jogador).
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
- **JNPC sem tarefa sob ataque em casa:** no teste da etapa 8, à noite, dois esqueletos perto da base atiravam no JNPC parado (sem tarefa); cada golpe fatal era anulado, ele "viajava para casa" (0 blocos) e voltava no mesmo lugar, num laço até o dia. Até a Fase 4 a regra é essa (dano fatal anulado + viagem para casa); a Fase 4 (morte e risco) deve resolver. Avaliar se o JNPC parado deveria ao menos se defender.
- **Pequenos itens:** `LICENSE` (CC0 do template), ícone do template e pacote provisório `dev.istillhere`; o usuário decide.

---

## Lições técnicas da Fase 1 (não esquecer)

- **Ordem do logout:** a Fabric dispara `ServerPlayConnectionEvents.DISCONNECT` **antes** de o jogo salvar o `.dat` e tirar o jogador da lista, às vezes fora da thread principal. Por isso o JNPC é criado no tick seguinte, depois que o jogador real sumiu (`JnpcManager.onServerTick`).
- **Estado do jogador:** nunca copiar à mão. O JNPC lê e grava `playerdata/<uuid>.dat`; o login vanilla com "logado de outro lugar" faz a troca.
- **TAB:** na 1.21.11, `allowsListing()` não esconde do TAB (só da lista de servidores). O campo `listed` do `ClientboundPlayerInfoUpdatePacket` é sempre `true`; por isso existe um mixin.
- **Saved data:** `SavedDataType` com `DataFixTypes` nulo funciona porque a Fabric API trata esse caso.
- **Conexão falsa:** sem canal de rede, a `Connection` original nunca termina a desconexão; a `JnpcConnection.handleDisconnection` faz a limpeza direto.
