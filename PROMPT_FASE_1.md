# Prompt inicial — Fase 1 (MVP)

Cole o texto abaixo no Claude Code, com `CLAUDE.md` e `DESIGN.md` já na raiz do repositório.

---

Vamos começar o mod **I Still Here**. Leia primeiro o `CLAUDE.md` e, no `DESIGN.md`, as seções "Decisões técnicas", "Ciclo do JNPC" e "Roadmap em fases". Não sou especialista em Java, então explique em linguagem simples.

## Objetivo da Fase 1

Quando um jogador desloga, o personagem dele continua no mundo como JNPC (jogador falso), parado e visível para os outros. Quando o jogador volta, o JNPC some e o estado dele volta ao jogador, sem perder nem duplicar nada.

## Escopo

1. Criar o projeto Fabric para o Minecraft 1.21.11 a partir do template oficial. Mod id `i_still_here`, nome "I Still Here", pacote provisório (me avise para eu trocar depois), `environment: "*"`. O entrypoint de cliente fica vazio por enquanto.
2. Ao desconectar um jogador, criar um jogador falso com o mesmo perfil (UUID e skin), na mesma posição e dimensão, com inventário, equipamento (armadura e itens nas mãos), vida, fome e XP do jogador.
3. O JNPC fica parado e invulnerável (temporário, marque com `TODO(fase4)`).
4. Quando o jogador real entra de novo, remover o JNPC e devolver o estado ao jogador, incluindo a posição do JNPC, sem duplicar nem perder itens, XP ou durabilidade.
5. Guardar em dados salvos do mundo a lista de JNPCs ativos, para sobreviver a reinício e a crash do servidor.
6. Comandos de depuração só para operadores: `/istillhere list` (lista os JNPCs ativos) e `/istillhere clear <jogador>` (remove o JNPC de um jogador, devolvendo o estado com segurança).
7. Logs claros em INFO para cada criação, remoção e restauração.
8. **Todo o código comentado em português**, seguindo a regra "Código comentado para estudo" do `CLAUDE.md`, porque vou estudar e alterar o código sem depender de IA. Crie também o `GUIA_DO_CODIGO.md` (arquivos, fluxo principal do logout ao JNPC, onde mudar cada coisa e mini glossário).

## Fora do escopo

Tarefas, livro To Do List, fome, risco, combate, morte, baús, eventos, simulação longe e qualquer código de cliente. Não implemente nada disso agora.

## Antes de escrever código: investigue e responda (em linguagem simples)

- **a)** Como o Carpet cria jogadores falsos e o que precisa ser adaptado para a 1.21.11?
- **b)** O que acontece no vanilla quando o jogador real entra enquanto o falso com o mesmo UUID está online? Qual a forma mais segura de remover o falso e devolver o estado sem duplicar nada?
- **c)** O JNPC deve aparecer na lista de jogadores (tab) e contar no limite de jogadores do servidor? Mostre as opções e recomende uma.
- **d)** No desligamento do servidor, todos os jogadores são desconectados. Devemos criar JNPCs nesse caso? Recomende uma regra.
- **e)** Preciso de mixins ou a Fabric API resolve? Se precisar de mixin, explique por quê.

Depois de responder, apresente um **plano curto** e espere eu confirmar antes de codar.

## Critérios de aceite (testes manuais com `runServer` e dois `runClient`)

1. O jogador A, com skin própria, itens, armadura e item na mão, desloga. O JNPC aparece na mesma posição, com a mesma skin e equipamento, e o jogador B o vê.
2. O jogador A volta: o JNPC some, o inventário, o XP e a vida estão idênticos e nenhum item foi duplicado.
3. Dois jogadores deslogados ao mesmo tempo geram dois JNPCs sem conflito.
4. Reinício normal do servidor com JNPC ativo: comportamento conforme a regra escolhida na pergunta (d).
5. Crash simulado (matar o processo do servidor) com JNPC ativo: ao reiniciar, não há JNPC órfão nem itens duplicados.
6. O jogador entra e sai 10 vezes seguidas, rápido: sem JNPC sobrando e sem itens duplicados.
7. `./gradlew build` passa e cada etapa que funciona virou um commit pequeno.
8. Nenhum arquivo, classe ou método sem comentário, e o `GUIA_DO_CODIGO.md` está atualizado. Escolha um arquivo e explique para mim, em linguagem simples, como ele funciona, para eu conferir se entendi.

Ao terminar, me diga o que foi feito, como testar e o que ficou pendente.
