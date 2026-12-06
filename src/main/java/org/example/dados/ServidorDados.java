package org.example.dados;

import org.example.comum.Conta;
import org.example.comum.Transacao;
import org.jgroups.JChannel;
import org.jgroups.Receiver;
import org.jgroups.View;
import org.jgroups.blocks.RequestOptions;
import org.jgroups.blocks.RpcDispatcher;
import org.jgroups.util.RspList;

import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;

public class ServidorDados implements Receiver {

    private JChannel canal;
    private RpcDispatcher despachante;                            // chama métodos em TODAS as réplicas
    private final Map<String, Conta> contas = new HashMap<>();   // UID -> Conta
    private long versao = 0;   // quantas escritas esta réplica já aplicou (igual em todas, graças à ordem total)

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
        lerTeclado();
        canal.close();
    }

    // Pede ao coordenador (null) uma cópia de tudo, com limite de 10 s. Se eu sou o primeiro, não faz nada.
    private void sincronizaEstadoDaReplica() throws Exception {
        canal.getState(null, 10000);
    }

    // ---------- comandos de teste (depois quem chama é o Controle, via gRPC) ----------
    private void lerTeclado() {
        Scanner teclado = new Scanner(System.in);
        System.out.println("Comandos: criar <nome> <senha> | listar | extrato <nome>");
        System.out.println("          transferir <nomeOrigem> <reais> <nomeDestino> | montante | sair");
        while (true) {
            String[] p = teclado.nextLine().trim().split(" ");
            try {
                switch (p[0]) {
                    case "criar"      -> criarConta(p[1], p[2]);
                    case "listar"     -> listar();
                    case "extrato"    -> extrato(p[1]);
                    case "transferir" -> transferir(p[1], Long.parseLong(p[2]) * 100, p[3]);
                    case "montante"   -> mostrarMontante();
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

    // ---------- PEDIR uma escrita (quem recebeu o comando) ----------
    // Aqui só se prepara o pedido: sorteia o UID e marca a hora UMA vez. Quem executa são as réplicas.
    private void criarConta(String nome, String senha) throws Exception {
        String uid = UUID.randomUUID().toString();
        boolean ok = replicar("aplicarCriarConta",
                new Object[]  { uid, nome, senha, LocalDateTime.now() },
                new Class<?>[]{ String.class, String.class, String.class, LocalDateTime.class });
        System.out.println(ok ? "Conta criada: " + nome + " (UID " + uid + ")"
                              : "Já existe conta com o nome " + nome);
    }

    private void transferir(String nomeOrigem, long valor, String nomeDestino) throws Exception {
        String uidO = buscarUidPorNome(nomeOrigem);
        String uidD = buscarUidPorNome(nomeDestino);
        if (uidO == null || uidD == null) { System.out.println("Conta não encontrada."); return; }
        if (uidO.equals(uidD))            { System.out.println("Origem e destino iguais."); return; }

        boolean ok = replicar("aplicarTransferencia",
                new Object[]  { uidO, valor, uidD, LocalDateTime.now() },
                new Class<?>[]{ String.class, long.class, String.class, LocalDateTime.class });
        System.out.println(ok ? "Transferido " + formatar(valor) + " de " + nomeOrigem + " para " + nomeDestino
                              : "Saldo insuficiente.");
    }

    // Manda o pedido para TODAS as réplicas (inclusive esta) e espera todas responderem (SYNC).
    // Como todas aplicam na mesma ordem, todas respondem igual: basta olhar a primeira resposta.
    private boolean replicar(String metodo, Object[] argumentos, Class<?>[] tipos) throws Exception {
        RspList<Boolean> respostas = despachante.callRemoteMethods(
                null, metodo, argumentos, tipos, RequestOptions.SYNC().timeout(5000));
        return Boolean.TRUE.equals(respostas.getFirst());
    }

    // ---------- APLICAR uma escrita (rodam em TODAS as réplicas, na ordem do SEQUENCER) ----------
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

    // ---------- leituras (locais: cada réplica responde com o que tem) ----------
    private synchronized String buscarUidPorNome(String nome) {
        for (Conta c : contas.values()) {
            if (c.getNome().equalsIgnoreCase(nome)) return c.getUid();
        }
        return null;
    }

    private synchronized void listar() {
        System.out.println("  (versão " + versao + ")");
        for (Conta c : contas.values()) {
            System.out.println("  " + c.getNome() + " | " + formatar(c.getSaldoCentavos()) + " | " + c.getUid());
        }
    }

    private synchronized void extrato(String nome) {
        String uid = buscarUidPorNome(nome);
        if (uid == null) { System.out.println("Conta não encontrada."); return; }
        for (Transacao t : contas.get(uid).getExtrato()) {
            System.out.println("  " + t.quando() + " " + t.tipo() + " " + formatar(t.valorCentavos()));
        }
    }

    private synchronized void mostrarMontante() {
        long soma = 0;
        for (Conta c : contas.values()) soma += c.getSaldoCentavos();
        long esperado = contas.size() * Conta.SALDO_INICIAL;
        System.out.println("Montante: " + formatar(soma) + " (esperado " + formatar(esperado) + ") "
                + (soma == esperado ? "OK" : "ERRO!") + " | versão " + versao);
    }

    private static String formatar(long centavos) {
        return String.format("$%d,%02d", centavos / 100, centavos % 100);
    }

    // ---------- JGroups ----------
    @Override
    public void viewAccepted(View view) {
        System.out.println(">> Membros agora: " + view.getMembers());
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
