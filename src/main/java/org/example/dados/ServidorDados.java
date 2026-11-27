package org.example.dados;

import org.example.comum.Conta;
import org.example.comum.Transacao;
import org.jgroups.JChannel;
import org.jgroups.Receiver;
import org.jgroups.View;

import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;

public class ServidorDados implements Receiver {

    private JChannel canal;
    private final Map<String, Conta> contas = new HashMap<>();   // UID -> Conta

    public static void main(String[] args) throws Exception {
        new ServidorDados().iniciar();
    }

    private void iniciar() throws Exception {
        canal = new JChannel();
        canal.setReceiver(this);
        canal.connect("Dados");
        System.out.println(">> Eu sou: " + canal.getAddress());
        lerTeclado();
        canal.close();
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
            }
        }
    }

    // ---------- operações do banco ----------
    private void criarConta(String nome, String senha) {
        if (buscarUidPorNome(nome) != null) {
            System.out.println("Já existe conta com o nome " + nome);
            return;
        }
        String uid = UUID.randomUUID().toString();
        contas.put(uid, new Conta(uid, nome, senha));
        System.out.println("Conta criada: " + nome + " (UID " + uid + ")");
    }

    private String buscarUidPorNome(String nome) {
        for (Conta c : contas.values()) {
            if (c.getNome().equalsIgnoreCase(nome)) return c.getUid();
        }
        return null;
    }

    private void transferir(String nomeOrigem, long valor, String nomeDestino) {
        String uidO = buscarUidPorNome(nomeOrigem);
        String uidD = buscarUidPorNome(nomeDestino);
        if (uidO == null || uidD == null) { System.out.println("Conta não encontrada."); return; }
        if (uidO.equals(uidD))            { System.out.println("Origem e destino iguais."); return; }

        Conta origem = contas.get(uidO);
        Conta destino = contas.get(uidD);
        if (!origem.debitar(valor, uidD)) { System.out.println("Saldo insuficiente."); return; }
        destino.creditar(valor, uidO);
        System.out.println("Transferido " + formatar(valor) + " de " + nomeOrigem + " para " + nomeDestino);
    }

    private void listar() {
        for (Conta c : contas.values()) {
            System.out.println("  " + c.getNome() + " | " + formatar(c.getSaldoCentavos()) + " | " + c.getUid());
        }
    }

    private void extrato(String nome) {
        String uid = buscarUidPorNome(nome);
        if (uid == null) { System.out.println("Conta não encontrada."); return; }
        for (Transacao t : contas.get(uid).getExtrato()) {
            System.out.println("  " + t.quando() + " " + t.tipo() + " " + formatar(t.valorCentavos()));
        }
    }

    private void mostrarMontante() {
        long soma = 0;
        for (Conta c : contas.values()) soma += c.getSaldoCentavos();
        long esperado = contas.size() * Conta.SALDO_INICIAL;
        System.out.println("Montante: " + formatar(soma) + " (esperado " + formatar(esperado) + ") "
                + (soma == esperado ? "OK" : "ERRO!"));
    }

    private static String formatar(long centavos) {
        return String.format("$%d,%02d", centavos / 100, centavos % 100);
    }

    // ---------- JGroups ----------
    @Override
    public void viewAccepted(View view) {
        System.out.println(">> Membros agora: " + view.getMembers());
    }
}