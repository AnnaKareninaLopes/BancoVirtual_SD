# Banco Virtual (SD): plano de arquivos

Plano de **quais arquivos o trabalho vai ter e o que vai em cada um**.
É o que pretendemos agora (26/nov). Pode mudar no caminho; quando mudar, atualizar aqui.

- Enunciado: `docs/SD_TRABALHO - Banco Virtual.pdf` (fora do git; cada um tem o seu, do Classroom)
- Desenho da arquitetura: `docs/mapa-banco-virtual.png`
- O que já foi feito e por quê: `docs/historico-do-projeto.md`

---

## Decisões já tomadas

| O quê | Escolha |
|---|---|
| Linguagem | Java 25, projeto Maven (`pom.xml`) |
| Comunicação em grupo | JGroups **5.3.24.Final** (última com LockService; ver histórico seção 14) |
| RPC | **gRPC** (o enunciado permite RMI, gRPC ou WebService) |
| NameServer | serviço gRPC próprio, com `registrar` e `buscar` |
| Camadas (canais JGroups) | **"Controle"** (regras, sessões, lock) e **"Dados"** (contas, extratos, disco) |
| Interface | CLI primeiro; GUI só se sobrar tempo |

Caminho de uma operação:

```
Cliente --gRPC--> Gateway --gRPC--> coordenador do canal "Controle" --gRPC--> coordenador do canal "Dados"
                     \                     \                                   \
                      +-- todos acham os outros pelo NameServer (registrar / buscar) --+
```

---

## Estrutura de pastas

Cada **pacote** é uma camada do mapa (distribuição vertical).

```
BancoVirtual_SD/
├── PLANO.md                        este arquivo
├── pom.xml                         dependências (JGroups; gRPC vai entrar)
├── banco.sh                        script para rodar na apresentação
├── LEIAME.txt                      como compilar e executar (pedido no enunciado)
├── docs/
│   ├── historico-do-projeto.md
│   ├── mapa-banco-virtual.png/.svg/.html
│   └── relatorio.pdf               relatório final
└── src/main/
    ├── proto/
    │   └── banco.proto             "contrato" do gRPC
    ├── resources/
    │   ├── jgroups-banco.xml       pilha de protocolos personalizada
    │   └── jgroups-banco-tcp.xml   reserva, se o multicast UDP for bloqueado no lab
    └── java/org/example/
        ├── comum/        Conta, Transacao, Disco, Senha, NomesRpc
        ├── dados/        ServidorDados, EstadoDados, DadosServiceImpl
        ├── controle/     ServidorControle, ControleServiceImpl
        ├── gateway/      Gateway
        ├── nameserver/   NameServer
        └── cliente/      ClienteCLI  (+ ClienteGUI, opcional)
```

---

## O que vai em cada arquivo

### `comum/`: peças usadas por várias camadas

| Arquivo | O que tem |
|---|---|
| `Conta.java` | Dados de uma conta: UID, nome, senha (hash), saldo, extrato. |
| `Transacao.java` | Uma linha do extrato: data, tipo (enviada / recebida / abertura), valor, a outra conta. |
| `Disco.java` | Salva o estado num arquivo `.bin` e lê de volta (persistência pedida no enunciado). |
| `Senha.java` | Hash da senha com sal (parte "fácil" da criptografia). |
| `NomesRpc.java` | Atalho para registrar / procurar um nome no NameServer, para não repetir código. |

### `dados/`: canal JGroups "Dados" (onde as contas ficam)

| Arquivo | O que tem |
|---|---|
| `ServidorDados.java` | Entra no canal "Dados". `viewAccepted`: o coordenador se registra no NameServer (e refaz o registro se o coordenador mudar). `getState/setState`: réplica nova recebe as contas. `RpcDispatcher`: escritas aplicadas em todas as réplicas, na mesma ordem (SEQUENCER). Ao religar tudo, espera um mínimo de réplicas, compara quem está mais atualizado e só então libera o uso. |
| `EstadoDados.java` | O estado do canal: todas as contas + número de versão (para saber qual réplica é a mais atual). Calcula o **montante** (soma de todos os saldos). |
| `DadosServiceImpl.java` | A "porta" gRPC por onde o Controle pede coisas ao Dados. |

