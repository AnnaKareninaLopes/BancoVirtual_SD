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
| VM options | `-Djava.net.preferIPv4Stack=true` |
| Allow multiple instances | ☑ marcado |

- **VM options** não aparece? Clicar em **Modify options** → **Add VM options**.
- **Allow multiple instances** não aparece? **Modify options** → **Allow multiple instances**.
  Sem ele, o IntelliJ fecha a cópia 1 quando você abre a cópia 2.

5. Criar do mesmo jeito (botão **+** → **Application**) a configuração do **NameServer**:

| Campo | Valor |
|---|---|
| Name | `NameServer` |
| Main class | `org.example.nameserver.NameServer` |
| VM options | `-Djava.net.preferIPv4Stack=true` |
| Allow multiple instances | ☐ desmarcado (só existe **um** NameServer) |

6. **OK**.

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

## 5. Pelo terminal, sem IntelliJ (Windows ou Linux)

Útil para quem não usa IntelliJ, e é o jeito que vai ser usado no laboratório.

1. Gerar o `banco.jar` (sempre que o código mudar):
   - IntelliJ: painel **Maven** → **Lifecycle** → dois cliques em **package**; ou
   - terminal (precisa do Maven instalado): `mvn package`
2. Em cada terminal (um por cópia), na pasta do projeto:
   ```
   java -Djava.net.preferIPv4Stack=true -cp target/banco.jar org.example.nameserver.NameServer
   java -Djava.net.preferIPv4Stack=true -cp target/banco.jar org.example.dados.ServidorDados
   ```
   Em **outro computador**, dizer onde está o NameServer (IP do PC onde ele roda):
   ```
   java -Djava.net.preferIPv4Stack=true -Dnameserver=192.168.0.10:50050 -cp target/banco.jar org.example.dados.ServidorDados
   ```
3. Os comandos e o roteiro são os mesmos das seções 3 e 4.

---

## 6. Problemas comuns

| Sintoma | Causa | O que fazer |
|---|---|---|
| Maven: `could not be resolved` / `PKIX path building failed` | Antivírus (ex.: Avast) com varredura HTTPS | Desligar a varredura HTTPS do antivírus, apagar a pasta da biblioteca que falhou em `~/.m2/repository` (ela guarda a falha num `.lastUpdated`), recarregar o Maven. Detalhes: `historico-do-projeto.md`, seção 11 |
| `pom.xml` com `Cannot resolve symbol 'os.detected.classifier'` em vermelho | Só o editor do IntelliJ não conhece esse nome | Ignorar. O build funciona |
| Cópia 2 abre mas a cópia 1 fecha | Falta **Allow multiple instances** | Seção 1 |
| As cópias não se veem (`Membros` sempre com 1 nome) | Rede/IPv6/firewall | Conferir a VM option de IPv4; liberar o Java no firewall do Windows; testar com `-Djgroups.bind_addr=127.0.0.1` (só no mesmo PC) |
| Build: `protoc-gen-grpc-java ... basic_string::_M_construct null` | Gerador do gRPC 1.86.0 trava no Windows | O `pom.xml` já usa o 1.85.0 (`grpc.gerador.version`); não trocar |
| `NameServer não respondeu` | NameServer fechado ou em outro PC | Abrir o NameServer; em outro PC usar `-Dnameserver=IP:50050` |
| Erro dizendo que não acha `jgroups-banco.xml` | IntelliJ não reconheceu a pasta `src/main/resources` | Recarregar o Maven (seção 1, passo 2) |
| `Estado recebido` não aparece na cópia 2 | Normal se a cópia 2 for a **primeira** a abrir | A cópia que já tem as contas tem que estar aberta antes |
