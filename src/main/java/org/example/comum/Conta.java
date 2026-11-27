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

    public Conta(String uid, String nome, String senha) {
        this.uid = uid;
        this.nome = nome;
        this.senha = senha;
        this.saldoCentavos = SALDO_INICIAL;
        extrato.add(new Transacao(LocalDateTime.now(), "ABERTURA", SALDO_INICIAL, null));
    }

    // Tira dinheiro. Devolve false (e não mexe em nada) se não tiver saldo.
    public boolean debitar(long valor, String contaDestino) {
        if (valor <= 0 || valor > saldoCentavos) return false;
        saldoCentavos -= valor;
        extrato.add(new Transacao(LocalDateTime.now(), "ENVIADA", valor, contaDestino));
        return true;
    }

    // Coloca dinheiro.
    public void creditar(long valor, String contaOrigem) {
        saldoCentavos += valor;
        extrato.add(new Transacao(LocalDateTime.now(), "RECEBIDA", valor, contaOrigem));
    }

    public boolean senhaConfere(String tentativa) {
        return senha.equals(tentativa);
    }

    public String getUid()               { return uid; }
    public String getNome()              { return nome; }
    public long getSaldoCentavos()       { return saldoCentavos; }
    public List<Transacao> getExtrato()  { return extrato; }
}