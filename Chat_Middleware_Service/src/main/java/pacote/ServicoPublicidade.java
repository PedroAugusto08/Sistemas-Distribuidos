package pacote;

import chat.catalogo.Publicidade;
import java.io.IOException;
import java.net.MulticastSocket;

public final class ServicoPublicidade {
    private volatile MulticastSocket socket;

    public boolean isAtivo() { return socket != null; }

    public synchronized void iniciar() throws IOException {
        if (socket != null) return;
        int segundos = Integer.getInteger("chat.publicidade.intervalo", 10);
        if (segundos < 1) throw new IllegalArgumentException("Intervalo deve ser positivo");
        MulticastSocket atual = Publicidade.emissor();
        socket = atual;
        Thread.ofVirtual().start(() -> {
            try (atual) {
                int id = 1;
                while (!atual.isClosed()) {
                    Publicidade.enviar(atual, Integer.toString(id));
                    id = 3 - id;
                    Thread.sleep(segundos * 1000L);
                }
            } catch (IOException | InterruptedException e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            } finally {
                synchronized (this) {
                    if (socket == atual) socket = null;
                }
            }
        });
    }

    public synchronized void pararServidor() {
        if (socket != null) socket.close();
        socket = null;
    }
}
