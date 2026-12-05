# I Still Here

> *Your character stays in the world after you log out.* — Mod NeoForge para Minecraft 26.1.2, pensado para servidores multiplayer e para o modpack All The Mods.

Quando um jogador sai do servidor, o personagem dele **continua no mundo** como um NPC, o **JNPC**. Ele faz as tarefas que o jogador escreveu num livro, como patrulhar a base ou seguir um amigo, por um tempo limitado pela comida que leva. Quando o jogador volta, o JNPC some e o jogador continua exatamente de onde o personagem parou.

> **Status: em desenvolvimento (alfa).** O mod está sendo **reconstruído em NeoForge 26.1.2**. As Fases 1 a 3 foram feitas antes em Fabric 1.21.11 (tag `v0.3.0-mc1.21.11`); em NeoForge, a **Fase 1 está pronta** e as Fases 2 e 3 vêm a seguir. Não use em servidores de produção ainda.

---

## Como funciona

1. **Você sai do servidor** e o seu personagem fica no lugar, com a mesma skin, armadura, itens na mão, vida e XP. Os outros jogadores continuam vendo você.
2. **Ele trabalha enquanto você está fora**, seguindo as tarefas do livro **To Do List**.
3. **Você volta** e o JNPC some. Você assume o personagem onde ele estiver, com tudo o que ele tinha.

Nada é duplicado nem perdido, nem itens, nem XP, nem durabilidade, mesmo com reinício ou crash do servidor. O estado do personagem passa sempre pelo arquivo do próprio jogador (`playerdata/<uuid>.dat`), e nunca existem duas cópias dele ao mesmo tempo.

