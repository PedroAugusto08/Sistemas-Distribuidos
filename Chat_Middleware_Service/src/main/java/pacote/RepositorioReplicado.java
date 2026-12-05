package pacote;

import chat.catalogo.MensagemJson;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/** A confirma somente depois de B persistir pelo mesmo protocolo HTTPS dos clientes. */
final class RepositorioReplicado implements RepositorioMensagens {
    private final RepositorioMensagens local;
    private final URI reserva;
    private volatile boolean falhou;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2)).build();

    RepositorioReplicado(RepositorioMensagens local, String endereco) throws IOException {
        this.local = local;
        reserva = URI.create(endereco);
        if (!"https".equals(reserva.getScheme()) || reserva.getHost() == null
                || reserva.getUserInfo() != null || reserva.getQuery() != null || reserva.getFragment() != null)
            throw new IOException("Configure a URL HTTPS do reserva.");
        // B deve estar disponível e possuir um prefixo do histórico de A.
        var resposta = requisitar(HttpRequest.newBuilder(reserva).GET(), 200);
        var remoto = List.of(MensagemJson.historicoJson(resposta));
        var historico = local.consultarMensagens(0);
        if (remoto.size() > historico.size() || !historico.subList(0, remoto.size()).equals(remoto))
            throw new IOException("Históricos divergentes: sincronize A antes de reativá-lo.");
        for (String mensagem : historico.subList(remoto.size(), historico.size())) replicar(mensagem);
    }

    private String requisitar(HttpRequest.Builder pedido, int esperado) throws IOException {
        try {
            var resposta = http.send(pedido.timeout(Duration.ofSeconds(5)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (resposta.statusCode() != esperado) throw new IOException("Reserva não confirmou a operação.");
            return resposta.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Replicação interrompida.", e);
        }
    }

    private void replicar(String mensagem) throws IOException {
        requisitar(HttpRequest.newBuilder(reserva).header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(mensagem)), 204);
    }

    // Serializa as gravações para manter a mesma ordem no reserva e no repositório local.
    @Override public synchronized void adicionarMensagem(String mensagem) throws IOException {
        if (falhou) throw new IOException("Principal indisponível após falha de replicação.");
        try {
            replicar(mensagem);
            local.adicionarMensagem(mensagem);
        } catch (IOException e) {
            // Resultado possivelmente incerto em B: não continuar com históricos divergentes.
            falhou = true;
            throw e;
        }
    }

    @Override public List<String> consultarMensagens(int indice) {
        if (falhou) throw new IllegalStateException("Principal indisponível após falha de replicação.");
        return local.consultarMensagens(indice);
    }
}
