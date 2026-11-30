package com.app.leafsfu.relay;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RelayClient implements AutoCloseable {
    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private RelayFrameListener listener;

    public RelayClient(URI endpoint, String secret) throws IOException {
        socket = new Socket(endpoint.getHost(), endpoint.getPort());
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(socket.getOutputStream());
        new RelayPacket(RelayPacket.AUTH_REQUEST, null, null,
                secret.getBytes(StandardCharsets.UTF_8)).writeTo(out);
        RelayPacket response = RelayPacket.readFrom(in);
        if (response.type() != RelayPacket.AUTH_RESPONSE
                || response.payload().length != 1
                || response.payload()[0] != 1) {
            throw new IOException("Relay authentication failed");
        }
    }

    public void subscribe(UUID roomId, UUID producerId) throws IOException {
        new RelayPacket(RelayPacket.SUBSCRIBE, roomId, producerId, new byte[0]).writeTo(out);
    }

    public void unsubscribe(UUID roomId, UUID producerId) throws IOException {
        new RelayPacket(RelayPacket.UNSUBSCRIBE, roomId, producerId, new byte[0]).writeTo(out);
    }

    public void setListener(RelayFrameListener listener) {
        this.listener = listener;
        Thread thread = new Thread(this::readLoop, "sfu-relay-reader");
        thread.setDaemon(true);
        thread.start();
    }

    private void readLoop() {
        while (running.get()) {
            try {
                RelayPacket packet = RelayPacket.readFrom(in);
                if (packet.type() == RelayPacket.MEDIA && listener != null) {
                    listener.onFrame(packet);
                }
            } catch (IOException exception) {
                running.set(false);
            }
        }
    }

    @Override
    public void close() throws IOException {
        running.set(false);
        socket.close();
    }
}
