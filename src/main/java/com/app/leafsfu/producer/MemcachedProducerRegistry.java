package com.app.leafsfu.producer;

import com.app.leafsfu.coordination.MemcachedIndex;
import com.app.leafsfu.coordination.MemcachedSupport.MemcachedStore;
import com.app.leafsfu.orchestration.SfuNodeIdentity;
import com.app.leafsfu.orchestration.SfuNodeRegistry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "sfu.memcached.enabled", havingValue = "true")
public class MemcachedProducerRegistry implements ProducerRegistry {
    private static final String ROOM_INDEX_PREFIX = "sfu:room:";
    private static final String ROOM_INDEX_SUFFIX = ":producers";

    private final MemcachedStore memcached;
    private final MemcachedIndex index;
    private final ObjectMapper objectMapper;
    private final SfuNodeIdentity identity;
    private final SfuNodeRegistry nodeRegistry;

    public MemcachedProducerRegistry(
            MemcachedStore memcached,
            MemcachedIndex index,
            ObjectMapper objectMapper,
            SfuNodeIdentity identity,
            SfuNodeRegistry nodeRegistry) {
        this.memcached = memcached;
        this.index = index;
        this.objectMapper = objectMapper;
        this.identity = identity;
        this.nodeRegistry = nodeRegistry;
    }

    @Override
    public void register(UUID roomId, String peerId, Producer producer) {
        ProducerMetadata metadata = new ProducerMetadata(
                roomId, producer.id(), peerId, identity.node().id(), producer.kind());
        memcached.set(producerKey(producer.id()), 0, serialize(metadata));
        index.add(roomIndexKey(roomId), producer.id().toString());
    }

    @Override
    public Optional<ProducerMetadata> find(UUID producerId) {
        String value = memcached.get(producerKey(producerId));
        if (value == null) {
            return Optional.empty();
        }
        ProducerMetadata metadata = deserialize(value);
        if (nodeRegistry.find(metadata.nodeId()).isPresent()) {
            return Optional.of(metadata);
        }
        remove(metadata);
        return Optional.empty();
    }

    @Override
    public List<ProducerMetadata> findByRoom(UUID roomId) {
        String roomIndex = roomIndexKey(roomId);
        return index.get(roomIndex).stream()
                .map(UUID::fromString)
                .map(producerId -> {
                    Optional<ProducerMetadata> metadata = find(producerId);
                    if (metadata.isEmpty()) {
                        index.remove(roomIndex, producerId.toString());
                    }
                    return metadata;
                })
                .flatMap(Optional::stream)
                .toList();
    }

    @Override
    public void remove(UUID producerId) {
        String value = memcached.get(producerKey(producerId));
        memcached.delete(producerKey(producerId));
        if (value != null) {
            ProducerMetadata metadata = deserialize(value);
            index.remove(roomIndexKey(metadata.roomId()), producerId.toString());
        }
    }

    private void remove(ProducerMetadata metadata) {
        memcached.delete(producerKey(metadata.producerId()));
        index.remove(roomIndexKey(metadata.roomId()), metadata.producerId().toString());
    }

    private String serialize(ProducerMetadata metadata) {
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize producer metadata", exception);
        }
    }

    private ProducerMetadata deserialize(String value) {
        try {
            return objectMapper.readValue(value, ProducerMetadata.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Invalid Memcached producer metadata", exception);
        }
    }

    private String producerKey(UUID producerId) {
        return "sfu:producer:" + producerId;
    }

    private String roomIndexKey(UUID roomId) {
        return ROOM_INDEX_PREFIX + roomId + ROOM_INDEX_SUFFIX;
    }
}
