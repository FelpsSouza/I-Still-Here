# Prioridades do JNPC no jogo

A ordem em que o JNPC decide o que fazer, **como o código faz hoje** (2026-12-07). A cada tick (20 vezes por segundo) ele percorre a lista de cima para baixo e faz **a primeira coisa que se aplica**; o que está abaixo espera.

**Como usar:** mude a ordem das linhas, marque com `[x]` o que não quer mais, ou escreva uma nota com `> ` embaixo do item. O Claude lê este arquivo, mostra o que muda no comportamento e ajusta o código depois da sua confirmação. Itens com 🆕 ainda não existem; são sugestões para você aceitar ou recusar.

**Regra geral (sua, 2026-12-07):** o JNPC age como um ser vivo. Sob agressão, tudo o que preserva a vida dele vem antes da tarefa.

---

## 1. Antes de tudo, em qualquer tarefa (sobrevivência)

1. [ ] **Comer.** A fome é cobrada a cada tick. Com comida no inventário, ele come a que enche menos e cabe inteira na barra. **Ferido**, come mesmo desperdiçando, até a fome chegar a 18, porque é com 18 ou mais que a vida volta. Comer não ocupa o tick: ele come e continua. **Só em segurança** (decisão do usuário em 2026-12-07): fugindo, lutando ou atacado há pouco, espera, a menos que a vida esteja abaixo de 6 corações (`hunger.danger_eat_health`, 12 pontos); aí come para a regeneração voltar.
2. [ ] **Sair da torre ou da escada caracol** se a tarefa mudou (o JNPC é posto no chão).
3. [ ] **Fugir.**
   - Pillagers e outros da tag `jnpc_flee_from`, em qualquer tarefa.
   - Na **patrulha pacífica**: monstros que o veem a até 10 blocos (`patrol.pacific_flee_distance`) ou que o têm como alvo. Vale também durante o corte de árvore e o replantio.
   - Com **Mau Presságio**: sair da vila.
   - **Encurralado** (o perigo perto por alguns segundos mesmo fugindo): para de fugir e se defende. Exceção: com **creeper** ele nunca para e segue se afastando.
4. [ ] **Poções** (uma por vez), nesta ordem:
   1. cura, com a vida abaixo de `potions.heal_below`;
   2. resistência ao fogo, pegando fogo ou na lava;
   3. respiração, sem ar embaixo d'água;
   4. força, velocidade e resistência no começo de uma luta.
5. [ ] **Lutar.** Só uma luta por vez, sem trocar de inimigo no meio. Por que ele luta, em ordem de quem passa na frente:
   1. **autodefesa:** quem o machucou (na patrulha pacífica, só quem atacou primeiro; atirador, só se ele tiver arco ou besta);
   2. **seguir:** quem machucou o jogador seguido, ou quem o jogador seguido está atacando;
   3. **patrulha ativa:** monstro hostil dentro do raio;
   4. **caça:** o animal escolhido (qualquer luta acima passa na frente da caça).

   Dentro da luta, também de cima para baixo:
   1. **vida baixa** (abaixo de `follow.retreat_health`): para de atacar, levanta o escudo e se afasta (para trás do jogador seguido, se estiver seguindo);
   2. **creeper:** atira de longe, ou se afasta; nunca corpo a corpo;
   3. **de longe:** com arco ou besta e munição, atira se o inimigo está entre 5 e o alcance máximo, com o tiro livre;
   4. **corpo a corpo:** a melhor arma, só com a barra de ataque cheia, escudo levantado enquanto espera.
6. [ ] 🆕 **Depois de fugir, esperar longe do perigo** alguns segundos antes de voltar ao trabalho. Hoje ele volta na hora e às vezes foge de novo logo em seguida.
7. [ ] 🆕 **Na fuga, evitar beiras altas** (andar agachado perto delas). Hoje uma flechada pode derrubá-lo de uma plataforma.

## 2. A tarefa da linha atual do livro

Só roda quando nada da parte 1 se aplica. A ordem das linhas é a do livro; cada tarefa tem a sua ordem interna.

### Patrulhar (`patrulhar [raio] [pacifico ou ativo]`)

1. [ ] Longe demais da base: voltar para casa.
2. [ ] Fora do raio: voltar para dentro (se a base está numa área a evitar, esperar do lado de fora).
3. [ ] **Bolsa cheia:** levar ao Baú de Expedição (ou baús temporários); sem solução, patrulhar 15 min e ir embora.
4. [ ] Terminar o trabalho feito longe (colheita e árvores, aceleradas na volta ao mundo).
5. [ ] **Com fome** (sem comida): primeiro a caça da linha "caçar" do livro; depois plantas de comida e frutas; depois a caça da patrulha ativa.
6. [ ] Colher e replantar plantações maduras.
7. [ ] Voltar para plantar um replantio 2x2 que já juntou as 4 mudas.
8. [ ] Terminar uma árvore que ficou pela metade.
9. [ ] Cortar uma árvore natural da área, depois quebrar as folhas para mudas e replantar.
10. [ ] 🆕 Desmontar as pontes temporárias (feitas para alcançar troncos). Em construção agora.
11. [ ] Caçar um animal fora de cercado (só na patrulha ativa).
12. [ ] Andar até um ponto sorteado do círculo e pausar.

### Coletar e minerar (`coletar <alvo> [raio]`, `minerar <alvo> [raio]`)

1. [ ] Longe demais da base: voltar para casa.
2. [ ] Abrir caminho com blocos de acesso, quando o alvo está escondido.
3. [ ] Seguir o veio já começado (o bloco escondido mais perto).
4. [ ] O bloco à mostra mais perto. Tronco de árvore 2x2 alta: subir pela escada caracol.
5. [ ] Sem mais nada alcançável do chão: **torre de blocos** para os blocos altos.
6. [ ] 🆕 Depois da torre: **ponte** para os blocos do outro lado de um buraco ou da água. Em construção agora.
7. [ ] Procurar de novo na área. Duas procuras vazias seguidas: a tarefa acaba e a bolsa vai para o baú.

### Caçar (`caçar [alvo] [raio]`)

1. [ ] Esperar o intervalo entre animais.
2. [ ] O animal do alvo mais perto, fora de cercado, que ainda não escapou 3 vezes.
3. [ ] Sem animal do alvo na área: a tarefa acaba.

### Seguir (`seguir <jogador>`)

1. [ ] Ir atrás do jogador; correr quando ele se afasta. Atravessar portais junto, nas dimensões permitidas.
2. [ ] Defender e ajudar (ver a luta, na parte 1).
3. [ ] Poções no jogador seguido (cura, fogo, ar).

## 3. Quando acaba o tempo ou a comida

1. [ ] **Sem comida:** patrulhar os arredores da base por 10 min (`hunger.starving_patrol_time`), já buscando comida; depois 2 min parado (`hunger.starving_idle_time`); depois sair do servidor.
2. [ ] **24 h sem o jogador** (`balance.inactivity_hours`): uma fala e sair de vez; a bolsa fica para o jogador.
3. [ ] **Morte:** o jogador volta na base, com vida e fome cheias, e um aviso. Os itens perdem durabilidade, e a bolsa só perde parte quando não há keepInventory nem mod de lápide.

---

## Perguntas suas que mudam esta lista

- ✅ O modo pacífico vale só para a patrulha (resposta do usuário em 2026-12-07).
- ✅ Comer sob agressão: só com menos de 6 corações (resposta do usuário em 2026-12-07; ver o item "Comer").
