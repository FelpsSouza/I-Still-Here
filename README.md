# I Still Here

> *Your character stays in the world after you log out.* — Mod Fabric para Minecraft 1.21.11, pensado para servidores multiplayer.

Quando um jogador sai do servidor, o personagem dele **continua no mundo** como um NPC, o **JNPC**. Ele faz as tarefas que o jogador escreveu num livro, como patrulhar a base ou seguir um amigo, por um tempo limitado pela comida que leva. Quando o jogador volta, o JNPC some e o jogador continua exatamente de onde o personagem parou.

> **Status: em desenvolvimento (alfa).** As Fases 1 e 2 estão concluídas e a Fase 3 está em andamento. Não use em servidores de produção ainda.

---

## Como funciona

1. **Você sai do servidor** e o seu personagem fica no lugar, com a mesma skin, armadura, itens na mão, vida e XP. Os outros jogadores continuam vendo você.
2. **Ele trabalha enquanto você está fora**, seguindo as tarefas do livro **To Do List**.
3. **Você volta** e o JNPC some. Você assume o personagem onde ele estiver, com tudo o que ele tinha.

Nada é duplicado nem perdido, nem itens, nem XP, nem durabilidade, mesmo com reinício ou crash do servidor. O estado do personagem passa sempre pelo arquivo do próprio jogador (`playerdata/<uuid>.dat`), e nunca existem duas cópias dele ao mesmo tempo.

O JNPC é um **jogador falso**, como no mod [Carpet](https://github.com/gnembon/fabric-carpet). Para o jogo e para outros mods, ele é um jogador comum: funciona com mods de lápide, de proteção de terreno (claims), de log e com as gamerules.

---

## O livro To Do List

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

**Prontos (Fases 1 e 2)**
- JNPC aparece no logout e some no login, sem duplicar nem perder nada.
- Sobrevive a reinício e a crash do servidor.
- O JNPC não aparece no TAB, não ocupa vaga no limite de jogadores e não gera "entrou/saiu do jogo" no chat.
- Livro To Do List com validação, receita de reposição e tarefas de **patrulhar** e **seguir**.
- Viagem para casa pela "simulação preguiçosa".
- Configuração do servidor em arquivo comentado.

**Em andamento (Fase 3: coleta)**
- ✅ Fome real: o JNPC gasta fome conforme a tarefa e come a comida do inventário. Sem comida, patrulha a base e depois sai do servidor.
- ✅ Bolsa de expedição: o que o JNPC coleta fica separado do inventário original e é entregue ao dono no login. O que sobrar vai para um baú de sobra.
- ✅ Quebra de blocos pelo caminho normal do jogador, com a melhor ferramenta e sem gastar ferramentas quase quebradas.
- ⏳ Tarefas `minerar` e `coletar` por tag, e Baú de Expedição.

---

## Roadmap

| Fase | Objetivo | Status |
|---|---|---|
| 1. MVP | JNPC aparece no logout e some no login | ✅ Concluída |
| 2. Livro | Tarefas por texto: patrulhar e seguir | ✅ Concluída |
| 3. Coleta | Minerar e coletar por tag, Baú de Expedição, fome | 🚧 Em andamento |
| 4. Longe | Simulação preguiçosa completa, risco, combate e morte | Planejada |
| 5. Equilíbrio | Anti-farm e compatibilidade com outros mods | Planejada |
| 6. Eventos | Pedido de Socorro, avisos com fogos e chifre, Diário de Expedição | Planejada |
| 7. Cliente | Telas e visuais próprios | Planejada |

Os detalhes de cada fase estão no [DESIGN.md](DESIGN.md).

---

## Instalação

**Requisitos**
- Minecraft **1.21.11**
- [Fabric Loader](https://fabricmc.net/use/) **0.20.1** ou mais novo
- [Fabric API](https://modrinth.com/mod/fabric-api) para a 1.21.11
- Java 21 ou mais novo

O mod é **obrigatório no servidor e no cliente**: jogadores sem o mod não entram no servidor. Coloque o `.jar` na pasta `mods/` dos dois lados.

> Ainda não há versão publicada. Para testar, compile a partir do código (abaixo).

---

## Comandos (só operadores)

| Comando | O que faz |
|---|---|
| `/istillhere list` | Lista os JNPCs ativos, onde estão e o que estão fazendo. |
| `/istillhere clear <jogador>` | Remove o JNPC de um jogador com segurança; o estado volta ao dono no próximo login. |
| `/istillhere debug ...` | Comandos de teste (fome, velocidade, bolsa, quebra de blocos, baú de sobra). Veja o [GUIA_DO_CODIGO.md](GUIA_DO_CODIGO.md). |

---

## Configuração do servidor

No primeiro início, o mod cria `config/i_still_here.json`, com um comentário em português acima de cada opção. Para mudar algo, pare o servidor, edite o arquivo e ligue de novo. Alguns exemplos:

| Opção | Padrão | O que controla |
|---|---|---|
| `followDimensions` | Overworld e Nether | Para onde o JNPC pode seguir alguém pelo portal. |
| `defaultPatrolRadius` / `maxPatrolRadius` | 16 / 64 | Raio padrão e raio máximo da patrulha. |
| `homeWalkDistance` | 64 | Até que distância da base o JNPC volta a pé (mais longe, ele "viaja"). |
| `workMinutesPerHungerPoint` / `lightMinutesPerHungerPoint` | 1.5 / 4 | Quanto tempo cada tipo de tarefa leva para gastar 1 ponto de fome. |
| `bagSlots` | 27 | Tamanho da bolsa de expedição. |

A lista completa está no próprio arquivo e no [GUIA_DO_CODIGO.md](GUIA_DO_CODIGO.md). Itens e blocos usados pelo mod (carnes da receita, comidas que o JNPC não come, blocos que ele quebra com a mão) são definidos por **tags** de datapack, então funcionam com itens de outros mods.

---

## Compilar a partir do código

```powershell
git clone https://github.com/FelpsSouza/I-Still-Here.git
cd I-Still-Here
./gradlew build
```

O `.jar` fica em `build/libs/`.

- **O Gradle precisa do Java 25** (exigido pelo Fabric Loom 1.19). O mod em si é compilado para Java 21. Se o seu `java` padrão for outro, defina `JAVA_HOME` para um JDK 25 antes de rodar o Gradle.
- **Para testar localmente:**
  - `./gradlew runServer` abre um servidor de desenvolvimento (na primeira vez, aceite a EULA em `run/eula.txt`).
  - `./gradlew runClient --args="--username Alice"` abre um cliente; repita com outro nome para ter dois jogadores.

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

Este projeto está atualmente sob a licença [CC0 1.0](LICENSE), herdada do template oficial do Fabric. A licença definitiva ainda será escolhida.
