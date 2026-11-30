package com.app.leafsfu.transport;

import java.time.Instant;

public record MediaTransportStats(
        long packetsReceived,
        long packetsSent,
        long bytesReceived,
        long bytesSent,
        Instant measuredAt) {
}
