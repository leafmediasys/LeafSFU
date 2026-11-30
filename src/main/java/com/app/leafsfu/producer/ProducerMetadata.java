package com.app.leafsfu.producer;

import java.util.UUID;

public record ProducerMetadata(
        UUID roomId,
        UUID producerId,
        String peerId,
        String nodeId,
        MediaKind kind) {
}
