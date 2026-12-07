# I Still Here — mods do ATM11 para análise aprofundada

Lista de mods do All The Mods 11 (0.11.1-beta) que mexem em regras centrais do JNPC e precisam de uma análise própria, cada um numa conversa separada (pedido do usuário em 2026-12-07). Cada item diz o que analisar e por quê. Ao terminar uma análise, registre o resultado aqui (e as decisões no `PROXIMOS_PASSOS.md`).

Jars na pasta do ATM11: `%APPDATA%\.minecraft\versions\All the Mods 11 - ATM11 All the Mods 11-0.11.1-beta\mods`. Antes de copiar um jar para `run/mods`, `run/watcher/mods` e `run/bob/mods`, pergunte ao usuário.

#-- Anotações do Programados, todas as respostas estarão imediatamente escritas abaixo de cada item analisado inciando com >
---

## 1. Atributos e vida máxima

Mods: **Apotheosis**, **Apothic Attributes**, **AttributeFix**, **MaxHealthFix**, **Baubley Heart Canisters** (e as joias do Iron's Jewelry e os artefatos do Artifacts, que também dão atributos).

O que analisar:
- **Risco e combate longe (`FarCombat`, `DangerScanner`):** a conta usa a armadura e a melhor arma do JNPC. Afixos do Apotheosis (dano extra, roubo de vida, chance de crítico), atributos novos (Apothic Attributes) e joias mudam o dano real. A conta longe precisa ler esses atributos, ou o JNPC longe fica mais fraco (ou mais forte) do que ao vivo.
> Sim, todos os atributos, mesmo que modificados pelos mods da familia Apotheosis, são lidos e usados nos calculos, mesmo que absurdos.
- **Achado do teste de 2026-12-07 (Ice and Fire e equipamentos):** os atributos já entram na conta longe, inclusive os de acessórios do Curios (`FarCombat.withWeapon`). Ficam de fora os bônus que o mod aplica na hora do golpe por evento de dano, sem atributo: Power Glove (Artifacts), dano de fogo, raio e veneno de afixos (infernal, thunderstruck, caustic). Tabela no `PROXIMOS_PASSOS.md` ("Equipamento de mods na conta longe").
- **Vida acima de 20:** com corações extras (Heart Canisters, MaxHealthFix), conferir os pontos que supõem 20 de vida: `hunger.danger_eat_health` (comer em perigo abaixo de 6 corações), "a vida não volta abaixo de 18" no `FarClock`, e o renascimento (`JnpcDeath.reviveLikeRespawn` usa `getMaxHealth`, ok).
> Subir a quantidade de corações para regenerar a vída gradualmente conforme a vida aumenta, proporcionalmente de 6 e 20.
- **Monstros do Apotheosis:** chefes e "elites" com afixos aparecem pelas regras de spawn? Se sim, a conta de perigo os trata como monstros comuns, mas eles batem muito mais forte. Talvez uma tag ou um multiplicador.
> Sim, eles aparecem pela regra de spawn e devem ser levados em conta para calculos de expedições e viagens longe.
- **Níveis de mundo (World Tiers):** são liberados por conquistas; o JNPC não ganha conquistas, então não sobe o nível. Conferir se o nível do dono muda o perigo e os despojos longe.
> Exatamente. Siga estas recomendações
- **Encantamentos novos (Apothic Enchanting):** desgaste, Inquebrável e encantamentos que agem na quebra de blocos.
> Preciso de uma lista com esses encantamentos e como eles se comportam para melhor analise.

## 2. Spice of Life: Carrot Edition (`solcarrot`)

O que analisar:
- O JNPC come sempre a comida que menos enche (regra do design). Cada comida nova comida pelo personagem conta para o "diário de comidas" do jogador e dá corações extras. O JNPC deve contar comidas novas para o jogador?
> Não.
- A vida máxima muda durante a expedição (ver item 1: pontos que supõem 20 de vida).
> Não. Os atributos do JNPC não mudam durante a expedição. O JNPC sempre herda os atributos mais recentes do ultimo logoff do jogador.
- A conta longe (`FarClock`) come sem passar pelo evento de comer do jogo: o solcarrot fica sabendo? Se não, há diferença entre ao vivo e longe.
> Não, o solcarrot não fica sabendo dos eventos, nenhum novo registro, conquista, mudança de atributo é aplicada ao JNPC ou ao Jogador enquanto o JNPC esta agindo.
- Decidir com o usuário e registrar no `PROXIMOS_PASSOS.md`.

---

## Também a decidir (não são análises longas)

- **Estatísticas e missões:** o JNPC não ganha conquistas, e o FTB Quests já o ignora (a biblioteca FTB trata como "jogador falso" qualquer classe filha de `ServerPlayer`): matar, coletar, dimensão e abrir baú não contam. Mas as **estatísticas** do jogo (blocos minerados, distância andada) continuam contando, por decisão da Fase 5, etapa 6, e as missões de estatística do FTB Quests leem essas estatísticas quando o jogador volta. Ver a pergunta no `PROXIMOS_PASSOS.md`.
> Se possivel, não contar mais para as estatisticas do jogo (blocos minerados, distância andada).
- **Escolher uma região para o JNPC explorar:** hoje as tarefas giram em volta da base (raio). Uma tarefa com coordenadas (ex.: "minerar ferro 32 em 1200 -340") seria uma funcionalidade nova, para planejar.
> Não serão escolhidas coordenadas exatas, apenas seleção por bioma, por limitação de GUI, estamos escolhendo o local da expedição por texto, mas assim que possivel iremos ter localizações fixas com valores para o jogador analisar e decidir a expedição.