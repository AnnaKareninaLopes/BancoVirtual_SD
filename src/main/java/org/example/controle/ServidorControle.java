package org.example.controle;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.StatusRuntimeException;
import org.example.comum.Disco;
import org.example.comum.NomesRpc;
import org.example.comum.Quorum;
import org.example.comum.RegistroNoNameServer;
import org.example.grpc.DadosGrpc;
import org.example.grpc.IdPedido;
import org.example.grpc.LinhaExtrato;
import org.example.grpc.Nome;
import org.example.grpc.PedidoCriarConta;
import org.example.grpc.PedidoSenha;
import org.example.grpc.PedidoTransferencia;
import org.example.grpc.RespostaExtrato;
import org.example.grpc.RespostaLogin;
import org.example.grpc.RespostaMontante;
import org.example.grpc.RespostaSaldo;
import org.example.grpc.Resultado;
import org.example.grpc.Uid;
import org.example.grpc.Vazio;
import org.jgroups.Address;
import org.jgroups.JChannel;
import org.jgroups.Message;
import org.jgroups.Receiver;
import org.jgroups.View;
import org.jgroups.blocks.RequestOptions;
import org.jgroups.blocks.RpcDispatcher;
import org.jgroups.blocks.locking.LockService;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.function.Function;

// Camada de CONTROLE: decide se PODE (sessão, senha, saldo, trava) e pede ao Dados para fazer.
// Canal JGroups "Controle": as réplicas compartilham as sessões (clientes online) e o lock das contas.
public class ServidorControle implements Receiver {

    private static final int ESPERA_TRAVA_SEGUNDOS = 30;   // quanto tempo esperar por uma conta travada
    // "Câmera lenta" para a apresentação: -Dbanco.demora=5 segura as travas por 5 s em cada transferência.
    private static final long DEMORA_SEGUNDOS = Long.getLong("banco.demora", 0);
    private static final Path ARQUIVO = Disco.arquivo("controle");   // estado/controle-N.bin (-Dbanco.replica=N)

    private JChannel canal;
    private RpcDispatcher despachante;     // replica as sessões em todas as réplicas
    private LockService travas;            // lock distribuído (CENTRAL_LOCK2 no XML)
    private final Map<String, String> sessoes = new HashMap<>();   // token -> UID (clientes online)
    private long versao = 0;               // passo 7: quantos logins/logouts já aplicados (compara quem está mais atual)
    private Quorum quorum;                 // passo 7: só fica pronta depois do quórum ao religar

    private Server servidorGrpc;
    private RegistroNoNameServer registro;
    private ManagedChannel conexaoDados;   // conexão gRPC com o coordenador do Dados (guardada para reusar)

    private String tokenTeclado;           // sessão dos comandos de teste digitados nesta réplica
    private int contadorTransferencias = 0;   // rodízio do balanceamento (só o coordenador usa)
    private Object[] ultimaTransferencia;     // teclado: {idPedido, uidOrigem, uidDestino, valor, nomeDestino}

    public static void main(String[] args) throws Exception {
        new ServidorControle().iniciar();
    }

    private void iniciar() throws Exception {
        lerDoDisco();                        // passo 7: as sessões de antes de desligar
        String xmlControle = System.getProperty("banco.xml.controle", "jgroups-controle.xml");
        canal = new JChannel(xmlControle);   // usa UDP por padrão; aceita XML TCP se multicast for bloqueado
        despachante = new RpcDispatcher(canal, this);
        despachante.setReceiver(this);
        travas = new LockService(canal);
        quorum = new Quorum(canal, despachante, this::versaoAtual, this::ficouPronta);
        canal.connect("Controle");
        System.out.println(">> Eu sou: " + canal.getAddress() + " | arquivo " + ARQUIVO);

        servidorGrpc = ServerBuilder.forPort(0)
                .addService(quorum.soQuandoPronta(new ControleServiceImpl(this)))   // recusa até ficar pronta
                .build().start();
        registro = new RegistroNoNameServer(canal, "Controle", servidorGrpc.getPort(), () -> quorum.pronta());
        registro.iniciar();
        Thread.startVirtualThread(this::sincronizaEstadoDaReplica);

        lerTeclado();
        servidorGrpc.shutdownNow();
        canal.close();
        System.exit(0);
    }

