# Manual do radar dos JNPCs

O radar é uma **ferramenta de debug** (não faz parte do release): mostra, fora do jogo, onde estão os JNPCs e o que eles fazem, principalmente os que estão longe dos jogadores (só dados). São duas partes:

- **O servidor** grava um arquivo de dados na pasta do mundo.
- **A página** `radar.html` (nesta pasta) lê esse arquivo e desenha o radar. Ela abre no navegador com dois cliques e não precisa de internet nem de servidor web.

---

## 1. Ligar o radar no servidor

No console do servidor ou no jogo, como operador:

```
/istillhere radar enabled true
```

Opcional:

| Comando | O que faz |
|---|---|
| `/istillhere radar history true` | Grava também o histórico, para assistir depois (replay). |
| `/istillhere radar interval_seconds 2` | De quantos em quantos segundos o arquivo é regravado (1 a 60). |
| `/istillhere radar hide_coordinates false` | Mostra as coordenadas reais. Por padrão elas saem deslocadas, para não revelar onde ficam as bases. |
| `/istillhere radar show_names false` | Troca os nomes por "JNPC 1", "Jogador 1"... |
| `/istillhere radar include_players false` | Tira os jogadores reais do radar (só os JNPCs aparecem). |

Os valores ficam gravados no arquivo de config e valem também depois de reiniciar.

---

## 2. Qual arquivo escolher

Os arquivos ficam numa pasta `i_still_here/radar` **dentro da pasta do mundo**:

```
<pasta do mundo>/
└── i_still_here/
    └── radar/
        ├── radar.json      ← use para ACOMPANHAR AO VIVO (botão "Abrir radar.json")
        └── history.jsonl   ← use para o REPLAY (botão "Abrir histórico"); só existe com history true
```

Onde fica a "pasta do mundo":

| Onde o jogo roda | Caminho |
|---|---|
| **Servidor dedicado** | Pasta do servidor → a pasta com o nome de `level-name` do `server.properties` (padrão: `world`). Exemplo: `meu-servidor/world/i_still_here/radar/radar.json` |
| **Um jogador ou LAN** (pelo launcher) | `.minecraft/saves/<nome do mundo>/i_still_here/radar/radar.json`. No Windows, `.minecraft` fica em `%APPDATA%\.minecraft` (cole isso na barra do Explorador de Arquivos). Com o launcher do CurseForge ou outro, a `.minecraft` fica dentro da pasta da instância. |
| **Desenvolvimento do mod** (`./gradlew runServer`) | `run/world/i_still_here/radar/radar.json` |

**Servidor em outra máquina (hospedagem):** a página precisa ler o arquivo no seu computador. Baixe o `radar.json` pelo painel ou FTP da hospedagem, ou sincronize a pasta. Ao vivo, só funciona se o arquivo for atualizado no seu computador (por exemplo, com uma pasta sincronizada).

---

## 3. Abrir a página

1. Abra `radar.html` (dois cliques). Use **Chrome ou Edge** para o modo ao vivo.
2. Clique em **Abrir radar.json** e escolha o arquivo do passo 2. O navegador pode perguntar se a página pode ler o arquivo: aceite.
3. Pronto: a página relê o arquivo a cada segundo. O canto superior direito diz "ao vivo · atualizado há N s".

No **Firefox** a página não consegue reler o arquivo sozinha: use o botão **Recarregar** e escolha o arquivo de novo.

**Replay:** clique em **Abrir histórico**, escolha o `history.jsonl` e use o botão ▶, a velocidade e a linha do tempo, embaixo.

**Demonstração:** o botão **Demonstração** mostra JNPCs inventados, sem servidor (bom para mostrar a página ou gravar um vídeo).

---

## 4. Como ler o radar

| No radar | Quer dizer |
|---|---|
| Ponto verde | JNPC trabalhando no mundo (perto de um jogador). |
| Anel laranja piscando | JNPC "longe": nenhum jogador por perto, ele virou só dados e o resultado é calculado pelo tempo. |
| Ponto azul com anel | JNPC viajando para casa. |
| Losango branco | Jogador real. |
| Casinha | A base do JNPC (onde ele começou). |
| Círculo tracejado | O raio da tarefa (patrulha, coleta, caça). |
| Linha colorida | O rastro: por onde o JNPC passou. |

À direita, um cartão por JNPC: tarefa, o que está fazendo, vida, fome, bolsa, ritmo de trabalho, horas de sessão e quanto falta para ir embora. **Clique no cartão** para a câmera seguir aquele JNPC; clique de novo para soltar.

Mouse: **roda** = zoom, **arrastar** = mover, **duplo clique** = enquadrar tudo de novo. O seletor no alto troca a dimensão (Overworld, Nether, End).

---

## 5. Problemas comuns

| O que aparece | O que fazer |
|---|---|
| "Nenhum dado ainda" | Ligue o radar (`/istillhere radar enabled true`) e abra o `radar.json`. |
| "sem atualização há N s" em vermelho | O radar foi desligado, o servidor parou ou você abriu uma cópia antiga do arquivo. |
| A pasta `i_still_here/radar` não existe | O radar ainda não gravou nada: confira se está ligado e espere alguns segundos. |
| "formato N desconhecido" | A página é de uma versão diferente do mod: use o `radar.html` da mesma versão. |
| Nada se mexe no Firefox | É o esperado: use **Recarregar**, ou abra no Chrome ou no Edge. |

---

## Abrir já ao vivo, sem escolher o arquivo (`?src=`)

Com um servidor web local na raiz do repositório, a página lê o `radar.json` sozinha a cada segundo:

```
python -m http.server 8765 --bind 127.0.0.1
```

Depois abra `http://localhost:8765/tools/radar/radar.html?src=/run/world/i_still_here/radar/radar.json`. Aberta com dois cliques (`file://`), o navegador bloqueia essa leitura: use o botão **Abrir radar.json**.

Viagens: o cartão diz "chega ao destino (x, z)" e o mapa liga o JNPC ao destino com uma linha tracejada. Na ida de uma expedição e na viagem de depósito a ficha não guarda o ponto de partida (ninguém encontra o JNPC no caminho), então ele aparece no destino.

---

## Log de ações

Embaixo das barras, cada cartão mostra as últimas ações do JNPC (até 8 na tela; o servidor guarda 12), a mais nova em cima, com a idade ("há 5 s"):

- **troca de ação:** começou a patrulhar, foi cortar uma árvore, lutando contra um zumbi, voltando para casa... (só entra se durar pelo menos 1 s);
- **coletou N item:** itens que entraram na bolsa (itens iguais seguidos se juntam);
- **atacou / levou dano de / matou:** golpes seguidos no mesmo tipo de mob viram "(x3)"; jogadores aparecem como "um jogador";
- **comeu**, **viajando para ...**, **saiu do mundo** (virou só dados) e **longe por N min: comeu, lutas, itens** (o resumo da sessão longe, na volta);
- **morreu (morto por ...)**.

O log fica só na memória do servidor: some ao reiniciar e quando o jogador entra (o JNPC acabou).
