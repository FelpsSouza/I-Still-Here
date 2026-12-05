I Still Here — Documento de Design

Dec 4, 2026 · @Felps

Visão geral

I Still Here é um mod multiplayer em que o personagem de um jogador deslogado continua no mundo como NPC (o JNPC) e executa tarefas simples por um tempo limitado.

| Campo | Valor | Notas |
| Nome | I Still Here | Título de trabalho |
| Tipo | Mod de Minecraft para multiplayer | Pensado para servidores |
| Conceito | Ao deslogar, o personagem vira JNPC: coleta recursos, minera, patrulha ou segue um jogador | Traz vida ao mundo |
| Escopo atual | Apenas JNPCs | NPCs genéricos ficam para um complemento à parte |
| Desenvolvimento | Claude Code, com ajustes conforme a necessidade | O autor não é especialista em Java |

Decisões técnicas

O loader, a versão do Minecraft e a forma de implementar o JNPC precisam ser fixados antes de programar, porque as APIs mudam entre versões.

| Item | Decisão atual | Observações |
| Loader | NeoForge | O modpack alvo, All The Mods, roda em NeoForge. As Fases 1 a 3 foram feitas antes em Fabric (tag v0.3.0-mc1.21.11) e estão sendo refeitas |
| Versão do Minecraft | 26.1.2 | A versão do All The Mods; fixar também no contexto do Claude Code |
| Modpack alvo | All The Mods (NeoForge 26.1.2) | Compatibilidade com os mods do pack é objetivo (testes na Fase 5) |
| Implementação do JNPC | Jogador falso (como no Carpet) | Decidido pelo autor; compatibilidade nativa com lápides, claims e gamerules |
| Alternativa | Entidade customizada | Mais controle de IA, mas exige integração manual com outros mods |
| Instalação | Cliente e servidor obrigatórios | Decidido pelo autor; pensado para modpacks; permite GUIs e materiais personalizados; jogadores sem o mod não entram |
| Dependências | Nenhuma obrigatória | Compatibilidade com outros mods é opcional |
| Testes | Servidor local com duas contas | Modo offline apenas para teste |

Ciclo do JNPC

O JNPC nasce no logout do jogador e some no login seguinte.

1. Logout: o servidor salva o estado do jogador e cria o JNPC com a skin, o inventário e o equipamento dele.
2. Offline: o JNPC executa as tarefas configuradas no livro To Do List, enquanto houver comida.
3. Sem comida: ele patrulha os arredores da base, fica parado um pouco e depois sai do servidor de vez (decidido na Fase 3).
4. Login: o JNPC é removido e o estado volta ao jogador.

| Campo | Valor | Notas |
| Dados salvos no logout | Posição, inventário, equipamento, sorte, livro To Do List, baú de expedição | Persistidos em NBT, para sobreviver a reinício do servidor |
| Duração máxima | Limitada pela comida do inventário | Ver seção de fome |
| Relatório ao logar | Diário de Expedição (proposto) | Resume tarefas e eventos |

Regras do ciclo decididas na Fase 1

| Caso | Comportamento | Notas |
| Transferência de estado | O JNPC nasce lendo o arquivo do jogador (playerdata/<uuid>.dat) e o salva ao sair; o jogador real carrega esse arquivo | Nunca existem duas entidades com o mesmo UUID: sem duplicação |
| Login com JNPC ativo | O JNPC é removido pelo caminho vanilla de "logado de outro lugar"; o jogador volta na posição do JNPC | |
| Desligamento do servidor | Quem estava online no desligamento não vira JNPC; JNPCs já ativos são salvos e recriados no próximo início | Decidido na Fase 1 |
| Crash do servidor | JNPCs da lista salva são recriados no início; sem JNPC órfão nem duplicação | Se o crash ocorrer entre um logout e a gravação da lista, aquele JNPC não volta (o jogador não perde nada) |
| Lista de jogadores (TAB) | O JNPC não aparece no TAB, mas a skin continua visível | Decidido na Fase 1 |
| Limite de jogadores | O JNPC não ocupa vaga no limite de jogadores do servidor | Evita que o dono fique preso do lado de fora |
| Mensagens de entrada e saída | O JNPC não gera "entrou/saiu do jogo" no chat | Decidido na Fase 1 |
| Jogador banido ou fora da whitelist | Não gera JNPC | Decidido na Fase 1 |
| Login no meio da criação do JNPC | A criação é cancelada | Entra e sai rápido não gera JNPC sobrando |
| Comandos de depuração | /istillhere list e /istillhere clear <jogador>, só para operadores | |

