# Como abrir, instalar e rodar o Banco Virtual

Este é o guia curto. Os detalhes de cada opção estão em [`docs/LEIAME.txt`](docs/LEIAME.txt), e os testes do enunciado
em [`docs/como_testar.md`](docs/como_testar.md).

---

## 1. Do que o PC precisa

| Sistema | Precisa ter | O resto |
|---|---|---|
| **Linux** | `git`, `bash`, internet e um terminal com janelas (gnome-terminal, konsole, xfce4-terminal ou xterm) | O `banco.sh` baixa o Java 25 e o Maven sozinho, **dentro da pasta do projeto**. Nada é instalado no sistema. |
| **Windows** | **Git Bash** (vem com o Git) e o **JDK 25** instalado | Para compilar sem Maven, use o IntelliJ: Maven → Lifecycle → **package**. |

---

## 2. Baixar o projeto (só na primeira vez)

```bash
git clone https://github.com/AnnaKareninaLopes/BancoVirtual_SD.git
cd BancoVirtual_SD
```

Se o projeto já estiver no PC, só atualize e compile de novo:

```bash
git pull
./banco.sh compilar
```

---

## 3. Rodar tudo de uma vez (1 PC)

```bash
./banco.sh tudo
```

- Na **primeira vez** demora alguns minutos. O script baixa o Java 25 para `jre-linux/` e o Maven para `ferramentas/`,
  depois compila e gera `target/banco.jar`. Nas outras vezes abre direto.
- Abrem **7 janelas**, nesta ordem: NameServer, Dados 1, Dados 2, Controle 1, Controle 2, Gateway e ClienteCLI.
- São 2 réplicas de cada servidor porque o **quórum** do Controle é 2 (um sozinho fica em "Aguardando quórum").
  O Dados só aceita escrita com a **maioria** das cópias que já estiveram juntas: com 2, as duas; com 3, duas.
  **Na apresentação, abra 3 Dados** (`./banco.sh dados -Dbanco.replica=3`): aí uma pode cair e o banco continua transferindo.
- Espere aparecer `Pronta` nas janelas dos servidores. Depois use a janela do **ClienteCLI**.

**Para fechar tudo:**

```bash
./banco.sh parar
```

---

## 4. Rodar separado (1 terminal para cada um)

Use este jeito quando quiser derrubar e religar um componente específico. Abra um terminal na pasta do projeto para
cada linha e **siga a ordem**:

```bash
./banco.sh nameserver                       # 1º: sempre primeiro
./banco.sh dados -Dbanco.replica=1          # réplica 1 do Dados
./banco.sh dados -Dbanco.replica=2          # réplica 2 do Dados
./banco.sh controle -Dbanco.replica=1       # réplica 1 do Controle
./banco.sh controle -Dbanco.replica=2       # réplica 2 do Controle
./banco.sh gateway
./banco.sh cliente                          # pode abrir vários clientes
```

- Cada réplica **do mesmo PC** precisa de um número diferente (`-Dbanco.replica=3`, `4`...). Cada uma salva o seu
  arquivo em `estado/` (por exemplo `dados-1.bin`).
- Para derrubar um componente: **Ctrl+C** na janela dele, ou digite `sair`.
- Para religá-lo: rode a **mesma linha** de novo. A réplica lê o próprio disco e copia o estado das outras.
- Para testar com **uma réplica só**: acrescente `-Dbanco.quorum=1`.

---

## 5. Rodar em vários PCs (laboratório)

Passo a passo completo, com como copiar o projeto pela rede: [`RODAR_NO_LAB.md`](RODAR_NO_LAB.md).

1. Em **cada PC**, rode o `git clone` (passo 2).
2. Escolha **um PC para o NameServer** e descubra o IP dele:
   ```bash
   hostname -I          # ex.: 192.168.0.10
   ./banco.sh nameserver
   ```
3. Nos outros PCs, acrescente `-Dnameserver=IP_DO_NAMESERVER:50050` em **todos** os comandos:
   ```bash
   ./banco.sh dados     -Dnameserver=192.168.0.10:50050
   ./banco.sh controle  -Dnameserver=192.168.0.10:50050
   ./banco.sh gateway   -Dnameserver=192.168.0.10:50050
   ./banco.sh cliente   -Dnameserver=192.168.0.10:50050
   ```
   Em PCs diferentes a réplica pode ser a 1 em todos, porque cada PC tem a sua própria pasta `estado/`.
4. **Se aparecer um IP errado** no NameServer (o PC tem mais de uma placa de rede), acrescente o IP do próprio PC no
   comando: `-Djgroups.bind_addr=MEU_IP`.
5. **Se as réplicas de PCs diferentes não se acharem**, a rede deve estar bloqueando multicast. Use a versão TCP:
   ```bash
   ./banco.sh dados -Dnameserver=192.168.0.10:50050 -Dbanco.xml.dados=jgroups-banco-tcp.xml \
     -Djgroups.bind_addr=MEU_IP -Djgroups.initial_hosts="IP1[7800],IP2[7800],IP3[7800]"

   ./banco.sh controle -Dnameserver=192.168.0.10:50050 -Dbanco.xml.controle=jgroups-controle-tcp.xml \
     -Djgroups.bind_addr=MEU_IP -Djgroups.initial_hosts="IP1[7900],IP2[7900],IP3[7900]"
   ```
   `IP1, IP2, IP3` são os PCs que rodam aquele servidor.

---

## 6. Comandos do `banco.sh` (resumo)

| Comando | O que faz |
|---|---|
| `./banco.sh tudo` | Abre os 7 componentes, cada um na sua janela |
| `./banco.sh nameserver` / `dados` / `controle` / `gateway` / `cliente` | Roda só aquele componente, neste terminal |
| `./banco.sh parar` | Fecha todos os componentes **deste PC** |
| `./banco.sh compilar` | Compila de novo (depois de um `git pull`) |

---

## 7. Começar do zero (apagar contas e sessões)

```bash
./banco.sh parar
rm -rf estado
```

---

## 8. Se der problema

| Mensagem / sintoma | O que fazer |
|---|---|
| `Permission denied` ao rodar `./banco.sh` | Use `bash banco.sh tudo` |
| `nenhum terminal encontrado` | Use o jeito separado (seção 4), um terminal por componente |
| `Aguardando quórum: 1 de 2` | Falta subir a 2ª réplica, ou use `-Dbanco.quorum=1` |
| `Banco em modo leitura: só 1 de 3 réplicas do Dados online` | Faltam cópias do Dados: religue uma (a mesma linha de antes). É de propósito: evita perder dados |
| Cliente diz "O banco não está respondendo" | Espere os servidores ficarem `Pronta`. Confira se o NameServer está rodando e se o `-Dnameserver=` está certo |
| `$'\r': command not found` | O `banco.sh` está com fim de linha do Windows. Faça um clone novo (o `.gitattributes` corrige) |
| Erro ao baixar o Java ou o Maven | Sem internet, ou a rede bloqueia o site. Teste com `curl -I https://api.adoptium.net` |
| Windows: `mvn não é reconhecido` | No Windows, compile pelo IntelliJ: Maven → Lifecycle → package |
