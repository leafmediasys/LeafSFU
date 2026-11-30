package com.app.leafsfu.producer;

import com.app.leafsfu.orchestration.SfuNodeIdentity;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

@Repository
@Primary
@ConditionalOnProperty(name = "sfu.memcached.enabled", havingValue = "false", matchIfMissing = true)
public class LocalProducerRegistry implements ProducerRegistry {
    private final Map<UUID, ProducerMetadata> metadata = new ConcurrentHashMap<>();
    private final SfuNodeIdentity identity;

    public LocalProducerRegistry(SfuNodeIdentity identity) {
        this.identity = identity;
    }

    @Override
    public void register(UUID roomId, String peerId, Producer producer) {
        metadata.put(producer.id(), new ProducerMetadata(
                roomId, producer.id(), peerId, identity.node().id(), producer.kind()));
    }

    @Override
    public Optional<ProducerMetadata> find(UUID producerId) {
        return Optional.ofNullable(metadata.get(producerId));
    }

    @Override
    public List<ProducerMetadata> findByRoom(UUID roomId) {
        return metadata.values().stream()
                .filter(item -> item.roomId().equals(roomId))
                .toList();
    }

    @Override
    public void remove(UUID producerId) {
        metadata.remove(producerId);
    }
}
