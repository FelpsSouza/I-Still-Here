# Prioridades de tarefas

Lista para o usuário organizar. **Como usar:** mude a ordem das linhas dentro de cada bloco (a de cima é feita primeiro), mova itens entre os blocos ou marque `[x]` no que não quer mais. O Claude lê este arquivo antes de escolher o próximo trabalho e não reordena nada sozinho; itens novos entram em **"A classificar"**.

Legenda: 🐞 defeito · ✨ funcionalidade nova · 🧪 teste · 📄 documentação · ❓ precisa de resposta sua

Atualizado em 2026-12-07.

---

## Agora (em andamento)

- [ ] ✨ **Pontes agachado** (aprovado): o JNPC põe blocos na beira de um buraco ou da água, como um jogador. Ponte só para um tronco é desmontada depois; ponte para outro lugar (ex.: o outro lado de uma ravina) fica no mundo.
- [ ] 📄 Documentar e commitar o modo pacífico, o `/ish`, o `/ish debug tp` e a correção da patrulha "esquecida" no corte de árvore (código pronto e testado).

## Próximas

- [ ] 🐞 **Oscilação depois da fuga:** ao perder o monstro de vista, o JNPC volta ao trabalho por 1 s e foge de novo. Proposta: depois de uma fuga, esperar alguns segundos longe do perigo antes de retomar a tarefa (valor na config).
- [ ] 🐞 **Queda da plataforma na fuga:** fugindo de flechas, o JNPC caiu 8 blocos. Proposta: na fuga, preferir caminhos sem beira alta e andar agachado perto de beiras (como na ponte).
- [ ] 🧪 Testes do fechamento da Fase 5: baú infinito; corte de todas as árvores do jogo (e revisar as vinhas da selva); mobs hostis e neutros; piglins com armadura de ouro vestida e só no inventário, mais o perigo longe.
- [ ] ✨ **Etapa 8 da Fase 5, compatibilidade com o ATM11:** epitaphs, ftbchunks, sophisticatedbackpacks/storage, functionalstorage, Refined Storage, AE2, Apotheosis, Lootr. ❓ Copiar os jars para `run/mods` pede sua permissão.
- [ ] 📄 **Fechamento da Fase 5:** atualizar `DESIGN.md` e `CLAUDE.md` (áreas novas, decisões, tirar "dono", tirar a linha "Itens raros restritos", decisões da etapa 2). ❓ Pede sua confirmação antes.

## Perguntas abertas (❓ respostas suas destravam estes itens)

- [ ] ❓ Modo pacífico: vale só para a patrulha (hoje) ou também para coletar e caçar?
- [ ] ❓ Longe dos jogadores, a patrulha pacífica deve ter menos lutas esperadas (porque ele foge)?
- [ ] ❓ A ponte que fica no mundo gasta de vez os blocos, inclusive os do inventário do jogador. Pode ser assim?
- [ ] ❓ Radar: entra no release (e com quais padrões de privacidade) ou fica só como ferramenta de divulgação?
- [ ] ❓ Decisões ainda sem confirmação: árvores grandes (menos as vinhas); etapa 5 (mensagem da fila, baixar o limite de JNPCs, `inactivity_hours` para JNPCs longe).

## Depois da Fase 5

- [ ] ✨ Fase 6, eventos: Pedido de Socorro, aviso com fogos e chifre, Diário de Expedição.
- [ ] ✨ Tarefa de caçar monstros hostis (análise pronta no `PROXIMOS_PASSOS.md`: verbo, tag de mobs, anti-farm, taxas longe).
- [ ] ✨ JNPC dormir sozinho (para não gerar Phantoms).
- [ ] ✨ Radar caminho 2: marcadores no BlueMap/Dynmap.
- [ ] ✨ Fase 7, cliente: GUIs e materiais personalizados.

## Antes do release final

- [ ] ✨ Comando para cada jogador escolher como é chamado.

## A classificar

- [ ] ✨ **Regra geral pedida em 2026-12-07:** o JNPC age como um ser vivo; sob agressão, tudo o que preserva a vida dele vem antes da tarefa. Hoje a ordem do cérebro já é fuga → poções → combate → tarefa, em todas as tarefas. Falta revisar caso a caso (ex.: comer para curar no meio da luta, fugir com vida baixa fora do seguir e da patrulha, não voltar ao trabalho perto do perigo).

---

## Feito recentemente (para referência)

- [x] Radar dos JNPCs, caminho 1, com o manual `tools/radar/MANUAL.md`.
- [x] Torre de blocos com os blocos do inventário, tábuas e pedras na lista e "subir mais" do topo.
- [x] Criativo e espectador não viram JNPC.
- [x] Patrulha pacífica: foge de monstros, revida quem ataca primeiro, regra do atirador, nunca "encurralado" por creeper.
- [x] `/ish` (forma curta) e `/ish debug tp <jogador> <x y z>` ou `here`.
