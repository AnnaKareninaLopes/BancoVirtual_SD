# Banco Virtual: o que falta (atualizado em 06/dez)

Entrega: **11/dez**. Enunciado: `docs/SD_TRABALHO - Banco Virtual.pdf` (cada um tem o seu, do Classroom).

## Já está pronto e testado

- Banco funcionando de ponta a ponta: Cliente → Gateway → Controle → Dados
- NameServer com bind e rebind dos coordenadores
- Canal Dados: contas replicadas (RpcDispatcher + SEQUENCER) e getState
- Canal Controle: sessões, regras e lock das duas contas na ordem do UID
- Balanceamento de carga entre as réplicas do Controle
- Gateway: só requisita ao Controle e reenvia se o coordenador cair
- Cliente (linha de comando): abrir conta, login, saldo, extrato, busca por nome, transferência
- Montante no rodapé do Cliente
- Número do pedido: transferência reenviada não é feita duas vezes
- Réplica ou coordenador que cai no meio de uma transferência: o pedido é refeito, sem perder nem duplicar dinheiro

Como rodar e testar: `docs/como_testar.md`. O porquê de cada decisão: `docs/historico-do-projeto.md`.

## O que falta (obrigatório)

### 1. Disco + religar com quórum (passo 7)
- O Dados salva em disco: contas, pedidos já feitos e versão. O Controle salva as sessões.
- Quando tudo é religado, espera um mínimo de réplicas, compara a **versão** e usa a mais atualizada antes de liberar o login.
- **Desenho combinado, passo a passo e testes: `docs/passo7-disco-quorum.md`. Seguir esse roteiro.**

### 2. Pilha de protocolos (XML)
- Revisar o `src/main/resources/jgroups-banco.xml` e **justificar cada protocolo** (isso vai no relatório).
- Fazer uma reserva com TCP + TCPPING, caso o laboratório bloqueie multicast UDP.

### 3. `banco.sh`
- Comandos: `nameserver`, `dados`, `controle`, `gateway`, `cliente` e **`tudo`** (abre tudo num PC só).
- Usa o Java 25 que vai junto (`jre-linux/`, `jre-windows/`) e o `banco.jar`. Assim o lab não precisa ter Java instalado.
- Já passa as opções `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow` (sem a segunda, aparecem avisos `WARNING` na tela).
- Precisa ser testado no Linux.

### 4. `LEIAME.txt`
Como compilar e executar pelo terminal, sem IntelliJ (base: seção 5 do `como_testar.md`).

### 5. Relatório (curto)
- Arquitetura (o mapa em `docs/mapa-banco-virtual.png`).
- Decisões tomadas e por quê (tirar do `historico-do-projeto.md`).
- Pontos fortes e fracos.
- Justificativa dos protocolos do XML (item 2).

### 6. Teste em 2 computadores (um deles Linux)
- NameServer num PC; réplicas de Dados e Controle espalhadas pelos dois PCs.
- Derrubar processos no meio e conferir que o montante continua OK.

## Opcional (se sobrar tempo)
- Partição primária: se a rede dividir, só o lado com a maioria continua.
- Criptografia: hash da senha, `SYM_ENCRYPT` no XML, TLS no gRPC.
- Interface gráfica.

## Combinados
- [ ] Marcar o horário da apresentação.
- [ ] Confirmar com o professor que o grupo é um trio.

## Para começar a mexer

As configurações de execução do IntelliJ **não vão pelo git** (a pasta `.idea/` é pessoal). Cada um prepara a sua.

**Com IntelliJ**
1. `git clone` do repositório e abrir pelo `pom.xml`.
2. Seguir a seção 1 do `docs/como_testar.md`. Em todas as configurações, usar as VM options
   `-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow`.
3. Painel Maven → Lifecycle → **package**: gera o código do gRPC a partir do `banco.proto` e o `target/banco.jar`.
   Repetir sempre que o `banco.proto` mudar. Se mudou só `.java`, o ▶ do IntelliJ já compila.

**Sem IntelliJ (terminal, VS Code, Eclipse, Linux)**
- Para **compilar**: JDK 25 + Maven, e `mvn package` na pasta do projeto (ou o package pela IDE, abrindo o `pom.xml`).
- Para **rodar**: só o `banco.jar` e um Java 25. Os comandos estão na seção 5 do `docs/como_testar.md`
  (no futuro, `./banco.sh`). Cada parte roda num terminal separado.
- Em outro computador, cada processo precisa saber onde está o NameServer: `-Dnameserver=IP:50050`.