    // Passo 7: espera o quórum, compara as versões e copia o estado mais atual (ver comum/Quorum).
    private void sincronizaEstadoDaReplica() {
        quorum.esperarFicarPronta();
    }

    private void ficouPronta() {
        salvarNoDisco();
        if (registro != null) registro.mudouAView();   // registra "Controle" no NameServer, se eu for o coordenador
    }

    // Respondido a quem pergunta pelo RpcDispatcher, durante o quórum: {versão, pronta?}
    public long[] minhaVersao() { return quorum.minhaVersao(); }

    private synchronized long versaoAtual() { return versao; }

    private void lerDoDisco() {
        try {
            if (Disco.ler(ARQUIVO, this::lerEstado)) {
                System.out.println(">> Lido do disco: " + sessoes.size() + " sessão(ões), versão " + versao);
            } else {
                System.out.println(">> Nada no disco (" + ARQUIVO + "): começo vazia, versão 0");
            }
        } catch (Exception e) {
            System.out.println(">> Não consegui ler " + ARQUIVO + " (" + e.getMessage() + "): começo vazia, versão 0");
        }
    }

    // Grava tudo depois de cada login/logout (só quando pronta, como no Dados).
    private synchronized void salvarNoDisco() {
        if (!quorum.pronta()) return;
        try {
            Disco.salvar(ARQUIVO, this::escreverEstado);
        } catch (Exception e) {
            System.out.println("!! Não consegui gravar " + ARQUIVO + ": " + e.getMessage());
        }
    }

    // =====================================================================
    // Falar com o Dados (gRPC), achando o coordenador dele pelo NameServer
    // =====================================================================
    // "chamada" é a função gRPC a executar (ex.: d -> d.saldo(...)).
    // Se o Dados que conhecíamos caiu, buscamos o endereço de novo no NameServer (rebind) e tentamos mais uma vez.
    private <T> T chamarDados(Function<DadosGrpc.DadosBlockingStub, T> chamada) {
        try {
            return chamada.apply(stubDados());
        } catch (StatusRuntimeException primeiraFalha) {
            esquecerDados();
            return chamada.apply(stubDados());   // se falhar de novo, o erro sobe para quem chamou
        }
    }

    private synchronized DadosGrpc.DadosBlockingStub stubDados() {
        if (conexaoDados == null) {
            String endereco = NomesRpc.buscar("Dados");
            if (endereco == null) throw new IllegalStateException("Dados não está registrado no NameServer.");
            conexaoDados = NomesRpc.conectar(endereco);
        }
        return DadosGrpc.newBlockingStub(conexaoDados).withDeadlineAfter(10, TimeUnit.SECONDS);
    }

    private synchronized void esquecerDados() {
        if (conexaoDados != null) conexaoDados.shutdownNow();
        conexaoDados = null;
    }

    // =====================================================================
    // Operações do banco (chamadas pelo gRPC ou pelo teclado)
    // =====================================================================
    public Resultado abrirConta(String nome, String senha) {
        if (nome.isBlank() || senha.isBlank()) return falha("Nome e senha são obrigatórios.");
        return chamarDados(d -> d.criarConta(PedidoCriarConta.newBuilder().setNome(nome).setSenha(senha).build()));
    }

    // identificador = UID ou nome. Se a senha confere, cria uma sessão (token) em TODAS as réplicas do Controle.
    public RespostaLogin login(String identificador, String senha) throws Exception {
        String uid = identificador;
        String nome = "";
        Resultado porNome = chamarDados(d -> d.buscarUid(Nome.newBuilder().setNome(identificador).build()));
        if (porNome.getOk()) { uid = porNome.getUid(); nome = identificador; }   // digitou o nome: troca pelo UID

        final String uidFinal = uid;
        Resultado senhaOk = chamarDados(d -> d.conferirSenha(
                PedidoSenha.newBuilder().setUid(uidFinal).setSenha(senha).build()));
        if (!senhaOk.getOk()) return RespostaLogin.newBuilder().setOk(false).setMensagem("Identificador ou senha inválidos.").build();

        String token = UUID.randomUUID().toString();
        replicar("aplicarLogin", new Object[]{ token, uid }, new Class<?>[]{ String.class, String.class });
        return RespostaLogin.newBuilder().setOk(true).setToken(token).setUid(uid).setNome(nome).build();
    }

    public Resultado logout(String token) throws Exception {
        if (uidDaSessao(token) == null) return falha("Sessão inválida.");
        replicar("aplicarLogout", new Object[]{ token }, new Class<?>[]{ String.class });
        return ok();
    }

