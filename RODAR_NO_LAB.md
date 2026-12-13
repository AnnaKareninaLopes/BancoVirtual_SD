# Rodar o Banco Virtual no laboratório (vários PCs)

Passo a passo para usar o banco em mais de um computador. Para rodar em um PC só, veja o [`COMO_RODAR.md`](COMO_RODAR.md).

---

## 1. A ideia

- Um PC, o **PC 1**, roda o banco inteiro: `./banco.sh tudo`.
- Os outros PCs abrem **clientes** ou **cópias** do Dados e do Controle.
- Os outros PCs só precisam saber o **IP do PC 1**, onde está o NameServer. Com ele, acham o resto sozinhos.

---

## 2. No PC 1: subir o banco

Abra o terminal (no Windows, o **Git Bash**) na pasta do projeto e rode:

```bash
./banco.sh tudo
```

Espere aparecer `Pronta` nas janelas de Dados e Controle. Deixe tudo aberto.

Descubra o IP do PC 1, em outro terminal:

- Linux: `hostname -I`
- Windows: `ipconfig` (linha "Endereço IPv4")

Neste guia, o IP do PC 1 é `192.168.0.10`. **Troque pelo IP real em todos os comandos.**

---

## 3. Levar o projeto para os outros PCs

Cada PC precisa ter a pasta do projeto. Escolha **um** dos jeitos abaixo.

**Antes, confira:** se a pasta do projeto já aparece no outro PC (alguns laboratórios compartilham os arquivos do
usuário entre os PCs), não precisa copiar nada.

### Jeito A: copiar do PC 1 pela rede (sem internet)

**No PC 1** (Linux), em um terminal novo, na pasta do projeto:

```bash
mkdir -p /tmp/banco
tar czf /tmp/banco/banco.tar.gz --exclude=estado --exclude=.git .
cd /tmp/banco
python3 -m http.server 8000
```

Isso compacta o projeto e o deixa disponível na rede. Deixe esse terminal aberto até todos copiarem.
Depois, feche com `Ctrl+C`.

**Em cada um dos outros PCs** (Linux):

```bash
mkdir banco
cd banco
wget http://192.168.0.10:8000/banco.tar.gz
tar xzf banco.tar.gz
```

Se o PC 1 for Linux, o Java 25 e o programa compilado vão junto: o outro PC não baixa nem compila nada.

### Jeito B: baixar pelo git (precisa de internet)

```bash
git clone https://github.com/AnnaKareninaLopes/BancoVirtual_SD.git
cd BancoVirtual_SD
```

Na primeira vez, o `banco.sh` baixa o Java 25 e o Maven e compila. Isso leva alguns minutos.

### Jeito C: pendrive

Copie o `banco.tar.gz` do jeito A para um pendrive e, no outro PC, rode só o `tar xzf banco.tar.gz`.

---

## 4. Nos outros PCs: abrir o cliente

Na pasta do projeto:

```bash
bash banco.sh cliente -Dnameserver=192.168.0.10:50050
```

**Não rode `tudo` nesses PCs.** Isso abriria outro NameServer e outro Gateway.

---

## 5. Cópias do banco em outro PC (para testar quedas)

No outro PC, abra **dois terminais** na pasta do projeto, um para cada linha:

```bash
bash banco.sh dados -Dnameserver=192.168.0.10:50050
bash banco.sh controle -Dnameserver=192.168.0.10:50050
```

Agora dá para fechar uma janela de Dados ou Controle em qualquer PC: o banco continua funcionando com as outras cópias.

---

## 6. Se der problema

| Sintoma | O que fazer |
|---|---|
| `wget` não conecta | A rede bloqueia a porta 8000. Use o pendrive (jeito C) ou o git (jeito B) |
| Cliente diz "O banco não está respondendo" | Confira o IP no `-Dnameserver=` e se as janelas do PC 1 estão `Pronta` |
| O NameServer mostra um IP estranho (ex.: `172.17...`) | O PC 1 tem mais de uma placa de rede. Feche o Gateway e abra de novo com `bash banco.sh gateway -Dbanco.ip=192.168.0.10` |
| Cliente não conecta mesmo com o IP certo | O firewall do PC 1 está bloqueando. Ele precisa aceitar conexões na porta 50050 e na porta do Gateway |
| As cópias do outro PC não se juntam às do PC 1 | A rede bloqueia multicast. Veja a versão TCP na seção 5 do [`COMO_RODAR.md`](COMO_RODAR.md) |
| `Permission denied` | Use `bash banco.sh ...` em vez de `./banco.sh ...` |

---

## 7. Em casa: 2 PCs Windows na mesma internet

Dois PCs ligados no **mesmo roteador** (Wi-Fi ou cabo) já estão na mesma rede. Não precisa configurar rede.

- Use o **Git Bash**, não o WSL. O WSL fica numa rede virtual separada dentro do Windows, e as cópias não se acham
  direito.
- Cada PC precisa do **JDK 25** instalado e do projeto (`git clone`).
- **Descubra o IP de cada PC:** `ipconfig`, linha "Endereço IPv4" da placa **Wi-Fi** ou **Ethernet** (ex.:
  `192.168.1.5`). Ignore os adaptadores "vEthernet (WSL)", "VirtualBox" e parecidos.
- **Sempre passe o IP do próprio PC** com `-Djgroups.bind_addr=MEU_IP`. Com o WSL instalado, o Windows tem uma placa
  de rede virtual a mais, e o programa pode escolher a errada.
