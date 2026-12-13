# Histórico do projeto: Banco Virtual (SD)

Anotações do que foi feito, **por que** foi feito e **como explicar**.
Serve para estudar, para o relatório e para a apresentação.

---

## 0. Ambiente (20/nov)

| O quê | Versão | Para quê |
|---|---|---|
| JDK (Java) | 25 | Compilar e rodar o Java |
| IntelliJ IDEA | 2026.3 | Editor |
| Maven | (vem no IntelliJ) | Baixa as bibliotecas e compila o projeto, a partir do `pom.xml` |
| JGroups | 5.5.8.Final | Comunicação em grupo entre réplicas |

- O `pom.xml` é a "lista de compras" do projeto: diz qual Java usar e quais bibliotecas baixar.
  O Maven guarda o que baixa em `C:\Users\Ana\.m2\repository`.
- **A aula usou JGroups 3.6.4** (de 2015). Escolhemos o 5.5.8, que é a versão atual.
  Por isso alguns nomes mudam em relação aos exemplos da aula (ver seção 3).

## 1. Decisões de projeto

### Por que gRPC (e não RMI ou WebService)? (21/nov)
O enunciado pede "alguma tecnologia de RPC (ex.: RMI, gRPC ou WebService)". Escolhi **gRPC** porque:
- já pratiquei gRPC na aula;
- é RPC "de verdade": chamo `banco.transferir(...)` como se fosse um método local;
- o contrato fica num arquivo `.proto`, independente de linguagem;
- não tenho a limitação do `rmiregistry` (que só aceita registro feito da mesma máquina).
  O NameServer vira um serviço gRPC pequeno, feito por mim, com `registrar` e `buscar`.

| | Java RMI | gRPC | WebService (REST) |
|---|---|---|---|
| Linguagens | só Java | várias | várias |
| Contrato | `interface` Java | arquivo `.proto` | rotas HTTP + JSON |
| Formato na rede | objeto Java serializado | Protobuf (binário) sobre HTTP/2 | texto JSON sobre HTTP |
| Servidor de nomes | rmiregistry (pronto) | não tem, fiz o meu | não tem |

### Arquitetura
Ver `docs/mapa-banco-virtual.png`.
Cliente → (gRPC) → Gateway → (gRPC) → canal JGroups "Controle" → (gRPC) → canal JGroups "Dados".

---

## 2. Passo 1: duas cópias se enxergando (22/nov)

**Objetivo:** ver o JGroups funcionando. Programas que entram no grupo com o mesmo nome se enxergam,
e um deles é o **coordenador**.

Arquivo: `src/main/java/org/example/Passo1.java`
(versão mínima do `ExemploBasico.java` da aula, só com o `viewAccepted`)

```java
package org.example;

import org.jgroups.JChannel;
import org.jgroups.Receiver;
import org.jgroups.View;

public class Passo1 implements Receiver {

    public static void main(String[] args) throws Exception {
        JChannel canal = new JChannel();          // 1. cria o "rádio" (configuração padrão)
        canal.setReceiver(new Passo1());          // 2. diz quem vai ouvir os avisos do canal
        canal.connect("Teste");                   // 3. entra no grupo chamado "Teste"
        System.out.println(">> Eu sou: " + canal.getAddress());
        Thread.sleep(Long.MAX_VALUE);             // 4. fica rodando (senão o programa termina)
    }

    @Override
    public void viewAccepted(View view) {         // 5. o JGroups chama isto quando alguém entra/sai
        System.out.println(">> Membros agora: " + view.getMembers());
        System.out.println(">> Coordenador:   " + view.getCoord());
    }
}
```

### As três bibliotecas (imports)
`import` diz ao Java onde procurar uma peça pronta. As três vêm do jar do JGroups.

| Import | O que é | Analogia |
|---|---|---|
| `JChannel` | O canal: conecta o programa ao grupo. `connect`, `send`, `close`. | o **rádio** |
| `Receiver` | Interface com os métodos que o JGroups chama **em mim** quando algo acontece. | o **ouvido** |
| `View` | A "foto" do grupo naquele momento: membros e coordenador. | a **lista de presença** |

`canal.setReceiver(new Passo1())` = "rádio, quando acontecer algo, avise este ouvido".

### Palavras do Java
- `implements Receiver`: a classe promete ter os métodos da interface `Receiver`.
- `@Override`: este método é um dos prometidos (não um inventado).
- `throws Exception`: o método pode dar erro (de rede, por exemplo). Por enquanto o erro só aparece na tela.
- `Thread.sleep(Long.MAX_VALUE)`: "dorme para sempre", para o programa não terminar e sair do grupo.

### O que aparece quando roda sozinho
```
INFO: local_addr: 46c05f6b-..., name: DESKTOP-PVPDTHU-12300      ← identidade dada pelo JGroups
GMS: address=..., cluster=Teste, physical address=192.168.0.111:61053   ← IP e porta reais
INFO: no members discovered after 1,01s: creating cluster as coordinator  ← ninguém respondeu: eu crio o grupo
>> Membros agora: [DESKTOP-PVPDTHU-12300]
>> Coordenador:   DESKTOP-PVPDTHU-12300
>> Eu sou: DESKTOP-PVPDTHU-12300
```
- **GMS** (Group Membership Service): protocolo que cuida de quem entra e quem sai.
- "Membros agora" sai **antes** de "Eu sou" porque o `connect` só termina depois que já entrei no grupo,
  e entrar já dispara o `viewAccepted`.

---

## 3. JGroups 3 (aula) → JGroups 5 (projeto)

| Na aula (3.6.4) | No projeto (5.5.8) | Por quê |
|---|---|---|
| `extends ReceiverAdapter` | `implements Receiver` | No 5 a interface `Receiver` já traz os métodos vazios (métodos `default` do Java 8). A classe `ReceiverAdapter` deixou de existir. |
| `new Message(null, texto)` | `new ObjectMessage(null, texto)` | No 5 há tipos diferentes de mensagem. (será usado no Passo 2) |

**Por que `implements` é melhor que `extends`:** em Java uma classe só pode ter **um** `extends`
(um "pai"), mas vários `implements`. Antes, o único "pai" ficava preso ao JGroups. Agora fica livre.

```
JGroups 3:  Receiver (interface) → ReceiverAdapter (classe, métodos vazios) → ExemploBasico
JGroups 5:  Receiver (interface já com métodos vazios)                     → Passo1
```

---

## 4. Configuração no IntelliJ (Run → Edit Configurations)

| Campo | Valor | Para quê |
|---|---|---|
| Main class | `org.example.Passo1` | qual classe tem o `main` a rodar |
| **VM options** | `-Djava.net.preferIPv4Stack=true` | configuração para o **Java**, ver abaixo |
| Program arguments | (vazio) | valores para o **meu programa** (chegam no `String[] args`) |
| Allow multiple instances | ☑ | deixa rodar várias cópias ao mesmo tempo (várias réplicas) |

### O que é VM options?
O Java não roda direto no Windows. O caminho é:

```
Passo1.java  --(javac compila)-->  Passo1.class (bytecode)  --(java.exe = JVM roda)-->  programa rodando
```

