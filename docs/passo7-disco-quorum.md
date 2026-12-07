# Passo 7: disco + quórum ao religar (desenho combinado)

Este é o desenho decidido para o passo 7. **Quem for programar, siga este roteiro.**
Se achar que algo precisa mudar, combine com o grupo antes.
Faça numa **branch** (não na `main`).

O passo tem duas partes:
- **Parte 1 (obrigatória):** disco + quórum ao religar. Uma réplica que volta recebe o estado inteiro.
- **Parte 2 (tentar fazer depois):** uma réplica que volta recebe só o que perdeu (incremental). Está no fim do arquivo.

## O que o enunciado pede

- **Disco.** Guardar o estado em disco, **também na camada de Controle**. O enunciado sugere serialização em arquivo binário.
- **Religar tudo.** Quando todos são desligados e o sistema é religado, carregar o estado **mais atual dentre as réplicas**.
- **Quem liga primeiro pode estar desatualizado.** A 1ª réplica a ligar vira coordenadora, mas pode estar atrasada. Por isso é preciso
  > "aguardar ter uma quantidade mínima de servidores online para que possa comparar quem deles tem o estado mais atual e substituir nos demais esse estado **antes de permitir o login de clientes**".
- **Reingresso.** Um membro que volta ao canal recebe as atualizações que perdeu enquanto estava fora.

## Ideia em uma frase

Cada réplica salva no disco o estado e a sua **versão** (contador de escritas, já existe no `ServidorDados`).
Ao religar, a réplica **espera o quórum**, todos comparam a versão, quem tem a **maior** passa o estado para os outros, e **só então** o banco libera o uso.

## Decisões

| Assunto | Decisão |
|---|---|
| Onde salvar | Pasta `estado/` (já está no `.gitignore`). Arquivos `estado/dados-<N>.bin` e `estado/controle-<N>.bin`. |
| `<N>` (qual réplica) | `-Dbanco.replica=N` (padrão `1`). É o que faz a réplica achar o **seu** arquivo ao religar. Duas réplicas no mesmo PC precisam de números diferentes. |
| O que salvar no Dados | O mesmo que o `getState` já manda: `contas`, `pedidosFeitos`, `versao`. |
| O que salvar no Controle | `sessoes` (token → UID) e uma `versao` nova (conta logins e logouts). |
| Quando salvar | Dados: logo depois de **cada escrita** (`aplicarCriarConta`, `aplicarTransferencia`) e depois do `setState`. Controle: depois de cada login/logout e depois do `setState`. |
| Como salvar sem corromper | Grava em `arquivo.tmp` e depois renomeia (`Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`). Se o PC desligar no meio, o arquivo antigo continua inteiro. |
| Quórum | `-Dbanco.quorum=N` (padrão `2`). Para 3 réplicas, 2 é a maioria. Para teste com uma réplica só: `-Dbanco.quorum=1`. |
| Quando vale o quórum | **Só para liberar o uso no início.** Depois de liberado, se réplicas caírem, as que sobram **continuam atendendo** (o enunciado pede isso). Parar quando perder a maioria seria a "partição primária", que é opcional. |
| Empate de versão | Ganha a que aparece primeiro na view (o coordenador). |

## Como funciona ao ligar uma réplica (Dados e Controle iguais)

1. Lê o seu arquivo do disco, se existir. Se não existir, começa vazia com versão 0.
2. `connect` no canal. A réplica começa **não pronta** (`pronto = false`).
3. A cada mudança de view, o `viewAccepted` chama `sincronizaEstadoDaReplica()`. É o nome que o enunciado sugere.
   - Atenção: **não bloquear dentro do `viewAccepted`**. Rodar em outra thread: `Thread.startVirtualThread(...)`.
4. `sincronizaEstadoDaReplica()` segue estes passos:
   1. Se eu já estou pronta, não faz nada.
   2. Se a view tem menos membros que o quórum, só avisa e espera: `>> Aguardando quórum: 1 de 2 réplicas`.
   3. Se tem quórum, pergunta a todos `minhaVersao()`, com `callRemoteMethods(null, ..., GET_ALL)`.
      Cada um responde **versão e se já está pronto**.
   4. Escolhe de quem copiar o estado:
      - se **alguém já está pronto**, o grupo já estava funcionando: copia do coordenador (caso "réplica que volta");
      - se **ninguém está pronto**, é o religar geral: copia de **quem tem a maior versão**.
   5. Se essa réplica não sou eu, executa `canal.getState(escolhida, 10000)`. O JGroups aceita dizer **de quem** pegar o estado.
   6. Marca `pronto = true` e imprime, por exemplo, `>> Pronta: versão 60 (copiada de Dados-A)`.
5. Enquanto não está pronta:
   - **não se registra no NameServer**: o `RegistroNoNameServer` só registra se `pronto`;
   - **recusa pedidos gRPC** com a mensagem `"Banco iniciando: aguardando réplicas"`. Assim o login fica bloqueado, como o enunciado pede.

Exemplo do enunciado, com 3 réplicas (A, B e C) e quórum 2:

