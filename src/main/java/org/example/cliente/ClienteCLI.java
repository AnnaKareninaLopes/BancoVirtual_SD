package org.example.cliente;

import io.grpc.ManagedChannel;
import io.grpc.StatusRuntimeException;
import org.example.comum.NomesRpc;
import org.example.grpc.BancoGrpc;
import org.example.grpc.LinhaExtrato;
import org.example.grpc.Nome;
import org.example.grpc.PedidoCriarConta;
import org.example.grpc.PedidoLogin;
import org.example.grpc.PedidoTransferenciaCliente;
import org.example.grpc.RespostaExtrato;
import org.example.grpc.RespostaLogin;
import org.example.grpc.RespostaMontante;
import org.example.grpc.RespostaSaldo;
import org.example.grpc.Resultado;
import org.example.grpc.Token;
import org.example.grpc.Vazio;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

// CLIENTE: o programa que a pessoa usa. Menu no terminal (CLI).
// Só conversa com o Gateway: lookup("Banco") no NameServer e depois chama as funções da API "Banco" (gRPC).
public class ClienteCLI {

    private static final Locale BR = Locale.of("pt", "BR");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private static final long PRAZO_SEGUNDOS = 60;                 // prazo de uma chamada comum
    private static final long PRAZO_TRANSFERENCIA_SEGUNDOS = 150;  // a transferência pode esperar travas
    private static final long MINUTOS_AVISO_REPETIDA = 5;          // "você fez uma igual há pouco"
    private static final String LINHA = "=".repeat(64);
    private static final String TRACO = "-".repeat(64);

    private final Scanner teclado = new Scanner(System.in);
    private ManagedChannel conexao;   // conexão com o Gateway

    // Sessão (depois do login)
    private String token;
    private String uid;

    // Última transferência feita, para avisar se a pessoa pedir uma igual logo em seguida
    private String ultimaUidDestino;
    private long ultimoValor;
    private LocalDateTime ultimaQuando;

    public static void main(String[] args) {
        new ClienteCLI().rodar();
    }

    private void rodar() {
        System.out.println("NameServer em " + NomesRpc.enderecoNameServer() + " (mudar com -Dnameserver=IP:porta)");
        boolean continuar = true;
        while (continuar) {
            continuar = (token == null) ? menuInicial() : menuDaConta();
        }
        if (conexao != null) conexao.shutdownNow();
        System.out.println("Até logo!");
        System.exit(0);
    }

    // =====================================================================
    // Menus
    // =====================================================================
    private boolean menuInicial() {
        System.out.println();
        System.out.println(LINHA);
        System.out.println(" BANCO VIRTUAL");
        System.out.println(TRACO);
        System.out.println(" 1) Entrar");
        System.out.println(" 2) Abrir conta");
        System.out.println(" 0) Fechar o programa");
        rodape();
        switch (perguntar("Escolha: ")) {
            case "1" -> entrar();
            case "2" -> abrirConta();
            case "0" -> { return false; }
            default  -> System.out.println("Opção inválida.");
        }
        return true;
    }

    private boolean menuDaConta() {
        RespostaSaldo s = chamar(b -> b.saldo(meuToken()), PRAZO_SEGUNDOS);
        if (s != null && !s.getOk()) {   // o banco não reconhece mais a sessão
            System.out.println("Sua sessão não é mais válida. Entre de novo.");
            token = null;
            return true;
        }
        System.out.println();
        System.out.println(LINHA);
        String saldo = s == null ? "(indisponível)" : dinheiro(s.getSaldoCentavos());
        String ola = " Olá, " + (s == null ? "" : s.getNome());
        System.out.println(ola + " ".repeat(Math.max(1, 64 - ola.length() - 7 - saldo.length())) + "Saldo: " + saldo);
        System.out.println(TRACO);
        System.out.println(" 1) Saldo");
        System.out.println(" 2) Extrato");
        System.out.println(" 3) Transferir");
        System.out.println(" 4) Buscar pessoa pelo nome (e transferir)");
        System.out.println(" 0) Sair da conta");
        rodape();
        switch (perguntar("Escolha: ")) {
            case "1" -> mostrarSaldo();
            case "2" -> mostrarExtrato();
            case "3" -> transferir();
            case "4" -> buscarPessoa();
            case "0" -> sairDaConta();
            default  -> System.out.println("Opção inválida.");
        }
        return true;
    }