**JVM** (Java Virtual Machine) é o programa `java.exe` que executa o bytecode.
**VM options** são configurações passadas **para a JVM**, antes do meu programa começar. Exemplos:
- `-Xmx512m`: limite de memória;
- `-Dnome=valor`: cria uma "propriedade do sistema", que qualquer código pode ler com
  `System.getProperty("nome")`.

`-Djava.net.preferIPv4Stack=true` diz à parte de rede do Java: **use IPv4** (endereços tipo
`192.168.0.111`) em vez de IPv6. O Windows tem as duas, e o multicast do JGroups costuma falhar
se escolher IPv6. O script da aula usava a mesma opção ("necessário forçar IPv4 para funcionar na
rede cabeada dos laboratórios do IFMG").

Linha de comando equivalente ao que o IntelliJ faz:
```
java  -Djava.net.preferIPv4Stack=true   -cp ...   org.example.Passo1   (argumentos)
      └──────── VM options ──────────┘           └── a classe ──┘     └ Program arguments ┘
```

---

## 5. De onde vem a configuração do JGroups?

`new JChannel()` **sem nada** dentro usa o arquivo **`udp.xml` que vem dentro do jar** do JGroups
(`C:\Users\Ana\.m2\repository\org\jgroups\jgroups\5.5.8.Final\jgroups-5.5.8.Final.jar`).
Um `.jar` é um `.zip` de classes e arquivos. Para ver o XML no IntelliJ:
**External Libraries → Maven: org.jgroups:jgroups:5.5.8.Final → jgroups-5.5.8.Final.jar → udp.xml**.

O XML é a **pilha de protocolos**: cada linha é uma "camada" com uma tarefa. A mensagem desce a
pilha ao ser enviada e sobe ao ser recebida.

| Protocolo (5.5.8) | Tarefa | Aparece no log? |
|---|---|---|
| `UDP` (via udp-default.xml) | transporte: manda os pacotes pela rede (multicast) | `physical address=192.168.0.111:51404` |
| `PING` | descoberta: "tem alguém no grupo Teste?" | `no members discovered after 1,01s` |
| `MERGE3` | junta grupos que se separaram (rede caiu e voltou) | |
| `FD_SOCK2`, `FD_ALL3` | *Failure Detection*: percebe quem caiu | `FD_SOCK2 ... server listening on *:51504` |
| `VERIFY_SUSPECT2` | confere se o suspeito caiu mesmo, antes de expulsar | |
| `pbcast.NAKACK2` | entrega confiável e em ordem (FIFO) das mensagens para o grupo | |
| `UNICAST3` | o mesmo, para mensagens de 1 para 1 | |
| `pbcast.STABLE` | limpa mensagens antigas que todos já receberam | |
| `pbcast.GMS` | *Group Membership*: entradas, saídas, View, coordenador | `GMS: address=...`, `viewAccepted` |
| `MFC`, `UFC` | controle de fluxo (ninguém afoga os outros) | |
| `FRAG2` | quebra mensagens grandes em pedaços | |
| `pbcast.STATE_TRANSFER` | getState / setState (Passo 3) | |

O `basico.xml` da aula (`praticas/prática_JGroups/exemplo-RPC-helloworld/basico.xml`, JGroups 3) é
uma pilha mínima: `UDP, PING, FD, VERIFY_SUSPECT, pbcast.NAKACK2, pbcast.GMS`.
Mais tarde faremos o **nosso** XML (`banco.xml`, entregável), escolhendo e justificando cada protocolo
(e acrescentando `SEQUENCER` para ordem total e `SYM_ENCRYPT` para criptografia).

---

## 6. Pendente
- [x] Rodar 2 cópias: a 2ª entrou e viu `[49450, 58412]`, coordenador = 49450 (a 1ª)
- [x] Ver na 1ª aba a View nova com 2 membros
- [x] Parar a 1ª: a 2ª recebeu View nova só com ela (`[...51153]`) e **virou coordenadora** sozinha

**Passo 1 concluído (22/nov).** Conclusão para explicar: o coordenador é sempre o **primeiro da View**.
Quando ele cai, o JGroups (FD_SOCK2 detecta, GMS instala View nova) promove o próximo, sem eu programar nada.
No projeto, é nesse `viewAccepted` que o novo coordenador vai chamar `registrar` no NameServer.

**Fonte do `-Djava.net.preferIPv4Stack=true`:** os scripts da aula, por exemplo
`praticas/prática_JGroups/helloworld-receiveMensagem/compila-e-executa.sh`:
```bash
## 2) Necessário forçar IPv4 para funcionar na rede cabeada dos laboratórios do IFMG
IPV4="-Djava.net.preferIPv4Stack=true"
...
java $IPV4 ExemploBasico
```
(aparece em todos os 12 scripts `.sh` da prática de JGroups).

---

## 7. Próximo: Passo 2, mensagens entre as cópias (começa 23/nov)
- Criar `ServidorDados.java` (versão JGroups 5 do `ExemploBasico` da aula): `receive(Message)` + `new ObjectMessage(null, texto)` + `canal.send(...)`.
- Configurar VM options e Allow multiple instances **também** para o Passo2 (a configuração é por classe).
- Experimento: digitar numa aba e ver nas duas. Palpite a conferir: a mensagem aparece também na aba de quem enviou? O script também passa
`-Djgroups.bind_addr=<IP>`, para escolher a placa de rede quando o PC tem várias. Vamos precisar
disso no teste em 2 computadores.
- [ ] Parar a 1ª e ver a 2ª virar coordenadora

---

## 8. Plano de arquivos + Git (26/nov)
- Decidi parar de criar arquivos de exercício (`Passo1`, `Passo2`...): de agora em diante,
  cada passo constrói uma classe que **fica** no trabalho final.
- A lista de arquivos, o que vai em cada um e a ordem de criação estão em `PLANO.md` (na raiz),
  para o grupo acompanhar.
- `.gitignore`: ignora `target/` (o Maven recria), `.idea/` (configuração pessoal da IDE)
  e os arquivos de estado (`estado/`, `*.bin`) e logs que o programa vai gerar ao rodar.
- `Passo1.java` e o `Main.java` (modelo do IntelliJ) foram movidos para `praticas/meus-passos/`
  (fora do git e fora da compilação). Em `src/` fica só o código do trabalho.

---

## 9. ServidorDados guardando contas (26/nov)
- Novas classes em `comum/`: `Conta` (UID, nome, senha, saldo **em centavos**, extrato) e
  `Transacao` (um `record`: data, tipo, valor, outra conta). As duas são `Serializable`, então
  podem viajar pelo JGroups e ser salvas em disco.
- Centavos em `long` em vez de `double`: o `double` erra contas com dinheiro, e o montante precisa fechar exato.
- `ServidorDados` (pacote `dados/`) agora tem `Map<String, Conta> contas` (UID → Conta) e comandos de
  teste pelo teclado: `criar`, `listar`, `extrato`, `transferir`, `montante`.
  UID com `UUID.randomUUID()`. Busca por nome também impede nome duplicado.
- **Experimento:** criei contas na 1ª cópia e, na 2ª, o `listar` veio **vazio**.
  Por quê: cada cópia é um **processo separado, com a sua própria memória**. Estar no mesmo canal
  não compartilha memória; em sistema distribuído só existe o que é enviado **por mensagem**.
  Faltam: (1) cada escrita ser enviada a todas as réplicas (`RpcDispatcher`) e
  (2) quem entra depois receber o que já existe (`getState/setState`).
- Por que `senhaConfere(tentativa)` e não `getSenha()`: a senha **nunca sai** de dentro da `Conta`
  (encapsulamento). Quem quer conferir entrega a tentativa e recebe só sim/não. Quando a senha virar
  hash, só a `Conta` muda; o resto do sistema continua chamando `senhaConfere`.
- Teste do Passo 2 (mensagens): a mensagem enviada aparece **também em quem enviou**. O JGroups entrega
  o multicast a todos, inclusive ao remetente (dá para desligar com `canal.setDiscardOwnMessages(true)`).
  Isso vai ser útil no `RpcDispatcher`: a réplica que pede a escrita também a executa, na mesma ordem das outras.

---

## 10. Próxima sessão (27/nov)
1. Explicação **linha a linha** de todo o código atual: `Conta`, `Transacao`, `ServidorDados`.
2. Passo 2 do plano: `RpcDispatcher` (criar/transferir em todas as réplicas, na mesma ordem)
   e `getState/setState` (quem entra depois recebe as contas).
   Objetivo: criar a Ana numa cópia e ela aparecer no `listar` da outra.

---

## 11. gRPC no pom.xml (06/dez)
- Conferi o enunciado de novo: **só a lista "CURIOSIDADES" é opcional** (criptografia, partição de rede,
  compressão...). Gateway, 2 canais, lock, disco e quórum ao religar são obrigatórios. A UI pode ser só CLI.
- O `pom.xml` ganhou 4 partes:
  - **Dependências do gRPC** (`grpc-netty-shaded`, `grpc-protobuf`, `grpc-stub`): rede, formato das
    mensagens e o "objeto remoto" que o cliente chama. Mais `annotations-api`, que o código gerado usa
    e o Java 9+ não traz mais.
  - **`protobuf-maven-plugin`**: a cada build, lê `src/main/proto/*.proto` e **gera** as classes Java do gRPC
    (em `target/`, ninguém escreve essas classes à mão).
  - **`os-maven-plugin`**: descobre o sistema (Windows/Linux) para baixar o `protoc` certo.
  - **`maven-shade-plugin`**: `package` junta o nosso código, o JGroups e o gRPC num único `target/banco.jar`,
    que o `banco.sh` vai rodar na apresentação.
  - Versões: gRPC 1.86.0 e protobuf 3.25.9 (precisam combinar entre si).
- **Problema:** o Maven não conseguia baixar (`os-maven-plugin ... could not be resolved`).
  Causa: o **Avast** faz "varredura HTTPS": abre a conexão segura e troca o certificado do site pelo dele.
  O Windows confia no Avast, o Java não, e o Maven recusa o download.
  O Maven Central só aceita HTTPS, para ninguém trocar uma biblioteca por uma falsa no caminho.
  (O **nosso banco não usa HTTPS**: JGroups e gRPC vão em texto simples. Criptografia é o item opcional.)
- **Solução:** desligar o Avast enquanto o Maven baixa, apagar `~/.m2/repository/kr/motd`
  (o Maven guarda a falha num arquivo `.lastUpdated` e não tenta de novo), recarregar o Maven
  e rodar **Lifecycle → package** → `BUILD SUCCESS`.
  Depois de baixado, fica guardado no `.m2`; só precisa repetir se entrar dependência nova.

---

## 12. Réplicas iguais: RpcDispatcher + SEQUENCER + getState (06/dez)
- **Dois "RPCs", dois caminhos:** gRPC entre programas diferentes (cliente → gateway → camadas);
  `RpcDispatcher` (JGroups) entre as cópias do **mesmo** programa, dentro de um canal.
  O enunciado pede os dois.
- **Pedir × aplicar.** O comando do teclado (`criar`, `transferir`) só **pede**: sorteia o UID,
  marca a hora uma vez e manda ao canal "todos executem `aplicarCriarConta(...)`".
  Os métodos `aplicar*` rodam em **todas** as réplicas (inclusive a que pediu), que respondem sim/não.
  Quem pediu espera todas responderem (`RequestOptions.SYNC()`) antes de mostrar o resultado:
  a escrita só vale depois da confirmação.
- **Conferências dentro do `aplicar*`** (nome repetido? tem saldo?): todas as réplicas decidem igual.
  Se a conferência fosse antes de enviar, dois pedidos simultâneos de "criar Ana" passariam os dois.
- **Ordem total (SEQUENCER).** Sem ele, duas transferências simultâneas podem chegar em ordens diferentes
  e as réplicas discordarem de quem tem o dinheiro. Com ele, toda mensagem passa pelo coordenador,
  que a numera. Slides (Coordenação): multicast confiável + ordem total = **multicast atômico**.
- **Nosso XML:** `src/main/resources/jgroups-banco.xml` = `udp.xml` do JGroups 5.5.8 + `SEQUENCER`
  (mesmo lugar do `sequencer.xml` do JGroups) + `bind_addr` configurável (`-Djgroups.bind_addr=IP`).
  Os exemplos do professor também usam XML próprio (`sequencer.xml`, `state-transfer.xml`...).
  Revisar e justificar cada protocolo: dia 10.
- **Hora × versão.** Slides (Replicação): o estado de uma réplica é *função determinística* do estado
  inicial e da sequência de operações. Por isso:
  - a **hora** do extrato é marcada uma vez, por quem pede, e vai no pedido (a `Conta` recebe `quando`
    em vez de chamar `LocalDateTime.now()`); relógios de máquinas diferentes derivam (slides: ~8,6 s/dia);
  - a **versão** (`versao++` a cada escrita aplicada) é igual em todas as réplicas, como um relógio
    lógico. Ela vai servir no religamento (dia 9) para saber qual réplica está mais atualizada.
- **getState/setState** (igual ao `exemplo-StateTransfer` do professor): depois do `connect`,
  `sincronizaEstadoDaReplica()` chama `canal.getState(null, 10000)`. O coordenador escreve contas + versão;
  a réplica nova lê e substitui. Se é a primeira réplica, o JGroups não faz nada.
- **`synchronized`:** agora o teclado e o JGroups mexem no mesmo mapa; um espera o outro terminar.
- **Teste (06/dez), 2 cópias:** criar Ana na cópia 1 → aparece na 2; criar Bia na 2 → aparece na 1;
  "criar Ana" de novo é recusado; transferência numa cópia → montante OK e **mesma versão** nas duas.
  Cópia que entra **depois** recebe "Estado recebido: 2 conta(s), versão 3", com o extrato completo.

---

## 13. gRPC + NameServer + rebind (06/dez)
- **`src/main/proto/banco.proto`:** o "contrato". Serviço **NameServer** (`Registrar` = bind/rebind,
  `Buscar` = lookup) e serviço **Dados** (`CriarConta`, `Transferir`, `BuscarUid`, `ConferirSenha`,
  `Saldo`, `Extrato`, `Montante`): tudo o que o Controle vai pedir ao Dados.
  O Maven gera as classes (`NameServerGrpc`, `DadosGrpc`, as mensagens) em `target/generated-sources`.
  `ConferirSenha` devolve só sim/não: a senha nunca sai do Dados (mesma ideia do `senhaConfere`).
- **`nameserver/NameServer`:** agenda `nome -> "IP:porta"` na porta **50050**. Mostra quando um registro muda.
- **`comum/NomesRpc`:** atalho `registrar` / `buscar` usado por todas as camadas. Onde está o NameServer:
  `-Dnameserver=IP:porta` (padrão `localhost:50050`). `usePlaintext()` = sem criptografia (TLS é opcional).
- **`dados/DadosServiceImpl`:** a porta gRPC do Dados. Só traduz gRPC <-> Java, sem regras.
- **`ServidorDados`:**
  - as operações agora **devolvem** o resultado (UID, motivo do erro...), porque quem chama pode ser o gRPC;
  - **toda** réplica abre uma porta gRPC (porta livre escolhida pelo sistema), porque qualquer uma pode virar
    coordenadora; o endereço anunciado usa o **mesmo IP do JGroups** (no laboratório, o IP da rede);
  - **só o coordenador** registra "Dados" no NameServer: ao virar coordenador (`viewAccepted` = **rebind**,
    como pede o enunciado) e reconfirmando a cada 5 s (se o NameServer abrir depois ou reiniciar, o registro volta).
- **Problema no build:** o gerador `protoc-gen-grpc-java` **1.86.0** trava no Windows
  (`basic_string::_M_construct null not valid`). O 1.85.0 funciona. No `pom.xml`, só o gerador ficou em 1.85.0
  (`grpc.gerador.version`); a biblioteca continua 1.86.0 (código gerado por versão mais antiga roda na mais nova).
- **Teste (06/dez):** NameServer + 2 réplicas + um cliente de teste gRPC. Lookup achou a cópia 1;
  criar conta, nome repetido recusado, senha certa/errada, transferência e "Saldo insuficiente" funcionaram;
  ao fechar a cópia 1, a cópia 2 virou coordenadora e o NameServer mostrou o **rebind**; o lookup seguinte
  achou a cópia 2, com todos os dados. Montante sempre OK.

---

## 14. Lock distribuído: JGroups 5.5.8 → 5.3.24 (06/dez)
- **Para que serve o lock:** a mesma conta pode ser movimentada ao mesmo tempo a partir de servidores diferentes
  (ex.: a Ana no celular e no computador, cada pedido num servidor de controle). Sem trava, os dois consultam
  o saldo ao mesmo tempo, os dois veem $1.000 e os dois aprovam $800. Com trava, um espera o outro terminar.
  Na transferência travamos as **duas** contas, sempre na **ordem do UID** (evita deadlock, dica do enunciado).
- **Descoberta:** o JGroups **retirou** o lock (`LockService`, `CENTRAL_LOCK`, `CENTRAL_LOCK2`) a partir da **5.4**.
  A última versão com ele é a **5.3.24.Final**. Testei nosso código (Dados + gRPC) nela: funciona sem mudança,
  e todos os protocolos do `jgroups-banco.xml` existem. O `exemplo-Mutex` do professor usa esse mesmo lock.
- **Por que foi retirado:** o código aponta para o texto do autor do JGroups, Bela Ban, *"I hate distributed locks!"*
  (belaban.blogspot.com, 2020): *"Multiple cluster members in JGroups can hold the same lock when there is a partition."*
  Se a rede se divide, cada lado elege um coordenador e os dois concedem a mesma trava. Sem partição, funciona.
  A alternativa sugerida por ele é **consenso** (jgroups-raft: a trava só vale com a maioria), mais complexa
  e que pode deixar pedidos bloqueados por muito tempo.
- **Escolha:** usar o lock da 5.3.24 (`CENTRAL_LOCK2`: quando o coordenador cai, o novo reconstrói a tabela
  de travas perguntando a todos). Motivos: é o que o enunciado/professor pedem (barema: "bloqueios/travas" do JGroups);
  a falha só ocorre com partição de rede, que o enunciado coloca como item **opcional** ("curiosidades");
  e há uma 2ª proteção: o Dados confere o saldo dentro do `aplicarTransferencia`, em ordem total.
  Para o relatório: **ponto fraco consciente** (AP × CP, consenso, particionamento primário).
- **Particionamento (opcional, se sobrar tempo):** "particionamento primário" dos slides: só o lado com
  **maioria** (quórum, o mesmo número do religamento do passo 7) aceita escritas; a minoria fica só leitura.
  Na reunião (`MERGE3` → MergeView), a minoria copia o estado da maioria (`getState`). Isso também evita
  a trava duplicada.

---

## 15. Camada de Controle: sessões + lock (06/dez)
- **Separação das camadas:** Controle = "**pode** fazer?" (sessão, senha, saldo, trava); Dados = "**onde** está e
  como guardar". Analogia: atendente × cofre. O cliente nunca fala direto com o Dados.
- **`controle/ServidorControle`** (canal JGroups "Controle", `jgroups-controle.xml`):
  - **Login:** confere a senha no Dados (`ConferirSenha`, só sim/não) e cria uma **sessão** (token aleatório).
    Depois o cliente se identifica pelo token, não pela senha. Aceita UID ou nome como identificador.
  - **Sessões replicadas** (`RpcDispatcher` + `getState`, como no Dados): são o estado da camada
    ("clientes autenticados, atualmente online", diz o enunciado). Se o coordenador cai, ninguém perde o login.
  - **Transferência (realizaTransferencia):** sessão → trava as **duas** contas na **ordem do UID** →
    consulta o saldo no Dados → pede a transferência → destrava no `finally` (sempre, mesmo com erro).
    `tryLock` com limite de 30 s: se a conta continuar ocupada, responde "Conta ocupada; tente de novo."
  - Acha o Dados pelo NameServer; se o Dados que conhecia caiu, **busca de novo** e tenta mais uma vez.
  - O coordenador se registra como **"Controle"** no NameServer (rebind igual ao Dados).
- **`comum/RegistroNoNameServer`:** o código de "registrar o coordenador + rebind + reconfirmar a cada 5 s"
  saiu do `ServidorDados` para esta classe, usada pelo Dados e pelo Controle (sem repetir código).
- **`jgroups-controle.xml`:** igual ao do Dados + **`CENTRAL_LOCK2`** (o lock só existe nesta camada) e
  endereço/porta de multicast próprios (239.8.8.9:45589), para os dois canais não dividirem o mesmo tráfego.
- **`banco.proto`:** serviço **Controle** (AbrirConta, Login, Logout, BuscarPorNome, Saldo, Extrato,
  Transferir, Montante).
- **Teste (06/dez):** NameServer + 2 Dados + 2 Controles. Conta repetida recusada; senha errada recusada;
  a 2ª cópia do Controle recebeu a sessão já aberta; com a conta da Ana travada na cópia 1, a transferência
  da cópia 2 **esperou** e só passou depois de destravar; transferência para si mesmo e sem saldo recusadas;
  ao fechar o Dados 1, o Controle continuou funcionando com o Dados 2; montante sempre OK.

---

## 16. Balanceamento de carga no Controle + lock visível (06/dez)
- **Problema percebido:** pelo desenho básico (Gateway → NameServer → **coordenador** do Controle), todos os pedidos
  caíam no mesmo servidor. A trava protegia pedidos simultâneos **dentro** dele (cada pedido gRPC é uma thread),
  mas as outras réplicas só ficavam de reserva, e a disputa **entre servidores** não acontecia com clientes reais.
- **Solução (DICA da pág. 5 do enunciado):** o coordenador "sorteia algum membro de seu grupo para repassar o pedido
  (balanceamento de carga) mas, ainda assim, o próprio coordenador é quem repassará a resposta ao cliente do RPC".
  - O coordenador recebe a transferência (gRPC), confere a sessão, escolhe uma réplica em **rodízio** (pode ser ele)
    e repassa com `RpcDispatcher.callRemoteMethod` (só para aquela réplica).
  - A réplica escolhida executa `executarTransferencia` (travas, saldo, Dados) e devolve o resultado ao coordenador,
    que **responde ao cliente**.
  - O repasse vai com a flag **OOB** ("fora da fila"): a réplica fica esperando a trava, e quem concede a trava
    (`CENTRAL_LOCK2`) é o coordenador, pelo mesmo canal. Na fila normal, o pedido bloquearia a chegada da
    "trava concedida" e os dois esperariam para sempre. Conferido no código do JGroups: as mensagens do lock são normais.
- **Mensagens no console** de cada réplica: `[balanceamento] ...` no coordenador e
  `[lock] Ana -> Bia: esperando travas... / travei / destravei` em quem executa.
- **"Câmera lenta" para a apresentação:** `-Dbanco.demora=5` (VM option) segura as travas por 5 s em cada
  transferência, para a disputa ficar visível. Sem a opção, não há demora.
- O Dados passou a devolver o **nome** junto com o saldo (para as mensagens mostrarem nomes, não UIDs).
- **Teste (06/dez):** 3 réplicas do Controle com demora de 3 s; 3 clientes gRPC ao mesmo tempo:
  Ana→Bia $600, Ana→Caio $600, Bia→Ana $100. Cada uma rodou numa réplica **diferente**; as respostas chegaram
  em 3 s, 6 s e 9 s (uma esperando a outra pela trava); Ana→Caio foi recusada por saldo insuficiente
  (sobravam $400); montante $3000 OK; saldo final da Ana $500.

---

## 17. Número do pedido (idempotência) + réplica que cai no meio (06/dez)
- **Problema (citado pelo professor):** o mesmo pedido de transferência chegar **duas vezes**. Ex.: a transferência
  foi feita, mas a resposta se perdeu (rede, servidor caiu) e quem pediu **reenvia**; ou clique duplo.
  Sem cuidado, o dinheiro sairia duas vezes.
- **Solução:** cada transferência leva um **número único** (`id_pedido`, um UUID) gerado por quem pede
  (o Cliente; sem Cliente, o Controle gera). Reenviar = mandar com o **mesmo** número.
  - O **Dados** guarda os números já executados (`pedidosFeitos`), em todas as réplicas, e manda junto no getState
    (e, no passo 7, no disco). Se chega um número já feito, ele **não executa de novo** e responde "ok".
  - O **Controle**, depois de travar e **antes** de conferir o saldo, pergunta ao Dados `PedidoJaFeito`.
    Precisa ser antes do saldo: senão o reenvio de uma transferência que deu certo responderia
    "saldo insuficiente" (o dinheiro já saiu). Responde "Pedido repetido: já tinha sido feita".
  - Só as transferências **feitas** são guardadas; uma recusada (sem saldo) pode ser tentada de novo.
- **Réplica do Controle cai no meio:** se a réplica que recebeu o repasse cai, o coordenador recebe
  `SuspectedException` e executa **ele mesmo, com o mesmo número**. Se ela tinha chegado a transferir, o Dados
  reconhece o número e não repete. A trava que a réplica morta segurava é liberada pelo `CENTRAL_LOCK2`
  quando ela sai da view.
- **Teclado do Controle:** `repetir` reenvia a última transferência com o mesmo número (para demonstrar).
- **Teste (06/dez):** NameServer + Dados + 2 Controles (demora 6 s).
  - pedido-X: 1ª vez OK; reenvio pelo Controle → "Pedido repetido"; reenvio direto no Dados → ignorado;
    saldo da Ana $700 (saiu só uma vez).
  - pedido-Y repassado à cópia 2, que foi **derrubada** segurando as travas: o coordenador percebeu, executou
    o mesmo pedido, saldo $400 (saiu uma vez), montante $2000 OK.

---

## 18. Gateway (06/dez)
- **O que é:** o front-end (FE dos slides). O Cliente só conversa com ele. Não tem regra nem réplicas: só repassa.
- **Enunciado (pág. 4):** o gateway registra "Banco" no NameServer; o cliente faz `lookup("Banco")`; o gateway
  *pede* ao Controle, não executa: funções `requisitaTransferencia()`, `requisitaSaldo()`, etc.
- **banco.proto:** serviço `Banco` (a API do Cliente), com as mesmas mensagens do Controle.
- **Gateway.java:**
  - gRPC em porta livre; registra `Banco -> IP:porta` e reconfirma a cada 5 s (se o NameServer reiniciar, volta sozinho).
  - O IP vem de `NomesRpc.meuIp()`: `-Dbanco.ip=...`, ou o `-Djgroups.bind_addr` (se for IP), ou o 1º IPv4 da rede
    local. (As réplicas pegam o IP pelo JGroups; o Gateway não está em canal nenhum.)
  - Cada `requisitaX` faz `lookup("Controle")` (guarda a conexão) e chama o coordenador do Controle.
  - **Tolerância a falhas:** se o Controle não responder, esquece o endereço, espera 2 s, faz `lookup` de novo e
    **reenvia o mesmo pedido** (até 8 tentativas, ~16 s: tempo para o novo coordenador fazer o rebind).
  - A transferência ganha o **número do pedido** antes da 1ª tentativa (se o Cliente não mandou): o reenvio vai com o
    mesmo número e não transfere duas vezes (seção 17).
  - Prazo das chamadas: 15 s; transferência 120 s (pode esperar travas).
- **Teste (06/dez):** NameServer + Dados + 2 Controles (demora 6 s) + Gateway + cliente de teste pelo `lookup("Banco")`.
  Abrir conta, conta repetida recusada, login, busca: OK. Transferência repassada à cópia 2 e **o coordenador do
  Controle derrubado no meio**: a cópia 2 virou coordenadora e fez rebind; o Gateway reenviou (tentativa 3) com o
  mesmo número; resposta "Pedido repetido" (a 1ª execução tinha terminado), saldo $700 (saiu uma vez), a sessão da
  Ana continuou valendo no novo coordenador, extrato com 2 linhas, montante $2000 OK.

---

## 19. Cliente (CLI) (06/dez)
- **CLI, não GUI:** o enunciado aceita os dois ("tão simples quanto possível"); com o prazo, CLI é o seguro.
  GUI só se sobrar tempo no fim.
- **ClienteCLI.java:** `lookup("Banco")` no NameServer e chamadas gRPC ao Gateway. Não cria servidores: cada
  programa (NameServer, Dados, Controle, Gateway, Cliente) é aberto à parte (o "abrir tudo num PC" fica para o banco.sh).
  - Menu inicial: entrar (nome ou UID + senha), abrir conta, fechar.
  - Menu da conta: topo com nome e saldo; saldo, extrato, transferir, buscar pessoa pelo nome, sair da conta.
  - **Rodapé em toda tela:** `[auditoria] Montante do banco: $X (esperado $Y, N contas) OK` (exigido no barema).
  - **Transferir:** destino pelo **nome** (a "chave PIX" do enunciado) → UID pela busca; valor `150` ou `150,50`;
    **aviso** se for igual à última transferência há menos de 5 min (erro humano: pedido duplo);
    **confirmação (s/n)**; **número do pedido** (UUID) gerado aqui; se ficar sem resposta, oferece reenviar o
    **mesmo** pedido (erro técnico: não transfere duas vezes, seção 17).
  - **Extrato:** data `dd/MM HH:mm`, movimento com o **nome** da outra conta, valor com `+`/`-` e o **saldo depois de
    cada linha** (calculado a partir da abertura).
  - Se a sessão não vale mais, volta ao menu inicial.
- **Dados:** a linha do extrato ganhou `outra_conta_nome` (proto + DadosServiceImpl), para o extrato mostrar nomes.
- **Teste (06/dez):** roteiro digitado (NameServer + Dados + Controle + Gateway + Cliente): contas criadas, nome
  repetido recusado, senha errada recusada, login, transferência de $150,50, aviso de transferência igual,
  transferência para si recusada, sem saldo recusada, nome inexistente, cancelamento no "n", extrato com saldo por
  linha, busca, logout; montante $2000 OK em todas as telas.

---

## 20. Preparação do passo 7 + correção no `replicar()` (06/dez)

- **Desenho do passo 7** combinado em `docs/passo7-disco-quorum.md`, para o grupo seguir. Tem duas partes:
  - parte 1, obrigatória: disco + quórum ao religar;
  - parte 2, a tentar: atualização incremental usando a ordem total do SEQUENCER.
- **Correção no `ServidorDados.replicar()`:** a escrita vai para todas as réplicas, e antes valia a **primeira** resposta
  da lista (`getFirst`), supondo que todas respondem igual. Uma réplica que acabou de entrar e ainda não recebeu o
  estado responderia "não fiz", e a lista não tem ordem garantida. Agora vale a resposta da **própria réplica que
  atende o pedido** (o coordenador): `respostas.getValue(canal.getAddress())`. No passo 7 isso fica ainda mais
  importante, porque haverá réplicas esperando quórum ou se atualizando.
- **Teste (06/dez):** 2 réplicas do Dados. Criar Ana e Bia, nome repetido recusado, transferir $300, sem saldo
  recusado. A réplica 2 ficou com os mesmos saldos e montante $2000 OK, versão 3 nas duas.
- **Para quem não usa IntelliJ:** `README.md` (o que ler) e `docs/O_QUE_FALTA.md`. A VM option
  `--sun-misc-unsafe-memory-access=allow` tira os avisos `WARNING: sun.misc.Unsafe` do protobuf. Vai no `banco.sh`.

---

## 21. banco.sh, LEIAME e XMLs TCP da Hemilly (09–10/dez)
- **Branch `hemilly/leiame`** (09/dez), revisada e juntada na main em 10/dez. Trouxe:
  - `banco.sh` (`nameserver | dados | controle | gateway | cliente | tudo`; usa o JRE de `jre-linux/` ou
    `jre-windows/` se existir, senão o Java do sistema; já passa as VM options; o que vier depois do comando vai para a JVM);
  - `docs/LEIAME.txt` (como compilar e rodar pelo terminal);
  - XMLs de reserva **TCP + TCPPING** (`jgroups-banco-tcp.xml`, `jgroups-controle-tcp.xml`) para quando o multicast
    UDP estiver bloqueado; escolhidos com `-Dbanco.xml.dados=...` / `-Dbanco.xml.controle=...`.
- **Correções na revisão (10/dez):**
  - `num_initial_members` não existe mais no `TCPPING` do JGroups 5.3.24: o servidor nem ligava. Tirado; testado com
    2 cópias por TCP (Dados e Controle): se acharam.
  - `banco.sh tudo` só conhecia terminais de Linux. Agora usa o **mintty** (a janela do Git Bash) no Windows e também o
    `xfce4-terminal` (terminal do ambiente gráfico Xfce, comum em laboratórios Linux).
  - LEIAME ajustado ao que o script faz de verdade (não compila sozinho; sem tela gráfica, rodar um por um).
- **`./banco.sh parar`** (10/dez): encerra de uma vez os Java que rodam o `banco.jar` e as janelas do `tudo`
  (Windows: pelo PowerShell; Linux: `pkill -f banco.jar`). IntelliJ e outros Java não são tocados.
- **`.gitattributes`**: `*.sh` sempre com fim de linha do Linux (LF). Com o do Windows (CRLF), o bash do Linux
  dá erro `/bin/bash^M: bad interpreter`.
- **Entrega adiada para segunda (14/dez).**

---

## 22. Passo 7: disco + quórum ao religar (10/dez)
- **O que o enunciado pede:** guardar o estado em disco (Dados **e** Controle); ao religar tudo, esperar um mínimo
  de servidores, comparar quem tem o estado mais atual e só então permitir o login.
- **Disco (`comum/Disco.java`):** cada réplica grava `estado/dados-N.bin` ou `estado/controle-N.bin`
  (`-Dbanco.replica=N`, padrão 1; duas cópias no mesmo PC precisam de números diferentes).
  - Grava **depois de cada escrita** (criar conta, transferência, login, logout), o estado inteiro: o **mesmo**
    que vai no `getState` (um método só, `escreverEstado`, usado nos dois lugares).
  - Grava num `.tmp` e depois **renomeia**: se o PC desligar no meio, o arquivo antigo continua inteiro.
  - O Dados grava contas, `pedidosFeitos` e `versao`. O Controle grava as sessões e uma `versao` nova (conta logins/logouts).
- **Quórum (`comum/Quorum.java`, o mesmo código no Dados e no Controle):**
  - A réplica liga **não pronta**: lê o disco, entra no canal, abre a porta gRPC mas **recusa** os pedidos
    (`Banco iniciando: aguardando réplicas`) e **não se registra** no NameServer. Pelo teclado, também não escreve.
  - A cada 1 s pergunta a todos do canal (`callRemoteMethods`, método `minhaVersao`): "qual a sua versão e você já está pronta?"
  - Se **alguém já está pronto**, o banco estava funcionando: copia dele (`getState(fonte)`), como antes.
  - Se **ninguém está pronto** (religar geral): espera ter `-Dbanco.quorum` réplicas (padrão **2**, a maioria de 3),
    escolhe a de **maior versão** (empate: a primeira da view) e todas copiam dela. Só então ficam prontas,
    gravam no disco e o coordenador se registra no NameServer.
  - O quórum só vale **para liberar no início**. Depois, se réplicas caírem, as que sobram continuam atendendo.
- **`sincronizaEstadoDaReplica()` é invocado dentro do `viewAccepted()`**, como o enunciado pede (numa thread à parte,
  porque ela espera respostas do próprio canal), e também ao ligar. Se já há um laço tentando, não abre outro.
- **Por que tentar a cada 1 s** (e não só quando a view muda): se uma resposta se perder, a réplica não fica parada
  esperando a próxima mudança de view.
- **Uma réplica que ainda não está pronta não grava no disco:** ela poderia gravar uma mistura (estado velho +
  escritas novas) com cara de versão nova.
- **`banco.sh tudo`** agora abre **2 Dados e 2 Controles** (réplicas 1 e 2), para atingir o quórum padrão.
- **Gateway:** quando desiste, a mensagem diz que o banco pode estar iniciando (aguardando réplicas).
- **Testes (10/dez, por mim, com 3 réplicas do Dados e 2 do Controle, quórum 2):**
  - réplica sozinha: `Aguardando quórum: 1 de 2` e escrita recusada; com a 2ª, as duas ficam prontas;
  - **exemplo do enunciado:** a réplica 3 caiu na versão 3; as outras foram até a versão 5; tudo desligado; religada
    **só a 3** → esperou e recusou escrita; religada a 1 → a 3 copiou a **versão 5** (conta nova e saldos novos), montante OK;
  - os dois Controles derrubados e religados: o Cliente continuou logado e transferiu (sessão veio do disco);
  - todos os Dados desligados e religados: versão 6, saldos iguais aos de antes;
  - `-Dbanco.quorum=1`: uma réplica sozinha fica pronta.
- **Parte 2 (incremental):** opcional, não feita. Quem volta recebe o estado inteiro (cumpre o enunciado).

## 23. "Clonar e funcionar" no Linux (10/dez)

- **Pedido:** no laboratório não dá para levar pendrive; tem que clonar o projeto e rodar.
- **O que mudou no `banco.sh`:** antes de rodar, ele confere o que falta e resolve sozinho, sempre **dentro da pasta
  do projeto** (não instala nada no sistema):
  - Linux sem Java 25 → baixa o JDK 25 (Eclipse Temurin, site adoptium.net) para `jre-linux/`;
  - sem `mvn` → baixa o Maven 3.9.9 para `ferramentas/`;
  - sem `target/banco.jar` → compila (`mvn clean package`).
  - novo comando `./banco.sh compilar` para compilar de novo (ex.: depois de um `git pull`).
- `ferramentas/` e os `.tar.gz` baixados entraram no `.gitignore`.
- **Teste (10/dez, por mim):** num Ubuntu limpo (WSL), sem Java e sem Maven: `git clone` → `./banco.sh compilar` baixou
  o JDK e o Maven e compilou em ~23 s. Depois subiram NameServer, 2 Dados, 2 Controles e Gateway: atingiram o quórum,
  registraram no NameServer e gravaram `estado/*.bin`.
- **Por que não Docker/máquina virtual:** o laboratório dificilmente tem Docker, e na apresentação o professor quer ver
  as janelas de cada componente. Só é preciso internet (a mesma que o `git clone` usa).
- **`COMO_RODAR.md`** (na raiz, com link no README): guia curto de como baixar, rodar (tudo / separado / vários PCs),
  parar, começar do zero e o que fazer em cada erro comum.

## 24. Testes no laboratório e escrita só com a maioria (11–12/dez)

- **Lab (11/dez), vários PCs Linux:** a trava funcionou entre PCs (transferências para a mesma conta e cruzadas, com
  `-Dbanco.demora=10`), a réplica que cai e volta se atualizou, a troca de coordenador fez o rebind, e as sessões
  sobreviveram à queda de todos os Controles. Anotações e explicações: `docs/duvidas-do-lab.md`.
- **Problema encontrado (item 20):** com 3 Dados, as escritas foram feitas com **uma** cópia viva. Ao religar, as duas
  desatualizadas abriram primeiro, fecharam o quórum (2) entre elas e ficaram prontas com o estado velho. A atualizada,
  aberta por último, copiou o estado velho de quem já estava pronto. **As alterações se perderam.**
- **Raiz:** o banco aceitava escrita com qualquer número de cópias vivas. Então existia escrita que só uma cópia
  conhecia, e o quórum de religar podia não incluir essa cópia.
- **Correção (12/dez): escrita só com a maioria.** É a ideia W + R > N dos slides (e a da partição primária):
  - cada cópia do Dados lembra, no disco, o **maior número de cópias que já esteve junto** no grupo. Foi decidido
    assim, e não com um `-Dbanco.total` fixo, porque não dá para saber antes quantas cópias o professor vai abrir;
  - para **escrever**, o Dados pergunta ao grupo quantas cópias estão **prontas** (`Quorum.prontasNoGrupo`) e exige a
    maioria desse número. Com menos, responde "Banco em modo leitura" (leituras continuam);
  - para **religar**, o quórum é a mesma maioria (antes era 2 fixo; `-Dbanco.quorum` ainda força um valor, só para
    testes). Banco novo: uma cópia basta;
  - duas maiorias sempre têm alguém em comum, então a escrita mais nova sempre está no grupo que religa;
  - **partição:** o número lembrado é o de antes da divisão, então só um lado pode ter a maioria e escrever.
    Falta (opcional): ao juntar de novo, o lado menor copiar do maior;
  - **preço (CAP):** com poucas cópias vivas o banco para de transferir. Para um banco, consistência vale mais que
    disponibilidade. Com 2 cópias, uma caída já para as escritas: na apresentação, abrir 3 Dados;
  - **só no Dados:** o Controle guarda só sessões; perder uma sessão obriga a logar de novo, sem perder dinheiro.
- **Arquivos:** `comum/Quorum.java`, `dados/ServidorDados.java` (`copiasConhecidas` no estado e no disco, lido também
  de arquivos antigos), `dados/DadosServiceImpl.java`. Docs: `como_testar.md` 4g, LEIAME (tirado o
  `-Dbanco.quorum=2` dos comandos do Dados, que desligaria a regra), `COMO_RODAR.md`, `RODAR_NO_LAB.md`.
- **Teste (12/dez, por mim, 3 cópias no mesmo PC):** 3 juntas → "para escrever: 2"; com 2 de 3 transferiu; com 1 de 3
  recusou (transferir e criar); tudo desligado, a mais velha (versão 2) religou sozinha e esperou "1 de 2 (maioria de
  3)"; com a segunda (versão 3), copiou a versão 3. Nada se perdeu.

