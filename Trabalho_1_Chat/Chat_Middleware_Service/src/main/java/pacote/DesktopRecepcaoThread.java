package pacote;

import java.io.IOException;
import java.io.DataInputStream;
import chat.catalogo.MensagemJson;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/* Recebe mensagens dos clientes Desktop: cada conexão TLS é atendida em uma tarefa própria. */
public class DesktopRecepcaoThread implements Runnable {
    private final ServerSocket receptor;
    private final RepositorioMensagens repositorio;
    private final Consumer<Exception> aoFalhar;
    private final ExecutorService tarefas = Executors.newVirtualThreadPerTaskExecutor();
    private final Set<Socket> clientes = new HashSet<>();
    private volatile boolean paradaManual;

    public DesktopRecepcaoThread(int porta, RepositorioMensagens repositorio,
            Consumer<Exception> aoFalhar) throws IOException {
        this.repositorio = repositorio;
        this.aoFalhar = aoFalhar;
        receptor = TlsServidor.abrirSocket(porta);
    }

    public int portaLocal() { return receptor.getLocalPort(); }

    @Override
    public void run() {
        try {
            while (!paradaManual) {
                Socket cliente = receptor.accept();
                synchronized (clientes) {
                    if (paradaManual || clientes.size() >= 128) fechar(cliente);
                    else {
                        clientes.add(cliente);
                        tarefas.submit(() -> atenderCliente(cliente));
                    }
                }
            }
        } catch (Exception e) {
            if (!paradaManual) {
                Util.registrarErro("desktop", "listener-recepcao", "-", getClass().getName(), "run", e);
                aoFalhar.accept(e);
            }
        }
    }

    private void atenderCliente(Socket cliente) {
        Future<?> prazo = null;
        try {
            // Inclui negociação TLS, prefixo de tamanho e envio a conta-gotas.
            prazo = tarefas.submit(() -> {
                try {
                    Thread.sleep(5000);
                    fechar(cliente);
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            cliente.setSoTimeout(3000);
            try (cliente; DataInputStream input = new DataInputStream(cliente.getInputStream())) {
                ((javax.net.ssl.SSLSocket) cliente).startHandshake();
                // O quadro delimita os bytes no fluxo TCP; depois o JSON é convertido em mensagem.
                var mensagem = MensagemJson.ler(MensagemJson.lerQuadro(input));
                prazo.cancel(true);
                if (!mensagem.tipo().equals("mensagem")) return;
                MensagemHtml.validar(mensagem.conteudo());
                // Confirma ao cliente somente após a persistência informada pelo repositório.
                if (persistirMensagem(cliente, mensagem.json())) {
                    var confirmacao = new MensagemJson("confirmacao", "servidor", "todos",
                            "persistida", mensagem.id(), java.time.Instant.now().toString());
                    MensagemJson.escreverQuadro(new java.io.DataOutputStream(cliente.getOutputStream()), confirmacao.json());
                }
            }
        } catch (Exception e) {
            if (!paradaManual && !(e instanceof IOException) && !(e instanceof IllegalArgumentException)) {
                Util.registrarErro("desktop", "conexao-tcp", cliente.getInetAddress().getHostAddress(),
                        getClass().getName(), "atenderCliente", e);
            }
        } finally {
            if (prazo != null) prazo.cancel(true);
            synchronized (clientes) { clientes.remove(cliente); }
            fechar(cliente);
        }
    }

    private boolean persistirMensagem(Socket cliente, String mensagem) {
        try { repositorio.adicionarMensagem(mensagem); return true; }
        catch (IOException | RuntimeException e) {
            // Persistência é falha real mesmo se a parada foi solicitada durante a escrita.
            Util.registrarErro("desktop", "conexao-tcp", cliente.getInetAddress().getHostAddress(),
                    getClass().getName(), "persistirMensagem", e);
            return false;
        }
    }

    public void pararServidor() {
        synchronized (clientes) {
            paradaManual = true;
            try { receptor.close(); } catch (IOException e) { /* Já encerrado. */ }
            clientes.forEach(DesktopRecepcaoThread::fechar);
            // Fechar sockets encerra leituras; deixar a persistência terminar.
            tarefas.shutdown();
        }
        try {
            if (!tarefas.awaitTermination(3, TimeUnit.SECONDS)) {
                System.err.println("Recepção TCP: persistência ainda em andamento após fechamento da rede.");
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static void fechar(Socket socket) {
        try { socket.close(); } catch (IOException e) { /* Fechamento idempotente. */ }
    }
}
