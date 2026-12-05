package pacote;

import chat.catalogo.MensagemJson;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Executar somente com dois bancos descartáveis e o B iniciado via HTTPS. */
public class ReplicacaoLocalTest {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("servidor")) {
            new WebHttpService().iniciar();
            new ServicoDesktop(e -> { throw new AssertionError(e); }).iniciar();
            new ServicoPublicidade().iniciar();
            System.out.println("B pronto.");
            Thread.sleep(Long.MAX_VALUE);
        }
        if (args.length != 4) throw new IllegalArgumentException("Informe URL HTTPS de B, Python, certificado e classpath Desktop.");
        var bancoA = new RepositorioMensagensMySQL(System.getenv("CHAT_DB_URL"),
                System.getenv("CHAT_DB_USER"), System.getenv("CHAT_DB_PASSWORD"));
        var a = new RepositorioReplicado(bancoA, args[0]);
        String primeira = MensagemJson.nova("mensagem", "teste", "replicada<br>").json();
        a.adicionarMensagem(primeira);
        a.adicionarMensagem(primeira);
        var http = HttpClient.newHttpClient();
        var resposta = http.send(HttpRequest.newBuilder(URI.create(args[0])).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (resposta.statusCode() != 200) throw new AssertionError("B indisponível");
        var historicoB = List.of(MensagemJson.historicoJson(resposta.body()));
        var historicoA = a.consultarMensagens(0);
        if (!historicoA.equals(historicoB)
                || historicoA.stream().filter(primeira::equals).count() != 1)
            throw new AssertionError("Históricos divergentes ou duplicados");
        var recarregado = new RepositorioMensagensMySQL(System.getenv("CHAT_DB_URL"),
                System.getenv("CHAT_DB_USER"), System.getenv("CHAT_DB_PASSWORD"));
        if (!recarregado.consultarMensagens(0).equals(historicoA))
            throw new AssertionError("A não persistiu");
        try (var conn = java.sql.DriverManager.getConnection(System.getenv("CHAT_DB_URL"),
                System.getenv("CHAT_DB_USER"), System.getenv("CHAT_DB_PASSWORD"));
                var insert = conn.prepareStatement("INSERT INTO mensagens (conteudo) VALUES (?)")) {
            insert.setString(1, primeira);
            try {
                insert.executeUpdate();
                throw new AssertionError("O próprio MySQL aceitou UUID repetido");
            } catch (java.sql.SQLIntegrityConstraintViolationException esperado) { }
        }
        var reinicio = new RepositorioReplicado(recarregado, args[0]);
        reinicio.adicionarMensagem(primeira);
        if (!reinicio.consultarMensagens(0).equals(historicoA))
            throw new AssertionError("Duplicação após reiniciar A");
        var campo = Util.class.getDeclaredField("repositorioMensagens");
        campo.setAccessible(true);
        campo.set(null, reinicio);
        Util.PortaWeb = 0;
        Util.PortaEnvioDesktop = Util.PortaRecepcaoDesktop = 0;
        var web = new WebHttpService();
        var desktop = new ServicoDesktop(e -> { throw new AssertionError(e); });
        var publicidade = new ServicoPublicidade();
        web.iniciar();
        desktop.iniciar();
        publicidade.iniciar();
        String principal = "https://localhost:" + web.portaLocal() + "/mensagens";
        try {
            var consulta = com.mycompany.chat_cliente_web.ChatWeb.consultar(principal, args[0]);
            if (!consulta.contains("replicada")) throw new AssertionError("A não atende");
            var python = new ProcessBuilder(args[1], "-B", "Chat_Cliente_Python/tests/failover_local.py",
                    args[2], Integer.toString(desktop.portaRecepcao()), Integer.toString(desktop.portaEnvio()),
                    "16662", "16661").redirectErrorStream(true).start();
            var java = new ProcessBuilder(System.getProperty("java.home") + "/bin/java.exe",
                    "-Djavax.net.ssl.trustStore=" + System.getProperty("javax.net.ssl.trustStore"),
                    "-Djavax.net.ssl.trustStorePassword=" + System.getProperty("javax.net.ssl.trustStorePassword"),
                    "-Dchat.desktop.envio.port=" + desktop.portaRecepcao(),
                    "-Dchat.desktop.recepcao.port=" + desktop.portaEnvio(),
                    "-Dchat.middleware.reserva.host=localhost",
                    "-Dchat.desktop.reserva.envio.port=16662", "-Dchat.desktop.reserva.recepcao.port=16661",
                    "-cp", args[3], "pacote.DesktopFailoverLocal").redirectErrorStream(true).start();
            try (var saida = python.inputReader(); var saidaJava = java.inputReader()) {
                String linha;
                do {
                    linha = saida.readLine();
                    if (linha == null) throw new AssertionError("Python encerrou antes de A.");
                    System.out.println(linha);
                } while (!linha.equals("A pronto"));
                do {
                    linha = saidaJava.readLine();
                    if (linha == null) throw new AssertionError("Java encerrou antes de A.");
                    System.out.println(linha);
                } while (!linha.equals("A pronto"));
                consulta = com.mycompany.chat_cliente_web.ChatWeb.consultar(principal, args[0]);
                desktop.pararServidor();
                web.pararServidor();
                publicidade.pararServidor();
                if (!python.waitFor(45, TimeUnit.SECONDS) || python.exitValue() != 0)
                    throw new AssertionError("Python não recuperou a conexão.");
                saida.lines().forEach(System.out::println);
                if (!java.waitFor(45, TimeUnit.SECONDS) || java.exitValue() != 0)
                    throw new AssertionError("Java Desktop não recuperou a conexão.");
                saidaJava.lines().forEach(System.out::println);
            } finally {
                if (python.isAlive()) python.destroyForcibly();
                if (java.isAlive()) java.destroyForcibly();
            }
            try (var multicast = chat.catalogo.Publicidade.receptor()) {
                var ids = new java.util.HashSet<String>();
                long prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
                while (ids.size() < 2 && System.nanoTime() < prazo) {
                    try {
                        String id = chat.catalogo.Publicidade.receber(multicast);
                        if (id != null) ids.add(id);
                    } catch (java.net.SocketTimeoutException esperado) { }
                }
                if (ids.size() != 2) throw new AssertionError("B não alternou publicidade após falha de A");
                System.out.println("PASSOU: B manteve as alternâncias multicast após A parar.");
            }
            web.pararServidor();
            if (!com.mycompany.chat_cliente_web.ChatWeb.consultar(principal, args[0]).startsWith(consulta))
                throw new AssertionError("Failover Web perdeu histórico");
            com.mycompany.chat_cliente_web.ChatWeb.enviar(principal, args[0],
                    MensagemJson.nova("mensagem", "teste", "depois da falha<br>").json());
            if (!com.mycompany.chat_cliente_web.ChatWeb.consultar(principal, args[0]).contains("depois da falha"))
                throw new AssertionError("B não atende após falha");
            var bancoB = new RepositorioMensagensMySQL(
                    System.getenv("CHAT_DB_URL").replace("/chat_a", "/chat_b"),
                    System.getenv("CHAT_DB_USER"), System.getenv("CHAT_DB_PASSWORD"));
            var persistido = bancoB.consultarMensagens(0);
            if (!persistido.contains(primeira) || !persistido.stream().anyMatch(m -> m.contains("Python depois da falha"))
                    || !persistido.stream().anyMatch(m -> m.contains("Java depois da falha"))
                    || !persistido.stream().anyMatch(m -> m.contains("\"conteudo\":\"depois da falha<br>\"")))
                throw new AssertionError("B não persistiu as mensagens dos três clientes");
            try {
                new RepositorioReplicado(recarregado, args[0]);
                throw new AssertionError("Failback divergente foi permitido");
            } catch (java.io.IOException esperado) { }
        } finally {
            desktop.pararServidor();
            publicidade.pararServidor();
            web.pararServidor();
        }
        System.out.println("PASSOU: replicação HTTPS, histórico idêntico, deduplicação e recarga de A.");
        System.out.println("PASSOU: troca automática Web para B e nova mensagem após parar A.");
    }
}