| Momento | A | B | C |
|---|---|---|---|
| Todas ligadas | v50 | v50 | v50 |
| C cai; A e B continuam | v60 | v60 | (v50 no disco) |
| Todas desligadas | v60 no disco | v60 no disco | v50 no disco |
| Religa C primeiro | | | espera quórum (1 de 2); login bloqueado |
| Religa A | v60 | | quórum! compara: A=60 > C=50. C copia de A |
| Pronto | v60 | | v60, login liberado |
| Religa B depois | v60 | já tem alguém pronto: copia do coordenador | v60 |

## O que muda em cada arquivo

| Arquivo | Mudança |
|---|---|
| `comum/Disco.java` (novo) | `salvar(Path, Object...)` com o truque do `.tmp` + renomear; `ler(Path)` devolve os objetos ou `null` se não existe. |
| `dados/ServidorDados.java` | Ler o disco antes do `connect`; salvar depois de cada `aplicar*` e do `setState`; campo `pronto`; `minhaVersao()`; `sincronizaEstadoDaReplica()` como acima, chamado no `viewAccepted`. No `replicar()`, usar a resposta do **próprio coordenador** (ver "Cuidado" na parte 2). |
| `dados/DadosServiceImpl.java` | Se `!servidor.pronto()`, responder `ok=false` com `"Banco iniciando: aguardando réplicas"`. |
| `controle/ServidorControle.java` | O mesmo para `sessoes`, com uma `versao` nova; recusar login e as outras operações enquanto não está pronto. |
| `comum/RegistroNoNameServer.java` | Só registrar quando a réplica estiver pronta. |
| `docs/como_testar.md` | Seção nova **4f** com os testes abaixo. |
| `docs/historico-do-projeto.md` | Seção nova explicando o passo 7. |
| `PLANO.md` | Linha 7 → "feito". |

Dica: o que vai para o disco é **o mesmo** que vai no `getState`. Vale escrever um método só, `escreverEstado(OutputStream)`, e usá-lo nos dois lugares.
Do mesmo jeito, um `lerEstado(InputStream)` serve para o `setState` e para a leitura do disco.

## Testes (precisam passar antes de juntar na main)

Usar 3 réplicas do Dados (`-Dbanco.replica=1`, `2` e `3`) e o resto normal: NameServer, 2 Controles, Gateway e Cliente.

1. **Persistência simples.** Criar contas e transferir. Fechar tudo e religar tudo. As contas, os saldos, os extratos e o montante continuam iguais.
2. **Religar com a desatualizada primeiro** (o exemplo da tabela):
   - derrubar a réplica 3;
   - fazer transferências;
   - fechar a 1 e a 2;
   - ligar **só a 3**: ela mostra "aguardando quórum", e o Cliente não consegue logar;
   - ligar a 1: a 3 copia da 1, e saldos e montante ficam com o valor **novo**.
3. **Réplica que volta com o banco funcionando.** Derrubar uma réplica, transferir, religá-la. Ela recebe o que perdeu, com versão e montante iguais aos das outras.
4. **Pedido repetido depois de religar.** Reenviar um pedido já feito (comando `repetir` no Controle): continua recusado, porque os `pedidosFeitos` vieram do disco.
5. **Controle.** Logar no Cliente, fechar e religar os Controles (respeitando o quórum). A sessão continua valendo.
6. **Quórum 1.** Com `-Dbanco.quorum=1`, uma réplica sozinha funciona: serve para testes rápidos.

## Parte 2: atualização incremental (TENTAR FAZER, depois que a parte 1 estiver pronta e testada)

O enunciado diz que a réplica que volta
> "deve solicitar **atualização incremental** das alterações ocorridas durante sua ausência".

Na parte 1, quem volta recebe **o estado inteiro** pelo `getState`. Isso já cumpre o barema e é a **rede de segurança**.
A parte 2 troca isso por mandar **só o que a réplica perdeu**. Queremos tentar: o SEQUENCER que já usamos resolve a parte difícil.

**Ordem de trabalho:** primeiro a parte 1, testada e na `main`. Depois a parte 2, numa branch nova.
Se a parte 2 não ficar pronta e testada a tempo, **fica de fora** e o banco continua com o estado inteiro.

### A ideia: um caderno de operações numerado

Além das contas, cada réplica do Dados guarda a lista das escritas que **deram certo**, cada uma com a sua versão:

```
v51: transferência Ana → Bia $100 (pedido 7f3a…)
v52: abrir conta Carlos
v53: transferência Bia → Carlos $50
...
v60: ...
```

- A réplica C volta com a v50 no disco e pede: "me manda o que veio **depois da v50**".
- O coordenador responde só com as operações v51 a v60.
- A C aplica essas operações na ordem e fica igual às outras, sem copiar o banco inteiro.

### O problema: o banco não para enquanto a C se atualiza

Enquanto o coordenador responde, chega uma transferência nova (v61). A C já está no canal e **também recebe a v61**.
Se ela aplicar a v61 antes das v51 a v60, aplica **fora de ordem** e fica errada.

### A solução: o próprio pedido entra na fila do SEQUENCER

