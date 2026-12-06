package org.example.comum;

import org.jgroups.Event;
import org.jgroups.JChannel;
import org.jgroups.View;
import org.jgroups.stack.IpAddress;

// "O coordenador de cada canal JGroups se registra no NameServer" (enunciado), e refaz o registro (rebind)
// quando o coordenador muda. Usado pelo Dados e pelo Controle, para não repetir este código.
public class RegistroNoNameServer {

    private final JChannel canal;
    private final String nomeServico;     // "Dados" ou "Controle"
    private final String meuEndereco;     // "IP:porta" do gRPC desta réplica
    private volatile Boolean ok;          // só para não repetir o mesmo aviso a cada 5 s

    public RegistroNoNameServer(JChannel canal, String nomeServico, int portaGrpc) {
        this.canal = canal;
        this.nomeServico = nomeServico;
        this.meuEndereco = ipDoCanal(canal) + ":" + portaGrpc;
        System.out.println(">> Porta gRPC: " + meuEndereco + "   (NameServer em " + NomesRpc.enderecoNameServer() + ")");
    }

    // O mesmo IP que o JGroups está usando (no laboratório: o IP da rede, não "localhost")
    public static String ipDoCanal(JChannel canal) {
        IpAddress fisico = (IpAddress) canal.down(new Event(Event.GET_PHYSICAL_ADDRESS, canal.getAddress()));
        return fisico.getIpAddress().getHostAddress();
    }

    public boolean souCoordenador() {
        View view = canal.getView();
        return view != null && canal.getAddress().equals(view.getCoord());   // coordenador = 1º da lista
    }

    // Começa a reconfirmar o registro a cada 5 s (roda "por fora", sem travar o programa).
    // Assim o registro volta sozinho se o NameServer for aberto depois ou reiniciado.
    public void iniciar() {
        Thread.startVirtualThread(() -> {
            while (true) {
                if (souCoordenador()) registrar();
                try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
            }
        });
    }

    // Chamar no viewAccepted: se o coordenador antigo caiu e agora sou eu, registro já (rebind), sem esperar os 5 s.
    public void mudouAView() {
        if (souCoordenador()) {
            System.out.println(">> Sou o coordenador do canal " + nomeServico + ".");
            Thread.startVirtualThread(this::registrar);   // fora da thread do JGroups
        }
    }

    private void registrar() {
        try {
            NomesRpc.registrar(nomeServico, meuEndereco);
            if (!Boolean.TRUE.equals(ok)) System.out.println(">> Registrado no NameServer: " + nomeServico + " -> " + meuEndereco);
            ok = true;
        } catch (Exception e) {
            if (!Boolean.FALSE.equals(ok)) System.out.println(">> NameServer não respondeu; tento de novo a cada 5 s.");
            ok = false;
        }
    }
}
