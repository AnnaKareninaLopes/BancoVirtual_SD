package org.example.nameserver;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.stub.StreamObserver;
import org.example.comum.NomesRpc;
import org.example.grpc.Endereco;
import org.example.grpc.Nome;
import org.example.grpc.NameServerGrpc;
import org.example.grpc.Registro;
import org.example.grpc.Vazio;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// A "agenda" do sistema: nome do serviço -> "IP:porta".
// Quem oferece um serviço chama Registrar (bind); quem precisa dele chama Buscar (lookup).
// "extends ...ImplBase": a classe gerada a partir do banco.proto; aqui só escrevemos o que cada função faz.
public class NameServer extends NameServerGrpc.NameServerImplBase {

    // ConcurrentHashMap: vários pedidos podem chegar ao mesmo tempo (o gRPC atende cada um numa thread)
    private final Map<String, String> agenda = new ConcurrentHashMap<>();

    public static void main(String[] args) throws Exception {
        int porta = args.length > 0 ? Integer.parseInt(args[0]) : NomesRpc.PORTA_PADRAO;
        Server servidor = ServerBuilder.forPort(porta).addService(new NameServer()).build().start();
        System.out.println(">> NameServer ouvindo na porta " + porta);
        servidor.awaitTermination();   // fica rodando até fechar o programa
    }

    @Override
    public void registrar(Registro pedido, StreamObserver<Vazio> resposta) {
        String anterior = agenda.put(pedido.getNome(), pedido.getEndereco());
        if (!pedido.getEndereco().equals(anterior)) {   // só mostra quando muda (o coordenador reconfirma a cada 5 s)
            System.out.println("registrado: " + pedido.getNome() + " -> " + pedido.getEndereco()
                    + (anterior == null ? "" : "   (antes: " + anterior + ")"));
        }
        resposta.onNext(Vazio.getDefaultInstance());
        resposta.onCompleted();
    }

    @Override
    public void buscar(Nome pedido, StreamObserver<Endereco> resposta) {
        String endereco = agenda.get(pedido.getNome());
        Endereco.Builder r = Endereco.newBuilder().setEncontrado(endereco != null);
        if (endereco != null) r.setEndereco(endereco);
        resposta.onNext(r.build());
        resposta.onCompleted();
    }
}
