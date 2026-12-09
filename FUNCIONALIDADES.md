# I Still Here — o que o JNPC faz e o que está planejado

Lista para a **demonstração final com o Watcher** antes do primeiro grande release: cada item da parte 1 vira uma cena, na ordem em que aparece. A parte 2 lista o que ainda vai ser feito.

Este arquivo é atualizado a cada etapa. Regras detalhadas: `DESIGN.md`. Andamento e decisões: `PROXIMOS_PASSOS.md`.

Legenda: ✅ feito e testado · 🟡 feito, mas com teste pendente · ⬜ planejado

---

## Parte 1 — O que o JNPC já faz (roteiro da demonstração)

### Cena 1. Nascer e sumir (Fase 1)
- ✅ O jogador sai do servidor e o personagem continua no mundo como JNPC, com a mesma skin, o mesmo inventário e o mesmo equipamento.
- ✅ O JNPC não aparece no TAB nem gera "entrou/saiu do jogo" no chat, e não ocupa vaga no limite de jogadores.
- ✅ Quando o jogador volta, o JNPC some e o jogador aparece onde o JNPC estava, sem duplicar nem perder itens.
- ✅ O JNPC sobrevive a um reinício e a um crash do servidor e é recriado no próximo início.
- ✅ Jogador banido ou fora da whitelist não gera JNPC; entrar e sair rápido não deixa JNPC sobrando.
- ✅ Quem sai no modo criativo ou espectador não vira JNPC.
- ✅ O JNPC não pega itens, XP nem flechas do chão e não ganha conquistas em nome do jogador.

### Cena 2. O livro To Do List (Fase 2)
- ✅ O livro é entregue no primeiro login e pode ser refeito por crafting (livro + pena + carne, grade 2x2).
- ✅ Uma tarefa por linha, em português ou inglês. A ordem das linhas é a prioridade. Linha com erro é avisada no chat e ignorada.
- ✅ Shift + botão direito num baú com o livro escolhe o Baú de Expedição, só se o jogador puder abrir esse baú.

### Cena 3. Patrulhar (Fases 2 e 3)
- ✅ `patrulhar [raio] [pacifico|ativo]`: anda em volta da base (cama, âncora ou spawn).
- ✅ **Colheita:** colhe só o que está maduro e replanta com a semente da própria colheita. Cana, bambu e cacto ficam com a base; melão e abóbora ficam com o caule.
- ✅ **Árvores:** corta só árvores naturais (troncos ligados a folhas naturais, sobre solo de árvore, inclusive podzol). Quebra as folhas até ter a muda e replanta a espécie certa. Árvore 2x2: quebra folhas só até ter as 4 mudas; com menos, fica reservada. O pinheiro gigante nunca é replantado (espalha podzol); as mudas ficam na bolsa.
- ✅ **Árvores altas 2x2:** sobe por uma escada caracol aberta dentro do tronco e corta tudo na descida, como um jogador. Corta os galhos ao alcance de dentro do tronco; a ponta de um galho escondida atrás de folhas (até 3) é destapada antes. Tronco fino alto: torre de blocos de até 24 (`gather.max_tree_pillar_height`).
- ✅ **Árvores de mods (testadas em 2026-12-08):** Terralith, Regions Unexplored, Croptopia, EvilCraft, Integrated Dynamics, Occultism, Ars Magica, Thaumaturge, Aether II, Undergarden e Allthemodium. A árvore é cortada inteira mesmo com a copa fora do raio da patrulha; a busca de folhas vai até o topo da árvore; folhas de mod sem as marcas do jogo (ex.: Joshua) são reconhecidas. Ficam de fora: árvores de cogumelo (validação manual no futuro), árvores sem folhas (edelwood) e partes de árvores gigantes acima dos limites (sequoia, greatwood).
- ✅ **Replantio da selva gigante:** testado numa plataforma de arenito e grama; com as 4 mudas, para as folhas e planta o 2x2.
- ✅ **Corte interrompido:** se o JNPC sai do mundo no meio de uma árvore, desce para o chão antes e, na volta, termina a mesma árvore pelos mesmos degraus.
- ✅ **Torre de blocos:** para alcançar troncos e blocos altos, sobe colocando blocos embaixo de si (da bolsa e, se ela não tiver, do inventário do jogador; terra, pedras, pedregulho e tábuas) e depois desmonta a torre. Cada bloco volta para onde saiu. Do topo, sobe mais quando um tronco revelado ainda está alto.
- ✅ **Pontes agachado:** quando um bloco-alvo fica do outro lado de um buraco ou da água, o JNPC anda até a beira, agacha e põe blocos à frente como um jogador (mesmos blocos da torre, até `gather.max_bridge_length`, padrão 12). Ponte feita para alcançar troncos é desmontada depois do trabalho: ele volta pela ponte tirando um bloco por vez e termina no chão firme; cada bloco volta para onde saiu. A ponte temporária fica gravada com o personagem: depois de um crash, de um reinício ou de uma ida para longe, o JNPC volta e a desmonta. Ponte para outro bloco (ex.: minério do outro lado de uma ravina) fica no mundo.
- ✅ **Patrulha ativa:** caça animais comestíveis fora de cercados, nunca abaixo de 2 adultos por espécie, e ataca monstros dentro do raio.
- ✅ **Patrulha pacífica:** evita a luta. Foge de monstros que o veem ou o têm como alvo; luta só com quem o ataca primeiro (e foge com a vida baixa). Atirador que ataca primeiro: revida se tiver arco ou besta; sem eles, foge. Creeper: sempre foge, nunca para ao lado dele. Vale também durante o corte de árvore e o replantio. Colhe, replanta e corta árvores, mas não caça.

