# Banco Virtual: o que falta (atualizado em 11/dez, depois dos testes no lab)

Entrega: **14/dez (segunda)**. Enunciado: `docs/SD_TRABALHO - Banco Virtual.pdf` (cada um tem o seu, do Classroom).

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
- **Passo 7:** disco (Dados e Controle) + quórum ao religar (copia da réplica mais atual antes de liberar o login). Teste: `como_testar.md` seção 4f
- `banco.sh` (com `tudo` e `parar`), `docs/LEIAME.txt` e XMLs de reserva TCP + TCPPING (Hemilly)

Como rodar e testar: `docs/como_testar.md`. O porquê de cada decisão: `docs/historico-do-projeto.md`.

## O que falta (obrigatório)

### 1. Pilha de protocolos (XML)
- ~~Revisar a pilha~~ Feito em 12/dez: RED tirado, FD_ALL3 e MERGE3 encurtados, comentário em cada protocolo
  (`src/main/resources/jgroups-banco.xml`; histórico seção 28). **Falta:** passar isso para o relatório.

### 2. Relatório (curto)
- **Rascunho feito em 12/dez:** `docs/Relatorio_BancoVirtual.docx` (e `.pdf`), 6 páginas. **Falta:** pôr os nomes do trio
  e o grupo revisar. Se mudar o .docx, salvar o PDF de novo pelo Word.
- Arquitetura (o mapa em `docs/mapa-banco-virtual.png`).
- Decisões tomadas e por quê (tirar do `historico-do-projeto.md`).
- Pontos fortes e fracos.
- Justificativa dos protocolos do XML (item 1).

### 3. ~~Teste em vários computadores~~ ✅ feito no lab (11/dez)
- Trava entre PCs, transferências cruzadas, réplica que cai e volta, troca de coordenador, sessões depois da queda
  dos Controles: tudo OK. Resultados e explicações em `docs/duvidas-do-lab.md`.
- Ainda conferir: pastas `jre-linux/` e `jre-windows/` (Java 25) ao lado do `banco.sh` no pacote de entrega.

### 4. Correções decididas no lab (detalhes em `docs/duvidas-do-lab.md`)
1. ~~**Só aceitar escrita com a maioria das cópias viva** (item 20).~~ ✅ feito em 12/dez (maioria das cópias
   conhecidas, aprendida sozinha; teste em `como_testar.md` 4g). **Na apresentação, abrir 3 Dados.**
2. ~~**Busca que leva à transferência**~~ (item 13). ✅ feito em 12/dez.
3. ~~**Transferência aceitando nome ou UID**~~ (item 14). ✅ feito em 12/dez.
4. ~~Opcional: login perguntando só "Nome:"~~ (item 15). ✅ feito em 12/dez.
5. ~~Opcional: o Controle mostrar o resultado da transferência~~ (item 9). ✅ feito em 12/dez.

### 5. Estudar e perguntar
- Estudar `docs/duvidas-do-lab.md` inteiro, com prioridade para o item 6 (a trava) e o item 20 (perda no religamento).
- Perguntar ao professor: o montante na tela só atualiza na próxima ação, está certo? (item 4); a correção da
  maioria para escrever é esperada? (item 20).
- Copiar a folha de comandos (`RODAR_NO_LAB.md`, seção 8) para o papel.

## Opcional (se sobrar tempo)
- ~~Partição primária: se a rede dividir, só o lado com a maioria continua.~~ Feito em 12/dez (maioria para escrever
  + merge que consolida os estados; teste em `docs/como_testar.md` 4h).
- Criptografia: hash da senha, `SYM_ENCRYPT` no XML, TLS no gRPC.
- **Descoberta automática do NameServer** (multicast): dispensa digitar o IP; `-Dnameserver=IP:50050` continua como plano B.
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
