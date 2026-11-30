package com.app.leafsfu.transport;

import java.net.InetSocketAddress;
import java.util.UUID;

public final class WebRtcTransport implements AutoCloseable {
    private final UUID id;
    private final TransportDirection direction;
    private final InetSocketAddress remoteAddress;
    private TransportState state = TransportState.NEW;

    public WebRtcTransport(UUID id, TransportDirection direction, InetSocketAddress remoteAddress) {
        this.id = id == null ? UUID.randomUUID() : id;
        this.direction = direction;
        this.remoteAddress = remoteAddress;
    }

    public UUID id() { return id; }
    public TransportDirection direction() { return direction; }
    public InetSocketAddress remoteAddress() { return remoteAddress; }
    public synchronized TransportState state() { return state; }
    public synchronized void connect() { state = TransportState.CONNECTED; }
    public synchronized void fail() { state = TransportState.FAILED; }

    @Override
    public synchronized void close() {
        state = TransportState.CLOSED;
    }
}
