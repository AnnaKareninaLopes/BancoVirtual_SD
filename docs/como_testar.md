# Como testar (Banco Virtual)

Passo a passo para rodar e testar o que já existe.
Atualizado a cada passo novo do projeto.

---

## 1. Preparar o IntelliJ (só uma vez)

1. Abrir o projeto `BancoVirtual_SD`.
2. Painel **Maven** (ícone "m" na barra da direita) → botão **Reload All Maven Projects** (setas em círculo).
   Esperar a barra de progresso no rodapé sumir.
3. Menu **Run → Edit Configurations...**
4. Se já existir a configuração **ServidorDados**, conferir os campos abaixo. Se não existir:
   botão **+** (canto superior esquerdo) → **Application**.

| Campo | Valor |
|---|---|
| Name | `ServidorDados` |
| Main class | `org.example.dados.ServidorDados` |
| VM options | `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow` |
| Allow multiple instances | ☑ marcado |

- **VM options** não aparece? Clicar em **Modify options** → **Add VM options**.
- **Allow multiple instances** não aparece? **Modify options** → **Allow multiple instances**.
  Sem ele, o IntelliJ fecha a cópia 1 quando você abre a cópia 2.

5. Criar do mesmo jeito (botão **+** → **Application**) a configuração do **NameServer**:

| Campo | Valor |
|---|---|
| Name | `NameServer` |
| Main class | `org.example.nameserver.NameServer` |
| VM options | `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow` |
| Allow multiple instances | ☐ desmarcado (só existe **um** NameServer) |

6. Do mesmo jeito, a configuração do **ServidorControle**:

| Campo | Valor |
|---|---|
| Name | `ServidorControle` |
| Main class | `org.example.controle.ServidorControle` |
| VM options | `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow` |
| Allow multiple instances | ☑ marcado |

7. Do mesmo jeito, a configuração do **Gateway**:

| Campo | Valor |
|---|---|
| Name | `Gateway` |
| Main class | `org.example.gateway.Gateway` |
| VM options | `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow` |
| Allow multiple instances | ☐ desmarcado (só existe **um** Gateway) |

E a do **Cliente**:

| Campo | Valor |
|---|---|
| Name | `Cliente` |
| Main class | `org.example.cliente.ClienteCLI` |
| VM options | `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow` |
| Allow multiple instances | ☑ marcado (uma aba por pessoa usando o banco) |

Atalho: abrir o arquivo `.java` e clicar no **▶ verde** ao lado do `main` cria a configuração sozinho;
depois é só acrescentar a VM option e o *Allow multiple instances* em **Edit Configurations**.

8. **OK**.

Por que `--sun-misc-unsafe-memory-access=allow`: as bibliotecas do gRPC (protobuf) usam uma função antiga do Java
que o Java 25 avisa que vai sumir. Sem essa opção aparecem 4 linhas de `WARNING` no meio da tela. Não é erro, só polui.

**Antes do 1º build com o `banco.proto`:** desligar a varredura HTTPS do antivírus.
O Maven precisa baixar o `protoc` e o gerador do gRPC (seção 6, 1ª linha).
Depois: painel **Maven** → **Lifecycle** → **package** → `BUILD SUCCESS`.

---

## 2. Abrir 2 cópias (2 réplicas)

1. No topo da janela, escolher **ServidorDados** na lista e clicar no **▶ verde** (Run).
   → abre embaixo a aba **ServidorDados** = **cópia 1**.
2. Clicar no **▶** de novo.
   → abre uma 2ª aba, **ServidorDados (1)** = **cópia 2**.
3. Para digitar numa cópia: clicar na aba dela e depois **dentro do texto** dela, na última linha.
4. Para fechar uma cópia: digitar `sair` nela (ou clicar no **■ vermelho** com a aba dela aberta).

---

## 3. Comandos (digitar dentro de uma cópia)

| Comando | O que faz | Exemplo |
|---|---|---|
| `criar <nome> <senha>` | abre conta com $1.000 | `criar Ana 123` |
| `listar` | mostra todas as contas e a versão | `listar` |
| `extrato <nome>` | histórico da conta | `extrato Ana` |
| `transferir <origem> <reais> <destino>` | transfere (só reais inteiros) | `transferir Ana 200 Bia` |
| `montante` | soma de todos os saldos (auditoria) | `montante` |
| `sair` | fecha a cópia | `sair` |

