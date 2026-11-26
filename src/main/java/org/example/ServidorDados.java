package org.example;

import org.jgroups.JChannel;
import org.jgroups.Message;
import org.jgroups.ObjectMessage;
import org.jgroups.Receiver;
import org.jgroups.View;

import java.util.Scanner;

public class ServidorDados implements Receiver {

    private JChannel canal;                       // agora o canal é guardado no objeto

    public static void main(String[] args) throws Exception {
        new ServidorDados().iniciar();                   // cria um objeto Passo2 e manda ele iniciar
    }

    private void iniciar() throws Exception {
        canal = new JChannel();
        canal.setReceiver(this);                  // "this" = este próprio objeto é o ouvido
        canal.connect("Teste");
        System.out.println(">> Eu sou: " + canal.getAddress());
        lerTeclado();                             // fica aqui até digitar "sair"
        canal.close();                            // sai do grupo educadamente
    }

    private void lerTeclado() throws Exception {
        Scanner teclado = new Scanner(System.in);
        while (true) {
            String linha = teclado.nextLine();    // espera você digitar e apertar Enter
            if (linha.equals("sair")) break;
            Message msg = new ObjectMessage(null, linha);   // null = para TODOS do grupo
            canal.send(msg);
        }
    }

    @Override
    public void receive(Message msg) {            // o JGroups chama isto quando chega mensagem
        String texto = (String) msg.getObject();
        System.out.println("[" + msg.getSrc() + "]: " + texto);
    }

    @Override
    public void viewAccepted(View view) {
        System.out.println(">> Membros agora: " + view.getMembers());
    }
}