    // Rodapé de toda tela: o montante do banco, para a auditoria (exigido no enunciado)
    private void rodape() {
        RespostaMontante m = chamarEmSilencio(b -> b.montante(Vazio.getDefaultInstance()));
        System.out.println(TRACO);
        if (m == null) {
            System.out.println(" [auditoria] Montante do banco: (banco indisponível)");
        } else {
            boolean ok = m.getSomaCentavos() == m.getEsperadoCentavos();
            System.out.println(" [auditoria] Montante do banco: " + dinheiro(m.getSomaCentavos())
                    + " (esperado " + dinheiro(m.getEsperadoCentavos()) + ", " + m.getQuantidadeContas()
                    + (m.getQuantidadeContas() == 1 ? " conta) " : " contas) ") + (ok ? "OK" : "ERRO!"));
        }
        System.out.println(LINHA);
    }

    // =====================================================================
    // Operações
    // =====================================================================
    private void entrar() {
        // Pergunta só o nome (ninguém decora o UID). O Controle continua aceitando o UID aqui, em silêncio:
        // o nome é trocado pelo UID lá dentro, e é o UID que a sessão usa (item 15 de docs/duvidas-do-lab.md).
        String identificador = perguntar("Nome: ");
        String senha = perguntar("Senha: ");
        RespostaLogin r = chamar(b -> b.login(PedidoLogin.newBuilder()
                .setIdentificador(identificador).setSenha(senha).build()), PRAZO_SEGUNDOS);
        if (r == null) return;
        if (!r.getOk()) { System.out.println(r.getMensagem()); return; }
        token = r.getToken();
        uid = r.getUid();
        System.out.println("Login feito. Seu UID: " + uid);
    }

    private void abrirConta() {
        String nome = perguntar("Seu nome: ");
        String senha = perguntar("Crie uma senha: ");
        Resultado r = chamar(b -> b.abrirConta(PedidoCriarConta.newBuilder()
                .setNome(nome).setSenha(senha).build()), PRAZO_SEGUNDOS);
        if (r == null) return;
        if (!r.getOk()) { System.out.println(r.getMensagem()); return; }
        System.out.println("Conta criada! UID " + r.getUid() + " | saldo inicial " + dinheiro(100000));
        System.out.println("Agora é só entrar (opção 1).");
    }

    private void mostrarSaldo() {
        RespostaSaldo s = chamar(b -> b.saldo(meuToken()), PRAZO_SEGUNDOS);
        if (s != null && s.getOk()) System.out.println("Saldo: " + dinheiro(s.getSaldoCentavos()));
    }

    // Extrato com data dd/MM HH:mm, sinal +/- e o saldo depois de cada movimento
    private void mostrarExtrato() {
        RespostaExtrato e = chamar(b -> b.extrato(meuToken()), PRAZO_SEGUNDOS);
        if (e == null || !e.getOk()) return;
        System.out.println();
        System.out.println(String.format(" %-12s %-28s %13s %13s", "Data", "Movimento", "Valor", "Saldo"));
        System.out.println(TRACO);
        long saldo = 0;
        for (LinhaExtrato l : e.getLinhasList()) {
            String outra = l.getOutraContaNome().isEmpty() ? l.getOutraConta() : l.getOutraContaNome();
            String movimento;
            long sinal;
            switch (l.getTipo()) {
                case "ABERTURA" -> { movimento = "Abertura da conta"; sinal = +1; }
                case "ENVIADA"  -> { movimento = "Enviada para " + outra; sinal = -1; }
                case "RECEBIDA" -> { movimento = "Recebida de " + outra; sinal = +1; }
                default         -> { movimento = l.getTipo(); sinal = +1; }
            }
            saldo += sinal * l.getValorCentavos();
            String valor = (sinal < 0 ? "-" : "+") + dinheiro(l.getValorCentavos());
            System.out.println(String.format(" %-12s %-28s %13s %13s",
                    data(l.getQuando()), cortar(movimento, 28), valor, dinheiro(saldo)));
        }
    }