### `controle/`: canal JGroups "Controle" (onde ficam as regras)

| Arquivo | O que tem |
|---|---|
| `ServidorControle.java` | Clientes logados (sessões). Regras: saldo nunca negativo, nome não pode repetir. **Lock** das duas contas de uma transferência, sempre na ordem do UID (evita deadlock). Pede ao Dados que grave. |
| `ControleServiceImpl.java` | A "porta" gRPC por onde o Gateway faz `requisitaTransferencia()` etc. |

### Demais

| Arquivo | O que tem |
|---|---|
| `gateway/Gateway.java` | Registra o nome **"Banco"** no NameServer e repassa os pedidos do cliente ao Controle. Ele *pede*, não *executa* (como diz o enunciado). |
| `nameserver/NameServer.java` | Uma "agenda": nome → endereço:porta. Funções `registrar` e `buscar`. |
| `cliente/ClienteCLI.java` | Menu: abrir conta, login, saldo, extrato, buscar por nome, transferir. **Montante no rodapé.** |
| `cliente/ClienteGUI.java` | Opcional, no fim. |
| `banco.proto` | Lista as funções de cada serviço (NameServer, Banco, Controle, Dados). O Maven **gera** as classes do gRPC a partir dele; ninguém escreve essas classes. |

### Para entregar (exigidos no enunciado)

- `jgroups-banco.xml`: cada protocolo justificado no relatório
- `banco.sh`: executável para a apresentação
- `docs/LEIAME.txt`: como compilar e executar pelo terminal
- `relatorio.pdf`: arquitetura, decisões, pontos fortes e fracos, protocolos

### Para apagar no fim

- `Main.java`: modelo criado pelo IntelliJ
- `Passo1.java`: exercício inicial; vai para `praticas/` (fora do git)

---

## Ordem de criação

| # | O que | Arquivos | Status |
|---|---|---|---|
| 1 | Contas só na memória, só JGroups (sem gRPC) | `Conta`, `Transacao`, `ServidorDados` | feito (26/nov) |
| 2 | Estado entre réplicas + escrita replicada + montante | `getState/setState`, `RpcDispatcher`, `jgroups-banco.xml` (SEQUENCER); o estado ficou no próprio `ServidorDados` | feito (06/dez) |
| 3 | gRPC + NameServer | `banco.proto`, `NameServer`, `DadosServiceImpl`, `NomesRpc`, `pom.xml` | feito (06/dez) |
| 4 | Camada de controle (sessões, regras, lock) | `ServidorControle`, `ControleServiceImpl` | feito (06/dez) |
| 5 | Gateway | `Gateway` | feito (06/dez) |
| 6 | Cliente: banco funcionando de ponta a ponta | `ClienteCLI` | feito (06/dez) |
| 7 | Disco + religar com quórum | `Disco`, `Quorum`, ajustes no `ServidorDados` e no `ServidorControle` | feito (10/dez) |
| 8 | Entregáveis | XML justificado, `banco.sh`, `docs/LEIAME.txt`, relatório | a fazer |
| 9 | Extras, se der tempo | `Senha` (hash), `SYM_ENCRYPT` no XML, TLS no gRPC, GUI | opcional |

---

## Como rodar (por enquanto)

- Abrir o projeto no IntelliJ (ou outra IDE com Maven) e esperar o Maven baixar as dependências.
- Na configuração de execução, usar **VM options** `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow`
  e marcar **Allow multiple instances** para rodar várias cópias.
- Detalhes em `docs/historico-do-projeto.md`, seção 4.
