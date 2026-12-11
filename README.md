# Banco Virtual (Sistemas Distribuídos, IFMG)

Banco com réplicas: **Cliente → Gateway → Controle → Dados**, usando JGroups (comunicação em grupo) e gRPC.

**Para rodar: [`COMO_RODAR.md`](COMO_RODAR.md)** (clonar e `./banco.sh tudo`).

## O que ler, nesta ordem

1. [`docs/O_QUE_FALTA.md`](docs/O_QUE_FALTA.md): o que já está pronto e o que falta até 11/dez.
2. [`docs/como_testar.md`](docs/como_testar.md): como rodar.
   - Com IntelliJ: seção 1.
   - Sem IntelliJ: seção 5.
   - O banco inteiro funcionando: seção 4e.
3. [`docs/historico-do-projeto.md`](docs/historico-do-projeto.md): o porquê de cada decisão. Ajuda na apresentação e no relatório.
4. [`docs/passo7-disco-quorum.md`](docs/passo7-disco-quorum.md): desenho combinado do passo 7, para quem for programá-lo.
5. [`PLANO.md`](PLANO.md): os arquivos do projeto e o que vai em cada um.

## Para rodar

- Precisa do **Java 25**.
- Antes da primeira vez, e sempre que o `banco.proto` mudar: Maven → **package**.
  Isso gera o código do gRPC e o `target/banco.jar`.