    public Resultado buscarPorNome(String nome) {
        return chamarDados(d -> d.buscarUid(Nome.newBuilder().setNome(nome).build()));
    }

    public RespostaSaldo saldo(String token) {
        String uid = uidDaSessao(token);
        if (uid == null) return RespostaSaldo.newBuilder().setOk(false).build();
        return chamarDados(d -> d.saldo(Uid.newBuilder().setUid(uid).build()));
    }

    public RespostaExtrato extrato(String token) {
        String uid = uidDaSessao(token);
        if (uid == null) return RespostaExtrato.newBuilder().setOk(false).build();
        return chamarDados(d -> d.extrato(Uid.newBuilder().setUid(uid).build()));
    }

    public RespostaMontante montante() {
        return chamarDados(d -> d.montante(Vazio.getDefaultInstance()));
    }

    // Pedido de transferência que chega pelo gRPC (do Gateway) ao COORDENADOR.
    // Balanceamento (DICA do enunciado): o coordenador sorteia, em rodízio, uma réplica do Controle para
    // executar; espera o resultado e ELE MESMO responde ao cliente.
    // idPedido: número único do pedido (vem do cliente). Se vier vazio, criamos um aqui.
    public Resultado transferir(String token, String uidDestino, long valor, String idPedido) throws Exception {
        String uidOrigem = uidDaSessao(token);
        if (uidOrigem == null) return falha("Sessão inválida: faça login.");
        String id = (idPedido == null || idPedido.isBlank()) ? UUID.randomUUID().toString() : idPedido;

        List<Address> membros = canal.getView().getMembers();
        Address escolhido;
        int numero;
        synchronized (this) {
            numero = ++contadorTransferencias;
            escolhido = membros.get(numero % membros.size());
        }
        if (escolhido.equals(canal.getAddress())) {
            System.out.println("[balanceamento] transferência #" + numero + " executada aqui mesmo (coordenador)");
            return executarTransferencia(id, uidOrigem, uidDestino, valor).comoResultado();
        }
        System.out.println("[balanceamento] transferência #" + numero + " repassada para " + escolhido);
        try {
            // OOB = "fora da fila": a réplica escolhida pode ficar esperando uma trava, e quem concede a trava
            // é o coordenador, pelo mesmo canal. Fora da fila, o pedido não bloqueia a chegada da "trava concedida".
            Desfecho d = despachante.callRemoteMethod(escolhido, "executarTransferencia",
                    new Object[]  { id, uidOrigem, uidDestino, valor },
                    new Class<?>[]{ String.class, String.class, String.class, long.class },
                    RequestOptions.SYNC().timeout((ESPERA_TRAVA_SEGUNDOS * 2 + DEMORA_SEGUNDOS + 15) * 1000L)
                                  .flags(Message.Flag.OOB));
            return d.comoResultado();
        } catch (Exception replicaFalhou) {
            // A réplica escolhida caiu (ou não respondeu). Talvez ela tenha chegado a transferir, talvez não.
            // Executamos aqui com o MESMO número: se já tinha sido feita, o Dados reconhece e não repete.
            System.out.println("[balanceamento] " + escolhido + " não respondeu (" + replicaFalhou.getClass().getSimpleName()
                    + "); executo aqui o mesmo pedido " + id);
            return executarTransferencia(id, uidOrigem, uidDestino, valor).comoResultado();
        }
    }

    // Resultado de uma transferência (ok + mensagem). Serializable: viaja de volta pelo RpcDispatcher.
    public record Desfecho(boolean ok, String mensagem) implements Serializable {
        static Desfecho erro(String motivo) { return new Desfecho(false, motivo); }
        Resultado comoResultado() {
            return Resultado.newBuilder().setOk(ok).setMensagem(mensagem == null ? "" : mensagem).build();
        }
    }

