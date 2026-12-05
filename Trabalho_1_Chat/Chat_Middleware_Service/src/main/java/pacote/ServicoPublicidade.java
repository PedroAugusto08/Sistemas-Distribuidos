package pacote;

import chat.catalogo.Publicidade;
import java.io.IOException;
import java.net.MulticastSocket;

// Publica periodicamente a seleção de propaganda para os receptores multicast.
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
                while (!atual.isClosed()) {
                    long intervalo = segundos * 1000L;
                    long agora = System.currentTimeMillis();
                    int id = 1 + (int) ((agora / intervalo) % 2);
                    Publicidade.enviar(atual, Integer.toString(id));
                    Thread.sleep(intervalo - agora % intervalo);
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
