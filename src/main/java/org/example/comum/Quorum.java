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
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

// Passo 7: quórum ao religar. Usado pelo Dados e pelo Controle (o mesmo código nas duas camadas).
//
// A réplica liga "não pronta": não se registra no NameServer e recusa pedidos gRPC.
// - Se já existe réplica PRONTA no grupo (o banco estava funcionando): copia o estado dela (de preferência do coordenador).
// - Se NINGUÉM está pronto (religar geral): espera ter pelo menos QUORUM réplicas, compara as versões
//   e todas copiam da que tem a MAIOR versão (o estado mais atual). Empate: a que vem primeiro na view.
// Só então fica pronta. O quórum só vale para liberar no início: depois, se réplicas caírem, as que sobram continuam.
//
// Correção de 12/dez (item 20 de docs/duvidas-do-lab.md), usada pelo Dados: "maioria das cópias conhecidas".
// Cada réplica lembra (no disco) o MAIOR número de cópias que já esteve junto no grupo. A maioria é calculada
// sobre esse número, e não sobre quem está vivo agora: assim, numa partição, só UM lado pode ter a maioria.
// - Para ESCREVER, o Dados exige a maioria de cópias prontas (prontasNoGrupo).
// - Para RELIGAR, o quórum é essa mesma maioria (o maior número conhecido entre quem respondeu).
// Duas maiorias sempre têm alguém em comum: a escrita mais nova sempre está no grupo que religa.
public class Quorum {

    // -Dbanco.quorum=N força um quórum fixo ao religar (ex.: 1 para testar com uma cópia só).
    // Sem ele: Dados usa a maioria das cópias conhecidas; Controle usa 2, como antes.
    private static final Integer QUORUM_FIXO = Integer.getInteger("banco.quorum");
    private static final int QUORUM_PADRAO_SEM_TAMANHO = 2;

    private final JChannel canal;
    private final RpcDispatcher despachante;
    private final LongSupplier minhaVersaoAtual;   // de onde ler a versão desta réplica
    private final IntSupplier tamanhoConhecido;    // maior nº de cópias já vistas juntas (null = não usa: Controle)
    private final Runnable aoFicarPronta;          // o que fazer quando ficar pronta (salvar no disco, registrar no NameServer)
    private volatile boolean pronta = false;
    private final AtomicBoolean tentando = new AtomicBoolean(false);   // só um laço de tentativas por vez

    // Controle: quórum fixo (2, ou -Dbanco.quorum).
    public Quorum(JChannel canal, RpcDispatcher despachante, LongSupplier minhaVersaoAtual, Runnable aoFicarPronta) {
        this(canal, despachante, minhaVersaoAtual, null, aoFicarPronta);
    }

    // Dados: quórum = maioria das cópias conhecidas.
    public Quorum(JChannel canal, RpcDispatcher despachante, LongSupplier minhaVersaoAtual,
                  IntSupplier tamanhoConhecido, Runnable aoFicarPronta) {
        this.canal = canal;
        this.despachante = despachante;
        this.minhaVersaoAtual = minhaVersaoAtual;
        this.tamanhoConhecido = tamanhoConhecido;
        this.aoFicarPronta = aoFicarPronta;
    }

    public boolean pronta() { return pronta; }

    // Maioria de n cópias: 1 de 1, 2 de 2, 2 de 3, 3 de 4, 3 de 5...
    public static int maioria(int n) { return Math.max(n, 1) / 2 + 1; }

    // Resposta à pergunta "qual a sua versão, você já está pronta, e quantas cópias você conhece?"
    // (chamada pelo RpcDispatcher, pelo método minhaVersao() de cada servidor).
    // Um vetor simples: {versão, 1 se pronta / 0 se não, maior nº de cópias que já viu juntas}.
    public long[] minhaVersao() {
        int tamanho = tamanhoConhecido == null ? 0 : tamanhoConhecido.getAsInt();
        return new long[]{ minhaVersaoAtual.getAsLong(), pronta ? 1 : 0, tamanho };
    }

