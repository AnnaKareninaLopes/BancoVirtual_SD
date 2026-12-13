package org.example.dados;

import io.grpc.stub.StreamObserver;
import org.example.comum.Transacao;
import org.example.grpc.DadosGrpc;
import org.example.grpc.IdPedido;
import org.example.grpc.LinhaExtrato;
import org.example.grpc.Nome;
import org.example.grpc.PedidoCriarConta;
import org.example.grpc.PedidoSenha;
import org.example.grpc.PedidoTransferencia;
import org.example.grpc.RespostaExtrato;
import org.example.grpc.RespostaMontante;
import org.example.grpc.RespostaSaldo;
import org.example.grpc.Resultado;
import org.example.grpc.Uid;
import org.example.grpc.Vazio;

import java.util.List;

// A "porta" gRPC do canal Dados: recebe os pedidos de fora (do Controle) e chama o ServidorDados.
// Não tem regra nenhuma aqui: só traduz gRPC <-> Java.
public class DadosServiceImpl extends DadosGrpc.DadosImplBase {

    private final ServidorDados servidor;

    public DadosServiceImpl(ServidorDados servidor) {
        this.servidor = servidor;
    }

    @Override
    public void criarConta(PedidoCriarConta pedido, StreamObserver<Resultado> resposta) {
        Resultado.Builder r = Resultado.newBuilder();
        try {
            String uid = servidor.criarConta(pedido.getNome(), pedido.getSenha());
            if (uid != null) r.setOk(true).setUid(uid);
            else             r.setOk(false).setMensagem("Já existe conta com o nome " + pedido.getNome());
        } catch (ServidorDados.ModoLeitura e) {           // poucas réplicas prontas: recusa sem escrever
            r.setOk(false).setMensagem(e.getMessage());
        } catch (Exception e) {
            r.setOk(false).setMensagem("Erro nas réplicas: " + e.getMessage());
        }
        enviar(resposta, r.build());
    }

    @Override
    public void transferir(PedidoTransferencia pedido, StreamObserver<Resultado> resposta) {
        Resultado.Builder r = Resultado.newBuilder();
        try {
            String erro = servidor.transferir(pedido.getIdPedido(),
                    pedido.getUidOrigem(), pedido.getValorCentavos(), pedido.getUidDestino());
            if (erro == null) r.setOk(true);
            else              r.setOk(false).setMensagem(erro);
        } catch (Exception e) {
            r.setOk(false).setMensagem("Erro nas réplicas: " + e.getMessage());
        }
        enviar(resposta, r.build());
    }

    @Override
    public void buscarUid(Nome pedido, StreamObserver<Resultado> resposta) {
        String uid = servidor.buscarUidPorNome(pedido.getNome());
        enviar(resposta, uid != null ? Resultado.newBuilder().setOk(true).setUid(uid).build()
                                     : Resultado.newBuilder().setOk(false).setMensagem("Conta não encontrada.").build());
    }

    @Override
    public void conferirSenha(PedidoSenha pedido, StreamObserver<Resultado> resposta) {
        boolean ok = servidor.conferirSenha(pedido.getUid(), pedido.getSenha());
        enviar(resposta, Resultado.newBuilder().setOk(ok).build());
    }

    @Override
    public void saldo(Uid pedido, StreamObserver<RespostaSaldo> resposta) {
        Long saldo = servidor.saldo(pedido.getUid());
        enviar(resposta, saldo != null ? RespostaSaldo.newBuilder().setOk(true).setSaldoCentavos(saldo)
                                                      .setNome(servidor.nomeDaConta(pedido.getUid())).build()
                                       : RespostaSaldo.newBuilder().setOk(false).build());
    }

    @Override
    public void extrato(Uid pedido, StreamObserver<RespostaExtrato> resposta) {
        List<Transacao> extrato = servidor.extrato(pedido.getUid());
        RespostaExtrato.Builder r = RespostaExtrato.newBuilder().setOk(extrato != null);
        if (extrato != null) {
            for (Transacao t : extrato) {
                String outra = t.outraConta() == null ? "" : t.outraConta();
                String nomeOutra = outra.isEmpty() ? null : servidor.nomeDaConta(outra);
                r.addLinhas(LinhaExtrato.newBuilder()
                        .setQuando(t.quando().toString())
                        .setTipo(t.tipo())
                        .setValorCentavos(t.valorCentavos())
                        .setOutraConta(outra)
                        .setOutraContaNome(nomeOutra == null ? "" : nomeOutra));
            }
        }
        enviar(resposta, r.build());
    }

    @Override
    public void montante(Vazio pedido, StreamObserver<RespostaMontante> resposta) {
        enviar(resposta, servidor.montante());
    }

    @Override
    public void pedidoJaFeito(IdPedido pedido, StreamObserver<Resultado> resposta) {
        enviar(resposta, Resultado.newBuilder().setOk(servidor.pedidoJaFeito(pedido.getIdPedido())).build());
    }

    // No gRPC a resposta vai por um "observador": entrega o valor (onNext) e avisa que acabou (onCompleted).
    private static <T> void enviar(StreamObserver<T> resposta, T valor) {
        resposta.onNext(valor);
        resposta.onCompleted();
    }
}
