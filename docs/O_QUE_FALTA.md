# Banco Virtual: o que falta (atualizado em 06/dez)

Entrega: **11/dez**. Enunciado: `docs/SD_TRABALHO - Banco Virtual.pdf` (cada um tem o seu, do Classroom).

## Já está pronto e testado

O banco funciona de ponta a ponta: **Cliente → Gateway → Controle → Dados**.

| Parte | O que faz |
|---|---|
| NameServer | Agenda "nome → IP:porta". Os coordenadores fazem bind e rebind. |
| Dados (canal JGroups) | Contas, saldos e extratos replicados em todas as cópias: RpcDispatcher + SEQUENCER (mesma ordem) e getState (cópia nova recebe tudo). |
| Controle (canal JGroups) | Sessões (login), regras (nome único, saldo nunca negativo) e **lock** das duas contas, na ordem do UID. Divide o trabalho entre as cópias. |
| Gateway | Registrado como "Banco". Só requisita ao Controle e, se o coordenador cair, procura o novo e reenvia. |
| Cliente (linha de comando) | Abrir conta, login, saldo, extrato, buscar por nome e transferir com confirmação. Montante no rodapé. |
| Número do pedido | Uma transferência reenviada depois de uma queda **não é feita duas vezes**. |

Como rodar e testar: `docs/como_testar.md`. O porquê de cada decisão: `docs/historico-do-projeto.md`.

## O que falta (obrigatório)

### 1. Disco + religar com quórum (passo 7)
- O Dados salva em disco: contas, pedidos já feitos e versão. O Controle salva as sessões.
- Quando tudo é religado, espera um mínimo de réplicas, compara a **versão** e usa a mais atualizada antes de liberar o login.
- Responsável: Anna (com o Claude).

### 2. Pilha de protocolos (XML)
- Revisar o `src/main/resources/jgroups-banco.xml` e **justificar cada protocolo** (isso vai no relatório).
- Fazer uma reserva com TCP + TCPPING, caso o laboratório bloqueie multicast UDP.

### 3. `banco.sh`
- Comandos: `nameserver`, `dados`, `controle`, `gateway`, `cliente` e **`tudo`** (abre tudo num PC só).
- Usa o Java 25 que vai junto (`jre-linux/`, `jre-windows/`) e o `banco.jar`. Assim o lab não precisa ter Java instalado.
- **Precisa ser testado no Linux**: quem usa Linux.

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
- [ ] Dividir os itens 2 a 6 entre nós.

## Para começar a mexer
1. `git clone` do repositório e abrir pelo `pom.xml` no IntelliJ.
2. Seguir a seção 1 do `docs/como_testar.md` (configurações de execução).
3. Painel Maven → Lifecycle → **package** (gera o código do gRPC e o `target/banco.jar`).
