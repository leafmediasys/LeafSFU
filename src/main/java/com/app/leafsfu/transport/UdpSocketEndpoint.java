package com.app.leafsfu.transport;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class UdpSocketEndpoint {
    private static final Logger LOGGER = LoggerFactory.getLogger(UdpSocketEndpoint.class);

    private final int port;
    private final IceSessionRegistry iceSessions;
    private final DtlsSrtpSessionManager dtlsSessions;
    private final AtomicBoolean running = new AtomicBoolean();
    private DatagramSocket socket;
    private Thread receiveThread;

    public UdpSocketEndpoint(
            @Value("${sfu.media.udp-port}") int port,
            IceSessionRegistry iceSessions,
            DtlsSrtpSessionManager dtlsSessions) {
        this.port = port;
        this.iceSessions = iceSessions;
        this.dtlsSessions = dtlsSessions;
    }

    @PostConstruct
    public void start() {
        if (port <= 0) {
            return;
        }
        try {
            socket = new DatagramSocket(port);
            running.set(true);
            receiveThread = new Thread(this::receiveLoop, "sfu-udp-media");
            receiveThread.setDaemon(true);
            receiveThread.start();
            LOGGER.info("UDP media endpoint started on port {}", port);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start UDP media endpoint", exception);
        }
    }

    private void receiveLoop() {
        byte[] buffer = new byte[2048];
        while (running.get()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                byte[] payload = java.util.Arrays.copyOf(packet.getData(), packet.getLength());
                InetSocketAddress sender = new InetSocketAddress(
                        packet.getAddress(), packet.getPort());
                if (StunMessage.isStun(payload)) {
                    var response = iceSessions.handleBindingRequest(payload, sender);
                    if (response.isEmpty()) {
                        LOGGER.warn("Rejected STUN connectivity check from {} ({} bytes)",
                                sender, payload.length);
                        continue;
                    }
                    try {
                        send(sender, response.get());
                    } catch (IOException exception) {
                        LOGGER.warn("Could not send authenticated STUN response to {}: {}",
                                sender, exception.getMessage());
                    }
                    continue;
                }
                IceSessionRegistry.IceSession iceSession =
                        iceSessions.findNominatedAddress(sender).orElse(null);
                if (iceSession == null) {
                    continue;
                }
                dtlsSessions.receiveDatagram(sender, iceSession, payload);
            } catch (IOException exception) {
                if (running.get()) {
                    LOGGER.debug("UDP receive interrupted: {}", exception.getMessage());
                }
            }
        }
    }

    public void send(InetSocketAddress destination, byte[] payload) throws IOException {
        DatagramPacket packet = new DatagramPacket(
                payload, payload.length, destination.getAddress(), destination.getPort());
        socket.send(packet);
    }

    public int port() {
        return socket == null ? port : socket.getLocalPort();
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        if (socket != null) {
            socket.close();
        }
    }
}