---

## 4. Roteiro de teste do Passo 2 (réplicas iguais)

**Comece com as duas cópias fechadas.**

| # | Onde | Digitar | O que deve aparecer |
|---|---|---|---|
| 1 | — | rodar a **cópia 1** (▶) | `>> Membros agora: [...]` com **1** nome |
| 2 | cópia 1 | `criar Ana 123` | `Conta criada: Ana (UID ...)` |
| 3 | cópia 1 | `criar Bia 456` | `Conta criada: Bia (UID ...)` |
| 4 | cópia 1 | `transferir Ana 200 Bia` | `Transferido $200,00 de Ana para Bia` |
| 5 | — | rodar a **cópia 2** (▶) | `>> Estado recebido: 2 conta(s), versão 3` ← **getState funcionou** |
| 6 | cópia 2 | `listar` | Ana $800,00 e Bia $1200,00, **versão 3** |
| 7 | cópia 2 | `extrato Ana` | ABERTURA e ENVIADA, com as **mesmas horas** da cópia 1 |
| 8 | cópia 2 | `criar Caio 789` | `Conta criada: Caio (UID ...)` |
| 9 | cópia 1 | `listar` | Caio aparece aqui também ← **RpcDispatcher funcionou** |
| 10 | cópia 2 | `criar Ana 999` | `Já existe conta com o nome Ana` (nas duas, ninguém cria) |
| 11 | cópia 1 e cópia 2 | `montante` | **igual nas duas**: `$3000,00 (esperado $3000,00) OK | versão 4` |

Se os passos 5, 9 e 11 deram certo, o Passo 2 está funcionando.

**Extra (coordenador cai):** com as duas abertas, digite `sair` na **cópia 1**.
A cópia 2 mostra `>> Membros agora: [...]` só com ela: ela virou coordenadora.
Rode uma nova cópia (▶): ela recebe o estado **da cópia 2**, com tudo.

---

## 4b. Roteiro de teste do Passo 3 (NameServer + rebind)

Os programas abrem em abas separadas, embaixo (como as cópias).

| # | Onde | Fazer | O que deve aparecer |
|---|---|---|---|
| 1 | — | rodar o **NameServer** (▶) | `>> NameServer ouvindo na porta 50050` |
| 2 | — | rodar a **cópia 1** do ServidorDados | `>> Porta gRPC: IP:porta` e `>> Registrado no NameServer: Dados -> IP:porta` |
| 3 | aba NameServer | olhar | `registrado: Dados -> IP:porta` (o mesmo da cópia 1) |
| 4 | — | rodar a **cópia 2** | Estado recebido... A cópia 2 **não** se registra (não é coordenadora) |
| 5 | cópia 1 | `sair` | a cópia 2 mostra `>> Sou o coordenador do canal Dados.` e `>> Registrado no NameServer...` |
| 6 | aba NameServer | olhar | `registrado: Dados -> (endereço da cópia 2)   (antes: endereço da cópia 1)` ← **rebind** |

**Extra:** abrir o ServidorDados **antes** do NameServer. Ele avisa `NameServer não respondeu; tento de novo a cada 5 s`
e, quando o NameServer abre, se registra sozinho.

As funções gRPC do Dados (criar, transferir, saldo...) são testadas no Passo 4, quando o Controle chamar.

---

## 4c. Roteiro de teste do Passo 4 (Controle + lock)

Ordem para abrir: **NameServer** → **ServidorDados** (1 cópia basta) → **ServidorControle** (cópia 1).