### Cena 4. Seguir um jogador (Fase 2)
- ✅ `seguir <jogador>`: acompanha o alvo e atravessa portais do Nether atrás dele. Não vai para o End: avisa e volta para casa.
- ✅ Defende o alvo: ataca o monstro que machucou o alvo ou que o alvo está atacando.
- ✅ Contra creeper, mantém distância e usa arco se tiver. **Sem arco** (2026-12-08): um golpe e recua correndo, repetindo até abater; testado, 4 golpes sem levar dano.
- ✅ **Arco primeiro** contra blaze, esqueleto wither e ghast (tag `jnpc_ranged_priority`): perto demais, recua para atirar; sem arco, luta normal. Testado: os três abatidos com o arco, sem o efeito Wither no JNPC.
- ✅ **Espera entre flechas:** 2 s depois de cada flecha (`combat.ranged_shot_cooldown_seconds`), ao vivo e longe. Testado: um tiro a cada 2,5 a 3 s.
- ✅ **Bola de fogo de ghast:** 50% de chance de rebatê-la de volta com um golpe (`combat.fireball_deflect_chance`). Testado: uma bola rebatida.
- ✅ **Neutros bravos e golem de ferro:** o JNPC revida quem está atrás dele (antes só revidava monstros hostis e um golem o matou). Testado: lobo, urso polar e piglin zumbi derrotados; contra o golem ele revida.
- ✅ **Homem do Fim:** com chance de vencer abaixo de 55% (`combat.enderman_min_win_chance`), o JNPC evita provocá-lo: olha para os pés dele em vez de encará-lo. O homem do Fim ainda pode ficar bravo se provocado de outro jeito (um golpe). Testado: 0% sem armadura (olhou para os pés, ficou calmo); 72% com armadura de ferro (provocou).
- ✅ **Pernas do homem do Fim:** lutando contra ele, cada golpe tem 75% de chance de ser mirado nas pernas (`combat.enderman_leg_aim_chance`), como um jogador experiente. Testado: a maioria dos golpes olhando para baixo, alguns na altura do peito; homem do Fim abatido.
- ✅ **Górgona (Ice and Fire):** o JNPC foge dela e não olha para o rosto dela (tag `jnpc_avoid_gaze`). Testado: fugiu duas vezes com a vida cheia.
- ✅ **Ciclope (Ice and Fire):** o JNPC foge correndo e pulando ao mesmo tempo (tag `jnpc_sprint_jump_from`), e a fuga continua enquanto o ciclope o persegue (`raids.chased_flee_distance`, 64). Testado: abriu 33 a 39 blocos e ficou com a vida cheia (antes: morto 3 vezes).
- ✅ **Tiro em parábola:** já lutando, se o inimigo passa do limite da perseguição (ou não há caminho até ele, ou ele foge mais rápido) e está a até 59 blocos (`combat.long_shot_max_distance`), o JNPC para e atira em parábola, compensando a queda da flecha. Mais longe que isso, desiste dele de vez. Testado: bruxa a 42 blocos levada de 19 a 7 de vida (ela se curava); bruxa a 72 blocos, desistiu na hora.
- ✅ **Ghast e blaze de longe:** o JNPC os nota até 59 blocos (`combat.long_sight_distance`, tag `jnpc_long_sight_targets`) e ataca primeiro, tentando chegar perto para atirar melhor. Testado: ghast notado a 45 blocos e acertado; fugiu voando e o JNPC desistiu a 59 (resultado aceito pelo usuário).
- ✅ **Cocatriz (Ice and Fire):** quando ela mira o JNPC (até `combat.rush_distance`, 48), ele corre até ela e luta só de espada, porque de perto o olhar dela não funciona (tag `jnpc_rush_targets`; opção 1 escolhida pelo usuário). Testado: correu até ela e a deixou com 1,7 de vida; a luta custou caro (o JNPC caiu para 5,3).
- 🟡 **Jogador atacando o JNPC:** a cada golpe, o JNPC faz a conta da chance de vencer (a arma e a armadura reais dos dois, a mesma conta das lutas longe). Com 55% ou mais (`combat.player_min_win_chance`), revida; abaixo, foge do jogador por 30 s depois do último golpe (`combat.player_flee_seconds`), e encurralado se defende. Primeiro teste com jogador real (2026-12-08): chance de 0% contra espada de netherite, com e sem armadura; o comportamento pareceu confuso ao usuário (fuga, 2 golpes encurralado, parado na espera). Mais testes nos próximos releases. Caçar jogadores fica para uma atualização futura.
- ✅ **Piglins e ouro:** vestindo uma peça de ouro (ou outra que acalma piglins), o JNPC não ataca piglins por iniciativa, a não ser que o piglin já esteja atrás dele; sem ouro vestido (mesmo com ouro na mochila), luta. O piglin bruto ignora o ouro, como no jogo. Testado: os quatro casos.
- ✅ **Espera depois da fuga:** acabada a fuga, o JNPC fica parado olhando para onde estava o perigo por 5 s (`raids.after_flee_wait_seconds`); enquanto o perigo continua vivo e à vista, a espera se renova, até 60 s (`raids.after_flee_max_wait_seconds`). Testado: fugiu do ciclope e ficou observando a 45–50 blocos, vida cheia (antes, voltava à base e era pego).
- ✅ **Beira alta na fuga:** fugindo, com uma queda de 4 blocos ou mais ao lado (`raids.edge_drop_blocks`), o JNPC se considera encurralado e se defende ali, em vez de arriscar cair. Testado: plataforma 3x3 a 5 blocos do chão, pillager embaixo: abatido com o arco, sem dano e sem queda.
- ✅ **Ritmo do golpe:** depois que a barra de ataque enche, o JNPC ainda espera 0,75 s (`combat.melee_extra_delay_seconds`) antes de bater, ao vivo e na conta longe. Antes ele batia no ritmo máximo da arma, rápido demais.
- ✅ Joga poções de arremesso benéficas: cura com vida baixa, resistência ao fogo, respiração aquática e buffs no início da luta. Nunca joga se houver monstro no raio do respingo.
- ✅ Com vida baixa, para de atacar e se afasta.

