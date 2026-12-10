package org.example.gateway;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.example.comum.NomesRpc;
import org.example.grpc.BancoGrpc;
import org.example.grpc.ControleGrpc;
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

import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

// GATEWAY (front-end): a porta de entrada do banco. O Cliente só conversa com ele.
// - Registra o serviço "Banco" no NameServer (o Cliente faz lookup("Banco")).
// - NÃO executa nada: cada função "requisita" ao coordenador do Controle (lookup("Controle")) e devolve a resposta.
// - Se o Controle não responder (coordenador caiu), procura o novo coordenador no NameServer e REENVIA o mesmo pedido.
public class Gateway extends BancoGrpc.BancoImplBase {

    private static final int TENTATIVAS = 8;              // ~16 s: tempo para o novo coordenador se registrar
    private static final long PAUSA_ENTRE_TENTATIVAS_MS = 2000;
    private static final long PRAZO_SEGUNDOS = 15;        // prazo de uma chamada comum ao Controle
    private static final long PRAZO_TRANSFERENCIA_SEGUNDOS = 120;   // a transferência pode esperar travas

    private ManagedChannel conexaoControle;   // conexão com o coordenador do Controle (guardada para reusar)

    public static void main(String[] args) throws Exception {
        Gateway gateway = new Gateway();
        Server servidor = ServerBuilder.forPort(0).addService(gateway).build().start();   // 0 = porta livre
        String endereco = NomesRpc.meuIp() + ":" + servidor.getPort();
        System.out.println(">> Gateway ouvindo em " + endereco);
        Thread.startVirtualThread(() -> manterRegistro(endereco));

        System.out.println("Comando: sair");
        Scanner teclado = new Scanner(System.in);
        while (teclado.hasNextLine()) {
            if (teclado.nextLine().trim().equals("sair")) break;
        }
        servidor.shutdownNow();
        System.exit(0);
    }

    // bind("Banco"): registra e reconfirma a cada 5 s (se o NameServer reiniciar, o registro volta sozinho).
    private static void manterRegistro(String endereco) {
        Boolean registrado = null;   // null = ainda não tentou; só avisa quando a situação muda
        while (true) {
            try {
                NomesRpc.registrar("Banco", endereco);
                if (!Boolean.TRUE.equals(registrado)) System.out.println(">> Registrado no NameServer: Banco -> " + endereco);
                registrado = true;
            } catch (RuntimeException e) {
                if (!Boolean.FALSE.equals(registrado)) System.out.println(">> NameServer não respondeu; tento de novo a cada 5 s");
                registrado = false;
            }
            try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
        }
    }

    // =====================================================================
    // As funções do Gateway: cada uma só REQUISITA ao Controle
    // =====================================================================
    public Resultado requisitaAberturaDeConta(PedidoCriarConta p) {
        return requisitar("requisitaAberturaDeConta (" + p.getNome() + ")", PRAZO_SEGUNDOS, c -> c.abrirConta(p));
    }

    public RespostaLogin requisitaLogin(PedidoLogin p) {
        return requisitar("requisitaLogin (" + p.getIdentificador() + ")", PRAZO_SEGUNDOS, c -> c.login(p));
    }

    public Resultado requisitaLogout(Token p) {
        return requisitar("requisitaLogout", PRAZO_SEGUNDOS, c -> c.logout(p));
    }

    public Resultado requisitaBusca(Nome p) {
        return requisitar("requisitaBusca (" + p.getNome() + ")", PRAZO_SEGUNDOS, c -> c.buscarPorNome(p));
    }

    public RespostaSaldo requisitaSaldo(Token p) {
        return requisitar("requisitaSaldo", PRAZO_SEGUNDOS, c -> c.saldo(p));
    }

    public RespostaExtrato requisitaExtrato(Token p) {
        return requisitar("requisitaExtrato", PRAZO_SEGUNDOS, c -> c.extrato(p));
    }

    public RespostaMontante requisitaMontante() {
        return requisitar("requisitaMontante", PRAZO_SEGUNDOS, c -> c.montante(Vazio.getDefaultInstance()));
    }

