# I Still Here — contexto do projeto

Mod de Minecraft para multiplayer. Quando um jogador desloga, o personagem dele continua no mundo como NPC (o **JNPC**) e executa tarefas simples por um tempo limitado: coletar recursos, minerar, patrulhar ou seguir um jogador.

**Fonte da verdade do design: `DESIGN.md`** (na raiz do repositório). Se este arquivo e o `DESIGN.md` divergirem, o `DESIGN.md` vence. Se algo estiver ambíguo ou contraditório, pergunte ao usuário em vez de decidir sozinho.

## Stack e decisões fixas

- **Versão do Minecraft: a certa é a 26.1.2.** O código atual (Fases 1 a 3) é da 1.21.11 e está preservado na tag `v0.3.0-mc1.21.11`. O próximo passo é o port para a 26.1.2 num branch novo, antes da Fase 4 (ver `PROXIMOS_PASSOS.md`). As linhas abaixo que citam a 1.21.11 valem até o port terminar.
- **Minecraft 1.21.11**, loader **Fabric** (Fabric Loom + Fabric API na versão compatível). Crie o projeto pelo template oficial (https://fabricmc.net/develop/template) e use o que ele recomendar para Java e mappings. Não assuma nada de memória: confirme na documentação (https://docs.fabricmc.net) e nos fontes da 1.21.11.
- **Mod universal: cliente e servidor obrigatórios** (`environment: "*"` no `fabric.mod.json`). O núcleo roda no servidor. O código de cliente (GUIs, itens e blocos com visual próprio) só entra na Fase 7.
- **O JNPC é um jogador falso** (como no mod Carpet), não uma entidade customizada. Isso dá compatibilidade nativa com mods de lápide, claims e gamerules. O Carpet (https://github.com/gnembon/fabric-carpet, classe `EntityPlayerMPFake`) serve como referência de abordagem; escreva código próprio para a 1.21.11.
- Usuário do projeto **não é especialista em Java**: explique decisões em linguagem simples.

## Glossário

- **JNPC**: o personagem do jogador deslogado, agindo como NPC.
- **To Do List**: livro entregue ao jogador no primeiro login; define as tarefas do JNPC. Reposição por crafting (pena + livro + carne de animal, grade 2x2).
- **Baú de Expedição**: baú (ou bloco de armazenamento) escolhido com Shift + botão direito segurando o livro. Só vale se o jogador já puder abri-lo normalmente (permissão checada na seleção e a cada depósito).
- **Bolsa de expedição**: itens que o JNPC coletou na sessão, separados do inventário original. A punição por falha recai só sobre ela.

## Princípios de arquitetura

- **Orientado a dados.** Nenhum ID de bloco ou item fixo no código: use tags, loot tables reais e config/datapack. Tudo que for percentual ou limite deve ser configurável pelo host do servidor.
- **Inventário pela API do loader** (Fabric Transfer API), nunca checando o tipo de bloco.
- **Blocos quebrados pelo caminho normal do jogador falso**, para respeitar mods de claim e de log.
- **Simulação preguiçosa:** perto de um jogador, o JNPC é uma entidade real com IA; longe, são só dados e o resultado é calculado pelo tempo decorrido quando o chunk carrega. Nunca puxar o JNPC para perto de um jogador.
- **Nunca duplicar nem perder itens, XP ou durabilidade** entre o JNPC e o jogador real, mesmo com crash, reinício do servidor ou logins rápidos.
- **Estado persistido em NBT** (dados salvos do mundo), para sobreviver a reinícios.
- Prefira eventos da Fabric API; use mixins só quando não houver alternativa e explique o motivo.

## Regras de design já decididas (resumo; detalhes no DESIGN.md)

- **Duração:** limitada pela comida do inventário (consumo da que enche menos para a que mais enche). Sem comida: patrulha os arredores da base em busca de comida.
- **Risco:** armadura + DPS do jogador contra o perigo da área. Punição de 60% a 80% da bolsa (30% a 80% com keepInventory; 100% e gera lápide se houver mod de lápide). Prioridade: mod de lápide > keepInventory > valor padrão.
- **Morte do JNPC:** primeiro calcula os gastos; ao jogador entrar no servidor, é eliminado seguindo as regras padrão do jogo, sem soltar de novo o que o JNPC já perdeu.
- **Baús:** 1 Baú de Expedição + 1 baú duplo que o JNPC pode construir.
- **Anti-farm:** -15% de desempenho a cada 3 h, eficiência de 70% + qualidade dos itens, desgaste 15% maior, 24 h ou mais de inatividade encerra as tarefas, limite de JNPCs definido pelo host.
- **Eventos:** raros, com cooldown. O primeiro é o Pedido de Socorro (só ao vivo, onde o JNPC já estaria).

## Fases

1. MVP: JNPC aparece no logout e some no login (**concluída**, 2026-12-04)
2. Livro To Do List: tarefas por texto, patrulhar e seguir (**concluída**, 2026-12-04)
3. Coleta: minerar e coletar por tag, Baú de Expedição, fome (**concluída**, 2026-12-04, na 1.21.11)
- Port para a Minecraft 26.1.2 (**próximo passo**, antes da Fase 4; detalhes em `PROXIMOS_PASSOS.md`)
4. Longe: simulação preguiçosa, risco, combate esperado, morte (pendências em `PROXIMOS_PASSOS.md`)
5. Equilíbrio: anti-farm e compatibilidade com outros mods
6. Eventos: Pedido de Socorro, aviso com fogos e chifre, Diário de Expedição
7. Cliente: GUIs e materiais personalizados

## Ambiente de desenvolvimento (Windows)

- **O Gradle precisa do Java 25** (o Loom 1.19 do template exige). O mod é compilado para Java 21. Antes de `./gradlew`, defina `JAVA_HOME=C:\Program Files\Microsoft\jdk-25.0.5.103-hotspot` (o `java` do PATH é o 21). O arquivo `gradle/gradle-daemon-jvm.properties` pede Java 25.
- Pacote provisório: `dev.istillhere` (o usuário pode trocar depois; ver `GUIA_DO_CODIGO.md`).
- Fontes decompilados da 1.21.11: `./gradlew genSources` gera o jar em `.gradle/loom-cache/minecraftMaven/.../minecraft-common-*-sources.jar`.
- **Pasta `run/`** (ignorada pelo git): EULA já aceita pelo usuário; `server.properties` com `online-mode=false`. Cliente e servidor compartilham a pasta (o aviso "Unable to delete latest.log" é inofensivo).
- **Teste automatizado possível:** servidor com console por arquivo (`tail -f run/console-in.txt | ./gradlew runServer`, depois `echo "comando" >> run/console-in.txt`) e cliente que entra sozinho: `./gradlew runClient --args="--username Alice --quickPlayMultiplayer localhost"`. Derrubar o processo do cliente simula o logout. Testes visuais (skin, TAB, dois clientes) ficam com o usuário.

## Como trabalhar

- Responda ao usuário em **português**. Identificadores (classes, métodos, variáveis) e mensagens de commit em **inglês**. **Comentários e Javadoc em português** (ver a regra de código comentado abaixo).
- Antes de cada fase, apresente um **plano curto** e espere confirmação.
- **Não invente APIs.** Em dúvida, leia os fontes decompilados da 1.21.11 (`genSources`) e a documentação do Fabric.
- Implemente **só a fase atual**. O que ficar para depois vira `TODO(faseN)` no código.
- Commits pequenos, a cada etapa que funciona. `./gradlew build` precisa passar.
- **Teste de verdade:** `runServer` + `runClient` com dois clientes de nomes diferentes, seguindo os critérios de aceite da fase.
- Ao terminar, diga em linguagem simples: o que foi feito, como testar e o que ficou pendente. Se uma decisão nova surgir, avise o usuário para atualizar o `DESIGN.md`.

## Código comentado para estudo (regra obrigatória)

O usuário vai estudar o código e alterá-lo sem depender de IA. Por isso, **todo o código do mod deve ser comentado em português**:

- **Cabeçalho em cada arquivo:** qual é o papel dele no mod e como se conecta aos outros arquivos.
- **Javadoc em cada classe e método:** o que faz, o que recebe, o que devolve e quando é chamado.
- **Comentários nos trechos não óbvios**, explicando a intenção e o **porquê**, não só o quê. Evite comentários que repetem o código (`// soma 1`).
- **Conceitos novos explicados no primeiro uso:** evento, mixin, NBT, registro, tag, loot table, jogador falso, etc., com uma explicação curta no ponto em que aparecem.
- **Valores fixos viram constantes nomeadas**, com um comentário dizendo de onde vêm e como mudá-los.
- **Armadilhas e ordem de execução:** comente o que pode dar errado, o que acontece em caso de erro e por que uma coisa precisa vir antes da outra.
- **`GUIA_DO_CODIGO.md` atualizado a cada fase:** lista de arquivos e pastas com a função de cada um, o fluxo principal (por exemplo, o que acontece do logout até o JNPC aparecer), onde mudar cada regra configurável e um mini glossário dos termos técnicos usados.
- **Revisão antes de fechar cada fase:** nenhum arquivo, classe ou método novo pode ficar sem comentário.

## Questões ainda em aberto

- Como aplicar no mundo os blocos minerados durante a simulação longe.
- Tabela de mobs prováveis por bioma e teto de sucesso do Pedido de Socorro.
- Vários JNPCs ao mesmo tempo: impacto no servidor.