| # | Onde | Digitar | O que deve aparecer |
|---|---|---|---|
| 1 | Controle 1 | `abrir Ana 1` e `abrir Bia 2` | `OK | UID ...` duas vezes |
| 2 | Controle 1 | `abrir Ana 9` | `Já existe conta com o nome Ana` |
| 3 | Controle 1 | `login Ana errada` | `Identificador ou senha inválidos.` |
| 4 | Controle 1 | `login Ana 1` e depois `saldo` | `Login OK...` e `Saldo: $1000,00` |
| 5 | — | rodar o **ServidorControle de novo** (cópia 2) | `>> Estado recebido: 1 sessão(ões) online` ← a sessão da Ana foi replicada |
| 6 | Controle 2 | `login Bia 2` | `Login OK...` |
| 7 | Controle 1 | `travar Ana 15` | `>> TRAVEI a conta Ana por 15 s` |
| 8 | Controle 2 (rápido, em menos de 15 s) | `transferir Ana 100` | `Pedindo as travas...` e **fica esperando** ← **o lock funcionando** entre servidores |
| 9 | — | esperar | Controle 1: `>> DESTRAVEI a conta Ana`; logo depois, Controle 2: `Transferido $100,00 para Ana` |
| 10 | Controle 2 | `transferir Bia 5` | `Não é possível transferir para a própria conta.` |
| 11 | Controle 2 | `transferir Ana 5000` | `Saldo insuficiente.` |
| 12 | Controle 1 | `extrato` | ABERTURA $1000 e RECEBIDA $100 |
| 13 | Controle 1 e 2 | `montante` | `$2000,00 (esperado $2000,00) OK` |

**Balanceamento:** transferências que chegam pelo gRPC (do Gateway/Cliente, passos 5 e 6) são repassadas pelo
coordenador, em rodízio, para as cópias do Controle (`[balanceamento] ...` no console do coordenador).
Pelo teclado, a transferência roda na própria cópia (como no roteiro acima).

**Para a apresentação (lock com transferências reais):** acrescentar nas VM options do ServidorControle
`-Dbanco.demora=5`. Cada transferência segura as travas por 5 s, e os consoles mostram
`[lock] ... esperando travas...`, `travei`, `destravei`.

**Extra (Dados cai):** abra uma 2ª cópia do ServidorDados, feche a 1ª (`sair`) e rode `saldo` no Controle.
Funciona: o Controle busca o Dados de novo no NameServer e acha o novo coordenador.

Quem espera uma trava desiste depois de **30 s** (`Conta ocupada; tente de novo.`).
Para ver isso acontecer: `travar Ana 40` no passo 7.

---

## 4d. Pedido repetido (número do pedido) e réplica que cai

Mesma ordem do 4c (NameServer → Dados → Controle), com as contas Ana e Bia criadas.

| # | Onde | Digitar | O que deve aparecer |
|---|---|---|---|
| 1 | Controle 1 | `login Ana 1` e `transferir Bia 100` | `Pedido nº ...` e `Transferido $100,00 para Bia` |
| 2 | Controle 1 | `repetir` | **mesmo** `Pedido nº`, e `OK. Pedido repetido: essa transferência já tinha sido feita (não foi feita de novo).` |
| 3 | Controle 1 | `saldo` | `$900,00` ← saiu **uma** vez só |
| 4 | Controle 1 | `transferir Bia 100` | `Pedido nº` **diferente**: é um pedido novo, então transfere (`$800,00`) |

**Cópia do Controle cai no meio (precisa do Cliente: ver também a seção 4e).**
Pelo teclado do Controle a transferência roda na própria cópia; o repasse para outra cópia só acontece
com pedidos que chegam do Cliente. Quando o Cliente existir:

1. VM options do ServidorControle: acrescentar `-Dbanco.demora=8` (câmera lenta de 8 s).
2. Abrir NameServer, Dados, Controle 1, Controle 2, Gateway e Cliente.
3. No Cliente, fazer uma transferência.
4. Olhar o **Controle 2**: se apareceu `[lock] ... travei`, ele está no meio da transferência.
   **Fechar o Controle 2 (■) durante os 8 s.**
   (Se o `travei` apareceu no Controle 1, faça outra transferência: o rodízio alterna.)
5. Controle 1 mostra `[balanceamento] ... não respondeu ...; executo aqui o mesmo pedido`.
6. O Cliente recebe "Transferido" e o saldo caiu **uma** vez só.

---

## 4e. Banco completo, pelo Cliente (passos 5 e 6)

Ordem para abrir: **NameServer** → **ServidorDados** → **ServidorControle** (2 cópias) → **Gateway** → **Cliente**.
No Cliente, digitar o número da opção e Enter.

