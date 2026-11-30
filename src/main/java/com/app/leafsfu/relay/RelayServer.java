package com.app.leafsfu.relay;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RelayServer {
    private static final Logger LOGGER = LoggerFactory.getLogger(RelayServer.class);
    private final int port;
    private final String secret;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final AtomicBoolean running = new AtomicBoolean();
    private final Map<UUID, Set<ClientSession>> subscriptions = new ConcurrentHashMap<>();
    private ServerSocket serverSocket;

    public RelayServer(
            @Value("${sfu.relay.port}") int port,
            @Value("${sfu.relay.cluster-secret}") String secret) {
        this.port = port;
        this.secret = secret;
    }

    @PostConstruct
    public void start() {
        if (port <= 0) {
            return;
        }
        executor.submit(() -> {
            try {
                serverSocket = new ServerSocket(port);
                running.set(true);
                LOGGER.info("Inter-SFU TCP relay started on port {}", port);
                while (running.get()) {
                    Socket socket = serverSocket.accept();
                    executor.submit(() -> handle(socket));
                }
            } catch (IOException exception) {
                if (running.get()) {
                    LOGGER.error("Relay server stopped", exception);
                }
            }
        });
    }

    private void handle(Socket socket) {
        ClientSession session = new ClientSession(socket);
        try {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            RelayPacket auth = RelayPacket.readFrom(in);
            String supplied = new String(auth.payload(), StandardCharsets.UTF_8);
            if (auth.type() != RelayPacket.AUTH_REQUEST || !secret.equals(supplied)) {
                new RelayPacket(RelayPacket.AUTH_RESPONSE, null, null, new byte[]{0}).writeTo(out);
                socket.close();
                return;
            }
            new RelayPacket(RelayPacket.AUTH_RESPONSE, null, null, new byte[]{1}).writeTo(out);
            while (running.get() && !socket.isClosed()) {
                RelayPacket packet = RelayPacket.readFrom(in);
                if (packet.type() == RelayPacket.SUBSCRIBE) {
                    subscriptions.computeIfAbsent(packet.producerId(),
                            id -> new CopyOnWriteArraySet<>()).add(session);
                } else if (packet.type() == RelayPacket.UNSUBSCRIBE) {
                    Set<ClientSession> subscribers = subscriptions.get(packet.producerId());
                    if (subscribers != null) {
                        subscribers.remove(session);
                    }
                }
            }
        } catch (IOException exception) {
            LOGGER.debug("Relay client disconnected: {}", exception.getMessage());
        } finally {
            subscriptions.values().forEach(subscribers -> subscribers.remove(session));
            session.close();
        }
    }

    public void broadcastMedia(UUID roomId, UUID producerId, byte[] media) {
        Set<ClientSession> subscribers = subscriptions.get(producerId);
        if (subscribers == null) {
            return;
        }
        RelayPacket packet = new RelayPacket(RelayPacket.MEDIA, roomId, producerId, media);
        subscribers.forEach(session -> session.send(packet));
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
        executor.shutdownNow();
    }

    private static final class ClientSession {
        private final Socket socket;
        private final DataOutputStream out;
        private final Object writeLock = new Object();

        private ClientSession(Socket socket) {
            this.socket = socket;
            try {
                this.out = new DataOutputStream(socket.getOutputStream());
            } catch (IOException exception) {
                throw new IllegalStateException(exception);
            }
        }

        private void send(RelayPacket packet) {
            synchronized (writeLock) {
                try {
                    packet.writeTo(out);
                } catch (IOException exception) {
                    close();
                }
            }
        }

        private void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
