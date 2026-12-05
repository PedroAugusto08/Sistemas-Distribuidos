package com.mycompany.chat_cliente_web;

import chat.catalogo.Publicidade;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;
import jakarta.websocket.OnOpen;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpoint;
import java.io.IOException;
import java.net.MulticastSocket;
import java.net.SocketTimeoutException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@WebListener
@ServerEndpoint("/publicidade")
public class PublicidadeWeb implements ServletContextListener {
    private static final Set<Session> clientes = ConcurrentHashMap.newKeySet();
    private static volatile String ultimo;
    private MulticastSocket socket;

    // A aplicação Web recebe multicast na rede e encaminha o ID aos navegadores por WebSocket.
    @Override public void contextInitialized(ServletContextEvent evento) {
        try {
            socket = Publicidade.receptor();
            Thread receptor = new Thread(() -> {
                while (!socket.isClosed()) {
                    try {
                        String id = Publicidade.receber(socket);
                        if (id == null) continue;
                        ultimo = id;
                        for (Session cliente : clientes) enviar(cliente, id);
                    } catch (SocketTimeoutException e) {
                        // Verifica encerramento.
                    } catch (IOException e) {
                        if (!socket.isClosed()) evento.getServletContext().log("Multicast indisponível", e);
                        break;
                    }
                }
            }, "publicidade-multicast");
            receptor.setDaemon(true);
            receptor.start();
        } catch (IOException e) {
            evento.getServletContext().log("Não foi possível receber publicidade", e);
        }
    }

    @Override public void contextDestroyed(ServletContextEvent evento) {
        if (socket != null) socket.close();
        for (Session cliente : clientes) {
            try { cliente.close(); } catch (IOException e) { /* Já encerrado. */ }
        }
        clientes.clear();
        ultimo = null;
    }

    @OnOpen public void abrir(Session sessao) throws IOException {
        if (!sessao.isSecure()) {
            sessao.close();
            return;
        }
        clientes.add(sessao);
        String id = ultimo;
        if (id != null) enviar(sessao, id);
    }

    @OnClose public void fechar(Session sessao) {
        clientes.remove(sessao);
    }

    @OnError public void erro(Session sessao, Throwable erro) {
        clientes.remove(sessao);
    }

    private static void enviar(Session sessao, String id) {
        try {
            if (sessao.isOpen()) sessao.getAsyncRemote().sendText(id, resultado -> {
                if (!resultado.isOK()) clientes.remove(sessao);
            });
        } catch (IllegalStateException e) {
            clientes.remove(sessao);
        }
    }
}