    // Busca pelo nome (a "chave PIX"): mostra o UID e já oferece transferir para a pessoa achada.
    private void buscarPessoa() {
        String nome = perguntar("Nome da pessoa: ");
        Resultado r = chamar(b -> b.buscarPorNome(Nome.newBuilder().setNome(nome).build()), PRAZO_SEGUNDOS);
        if (r == null) return;
        if (!r.getOk())              { System.out.println("Ninguém com esse nome."); return; }
        System.out.println(nome + " -> UID " + r.getUid());
        if (r.getUid().equals(uid))  { System.out.println("(é a sua conta)"); return; }
        if (simOuNao("Transferir para " + nome + "? (s/n): ")) transferirPara(r.getUid(), nome);
    }

    // Item 3 do menu: pergunta o destino (nome ou UID) e transfere.
    private void transferir() {
        // 1. Destino pelo NOME (a "chave PIX"): o banco devolve o UID. Se não achar e parecer um UID, usa como UID.
        String destino = perguntar("Para quem? (nome ou UID): ");
        Resultado busca = chamar(b -> b.buscarPorNome(Nome.newBuilder().setNome(destino).build()), PRAZO_SEGUNDOS);
        if (busca == null) return;
        if (busca.getOk()) {
            transferirPara(busca.getUid(), destino);
        } else if (pareceUid(destino)) {
            // O Cliente não tem como saber o nome do dono desse UID; se a conta não existir, o Controle recusa
            // ("Conta não encontrada.") antes de mexer em qualquer saldo.
            transferirPara(destino.trim().toLowerCase(), "a conta " + destino.trim());
        } else {
            System.out.println("Ninguém com esse nome (e não é um UID).");
        }
    }

