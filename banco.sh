#!/usr/bin/env bash

# ---------------------------------------------------------------
# banco.sh - sobe os componentes do Banco Virtual
# Uso: ./banco.sh {nameserver|dados|controle|gateway|cliente|tudo|parar}
# Dá para passar opções extras depois do comando, exemplo:
#   ./banco.sh tudo -Dbanco.quorum=1
# ---------------------------------------------------------------

# 1) Descobre a pasta onde o banco.sh está
PASTA="$(cd "$(dirname "$0")" && pwd)"

# 2) Caminho do programa compilado
JAR="$PASTA/target/banco.jar"

# 3) Opções que o Java sempre recebe
#    preferIPv4Stack -> usa IPv4 na rede
#    sun-misc-unsafe -> tira os avisos de WARNING da tela
OPCOES="-Djava.net.preferIPv4Stack=true --sun-misc-unsafe-memory-access=allow"

# 4) Descobre qual é o sistema (Linux, Windows com Git Bash/Cygwin...)
SISTEMA="$(uname -s)"

# 5) Escolhe o Java. Começa com o do sistema e troca pelo da pasta
#    do pacote (jre-linux ou jre-windows) se ele existir.
JAVA="java"

case "$SISTEMA" in
  Linux*)
    # garante que o java do pacote pode ser executado
    chmod +x "$PASTA/jre-linux/bin/java" 2>/dev/null
    if [ -x "$PASTA/jre-linux/bin/java" ]; then
      JAVA="$PASTA/jre-linux/bin/java"
    else
      echo "AVISO: pasta jre-linux não encontrada, usando o Java do sistema."
    fi
    ;;
  MINGW*|MSYS*|CYGWIN*)
    if [ -x "$PASTA/jre-windows/bin/java.exe" ]; then
      JAVA="$PASTA/jre-windows/bin/java.exe"
    else
      echo "AVISO: pasta jre-windows não encontrada, usando o Java do sistema."
    fi
    ;;
  *)
    echo "AVISO: sistema $SISTEMA sem Java no pacote, usando o Java do sistema."
    ;;
esac

# 6) Pega o comando digitado (nameserver, dados, ...)
#    e guarda o resto (ex: -Dbanco.quorum=1) em EXTRAS
COMANDO="$1"
shift
EXTRAS="$@"

# 7) Se não digitou nada, mostra como usar e sai
if [ -z "$COMANDO" ]; then
  echo "Uso: ./banco.sh {nameserver|dados|controle|gateway|cliente|tudo|parar}"
  exit 0
fi

# 7b) "parar": encerra TODOS os programas do banco abertos neste PC (e fecha as janelas do "tudo").
#     Só mexe nos Java que rodam o banco.jar e nas janelas abertas pelo "tudo": IntelliJ e outros Java ficam em paz.
if [ "$COMANDO" = "parar" ]; then
  case "$SISTEMA" in
    MINGW*|MSYS*|CYGWIN*)
      # no Windows quem lista os processos com a linha de comando é o PowerShell
      powershell.exe -NoProfile -Command '
        $lista = @(Get-CimInstance Win32_Process |
                   Where-Object { $_.ProcessId -ne $PID -and $_.CommandLine -like "*banco.jar*" -and
                                  ($_.Name -like "java*" -or $_.CommandLine -like "*Aperte Enter*") })
        foreach ($p in $lista) { Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue }
        Write-Output ("Encerrados: " + $lista.Count + " processo(s) do banco.")'
      ;;
    *)
      if pkill -f "banco.jar"; then echo "Programas do banco encerrados."
      else echo "Nenhum programa do banco estava rodando."; fi
      ;;
  esac
  exit 0
fi

# 8) Se o programa compilado não existe, avisa e sai
if [ ! -f "$JAR" ]; then
  echo "ERRO: $JAR não existe. Rode 'mvn clean package' antes."
  exit 1
fi

# 9) Função que abre uma janela de terminal nova e roda uma classe nela
#    $1 = título da janela, $2 = classe Java, $3 = opções só desta janela (ex.: -Dbanco.replica=2)
abrir() {
  # o que vai rodar dentro da janela nova
  JANELA_CMD="cd '$PASTA'; '$JAVA' $OPCOES $3 $EXTRAS -cp '$JAR' $2; read -p 'Terminou. Aperte Enter para fechar.'"

  # tenta cada terminal, na ordem, até achar um instalado
  # (mintty = a janela do Git Bash/Cygwin no Windows; os outros são do Linux)
  if command -v mintty >/dev/null 2>&1; then
    mintty -t "$1" -e bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  elif command -v gnome-terminal >/dev/null 2>&1; then
    gnome-terminal --title="$1" -- bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  elif command -v konsole >/dev/null 2>&1; then
    konsole --new-tab -p tabtitle="$1" -e bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  elif command -v xfce4-terminal >/dev/null 2>&1; then
    xfce4-terminal --title="$1" -x bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  elif command -v xterm >/dev/null 2>&1; then
    xterm -T "$1" -e bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  else
    echo "ERRO: nenhum terminal encontrado (mintty, gnome-terminal, konsole, xfce4-terminal ou xterm)."
    echo "Rode cada componente em um terminal separado: ./banco.sh nameserver, dados, ..."
    exit 1
  fi

  sleep 1   # espera 1 segundo para o anterior subir
}

# 10) Executa o comando pedido
case "$COMANDO" in
  nameserver)
    "$JAVA" $OPCOES $EXTRAS -cp "$JAR" org.example.nameserver.NameServer
    ;;
  dados)
    "$JAVA" $OPCOES $EXTRAS -cp "$JAR" org.example.dados.ServidorDados
    ;;
  controle)
    "$JAVA" $OPCOES $EXTRAS -cp "$JAR" org.example.controle.ServidorControle
    ;;
  gateway)
    "$JAVA" $OPCOES $EXTRAS -cp "$JAR" org.example.gateway.Gateway
    ;;
  cliente)
    "$JAVA" $OPCOES $EXTRAS -cp "$JAR" org.example.cliente.ClienteCLI
    ;;
  tudo)
    # a ordem importa: o NameServer precisa subir primeiro
    abrir "NameServer"       org.example.nameserver.NameServer
    # 2 réplicas de cada servidor: o quórum padrão é 2 (passo 7). Cada uma com o seu número,
    # para cada uma ter o seu arquivo em estado/ (dados-1.bin, dados-2.bin...).
    abrir "Dados 1"          org.example.dados.ServidorDados        -Dbanco.replica=1
    abrir "Dados 2"          org.example.dados.ServidorDados        -Dbanco.replica=2
    abrir "Controle 1"       org.example.controle.ServidorControle  -Dbanco.replica=1
    abrir "Controle 2"       org.example.controle.ServidorControle  -Dbanco.replica=2
    abrir "Gateway"          org.example.gateway.Gateway
    abrir "ClienteCLI"       org.example.cliente.ClienteCLI
    ;;
  *)
    echo "Comando inválido: $COMANDO"
    echo "Uso: ./banco.sh {nameserver|dados|controle|gateway|cliente|tudo|parar}"
    exit 1
    ;;
esac