package org.example.comum;

import java.io.Serializable;
import java.time.LocalDateTime;

// Uma linha do extrato. "record" = classe só de dados, que não muda depois de criada.
public record Transacao(
        LocalDateTime quando,     // data e hora
        String tipo,              // "ABERTURA", "ENVIADA" ou "RECEBIDA"
        long valorCentavos,       // valor em centavos (100000 = $1.000,00)
        String outraConta         // UID da outra conta (null na abertura)
) implements Serializable {
}