- **Firewall:** na primeira vez que o Java abrir, o Windows pergunta se deve permitir o acesso. Marque **Redes
  privadas** e permita. A rede de casa precisa estar como **Privada** (Configurações → Rede e Internet → a sua rede).

**PC 1** (IP `192.168.1.5`, por exemplo):

```bash
./banco.sh tudo -Djgroups.bind_addr=192.168.1.5
```

**PC 2** (IP `192.168.1.6`, por exemplo), um terminal para cada linha:

```bash
./banco.sh dados    -Dnameserver=192.168.1.5:50050 -Djgroups.bind_addr=192.168.1.6
./banco.sh controle -Dnameserver=192.168.1.5:50050 -Djgroups.bind_addr=192.168.1.6
./banco.sh cliente  -Dnameserver=192.168.1.5:50050
```

**Se as cópias dos dois PCs não se juntarem** (cada uma mostra só ela em `Membros agora`), o roteador está
bloqueando multicast, o que é comum em Wi-Fi. Use a versão TCP (seção 5 do [`COMO_RODAR.md`](COMO_RODAR.md)),
listando os IPs dos dois PCs em `-Djgroups.initial_hosts`.

**Para ver as travas num PC só**, não precisa de dois PCs:

```bash
./banco.sh tudo -Dbanco.demora=10
./banco.sh cliente                   # num terminal novo: um 2º Cliente
```

Entre como Ana num Cliente e como Bia no outro, e transfira de um para o outro ao mesmo tempo. As linhas `[lock]`
aparecem nas janelas Controle 1 e Controle 2.

---

## 8. Folha de comandos (para copiar no papel)

`IP` = IP do PC 1 (o do NameServer). Cada linha de "abrir" vai num **terminal próprio**, que fica aberto.

**O mínimo para o banco funcionar:** 1 NameServer, 1 Gateway, **2 Dados** e **2 Controles**, em qualquer PC.
Com menos de 2 cópias, elas ficam em `Aguardando quórum` (ou use `-Dbanco.quorum=1` em todas).
**Dados (desde 12/dez):** só aceita transferir com a **maioria** das cópias que já estiveram juntas (3 juntas → 2 vivas).
Com menos, "modo leitura". Abra **3 Dados** para poder derrubar um e continuar transferindo.

### PC 1

```bash
cd ~/BancoVirtual_SD                 # a pasta do projeto (onde fez o git clone)
hostname -I                          # descobrir o IP
./banco.sh tudo                      # abre tudo (2 Dados, 2 Controles, NameServer, Gateway, Cliente)
```

Ou, separado (um terminal para cada linha):

```bash
./banco.sh nameserver
./banco.sh dados -Dbanco.replica=1
./banco.sh dados -Dbanco.replica=2
./banco.sh controle -Dbanco.replica=1
./banco.sh controle -Dbanco.replica=2
./banco.sh gateway
./banco.sh cliente
```

### Mandar o projeto pela rede (no PC 1, num terminal novo, dentro da pasta do projeto)

```bash
mkdir -p /tmp/banco
tar czf /tmp/banco/banco.tar.gz --exclude=estado --exclude=.git .
cd /tmp/banco
python3 -m http.server 8000          # deixar aberto; Ctrl+C quando todos tiverem copiado
```

### Outros PCs: receber o projeto (uma vez só)

```bash
mkdir ~/banco
cd ~/banco
wget http://IP:8000/banco.tar.gz
tar xzf banco.tar.gz
```

### Outros PCs: abrir (sempre dentro de `~/banco`)

```bash
bash banco.sh cliente  -Dnameserver=IP:50050
bash banco.sh dados    -Dnameserver=IP:50050
bash banco.sh controle -Dnameserver=IP:50050
```

Acrescentar no fim, quando precisar:

- `-Dbanco.replica=2`: 2ª cópia do mesmo tipo **no mesmo PC** (cada uma com número diferente);
- `-Dbanco.demora=10`: câmera lenta da trava (em **todos** os Controles);
- `-Dbanco.quorum=1`: funcionar com uma cópia só.

### Derrubar

```bash
Ctrl+C  (ou digitar sair)            # fecha aquela janela
pkill -9 -f ServidorDados            # queda "de verdade" do Dados (ou ServidorControle)
./banco.sh parar                     # fecha tudo do banco NESTE PC
```

**Religar:** o **mesmo comando** que abriu, com o mesmo `-Dbanco.replica` (o `tudo` abre as cópias 1 e 2).
É assim que a cópia acha o próprio arquivo (`estado/dados-N.bin`) e volta com a versão que tinha.
Com outro número, ela começa como se fosse nova. **Sem** o `-Dbanco.replica`, o número é 1: religar a cópia 2
sem ele faz ela abrir o arquivo da cópia 1 (e, se a 1 estiver aberta, as duas gravam no mesmo arquivo).

### Conferir (digitar na janela)

| Janela | Comando | Mostra |
|---|---|---|
| Dados | `listar` | contas, saldos e versão desta cópia |
| Dados | `montante` | total do banco e se está OK |
| Dados | `extrato Ana` | movimentações da Ana |
| Controle | `travar Ana 20` | segura a trava da Ana por 20 s |

### Começar do zero (apaga contas e sessões deste PC)

```bash
./banco.sh parar
rm -rf estado
```
