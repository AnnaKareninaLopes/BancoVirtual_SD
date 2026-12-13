# Dúvidas e observações dos testes no laboratório

Anotadas durante os testes no lab (11/dez), para estudar com calma depois.
Cada item tem a dúvida e uma resposta curta para começar.

---

## 1. Por que dá para abrir só o Dados ou só o Controle em um PC, e tudo funciona?

**Situação:** em cada computador abri uma parte diferente (num PC só o Dados, em outro só o Controle...) e o banco
funcionou do mesmo jeito.

**Resposta curta (para saber explicar):**

- Cada parte (NameServer, Dados, Controle, Gateway, Cliente) é um **programa separado**. Nenhuma precisa estar no
  mesmo PC que a outra.
- Elas se acham de dois jeitos, e os dois funcionam pela rede:
  - **Partes diferentes** (Gateway → Controle → Dados) se acham pelo **NameServer**: cada uma pergunta "onde está o
    próximo?" e recebe IP e porta. Por isso todos os PCs precisam do `-Dnameserver=IP:50050`.
  - **Cópias da mesma parte** (Dados com Dados, Controle com Controle) se acham pelo **JGroups**: entram no mesmo
    canal por multicast na rede local, e o canal forma o grupo, não importa o PC.
- Então tanto faz onde cada uma roda. Só é preciso que existam, em algum lugar da rede: 1 NameServer, 1 Gateway e o
  **quórum** de cada canal (padrão: 2 cópias do Dados e 2 do Controle).
- Frase para a apresentação: *"o sistema é distribuído: cada camada é um processo independente e localiza as outras
  pelo servidor de nomes; as réplicas de uma camada se encontram pelo canal JGroups."*

---

## 2. Transferi da mesma conta para a mesma conta, em dois PCs ao mesmo tempo, com valores diferentes. Deu certo. Era para dar?

**Situação:** a mesma conta de origem mandou para a mesma conta de destino, de dois computadores, valores diferentes.
As duas transferências deram certo. (Não era o teste pedido, foi sem querer.)

**Resposta curta: sim, era para dar certo**, desde que houvesse saldo para as duas.

- São dois pedidos **diferentes** (cada um tem o seu número de pedido), então o banco faz os dois. O número do pedido
  só impede que o **mesmo** pedido seja feito duas vezes (reenvio).
- As duas transferências mexem nas mesmas contas, então a **trava** faz uma esperar a outra terminar. Nenhuma lê o
  saldo "velho" da outra.
- Logar na mesma conta em dois PCs é permitido: cada login gera uma sessão (token) diferente.

**Para conferir depois que deu certo do jeito certo:**

- Saldo final da origem = saldo inicial − valor 1 − valor 2. O destino recebeu os dois valores.
- O **montante** (rodapé do Cliente) não mudou.
- Se o saldo só desse para **uma** das duas, a segunda deveria responder "Saldo insuficiente".

**Observação:** se o que foi testado era mandar da conta para **ela mesma** (origem = destino), o banco deveria
recusar com "Não é possível transferir para a própria conta." Se deu certo nesse caso, é **erro**: anotar e investigar.

**Teste que era para fazer (o da trava):** transferências **cruzadas** ao mesmo tempo, por exemplo Ana → Bia em um PC
e Bia → Ana em outro. Para dar tempo de ver a disputa, abrir o Controle com `-Dbanco.demora=5` (segura a trava por
5 s). No console do Controle aparece `[lock] ... esperando travas / travei / destravei`. Detalhes em
`docs/como_testar.md`.

---

## 3. Abri uma conta nova em um PC. Quando ela aparece nos outros?

**Resposta curta: na hora.** Quando o Cliente recebe "conta criada", ela já está em **todas** as cópias do Dados.

- **As cópias do Dados:** o pedido vai Cliente → Gateway → Controle → coordenador do Dados. O coordenador manda
  `aplicarCriarConta` para **todas** as cópias do Dados (`RpcDispatcher`, modo **SYNC**) e **espera todas
  responderem** antes de dizer "criada" (`ServidorDados.java`, função `replicar`). Cada cópia também grava no disco.
- **Os outros PCs com Cliente:** o Cliente **não guarda** cópia das contas. A cada ação (buscar, transferir, saldo)
  ele pergunta ao banco, então qualquer Cliente, em qualquer PC, já acha a conta nova no próximo pedido.
- **Uma cópia do Dados que estava desligada** e é religada depois recebe a conta ao entrar no grupo: ela pede o
  estado às outras (`getState`/`setState`).
- **Ordem igual em todas:** o **SEQUENCER** do JGroups garante que todas as cópias aplicam as escritas na mesma ordem.
  Por isso, se dois PCs criarem uma conta com o **mesmo nome** ao mesmo tempo, todas as cópias aceitam a mesma
  (a que chegou primeiro) e recusam a outra.
- **O rodapé** (montante) de um Cliente que está parado numa tela só muda quando ele faz a próxima ação, porque o
  Cliente não fica perguntando sozinho.

---

## 4. ❓ Perguntar ao professor: o montante no Cliente só atualiza na próxima ação. Está certo?

**Como está hoje:** no banco (todas as cópias do Dados), o montante muda **na hora**. Mas a tela do Cliente só busca
o montante quando desenha o menu, depois de cada ação (`ClienteCLI.java`, função `rodape`). Um Cliente parado numa
tela mostra o valor da última vez que perguntou.

**Lembrete:** o montante só muda quando uma conta é **aberta** (entra o saldo inicial). Transferências não mudam o
total, só trocam o dinheiro de conta.

**Pergunta:** esse é o comportamento esperado, ou o rodapé deveria se atualizar sozinho (em tempo real)?

**Se ele quiser em tempo real:** dá para o Cliente perguntar o montante a cada poucos segundos e redesenhar o rodapé,
ou o banco avisar os Clientes quando o montante mudar (gRPC com *stream*). O primeiro é bem mais simples.

---

## 5. Duas contas mandaram para a mesma terceira conta ao mesmo tempo, e as duas transferiram. A trava funciona?

**Situação:** contas A e B, em PCs diferentes, mandaram dinheiro para a conta C. Enter apertado no mesmo momento.
Esperava que uma fosse bloqueada, mas as duas foram feitas.