### Cena 5. Pillagers (Fase 2)
- ✅ Foge de pillagers e companhia (tag `jnpc_flee_from`) e evita a área por 5 min. Encurralado, se defende.
- ✅ Com Mau Presságio, evita áreas de vila, sem disparar raid com o jogador offline.

### Cena 6. Minerar e coletar (Fase 3)
- ✅ `minerar <alvo> [raio]` / `coletar <alvo> [raio]`: alvo por apelido ("carvão", "madeira", "pedra") ou por tag. Funciona com blocos de outros mods.
- ✅ Só blocos à mostra, sem cavar túneis, com até 2 "blocos de acesso" para chegar a um veio já começado.
- ✅ Escolhe a ferramenta mais rápida; não usa ferramenta quase quebrada; Fortuna e Toque Suave valem.
- ✅ Não quebra bloco encostado em lava nem o bloco em que está pisando: fica ao lado e quebra de lado, sem cavar buraco para baixo de si.
- ✅ Quebra pelo caminho normal do jogador, então proteção de spawn, claims e logs funcionam.

### Cena 7. Caçar (Fase 3)
- ✅ `caçar [alvo] [raio]`: um animal a cada 2 min. Animal que foge 3 vezes é deixado de lado. A tarefa acaba quando não sobra animal.

