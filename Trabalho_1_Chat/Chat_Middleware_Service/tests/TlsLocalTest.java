package pacote;

import chat.catalogo.MensagemJson;
import com.mycompany.chat_cliente_web.ChatWeb;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;
import javax.net.ssl.*;

public class TlsLocalTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        System.setProperty("chat.logs.dir", Files.createTempDirectory("chat-tls-logs-").toString());
        var mensagens = new ArrayList<String>();
        RepositorioMensagens repo = new RepositorioMensagens() {
            public synchronized void adicionarMensagem(String m) { mensagens.add(m); }
            public synchronized List<String> consultarMensagens(int i) {
                return new ArrayList<>(mensagens.subList(i, mensagens.size()));
            }
        };
        var campo = Util.class.getDeclaredField("repositorioMensagens");
        campo.setAccessible(true);
        campo.set(null, repo);
        Util.PortaRecepcaoDesktop = Util.PortaEnvioDesktop = Util.PortaWeb = 0;
        var desktop = new ServicoDesktop(e -> { throw new AssertionError(e); });
        var web = new WebHttpService();
        var coletor = new ColetorErrosHttp(null, "127.0.0.1", 0, "", Set.of("127.0.0.1"));
        var a = MensagemJson.nova("mensagem", "Ana", "Olá 👋<br>");
        var b = MensagemJson.nova("mensagem", "Bia", "Tudo certo<br>");
        try {
            desktop.iniciar();
            web.iniciar();
            coletor.iniciar();
            String url = "https://localhost:" + web.portaLocal() + "/mensagens";
            try (var socket = new Socket(); var tls = frmChat.conectarTls(socket, "localhost", desktop.portaRecepcao())) {
                check(tls.getSession().getProtocol().startsWith("TLSv1."));
                MensagemJson.escreverQuadro(new DataOutputStream(tls.getOutputStream()), a.json());
            }
            for (int i = 0; i < 50 && repo.consultarMensagens(0).isEmpty(); i++) Thread.sleep(50);
            check(ChatWeb.consultar(url).equals(a.conteudo()));
            ChatWeb.enviar(url, b.json());
            try (var socket = new Socket(); var tls = frmChat.conectarTls(socket, "localhost", desktop.portaEnvio())) {
                var in = new DataInputStream(tls.getInputStream());
                check(MensagemJson.ler(MensagemJson.lerQuadro(in)).equals(a));
                check(MensagemJson.ler(MensagemJson.lerQuadro(in)).equals(b));
            }
            var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
            var log = HttpRequest.newBuilder(URI.create("https://localhost:" + coletor.portaLocal() + "/erros/clientes"))
                    .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString("versao=1&tipo=desktop&computador=local&classe=Teste&metodo=teste&excecao=Teste&mensagem=validacao")).build();
            check(http.send(log, HttpResponse.BodyHandlers.discarding()).statusCode() == 204);
            try (var socket = new Socket()) {
                try (var tls = frmChat.conectarTls(socket, "127.0.0.1", desktop.portaEnvio())) {
                    throw new AssertionError("Nome incompatível aceito");
                } catch (SSLHandshakeException esperado) { }
            }
            try {
                ChatWeb.consultar(url.replace("localhost", "127.0.0.1"));
                throw new AssertionError("Nome HTTPS incompatível aceito");
            } catch (SSLHandshakeException esperado) { }
            var vazio = java.security.KeyStore.getInstance("PKCS12");
            vazio.load(null, null);
            var confianca = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            confianca.init(vazio);
            var semCertificado = SSLContext.getInstance("TLS");
            semCertificado.init(null, confianca.getTrustManagers(), null);
            try {
                HttpClient.newBuilder().sslContext(semCertificado).build()
                        .send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(3)).GET().build(),
                                HttpResponse.BodyHandlers.discarding());
                throw new AssertionError("Certificado não confiável aceito");
            } catch (SSLException esperado) { }
            try (var socket = new Socket("localhost", desktop.portaRecepcao())) {
                socket.setSoTimeout(3000);
                MensagemJson.escreverQuadro(new DataOutputStream(socket.getOutputStream()), a.json());
            }
            try {
                http.send(HttpRequest.newBuilder(URI.create(url.replace("https:", "http:")))
                        .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.discarding());
                throw new AssertionError("HTTP sem TLS aceito");
            } catch (IOException esperado) { }
            check(repo.consultarMensagens(0).size() == 2);
            System.out.println("PASSOU: chat TCP TLS, HTTPS, coletor HTTPS, recusa de hostname, certificado não confiável e texto aberto.");
        } finally {
            coletor.pararServidor();
            desktop.pararServidor();
            web.pararServidor();
        }
    }
}