**Resposta curta: era para as duas darem certo.** A trava **não recusa** a segunda transferência: ela faz a segunda
**esperar** a primeira terminar e depois a executa.

- A → C trava as contas A e C. B → C quer travar B e C. As duas disputam a trava da **C**: uma pega, a outra espera.
- Quando a primeira destrava, a segunda pega a trava, lê o saldo **já atualizado** e transfere.
- Sem a trava, as duas poderiam ler o saldo antigo da C ao mesmo tempo e uma das transferências "sumiria".
  Com a trava, a C recebe as duas.
- A segunda só é **recusada** se esperar mais de 30 s ("Conta ocupada; tente de novo") ou se faltar saldo.
- Uma transferência leva milissegundos, então a espera não dá para ver: as duas parecem instantâneas.

**Como ver a trava funcionando (fazer em casa ou na apresentação):**

1. Abrir o banco com a "câmera lenta", que segura a trava por 5 s em cada transferência:
   ```bash
   ./banco.sh tudo -Dbanco.demora=5
   ```
   Se as cópias do Controle estiverem em PCs diferentes, colocar `-Dbanco.demora=5` em **todas** elas.
2. Repetir o teste: A → C e B → C ao mesmo tempo.
3. O esperado:
   - a **primeira** responde em ~5 s, e a **segunda** em ~10 s, porque esperou a trava;
   - no console do Controle aparece `[lock] ... esperando travas`, `travei` e `destravei`, uma depois da outra;
   - o saldo da C aumenta com os **dois** valores, e o montante continua OK.
4. Se as duas responderem juntas em ~5 s, aí a trava **não** está funcionando: anotar e investigar.

**✅ Testado no lab (11/dez): a trava funciona.** Controle aberto com `-Dbanco.demora=10`, cópias em PCs diferentes.
Duas contas diferentes mandaram para a mesma conta ao mesmo tempo: uma travou e transferiu, e **só depois** a outra
conseguiu travar e transferir. As duas foram feitas.

---

## 6. 📚 ESTUDAR: entender a trava (lock) direitinho

**Prioridade alta: preciso saber explicar na apresentação.** Roteiro de estudo, do básico ao detalhe:

**a) Para que serve.** Sem trava, dois servidores podem ler o mesmo saldo ao mesmo tempo. Ex.: a Ana tem $1.000 e
faz duas transferências de $800 por PCs diferentes. Os dois servidores veem $1.000, os dois aprovam, e o banco
perde dinheiro. Com a trava, o segundo **espera** o primeiro terminar e então vê o saldo certo ($200): recusa.

**b) Onde fica.** Só na camada de **Controle**, que é quem confere as regras (saldo, sessão).

- `src/main/resources/jgroups-controle.xml`: o protocolo **`CENTRAL_LOCK2`**. O **coordenador** do canal Controle
  guarda a fila de travas e concede por ordem de chegada. Se ele cair, o novo coordenador reconstrói a tabela
  perguntando a todos.
- `ServidorControle.java`, função `executarTransferencia`: o código que trava e destrava.
- `pom.xml`: JGroups **5.3.24**, a última versão que tem o lock (foi retirado a partir da 5.4).

**c) Como uma transferência usa a trava** (`executarTransferencia`):

1. Pega as travas das **duas** contas (origem e destino), sempre **primeiro a de menor UID**.
2. `tryLock(30 s)`: espera a trava até 30 s. Se não conseguir, responde "Conta ocupada; tente de novo".
3. Com as duas travadas (a "seção crítica"): confere se o pedido é repetido, confere o saldo e manda o Dados transferir.
4. Destrava as duas no `finally`, ou seja, **sempre**, mesmo se der erro no meio.

**d) Por que travar na ordem do UID (evita deadlock).** Ana → Bia e Bia → Ana ao mesmo tempo. Se cada uma travasse
primeiro a própria origem, a 1ª seguraria a Ana esperando a Bia, e a 2ª seguraria a Bia esperando a Ana: as duas
esperariam para sempre. Com a ordem do UID, as duas tentam travar **a mesma conta primeiro**: uma pega, a outra
espera sem segurar nada. É a DICA do enunciado.

**e) Por que a trava é "distribuída".** As cópias do Controle estão em PCs diferentes, cada uma com a sua memória.
Uma trava comum do Java (`synchronized`) só valeria dentro de um processo. A do JGroups vale para o **grupo inteiro**,
porque quem concede é o coordenador do canal. Foi o que o teste do item 5 mostrou: uma cópia num PC esperou a trava
de uma cópia em outro PC.

**f) O detalhe do OOB.** O coordenador repassa a transferência para outra cópia com a flag **OOB** ("fora da fila").
Sem ela, a cópia ficaria esperando a trava, e a mensagem "trava concedida" ficaria presa na fila atrás do próprio
pedido: as duas esperariam para sempre.

**g) Ponto fraco (para o relatório).** Se a rede se **dividir** (partição), cada lado elege o seu coordenador e os
dois podem conceder a mesma trava. Por isso o autor do JGroups retirou o lock nas versões novas. Sem partição,
funciona. Há uma 2ª proteção: o Dados confere o saldo de novo, em ordem total (SEQUENCER), antes de debitar.
Tratar partição é item **opcional** do enunciado.

**h) Testes para ver acontecendo:**

- Câmera lenta: `-Dbanco.demora=10` em todas as cópias do Controle (item 5).
- Sem câmera lenta: na janela de uma cópia do Controle, digitar `travar Ana 20` segura a trava da conta da Ana por
  20 s. Enquanto isso, uma transferência da (ou para a) Ana, feita por um Cliente, fica esperando.
- Cruzadas (A → B e B → A juntas): as duas terminam, sem deadlock.

**Onde ler mais:** `docs/historico-do-projeto.md`, seções 14 (o lock e a versão do JGroups), 15 (Controle + lock) e
16 (balanceamento + OOB). Também o mapa `docs/mapa-banco-virtual.html`.

---

## 7. A mesma conta, em dois PCs, mandou para duas contas diferentes, somando mais que o saldo. As linhas `[lock]` novas não apareceram no Controle. Por quê?