    // realizaTransferencia: roda na réplica escolhida (ou no teclado de qualquer réplica).
    // Trava as DUAS contas (sempre na ordem do UID), confere se o pedido é repetido, confere o saldo,
    // pede ao Dados, destrava. É public porque o coordenador chama pelo RpcDispatcher.
    public Desfecho executarTransferencia(String idPedido, String uidOrigem, String uidDestino, long valor)
            throws InterruptedException {
        if (uidOrigem.equals(uidDestino)) return mostrar("pedido " + idPedido, Desfecho.erro("Não é possível transferir para a própria conta."));
        if (valor <= 0)                   return mostrar("pedido " + idPedido, Desfecho.erro("Valor inválido."));
        RespostaSaldo contaO = chamarDados(d -> d.saldo(Uid.newBuilder().setUid(uidOrigem).build()));
        RespostaSaldo contaD = chamarDados(d -> d.saldo(Uid.newBuilder().setUid(uidDestino).build()));
        if (!contaO.getOk() || !contaD.getOk()) return mostrar("pedido " + idPedido, Desfecho.erro("Conta não encontrada."));
        String quem = contaO.getNome() + " -> " + contaD.getNome() + " (" + formatar(valor) + ")";
        return mostrar(quem, transferirComTravas(idPedido, uidOrigem, uidDestino, valor, contaO, contaD, quem));
    }

    // Escreve na tela desta réplica o resultado da transferência (antes, só o Cliente sabia se tinha dado certo).
    private static Desfecho mostrar(String quem, Desfecho d) {
        String resultado = !d.ok()                 ? "RECUSADA (" + d.mensagem() + ")"
                         : d.mensagem().isEmpty()  ? "FEITA"
                         :                           "já tinha sido feita (pedido repetido; não fiz de novo)";
        System.out.println("[transferência] " + quem + ": " + resultado);
        return d;
    }

    // A parte com as travas: trava as duas contas, confere pedido repetido e saldo, pede ao Dados, destrava.
    private Desfecho transferirComTravas(String idPedido, String uidOrigem, String uidDestino, long valor,
                                         RespostaSaldo contaO, RespostaSaldo contaD, String quem)
            throws InterruptedException {
        // Ordem fixa (menor UID primeiro): duas transferências cruzadas (Ana->Bia e Bia->Ana)
        // tentam travar a MESMA conta primeiro. Uma espera a outra, e não acontece deadlock.
        boolean origemPrimeiro = uidOrigem.compareTo(uidDestino) < 0;
        Lock trava1 = travas.getLock(origemPrimeiro ? uidOrigem : uidDestino);
        Lock trava2 = travas.getLock(origemPrimeiro ? uidDestino : uidOrigem);
        String nomes = origemPrimeiro ? contaO.getNome() + " e " + contaD.getNome()
                                      : contaD.getNome() + " e " + contaO.getNome();

        System.out.println("[lock] " + quem + ": esperando travas de " + nomes + "...");
        if (!trava1.tryLock(ESPERA_TRAVA_SEGUNDOS, TimeUnit.SECONDS)) return Desfecho.erro("Conta ocupada; tente de novo.");
        try {
            if (!trava2.tryLock(ESPERA_TRAVA_SEGUNDOS, TimeUnit.SECONDS)) return Desfecho.erro("Conta ocupada; tente de novo.");
            try {
                // --- seção crítica: só um servidor por vez chega aqui com estas duas contas ---
                System.out.println("[lock] " + quem + ": travei " + nomes);
                if (DEMORA_SEGUNDOS > 0) {
                    System.out.println("[lock] (demora de " + DEMORA_SEGUNDOS + " s para a demonstração)");
                    Thread.sleep(DEMORA_SEGUNDOS * 1000);
                }
                // 1º: esse pedido já foi feito? (reenvio). Tem que ser ANTES do saldo: senão o reenvio de uma
                // transferência que deu certo poderia responder "saldo insuficiente" (o dinheiro já saiu).
                Resultado jaFeito = chamarDados(d -> d.pedidoJaFeito(IdPedido.newBuilder().setIdPedido(idPedido).build()));
                if (jaFeito.getOk()) {
                    System.out.println("[pedido repetido] " + quem + ": pedido " + idPedido + " já tinha sido feito; não repito.");
                    return new Desfecho(true, "Pedido repetido: essa transferência já tinha sido feita (não foi feita de novo).");
                }
                RespostaSaldo saldo = chamarDados(d -> d.saldo(Uid.newBuilder().setUid(uidOrigem).build()));
                if (saldo.getSaldoCentavos() < valor) return Desfecho.erro("Saldo insuficiente.");
                Resultado r = chamarDados(d -> d.transferir(PedidoTransferencia.newBuilder().setIdPedido(idPedido)
                        .setUidOrigem(uidOrigem).setValorCentavos(valor).setUidDestino(uidDestino).build()));
                return r.getOk() ? new Desfecho(true, "") : Desfecho.erro(r.getMensagem());
            } finally {
                trava2.unlock();   // finally: destrava SEMPRE, mesmo se der erro no meio
            }
        } finally {
            trava1.unlock();
            System.out.println("[lock] " + quem + ": destravei " + nomes);
        }
    }

