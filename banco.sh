#!/usr/bin/env bash

# ---------------------------------------------------------------
# banco.sh - sobe os componentes do Banco Virtual
# Uso: ./banco.sh {nameserver|dados|controle|gateway|cliente|tudo}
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
  echo "Uso: ./banco.sh {nameserver|dados|controle|gateway|cliente|tudo}"
  exit 0
fi

# 8) Se o programa compilado não existe, avisa e sai
if [ ! -f "$JAR" ]; then
  echo "ERRO: $JAR não existe. Rode 'mvn clean package' antes."
  exit 1
fi

# 9) Função que abre uma janela de terminal nova e roda uma classe nela
#    $1 = título da janela, $2 = classe Java
abrir() {
  # o que vai rodar dentro da janela nova
  JANELA_CMD="cd '$PASTA'; '$JAVA' $OPCOES $EXTRAS -cp '$JAR' $2; read -p 'Terminou. Aperte Enter para fechar.'"

  # tenta cada terminal, na ordem, até achar um instalado
  if command -v gnome-terminal >/dev/null 2>&1; then
    gnome-terminal --title="$1" -- bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  elif command -v konsole >/dev/null 2>&1; then
    konsole --new-tab -p tabtitle="$1" -e bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  elif command -v xterm >/dev/null 2>&1; then
    xterm -T "$1" -e bash -lc "$JANELA_CMD" >/dev/null 2>&1 &
  else
    echo "ERRO: nenhum terminal encontrado (gnome-terminal, konsole ou xterm)."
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
    abrir "ServidorDados"    org.example.dados.ServidorDados
    abrir "ServidorControle" org.example.controle.ServidorControle
    abrir "Gateway"          org.example.gateway.Gateway
    abrir "ClienteCLI"       org.example.cliente.ClienteCLI
    ;;
  *)
    echo "Comando inválido: $COMANDO"
    echo "Uso: ./banco.sh {nameserver|dados|controle|gateway|cliente|tudo}"
    exit 1
    ;;
esac