Simulação

Perto de um jogador o JNPC é uma entidade real com IA; longe, ele é só dados e o resultado é calculado quando o chunk carrega (simulação preguiçosa).

| Campo | Valor | Notas |
| Modo perto | Entidade real, age como um mob com simulação real da tarefa | Quando há jogador no alcance |
| Modo longe | Dados salvos; cálculo por tempo decorrido ao carregar o chunk | Evita carregar chunks só para o JNPC |
| Posição ao materializar | Onde ele estaria pela simulação | Nunca puxado para perto do jogador |
| Distância de ativação | Alcance de simulação do servidor | Distância em que o servidor simula entidades |
| Alterações no mundo (blocos minerados) | A definir | Fila aplicada ao carregar o chunk, ou área de trabalho definida |
| Teto de tempo simulado | Baseado no alimento no inventário do jogador | Também limitado pela comida |

Livro To Do List

O livro To Do List, entregue ao jogador no início, define as tarefas que o JNPC fará quando ele deslogar.

| Campo | Valor | Notas |
| Entrega | Ao iniciar o jogo (primeiro login) | Reposição se for perdido: Crafting (pena + livro + carne de animal, em qualquer grade de crafting 2x2) |
| Vínculo | Ao dono, pelo UUID guardado no item | Um livro por jogador |
| Seleção do baú | Shift + botão direito num baú ou bloco de armazenamento, com o livro na mão | Define o Baú de Expedição |
| Formato (MVP) | Livro com texto, lido pelo servidor | Mais simples de implementar; a tela pode vir depois |
| Formato (futuro) | Tela com botões | Possível porque o cliente é obrigatório |
| Validação | Ao fechar o livro; erros avisados no chat | Decidido na Fase 2: linha com erro é avisada e ignorada, as outras valem; raio opcional (padrão 16), acima do máximo da config (padrão 64) é reduzido com aviso |
| Item (Fase 2) | Livro e Pena comum, com nome próprio e marca escondida (UUID do dono) | Sem textura própria; tela na Fase 7 |
| Formato do texto (Fase 2) | Uma tarefa por linha, palavras em português ou inglês; a ordem das linhas é a prioridade | Ex.: "patrulhar 16", "seguir Bob" |

Tarefas

| Tarefa | Parâmetros | Status |
| Minerar | Alvo por apelido ou tag (ex.: "minerar carvão 16"), raio em volta da base | Implementada (Fase 3) |
| Coletar madeira | Alvo por apelido ou tag (ex.: "coletar madeira"), raio em volta da base | Implementada (Fase 3) |
| Patrulhar | Raio ao redor da base ou cama | Implementada (Fase 2) |
| Seguir como companion | Jogador alvo | Implementada (Fase 2) |

Regras de patrulha e seguir (decididas no início da Fase 2)