### Cena 8. Fome (Fase 3)
- ✅ Come da comida que menos enche para a que mais enche, sem desperdício. Ferido, come antes para regenerar.
- ✅ Só come em segurança: fugindo, lutando ou atacado há pouco, espera o perigo passar, a menos que a vida esteja abaixo de 6 corações (`hunger.danger_eat_health`); aí come para a regeneração voltar e ele sobreviver.
- ✅ Sem comida: patrulha 10 min, fica 2 min parado, fala uma frase dramática no chat e sai de vez.

### Cena 9. Bolsa e Baú de Expedição (Fase 3)
- ✅ Tudo que o JNPC junta vai para a bolsa de expedição, separada do inventário. No login, a bolsa vai para o inventário, e o que não couber vai para um baú de sobra.
- ✅ Bolsa cheia: o JNPC leva ao Baú de Expedição e continua a tarefa.
- ✅ Baú cheio, quebrado ou recusado: cria um baú temporário ao lado (máx. 3), que some quando fica vazio.
- ✅ Na patrulha, sem baú: 15 min só patrulhando e depois sai com uma fala.

### Cena 10. Longe dos jogadores (Fase 4)
- ✅ Sem jogador real por perto, o JNPC sai do mundo e vira só dados. Quando alguém chega perto, ele volta onde estaria.
- ✅ Longe, o tempo é calculado: fome, comida, lutas esperadas pelo perigo da área (bioma, estruturas, luz, dia e noite) e rendimento.
- ✅ Minerar e caçar longe por valor esperado: sorteio da loot table real, nada é quebrado nem morto no mundo.
- ✅ Patrulha pacífica longe: menos lutas esperadas, mas não nenhuma (encontro raro; `risk.pacific_encounter_multiplier`, padrão 0,25).
- ✅ Patrulha longe: na volta, a colheita e as árvores acontecem de verdade e aceleradas, 2 árvores por vez; as grandes somem aos poucos.
- ✅ Viagem para casa e ida ao Baú de Expedição longe; um jogador perto do caminho encontra o JNPC a pé.
- ✅ Terras desconhecidas (área não olhada): perigo sorteado, recompensas em dobro.
- 🟡 O jogador entrando com a bolsa cheia de drops das lutas longe.

### Cena 11. Combate e morte (Fase 4)
- ✅ Com arco ou besta e flechas, atira de longe; perto, usa a espada.
- ✅ O golpe que mataria o JNPC vira a "morte do JNPC":
  - sem keepInventory e sem lápide, perde de 60% a 80% da bolsa e os equipados perdem durabilidade;
  - com keepInventory e sem lápide, nada se perde, mas tudo perde durabilidade e o XP da bolsa chega pela metade;
  - com mod de lápide, o JNPC morre de verdade e a lápide aparece onde ele morreu (longe: onde ele estava, quando volta ao mundo para morrer). Sem keepInventory vai tudo para a lápide (inventário e bolsa); com keepInventory, só os itens da bolsa. O desgaste e a metade do XP da bolsa continuam valendo.
- ✅ O jogador volta na base, com vida e fome cheias, e recebe um aviso. Sem tela de morte.

