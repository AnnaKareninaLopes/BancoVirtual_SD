package org.example.comum;

import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

// Passo 7: guarda o estado de uma réplica em arquivo binário (serialização Java), na pasta estado/.
// O que vai para o disco é o MESMO que vai no getState: cada servidor passa a função que escreve/lê o seu estado.
public final class Disco {

    private Disco() { }

    public interface Escritor { void escrever(ObjectOutputStream saida) throws Exception; }
    public interface Leitor   { void ler(ObjectInputStream entrada) throws Exception; }

    // estado/dados-1.bin, estado/controle-2.bin... O número vem de -Dbanco.replica=N (padrão 1).
    // Duas réplicas no mesmo PC precisam de números diferentes, senão uma escreve por cima da outra.
    public static Path arquivo(String camada) {
        return Path.of("estado", camada + "-" + Integer.getInteger("banco.replica", 1) + ".bin");
    }

    // Grava primeiro em "arquivo.tmp" e depois troca pelo nome certo (renomear é instantâneo).
    // Se o PC desligar no meio da gravação, quem fica pela metade é o .tmp; o arquivo antigo continua inteiro.
    public static void salvar(Path arquivo, Escritor escritor) throws Exception {
        Files.createDirectories(arquivo.getParent());
        Path temporario = arquivo.resolveSibling(arquivo.getFileName() + ".tmp");
        try (OutputStream arq = Files.newOutputStream(temporario);
             ObjectOutputStream saida = new ObjectOutputStream(arq)) {
            escritor.escrever(saida);
        }
        try {
            Files.move(temporario, arquivo, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {   // sistema de arquivos sem troca atômica: troca comum
            Files.move(temporario, arquivo, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // Devolve false se o arquivo não existe (primeira vez desta réplica).
    public static boolean ler(Path arquivo, Leitor leitor) throws Exception {
        if (!Files.exists(arquivo)) return false;
        try (ObjectInputStream entrada = new ObjectInputStream(Files.newInputStream(arquivo))) {
            leitor.ler(entrada);
        }
        return true;
    }
}