| # | No Cliente | O que deve aparecer |
|---|---|---|
| 1 | `2` (Abrir conta): `Ana`, senha `1` | `Conta criada! UID ...`; rodapé: `Montante do banco: $1.000,00 ... OK` |
| 2 | `2`: `Bia`, `2` e depois `2`: `Ana`, `9` | Bia criada; Ana de novo: `Já existe conta com o nome Ana` |
| 3 | `1` (Entrar): `Ana`, senha errada | `Identificador ou senha inválidos.` |
| 4 | `1`: `Ana`, `1` | `Login feito`; topo: `Olá, Ana   Saldo: $1.000,00` |
| 5 | `3` (Transferir): `Bia`, `150,50`, `s` | `Transferência feita: $150,50 para Bia.` |
| 6 | `3`: `Bia`, `150,50` | **aviso**: `você transferiu $150,50 para Bia agora há pouco. Fazer OUTRA...?` → `n` cancela |
| 7 | `3`: `Ana` | `Não é possível transferir para a própria conta.` |
| 8 | `3`: `Bia`, `5000`, `s` | `Não foi feita: Saldo insuficiente.` |
| 9 | `2` (Extrato) | data, movimento (`Enviada para Bia`), valor com `+`/`-`, **saldo depois de cada linha** |
| 10 | `4` (Buscar): `Bia` | `Bia -> UID ...` |
| 11 | `0` (Sair da conta) | volta ao menu inicial |

Nos consoles: Gateway mostra `[gateway] requisita...`; o Controle coordenador mostra `[balanceamento] ...`
(alternando entre as cópias); quem executou mostra `[lock] ...`.

**Lock ao vivo (2 Clientes):** VM options do ServidorControle com `-Dbanco.demora=5`. Abrir **2 Clientes**
(▶ duas vezes), entrar como Ana nos dois, e transferir quase ao mesmo tempo nos dois. Um espera o outro
(`[lock] ... esperando travas...` num Controle enquanto o outro mostra `travei`).

**Controle coordenador cai:** com uma transferência em andamento (demora 5), fechar (■) o **Controle 1**.
Gateway: `Controle não respondeu; procuro o coordenador de novo... (tentativa 2/8)`. O Cliente recebe a resposta
normalmente, a Ana continua logada, e o dinheiro saiu **uma** vez (conferir no extrato e no montante).

---

## 4f. Disco + quórum ao religar (passo 7)

**Atenção (vale para todos os testes a partir de agora):** o quórum do **Controle** é **2**: um Controle sozinho fica
em `Aguardando quórum: 1 de 2` e o login fica bloqueado. Ou abra **2 cópias**, ou use `-Dbanco.quorum=1` (teste
rápido). O **Dados** (desde 12/dez, seção 4g) espera a **maioria das cópias que já estiveram juntas**: num banco
novo, uma cópia basta; depois que 3 estiveram juntas, precisa de 2. Duas cópias no mesmo PC precisam de **números diferentes**
(`-Dbanco.replica=1`, `-Dbanco.replica=2`...), senão as duas usam o mesmo arquivo em `estado/`.
No IntelliJ: duplicar a configuração (ex.: `Dados 1` e `Dados 2`), cada uma com o seu `-Dbanco.replica=N` nas VM options.
O jeito mais fácil é o `banco.sh` (abaixo), que já faz isso.

Tudo pelo **Git Bash**, na pasta do projeto. Depois de mudar o código: **package** antes (o `banco.sh` usa o `banco.jar`).
Para cada `./banco.sh <algo>` sozinho, abra uma **janela nova do Git Bash** (no IntelliJ: aba Terminal → ⌄ → Git Bash).