### Cena 12. Equilíbrio (Fase 5)
- ✅ Itens do JNPC gastam 15% a mais, ao vivo e longe (config `balance.extra_wear`).
- ✅ Drops das lutas longe vão ao Baú de Expedição quando a bolsa enche.
- ✅ O JNPC trabalha a 70% da velocidade de um jogador (a ferramenta continua contando) e, a cada 3 h de sessão, cada bloco ou animal leva 15% a mais, até o piso de 40%. Ao vivo e longe; `/istillhere list` mostra o ritmo.
- ✅ Depois de 24 h de servidor ligado sem o jogador, o JNPC diz uma fala e vai embora de vez (ao vivo e longe; a bolsa fica para o jogador). Config `balance.inactivity_hours`.
- ✅ Limite de JNPCs (padrão 5, `balance.max_jnpcs`). Acima dele, quem desloga espera numa fila, sem fazer nada; abriu vaga, o primeiro da fila vira JNPC ao lado da cama. Entrar no servidor tira o jogador da fila.
- ✅ O JNPC não conta para dormir (a noite passa sem ele), não aparece no `/list` nem no número de jogadores do menu de servidores, e o tempo dele acordado não soma na "insônia" do jogador.
- 🟡 Nenhum Phantom nasce por causa do JNPC; o livro avisa que não é possível caçar Phantoms (o aviso foi testado; o nascimento, não).
- 🟡 Desgaste a mais da arma, do arco e da armadura nas lutas longe (mesma função, sem teste em jogo).

### Cena 12b. Expedição (Fase 5)
- ✅ Pisar num bioma ou estrutura (do jogo ou de mods) desbloqueia o lugar para expedições, com um aviso no chat que cada jogador pode desligar. O mod guarda uma "foto" do lugar: o perigo dos monstros de lá, os troncos e minérios, os animais e os baús fechados da estrutura.
- ✅ `expedição <lugar>`: o JNPC viaja pela conta até o lugar desbloqueado mais perto da base, trabalha lá (`expedition.work_minutes`), volta e guarda a bolsa no Baú de Expedição, seguindo para a próxima linha do livro.
- ✅ **Aviso sem Baú de Expedição:** se o livro tem uma linha `expedição` e o jogador não escolheu um Baú de Expedição, ele lê um aviso amarelo no chat ao entrar no servidor e ao fechar o livro. 🟡 O aviso na hora de desconectar (uma tela no cliente) fica para a Fase 7.
- ✅ Recompensa pelo lugar real: troncos, minérios e caça pela foto, e os baús da estrutura sorteados pelas loot tables deles (inclusive baús e areia suspeita do Lootr). Mais perigo e lugares difíceis (`expedition.place_difficulty`) rendem mais. Os baús só rendem de novo depois de `expedition.loot_cooldown_hours`.
- ✅ `expedição desconhecida`: um lugar já gerado do mundo, desbloqueado por qualquer jogador, de preferência um que o dono ainda não conhece; mais lutas (x1,5) e mais recompensa (x2). Sem nenhum lugar no servidor, vai a um ponto sorteado longe da base, só com lutas.
- ✅ Livro com lugar ainda não desbloqueado: erro no chat e a linha vira `expedição desconhecida`.
- ✅ Entrar no servidor no meio de uma expedição: o jogador aparece na base.
- 🟡 Correção do livro e login no meio da expedição: falta o teste com o cliente editando o livro.

### Cena 13. Para o host do servidor
- ✅ `/ish list` mostra os JNPCs pelo nome (sem o UUID). `/ish debug tools <jogador>` dá ferramentas de teste inquebráveis (itens do jogo com o nome "Debug ...").
- ✅ `/istillhere <área> <chave> [valor]` muda as regras sem reiniciar. As áreas são follow, potions, patrol, raids, combat, hunt, hunger, gather, far, risk, balance e radar.
- ✅ Configuração completa: distâncias de combate, creeper, arco e escudo, fuga dos pillagers, alcance das poções, regras da caça, escada caracol, folhas do replantio, terras desconhecidas e outros 41 valores saíram do código para a config.
- ✅ `/istillhere list` e `/istillhere clear <jogador>`. Todos os comandos têm a forma curta `/ish`.
- ✅ `/ish debug tp <jogador> <x y z>` (ou `here`) traz o JNPC de volta à área de testes.
- ✅ **Radar dos JNPCs** (ferramenta de debug, fora do release; para ver o que os JNPCs longe dos jogadores fazem): com `/istillhere radar enabled true`, o servidor grava `radar.json` na pasta do mundo e a página `tools/radar/radar.html` mostra os JNPCs (trabalhando, longe ou viajando), a base, o raio da tarefa, os jogadores e a fila, com rastros, replay do histórico e modo demonstração. Privacidade: coordenadas deslocadas por padrão, nomes anônimos e jogadores de fora são opcionais. Viagens mostram o destino (casa, lugar da expedição ou baú), e `radar.html?src=...` abre já ao vivo por um servidor web local. Cada cartão tem o **log de ações** do JNPC: troca de ação, itens coletados, golpes dados e levados, mobs mortos, comida, viagens, saída para longe e o resumo da sessão longe, com a idade de cada linha.
- ✅ Apelidos de alvo, falas do JNPC, comidas proibidas e blocos da torre podem ser trocados por datapack.

