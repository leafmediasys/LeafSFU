package com.app.leafsfu.transport;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicReference;

public final class IceTransportSession {
    private final UUIDTransportId id = new UUIDTransportId();
    private final AtomicReference<IceConnectionState> state =
            new AtomicReference<>(IceConnectionState.NEW);
    private volatile RemoteIceParameters remoteParameters;
    private volatile InetSocketAddress nominatedRemoteAddress;

    public String id() {
        return id.value();
    }

    public IceConnectionState state() {
        return state.get();
    }

    public void setRemoteParameters(RemoteIceParameters remoteParameters) {
        this.remoteParameters = remoteParameters;
        state.set(IceConnectionState.CHECKING);
    }

    public RemoteIceParameters remoteParameters() {
        return remoteParameters;
    }

    public void nominate(InetSocketAddress remoteAddress) {
        nominatedRemoteAddress = remoteAddress;
        state.set(IceConnectionState.CONNECTED);
    }

    public InetSocketAddress nominatedRemoteAddress() {
        return nominatedRemoteAddress;
    }

    public void disconnect() {
        state.set(IceConnectionState.DISCONNECTED);
    }

    public void close() {
        state.set(IceConnectionState.CLOSED);
    }

    private static final class UUIDTransportId {
        private final String value = java.util.UUID.randomUUID().toString();
        String value() {
            return value;
        }
    }
}
