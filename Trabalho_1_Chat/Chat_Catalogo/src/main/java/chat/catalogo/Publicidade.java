package chat.catalogo;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Avisos UDP contêm somente o identificador de uma imagem pública. */
// Contrato multicast compartilhado: um ID escolhe a mesma propaganda nos clientes.
public final class Publicidade {
    public static final String GRUPO = "239.255.42.42";
    public static final int PORTA = 6789;
    private static final String[] IMAGENS = {"propagandas/1.png", "propagandas/2.png"};

    private Publicidade() {}

    public static String imagem(String id) {
        return switch (id) {
            case "1" -> IMAGENS[0];
            case "2" -> IMAGENS[1];
            default -> null;
        };
    }

    public static MulticastSocket emissor() throws IOException {
        MulticastSocket socket = new MulticastSocket();
        try {
            configurar(socket);
            socket.setTimeToLive(1);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    public static MulticastSocket receptor() throws IOException {
        MulticastSocket socket = new MulticastSocket(null);
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(PORTA));
            NetworkInterface rede = configurar(socket);
            socket.joinGroup(new InetSocketAddress(GRUPO, PORTA), rede);
            socket.setSoTimeout(1000);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private static NetworkInterface configurar(MulticastSocket socket) throws IOException {
        String ip = System.getProperty("chat.multicast.interface", "");
        if (!ip.isBlank()) {
            NetworkInterface rede = NetworkInterface.getByInetAddress(InetAddress.getByName(ip));
            if (rede == null) throw new IOException("Interface multicast inexistente");
            socket.setNetworkInterface(rede);
            return rede;
        }
        return null;
    }

    public static void enviar(MulticastSocket socket, String id) throws IOException {
        byte[] dados = id.getBytes(StandardCharsets.US_ASCII);
        socket.send(new DatagramPacket(dados, dados.length, InetAddress.getByName(GRUPO), PORTA));
    }

    public static String receber(MulticastSocket socket) throws IOException {
        DatagramPacket pacote = new DatagramPacket(new byte[16], 16);
        socket.receive(pacote);
        String id = new String(pacote.getData(), 0, pacote.getLength(), StandardCharsets.US_ASCII);
        return imagem(id) != null ? id : null;
    }
}