### Compatibilidade com o All The Mods 11 (Fase 5, etapa 8; testado com os mods do pack)
- ✅ **Lápide (Epitaphs):** com o mod instalado, o JNPC morre de verdade e a lápide aparece onde ele morreu, com os itens (sem keepInventory: tudo; com keepInventory: só a bolsa). O jogador entra na base, com vida cheia, e lê onde está a lápide. A próxima morte do jogador real também gera lápide normalmente.
- ✅ **Lápide no login (confirmado pelo usuário):** se o JNPC morreu longe e o jogador entra antes de o JNPC voltar ao mundo (caso raro), não há lápide: vale a regra "guarda os itens" (desgaste e metade do XP da bolsa).
- ❌ **Waypoint de morte:** a morte do JNPC não marca waypoint (nenhum mod de mapa instalado no teste; os de mapa marcam a morte no cliente, que estava fora). O aviso do login diz as coordenadas da lápide.
- ✅ **XP, Curios e mensagem na morte com lápide (confirmados pelo usuário):** sem keepInventory, o XP cai em orbes onde o JNPC morreu; os itens do Curios vão para a lápide mesmo com keepInventory (o mod de lápide os lê direto); a mensagem de morte aparece no chat para todos.
- ✅ **Claims (FTB Chunks):** dentro do claim de outro time, o JNPC não quebra blocos, não abre o Baú de Expedição e não põe baú temporário. Ele desiste do bloco uma vez, sem ficar tentando.
- ✅ **Armazenamentos de mods como Baú de Expedição:** baú e barril do Sophisticated Storage e gaveta do Functional Storage recebem a bolsa inteira. A "interface" do Refined Storage e do AE2 recebe 9 pilhas por vez (passa para a rede aos poucos), e o resto vai para um baú temporário, como num baú cheio.
- ✅ **Comida dentro de mochilas (opção B):** sem comida solta no inventário, o JNPC come a de dentro de itens com inventário (mochilas de mods, caixa de shulker), ao vivo e na conta longe. Primeiro a comida solta. Testado com a mochila do Sophisticated Backpacks (depois de aberta uma vez).
- ✅ **Baús do Lootr:** não podem ser escolhidos como Baú de Expedição (cada jogador vê um conteúdo próprio neles). Tag `jnpc_chest_refused`.
- ✅ **ToolBelt:** o cinto já tem inventário sem ser aberto, então não recebe o aviso abaixo.
- ✅ **Baú de Expedição com funil embaixo ("baú infinito"):** o JNPC reconhece o baú normalmente. Se ele voltar antes de o funil esvaziar o baú, guarda o que cabe e põe o resto num baú temporário, como num baú cheio. 🟡 O funil só funciona com um jogador por perto: com o JNPC longe, ele para.
- ✅ **Estatísticas do jogo:** o JNPC não soma nenhuma estatística ao jogador (blocos minerados, distância andada...), então missões de estatística e placares não andam com o jogador offline.
- ✅ **Spice of Life (diário de comidas):** o que o JNPC come não entra no diário do jogador.
- ✅ **Só com o I Still Here:** sem nenhum outro mod instalado, tudo funciona; as compatibilidades acima só entram quando o mod delas está presente.
- ✅ **Elites e invasores do Apotheosis longe:** nas lutas longe, um monstro pode ser um elite ou um invasor (chefe), com as chances e os bônus dos dados do Apotheosis e o nível de mundo do dono (no Haven não há invasores). Um invasor derrotado deixa os despojos de chefe (gemas, sigilos) na bolsa. Config `risk.apotheosis_mobs` e `risk.apotheosis_chance_multiplier`. 🟡 O equipamento deles ainda não conta na força.
- ✅ **Encantamentos do Apothic Enchanting:** os níveis maiores (Inquebrável VIII, Eficiência IX, Fortuna VIII, Afiação IX...) valem ao vivo e longe. Os efeitos novos que agem por evento (Fervor do Minerador, Dádiva da Terra, Saqueador, Crescendo de Virotes) valem ao vivo e longe: a conta longe dispara os mesmos eventos do NeoForge. A espada com Conhecimento das Eras é evitada fora do seguir. A Motosserra não age no JNPC. 🟡 O Remendo não repara com o XP do JNPC (o XP vai para a bolsa, sem orbes). Lista completa em `ANALISE_APOTHIC_ENCHANTING.md`.
- ✅ **Corações extras:** com mais vida máxima (Heart Canisters, Apotheosis), o "comer em perigo só com pouca vida" sobe na mesma proporção.
- ✅ **Ferramentas do cinto (ToolBelt):** o JNPC usa as ferramentas guardadas no cinto, no inventário ou vestido no Curios. A melhor ferramenta sai do cinto, é usada e volta para o mesmo lugar quando a quebra acaba. Outros cintos podem entrar pela tag `jnpc_tool_containers`. 🟡 O espaço de cinto próprio do ToolBelt (sem o Curios) ainda não é lido, e as armas do cinto não entram nas lutas.
- ✅ **Ímãs (Simple Magnets) e Clumps:** um ímã ligado no JNPC não traz itens nem XP para ele (o JNPC não pega nada do chão, e o XP das orbes vai para um jogador real perto, como antes). Com o Clumps (orbes juntas) também.
- ✅ **Mochila vestida (Curios):** a mochila no espaço de costas do Curios também serve de despensa: o JNPC come dela como das mochilas do inventário.
- ✅ **Ferramentas de mods:** o JNPC escolhe e usa picaretas do Just Dire Things e do Silent Gear (gastando a durabilidade delas). Uma ferramenta que no próprio mod não serve para o bloco (por exemplo uma picareta de slime do Silent Gear, mais lenta que a mão) é recusada, como faria um jogador.
- ✅ **FTB Quests e Apotheosis:** o JNPC não completa nem avança missões. O FTB Quests já ignora jogadores falsos (matar, coletar, dimensão, abrir baú); os níveis de mundo do Apotheosis são liberados por conquistas, que o JNPC não ganha. 🟡 As estatísticas do jogo continuam contando (decisão antiga), e missões de estatística as leem: ver `PROXIMOS_PASSOS.md`.
- ✅ **Áreas de dragão (Ice and Fire):** perto de um ninho ou caverna de dragão, longe dos jogadores, há lutas contra dragão com a mesma conta de dano dos outros monstros: o dragão tem a idade e a cor do ninho (ou da caverna), e o equipamento do JNPC decide a luta. Vencer dá os despojos do corpo (escamas da cor certa, carne, ossos) e o coração; a luta fatal não dá nada. Um dragão que o equipamento não fere é evitado. Testado no ninho de dragão elétrico: netherite com Afiação V morre; com Afiação 30, 11 dragões derrotados em uma sessão, com escamas elétricas, 11 corações e 1650 de XP.
- ✅ **Equipamento de mods na luta longe:** encantamentos, afixos do Apotheosis e acessórios do Curios que mudam atributos (vida, armadura, velocidade e dano de ataque) entram na conta das lutas longe. 🟡 Bônus que só agem na hora do golpe (Power Glove, dano de fogo ou raio de afixos) ainda não contam. A armadura vestida conta desde o login (antes, a conta feita no login ignorava a armadura e o JNPC levava quase o triplo de dano).
- ✅ **Aviso da mochila nunca aberta:** ao pegar uma mochila que ainda não foi aberta (o armazenamento dela só existe depois da primeira abertura), o jogador lê no chat, com o nome do item, que precisa abri-lo uma vez para o JNPC usá-lo (vale para qualquer item com armazenamento). O aviso pode ser desligado em Esc > Mods > I Still Here > Config (opção do cliente de cada jogador).

