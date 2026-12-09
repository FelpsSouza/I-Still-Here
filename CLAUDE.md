# I Still Here — contexto do projeto

Mod de Minecraft para multiplayer. Quando um jogador desloga, o personagem dele continua no mundo como NPC (o **JNPC**) e executa tarefas simples por um tempo limitado: coletar recursos, minerar, patrulhar ou seguir um jogador.

**Fonte da verdade do design: `DESIGN.md`** (na raiz do repositório). Se este arquivo e o `DESIGN.md` divergirem, o `DESIGN.md` vence. Se algo estiver ambíguo ou contraditório, pergunte ao usuário em vez de decidir sozinho.

## Stack e decisões fixas

- **Minecraft 26.1.2, loader NeoForge.** O mod é para o modpack **All The Mods** (ATM), que roda em NeoForge 26.1.2. Compatibilidade com os mods do ATM é um objetivo do projeto.
- **Histórico:** as Fases 1 a 3 foram feitas em **Fabric na Minecraft 1.21.11** (erro de versão e de loader, descoberto depois). Esse código está preservado na tag `v0.3.0-mc1.21.11` e serve de **referência de lógica**, não de API. O projeto foi **reconstruído em NeoForge**, fase por fase (branches `neoforge`, `neoforge-fase2`, `neoforge-fase3`; ver `PROXIMOS_PASSOS.md`). A Fase 4 em diante é design novo (branches `neoforge-fase4` e `neoforge-fase5`).
- **Template oficial:** MDK do NeoForge para a 26.1.2 com ModDevGradle (https://github.com/NeoForgeMDKs/MDK-26.1.2-ModDevGradle). Valores conferidos em 2026-12-04: `minecraft_version=26.1.2`, `neo_version=26.1.2.130`. Use o que o MDK recomendar para Java, Gradle e plugins. Não assuma nada de memória: confirme na documentação (https://docs.neoforged.net) e nos fontes da 26.1.2.
- **A 26.1 vem sem nomes embaralhados:** o código usa os nomes oficiais da Mojang (os mesmos do código Fabric antigo, que já usava os mappings da Mojang). Mas a Mojang mudou coisas por dentro entre a 1.21.11 e a 26.1.2: confira cada classe e método nos fontes antes de usar.
- **Mod universal: cliente e servidor obrigatórios** (no `neoforge.mods.toml`, o mod é exigido nos dois lados). O núcleo roda no servidor. O código de cliente (GUIs, itens e blocos com visual próprio) só entra na Fase 7.
- **O JNPC é um jogador falso** (como no mod Carpet), não uma entidade customizada. Isso dá compatibilidade nativa com mods de lápide, claims e gamerules. O Carpet (https://github.com/gnembon/fabric-carpet, classe `EntityPlayerMPFake`) e o código Fabric da tag servem de referência de abordagem; escreva código próprio para NeoForge 26.1.2.
- Usuário do projeto **não é especialista em Java**: explique decisões em linguagem simples.

### Equivalências Fabric → NeoForge (ponto de partida; confirmar cada uma na documentação)

| No código Fabric antigo | No NeoForge |
|---|---|
| `fabric.mod.json` | `META-INF/neoforge.mods.toml` |
| Fabric Loom | ModDevGradle |
| Entrypoint `ModInitializer` | Classe com `@Mod` (construtor recebe o event bus do mod) |
| Eventos da Fabric API | Eventos do NeoForge (`NeoForge.EVENT_BUS` para o jogo, event bus do mod para o carregamento) |
| Fabric Data Attachments | Data attachments do NeoForge (`AttachmentType`) |
| Fabric Transfer API (inventários) | Capabilities de itens do NeoForge |
| Fases de evento (`addPhaseOrdering`) | Prioridade de evento (`EventPriority`) e `receiveCanceled` |
| Mixins | Continuam suportados (declarados no `neoforge.mods.toml`); use só sem alternativa |

## Glossário

- **JNPC**: o personagem do jogador deslogado, agindo como NPC.
- **To Do List**: livro entregue ao jogador no primeiro login; define as tarefas do JNPC. Reposição por crafting (pena + livro + carne de animal, grade 2x2).
- **Baú de Expedição**: baú (ou bloco de armazenamento) escolhido com Shift + botão direito segurando o livro. Só vale se o jogador já puder abri-lo normalmente (permissão checada na seleção e a cada depósito).
- **Bolsa de expedição**: itens que o JNPC coletou na sessão, separados do inventário original. A punição por falha recai só sobre ela.

## Princípios de arquitetura

- **Orientado a dados.** Nenhum ID de bloco ou item fixo no código: use tags, loot tables reais e config/datapack. Tudo que for percentual ou limite deve ser configurável pelo host do servidor.
- **Inventário pela API do loader** (capabilities de itens do NeoForge), nunca checando o tipo de bloco.
- **Blocos quebrados pelo caminho normal do jogador falso**, para respeitar mods de claim e de log.
- **Simulação preguiçosa:** perto de um jogador, o JNPC é uma entidade real com IA; longe, são só dados e o resultado é calculado pelo tempo decorrido quando o chunk carrega. Nunca puxar o JNPC para perto de um jogador.
- **Nunca duplicar nem perder itens, XP ou durabilidade** entre o JNPC e o jogador real, mesmo com crash, reinício do servidor ou logins rápidos.
- **Estado persistido em NBT** (dados salvos do mundo), para sobreviver a reinícios.
- Prefira eventos do NeoForge; use mixins só quando não houver alternativa e explique o motivo.

## Regras de design já decididas (resumo; detalhes no DESIGN.md)

- **Duração:** limitada pela comida do inventário (consumo da que enche menos para a que mais enche). Sem comida: patrulha os arredores da base por 10 min, fica 2 min parado e desloga de vez. Na patrulha ativa o JNPC já busca comida para o jogador, mas isso não prolonga o tempo offline.
- **Risco (Fase 4):** o perigo da área (monstros possíveis pelas regras de spawn do jogo: bioma, estrutura, luz, dia e noite; tag `jnpc_risk_ignored` tira chefes e o Warden) contra a armadura e a melhor arma do JNPC (espada ou arco, o que tomar menos dano). Lutas esperadas por hora (`risk.encounters_per_hour`). Área não olhada = "terras desconhecidas" (perigo sorteado pela dificuldade, recompensas em dobro). A expedição só falha com a morte do JNPC.
- **Morte do JNPC (Fase 4):** sem keepInventory e sem lápide, perde de 60% a 80% da bolsa (itens e XP) e os itens equipados perdem de 75% a 90% da durabilidade que resta. Com keepInventory, nada se perde, mas todo o inventário perde de 75% a 90% da durabilidade que resta e o XP da bolsa chega pela metade. **Com mod de lápide (Fase 5)**, o JNPC morre de verdade e o mod cria a lápide (sem keepInventory, tudo; com keepInventory, só a bolsa), com o mesmo desgaste e a metade do XP. Nunca quebra um item. O jogador não vê tela de morte: entra na base, com vida e fome cheias, e um aviso.
- **Baús:** 1 Baú de Expedição + 1 baú duplo que o JNPC pode construir.
- **Anti-farm (Fase 5):** -15% de desempenho a cada 3 h de sessão (piso 40%), eficiência de 70% + qualidade dos itens, desgaste 15% maior, 24 h de servidor ligado encerram a sessão (o JNPC sai com uma fala), limite de JNPCs (padrão 5) com fila. Sem restrição de itens raros: a sorte do jogador vale para o JNPC.
- **Presença (Fase 5):** quem sai no criativo ou espectador não vira JNPC; o JNPC não conta para o sono, não aparece no `/list` nem no menu de servidores, não gera Phantoms e não muda as estatísticas do jogo.
- **Combate (Fase 5):** preservar a vida vem primeiro. Autodefesa contra qualquer mob que o tem como alvo (jogadores fora); jogador que ataca: luta com 55% ou mais de chance, senão foge. Regras próprias para creeper, homem do Fim, piglins com ouro e monstros "de medo" por tag (`jnpc_flee_from`, `jnpc_avoid_gaze`, `jnpc_sprint_jump_from`). Tiro em parábola até 59 blocos. Detalhes no `DESIGN.md`.
- **Expedição (Fase 5):** `expedição <bioma|estrutura|desconhecida>`; só lugares que o jogador já pisou; viagem e trabalho pela conta longe.
- **Eventos:** raros, com cooldown. O primeiro é o Pedido de Socorro (só ao vivo, onde o JNPC já estaria).
- **Seguir:** `seguir <jogador>`. O JNPC defende o alvo (ataca mobs hostis que o machucam, sem copiar a IA do lobo), joga poções de arremesso benéficas e se afasta com vida baixa. Sem modo pacífico por enquanto.
- **Patrulha:** `patrulhar [raio] [pacifico ou ativo]`; sem a palavra de modo, vale o padrão da config (inicial: **ativo**). Pacífica só ataca em autodefesa e pode colher, replantar e cortar árvores. Ativa também caça animais fora de cercados e combate invasores, com ordem de prioridade (mais urgência para comida quando faminto).
- **Caçar:** `caçar [alvo] [raio]` (tag `i_still_here:jnpc_huntable`); intervalo entre animais gravado na ficha; animal que escapa 3 vezes é ignorado; a tarefa acaba quando não sobra animal do alvo. Linha `caçar` depois de patrulha pacífica é recusada.
- **Bolsa e baús (Fase 3):** baú recusado ou cheio → baús temporários ao lado do Baú de Expedição (máx. 3); sem solução, na patrulha, 15 min só patrulhando e depois sai com uma fala. Falas do JNPC em datapack (`jnpc_messages`).
- **Árvores e torre (Fase 3):** muda da espécie de folha mais quebrada; sem muda, não replanta; árvore 2x2 com menos de 4 mudas fica reservada. Para alcançar blocos altos o JNPC monta uma torre com blocos da bolsa (tag `jnpc_pillar_blocks`, até 8) e a desmonta depois.
- **Pillagers:** o JNPC foge deles (bruxa fora da lista) e só se defende se encurralado. Mau Presságio que o jogador já tinha continua correndo no JNPC até acabar; enquanto durar, o JNPC evita áreas de vila (sem raid offline).
- **Dano:** o JNPC leva dano normal; o golpe que o mataria é anulado e vira a morte do JNPC (regras acima). Com arco ou besta e munição, atira com o alvo a mais de 5 blocos e ninguém na linha de tiro; perto, espada.
- **Longe (Fase 4):** sem jogador real na distância de simulação do servidor, o JNPC sai do mundo e vira só dados; volta quando alguém chega perto (ou no fim previsto). O tempo longe é calculado por eventos: fome e comida, lutas esperadas, rendimento. Minerar/coletar e caçar longe são por **valor esperado** (nada é quebrado nem morto no mundo; sorteio das loot tables reais, com freio anti-farm `far.work_time_multiplier` e `far.hunt_interval_multiplier`). A colheita e as árvores da patrulha são feitas de verdade na volta ao mundo, aceleradas. O tempo com o servidor desligado não conta.
- **Viagem e baú longe (Fase 4):** a viagem para casa gasta fome de andar e tem risco depois de `far.travel_safe_minutes`; na mesma dimensão, um jogador perto do caminho encontra o JNPC, que termina a pé. Bolsa cheia longe → ida e volta ao Baú de Expedição (mesma dimensão), com a permissão pelo evento de clique; ao vivo, baú a mais de 64 blocos → viagem de depósito.
- **Configuração:** os valores dessas regras ficam no arquivo de config e podem ser ajustados por operadores com `/istillhere <área> <chave> [valor]` (forma curta `/ish`; áreas: `follow`, `potions`, `patrol`, `raids`, `hunger`, `gather`, `far`, `risk`, `balance`, `combat`, `hunt`, `expedition`, `radar`). `list` e `clear` são palavras reservadas do comando.
- **Mochilas de outros mods (Fase 5):** a mochila é um item; sem comida solta, o JNPC come de dentro de itens com inventário (também no Curios).

## Fases

As Fases 1 a 3 foram concluídas em Fabric 1.21.11 (2026-12-04, tag `v0.3.0-mc1.21.11`) e foram **refeitas em NeoForge 26.1.2** (concluídas em 2026-12-06), com os mesmos critérios de aceite (registrados em `PROXIMOS_PASSOS.md`). A Fase 4 foi concluída em NeoForge em 2026-12-06 e a Fase 5 em 2026-12-08 (branch `neoforge-fase5`).

1. MVP: JNPC aparece no logout e some no login (**concluída em NeoForge em 2026-12-05**, branch `neoforge`)
2. Livro To Do List: tarefas por texto, patrulhar (modos pacífico e ativo) e seguir (defesa do alvo e poções), fuga de pillagers (**concluída em NeoForge em 2026-12-05**, branch `neoforge-fase2`)
3. Coleta: minerar e coletar por tag, Baú de Expedição, fome, colheita, replantio e caça na patrulha ativa, tarefa caçar (**concluída em NeoForge em 2026-12-06**, branch `neoforge-fase3`)
4. Longe: simulação preguiçosa, risco, combate esperado, morte, rendimento por valor esperado, viagem e baú longe, arco e besta (**concluída em NeoForge em 2026-12-06**, branch `neoforge-fase4`; pendências em `PROXIMOS_PASSOS.md`)
5. Equilíbrio: anti-farm, configuração completa por área e compatibilidade com outros mods, inclusive mochilas (com foco nos mods do All The Mods), combate refinado e tarefa expedição (**concluída em NeoForge em 2026-12-08**, branch `neoforge-fase5`)
6. Eventos: Pedido de Socorro, aviso com fogos e chifre, Diário de Expedição (**próxima fase**)
7. Cliente: GUIs e materiais personalizados

## Ambiente de desenvolvimento (Windows)

- **Java 25** instalado em `C:\Program Files\Microsoft\jdk-25.0.5.103-hotspot` (o `java` do PATH é o 21). Confirme no MDK qual Java a 26.1.2 exige; se for o 25, defina `JAVA_HOME` para esse caminho antes de `./gradlew`.
- Pacote provisório: `dev.istillhere`; mod id `i_still_here` (o usuário pode trocar depois; ver `GUIA_DO_CODIGO.md`).
- **Código Fabric de referência:** fica na tag `v0.3.0-mc1.21.11`. Para lê-lo lado a lado sem trocar de branch: `git worktree add ../I-Still-Here-fabric v0.3.0-mc1.21.11` (pasta fora do repositório).
- **Fontes do jogo:** o ModDevGradle gera os fontes do Minecraft com os patches do NeoForge para a IDE; confirme no MDK e na documentação como acessá-los para leitura.
- **Pasta `run/`** (ignorada pelo git): EULA já aceita pelo usuário; `server.properties` com `online-mode=false` e `spawn-protection=0`. Confirme se o MDK usa a mesma pasta para cliente e servidor.
- **Teste automatizado possível** (era assim no Fabric; confirmar os nomes das tarefas e como passar argumentos no ModDevGradle): servidor com console por arquivo (`tail -f run/console-in.txt | ./gradlew runServer`, depois `echo "comando" >> run/console-in.txt`) e cliente que entra sozinho com `--username Alice --quickPlayMultiplayer localhost`. Derrubar o processo do cliente simula o logout. Testes visuais (skin, TAB, dois clientes) ficam com o usuário.

## Como trabalhar

- Responda ao usuário em **português**. Identificadores (classes, métodos, variáveis) e mensagens de commit em **inglês**. **Comentários e Javadoc em português** (ver a regra de código comentado abaixo).
- Antes de cada fase, apresente um **plano curto** e espere confirmação.
- **Não invente APIs.** Em dúvida, leia os fontes da 26.1.2 e a documentação do NeoForge.
- Implemente **só a fase atual**. O que ficar para depois vira `TODO(faseN)` no código.
- Commits pequenos, a cada etapa que funciona. `./gradlew build` precisa passar. O usuário faz o push sozinho.
- **Teste de verdade:** `runServer` + `runClient` com dois clientes de nomes diferentes, seguindo os critérios de aceite da fase.
- **Acompanhamento das fases:** no fechamento de cada fase, atualize a seção "Acompanhamento das fases: o que ficou para depois" do `DESIGN.md` (adiado, não testado, à espera de outra fase).
- Ao terminar, diga em linguagem simples: o que foi feito, como testar e o que ficou pendente. Se uma decisão nova surgir, avise o usuário para atualizar o `DESIGN.md`.

## Código comentado para estudo (regra obrigatória)

O usuário vai estudar o código e alterá-lo sem depender de IA. Por isso, **todo o código do mod deve ser comentado em português**:

- **Cabeçalho em cada arquivo:** qual é o papel dele no mod e como se conecta aos outros arquivos.
- **Javadoc em cada classe e método:** o que faz, o que recebe, o que devolve e quando é chamado.
- **Comentários nos trechos não óbvios**, explicando a intenção e o **porquê**, não só o quê. Evite comentários que repetem o código (`// soma 1`).
- **Conceitos novos explicados no primeiro uso:** evento, event bus, mixin, NBT, registro, tag, loot table, capability, attachment, jogador falso, etc., com uma explicação curta no ponto em que aparecem.
- **Valores fixos viram constantes nomeadas**, com um comentário dizendo de onde vêm e como mudá-los.
- **Armadilhas e ordem de execução:** comente o que pode dar errado, o que acontece em caso de erro e por que uma coisa precisa vir antes da outra.
- **`GUIA_DO_CODIGO.md` atualizado a cada fase:** lista de arquivos e pastas com a função de cada um, o fluxo principal (por exemplo, o que acontece do logout até o JNPC aparecer), onde mudar cada regra configurável e um mini glossário dos termos técnicos usados.
- **Revisão antes de fechar cada fase:** nenhum arquivo, classe ou método novo pode ficar sem comentário.

## Questões ainda em aberto

- Teto de sucesso do Pedido de Socorro.
- Vários JNPCs ao mesmo tempo: impacto no servidor.
- Revisar o modo pacífico do seguir (removido por enquanto).
- Blocos de fungo/verruga do Nether naturais e replantio das plantas extras: "Atualizações futuras" do `DESIGN.md`.
- Decisões do Claude nas Fases 4 e 5 ainda a confirmar com o usuário (listas "confirmar" no `PROXIMOS_PASSOS.md`).
- Telemetria dos JNPCs: resolver antes do release final (regras das plataformas, LGPD e GDPR).
