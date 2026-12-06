package org.example.dados;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import org.example.comum.Conta;
import org.example.comum.NomesRpc;
import org.example.comum.Transacao;
import org.example.grpc.RespostaMontante;
import org.jgroups.Event;
import org.jgroups.JChannel;
import org.jgroups.Receiver;
import org.jgroups.View;
import org.jgroups.blocks.RequestOptions;
import org.jgroups.blocks.RpcDispatcher;
import org.jgroups.stack.IpAddress;
import org.jgroups.util.RspList;

import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;

public class ServidorDados implements Receiver {

    private JChannel canal;
    private RpcDispatcher despachante;                            // chama métodos em TODAS as réplicas
    private final Map<String, Conta> contas = new HashMap<>();   // UID -> Conta
    private long versao = 0;   // quantas escritas esta réplica já aplicou (igual em todas, graças à ordem total)

    private Server servidorGrpc;         // a "porta" gRPC desta réplica (o Controle chama por aqui)
    private String meuEnderecoGrpc;      // "IP:porta" que vai para o NameServer
    private volatile Boolean nameServerOk;   // só para não repetir o mesmo aviso a cada 5 s

    public static void main(String[] args) throws Exception {
        new ServidorDados().iniciar();
    }

    private void iniciar() throws Exception {
        canal = new JChannel("jgroups-banco.xml");      // nossa pilha, com SEQUENCER
        despachante = new RpcDispatcher(canal, this);   // "this": os métodos aplicar* estão nesta classe
        despachante.setReceiver(this);                  // viewAccepted, getState e setState continuam aqui
        canal.connect("Dados");
        System.out.println(">> Eu sou: " + canal.getAddress());
        sincronizaEstadoDaReplica();

        iniciarGrpc();
        Thread.startVirtualThread(this::manterRegistro);   // roda "por fora", sem travar o teclado

        lerTeclado();
        servidorGrpc.shutdownNow();
        canal.close();
        System.exit(0);
    }

    // Pede ao coordenador (null) uma cópia de tudo, com limite de 10 s. Se eu sou o primeiro, não faz nada.
    private void sincronizaEstadoDaReplica() throws Exception {
        canal.getState(null, 10000);
    }

    // ---------- gRPC + NameServer ----------
    // TODA réplica abre a sua porta (qualquer uma pode virar coordenadora), mas só o coordenador se registra.
    private void iniciarGrpc() throws Exception {
        servidorGrpc = ServerBuilder.forPort(0)        // 0 = o sistema escolhe uma porta livre
                .addService(new DadosServiceImpl(this))
                .build().start();
        meuEnderecoGrpc = meuIp() + ":" + servidorGrpc.getPort();
        System.out.println(">> Porta gRPC: " + meuEnderecoGrpc + "   (NameServer em " + NomesRpc.enderecoNameServer() + ")");
    }

    // O mesmo IP que o JGroups está usando (no laboratório: o IP da rede, não "localhost")
    private String meuIp() {
        IpAddress fisico = (IpAddress) canal.down(new Event(Event.GET_PHYSICAL_ADDRESS, canal.getAddress()));
        return fisico.getIpAddress().getHostAddress();
    }

    private boolean souCoordenador() {
        View view = canal.getView();
        return view != null && canal.getAddress().equals(view.getCoord());   // coordenador = 1º da lista
    }

    // A cada 5 s, se eu sou o coordenador, reconfirmo "Dados -> meu endereço" no NameServer.
    // Assim o registro volta sozinho se o NameServer for aberto depois ou reiniciado.
    private void manterRegistro() {
        while (true) {
            if (souCoordenador()) registrarNoNameServer();
            try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
        }
    }

    private void registrarNoNameServer() {
        try {
            NomesRpc.registrar("Dados", meuEnderecoGrpc);
            if (!Boolean.TRUE.equals(nameServerOk)) System.out.println(">> Registrado no NameServer: Dados -> " + meuEnderecoGrpc);
            nameServerOk = true;
        } catch (Exception e) {
            if (!Boolean.FALSE.equals(nameServerOk)) System.out.println(">> NameServer não respondeu; tento de novo a cada 5 s.");
            nameServerOk = false;
        }
    }