---

## Parte 2 — O que está planejado

### Fase 5 — Equilíbrio: concluída em 2026-12-08
Feitos no fechamento: mochila do Sophisticated Backpacks (comeu de dentro depois de aberta), baú infinito, monstros hostis e neutros (4 rodadas), piglins e ouro, árvores de mods.

Ficaram para "Atualizações futuras" do `DESIGN.md`: lista de bloqueio configurável e baú duplo construído pelo JNPC. Acompanhamento completo, fase por fase: seção "Acompanhamento das fases" do `DESIGN.md`.

Testes que ficaram para a fase de testes visuais (antes do primeiro grande release):
- ⬜ Corte de todas as árvores do Minecraft vanilla, ao vivo e longe (e decidir o corte das vinhas da selva com tesoura).
- ⬜ Perigo longe: a conta do risco contra o equipamento, com a morte e a punição na bolsa.
- ⬜ Mais testes contra jogadores reais.

### Fase 6 — Eventos (próxima fase)
- ⬜ Pedido de Socorro: o JNPC em perigo, perto de um jogador, avisa com fogos ou chifre; quem ajuda ganha recompensa.
- ⬜ Diário de Expedição: livro com o relato da sessão ao entrar, incluindo a árvore grande que ficou pela metade.
- ⬜ Outros eventos propostos: encontro entre JNPCs, achado de exploração, contratempos, presença na base.