| # | O que fazer | O que deve aparecer |
|---|---|---|
| 0 | `./banco.sh parar` e apagar a pasta `estado/` (`rm -rf estado`) | começa do zero |
| 1 | `./banco.sh tudo` | Dados 1 (banco novo): `Quórum atingido (1 réplicas)` e `Pronta: versão 0`; o Dados 2 copia dele, e os dois mostram `Cópias conhecidas do Dados: 2`. Controle 1: `Aguardando quórum: 1 de 2` até o Controle 2 abrir. Pasta `estado/` com `dados-1.bin`, `dados-2.bin`, `controle-1.bin`, `controle-2.bin` |
| 2 | No Cliente: abrir conta Ana e Bia, entrar como Ana, transferir $100 para Bia | normal |
| 3 | **Persistência:** `./banco.sh parar` e `./banco.sh tudo` de novo | Dados: `Lido do disco: 2 conta(s), versão 3`. No Cliente novo: entrar como Ana → saldo $900, extrato com a transferência, montante OK |
| 4 | Com o `tudo` aberto: `./banco.sh dados -Dbanco.replica=3` (janela nova) | `Pronta: versão 3 (copiada de ..., o banco já estava funcionando)` |
| 5 | Fechar o **Dados 3** (Ctrl+C). No Cliente: transferir $200 para Bia | Ana $700. O `estado/dados-3.bin` ficou com a versão **antiga** (3) |
| 6 | `./banco.sh parar`. Abrir **só**: `./banco.sh nameserver` e `./banco.sh dados -Dbanco.replica=3` | Dados 3: `Lido do disco: ... versão 3` e `Aguardando quórum: 1 de 2 réplicas (maioria de 3 cópias conhecidas)`. Digitar `criar x 1` → `Réplica ainda não está pronta` |
| 7 | Abrir `./banco.sh dados -Dbanco.replica=1` | Dados 3: `Quórum atingido ... Versão mais atual: 4` e `Pronta: versão 4 (copiada de ...)`. `listar` no Dados 3: Ana **$700** (o valor novo, não o antigo) |
| 8 | **Sessão do Controle:** `./banco.sh parar`, `./banco.sh tudo`, entrar como Ana. Fechar os **dois** Controles (Ctrl+C) e reabrir: `./banco.sh controle -Dbanco.replica=1` e `./banco.sh controle -Dbanco.replica=2` | Controle: `Lido do disco: 1 sessão(ões)`. No Cliente (sem entrar de novo): `1` (Saldo) funciona: a sessão continuou valendo |
| 9 | `./banco.sh dados -Dbanco.quorum=1` sozinho (com tudo fechado, só o NameServer) | fica pronta sozinha (quórum 1, para testes rápidos) |

---

## 4g. Escrita só com a maioria das cópias do Dados (12/dez, item 20 de `docs/duvidas-do-lab.md`)

**A regra:** cada cópia do Dados lembra (no disco) o **maior número de cópias que já esteve junto** no grupo. Para
**escrever** (abrir conta, transferir), precisa de **mais da metade** desse número prontas; para **religar**, espera
essa mesma maioria. Com menos, o banco fica em **modo leitura**: saldo, extrato e busca funcionam.

| Cópias que já estiveram juntas | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|
| Prontas para escrever / religar | 1 | 2 | 2 | 3 | 3 |

O número aparece no `listar` de qualquer Dados: `(versão N | cópias conhecidas 3, para escrever precisa de 2 prontas)`.
Para esquecer o número, apagar a pasta `estado/` (com tudo desligado).

| # | O que fazer | O que deve aparecer |
|---|---|---|
| 0 | `./banco.sh parar`, `rm -rf estado`, `./banco.sh tudo` e mais `./banco.sh dados -Dbanco.replica=3` | nos Dados: `Cópias conhecidas do Dados: 3 (antes 2). Para escrever: 2 prontas.` |
| 1 | No Cliente: abrir Ana e Bia, entrar como Ana | normal |
| 2 | Fechar o **Dados 3**. Transferir $100 para Bia | **feita** (2 de 3 prontas) |
| 3 | Fechar o **Dados 2**. Transferir $100 para Bia | `Não foi feita: Banco em modo leitura: só 1 de 3 réplicas do Dados online (precisa de 2 ...)`. No Dados 1: `[modo leitura] escrita recusada`. Saldo e extrato funcionam |
| 4 | Reabrir o Dados 2 (`./banco.sh dados -Dbanco.replica=2`). Transferir de novo | **feita** |
| 5 | **O caso do lab:** fechar o Dados 2 e o Dados 1 (agora tudo do Dados está fechado). Abrir **só** o Dados 3 (o mais velho) | `Aguardando quórum: 1 de 2 réplicas (maioria de 3 cópias conhecidas)` |
| 6 | Abrir o Dados 1 | Dados 3: `Quórum atingido ... Versão mais atual: <a do Dados 1>` e `Pronta: ... (copiada de ...)`. `listar`: os saldos novos. Nada se perdeu |

**Por que nunca perde:** toda escrita ficou em pelo menos 2 das 3 cópias, e quaisquer 2 que religarem têm pelo menos
uma dessas (duas maiorias sempre têm alguém em comum). **Partição:** se a rede dividir, só o lado com a maioria das
cópias conhecidas escreve; o outro fica em modo leitura.

## 4h. Partição e merge (consolidar os estados)

