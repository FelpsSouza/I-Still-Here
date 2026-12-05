# I Still Here

> *Your character stays in the world after you log out.* — Mod NeoForge para Minecraft 26.1.2, pensado para servidores multiplayer e para o modpack All The Mods.

Quando um jogador sai do servidor, o personagem dele **continua no mundo** como um NPC, o **JNPC**. Ele faz as tarefas que o jogador escreveu num livro, como patrulhar a base ou seguir um amigo, por um tempo limitado pela comida que leva. Quando o jogador volta, o JNPC some e o jogador continua exatamente de onde o personagem parou.

> **Status: em desenvolvimento (alfa).** O mod está sendo **reconstruído em NeoForge 26.1.2**. As Fases 1 a 3 foram feitas antes em Fabric 1.21.11 (tag `v0.3.0-mc1.21.11`); em NeoForge, as **Fases 1 e 2 estão prontas** e a Fase 3 vem a seguir. Não use em servidores de produção ainda.

---

## Como funciona

1. **Você sai do servidor** e o seu personagem fica no lugar, com a mesma skin, armadura, itens na mão, vida e XP. Os outros jogadores continuam vendo você.
2. **Ele trabalha enquanto você está fora**, seguindo as tarefas do livro **To Do List**.
3. **Você volta** e o JNPC some. Você assume o personagem onde ele estiver, com tudo o que ele tinha.

Nada é duplicado nem perdido, nem itens, nem XP, nem durabilidade, mesmo com reinício ou crash do servidor. O estado do personagem passa sempre pelo arquivo do próprio jogador (`playerdata/<uuid>.dat`), e nunca existem duas cópias dele ao mesmo tempo.

O JNPC é um **jogador falso**, como no mod [Carpet](https://github.com/gnembon/fabric-carpet) (a ideia; o código é próprio). Para o jogo e para outros mods, ele é um jogador comum: funciona com mods de lápide, de proteção de terreno (claims), de log e com as gamerules.

---

## O livro To Do List

No primeiro login, cada jogador recebe um **To Do List**, um Livro e Pena com nome próprio. Escreva **uma tarefa por linha**, em português ou em inglês. A ordem das linhas é a prioridade.

```
seguir Bob
patrulhar 16 ativo
```

| Tarefa | Inglês | O que faz |
|---|---|---|
| `patrulhar [raio] [pacifico ou ativo]` | `patrol [radius] [peaceful or active]` | Anda em volta da base, dentro do raio em blocos (padrão 16). **Pacífico** só luta para se defender; **ativo** também ataca mobs hostis dentro do raio. Sem o modo, vale o padrão do servidor (pacífico). |
| `seguir <jogador>` | `follow <player>` | Anda atrás de um jogador, inclusive através de portais do Nether, e o defende. |

Se uma tarefa não pode começar (ex.: o amigo do "seguir" está offline ou longe), o JNPC passa para a linha de baixo.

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
- **Defesa:** o JNPC ataca mobs hostis que machucam o alvo ou que o alvo ataca (nunca jogadores, pets, aldeões ou golems), usando a melhor arma do inventário, arco ou besta com munição e escudo. Creepers, só de longe. Com vida baixa (30%), ele se afasta.
- **Poções:** se tiver poções de **arremesso** benéficas, joga no alvo quando ele está com pouca vida, pegando fogo, sem ar ou no começo de uma luta.

### Dano, pillagers e Mau Presságio

- O JNPC leva dano normal. Um golpe que o **mataria** é anulado, e ele faz a viagem para casa.
- Ele **foge de pillagers** (illagers e ravager) e evita a área por alguns minutos. Só luta com eles se ficar encurralado.
- Se você saiu com **Mau Presságio**, o efeito continua correndo no JNPC, mas ele não entra em vilas: nada de raid enquanto você está fora.
- O JNPC não pega itens, XP nem flechas do chão e não ganha conquistas no seu lugar.

---

## Recursos

**Prontos em NeoForge (Fases 1 e 2)**
- JNPC aparece no logout e some no login, sem duplicar nem perder nada.
- Sobrevive a reinício e a crash do servidor.
- O JNPC não aparece no TAB, não ocupa vaga no limite de jogadores e não gera "entrou/saiu do jogo" no chat.
- Livro To Do List, tarefas de **patrulhar** (pacífico e ativo) e **seguir** (com portais, defesa e poções), viagem para casa.
- Combate, fuga de pillagers, Mau Presságio sem raid, configuração do servidor.
- Comandos `/istillhere list`, `clear`, `debug` e de configuração.

**Feitos em Fabric e a refazer em NeoForge**
- Fase 3: fome real, bolsa de expedição, quebra de blocos, tarefas `minerar` e `coletar` por tag, Baú de Expedição.

---

## Roadmap

| Fase | Objetivo | Status |
|---|---|---|
| 1. MVP | JNPC aparece no logout e some no login | ✅ Concluída em NeoForge |
| 2. Livro | Tarefas por texto: patrulhar e seguir, combate, poções, pillagers | ✅ Concluída em NeoForge |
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
| `/istillhere <área> [chave] [valor]` | Mostra ou muda a configuração (ver abaixo). |
| `/istillhere debug walk <jogador> <x y z>` | Teste: faz o JNPC andar até um bloco. |
| `/istillhere debug restart <jogador>` | Teste: relê o livro do JNPC e recomeça da primeira tarefa. |

---

## Configuração do servidor

O arquivo é `config/i_still_here-server.toml` (comentado; criado no primeiro início). Uma cópia em `world/serverconfig/` vale só para aquele mundo.
Os operadores também podem mudar os valores no jogo, sem reiniciar:

```
/istillhere follow              mostra as chaves da área "follow" e os valores atuais
/istillhere follow defend_range 20
```

| Área | Exemplos de chaves |
|---|---|
| `follow` | `defend_range`, `chase_limit`, `retreat_health`, `assist_attack`, `start_distance`, `lose_distance`, `portal_timeout`, `dimensions` |
| `potions` | `heal_below`, `cooldown` |
| `patrol` | `default_mode`, `max_radius`, `default_radius`, `home_walk_distance`, `nearby_player_distance`, `vanish_timeout`, `travel_speed` |
| `raids` | `flee_distance`, `avoid_time` |

Listas por **datapack**: mobs dos quais o JNPC foge (`data/i_still_here/tags/entity_type/jnpc_flee_from.json`) e poções que ele nunca joga (`data/i_still_here/tags/potion/jnpc_blocked.json`).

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
