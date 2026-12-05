package chat.catalogo;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.Strictness;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/** Contrato compartilhado por TCP, HTTP e pelo histórico. */
public record MensagemJson(String tipo, String remetente, String destinatario,
        String conteudo, String id, String timestamp) {
    public static final int LIMITE = 262144;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT)
            .disableHtmlEscaping().create();

    public static MensagemJson nova(String tipo, String remetente, String conteudo) {
        return new MensagemJson(tipo, remetente, "todos", conteudo,
                UUID.randomUUID().toString(), Instant.now().toString());
    }

    public String json() { return JSON.toJson(this); }

    public static MensagemJson ler(String texto) {
        try {
            var objeto = JSON.fromJson(texto, JsonElement.class).getAsJsonObject();
            for (String campo : new String[]{"tipo", "remetente", "destinatario", "conteudo", "id", "timestamp"}) {
                var valor = objeto.get(campo);
                if (valor == null || !valor.isJsonPrimitive() || !valor.getAsJsonPrimitive().isString())
                    throw new IllegalArgumentException("Campo inválido: " + campo);
            }
            var m = JSON.fromJson(objeto, MensagemJson.class);
            if (!(m.tipo.equals("mensagem") || m.tipo.equals("manutencao") || m.tipo.equals("heartbeat")
                    || m.tipo.equals("confirmacao"))
                    || m.remetente.isBlank() || m.remetente.length() > 80
                    || !m.destinatario.equals("todos") || m.conteudo.isBlank()
                    || !UUID.fromString(m.id).toString().equals(m.id))
                throw new IllegalArgumentException("Mensagem JSON inválida.");
            Instant.parse(m.timestamp);
            return m;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Mensagem JSON inválida.", e);
        }
    }

    // TCP é um fluxo: o prefixo de quatro bytes informa quantos bytes UTF-8 pertencem ao JSON.
    public static String lerQuadro(DataInputStream entrada) throws IOException {
        int tamanho = entrada.readInt();
        if (tamanho <= 0 || tamanho > LIMITE) throw new IOException("Tamanho inválido.");
        byte[] dados = new byte[tamanho];
        entrada.readFully(dados);
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(dados)).toString();
    }

    public static void escreverQuadro(DataOutputStream saida, String json) throws IOException {
        byte[] dados = json.getBytes(StandardCharsets.UTF_8);
        if (dados.length == 0 || dados.length > LIMITE) throw new IOException("Tamanho inválido.");
        saida.writeInt(dados.length);
        saida.write(dados);
        saida.flush();
    }

    public static String[] historico(String json) {
        return java.util.Arrays.stream(lerHistorico(json))
                .map(MensagemJson::conteudo).toArray(String[]::new);
    }

    public static String[] historicoJson(String json) {
        return java.util.Arrays.stream(lerHistorico(json))
                .map(MensagemJson::json).toArray(String[]::new);
    }

    private static MensagemJson[] lerHistorico(String json) {
        var array = JSON.fromJson(json, JsonElement.class).getAsJsonArray();
        MensagemJson[] mensagens = new MensagemJson[array.size()];
        for (int i = 0; i < mensagens.length; i++) mensagens[i] = ler(array.get(i).toString());
        return mensagens;
    }
}
