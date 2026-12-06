package org.example.comum;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.example.grpc.Endereco;
import org.example.grpc.Nome;
import org.example.grpc.NameServerGrpc;
import org.example.grpc.Registro;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

// Atalho para falar com o NameServer (registrar / buscar um nome), usado por todas as camadas.
// Onde está o NameServer: opção -Dnameserver=IP:porta (sem ela, usa localhost:50050).
public class NomesRpc {

    public static final int PORTA_PADRAO = 50050;

    public static String enderecoNameServer() {
        return System.getProperty("nameserver", "localhost:" + PORTA_PADRAO);
    }

    // Abre uma conexão gRPC com "IP:porta". usePlaintext = sem criptografia (TLS é o item opcional).
    public static ManagedChannel conectar(String endereco) {
        return ManagedChannelBuilder.forTarget(endereco).usePlaintext().build();
    }

    // bind / rebind: "o serviço <nome> está em <endereco>"
    public static void registrar(String nome, String endereco) {
        ManagedChannel conexao = conectar(enderecoNameServer());
        try {
            NameServerGrpc.newBlockingStub(conexao)
                    .withDeadlineAfter(3, TimeUnit.SECONDS)   // não espera para sempre se o NameServer não responder
                    .registrar(Registro.newBuilder().setNome(nome).setEndereco(endereco).build());
        } finally {
            conexao.shutdownNow();
        }
    }

    // IP deste computador na rede local, para quem NÃO está num canal JGroups (o Gateway) se registrar.
    // Ordem: -Dbanco.ip=... ; senão o -Djgroups.bind_addr, se for um IP ; senão o 1º IPv4 de rede local (192.168..., 10...).
    public static String meuIp() {
        String escolhido = System.getProperty("banco.ip");
        if (escolhido != null) return escolhido;
        String bind = System.getProperty("jgroups.bind_addr", "");
        if (bind.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) return bind;
        try {
            for (NetworkInterface placa : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!placa.isUp() || placa.isLoopback() || placa.isVirtual()) continue;
                for (InetAddress ip : Collections.list(placa.getInetAddresses())) {
                    if (ip instanceof Inet4Address && ip.isSiteLocalAddress()) return ip.getHostAddress();
                }
            }
        } catch (SocketException ignorada) { }
        return "127.0.0.1";   // sem rede: só funciona no mesmo PC
    }

    // lookup: devolve "IP:porta" do serviço, ou null se ninguém registrou esse nome.
    public static String buscar(String nome) {
        ManagedChannel conexao = conectar(enderecoNameServer());
        try {
            Endereco resp = NameServerGrpc.newBlockingStub(conexao)
                    .withDeadlineAfter(3, TimeUnit.SECONDS)
                    .buscar(Nome.newBuilder().setNome(nome).build());
            return resp.getEncontrado() ? resp.getEndereco() : null;
        } finally {
            conexao.shutdownNow();
        }
    }
}
