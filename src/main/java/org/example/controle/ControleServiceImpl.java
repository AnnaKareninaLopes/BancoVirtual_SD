package org.example.controle;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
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

import java.util.concurrent.Callable;

// A "porta" gRPC do canal Controle: o Gateway chama por aqui. Só traduz gRPC <-> ServidorControle.
public class ControleServiceImpl extends ControleGrpc.ControleImplBase {

    private final ServidorControle servidor;

    public ControleServiceImpl(ServidorControle servidor) {
        this.servidor = servidor;
    }

    @Override public void abrirConta(PedidoCriarConta p, StreamObserver<Resultado> r)        { responder(r, () -> servidor.abrirConta(p.getNome(), p.getSenha())); }
    @Override public void login(PedidoLogin p, StreamObserver<RespostaLogin> r)              { responder(r, () -> servidor.login(p.getIdentificador(), p.getSenha())); }
    @Override public void logout(Token p, StreamObserver<Resultado> r)                       { responder(r, () -> servidor.logout(p.getToken())); }
    @Override public void buscarPorNome(Nome p, StreamObserver<Resultado> r)                 { responder(r, () -> servidor.buscarPorNome(p.getNome())); }
    @Override public void saldo(Token p, StreamObserver<RespostaSaldo> r)                    { responder(r, () -> servidor.saldo(p.getToken())); }
    @Override public void extrato(Token p, StreamObserver<RespostaExtrato> r)                { responder(r, () -> servidor.extrato(p.getToken())); }
    @Override public void montante(Vazio p, StreamObserver<RespostaMontante> r)              { responder(r, servidor::montante); }
    @Override public void transferir(PedidoTransferenciaCliente p, StreamObserver<Resultado> r) {
        responder(r, () -> servidor.transferir(p.getToken(), p.getUidDestino(), p.getValorCentavos(), p.getIdPedido()));
    }

    // Executa a operação e devolve o resultado. Se algo der errado lá dentro (ex.: o Dados não responde),
    // devolve um erro gRPC "UNAVAILABLE" com a mensagem, em vez de deixar o Gateway esperando.
    private static <T> void responder(StreamObserver<T> resposta, Callable<T> operacao) {
        try {
            resposta.onNext(operacao.call());
            resposta.onCompleted();
        } catch (Exception e) {
            resposta.onError(Status.UNAVAILABLE.withDescription(e.getMessage()).asRuntimeException());
        }
    }
}