| Caso | Comportamento | Notas |
| Base | Ponto de respawn do jogador: cama (mundo normal) ou âncora de renascimento (Nether, com atividades no Nether); sem nenhum dos dois, o spawn original do mundo | A patrulha é sempre em volta da base |
| Alvo atravessa portal do Nether | O JNPC anda até o mesmo portal, atravessa (atraso natural do portal) e continua seguindo | Sem teleporte direto para perto do jogador |
| Alvo vai para o End ou para dimensão fora da lista permitida | O JNPC desiste e avisa o jogador seguido que não pode ir | Lista de dimensões permitidas configurável; padrão: mundo normal e Nether. Dimensões de outros mods tratadas como o End |
| Não chega ao portal em 10 s, ou alvo some sem portal (/tp, pérola, morte, logout) | O JNPC desiste | |
| Mensagem ao desistir | Do JNPC para o jogador seguido: "estou voltando para casa" (ou "não posso ir para lá") | |
| Voltar para casa | Anda visivelmente até não haver jogador por perto, some e "viaja" pela simulação preguiçosa (tempo = distância ÷ velocidade de caminhada); reaparece na base | Primeira peça da simulação preguiçosa, antecipada da Fase 4 |
| Dono entra durante a viagem | Aparece na base | Evita posição calculada dentro de bloco ou lava |
| Fome na Fase 2 | Congelada: o JNPC anda sem gastar comida | Substituída pela fome real na Fase 3 |
| Prioridade entre tarefas | Tarefa que não pode começar passa para a próxima linha; "seguir" só começa com o alvo online, na mesma dimensão e a até 48 blocos; tarefa abandonada não é tentada de novo até o dono relogar; sem tarefa sobrando, fica parado | Decidido durante a Fase 2 |
| Patrulha com o JNPC longe da base | Em outra dimensão ou a mais de 64 blocos da base: viagem para casa; mais perto, anda até a área | Decidido durante a Fase 2; distância configurável |
| Sumir na viagem para casa | "Por perto" = jogador real a até 48 blocos; se depois de 60 s ainda houver alguém perto, some assim mesmo | Decidido durante a Fase 2; valores configuráveis |
| Conquistas (advancements) | O JNPC não ganha conquistas em nome do dono nem gera anúncio no chat | Decidido no fim da Fase 2; o progresso que o dono já tinha fica intacto |
| Itens e XP do chão | O JNPC não pega itens, XP nem flechas do chão | Fase 2, para o dono voltar com inventário e XP idênticos; desde a Fase 3, o que ele quebra vai direto para a bolsa de expedição |
| Caça de animais | Animais selecionados | Proposto |
| Plantação e colheita | Raio ao redor da base | Proposto |

Regras de minerar e coletar (decididas na Fase 3)