## 25. Cliente: a busca leva à transferência, e "Para quem?" aceita nome ou UID (12/dez)

- **Por quê (itens 13 e 14 de `docs/duvidas-do-lab.md`):** no lab, a opção "Buscar pessoa" parecia inútil: mostrava um
  UID que não servia para nada, porque a transferência só aceitava nome.
- **Busca → transferência:** depois de achar (`Bia -> UID ...`), o Cliente pergunta `Transferir para Bia? (s/n)`. Com
  **s**, segue a transferência normal. A busca continua sendo a operação do barema ("pesquisa pelo nome para obter
  o ID da conta"), agora com uso para quem está na tela.
- **"Para quem? (nome ou UID)":** procura primeiro como nome; se não achar e o texto tiver o formato de UID, usa como
  UID. Se o UID não existir, o Controle recusa ("Conta não encontrada."), como já fazia.
- **Como ficou o código:** a transferência foi dividida em `transferir` (pergunta o destino) e `transferirPara`
  (valor, aviso de repetida, confirmação, número do pedido, envio). A busca chama a mesma `transferirPara`.
  Só o `ClienteCLI.java` mudou: nada no `banco.proto` nem nos servidores.
- **Teste (12/dez, por mim, banco inteiro no mesmo PC):** busca → s → transferiu $100 para Bia; UID da Bia em "Para
  quem?" → transferiu $50; UID inexistente → "Conta não encontrada."; texto qualquer → "Ninguém com esse nome (e não é
  um UID)."; buscar a própria conta → "(é a sua conta)"; busca → n → não transferiu. Saldo final da Ana: $850.

## 26. Login só com "Nome:" e o Controle mostra o resultado da transferência (12/dez)

- **Login (item 15 de `docs/duvidas-do-lab.md`):** o Cliente pergunta só `Nome:`. Ninguém decora o UID. O Controle
  continua aceitando o UID no mesmo campo, sem avisar: o nome é trocado pelo UID lá dentro, e é o UID que a sessão
  usa. Assim o "identificador e senha" do enunciado continua valendo ao pé da letra.
- **Resultado no Controle (item 9):** antes, só o Cliente sabia se a transferência tinha dado certo. Agora a cópia do
  Controle que executou escreve, logo depois do `destravei`: `[transferência] Ana -> Bia ($100,00): FEITA`,
  `RECUSADA (Saldo insuficiente.)` ou `já tinha sido feita (pedido repetido...)`. A função `executarTransferencia`
  confere as contas e chama `transferirComTravas` (a parte que trava); a função `mostrar` escreve o resultado.
- **Teste (12/dez, por mim, banco inteiro):** login com `Nome:` e também com o UID digitado; $100 → `FEITA` numa
  cópia do Controle; $5000 → `RECUSADA (Saldo insuficiente.)` na outra (o rodízio mandou cada uma para uma cópia).

## 27. Partição: juntar os lados de novo (consolidar os estados) e o comando `isolar` (12/dez)

- **O problema:** com a regra da maioria (seção 24), durante uma partição só o lado maior escreve; o lado menor fica
  em modo leitura, parado numa versão **menor**. Quando a rede volta, o MERGE3 junta os grupos, mas o lado menor
  continuava com os saldos velhos, e a próxima transferência seria aplicada em cima deles (réplicas diferentes).
- **A correção (CURIOSIDADES, pág. 7: "consolidar os estados" depois da partição):** quando chega uma visão de merge
  (`MergeView`, no `viewAccepted` do `ServidorDados`), cada réplica pergunta a versão de todas (`minhaVersao`). Quem
  tem versão **menor** deixa de estar pronta (recusa pedidos, não grava no disco), copia o estado inteiro da mais atual
  (`canal.getState`) e volta a ficar pronta. Quem já tem a maior escreve `Merge: minha versão (N) já é a mais atual`.
  Código: `Quorum.consolidarDepoisDoMerge()`. Funciona porque só um lado pôde escrever: o de versão maior tem tudo.
- **Simular a partição:** comandos `isolar` e `reconectar` no teclado do Dados. `isolar` põe o protocolo **DISCARD**
  logo acima do UDP, descartando tudo o que entra e sai (como tirar o cabo). Em ~40 s (tempo do FD_ALL3; ~12 s depois da seção 28) cada lado
  forma o seu grupo. Enquanto isolada, a réplica não se registra no NameServer (um PC sem cabo também não alcançaria).
  `reconectar` tira o DISCARD; o MERGE3 junta os grupos. No teste levou de ~30 s a ~3 min (~20 s depois da seção 28) (o MERGE3 confere de
  tempos em tempos; dá para encurtar na revisão do XML).
- **Limite conhecido:** depois do `reconectar` e antes do merge, o lado menor pode se registrar no NameServer e
  responder saldos antigos por alguns instantes. Escrever ele não escreve (modo leitura), então o dinheiro não erra.
- **Teste (12/dez, por mim, 3 Dados):** `isolar` no Dados 3 → Dados 1 e 2 formam `[1, 2]`; transferência feita no
  Dados 1 (versão 3); no Dados 3, `transferir` → modo leitura (versão 2). `reconectar` → no Dados 3:
  `Merge: eu estava no lado menor da partição (versão 2; a mais atual é 3). Copiando...` e `Pronta: versão 3`;
  nos outros: `já é a mais atual`. Depois, transferência pelo Dados 3 → as 3 na versão 4, saldos iguais, montante OK.
  Repetido com o Dados 3 reiniciado: não se registrou enquanto isolado; merge copiou a versão 5.

## 28. Revisão da pilha de protocolos (XML) (12/dez)

- **Comparação com o padrão:** o `udp.xml` que vem dentro do jar do JGroups 5.3.24 é exatamente a pilha de onde
  partimos. A nossa era igual a ele + `SEQUENCER` (+ `bind_addr` e endereço de multicast). Nenhum valor tinha sido mudado.
- **Tirado: `RED`** (*Random Early Drop*). Descarta mensagens de propósito quando a fila de envio está quase cheia,
  para aliviar redes congestionadas. O banco manda poucas mensagens pequenas, a fila nunca enche: não ajudaria, e cada
  descarte seria um reenvio (NAKACK2). Os XMLs TCP nunca tiveram RED.
- **Encurtados (rede pequena do lab, para queda e volta aparecerem rápido na apresentação):**
  - `FD_ALL3` timeout 40 s → 12 s, interval 8 s → 3 s: um PC travado / sem cabo sai do grupo em ~12 s.
    (Processo fechado continua saindo na hora, pelo `FD_SOCK2`.) Não pus menos que isso para um PC lento do lab
    (ex.: compilando) não ser expulso à toa.
  - `MERGE3` 10 s..30 s → 2 s..8 s: depois de uma partição, os lados se juntam em ~20 s (antes: de 30 s a 3 min).
- **Mantidos, com o motivo** (está num comentário em cima de cada protocolo, no `jgroups-banco.xml`):
  UDP, PING, MERGE3 (partição), FD_SOCK2 + FD_ALL3 (um vê processo morto, o outro PC travado/cabo), VERIFY_SUSPECT2,
  BARRIER (o STATE_TRANSFER precisa), NAKACK2 + UNICAST3 (entrega confiável), STABLE (limpa memória), GMS (view e
  coordenador), MFC + UFC (controle de fluxo: CURIOSIDADES), SEQUENCER (ordem total), FRAG2 (o estado pode passar de
  64 KB: CURIOSIDADES), STATE_TRANSFER (getState/setState); CENTRAL_LOCK2 só no Controle.
- **Mesmos tempos** nos XMLs TCP (`*-tcp.xml`), que remetem ao `jgroups-banco.xml` para as explicações.
- **Teste (12/dez, por mim):** 3 Dados + 2 Controles com as pilhas novas. Transferência pelo Controle com trava OK.
  `isolar` no Dados 3: partição percebida em 13–16 s; `reconectar`: merge em 23 s, Dados 3 copiou a versão nova,
  montante OK nos 3. Dados e Controle sobem também com os XMLs TCP.

## 29. Relatório (12/dez)

- `docs/Relatorio_BancoVirtual.docx` e `.pdf` (6 páginas), com as partes que o enunciado pede (pág. 1, item 5):
  arquitetura (figura do mapa + tabela dos componentes), decisões de projeto (gRPC/NameServer, ordem total com
  SEQUENCER e por que não Lamport, UID, lock, balanceamento, idempotência, disco/quórum/maioria, partição),
  pilha de protocolos com os parâmetros e o porquê de cada um (e o RED tirado), pontos fortes e fracos, como rodar.
- Faltam os nomes do trio na capa (`[NOME 1]`...).

