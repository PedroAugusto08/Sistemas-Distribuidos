package com.mycompany.chat_cliente_web;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import chat.catalogo.MensagemJson;

/** Comunicação servidor-servidor; nenhuma thread é criada pelos JSPs. */
public final class ChatWeb {
    private static final HttpClient CLIENTE = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final Set<String> CORES = Set.of("navy", "tomato", "black");
    private static final Set<String> AVATARES = Set.of("menino.png", "menina.png", "avatar.png");
    private static volatile boolean usandoReserva;


    private ChatWeb() { }

    public static boolean perfilValido(Object nickname, Object cor, Object avatar) {
        return nickname instanceof String && !((String) nickname).isBlank()
                && ((String) nickname).length() <= 20
                && cor instanceof String && CORES.contains(cor)
                && avatar instanceof String && AVATARES.contains(avatar);
    }

    public static String html(Object valor) {
        return valor == null ? "" : valor.toString().replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    public static chat.catalogo.Catalogo catalogo() { return chat.catalogo.Catalogo.local(); }

    public static String montarMensagem(Object nickname, Object cor, Object avatar, String texto, String id) {
        if (!perfilValido(nickname, cor, avatar) || texto == null || texto.length() > 150 || id == null)
            throw new IllegalArgumentException("Mensagem ou perfil inválido.");
        // Compatibilidade com chamadas Java anteriores; a UI M6 transmite IDs.
        String recursoId = id;
        if (id.startsWith("emojis/")) recursoId = catalogo().recursos().stream()
                .filter(r -> r.caminho().equals(id)).map(r -> r.id()).findFirst().orElseThrow(IllegalArgumentException::new);
        chat.catalogo.Catalogo.Recurso recurso = recursoId.isEmpty() ? null : catalogo().selecionar(recursoId);
        if (recurso != null && recurso.unicode()) throw new IllegalArgumentException("Unicode deve estar no texto.");
        if (texto.isBlank() && recurso == null) throw new IllegalArgumentException("Mensagem vazia.");
        String mensagem = "<img src='/figurinhas/imagens/" + avatar + "' width='30' height='30'>"
                + "<font size=\"+1\" color=\"" + cor + "\"><b>" + html(nickname) + "</b></font>";
        if (recurso != null && recurso.figurinha()) mensagem += "<br>" + recurso.imagemHtml();
        else mensagem += "Diz: " + html(texto) + (recurso == null ? "" : recurso.imagemHtml());
        mensagem += "<br>";
        chat.catalogo.Catalogo.validarMensagem(mensagem);
        return mensagem;
    }

    private static HttpRequest.Builder requisicao(String endereco) {
        URI uri = URI.create(endereco);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("Endereço do Middleware inválido.");
        }
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15));
    }

    public static String consultar(String endereco) throws IOException, InterruptedException {
        HttpResponse<String> resposta = CLIENTE.send(requisicao(endereco).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resposta.statusCode() != 200) throw new IOException("Serviço Web indisponível.");
        return String.join("\n", MensagemJson.historico(resposta.body()));
    }

    // Após falha de leitura no principal, usa o histórico do reserva e fixa esse destino.
    public static synchronized String consultar(String principal, String reserva) throws IOException, InterruptedException {
        if (reserva == null || reserva.isBlank()) return consultar(principal);
        if (usandoReserva) return consultar(reserva);
        try { return consultar(principal); }
        catch (IOException e) {
            String historico = consultar(reserva);
            usandoReserva = true;
            return historico;
        }
    }

    public static void enviar(String principal, String reserva, String mensagem) throws IOException, InterruptedException {
        enviar(usandoReserva && reserva != null && !reserva.isBlank() ? reserva : principal, mensagem);
    }

    public static boolean usandoReserva() { return usandoReserva; }

    public static void enviar(String endereco, String mensagem) throws IOException, InterruptedException {
        HttpResponse<Void> resposta = CLIENTE.send(requisicao(endereco)
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(mensagem, StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.discarding());
        if (resposta.statusCode() != 204) throw new IOException("Envio não confirmado pelo Middleware.");
    }
}