    // Quantas réplicas do grupo estão PRONTAS agora (inclusive esta). Pergunta a todas; quem não responde
    // em 2 s (caiu, ou está do outro lado de uma partição) não conta.
    public int prontasNoGrupo() throws Exception {
        RspList<long[]> respostas = despachante.callRemoteMethods(null, "minhaVersao", new Object[0], new Class<?>[0],
                RequestOptions.SYNC().timeout(2000));
        int prontas = 0;
        for (Address membro : canal.getView().getMembers()) {
            long[] r = respostas.getValue(membro);
            if (r != null && r[1] == 1) prontas++;
        }
        return prontas;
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
        int maiorTamanho = 0;                               // o maior nº de cópias que alguém aqui já viu juntas
        for (Address membro : view.getMembers()) {          // na ordem da view: no empate, fica o primeiro
            long[] r = respostas.getValue(membro);
            if (r == null) continue;
            responderam++;
            if (r[0] > maiorVersao) { maiorVersao = r[0]; maisAtual = membro; }
            if (r.length > 2) maiorTamanho = Math.max(maiorTamanho, (int) r[2]);
        }
        int quorum = quorumParaReligar(maiorTamanho);
        if (responderam < quorum) {
            if (responderam != ultimoAviso) {
                String deQuantas = tamanhoConhecido != null && QUORUM_FIXO == null
                        ? " (maioria de " + Math.max(maiorTamanho, 1) + " cópias conhecidas)" : "";
                System.out.println(">> Aguardando quórum: " + responderam + " de " + quorum + " réplicas" + deQuantas
                        + ". Login bloqueado até lá.");
            }
            return responderam;
        }
        System.out.println(">> Quórum atingido (" + responderam + " réplicas). Versão mais atual: " + maiorVersao + " (" + maisAtual + ")");
        copiarDe(maisAtual, maiorVersao, "a mais atual do quórum");
        return responderam;
    }

    private int quorumParaReligar(int maiorTamanho) {
        if (QUORUM_FIXO != null) return QUORUM_FIXO;
        if (tamanhoConhecido == null) return QUORUM_PADRAO_SEM_TAMANHO;
        return maioria(maiorTamanho);   // banco novo (ninguém conhece ninguém): maioria(1) = 1
    }

    // Partição consolidada (12/dez): chamado depois de um MERGE (os dois lados de uma partição se juntaram de novo).
    // Durante a partição só o lado com a maioria escreveu; o outro ficou parado numa versão MENOR.
    // Cada réplica pergunta a versão de todas: se a minha é menor que a maior, deixo de estar pronta
    // (recusa pedidos e não grava no disco) e copio o estado inteiro da mais atual. Quem já está na maior não faz nada.
    public void consolidarDepoisDoMerge() {
        if (!pronta) return;   // ainda esperando o quórum: o laço normal já vai copiar da mais atual
        try {
            RspList<long[]> respostas = despachante.callRemoteMethods(null, "minhaVersao", new Object[0], new Class<?>[0],
                    RequestOptions.SYNC().timeout(5000));
            long minha = minhaVersaoAtual.getAsLong();
            Address maisAtual = null;
            long maiorVersao = minha;
            for (Address membro : canal.getView().getMembers()) {
                long[] r = respostas.getValue(membro);
                if (r != null && r[1] == 1 && r[0] > maiorVersao) { maiorVersao = r[0]; maisAtual = membro; }
            }
            if (maisAtual == null) {
                System.out.println(">> Merge: minha versão (" + minha + ") já é a mais atual. Nada a copiar.");
                return;
            }
            System.out.println(">> Merge: eu estava no lado menor da partição (versão " + minha + "; a mais atual é "
                    + maiorVersao + "). Copiando o estado de " + maisAtual + "...");
            pronta = false;
            copiarDe(maisAtual, maiorVersao, "consolidação depois da partição");
        } catch (Exception e) {
            System.out.println(">> Merge: não consegui consolidar (" + e.getMessage() + "); tento pelo laço normal.");
            pronta = false;
            esperarFicarPronta();
        }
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
