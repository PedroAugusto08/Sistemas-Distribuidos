package pacote;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/** O mesmo certificado identifica o Middleware nos três serviços. */
// Centraliza o contexto TLS compartilhado pelos listeners TCP e HTTPS do middleware.
final class TlsServidor {
    private static final String[] PROTOCOLOS = {"TLSv1.3", "TLSv1.2"};
    private static SSLContext contexto;

    private static synchronized SSLContext contexto() throws IOException {
        if (contexto != null) return contexto;
        String arquivo = System.getenv("CHAT_TLS_KEYSTORE");
        String segredo = System.getenv("CHAT_TLS_PASSWORD");
        if (arquivo == null || arquivo.isBlank() || segredo == null || segredo.isEmpty())
            throw new IOException("Configure CHAT_TLS_KEYSTORE e CHAT_TLS_PASSWORD.");
        char[] senha = segredo.toCharArray();
        try (var entrada = Files.newInputStream(Path.of(arquivo))) {
            KeyStore chaves = KeyStore.getInstance("PKCS12");
            chaves.load(entrada, senha);
            if (!chaves.entryInstanceOf("middleware", KeyStore.PrivateKeyEntry.class))
                throw new IOException("Certificado do Middleware ausente no keystore (alias middleware).");
            KeyManagerFactory gerenciador = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            gerenciador.init(chaves, senha);
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(gerenciador.getKeyManagers(), null, null);
            contexto = tls;
            return contexto;
        } catch (GeneralSecurityException e) {
            throw new IOException("Não foi possível configurar o certificado TLS do Middleware.", e);
        } finally {
            Arrays.fill(senha, '\0');
        }
    }

    static ServerSocket abrirSocket(int porta) throws IOException {
        var socket = (SSLServerSocket) contexto().getServerSocketFactory().createServerSocket(porta);
        socket.setEnabledProtocols(PROTOCOLOS);
        return socket;
    }

    static HttpsServer abrirHttps() throws IOException {
        SSLContext tls = contexto();
        HttpsServer servidor = HttpsServer.create();
        servidor.setHttpsConfigurator(new HttpsConfigurator(tls) {
            @Override public void configure(HttpsParameters conexao) {
                var parametros = tls.getDefaultSSLParameters();
                parametros.setProtocols(PROTOCOLOS);
                conexao.setSSLParameters(parametros);
            }
        });
        return servidor;
    }
}
