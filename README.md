# I Still Here

> *Your character stays in the world after you log out.* — Mod NeoForge para Minecraft 26.1.2, pensado para servidores multiplayer e para o modpack All The Mods.

Quando um jogador sai do servidor, o personagem dele **continua no mundo** como um NPC, o **JNPC**. Ele faz as tarefas que o jogador escreveu num livro, como patrulhar a base, seguir um amigo, minerar, coletar ou caçar, por um tempo limitado pela comida que leva. Quando o jogador volta, o JNPC some e o jogador continua exatamente de onde o personagem parou.

> **Status: em desenvolvimento (alfa).** O mod está sendo **reconstruído em NeoForge 26.1.2**. As Fases 1 a 3 foram feitas antes em Fabric 1.21.11 (tag `v0.3.0-mc1.21.11`); em NeoForge, as **Fases 1, 2 e 3 estão prontas** e a Fase 4 vem a seguir. Não use em servidores de produção ainda.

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
minerar ferro 16
caçar vaca
patrulhar 16 ativo
```

| Tarefa | Inglês | O que faz |
|---|---|---|
| `patrulhar [raio] [pacifico ou ativo]` | `patrol [radius] [peaceful or active]` | Anda em volta da base, dentro do raio em blocos (padrão 16). **Pacífico** só luta para se defender; **ativo** também ataca mobs hostis dentro do raio. Sem o modo, vale o padrão do servidor (ativo). |
| `seguir <jogador>` | `follow <player>` | Anda atrás de um jogador, inclusive através de portais do Nether, e o defende. |
| `minerar <alvo> [raio]` | `mine <target> [radius]` | Quebra os blocos do alvo em volta da base (padrão 16 blocos): `carvão`, `ferro`, `minérios`, `pedra`... ou uma tag com `#` (`#c:ores/iron`). Só o que está à vista: nada de túneis. |
| `coletar <alvo> [raio]` | `collect <target> [radius]` | O mesmo que minerar, com nomes de "coleta": `madeira`, `carvalho`, `areia`... Só árvores naturais (casas de madeira ficam). |
| `caçar [alvo] [raio]` | `hunt [target] [radius]` | Caça animais em volta da base: sem alvo, qualquer animal caçável; ou `vaca`, `porco`, `galinha`, `ovelha`, `coelho`, `coguvaca`. |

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

### Patrulha: colheita, árvores e caça

- Nas duas patrulhas, o JNPC **colhe e replanta** plantações maduras (trigo, cenoura, batata, beterraba, verruga do Nether, cana, bambu, cacto, melão e abóbora presos ao caule, cacau, frutas doces e brilhantes).
- Sem planta para colher, ele **corta árvores naturais** dentro do raio, quebra as folhas para ganhar mudas (nunca com tesoura) e replanta a muda no lugar.
- Na patrulha **ativa**, ele também **caça** (com 2 min de intervalo entre um animal e outro, configurável).
- **Animais protegidos:** com nome, na guia, domesticados, selados, filhotes e animais em cercados nunca são caçados. Ele também sempre deixa pelo menos 2 adultos de cada espécie por perto.

### Fome, bolsa de expedição e Baú de Expedição

- **A comida é o relógio.** O JNPC come a comida do inventário (da que enche menos para a que enche mais). Trabalho pesado gasta mais fome que andar. Sem comida, ele patrulha a base por 10 min procurando comida, fica 2 min parado e sai do servidor.
- **Bolsa de expedição:** tudo o que o JNPC coleta (blocos, colheita, carne, XP) vai para uma bolsa separada do seu inventário. Quando você volta, a bolsa é entregue: o que não couber vai para um baú ao seu lado.
- **Baú de Expedição:** segurando o livro, **Shift + botão direito** num baú (ou barril) que você já pode abrir. Com a bolsa cheia, o JNPC leva tudo até ele e volta ao trabalho. Clique de novo no mesmo baú para desmarcar.
- Sem Baú de Expedição e com a bolsa cheia na patrulha, ele só patrulha por 15 min e depois sai do servidor.

