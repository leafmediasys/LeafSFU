package com.app.leafsfu.transport;

import java.net.InetSocketAddress;
import java.util.Arrays;

public record ReceivedMediaPacket(
        InetSocketAddress sender,
        byte[] payload,
        boolean rtcp) {

    public ReceivedMediaPacket {
        payload = payload == null ? new byte[0] : Arrays.copyOf(payload, payload.length);
    }

    @Override
    public byte[] payload() {
        return Arrays.copyOf(payload, payload.length);
    }
}