Com 3 Dados juntos (`cópias conhecidas 3`). O comando `isolar` simula tirar o cabo de **um** Dados.

| # | O que fazer | O que deve aparecer |
|---|---|---|
| 1 | No Dados 3: `isolar` | `Isolada...`. Em ~12 s: Dados 3 `Membros agora: [só ele]`; Dados 1 e 2 `Membros agora: [os dois]` |
| 2 | No Dados 1: `transferir ana 100 bia` | `Transferido` (2 de 3 prontas). `listar` no Dados 1: versão nova |
| 3 | No Dados 3: `transferir ana 1 bia` e `listar` | `Banco em modo leitura...`; versão **antiga**, saldos antigos |
| 4 | No Dados 3: `reconectar` e esperar (~20 s) | Dados 3: `Merge: eu estava no lado menor da partição (versão X; a mais atual é Y)` e `Pronta: versão Y`. Dados 1 e 2: `Merge: minha versão (Y) já é a mais atual` |
| 5 | `listar` e `montante` nos 3 | mesma versão, mesmos saldos, montante OK |

Dá para fazer também tirando o cabo de verdade de um PC no lab.

---

## 5. Pelo terminal, sem IntelliJ (Windows ou Linux)

Útil para quem não usa IntelliJ, e é o jeito que vai ser usado no laboratório.

1. Gerar o `banco.jar` (sempre que o código mudar):
   - IntelliJ: painel **Maven** → **Lifecycle** → dois cliques em **package**; ou
   - terminal (precisa do JDK 25 e do Maven instalados): `mvn package`
   - VS Code / Eclipse: abrir a pasta pelo `pom.xml` e rodar o *package* do Maven pela IDE.
   Quem só vai **rodar** (não mexe no código) não precisa de Maven: basta o `banco.jar` pronto e um Java 25.
2. Em cada terminal (um por cópia), na pasta do projeto:
   ```
   java -Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow -cp target/banco.jar org.example.nameserver.NameServer
   java -Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow -cp target/banco.jar org.example.dados.ServidorDados
   ```
   Em **outro computador**, dizer onde está o NameServer (IP do PC onde ele roda):
   ```
   java -Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow -Dnameserver=192.168.0.10:50050 -cp target/banco.jar org.example.dados.ServidorDados
   ```
3. Os comandos e o roteiro são os mesmos das seções 3 e 4.

---

## 6. Problemas comuns

| Sintoma | Causa | O que fazer |
|---|---|---|
| Maven: `could not be resolved` / `PKIX path building failed` | Antivírus (ex.: Avast) com varredura HTTPS | Desligar a varredura HTTPS do antivírus, apagar a pasta da biblioteca que falhou em `~/.m2/repository` (ela guarda a falha num `.lastUpdated`), recarregar o Maven. Detalhes: `historico-do-projeto.md`, seção 11 |
| `pom.xml` com `Cannot resolve symbol 'os.detected.classifier'` em vermelho | Só o editor do IntelliJ não conhece esse nome | Ignorar. O build funciona |
| `WARNING: sun.misc.Unsafe::arrayBaseOffset has been called...` | Falta a VM option `--sun-misc-unsafe-memory-access=allow` | Seção 1 (não é erro, só aviso) |
| Cópia 2 abre mas a cópia 1 fecha | Falta **Allow multiple instances** | Seção 1 |
| As cópias não se veem (`Membros` sempre com 1 nome) | Rede/IPv6/firewall | Conferir a VM option de IPv4; liberar o Java no firewall do Windows; testar com `-Djgroups.bind_addr=127.0.0.1` (só no mesmo PC) |
| Build: `protoc-gen-grpc-java ... basic_string::_M_construct null` | Gerador do gRPC 1.86.0 trava no Windows | O `pom.xml` já usa o 1.85.0 (`grpc.gerador.version`); não trocar |
| `NameServer não respondeu` | NameServer fechado ou em outro PC | Abrir o NameServer; em outro PC usar `-Dnameserver=IP:50050` |
| Erro dizendo que não acha `jgroups-banco.xml` | IntelliJ não reconheceu a pasta `src/main/resources` | Recarregar o Maven (seção 1, passo 2) |
| `Estado recebido` não aparece na cópia 2 | Normal se a cópia 2 for a **primeira** a abrir | A cópia que já tem as contas tem que estar aberta antes |
