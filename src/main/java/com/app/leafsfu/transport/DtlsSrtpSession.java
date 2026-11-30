package com.app.leafsfu.transport;

import java.util.concurrent.atomic.AtomicReference;

public final class DtlsSrtpSession {
    private final DtlsSrtpIdentity identity;
    private final AtomicReference<DtlsTransportState> state =
            new AtomicReference<>(DtlsTransportState.NEW);
    private volatile byte[] srtpKey;
    private volatile byte[] srtpSalt;

    public DtlsSrtpSession(DtlsSrtpIdentity identity) {
        this.identity = identity;
    }

    public DtlsSrtpIdentity identity() {
        return identity;
    }

    public DtlsTransportState state() {
        return state.get();
    }

    public void startHandshake() {
        state.set(DtlsTransportState.HANDSHAKING);
    }

    public void setConnected(byte[] srtpKey, byte[] srtpSalt) {
        this.srtpKey = srtpKey == null ? null : srtpKey.clone();
        this.srtpSalt = srtpSalt == null ? null : srtpSalt.clone();
        state.set(DtlsTransportState.CONNECTED);
    }

    public byte[] srtpKey() {
        return srtpKey == null ? null : srtpKey.clone();
    }

    public byte[] srtpSalt() {
        return srtpSalt == null ? null : srtpSalt.clone();
    }

    public void fail() {
        state.set(DtlsTransportState.FAILED);
    }

    public void close() {
        state.set(DtlsTransportState.CLOSED);
    }
}