**Situação:** a mesma conta de origem, logada em dois PCs, mandou ao mesmo tempo para duas contas diferentes. A soma
dos valores passava do saldo. Resultado: uma foi feita; a outra **demorou um pouco e não foi feita**. Mas a janela do
Controle que eu olhava continuou mostrando só as linhas `[lock]` da transferência anterior.

**O resultado está certo, e mostra a trava funcionando:**

- As duas disputavam a trava da **mesma conta de origem**. A primeira travou, transferiu e destravou.
- A segunda **esperou** a trava (por isso demorou, com a câmera lenta ligada), leu o saldo **já descontado** e
  recusou: "Não foi feita: Saldo insuficiente."
- Sem a trava, as duas poderiam ler o saldo cheio e aprovar, deixando a conta negativa.
- O Cliente **não** confere o saldo sozinho: o pedido sempre chega ao Controle (`ClienteCLI.java`, função
  `transferir`). Então a recusa veio do banco, depois da trava.

**Por que as linhas não apareceram (o mais provável): eu estava olhando a janela errada.**

- As linhas `[lock]` aparecem **só na cópia do Controle que executou** a transferência, e não em todas (item 6).
- O coordenador distribui em **rodízio**. Quem executa a próxima depende de quantas transferências já foram feitas,
  então desta vez elas podem ter ido para outras cópias, em outros PCs, ou para o próprio coordenador.
- **Como confirmar:** na janela do **coordenador** do Controle (a cópia mais antiga do grupo), procurar as linhas
  `[balanceamento] transferência #N repassada para ...` ou `executada aqui mesmo (coordenador)`. Elas dizem para qual
  cópia cada transferência foi. As linhas `[lock]` estão nessa cópia.

**Outras causas possíveis (menos prováveis):**

- A janela estava rolada para cima, e as linhas novas estavam embaixo.
- No Windows, clicar ou selecionar texto numa janela de console **pausa** o programa até apertar Enter ou Esc. Isso
  também atrasaria a transferência.

**Para repetir em casa e confirmar:** deixar **todas** as janelas do Controle visíveis (ou abrir as cópias no mesmo
PC), repetir o teste e conferir em qual delas aparecem as linhas `[lock]`. Se não aparecerem em **nenhuma**, aí é
estranho: anotar e investigar.

**✅ Confirmado no lab:** as linhas `[lock]` estavam nas janelas de outras cópias do Controle.

---

## 8. O que quer dizer `[balanceamento] transferência #5 repassada para FGD-LAR-PC07-28982`?

**Resposta curta:** "a 5ª transferência que eu, o coordenador, recebi foi mandada para a cópia do Controle chamada
`FGD-LAR-PC07-28982` executar."

- **Quem escreve essa linha:** só o **coordenador** do Controle. Se ela aparece numa janela, essa janela é o
  coordenador.
- **`#5`:** o contador de transferências do coordenador, contado desde que ele virou coordenador. É o que decide o
  rodízio: o resto de `5 ÷ número de cópias` escolhe a cópia na lista do grupo
  (`ServidorControle.java`, função `transferir`: `membros.get(numero % membros.size())`).
- **`FGD-LAR-PC07-28982`:** o nome da cópia no grupo JGroups. Como o projeto não dá nome às cópias, o JGroups usa
  **o nome do computador + um número sorteado**. Então é a cópia do Controle que estava rodando no **PC07** do lab. O
  número serve para diferenciar duas cópias no mesmo PC.
- **Toda transferência gera uma linha `[balanceamento]` no coordenador**, de um destes dois tipos:
  - `transferência #N repassada para <nome>`: outra cópia executou. As linhas `[lock]` estão na janela dela.
  - `transferência #N executada aqui mesmo (coordenador)`: o próprio coordenador executou. As linhas `[lock]` estão
    na janela dele.
