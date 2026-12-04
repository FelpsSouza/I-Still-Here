# Próximos passos — I Still Here

Atualizado em 2026-12-04, ao fechar a Fase 1. Este arquivo é a ponte entre conversas: leia junto com o `CLAUDE.md` e o `GUIA_DO_CODIGO.md`.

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

## Plano da Fase 2: livro To Do List

Objetivo: o jogador escreve num livro o que o JNPC deve fazer, e o JNPC patrulha ou segue alguém.

1. **Investigar antes de codar** e responder em linguagem simples:
   - **Como fazer um jogador falso andar.** Mobs têm um sistema pronto para achar caminho; jogadores não. Verificar o que a 1.21.11 e o Carpet oferecem e propor uma abordagem.
   - **Como o servidor recebe o texto do livro** quando o jogador escreve, para validar e avisar erros no chat. Preferir eventos; mixin só se necessário.
   - **Ligar a física do JNPC** (`doTick()`) sem quebrar o critério da Fase 1 de estado idêntico.
2. **O livro:**
   - Entregue no primeiro login.
   - Vinculado ao dono pelo UUID guardado no item.
   - Reposição por receita (pena + livro + carne de animal, grade 2x2), via datapack/tags, sem ID fixo no código.
3. **Leitura das tarefas:** o texto é lido e validado no servidor, com os erros avisados no chat. As tarefas ficam salvas junto com o jogador.
4. **Tarefas:**
   - **Patrulhar:** andar ao redor de um centro, dentro de um raio.
   - **Seguir:** andar atrás de um jogador, sem nunca teletransportar.
5. **Fechamento:** comandos de depuração, logs INFO, código comentado em português, `GUIA_DO_CODIGO.md` atualizado e testes.

**Fora da Fase 2:** fome e comida (Fase 3), Baú de Expedição (Fase 3), risco, combate e morte (Fase 4; o JNPC continua invulnerável) e telas (Fase 7).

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