### Fase 7 — Cliente
- ⬜ Tela com botões para o To Do List; itens e blocos com visual próprio.

### Depois da Fase 7 — Família de mods (decisão de 2026-12-07)
- ⬜ **ISH Core:** mod-biblioteca com as partes reaproveitáveis da IA (andar, quebrar blocos respeitando claims, lutar, poções, fugir, bolsa e baús, simulação longe).
- ⬜ **API pública:** outros mods (do usuário ou de outros desenvolvedores) registram tarefas novas e são avisados do que o JNPC faz.
- ⬜ O I Still Here reorganizado para usar o Core, com o mesmo comportamento de antes.

## Atualização antes do release final
- 🟡 Chamar o jogador de "Jogador" (nunca "dono"), com um comando para escolher como ser chamado. Feito: nenhum texto do mod usa mais a palavra (falas, avisos, config, comentários). Falta: o comando.

### Versão beta 0.2 (depois do primeiro grande release)
- ⬜ Falas do JNPC na voz dele, como um ser vivo daquele mundo.

- ⬜ Blocos para chamar, invocar ou negociar com o JNPC.
- ⬜ Ao ir embora, o JNPC para e joga uma Ender Pearl visual para justificar o sumiço.
- ⬜ Interação jogador × JNPC: ver a bolsa e o estado atual dele.
- ⬜ Debug no nome do JNPC: tarefa atual, espaços da bolsa, fome e vida.
- ⬜ **Safe Zones:** áreas em que o JNPC nunca quebra nada, mesmo com tarefa no livro.
- ⬜ **Tarefas cotidianas de base**, primeiro só visual: assar na fornalha, olhar os animais, brincar com os pets, ler perto das estantes, tomar leite com biscoitos.
- ⬜ Comportamento próprio perto do Warden.
- ✅ ~~Tarefa "expedição": explorar longe da base atrás de recursos raros.~~ Feita na Fase 5 (Cena 12b).
- ⬜ Reconhecer blocos de fungo e verruga do Nether naturais.
- ⬜ Replantio das plantas extras (cacau, frutas, flor-tocha, jarro).
- ⬜ O JNPC dormindo na cama enquanto espera na fila.
- ⬜ O JNPC dormir sozinho à noite (zerando a insônia), a analisar.
- ⬜ Tarefa para caçar mobs hostis (análise feita; falta decidir a palavra, os mobs e o freio anti-farm).
- ⬜ Esvaziar a bolsa no Baú de Expedição antes de uma tarefa que o leva para longe ou que deve encher a bolsa.