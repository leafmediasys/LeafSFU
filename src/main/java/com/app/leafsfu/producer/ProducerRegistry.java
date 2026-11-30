package com.app.leafsfu.producer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProducerRegistry {
    void register(UUID roomId, String peerId, Producer producer);
    Optional<ProducerMetadata> find(UUID producerId);
    List<ProducerMetadata> findByRoom(UUID roomId);
    void remove(UUID producerId);
}
