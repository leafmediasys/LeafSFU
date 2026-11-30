package com.app.leafsfu.transport;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.app.leafsfu.router.MediaRouter;

@Component
public class TcpSocketEndpoint {
    private static final Logger LOGGER = LoggerFactory.getLogger(TcpSocketEndpoint.class);
    private final int port;
    private final int mediaPort;
    private final String transport;
    private final MediaRouter router;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final AtomicBoolean running = new AtomicBoolean();
    private ServerSocket serverSocket;

    public TcpSocketEndpoint(
            @Value("${sfu.control.tcp-port}") int port,
            @Value("${sfu.media.tcp-port}") int mediaPort,
            @Value("${sfu.media.transport}") String transport,
            MediaRouter router) {
        this.port = port;
        this.mediaPort = mediaPort;
        this.transport = transport;
        this.router = router;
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
                LOGGER.info("TCP control endpoint started on port {}", port);
                while (running.get()) {
                    Socket client = serverSocket.accept();
                    executor.submit(() -> handleClient(client));
                }
            } catch (IOException exception) {
                if (running.get()) {
                    LOGGER.error("TCP control endpoint stopped", exception);
                }
            }
        });
        if ("TCP".equalsIgnoreCase(transport)) {
            executor.submit(this::acceptMediaLoop);
        }
    }

    private void acceptMediaLoop() {
        try (ServerSocket mediaServer = new ServerSocket(mediaPort)) {
            LOGGER.info("TCP media endpoint started on port {}", mediaPort);
            while (running.get()) {
                Socket client = mediaServer.accept();
                executor.submit(() -> handleMediaClient(client));
            }
        } catch (IOException exception) {
            if (running.get()) {
                LOGGER.error("TCP media endpoint stopped", exception);
            }
        }
    }

    private void handleMediaClient(Socket socket) {
        try (socket;
             DataInputStream input = new DataInputStream(socket.getInputStream())) {
            while (running.get()) {
                int length = input.readInt();
                if (length < 0 || length > 8 * 1024 * 1024) {
                    throw new IOException("Invalid RTP frame length");
                }
                byte[] payload = input.readNBytes(length);
                if (payload.length != length) {
                    throw new IOException("Incomplete RTP frame");
                }
                boolean rtcp = payload.length >= 2
                        && (payload[1] & 0xff) >= 200
                        && (payload[1] & 0xff) <= 211;
                router.forward(new ReceivedMediaPacket(
                        new java.net.InetSocketAddress(
                                socket.getInetAddress(), socket.getPort()),
                        payload,
                        rtcp));
            }
        } catch (IOException exception) {
            LOGGER.debug("TCP media client closed: {}", exception.getMessage());
        }
    }

    private void handleClient(Socket socket) {
        try (socket;
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            reader.readLine();
        } catch (IOException exception) {
            LOGGER.debug("TCP control client closed: {}", exception.getMessage());
        }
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
}