    // =====================================================================
    // Sessões (clientes online): replicadas em todas as réplicas do Controle
    // =====================================================================
    private void replicar(String metodo, Object[] argumentos, Class<?>[] tipos) throws Exception {
        despachante.callRemoteMethods(null, metodo, argumentos, tipos, RequestOptions.SYNC().timeout(5000));
    }

    public synchronized void aplicarLogin(String token, String uid)  { sessoes.put(token, uid); versao++; salvarNoDisco(); }
    public synchronized void aplicarLogout(String token)             { sessoes.remove(token); versao++; salvarNoDisco(); }
    private synchronized String uidDaSessao(String token)            { return sessoes.get(token); }

    private static Resultado ok()                { return Resultado.newBuilder().setOk(true).build(); }
    private static Resultado falha(String motivo) { return Resultado.newBuilder().setOk(false).setMensagem(motivo).build(); }

    // =====================================================================
    // Comandos de teste pelo teclado (o de verdade vem do Gateway, via gRPC)
    // =====================================================================
    private void lerTeclado() {
        Scanner teclado = new Scanner(System.in);
        System.out.println("Comandos: abrir <nome> <senha> | login <nome ou UID> <senha> | logout | saldo | extrato");
        System.out.println("          buscar <nome> | transferir <nomeDestino> <reais> | montante");
        System.out.println("          repetir (reenvia a última transferência com o MESMO número de pedido)");
        System.out.println("          travar <nome> <segundos> (segura a trava da conta, para testar o lock) | sair");
        while (true) {
            String[] p = teclado.nextLine().trim().split(" ");
            if (!quorum.pronta() && !p[0].equals("sair")) { System.out.println("Réplica ainda não está pronta (aguardando quórum)."); continue; }
            try {
                switch (p[0]) {
                    case "abrir"      -> mostrar(abrirConta(p[1], p[2]));
                    case "login"      -> comandoLogin(p[1], p[2]);
                    case "logout"     -> { mostrar(logout(tokenTeclado)); tokenTeclado = null; }
                    case "saldo"      -> comandoSaldo();
                    case "extrato"    -> comandoExtrato();
                    case "buscar"     -> mostrar(buscarPorNome(p[1]));
                    case "transferir" -> comandoTransferir(p[1], Long.parseLong(p[2]) * 100);
                    case "repetir"    -> comandoRepetir();
                    case "montante"   -> comandoMontante();
                    case "travar"     -> comandoTravar(p[1], Integer.parseInt(p[2]));
                    case "sair"       -> { return; }
                    default           -> System.out.println("Comando desconhecido.");
                }
            } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
                System.out.println("Comando incompleto ou valor inválido.");
            } catch (Exception e) {
                System.out.println("Erro: " + e.getMessage());
            }
        }
    }

    private void comandoLogin(String identificador, String senha) throws Exception {
        RespostaLogin r = login(identificador, senha);
        if (!r.getOk()) { System.out.println(r.getMensagem()); return; }
        tokenTeclado = r.getToken();
        System.out.println("Login OK. UID " + r.getUid() + " | token " + r.getToken());
    }

    private void comandoSaldo() {
        RespostaSaldo r = saldo(tokenTeclado);
        System.out.println(r.getOk() ? "Saldo: " + formatar(r.getSaldoCentavos()) : "Faça login primeiro.");
    }

    private void comandoExtrato() {
        RespostaExtrato r = extrato(tokenTeclado);
        if (!r.getOk()) { System.out.println("Faça login primeiro."); return; }
        for (LinhaExtrato l : r.getLinhasList()) {
            System.out.println("  " + l.getQuando() + " " + l.getTipo() + " " + formatar(l.getValorCentavos()));
        }
    }

    private void comandoTransferir(String nomeDestino, long valor) throws Exception {
        Resultado destino = buscarPorNome(nomeDestino);
        if (!destino.getOk()) { System.out.println("Destino não encontrado."); return; }
        String uidOrigem = uidDaSessao(tokenTeclado);
        if (uidOrigem == null) { System.out.println("Faça login primeiro."); return; }
        // Pelo teclado, a transferência roda NESTA réplica (sem balanceamento), para testar o lock entre réplicas.
        ultimaTransferencia = new Object[]{ UUID.randomUUID().toString(), uidOrigem, destino.getUid(), valor, nomeDestino };
        comandoRepetir();
    }

    // Executa a última transferência do teclado. Na 1ª vez é o pedido normal; nas seguintes é um REENVIO
    // (mesmo número), como se a resposta tivesse se perdido: não pode transferir de novo.
    private void comandoRepetir() throws InterruptedException {
        if (ultimaTransferencia == null) { System.out.println("Nenhuma transferência para repetir."); return; }
        String id = (String) ultimaTransferencia[0];
        long valor = (Long) ultimaTransferencia[3];
        System.out.println("Pedido nº " + id);
        Desfecho d = executarTransferencia(id, (String) ultimaTransferencia[1], (String) ultimaTransferencia[2], valor);
        if (!d.ok())                     System.out.println(d.mensagem());
        else if (d.mensagem().isEmpty()) System.out.println("Transferido " + formatar(valor) + " para " + ultimaTransferencia[4]);
        else                             System.out.println("OK. " + d.mensagem());
    }

    private void comandoMontante() {
        RespostaMontante m = montante();
        System.out.println("Montante: " + formatar(m.getSomaCentavos()) + " (esperado " + formatar(m.getEsperadoCentavos())
                + ") " + (m.getSomaCentavos() == m.getEsperadoCentavos() ? "OK" : "ERRO!") + " | versão " + m.getVersao());
    }

    // Só para o teste: segura a trava da conta por alguns segundos, como se uma transferência estivesse demorando.
    private void comandoTravar(String nome, int segundos) {
        Resultado conta = buscarPorNome(nome);
        if (!conta.getOk()) { System.out.println("Conta não encontrada."); return; }
        Thread.startVirtualThread(() -> {
            Lock trava = travas.getLock(conta.getUid());
            trava.lock();
            System.out.println(">> TRAVEI a conta " + nome + " por " + segundos + " s");
            try { Thread.sleep(segundos * 1000L); } catch (InterruptedException ignored) { }
            finally { trava.unlock(); System.out.println(">> DESTRAVEI a conta " + nome); }
        });
    }

    private static void mostrar(Resultado r) {
        if (r.getOk()) System.out.println("OK" + (r.getUid().isEmpty() ? "" : " | UID " + r.getUid()));
        else           System.out.println(r.getMensagem());
    }

    private static String formatar(long centavos) {
        return String.format("$%d,%02d", centavos / 100, centavos % 100);
    }

    // =====================================================================
    // JGroups
    // =====================================================================
    @Override
    public void viewAccepted(View view) {
        System.out.println(">> Membros agora: " + view.getMembers());
        if (registro != null) registro.mudouAView();   // rebind, se agora o coordenador sou eu
        // Enunciado: sincronizaEstadoDaReplica() invocado dentro do viewAccepted. Em outra thread, para não travar
        // o JGroups (ela espera respostas do próprio canal). Se a réplica já está pronta, não faz nada.
        if (registro != null) Thread.startVirtualThread(this::sincronizaEstadoDaReplica);   // depois de iniciado
    }

    @Override
    public void getState(OutputStream saida) throws Exception {
        ObjectOutputStream out = new ObjectOutputStream(saida);
        escreverEstado(out);
        out.flush();
    }

    @Override
    public void setState(InputStream entrada) throws Exception {
        lerEstado(new ObjectInputStream(entrada));
        System.out.println(">> Estado recebido: " + sessoes.size() + " sessão(ões) online, versão " + versao);
    }

    // O estado inteiro: o MESMO para o getState e para o disco.
    private synchronized void escreverEstado(ObjectOutputStream out) throws IOException {
        out.writeObject(new HashMap<>(sessoes));
        out.writeLong(versao);
    }

    @SuppressWarnings("unchecked")
    private void lerEstado(ObjectInputStream in) throws Exception {
        Map<String, String> recebidas = (Map<String, String>) in.readObject();
        long versaoRecebida = in.readLong();
        synchronized (this) {
            sessoes.clear();
            sessoes.putAll(recebidas);
            versao = versaoRecebida;
        }
    }
}