    // UID = UUID, como 7daaae35-c479-4f92-bdeb-a29ba791b7e2 (o formato que o Dados sorteia).
    private static boolean pareceUid(String texto) {
        return texto.trim().matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    // Transfere para um destino já conhecido (UID), vindo do menu "Transferir" ou da busca.
    // nomeDestino é só para mostrar na tela.
    private void transferirPara(String uidDestino, String nomeDestino) {
        if (uidDestino.equals(uid)) { System.out.println("Não é possível transferir para a própria conta."); return; }

        // 2. Valor
        Long valor = lerValor(perguntar("Valor (ex.: 150 ou 150,50): "));
        if (valor == null) { System.out.println("Valor inválido."); return; }

        // 3. Igual à última, há pouco tempo? Pode ser engano (clique/pedido duplo): avisa antes
        if (uidDestino.equals(ultimaUidDestino) && valor == ultimoValor && ultimaQuando != null) {
            long minutos = Duration.between(ultimaQuando, LocalDateTime.now()).toMinutes();
            if (minutos < MINUTOS_AVISO_REPETIDA) {
                System.out.println("Atenção: você transferiu " + dinheiro(valor) + " para " + nomeDestino
                        + (minutos == 0 ? " agora há pouco." : " há " + minutos + " min."));
                if (!simOuNao("Fazer OUTRA transferência igual? (s/n): ")) { System.out.println("Cancelado."); return; }
            }
        }

        // 4. Confirmação
        if (!simOuNao("Confirma transferir " + dinheiro(valor) + " para " + nomeDestino + "? (s/n): ")) {
            System.out.println("Cancelado.");
            return;
        }

        // 5. Número do pedido: se precisar reenviar, vai o MESMO número e o banco não transfere duas vezes
        PedidoTransferenciaCliente pedido = PedidoTransferenciaCliente.newBuilder()
                .setToken(token).setUidDestino(uidDestino).setValorCentavos(valor)
                .setIdPedido(UUID.randomUUID().toString()).build();
        System.out.println("Enviando... (pedido nº " + pedido.getIdPedido() + ")");
        Resultado r = chamar(b -> b.transferir(pedido), PRAZO_TRANSFERENCIA_SEGUNDOS);
        while (r == null) {   // sem resposta: não sabemos se foi feita. Reenviar o MESMO pedido é seguro.
            if (!simOuNao("Sem resposta do banco. Reenviar o MESMO pedido? Não transfere duas vezes. (s/n): ")) {
                System.out.println("Confira o extrato depois para saber se foi feita.");
                return;
            }
            r = chamar(b -> b.transferir(pedido), PRAZO_TRANSFERENCIA_SEGUNDOS);
        }
        if (!r.getOk()) { System.out.println("Não foi feita: " + r.getMensagem()); return; }
        System.out.println(r.getMensagem().isEmpty()
                ? "Transferência feita: " + dinheiro(valor) + " para " + nomeDestino + "."
                : r.getMensagem());
        ultimaUidDestino = uidDestino;
        ultimoValor = valor;
        ultimaQuando = LocalDateTime.now();
    }

    private void sairDaConta() {
        chamarEmSilencio(b -> b.logout(meuToken()));
        token = null;
        uid = null;
        ultimaUidDestino = null;
        System.out.println("Você saiu da conta.");
    }

    // =====================================================================
    // Falar com o Gateway
    // =====================================================================
    // Chama o Gateway. Se ele não responder, faz lookup("Banco") de novo e tenta mais uma vez.
    // Devolve null (e avisa) se não deu.
    private <T> T chamar(Function<BancoGrpc.BancoBlockingStub, T> chamada, long prazoSegundos) {
        for (int tentativa = 1; tentativa <= 2; tentativa++) {
            try {
                return chamada.apply(stubBanco().withDeadlineAfter(prazoSegundos, TimeUnit.SECONDS));
            } catch (StatusRuntimeException e) {
                esquecerBanco();
                if (tentativa == 2) {
                    String motivo = e.getStatus().getDescription();
                    System.out.println("!! O banco não respondeu" + (motivo == null ? "." : ": " + motivo));
                }
            } catch (IllegalStateException e) {
                System.out.println("!! " + e.getMessage());
                return null;
            }
        }
        return null;
    }

    private <T> T chamarEmSilencio(Function<BancoGrpc.BancoBlockingStub, T> chamada) {
        try {
            return chamada.apply(stubBanco().withDeadlineAfter(PRAZO_SEGUNDOS, TimeUnit.SECONDS));
        } catch (RuntimeException e) {
            esquecerBanco();
            return null;
        }
    }

    private BancoGrpc.BancoBlockingStub stubBanco() {
        if (conexao == null) {
            String endereco = NomesRpc.buscar("Banco");   // lookup("Banco")
            if (endereco == null) throw new IllegalStateException("O Gateway (\"Banco\") não está registrado no NameServer.");
            conexao = NomesRpc.conectar(endereco);
        }
        return BancoGrpc.newBlockingStub(conexao);
    }

    private void esquecerBanco() {
        if (conexao != null) conexao.shutdownNow();
        conexao = null;
    }

    private Token meuToken() {
        return Token.newBuilder().setToken(token).build();
    }

    // =====================================================================
    // Teclado e formatação
    // =====================================================================
    private String perguntar(String texto) {
        System.out.print(texto);
        if (!teclado.hasNextLine()) { System.out.println(); System.exit(0); }   // terminal fechado
        return teclado.nextLine().trim();
    }

    private boolean simOuNao(String texto) {
        return perguntar(texto).equalsIgnoreCase("s");
    }

    // "150" ou "150,50" ou "1.500,50" -> centavos. null se inválido.
    private static Long lerValor(String texto) {
        String t = texto.replace("R$", "").replace("$", "").replace(" ", "");
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        try {
            long centavos = new BigDecimal(t).movePointRight(2).longValueExact();   // erro se tiver mais de 2 casas
            return centavos > 0 ? centavos : null;
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    // 123456 -> "$1.234,56"
    private static String dinheiro(long centavos) {
        return "$" + String.format(BR, "%,d", centavos / 100) + "," + String.format("%02d", centavos % 100);
    }

    private static String data(String iso) {
        try { return LocalDateTime.parse(iso).format(DATA); }
        catch (RuntimeException e) { return iso; }
    }

    private static String cortar(String texto, int tamanho) {
        return texto.length() <= tamanho ? texto : texto.substring(0, tamanho - 1) + "…";
    }
}