O JNPC é um **jogador falso**, como no mod [Carpet](https://github.com/gnembon/fabric-carpet) (a ideia; o código é próprio). Para o jogo e para outros mods, ele é um jogador comum: funciona com mods de lápide, de proteção de terreno (claims), de log e com as gamerules.

---

## O livro To Do List

> Existe na versão Fabric (tag `v0.3.0-mc1.21.11`); em NeoForge volta na Fase 2.

No primeiro login, cada jogador recebe um **To Do List**, um Livro e Pena com nome próprio. Escreva **uma tarefa por linha**, em português ou em inglês. A ordem das linhas é a prioridade.

```
patrulhar 16
seguir Bob
```

| Tarefa | Inglês | O que faz |
|---|---|---|
| `patrulhar [raio]` | `patrol [radius]` | Anda em volta da base, dentro do raio em blocos (padrão 16). |
| `seguir <jogador>` | `follow <player>` | Anda atrás de um jogador, inclusive através de portais do Nether. |

- **Validação:** ao fechar o livro, o servidor confere o texto e avisa os erros no chat.
- **Dono:** o livro pertence a quem escreve nele primeiro. Livro de outro jogador não vale.
- **Base:** é o seu ponto de respawn (cama ou âncora de renascimento). Sem nenhum dos dois, é o spawn do mundo.
- **Sem livro (ou sem tarefas válidas):** o JNPC fica parado onde você saiu.
- **Perdeu o livro?** Faça outro com **livro + pena + carne** (crua ou assada), em qualquer grade 2x2.

### Regras do "seguir"

- Se o alvo atravessa um **portal do Nether**, o JNPC anda até o mesmo portal e atravessa também.
- Se o alvo vai para o **End** ou para uma dimensão não liberada pelo servidor, o JNPC avisa *"Não posso ir para lá."*.
- Se o alvo some sem portal (`/tp`, pérola, morte, logout) ou se afasta demais, o JNPC avisa *"Estou voltando para casa."*.
- **Voltar para casa:** se a base estiver perto, ele vai a pé. Se estiver longe, ele some quando não houver ninguém por perto e "viaja" até a base pelo tempo que levaria andando. Se você entrar durante a viagem, aparece na base.

---

## Recursos

**Prontos em NeoForge (Fase 1)**
- JNPC aparece no logout e some no login, sem duplicar nem perder nada.
- Sobrevive a reinício e a crash do servidor.
- O JNPC não aparece no TAB, não ocupa vaga no limite de jogadores e não gera "entrou/saiu do jogo" no chat.
- Comandos `/istillhere list` e `/istillhere clear`.

**Feitos em Fabric e a refazer em NeoForge**
- Fase 2: livro To Do List, tarefas de **patrulhar** e **seguir**, viagem para casa, configuração do servidor.
- Fase 3: fome real, bolsa de expedição, quebra de blocos, tarefas `minerar` e `coletar` por tag, Baú de Expedição.

---

## Roadmap

| Fase | Objetivo | Status |
|---|---|---|
| 1. MVP | JNPC aparece no logout e some no login | ✅ Concluída em NeoForge |
| 2. Livro | Tarefas por texto: patrulhar e seguir | 🔁 Feita em Fabric; a refazer em NeoForge |
| 3. Coleta | Minerar e coletar por tag, Baú de Expedição, fome | 🔁 Feita em Fabric; a refazer em NeoForge |
| 4. Longe | Simulação preguiçosa completa, risco, combate e morte | Planejada |
| 5. Equilíbrio | Anti-farm e compatibilidade com outros mods | Planejada |
| 6. Eventos | Pedido de Socorro, avisos com fogos e chifre, Diário de Expedição | Planejada |
| 7. Cliente | Telas e visuais próprios | Planejada |

Os detalhes de cada fase estão no [DESIGN.md](DESIGN.md).

---

## Instalação

**Requisitos**
- Minecraft **26.1.2**
- [NeoForge](https://neoforged.net/) **26.1.2.130** ou mais novo
- Java 25 (o mesmo que a Mojang distribui com a 26.1.2)

O mod é **obrigatório no servidor e no cliente**: jogadores sem o mod não entram no servidor. Coloque o `.jar` na pasta `mods/` dos dois lados.

> Ainda não há versão publicada. Para testar, compile a partir do código (abaixo).

---

## Comandos (só operadores)

| Comando | O que faz |
|---|---|
| `/istillhere list` | Lista os JNPCs ativos, onde estão e o que estão fazendo. |
| `/istillhere clear <jogador>` | Remove o JNPC de um jogador com segurança; o estado volta ao dono no próximo login. |

---

## Configuração do servidor

A Fase 1 ainda não tem arquivo de configuração. Ele volta na Fase 2 (na versão Fabric era `config/i_still_here.json`, comentado).

---

## Compilar a partir do código

```powershell
git clone https://github.com/FelpsSouza/I-Still-Here.git
cd I-Still-Here
./gradlew build
```

O `.jar` fica em `build/libs/`.

- **O Gradle e o mod usam Java 25.** O arquivo `gradle/gradle-daemon-jvm.properties` pede um JDK 25 ao Gradle; se ele não achar um instalado, baixa sozinho.
- **Para testar localmente:**
  - `./gradlew runServer` abre um servidor de desenvolvimento (na primeira vez, aceite a EULA em `run/eula.txt`).
  - `./gradlew runClientAlice` e `./gradlew runClientBob` abrem clientes que entram sozinhos em `localhost` com esses nomes (use `online-mode=false` em `run/server.properties`).

---

## Documentação do projeto

| Arquivo | Conteúdo |
|---|---|
| [DESIGN.md](DESIGN.md) | Documento de design: regras do jogo, decisões e roadmap. É a fonte da verdade do projeto. |
| [GUIA_DO_CODIGO.md](GUIA_DO_CODIGO.md) | Mapa do código: o que cada arquivo faz, o fluxo principal, onde mudar cada regra e um glossário. |
| [PROXIMOS_PASSOS.md](PROXIMOS_PASSOS.md) | Estado atual, decisões da fase em andamento e próximos passos. |
| [CLAUDE.md](CLAUDE.md) | Instruções usadas no desenvolvimento assistido por IA (Claude Code). |

Todo o código é **comentado em português**, pensado para quem quer estudar e alterar o mod.

---

## Licença

Este projeto está atualmente sob a licença [CC0 1.0](LICENSE), herdada do template oficial do Fabric (primeira versão do projeto). A licença definitiva ainda será escolhida.