O SEQUENCER põe **todas** as mensagens do canal numa fila única, igual para todos.
Então o pedido "me manda o que veio depois da v50" é enviado **pelo canal**, como mais uma operação. Assim ele ganha um lugar na fila:

```
fila do canal:  ... v58  v59  v60  [C pede: depois da v50]  v61  v62 ...
                \_____ o coordenador manda estas _____/       \_ C segura e aplica depois _/
```

- **Coordenador:** quando o pedido chega na vez dele, responde com as operações da **v51 até a versão que ele tem naquele momento** (a v60).
- **A C, antes do pedido dela chegar na fila:** ignora as escritas que receber. Elas já estão na resposta do coordenador.
- **A C, depois do pedido dela chegar na fila:** **segura** as escritas numa sala de espera (v61, v62...), sem aplicar.
- **Quando a resposta chega:** a C aplica v51 a v60, depois a sala de espera em ordem (v61, v62...), e fica **pronta**.

Como todo mundo vê a mesma fila, não tem como uma operação ficar de fora nem ser aplicada duas vezes.

### Como programar

| O quê | Como |
|---|---|
| O caderno | `List<Operacao> historico` no `ServidorDados`. `Operacao` é um `record` com a versão, o nome do método (`aplicarCriarConta` / `aplicarTransferencia`) e os argumentos. Os `aplicar*` acrescentam uma linha **só quando dão certo** (no mesmo lugar do `versao++`). |
| Disco | O `historico` vai junto no arquivo e no `getState`. |
| Situação da réplica | Um `enum`: `DESCARTANDO` → `SEGURANDO` → `PRONTA`. No começo de cada `aplicar*`: `DESCARTANDO` → não faz nada; `SEGURANDO` → guarda na sala de espera e retorna; `PRONTA` → aplica normal. |
| O pedido | A réplica que volta chama `despachante.callRemoteMethods(null, "pedirAtualizacao", {meuEndereco, minhaVersao}, ..., SYNC)`. Vai **para todos, pelo canal**, então entra na fila do SEQUENCER. |
| `pedirAtualizacao(quem, desde)` | Roda em todas as réplicas, na mesma posição da fila. **Na própria réplica que pediu:** muda para `SEGURANDO` e devolve `null`. **No coordenador:** devolve as operações com versão > `desde`. **Nas outras:** devolve `null`. |
| Resposta | A réplica pega a resposta **do coordenador** na lista de respostas, aplica as operações em ordem, depois a sala de espera, e muda para `PRONTA`. |
| Plano B | Se o coordenador **não tiver** as operações desde aquela versão, ou se a versão de quem volta for **maior** que a dele (algo estranho aconteceu), responde "não tenho". Aí a réplica usa o `getState` inteiro, como na parte 1, e avisa no terminal. |
| Mensagens no terminal | `>> Voltei com a versão 50; pedi as alterações que perdi` e `>> Recebi 10 alterações (v51 a v60) + 2 que chegaram enquanto eu me atualizava; versão 62`. Assim dá para mostrar na apresentação. |

### Cuidado (importante, vale também para a parte 1)

Hoje o `replicar()` do `ServidorDados` usa `respostas.getFirst()` ("todas respondem igual, pega a primeira").
Com réplicas se atualizando, isso **deixa de ser verdade**: uma réplica em `DESCARTANDO` ou `SEGURANDO` não aplicou nada.
Trocar para a **resposta do próprio coordenador**: `respostas.getValue(canal.getAddress())`.

### Quando usar cada caminho

| Situação | Caminho |
|---|---|
| Réplica **nova** (sem arquivo no disco) | `getState` inteiro |
| Réplica que **volta** com o banco funcionando | **incremental** (plano B: `getState` inteiro) |
| **Religar geral**, ninguém pronto ainda | Parte 1: quórum e `getState` de quem tem a maior versão. Ninguém está escrevendo nessa hora, então o estado inteiro é simples e seguro. |

### Testes da parte 2

1. Derrubar a réplica 3, fazer 5 transferências e religá-la. Ela recebe **5 alterações** (não o estado inteiro), e versão e montante ficam iguais aos das outras.
2. **O teste difícil:**
   - derrubar a réplica 3;
   - fazer algumas transferências;
   - religá-la **enquanto** alguém transfere sem parar: dois Clientes, ou `-Dbanco.demora=0` e vários `transferir` seguidos;
   - no fim, versão e montante iguais nas 3, e os extratos da réplica 3 iguais aos das outras, na mesma ordem.
3. Apagar o arquivo da réplica 3 antes de religá-la: ela entra como nova e usa o `getState` inteiro.
4. **Plano B:** forçar o coordenador a responder "não tenho" (por exemplo, limitar o caderno às últimas 3 operações e fazer 10 transferências com a réplica fora). Ela avisa e usa o `getState` inteiro.

### No relatório

Explicar as duas partes:
- o estado inteiro na criação de uma réplica e no religar geral;
- o incremental na volta de uma réplica, usando a **ordem total do SEQUENCER** para não perder nem repetir operações;
- o plano B.

Se a parte 2 não entrar, explicar que ficou o estado inteiro por segurança e descrever como seria o incremental.
