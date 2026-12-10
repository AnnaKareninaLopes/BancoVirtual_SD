package org.example.comum;

import io.grpc.BindableService;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.ServerServiceDefinition;
import io.grpc.Status;
import org.jgroups.Address;
import org.jgroups.JChannel;
import org.jgroups.View;
import org.jgroups.blocks.RequestOptions;
import org.jgroups.blocks.RpcDispatcher;
import org.jgroups.util.RspList;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

// Passo 7: quórum ao religar. Usado pelo Dados e pelo Controle (o mesmo código nas duas camadas).
//
// A réplica liga "não pronta": não se registra no NameServer e recusa pedidos gRPC.
// - Se já existe réplica PRONTA no grupo (o banco estava funcionando): copia o estado dela (de preferência do coordenador).
// - Se NINGUÉM está pronto (religar geral): espera ter pelo menos QUORUM réplicas, compara as versões
//   e todas copiam da que tem a MAIOR versão (o estado mais atual). Empate: a que vem primeiro na view.
// Só então fica pronta. O quórum só vale para liberar no início: depois, se réplicas caírem, as que sobram continuam.
public class Quorum {

    public static final int QUORUM = Integer.getInteger("banco.quorum", 2);   // -Dbanco.quorum=N (3 réplicas: 2 é a maioria)

    private final JChannel canal;
    private final RpcDispatcher despachante;
    private final LongSupplier minhaVersaoAtual;   // de onde ler a versão desta réplica
    private final Runnable aoFicarPronta;          // o que fazer quando ficar pronta (salvar no disco, registrar no NameServer)
    private volatile boolean pronta = false;
    private final AtomicBoolean tentando = new AtomicBoolean(false);   // só um laço de tentativas por vez

    public Quorum(JChannel canal, RpcDispatcher despachante, LongSupplier minhaVersaoAtual, Runnable aoFicarPronta) {
        this.canal = canal;
        this.despachante = despachante;
        this.minhaVersaoAtual = minhaVersaoAtual;
        this.aoFicarPronta = aoFicarPronta;
    }

    public boolean pronta() { return pronta; }

    // Resposta à pergunta "qual a sua versão, e você já está pronta?" (chamada pelo RpcDispatcher,
    // pelo método minhaVersao() de cada servidor). Um vetor simples: {versão, 1 se pronta / 0 se não}.
    public long[] minhaVersao() {
        return new long[]{ minhaVersaoAtual.getAsLong(), pronta ? 1 : 0 };
    }

    // Tenta a cada 1 s até ficar pronta. Roda numa thread separada (não trava o programa nem o JGroups).
    // Chamado ao ligar e a cada mudança de view (viewAccepted). Se já há um laço tentando, não abre outro.
    public void esperarFicarPronta() {
        if (pronta || !tentando.compareAndSet(false, true)) return;
        try {
            laco();
        } finally {
            tentando.set(false);
        }
    }

    private void laco() {
        int ultimoAviso = -1;
        while (!pronta) {
            try {
                ultimoAviso = tentar(ultimoAviso);
            } catch (Exception e) {
                System.out.println(">> Sincronização falhou (" + e.getMessage() + "); tento de novo.");
            }
            if (!pronta) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
            }
        }
    }

    // Uma tentativa. Devolve quantas réplicas viu (só para não repetir o mesmo aviso a cada segundo).
    private int tentar(int ultimoAviso) throws Exception {
        View view = canal.getView();
        RspList<long[]> respostas = despachante.callRemoteMethods(null, "minhaVersao", new Object[0], new Class<?>[0],
                RequestOptions.SYNC().timeout(5000));

        // 1) Alguém já está pronto? Então o banco está funcionando: copio dele (o 1º da view = coordenador, se ele estiver pronto).
        for (Address membro : view.getMembers()) {
            long[] r = respostas.getValue(membro);
            if (r != null && r[1] == 1) {
                copiarDe(membro, r[0], "o banco já estava funcionando");
                return ultimoAviso;
            }
        }

        // 2) Ninguém pronto: religar geral. Preciso do quórum para comparar as versões.
        int responderam = 0;
        Address maisAtual = null;
        long maiorVersao = -1;
        for (Address membro : view.getMembers()) {          // na ordem da view: no empate, fica o primeiro
            long[] r = respostas.getValue(membro);
            if (r == null) continue;
            responderam++;
            if (r[0] > maiorVersao) { maiorVersao = r[0]; maisAtual = membro; }
        }
        if (responderam < QUORUM) {
            if (responderam != ultimoAviso) {
                System.out.println(">> Aguardando quórum: " + responderam + " de " + QUORUM + " réplicas. Login bloqueado até lá.");
            }
            return responderam;
        }
        System.out.println(">> Quórum atingido (" + responderam + " réplicas). Versão mais atual: " + maiorVersao + " (" + maisAtual + ")");
        copiarDe(maisAtual, maiorVersao, "a mais atual do quórum");
        return responderam;
    }

    private void copiarDe(Address fonte, long versaoDaFonte, String motivo) throws Exception {
        if (fonte.equals(canal.getAddress())) {
            System.out.println(">> Pronta: versão " + minhaVersaoAtual.getAsLong() + " (a minha já era " + motivo + ").");
        } else {
            canal.getState(fonte, 10000);   // o JGroups deixa escolher DE QUEM pegar o estado
            System.out.println(">> Pronta: versão " + minhaVersaoAtual.getAsLong() + " (copiada de " + fonte + ", " + motivo + ").");
        }
        pronta = true;
        aoFicarPronta.run();
    }

    // Embrulha um serviço gRPC: enquanto a réplica não está pronta, todo pedido é recusado com esta mensagem.
    public ServerServiceDefinition soQuandoPronta(BindableService servico) {
        ServerInterceptor barreira = new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> chamada, Metadata cabecalho,
                                                               io.grpc.ServerCallHandler<Q, R> seguinte) {
                if (pronta) return seguinte.startCall(chamada, cabecalho);
                chamada.close(Status.UNAVAILABLE.withDescription("Banco iniciando: aguardando réplicas"), new Metadata());
                return new ServerCall.Listener<>() { };
            }
        };
        return ServerInterceptors.intercept(servico, barreira);
    }
}
