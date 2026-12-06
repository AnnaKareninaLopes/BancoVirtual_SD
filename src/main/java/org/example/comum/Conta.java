package org.example.comum;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class Conta implements Serializable {

    public static final long SALDO_INICIAL = 100000;   // $1.000,00 em centavos

    private final String uid;          // identificador único (nunca muda)
    private final String nome;         // informação pessoal (não pode repetir)
    private final String senha;        // depois vira hash (classe Senha)
    private long saldoCentavos;
    private final List<Transacao> extrato = new ArrayList<>();

    // "quando" vem de fora: quem pediu a operação marca a hora UMA vez e manda para todas as réplicas.
    // Se cada réplica olhasse o próprio relógio, os extratos ficariam diferentes entre elas.
    public Conta(String uid, String nome, String senha, LocalDateTime quando) {
        this.uid = uid;
        this.nome = nome;
        this.senha = senha;
        this.saldoCentavos = SALDO_INICIAL;
        extrato.add(new Transacao(quando, "ABERTURA", SALDO_INICIAL, null));
    }

    // Tira dinheiro. Devolve false (e não mexe em nada) se não tiver saldo.
    public boolean debitar(long valor, String contaDestino, LocalDateTime quando) {
        if (valor <= 0 || valor > saldoCentavos) return false;
        saldoCentavos -= valor;
        extrato.add(new Transacao(quando, "ENVIADA", valor, contaDestino));
        return true;
    }

    // Coloca dinheiro.
    public void creditar(long valor, String contaOrigem, LocalDateTime quando) {
        saldoCentavos += valor;
        extrato.add(new Transacao(quando, "RECEBIDA", valor, contaOrigem));
    }

    public boolean senhaConfere(String tentativa) {
        return senha.equals(tentativa);
    }

    public String getUid()               { return uid; }
    public String getNome()              { return nome; }
    public long getSaldoCentavos()       { return saldoCentavos; }
    public List<Transacao> getExtrato()  { return extrato; }
}