| Caso | Comportamento | Notas |
| Formato no livro | "minerar <alvo> [raio]" e "coletar <alvo> [raio]" (inglês: mine, collect); as duas palavras fazem a mesma coisa | Raio padrão 16, máximo 32 (config) |
| Alvo | Apelido de um arquivo de dados que liga palavra a tag ("carvão" = #c:ores/coal), ou tag direta ("#c:ores/iron") | Apelidos sem acento e sem diferença de maiúsculas; o host acrescenta apelidos por datapack (data/<namespace>/jnpc_targets/) |
| Área | Cubo com o raio da tarefa em volta da base (também para cima e para baixo) | Só chunks já carregados |
| Sem túneis | Só blocos com uma face aberta que o JNPC consiga ver de onde está, como um jogador | Ao quebrar um bloco, os vizinhos que ficam à mostra entram na lista |
| Árvores | Só troncos ligados a folhas naturais (persistent=false); troncos de construção ficam | Sem replantar. Caules do Nether nunca contam como árvore natural |
| Ferramenta | A mais rápida do inventário para o bloco; sem ferramenta adequada a tarefa não começa | Troncos e terra (e variantes) podem ser quebrados com a mão |
| Durabilidade | Ferramenta com 10 ou menos de durabilidade não é usada | Configurável |
| Segurança | Não quebra bloco encostado em lava | |
| Quebra | Pelo caminho normal do jogador; drops pela loot table real (Fortuna e Toque Suave) | Proteção do spawn, claims e logs funcionam; bloco recusado não é tentado de novo na mesma tarefa |
| Fim da tarefa | Sem nada ao alcance, sem ferramenta ou com a bolsa cheia sem baú: leva a bolsa ao Baú de Expedição (se houver) e passa para a próxima linha | Bolsa cheia com baú: guarda e continua a mesma tarefa |
| Longe da base | Em outra dimensão ou a mais de 64 blocos: viagem para casa (igual à patrulha) | |

Campos de cada tarefa

| Campo | Descrição |
| Tipo | Minerar, coletar, patrulhar ou seguir |
| Alvo | Tag de blocos ou itens |
| Área | Centro e raio (base, cama ou coordenadas) |
| Prioridade | Ordem entre tarefas |
| Condição de parada | Ex.: voltar se a vida ficar abaixo de um percentual |

Fome e limite de tempo

O tempo que o JNPC trabalha é limitado pelo gasto real de comida do inventário do jogador.

| Campo | Valor | Notas |
| Limite de tempo | Gasto real de comida no inventário | Usa a mecânica de fome do jogo |
| Custo por tarefa | Além dos gastos normais do jogo: minerar e coletar, 1 ponto de fome a cada 1,5 min; patrulhar, seguir e voltar para casa, 1 ponto a cada 4 min; parado, nada | Decidido na Fase 3; configurável |
| Ordem de consumo | Da comida que enche menos a barra de fome para a que mais enche. | Ordem fixa, sem escolha do jogador |
| Quando come | Assim que a comida cabe inteira na barra (sem desperdício) | Decidido na Fase 3 |
| Comidas excluídas | Tag de datapack (jnpc_inedible): maçã dourada, maçã dourada encantada, fruta do coro, carne podre, olho de aranha, baiacu, ensopado suspeito | Decidido na Fase 3 |
| Piso da fome | "Sem comida" = nenhuma comida no inventário e fome ≤ 6; a fome nunca desce abaixo de 6 | Decidido na Fase 3; configurável |
| Sem comida (opção A) | Patrulha os arredores da base por 10 min | Decidido na Fase 3; configurável. Procurar comida de verdade fica para depois |
| Sem comida (opção B) | Depois da patrulha, fica 2 min parado e desloga de vez do servidor | Remove o JNPC e salva o estado; o dono volta onde o JNPC estava |
| Escolha entre A e B | A e depois B (decidido na Fase 3) | Ao sair, o JNPC fala no chat (só para quem estiver online) uma frase dramática sobre a fome, sorteada de uma lista configurável |

Risco e combate

O risco da expedição é calculado a partir da armadura e do DPS do jogador, e a punição por falha é parcial, nunca a perda total do inventário.

| Campo | Valor | Notas |
| Entradas do cálculo | Armadura (incluindo dureza e encantamentos) + DPS do jogador | Mais o perigo da área e do horário |
| Modo perto | Combate real, com a IA da entidade |  |
| Modo longe | Valor esperado: dano recebido, tempo para matar cada mob, encontros por hora | Sem simular golpe a golpe |
| Mobs prováveis | Pelo bioma, profundidade e horário | Tabela: A definir |
| Aleatoriedade | Sorteio com base nos valores esperados | Variação entre expedições |
| Resultados | Vida restante, durabilidade gasta, drops |  |
| Punição | Perda parcial dos itens da bolsa de expedição | Percentual: 60% a 80%; com a gamerule keepInventory ativa, 30% a 80%; com mod de lápide, 100% e gera lápide. Prioridade: mod de lápide > keepInventory > valor padrão; o mod de lápide sobrepõe o keepInventory se ambos estiverem ativos |
| Inventário original | Protegido; sofre apenas desgaste |  |

Morte e drops

Quando o JNPC morre, os itens caem normalmente, seguindo as regras de qualquer mod de lápide ou gamerule ativo.

| Campo | Valor | Notas |
| Drops | Caem normalmente no local |  |
| Mods de lápide | Seguir a regra do mod instalado | Compatibilidade nativa se o JNPC for jogador falso |
| Gamerules | Respeitar (ex.: keepInventory) |  |
| Efeito no jogador real | Perda parcial de XP e durabilidade severa nos itens. | O jogador é eliminado ao entrar no servidor, seguindo as regras de morte padrão do jogo |
| Retorno ao logar após a morte | Primeiro calcula os gastos do JNPC; ao entrar, o jogador é eliminado. Tela de morte com a mensagem "Morto durante a expedição por [entidade que matou o jogador]" | Respawn padrão do jogo |
| Abate ao logar | A eliminação do jogador não solta de novo os itens que o JNPC já perdeu | Evita cobrança dupla de itens, XP e durabilidade |

Baús

O JNPC guarda o que coleta num Baú de Expedição escolhido pelo jogador e pode construir, no máximo, um baú duplo próprio.

| Campo | Baú de Expedição | Baú construído pelo JNPC |
| Origem | Qualquer baú ou bloco de armazenamento, selecionado com Shift + botão direito segurando o To Do List | Construído pelo JNPC quando o baú de expedição enche |
| Quantidade (por enquanto) | 1 | 1 baú duplo (2 baús) |
| Materiais | Não se aplica | Madeira procurada nos baús perto de uma crafting table no perímetro da base |
| Baú cheio | O JNPC para de coletar, ou usa o baú construído |  |
| Compatibilidade | API de inventário do loader | Funciona com baús e barris de outros mods |

| Caso | Comportamento |
| Baú destruído | Usar a regra do baú duplo |
| Chunk do baú descarregado | Forçar chunk loading para renderizar o baú |
| Baú em outra dimensão | Simular a caminhada do jogador até o baú, caso haja acesso a portais; se não houver acesso ao baú em outra dimensão, é gerado um baú capaz de armazenar os itens da expedição ao lado do jogador quando o jogador real fizer login. |
| Permissão de acesso | Só baús que o jogador já poderia abrir normalmente; checado na seleção e a cada depósito, com aviso no chat se for recusado |

Regras da bolsa e do Baú de Expedição decididas na Fase 3

| Caso | Comportamento | Notas |
| Bolsa de expedição | Guardada no arquivo do jogador, junto com o inventário; 27 espaços | Configurável |
| XP dos blocos | Guardado na bolsa e entregue ao dono no login | Não vai para o baú |
| Entrega no login | Itens da bolsa vão para o inventário do dono; o que não couber vai para um baú de sobra | Sem lugar livre, a sobra cai aos pés do dono |
| Baú de sobra | Gerado no bloco livre mais próximo, num raio de 5 blocos; só o dono abre na primeira vez, depois qualquer um; some (sem dropar o bloco) quando é fechado vazio; não pode ser quebrado | Nenhum item se perde |
| Escolha do baú | Só o dono do livro escolhe; livro sem dono passa a ser de quem escolheu; o baú fica gravado no livro | Baú trancado é sempre recusado na escolha (a mão está com o livro) |
| Armazenamentos aceitos | Qualquer um que a API de inventário do loader reconhece (capabilities de itens no NeoForge) (baú, barril, baús de outros mods) | Armazenamento de outro mod sem tela conta como recusado |
| Quando deposita | Quando a bolsa enche (depois continua a mesma tarefa) e ao terminar cada minerar/coletar | |
| Depósito | O JNPC anda até o baú e o abre como um jogador (tranca e claims valem) | Na Fase 3, só a pé, na mesma dimensão e a até 64 blocos |
| Baú cheio, destruído, recusado ou inalcançável | O JNPC passa para a próxima tarefa; o que não coube fica na bolsa | O dono recebe um aviso no chat no próximo login (no máximo 10 avisos guardados) |
| Baú duplo construído pelo JNPC | Fica para a Fase 5 | |

Anti-farm

A progressão offline é a recompensa do mod; os mecanismos abaixo só impedem exploração sem limites.

| Mecanismo | Valor | Status |
| Bolsa de expedição separada | Punição recai só sobre o que o JNPC coletou | Decidido |
| Chance de punição ligada ao risco | Armadura + DPS vs perigo da área | Decidido |
| Baú cheio para a coleta | Limite natural de coleta | Decidido |
| Rendimento decrescente por tempo | Reduzir o desempenho em 15% a cada 3 horas de JNPC em funcionamento | Proposto |
| Rendimento decrescente por área | Perigo da área | Proposto |
| Eficiência menor que a do jogador ativo | 70% + qualidade dos itens, encantamentos e buffs | Proposto |
| Desgaste de ferramentas, arma e armadura | 15% maior para o JNPC | Proposto |
| Itens raros restritos (ex.: ancient debris, spawners) | Raridade comum | Proposto |
| Limite de JNPCs ativos no servidor | Definido pelo host do servidor | Proposto |
| Descanso após sessão offline longa | Com 24 horas ou mais de inatividade, o JNPC não realiza mais as tarefas | Proposto |

Compatibilidade com outros mods

O mod é orientado a dados, sem listar blocos ou itens específicos no código, para funcionar com blocos, minérios e madeiras de outros mods.

| Mecanismo | Como funciona | Status |
| Tags em vez de IDs | Tarefas usam tags (ex.: minérios, troncos); mods que seguem a convenção entram sozinhos | Implementado (Fase 3) |
| Loot tables reais | Ao quebrar um bloco, usa a loot table dele com a ferramenta carregada; Fortuna e Toque Suave funcionam | Implementado (Fase 3) |
| Nível de ferramenta | Usa as tags de mineração e de ferramenta necessária | Implementado (Fase 3) |
| Lista de bloqueio configurável | Datapack ou config; por padrão exclui blocos com BlockEntity e blocos especiais | Planejado |
| Proteção de terreno | Jogador falso quebra blocos pelo caminho normal; mods de claim e log funcionam | Implementado (Fase 3); teste com mods de claim pendente |
| Armazenamento | API de inventário do loader, não checagem de tipo de baú | Implementado (Fase 3) |
| Mods que derrubam a árvore inteira (tipo Tree Capitator) | O JNPC confere o bloco de novo antes de quebrar e antes de contar como quebrado | Implementado (Fase 3); teste com esses mods pendente |
| Mods com mineração própria | Ajuste caso a caso | A definir |

Eventos aleatórios

Os eventos são raros, com cooldown, e servem para mostrar que o mundo não está vazio; o primeiro definido é o Pedido de Socorro.

Estrutura de cada evento

| Campo | Descrição |
| Id | Nome único do evento |
| Condições | Bioma, horário, tarefa atual, risco |
| Chance | Percentual configurável |
| Cooldown | Tempo mínimo entre ocorrências |
| Efeito | O que acontece com o JNPC e o mundo |
| Recompensa | Loot table (ver seção de recompensas) |
| Fatores da chance | Tempo offline (quanto mais tempo, mais fácil encontrar o JNPC na base) e tarefa atual (patrulhando ou trabalhando na base = mais chance; andando pelo mundo = menos chance) |

Lista de eventos

| Evento | Resumo | Chance | Status |
| Pedido de Socorro | JNPC em perigo; jogador próximo pode ajudar | Risco da expedição + sorte do dono | Decidido |
| Encontro entre JNPCs | Dois JNPCs se cruzam e dividem comida ou conversam | 15% | Proposto |
| Achado de exploração | JNPC encontra estrutura ou baú e deixa item raro no baú de expedição | 6% | Proposto |
| Contratempos | Ferramenta quebra, tempestade, JNPC se perde | 5% | Proposto |
| Presença na base | JNPC patrulha, rega plantação ou fica perto da cama | 60% (cresce com o tempo offline) | Proposto |
| Diário de Expedição | Livro com o relato ao logar | Sempre | Proposto |

Pedido de Socorro

| Campo | Valor | Notas |
| Quando acontece | Só ao vivo, com jogador por perto | Evolução futura: estado de perigo com tempo, mesmo longe |
| Onde acontece | Onde o JNPC já estaria | Não puxar o JNPC para perto do jogador |
| Frequência | Risco da expedição + sorte do dono | Sorte guardada no logout |
| Efeito da ajuda | Bônus aleatório na taxa de sucesso do JNPC, com mínimo conforme a dificuldade | Teto de sucesso: A definir (sugestão: 95%) |
| Aviso | JNPC usa fogos de artifício ou chifre de bode, se tiver | Fogos são consumidos; cooldown entre avisos: 2s |
| Recompensa do ajudante | Loot table, para quem não é o dono | O dono é beneficiado pelo sucesso do JNPC |
| Cooldown por ajudante | 360 minutos | Evita farm entre amigos ou contas |

Recompensas e loot tables

As recompensas dos eventos são loot tables em JSON que já usam o atributo de sorte e podem apontar para loot tables de outros mods.

| Campo | Valor | Notas |
| Formato | Loot table em JSON (datapack) | Editável sem recompilar |
| Sorte | Atributo de sorte do vanilla | Valor do dono guardado no logout; efeitos de poção expiram offline |
| Loot de outros mods | Referência por identificador | Se o mod não estiver instalado, usa a tabela padrão |
| Tabela padrão | XP suficiente para subir 3 níveis do jogador que ajudou, 15 pães e 3 esmeraldas | Ex.: um pouco de XP, comida, ferro ou esmeraldas |
| Recompensa do Pedido de Socorro | Tabela aleatória com base no nível de sorte. Somente itens coletáveis naquela região, como madeira, itens de caça, minérios, drops de monstros etc. | Vai para o ajudante que não é o dono |

Roadmap em fases

O desenvolvimento começa por um MVP simples (JNPC no logout e no login) e só depois ganha tarefas, simulação, risco e eventos.

| Fase | Objetivo | Entregas | Status |
| 1. MVP | JNPC aparece no logout e some no login | Skin, inventário e equipamento copiados; estado salvo em NBT | Concluída em Fabric 1.21.11 (2026-12-04); a refazer em NeoForge 26.1.2 (atual) |
| 2. Livro | Configurar tarefas pelo To Do List | Entrega do livro, leitura do texto, patrulhar e seguir | Concluída em Fabric 1.21.11 (2026-12-04); a refazer em NeoForge 26.1.2 |
| 3. Coleta | JNPC trabalha de verdade | Minerar e coletar por tag, Baú de Expedição, consumo de fome | Concluída em Fabric 1.21.11 (2026-12-04); a refazer em NeoForge 26.1.2 |
| 4. Longe | Simulação preguiçosa | Cálculo por tempo decorrido, risco, combate esperado, morte | Não iniciada |
| 5. Equilíbrio | Anti-farm e compatibilidade | Rendimento decrescente, desgaste, lista de bloqueio, testes com outros mods | Não iniciada |
| 6. Eventos | Vida ao mundo | Pedido de Socorro, aviso com fogos e chifre, Diário de Expedição | Não iniciada |
| 7. Cliente | GUIs e materiais personalizados | Tela do To Do List, itens e blocos com visual próprio | Não iniciada |

Questões em aberto e ideias futuras

Estas decisões ainda precisam de resposta antes ou durante o desenvolvimento.

- [x] Loader (Fabric ou NeoForge): NeoForge 26.1.2, por causa do All The Mods
- [x] Jogador falso ou entidade customizada
- [x] Efeito no jogador real quando o JNPC morre
- [x] Comportamento com baú destruído, em chunk descarregado ou em outra dimensão
- [ ] Vários JNPCs ao mesmo tempo: limite e impacto no servidor
- [ ] JNPCs contam para o sono (playersSleepingPercentage) e para o /list do vanilla (proposto: Fase 5)
- [x] Teto de horas offline e percentuais do anti-farm
- [x] Sem comida: patrulhar ou deslogar (fixo, configuração do servidor ou do livro)
- [x] Reposição do livro To Do List se for perdido

Ideias futuras

| Ideia | Notas |
| NPCs genéricos | Complemento à parte, fora deste mod |
| Tela com botões para o To Do List | Possível porque o cliente é obrigatório |
| Estado de perigo com tempo no Pedido de Socorro | Permite ajuda mesmo com a simulação longe |
| Recompensas dinâmicas mais elaboradas | Aprofundar sorte e integração com loots de outros mods |
| Rendimento decrescente por repetição na mesma área | Mudar se o farm no mesmo ponto virar problema; por enquanto o rendimento por área segue o perigo da área |