### Dano, pillagers e Mau Presságio

- O JNPC leva dano normal. Um golpe que o **mataria** é anulado, e ele faz a viagem para casa.
- Ele **foge de pillagers** (illagers e ravager) e evita a área por alguns minutos. Só luta com eles se ficar encurralado.
- Se você saiu com **Mau Presságio**, o efeito continua correndo no JNPC, mas ele não entra em vilas: nada de raid enquanto você está fora.
- O JNPC não pega itens, XP nem flechas do chão e não ganha conquistas no seu lugar.

---

## Recursos

**Prontos em NeoForge (Fases 1, 2 e 3)**
- JNPC aparece no logout e some no login, sem duplicar nem perder nada.
- Sobrevive a reinício e a crash do servidor.
- O JNPC não aparece no TAB, não ocupa vaga no limite de jogadores e não gera "entrou/saiu do jogo" no chat.
- Livro To Do List, tarefas de **patrulhar** (pacífico e ativo) e **seguir** (com portais, defesa e poções), viagem para casa.
- Combate, fuga de pillagers, Mau Presságio sem raid, configuração do servidor.
- Comandos `/istillhere list`, `clear`, `debug` e de configuração.
- Fome real, bolsa de expedição, quebra de blocos pelo caminho normal do jogador (claims e logs funcionam), tarefas `minerar`, `coletar` e `caçar`, Baú de Expedição, colheita, árvores e caça na patrulha.

---

## Roadmap

| Fase | Objetivo | Status |
|---|---|---|
| 1. MVP | JNPC aparece no logout e some no login | ✅ Concluída em NeoForge |
| 2. Livro | Tarefas por texto: patrulhar e seguir, combate, poções, pillagers | ✅ Concluída em NeoForge |
| 3. Coleta | Minerar, coletar e caçar, Baú de Expedição, fome, colheita e árvores | ✅ Concluída em NeoForge |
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
| `/istillhere debug bag <jogador>` | Teste: mostra a bolsa de expedição, o Baú de Expedição e os avisos guardados. |
| `/istillhere debug huntcheck <jogador>` | Teste: lista os animais perto do JNPC e diz se cada um pode ser caçado ou por que não. |
| `/istillhere debug hunger`, `speed`, `starve`, `break`, `setchest`, `fillbag`, `depositfail`, `overflow` | Outros comandos de teste (fome, tempo, quebra de bloco, baú e bolsa). |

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
| `patrol` | `default_mode`, `max_radius`, `default_radius`, `home_walk_distance`, `nearby_player_distance`, `vanish_timeout`, `travel_speed`, `full_bag_patrol_time`, `min_adults`, `pen_radius`, `hunt_interval` |
| `raids` | `flee_distance`, `avoid_time` |
| `hunger` | `work_cost`, `walk_cost`, `starving_level`, `starving_patrol_time`, `starving_idle_time` |
| `gather` | `default_radius`, `max_radius`, `access_blocks`, `min_tool_durability`, `bag_slots`, `overflow_chest_radius`, `chest_max_distance` |

Listas por **datapack** (em `data/i_still_here/`):
- `tags/entity_type/jnpc_flee_from.json`: mobs dos quais o JNPC foge; `tags/entity_type/jnpc_huntable.json`: animais caçáveis.
- `tags/potion/jnpc_blocked.json`: poções que ele nunca joga; `tags/item/jnpc_inedible.json`: comidas que ele nunca come.
- `tags/block/jnpc_crops.json`, `jnpc_tall_plants.json`, `jnpc_stem_fruits.json`, `jnpc_extra_plants.json`, `jnpc_pickable_plants.json`: o que a patrulha colhe.
- `tags/block/jnpc_chest_refused.json`: blocos que não servem de Baú de Expedição.
- `jnpc_targets/*.json` e `jnpc_hunt_targets/*.json`: os apelidos do livro (`carvão`, `vaca`...). Um datapack próprio do servidor pode acrescentar apelidos.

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