    public Resultado requisitaTransferencia(PedidoTransferenciaCliente p) {
        // O número do pedido é fixado ANTES da 1ª tentativa: se precisarmos reenviar, vai o MESMO número
        // e o banco não transfere duas vezes. (Normalmente o Cliente já manda o número.)
        PedidoTransferenciaCliente pedido = p.getIdPedido().isEmpty()
                ? p.toBuilder().setIdPedido(UUID.randomUUID().toString()).build()
                : p;
        return requisitar("requisitaTransferencia (pedido nº " + pedido.getIdPedido() + ")",
                PRAZO_TRANSFERENCIA_SEGUNDOS, c -> c.transferir(pedido));
    }

    // Manda o pedido ao coordenador do Controle. Se falhar (caiu, não respondeu, NameServer com endereço velho),
    // esquece o endereço, espera um pouco, faz lookup("Controle") de novo e reenvia. Desiste depois de TENTATIVAS.
    private <T> T requisitar(String descricao, long prazoSegundos, Function<ControleGrpc.ControleBlockingStub, T> chamada) {
        System.out.println("[gateway] " + descricao);
        for (int tentativa = 1; ; tentativa++) {
            try {
                return chamada.apply(stubControle().withDeadlineAfter(prazoSegundos, TimeUnit.SECONDS));
            } catch (RuntimeException falha) {
                esquecerControle();
                if (tentativa == TENTATIVAS) {
                    System.out.println("[gateway] desisti: o Controle não respondeu " + TENTATIVAS + " vezes");
                    throw new IllegalStateException("O banco não está respondendo (pode estar iniciando, aguardando réplicas). Tente de novo em instantes.");
                }
                System.out.println("[gateway] Controle não respondeu (" + motivo(falha) + "); procuro o coordenador"
                        + " de novo no NameServer e reenvio (tentativa " + (tentativa + 1) + "/" + TENTATIVAS + ")");
                try { Thread.sleep(PAUSA_ENTRE_TENTATIVAS_MS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            }
        }
    }

    private synchronized ControleGrpc.ControleBlockingStub stubControle() {
        if (conexaoControle == null) {
            String endereco = NomesRpc.buscar("Controle");   // lookup("Controle")
            if (endereco == null) throw new IllegalStateException("Controle não está registrado no NameServer");
            conexaoControle = NomesRpc.conectar(endereco);
        }
        return ControleGrpc.newBlockingStub(conexaoControle);
    }

    private synchronized void esquecerControle() {
        if (conexaoControle != null) conexaoControle.shutdownNow();
        conexaoControle = null;
    }

    private static String motivo(RuntimeException e) {
        if (e instanceof io.grpc.StatusRuntimeException s) return s.getStatus().getCode().toString();
        return e.getMessage();
    }

    // =====================================================================
    // A API "Banco" (gRPC) que o Cliente chama: cada uma usa a função requisita* correspondente
    // =====================================================================
    @Override public void abrirConta(PedidoCriarConta p, StreamObserver<Resultado> r)        { responder(r, () -> requisitaAberturaDeConta(p)); }
    @Override public void login(PedidoLogin p, StreamObserver<RespostaLogin> r)              { responder(r, () -> requisitaLogin(p)); }
    @Override public void logout(Token p, StreamObserver<Resultado> r)                       { responder(r, () -> requisitaLogout(p)); }
    @Override public void buscarPorNome(Nome p, StreamObserver<Resultado> r)                 { responder(r, () -> requisitaBusca(p)); }
    @Override public void saldo(Token p, StreamObserver<RespostaSaldo> r)                    { responder(r, () -> requisitaSaldo(p)); }
    @Override public void extrato(Token p, StreamObserver<RespostaExtrato> r)                { responder(r, () -> requisitaExtrato(p)); }
    @Override public void montante(Vazio p, StreamObserver<RespostaMontante> r)              { responder(r, this::requisitaMontante); }
    @Override public void transferir(PedidoTransferenciaCliente p, StreamObserver<Resultado> r) { responder(r, () -> requisitaTransferencia(p)); }

    // Entrega a resposta ao Cliente; se o banco não respondeu, devolve um erro gRPC com a mensagem.
    private static <T> void responder(StreamObserver<T> resposta, Supplier<T> operacao) {
        try {
            resposta.onNext(operacao.get());
            resposta.onCompleted();
        } catch (RuntimeException e) {
            resposta.onError(Status.UNAVAILABLE.withDescription(e.getMessage()).asRuntimeException());
        }
    }
}