- **A que deu certo "não tinha essa linha":** ela deve ter a outra versão (`executada aqui mesmo`), ou foi repassada
  com outro número (#4 ou #6). Conferir na janela do coordenador, logo acima ou abaixo da #5.

**✅ Confirmado no lab:** as outras transferências também estavam lá, como "repassadas".

---

## 9. Só a janela do Cliente mostra que a transferência deu errado? O que aparece nas outras?

**Resposta curta: sim, só o Cliente mostra o resultado** ("Transferência feita" ou "Não foi feita: Saldo
insuficiente"). As outras janelas mostram o **caminho** do pedido, mas não dizem se deu certo ou errado.

O que cada janela mostra numa transferência feita pelo Cliente:

| Janela | O que aparece |
|---|---|
| **Gateway** | `[gateway] requisitaTransferencia (pedido nº ...)`: o pedido passou por ele. Igual para certo ou errado. |
| **Controle coordenador** | `[balanceamento] transferência #N repassada para ...` ou `executada aqui mesmo`. Igual para certo ou errado. |
| **Controle que executou** | `[lock] ... esperando travas`, `travei` e `destravei`. Desde 12/dez, também `[transferência] ... FEITA` ou `RECUSADA (motivo)`. |
| **Dados** | **Nada.** O Dados só escreve na tela quando o comando é digitado na própria janela dele. |

**Por que o Dados não mostra nem a que deu errado:** o saldo insuficiente é descoberto **no Controle**, com a trava
segura, antes de pedir a transferência ao Dados. Então o pedido de transferência nem chega ao Dados.

**Como ver o resultado sem o Cliente:** na janela de qualquer cópia do Dados, digitar:

- `listar`: todas as contas com o saldo e a **versão** (a versão aumenta a cada escrita feita; numa transferência
  recusada, ela não muda);
- `extrato João`: as movimentações da conta;
- `montante`: o total do banco e se está OK.

Digitando em cópias de PCs diferentes, dá para mostrar que **todas têm os mesmos saldos e a mesma versão**. É uma boa
demonstração de replicação para a apresentação.

**✅ Feito (12/dez).** Era a melhoria possível: o Controle que executou escrever o resultado na tela, por exemplo
`[transferência] João -> Ana ($500,00): RECUSADA (Saldo insuficiente.)` ou `...: FEITA`, logo depois do `destravei`,
na cópia do Controle que executou. Fica mais fácil de mostrar na apresentação. Código: `ServidorControle.java`, função
`mostrar` (chamada por `executarTransferencia`; a parte com as travas foi para `transferirComTravas`).

---

## 10. O NameServer registra todos, o tempo todo? Ele tem só 4 linhas, e eu tinha 4 Controles abertos

**Situação:** 4 cópias do Controle abertas (duas num PC e uma em cada um de outros dois PCs), mas a janela do
NameServer só tinha 4 linhas.

**Resposta curta: o NameServer não guarda todas as cópias. Ele guarda um endereço por nome de serviço.**

- No NameServer só existem **3 nomes**: `Banco` (o Gateway), `Controle` e `Dados`.
- De cada canal, **só o coordenador** se registra. As outras 3 cópias do Controle **não aparecem** no NameServer:
  elas são achadas pelo coordenador, dentro do grupo JGroups.
- O registro é refeito **a cada 5 s**, mas o NameServer **só escreve uma linha quando o endereço muda**. Os
  reregistros iguais são silenciosos, para não encher a tela (`NameServer.java`, função `registrar`).
- Então 4 linhas = os 3 nomes + **uma troca**. Por exemplo, um coordenador que caiu ou foi fechado (como quando
  reabrimos o Controle com a câmera lenta), e o novo fez o **rebind**. Essa linha termina com `(antes: ...)`,
  mostrando o endereço antigo.

**✅ Visto no lab (NameServer, item 10):** apareceram dois registros de `Controle` porque o coordenador mudou.
Fechei o coordenador de novo e o novo assumiu e fez o rebind na hora.

## 11. Na janela do Gateway, só algumas linhas têm o nome de quem fez. Por quê?

**Resposta curta: o Gateway só escreve o nome quando o nome vem dentro do pedido.**

| Linha no Gateway | Por que tem ou não tem nome |
|---|---|
| `requisitaAberturaDeConta (Ana)` | o pedido traz o nome da conta nova |
| `requisitaLogin (Ana)` | o pedido traz o nome digitado no login |
| `requisitaBusca (Ana)` | o pedido traz o nome procurado (o destino de uma transferência) |
| `requisitaSaldo`, `requisitaExtrato`, `requisitaLogout` | sem nome: o pedido traz só o **token** da sessão |
| `requisitaTransferencia (pedido nº ...)` | sem nome: traz o token, o UID do destino, o valor e o número do pedido |
| `requisitaMontante` | sem nome: é o rodapé do Cliente, pedido a cada tela |

- Depois do login, o Cliente se identifica só pelo **token** (um código sorteado). O Gateway **não sabe** de quem é
  o token: quem traduz token → conta é o **Controle**, que guarda as sessões. É de propósito: o Gateway só repassa.
- Por isso aparecem tantas linhas `requisitaMontante`: o Cliente pede o montante toda vez que desenha o menu.

**Mas se o Gateway só repassa, por que algumas linhas têm nome?** Porque ele **não procura** o nome em lugar nenhum:
ele só escreve na tela um pedaço do **próprio pedido** que está passando por ele. É como o carteiro, que lê o
endereço escrito no envelope, mas não sabe quem mora lá. Em abrir conta, login e busca, o nome está escrito no pedido
porque a operação precisa dele. Nas outras, está escrito só o token, então é só isso que ele tem para mostrar.
A linha no console é só um registro (log) para acompanhar o que passa. O Gateway não usa o nome para nada.

## 12. "Buscar pessoa pelo nome" procura em todas as contas ou dentro de uma conta?

**Resposta curta: em todas as contas do banco.** É a "chave PIX" do enunciado: você digita o nome de **outra**
pessoa, e o banco responde o **UID** da conta dela, ou "Ninguém com esse nome".

- Não é uma busca dentro da sua conta (não procura no seu extrato, por exemplo).
- A transferência usa a mesma busca por baixo: em "Para quem?", você digita o nome, e o Cliente faz a busca para
  achar o UID do destino. A opção "Buscar pessoa" do menu é a mesma busca e, desde 12/dez, oferece transferir
  para a pessoa achada (item 13).
- Quem responde é o **Dados** (`buscarUid`), passando pelo Gateway e pelo Controle.
- O nome não diferencia maiúsculas e minúsculas: "ana" acha a "Ana".
- Detalhe: no Controle, a busca **não confere o login** (não pede o token), ao contrário de saldo e extrato. No
  Cliente ela só aparece no menu depois do login, mas o banco responderia mesmo sem login. Pode virar uma pergunta na
  apresentação: num banco de verdade, só quem está logado deveria poder procurar contas.

**A busca deveria existir? Sim, o enunciado pede.** Conferido no PDF (`SD_TRABALHO - Banco Virtual.pdf`):

- **Pág. 2:** *"para facilitar a operação de transferência, o serviço de 'e-banking' deverá oferecer ao cliente
  alguma forma de pesquisa pela informação pessoal (ex.: nome) dos outros clientes para localizar o identificador da
  conta destino desejada. [...] (analogia: informar a 'chave PIX' ao invés do número da conta)."*
- **Pág. 6, lista ESSENCIAL (barema):** *"Operação de pesquisa pelo nome do cliente para obter o ID da conta,
  conforme acordo dos membros do canal (primeira resposta ou maioria)."*

Então a busca é **obrigatória** e deve continuar. O que dá para discutir é só o detalhe do login acima. O enunciado
exige autenticação para "qualquer operação **em sua conta**", e a busca não mexe na conta de ninguém. Conferir o
login na busca seria uma melhoria, não uma correção.

## 13. A opção "Buscar pessoa" parece inútil: digito o nome e ela mostra um UID que não uso para nada

**Observação certa.** Para o usuário, a opção do menu é redundante hoje.

**Onde a busca realmente cumpre o enunciado:** **dentro da transferência**. Em "Para quem?", você digita o nome, e o
Cliente faz a busca por baixo para achar o UID do destino (`ClienteCLI.java`, função `transferir`, passo 1). É
exatamente o que o enunciado descreve: pesquisar pelo nome "para localizar o identificador da conta destino". O UID
continua sendo usado, só que escondido, como a chave PIX esconde o número da conta.

**Para que serve a opção separada hoje:**

- mostrar ao professor a operação do barema ("pesquisa pelo nome para obter o ID da conta") de forma visível;
- descobrir o UID de alguém, que também serve para **login**: o login aceita nome ou UID (desde 12/dez a tela pergunta só "Nome:") (o enunciado fala em
  login com "identificador e senha").

Mesmo assim, para quem usa, ela não leva a nada. **Ideias para melhorar (decidir em casa):**

| Opção | O que muda | Trabalho |
|---|---|---|
| **A. Busca que leva à transferência** (recomendada) | depois de achar, pergunta "Transferir para Ana? (s/n)" e já vai para o valor | pequeno, só no `ClienteCLI.java` |
| B. Busca por parte do nome | "an" lista Ana, Anabel, Juliana; escolhe uma e transfere | maior: nova função no `banco.proto`, no Dados, no Controle e no Gateway |
| C. Tirar a opção do menu | a busca fica só dentro da transferência | pequeno, mas o professor pode querer ver a operação separada |
| D. Deixar como está | explicar na apresentação que a busca é usada na transferência | nenhum |

A **A** resolve a sensação de "inútil" sem mexer no servidor. A **B** é a mais parecida com uma busca de verdade,
mas é arriscada perto da entrega (segunda, 14/dez).

**✅ Feito (12/dez): opção A.** Menu `4) Buscar pessoa pelo nome (e transferir)`: mostra `Bia -> UID ...` e pergunta
`Transferir para Bia? (s/n)`. Com **s**, vai para o valor e segue a transferência normal (aviso de repetida,
confirmação, número do pedido). Se a pessoa achada for você: `(é a sua conta)`. Código: `ClienteCLI.java`, funções
`buscarPessoa` e `transferirPara` (a parte comum com o menu Transferir).

## 14. A transferência só aceita o nome do destino, não o UID. Só o login aceita UID

**Confirmado no código:** é isso mesmo.

- **Login** (`ServidorControle.java`, função `login`): primeiro procura o que foi digitado como **nome**. Se achar,
  troca pelo UID; se não, usa o texto como **UID**. Por isso aceita os dois.
- **Transferência** (`ClienteCLI.java`, função `transferir`): o destino passa só pela busca por nome. Um UID digitado
  em "Para quem?" dá "Ninguém com esse nome."

**Está errado?** Não. O enunciado pede que a transferência use o nome ("chave PIX") para facilitar, e não exige
transferir por UID.

**Melhoria possível (junto com a opção A do item 13):** aceitar nome **ou** UID em "Para quem?", do mesmo jeito que o
login. Se a busca por nome não achar, tenta o texto como UID. Fica coerente: o UID mostrado pela busca passa a servir
para alguma coisa.

**✅ Feito (12/dez):** "Para quem? (nome ou UID)". Primeiro procura como nome; se não achar e o texto tiver o formato
de UID, usa como UID (a confirmação mostra `para a conta 11d45f08-...`, porque o Cliente não sabe o nome do dono).
UID que não existe: o Controle recusa com `Conta não encontrada.` antes de mexer em saldo. Só mudou o Cliente.

## 15. Precisa de UID no login? Ninguém vai decorar aquele número enorme

**Não é necessário.** O nome já basta para o login:

- O enunciado pede login com **"identificador e senha"**, e o nome **é** um identificador: o banco não aceita duas
  contas com o mesmo nome, então cada nome aponta para uma conta só.
- O UID continua existindo e é o que o barema pede ("identificador único por conta, de maneira que um mesmo cliente
  seja corretamente identificado ao sair e retornar"). Mas ele é **interno**: o login pelo nome é trocado pelo UID
  lá dentro, e a sessão, o extrato e as transferências usam o UID. Quem digita não precisa vê-lo.

**Ideia (a decidir):** no Cliente, perguntar só "Nome:" no login, em vez de "Nome ou UID:". O servidor pode continuar
aceitando o UID em silêncio, sem custo e cobrindo a palavra "identificador" do enunciado ao pé da letra.

**E o UID na transferência (item 14)?** Faz mais sentido que no login, como você notou. Mas, com a opção A do item 13
(busca → "Transferir para Ana?"), o Cliente já leva o UID achado direto para a transferência, sem ninguém digitar.
Então digitar o UID na transferência também vira só um "plano B", de pouco uso.

**✅ Decidido (fazer em casa):**

- a busca **continua mostrando** o UID (já mostra hoje);
- a transferência passa a aceitar **nome ou UID** em "Para quem?" (item 14). ✅ feito em 12/dez;
- a busca leva à transferência (opção A do item 13). ✅ feito em 12/dez;
- o login pode perguntar só "Nome:" (opcional). ✅ feito em 12/dez (o servidor continua aceitando o UID).

**Conclusão:** o UID é para o **sistema**, não para a pessoa. Para a pessoa, tudo funciona pelo nome. Frase para a
apresentação: *"o UID é o identificador interno e imutável da conta; o nome funciona como a chave PIX, que o banco
traduz para o UID."*

---

## 16. Roteiro: testar "cai e volta" no lab (vários PCs)

**Regras antes de começar:**

- **Religar sempre com o mesmo comando** que abriu aquela cópia. Cada cópia guarda o disco em `estado/` com o número
  dela (`dados-1.bin`, `controle-2.bin`...). Com outro número, ela abre outro arquivo.
- **Duas cópias no mesmo PC** precisam de números diferentes (`-Dbanco.replica=1`, `2`...). Em PCs diferentes, pode
  ser 1 em todos.
- Nos PCs que não têm o NameServer, todo comando leva `-Dnameserver=IP_DO_PC1:50050`.
- **Como "derrubar":** `Ctrl+C` na janela, ou fechar a janela. Para imitar uma **queda de verdade** (o processo morto
  pelo sistema, como o enunciado diz), no Linux: `pkill -9 -f ServidorDados` ou `pkill -9 -f ServidorControle`.
  Para derrubar **um PC inteiro**: `./banco.sh parar` nele.
- Para conferir o estado: digitar `listar` e `montante` na janela de uma cópia do Dados. A **versão** é o
  "contador de escritas": cópias em dia têm a mesma versão.

### Teste A: uma cópia cai e volta, com o banco funcionando

1. Num PC com uma cópia do **Dados**, derrubar essa cópia.
2. No Cliente, fazer uma ou duas transferências. **O banco continua funcionando** com as outras cópias.
3. Religar a cópia com o mesmo comando.
4. **Esperado:** na janela dela, `Pronta: versão N (copiada de ..., o banco já estava funcionando)`. O `listar`
   nela mostra os saldos **novos**, iguais aos das outras, com a mesma versão.
5. Repetir com uma cópia do **Controle**.

### Teste B: o coordenador cai

1. Derrubar o **coordenador do Controle** (a cópia mais antiga; é a que mostra as linhas `[balanceamento]`).
2. Logo em seguida, fazer uma transferência no Cliente.
3. **Esperado:** o Gateway mostra `Controle não respondeu ... tentativa 2/8` e depois funciona. O NameServer mostra
   o **rebind** (`registrado: Controle -> ... (antes: ...)`). O Cliente **não precisa logar de novo**.
4. Repetir com o **coordenador do Dados** (o Dados que abriu primeiro).

### Teste C: cai tudo e religa (o passo 7: disco + quórum)

1. Anotar o estado: `listar` e `montante` num Dados (saldos e versão).
2. **Deixar uma cópia desatualizada:** derrubar **uma** cópia do Dados (ex.: a do PC 2) e depois fazer **mais uma**
   transferência. Agora o disco dela está com a versão **antiga**.
3. **Derrubar tudo:** `./banco.sh parar` em **todos** os PCs.
4. **Religar primeiro a desatualizada** (a do passo 2), e o NameServer no PC 1.
   - **Esperado:** `Lido do disco: ... versão <antiga>` e `Aguardando quórum: 1 de 2`.
   - Ela **não** fica pronta sozinha. Digitar `criar x 1` na janela dela responde "Réplica ainda não está pronta".
     Um Cliente aberto agora não consegue entrar ("O banco não está respondendo (pode estar iniciando...)").
5. **Religar uma cópia atualizada** (outra cópia do Dados).
   - **Esperado:** `Quórum atingido ... Versão mais atual: <nova>` e `Pronta: versão <nova> (copiada de ...)` na
     desatualizada. O `listar` nela mostra os saldos **novos**: ela **não** ficou com os dados velhos.
6. Religar o resto: as outras cópias do Dados, os Controles (pelo menos 2, pelo quórum), o Gateway e o Cliente.
7. **Entrar com uma conta antiga:** o banco **lembra de tudo**: contas, saldos, extrato e montante iguais aos do
   passo 1, mais a transferência do passo 2.

**Se a ordem de religar não importar, é o certo:** o enunciado diz que o 1º a religar vira coordenador mesmo estando
desatualizado, e que o banco deve esperar o quórum, comparar e copiar o estado mais atual antes de liberar o login.

### Teste D (extra): sessões sobrevivem à queda dos Controles

1. Com um Cliente **logado** e aberto, derrubar **todos** os Controles.
2. Religá-los (pelo menos 2, pelo quórum), sem fechar o Cliente.
3. **Esperado:** no Cliente, ver o saldo funciona **sem logar de novo**. As sessões estavam no disco do Controle.

**Observação:** se o **Cliente** for fechado, aí é preciso logar de novo, porque o token da sessão fica só na
memória do programa Cliente. As contas e os saldos continuam no banco.

**Tabela completa dos testes do passo 7, num PC só:** `docs/como_testar.md`, seção **4f**.

**Resultados no lab (11/dez):**

- ✅ **Teste A deu certo.**
- **Teste B:** a troca de coordenador foi rápida demais para transferir "no meio". Ver item 17.
- **Teste C:** o `listar` ficou errado ao religar só o NameServer e um Dados. Ver itens 19 e 20.
- ✅ **Teste D deu certo:** o Cliente continuou logado depois de derrubar e religar todos os Controles.
- ✅ **Transferências cruzadas** (A → B e B → A juntas, com câmera lenta): as duas deram certo, uma depois da
  outra, sem deadlock. Ver item 22.

---

## 17. Teste B: a troca de coordenador é rápida demais, não dá tempo de transferir antes

**Está certo ser rápido.** Com `Ctrl+C`, a cópia **avisa o grupo** que está saindo. O JGroups monta a nova lista na
hora, e o novo coordenador se registra no NameServer logo em seguida.

**Mas o teste não depende de ser rápido.** O que ele mostra é o **Gateway** se recuperando:

- O Gateway **guarda** a conexão com o coordenador antigo (para não fazer lookup a cada pedido).
- Então o **primeiro pedido depois da queda**, mesmo minutos depois, ainda vai para o endereço velho e falha.
- O Gateway então mostra `Controle não respondeu (...); procuro o coordenador de novo no NameServer e reenvio
  (tentativa 2/8)`, faz o lookup, acha o novo e **reenvia**. O Cliente recebe a resposta normalmente.

**Como fazer:** derrubar o coordenador do Controle, esperar o tempo que quiser, fazer qualquer ação no Cliente e olhar
a **janela do Gateway**. Até o rodapé do Cliente (montante) já pode ser o pedido que dispara a recuperação.

**Para uma queda "de verdade"** (sem avisar o grupo): `pkill -9 -f ServidorControle` no PC do coordenador. Assim o
JGroups precisa **detectar** a falha (`FD_SOCK2`, `FD_ALL3`), o que pode levar alguns segundos a mais.

## 18. Preciso abrir pelo menos 2 de cada (Dados, Controle), senão não funciona?

**Sim, para ligar o banco.** O quórum padrão é **2**: o Dados e o Controle só ficam prontos quando existem pelo menos
2 cópias **daquele tipo** no grupo. Uma sozinha fica em `Aguardando quórum: 1 de 2`.

- **NameServer e Gateway:** um só de cada (não têm cópias).
- **Controle:** depois de pronto, o quórum não vale mais. Se cópias caírem e sobrar uma só, ele continua.
- **Dados (mudou em 12/dez, item 20):** o quórum é a **maioria das cópias que já estiveram juntas**, e vale também
  para **escrever**. Num banco novo, uma cópia basta. Depois que 3 estiveram juntas, precisa de 2 prontas para
  transferir; com 1 só, o banco fica em **modo leitura** (saldo e extrato funcionam).
- Para testar com uma cópia só: `-Dbanco.quorum=1` no Controle (o Dados de um banco novo já liga sozinho).

## 19. Teste C: fechei tudo, religuei só o NameServer e um Dados, e o `listar` estava errado. Faltou algo?

**Faltou abrir a 2ª cópia do Dados.** O que aconteceu é o comportamento **esperado**:

- `./banco.sh dados` sem `-Dbanco.replica` é a **réplica 1** (arquivo `estado/dados-1.bin`). Se foi justamente a
  cópia que estava fechada enquanto você fazia alterações, o disco dela tem a versão **antiga**.
- Sozinha, ela fica em `Aguardando quórum: 1 de 2` e **ainda não copiou nada de ninguém**. O `listar` mostra só o que
  **ela** leu do próprio disco, ou seja, os dados velhos.
- Ela também **não está pronta**: não aceita escritas e não deixa ninguém logar. Então os dados velhos não chegam a
  ser usados.

**Para dar certo:** abrir **a cópia que estava atualizada**, com o mesmo comando e no mesmo PC de antes (por exemplo,
`./banco.sh dados -Dbanco.replica=2`). Aí aparece `Quórum atingido ... Versão mais atual: <nova>` e
`Pronta: ... (copiada de ...)`. Digitar `listar` de novo: os saldos novos.

Esse é exatamente o teste: **religar primeiro a desatualizada**, ver que ela espera, depois religar a atualizada e
ver a desatualizada se corrigir.

**`./banco.sh parar` ou `Ctrl+C`?** Tanto faz. O `parar` fecha tudo do banco **naquele PC** de uma vez. O `Ctrl+C`
fecha uma janela por vez. O que importa é a **ordem** em que as cópias foram fechadas (a última a fechar tem o
estado mais novo).

## 20. ✅ CORRIGIDO (12/dez): a cópia mais atualizada, religada por último, copiou o estado antigo e perdeu tudo

**O que aconteceu no lab (11/dez):**

1. Duas cópias do Dados estavam **desatualizadas**: as alterações foram feitas com só **uma** cópia do Dados viva.
2. Tudo foi desligado.
3. Ao religar, as duas desatualizadas abriram **primeiro**. Juntas, atingiram o quórum (2), compararam as versões
   **entre elas** e ficaram prontas com o estado velho.
4. A atualizada abriu **por último**. Como o banco já estava "funcionando", ela **copiou o estado velho**, sem
   comparar versões, e gravou por cima do próprio disco. **As alterações se perderam.**

**Por que acontece (`Quorum.java`):** quem entra quando já existe alguém pronto copia de quem está pronto, sem
comparar versões. A comparação só acontece no religamento geral, entre as cópias que estão lá quando o quórum fecha.

**Poderia acontecer sem ninguém fazer de propósito?** Sim, se as cópias caírem em **momentos diferentes** e o banco
continuar recebendo escritas com **uma cópia só**. Ex.: cai a energia de um PC, depois a de outro, o banco segue com
uma cópia, e então essa última também cai. Se ela for a última a voltar, perde tudo. (Se todas caírem **juntas**,
todas têm a mesma versão, e não há problema.)

**A raiz do problema:** o banco aceita escrita com **qualquer** número de cópias vivas. Então pode existir uma
escrita que só **uma** cópia conhece, e um quórum de religamento pode não incluir essa cópia.

### A correção conhecida: só escrever com a maioria viva

É a ideia de quórum de escrita + quórum de leitura (W + R > N), a mesma da "partição primária" dos slides:

- Fixar o **total** de cópias do Dados, por exemplo `-Dbanco.total=3`. A **maioria** é 2.
- **Escrita** (abrir conta, transferir): só é aceita se houver **pelo menos a maioria** de cópias vivas no grupo. Com
  menos, o banco recusa: "Banco em modo leitura: poucas réplicas online". Saldo, extrato e busca continuam.
- **Religar:** esperar a **maioria** (o quórum que já existe) e copiar da maior versão (já é assim).
- **Por que resolve:** toda escrita foi aplicada em pelo menos 2 das 3 cópias. Qualquer grupo de 2 que religar tem
  pelo menos uma dessas, porque **duas maiorias sempre têm alguém em comum**. Então a versão mais nova sempre está no
  quórum.
- **O preço:** se só uma cópia sobrar viva, o banco para de aceitar transferências até outra voltar. É a troca
  clássica **consistência × disponibilidade** (CAP). Para um banco, consistência é mais importante.

**Onde mexer:** no Dados, na função `replicar` (antes de mandar a escrita, conferir o tamanho da view contra a
maioria) e no `Quorum.java` (quórum = maioria do total). O mesmo vale para as sessões do Controle, que é menos grave.

### ✅ Como ficou (12/dez)

- **Sem `-Dbanco.total`:** não dá para saber quantas cópias o professor vai abrir, então cada cópia do Dados
  **aprende sozinha**: lembra o **maior número de cópias que já esteve junto** no grupo e guarda no disco (nunca
  diminui; só esquece apagando `estado/`). O `listar` mostra: `cópias conhecidas 3, para escrever precisa de 2 prontas`.
- **Escrever** (abrir conta, transferir): antes de mandar a escrita, o Dados pergunta ao grupo quantas cópias estão
  **prontas**. Menos que a maioria: recusa com `Banco em modo leitura: só 1 de 3 réplicas do Dados online...`.
- **Religar:** o quórum é a maioria do maior número conhecido entre quem respondeu (`-Dbanco.quorum` ainda força
  um valor fixo, só para testes).
- **Tabela:** 1 cópia → 1; 2 → 2; 3 → 2; 4 → 3; 5 → 3.
- **Partição:** como o número lembrado é o de **antes** da divisão, só um lado pode ter a maioria. Ex.: 5 cópias
  divididas em 3 + 2: os dois lados lembram 5, a maioria é 3, só o lado de 3 transfere. O dinheiro nunca é gasto
  duas vezes. (Falta, se der tempo: quando a rede volta, o lado menor copiar o estado do maior.)
- **Só no Dados.** O Controle guarda só sessões: o pior caso lá é a pessoa logar de novo, sem perder dinheiro.
- **Código:** `Quorum.java` (`maioria`, `prontasNoGrupo`, quórum de religar) e `ServidorDados.java`
  (`copiasConhecidas`, `motivoModoLeitura`, chamado em `criarConta` e `transferir`). Teste: `como_testar.md`, seção 4g.
- **Testado (12/dez, 3 cópias no mesmo PC):** com 2 de 3 transferiu; com 1 de 3 recusou; desligado tudo, a cópia mais
  velha religou sozinha e **esperou**; quando a segunda abriu, copiou a versão nova. Nada se perdeu.
- **Na apresentação:** abrir **3 Dados**. Com só 2, derrubar um deixa o banco em modo leitura até ele voltar.

**Alternativa mais simples (paliativo, não usada):** `-Dbanco.quorum=3` (esperar **todas** as cópias ao religar). Nunca perde,
mas se uma cópia não voltar nunca (PC quebrado), o banco nunca liga.

**Para a apresentação, enquanto não corrigir:**

- Antes de um teste arriscado, fazer cópia de segurança: `cp -r estado estado-backup`.
- Nos testes de queda, manter sempre **pelo menos 2 cópias do Dados vivas** enquanto faz transferências.
- No relatório, citar como **ponto fraco** e explicar a correção (maioria para escrever).
- **Perguntar ao professor** se a correção é esperada ou se o comportamento atual basta (o enunciado pede esperar
  uma "quantidade mínima de servidores" e comparar, o que já fazemos).

## 21. ✏️ A FAZER: copiar a folha de comandos para o papel

Todos os comandos (PC 1, mandar o projeto pela rede, outros PCs, derrubar, conferir, zerar) estão juntos em
`RODAR_NO_LAB.md`, seção **8. Folha de comandos**.

## 22. Transferências cruzadas: demorou um pouco e deu certo. Uma bloqueou, fez, e depois a outra?

**Sim, quase isso.** O detalhe é que não é "um sentido primeiro", e sim **a conta de menor UID primeiro**:

- A → B e B → A envolvem as mesmas duas contas. As **duas** transferências tentam travar primeiro a conta de
  **menor UID** (digamos, a A).
- Uma chega primeiro, trava a A, depois trava a B, transfere e destrava as duas.
- A outra ficou **esperando a trava da A sem segurar nada**. Quando a A é liberada, ela trava a A, depois a B, e
  transfere.
- A demora é a soma: ~10 s da primeira (câmera lenta) + ~10 s da segunda.

**Sem a ordem do UID** (cada uma travando primeiro a própria origem): a 1ª seguraria a A esperando a B, a 2ª
seguraria a B esperando a A, e as duas esperariam até o limite de 30 s e falhariam. Isso é o **deadlock** que a DICA
do enunciado manda evitar.

## 23. Tudo ficou lento depois de um tempo. É por causa da câmera lenta (`-Dbanco.demora`)?

**Nas transferências, sim.** A câmera lenta segura as travas por N segundos **em cada transferência**. Com duas
transferências disputando a mesma conta, a segunda espera a primeira inteira: o dobro.

**Nas outras operações, não deveria.** Saldo, extrato, busca, login e o montante **não usam trava** nem a câmera
lenta. Se elas também estiverem lentas, a causa é outra. As mais prováveis depois de tantos testes de queda:

- **O 1º pedido depois de uma queda demora uns segundos:** o Gateway (ou o Controle, falando com o Dados) ainda tem a
  conexão com o coordenador antigo. O pedido falha, ele espera 2 s, faz o lookup e tenta de novo. Depois disso, os
  próximos pedidos voltam a ser rápidos.
- **Uma cópia caída ainda está na lista do grupo**, se foi derrubada com `pkill -9` ou se o PC caiu: o JGroups leva
  alguns segundos para perceber, e as escritas (que esperam **todas** as cópias responderem) ficam esperando até lá.

**Para tirar a câmera lenta:** fechar **todos** os Controles e reabrir sem o `-Dbanco.demora` (respeitando o quórum
de 2). Se continuar lento depois disso, sem quedas recentes, anotar quais operações demoram e investigar.

---

## 24. O que é o teorema CAP? (para estudar para a apresentação)

O CAP fala de três coisas que um sistema distribuído gostaria de ter:

- **C (Consistência):** todas as cópias têm os mesmos dados. Quem consulta o saldo em qualquer servidor vê o mesmo valor.
- **A (Disponibilidade):** todo pedido recebe resposta. O sistema nunca diz "agora não dá".
- **P (Tolerância a Partição):** o sistema continua funcionando mesmo se a rede se dividir em pedaços que não se
  falam.

**O teorema diz:** quando a rede se divide, **não dá para ter C e A ao mesmo tempo**. É preciso escolher uma das duas.

**Exemplo no nosso banco:** 3 cópias do Dados. A rede se divide: de um lado ficam 2 cópias, do outro fica 1.

- **Escolher A:** os dois lados continuam aceitando transferências. A Ana, que tem $100, gasta $100 de um lado e mais
  $100 do outro. Todo mundo teve resposta, mas os dados ficaram **diferentes** e o dinheiro saiu duas vezes.
- **Escolher C:** só o lado com a **maioria** (as 2 cópias) aceita transferências. O lado com 1 cópia fica em
  **modo leitura** e recusa. Os dados continuam **corretos**, mas quem estava do lado menor não consegue transferir.

**Nós escolhemos C** (o sistema é "CP"): é a correção do item 20 (só escrever com a maioria) e a partição do
`como_testar.md` 4h. Para um banco, é melhor recusar uma transferência do que deixar o dinheiro sair duas vezes.

**De onde vem:** Eric Brewer propôs a ideia em 2000 (era só uma conjectura). Em 2002, Seth Gilbert e Nancy Lynch
(MIT) provaram que é verdade. É o artigo citado no relatório: (GILBERT; LYNCH, 2002).

**Frase para a apresentação:** *"Pelo teorema CAP, numa partição é preciso escolher entre consistência e
disponibilidade. Escolhemos consistência: só o lado com a maioria escreve, e o outro fica só lendo."*

---
