package pacote;

import javax.swing.*;
import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

/** Exercita a janela Swing real, sem exigir interação do usuário. */
public class DesktopFailoverLocal {
    private static Object campo(frmChat chat, String nome) throws Exception {
        Field f = frmChat.class.getDeclaredField(nome);
        f.setAccessible(true);
        return f.get(chat);
    }

    private static void aguardar(java.util.concurrent.Callable<Boolean> condicao) throws Exception {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!condicao.call()) {
            if (System.nanoTime() > limite) throw new AssertionError("Tempo esgotado.");
            Thread.sleep(100);
        }
    }

    private static boolean historico(frmChat chat, String texto) throws Exception {
        boolean[] resultado = {false};
        JEditorPane painel = (JEditorPane) campo(chat, "edtConversa");
        SwingUtilities.invokeAndWait(() -> resultado[0] = painel.getText().contains(texto));
        return resultado[0];
    }

    private static void enviar(frmChat chat, String texto) throws Exception {
        JTextField entrada = (JTextField) campo(chat, "txtMensagem");
        SwingUtilities.invokeAndWait(() -> {
            entrada.setText(texto);
            chat.gerarEnviarMensagem();
        });
        aguardar(() -> historico(chat, texto));
    }

    public static void main(String[] args) throws Exception {
        Util.nickname = "Java";
        Util.cor = "navy";
        Util.avatar = "imagens/menino.png";
        frmChat[] janela = {null};
        SwingUtilities.invokeAndWait(() -> janela[0] = new frmChat());
        frmChat chat = janela[0];
        try {
            aguardar(() -> Boolean.TRUE.equals(campo(chat, "conectado")));
            enviar(chat, "Java antes da falha");
            System.out.println("A pronto");
            aguardar(() -> Boolean.TRUE.equals(campo(chat, "usandoReserva"))
                    && Boolean.TRUE.equals(campo(chat, "conectado")));
            aguardar(() -> historico(chat, "Java antes da falha"));
            enviar(chat, "Java depois da falha");
            System.out.println("PASSOU: Java Desktop reconectou e enviou para B.");
        } finally {
            SwingUtilities.invokeAndWait(chat::dispose);
        }
        System.exit(0);
    }
}