    // ---------- comandos de teste pelo teclado (o de verdade vem do Controle, via gRPC) ----------
    private void lerTeclado() {
        Scanner teclado = new Scanner(System.in);
        System.out.println("Comandos: criar <nome> <senha> | listar | extrato <nome>");
        System.out.println("          transferir <nomeOrigem> <reais> <nomeDestino> | montante | sair");
        while (true) {
            String[] p = teclado.nextLine().trim().split(" ");
            try {
                switch (p[0]) {
                    case "criar"      -> comandoCriar(p[1], p[2]);
                    case "listar"     -> listar();
                    case "extrato"    -> comandoExtrato(p[1]);
                    case "transferir" -> comandoTransferir(p[1], Long.parseLong(p[2]) * 100, p[3]);
                    case "montante"   -> comandoMontante();
                    case "sair"       -> { return; }
                    default           -> System.out.println("Comando desconhecido.");
                }
            } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
                System.out.println("Comando incompleto ou valor inválido.");
            } catch (Exception e) {
                System.out.println("Erro ao falar com as réplicas: " + e.getMessage());
            }
        }
    }

    private void comandoCriar(String nome, String senha) throws Exception {
        String uid = criarConta(nome, senha);
        System.out.println(uid != null ? "Conta criada: " + nome + " (UID " + uid + ")"
                                       : "Já existe conta com o nome " + nome);
    }

    private void comandoTransferir(String nomeOrigem, long valor, String nomeDestino) throws Exception {
        String erro = transferir(buscarUidPorNome(nomeOrigem), valor, buscarUidPorNome(nomeDestino));
        System.out.println(erro == null ? "Transferido " + formatar(valor) + " de " + nomeOrigem + " para " + nomeDestino
                                        : erro);
    }

    private void comandoExtrato(String nome) {
        List<Transacao> linhas = extrato(buscarUidPorNome(nome));
        if (linhas == null) { System.out.println("Conta não encontrada."); return; }
        for (Transacao t : linhas) {
            System.out.println("  " + t.quando() + " " + t.tipo() + " " + formatar(t.valorCentavos()));
        }
    }

    private void comandoMontante() {
        RespostaMontante m = montante();
        System.out.println("Montante: " + formatar(m.getSomaCentavos()) + " (esperado " + formatar(m.getEsperadoCentavos())
                + ") " + (m.getSomaCentavos() == m.getEsperadoCentavos() ? "OK" : "ERRO!") + " | versão " + m.getVersao());
    }

    // ---------- ESCRITAS: pedir (quem recebeu o pedido, pelo teclado ou pelo gRPC) ----------
    // Aqui só se prepara o pedido: sorteia o UID e marca a hora UMA vez. Quem executa são as réplicas.

    // Devolve o UID da conta nova, ou null se o nome já existe.
    public String criarConta(String nome, String senha) throws Exception {
        String uid = UUID.randomUUID().toString();
        boolean ok = replicar("aplicarCriarConta",
                new Object[]  { uid, nome, senha, LocalDateTime.now() },
                new Class<?>[]{ String.class, String.class, String.class, LocalDateTime.class });
        return ok ? uid : null;
    }

    // Devolve null se deu certo, ou o motivo de não ter dado.
    public String transferir(String uidOrigem, long valor, String uidDestino) throws Exception {
        if (uidOrigem == null || uidDestino == null) return "Conta não encontrada.";
        if (uidOrigem.equals(uidDestino))            return "Origem e destino iguais.";
        if (valor <= 0)                              return "Valor inválido.";
        boolean ok = replicar("aplicarTransferencia",
                new Object[]  { uidOrigem, valor, uidDestino, LocalDateTime.now() },
                new Class<?>[]{ String.class, long.class, String.class, LocalDateTime.class });
        return ok ? null : "Saldo insuficiente.";
    }

    // Manda o pedido para TODAS as réplicas (inclusive esta) e espera todas responderem (SYNC).
    // Como todas aplicam na mesma ordem, todas respondem igual: basta olhar a primeira resposta.
    private boolean replicar(String metodo, Object[] argumentos, Class<?>[] tipos) throws Exception {
        RspList<Boolean> respostas = despachante.callRemoteMethods(
                null, metodo, argumentos, tipos, RequestOptions.SYNC().timeout(5000));
        return Boolean.TRUE.equals(respostas.getFirst());
    }

    // ---------- ESCRITAS: aplicar (rodam em TODAS as réplicas, na ordem do SEQUENCER) ----------
    // As conferências ficam AQUI dentro, para todas as réplicas decidirem igual.
    public synchronized boolean aplicarCriarConta(String uid, String nome, String senha, LocalDateTime quando) {
        if (buscarUidPorNome(nome) != null) return false;   // nome repetido: todas recusam
        contas.put(uid, new Conta(uid, nome, senha, quando));
        versao++;
        return true;
    }

    public synchronized boolean aplicarTransferencia(String uidOrigem, long valor, String uidDestino,
                                                     LocalDateTime quando) {
        Conta origem = contas.get(uidOrigem);
        Conta destino = contas.get(uidDestino);
        if (origem == null || destino == null) return false;
        if (!origem.debitar(valor, uidDestino, quando)) return false;   // sem saldo: todas recusam
        destino.creditar(valor, uidOrigem, quando);
        versao++;
        return true;
    }

    // ---------- LEITURAS (locais: cada réplica responde com o que tem) ----------
    public synchronized String buscarUidPorNome(String nome) {
        for (Conta c : contas.values()) {
            if (c.getNome().equalsIgnoreCase(nome)) return c.getUid();
        }
        return null;
    }

    public synchronized boolean conferirSenha(String uid, String senha) {
        Conta c = contas.get(uid);
        return c != null && c.senhaConfere(senha);
    }

    public synchronized Long saldo(String uid) {           // null = conta não existe
        Conta c = contas.get(uid);
        return c == null ? null : c.getSaldoCentavos();
    }

    public synchronized List<Transacao> extrato(String uid) {   // null = conta não existe
        Conta c = contas.get(uid);
        return c == null ? null : new ArrayList<>(c.getExtrato());   // cópia: quem recebe não mexe na original
    }

    public synchronized RespostaMontante montante() {
        long soma = 0;
        for (Conta c : contas.values()) soma += c.getSaldoCentavos();
        return RespostaMontante.newBuilder()
                .setSomaCentavos(soma)
                .setEsperadoCentavos(contas.size() * Conta.SALDO_INICIAL)
                .setQuantidadeContas(contas.size())
                .setVersao(versao)
                .build();
    }

    private synchronized void listar() {
        System.out.println("  (versão " + versao + ")");
        for (Conta c : contas.values()) {
            System.out.println("  " + c.getNome() + " | " + formatar(c.getSaldoCentavos()) + " | " + c.getUid());
        }
    }

    private static String formatar(long centavos) {
        return String.format("$%d,%02d", centavos / 100, centavos % 100);
    }

    // ---------- JGroups ----------
    @Override
    public void viewAccepted(View view) {
        System.out.println(">> Membros agora: " + view.getMembers());
        // Rebind: se o coordenador antigo caiu e agora sou eu, me registro já (sem esperar os 5 s).
        if (meuEnderecoGrpc != null && souCoordenador()) {
            System.out.println(">> Sou o coordenador do canal Dados.");
            Thread.startVirtualThread(this::registrarNoNameServer);   // fora da thread do JGroups
        }
    }

    // No coordenador: escreve tudo o que tem para a réplica que está entrando.
    @Override
    public synchronized void getState(OutputStream saida) throws Exception {
        ObjectOutputStream out = new ObjectOutputStream(saida);
        out.writeObject(new HashMap<>(contas));
        out.writeLong(versao);
        out.flush();
    }

    // Na réplica que está entrando: lê o que o coordenador mandou e substitui o que tinha.
    @Override
    @SuppressWarnings("unchecked")
    public void setState(InputStream entrada) throws Exception {
        ObjectInputStream in = new ObjectInputStream(entrada);
        Map<String, Conta> recebidas = (Map<String, Conta>) in.readObject();
        long versaoRecebida = in.readLong();
        synchronized (this) {
            contas.clear();
            contas.putAll(recebidas);
            versao = versaoRecebida;
        }
        System.out.println(">> Estado recebido: " + contas.size() + " conta(s), versão " + versao);
    }
}
