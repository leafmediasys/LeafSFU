package com.app.leafsfu.orchestration;

import com.app.leafsfu.coordination.MemcachedSupport.MemcachedStore;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "sfu.memcached.enabled", havingValue = "true")
public class MemcachedRoomDirectory implements RoomDirectory {
    private static final int OWNER_TTL_SECONDS = (int) Duration.ofHours(24).toSeconds();

    private final MemcachedStore memcached;
    private final ObjectMapper objectMapper;

    public MemcachedRoomDirectory(MemcachedStore memcached, ObjectMapper objectMapper) {
        this.memcached = memcached;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<SfuNode> getOwner(UUID roomId) {
        String value = memcached.get(ownerKey(roomId));
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(value, SfuNode.class));
        } catch (JacksonException exception) {
            throw new IllegalStateException("Invalid Memcached meeting owner", exception);
        }
    }

    @Override
    public SfuNode claimOwner(UUID roomId, SfuNode owner) {
        String key = ownerKey(roomId);
        String ownerJson = serialize(owner);
        for (int attempt = 0; attempt < 3; attempt++) {
            if (memcached.add(key, OWNER_TTL_SECONDS, ownerJson)) {
                return owner;
            }
            Optional<SfuNode> existingOwner = getOwner(roomId);
            if (existingOwner.isPresent()) {
                return existingOwner.get();
            }
        }
        throw new IllegalStateException("Could not claim Memcached room owner; ownership record kept expiring");
    }

    @Override
    public void remove(UUID roomId) {
        memcached.delete(ownerKey(roomId));
    }

    private String serialize(SfuNode owner) {
        try {
            return objectMapper.writeValueAsString(owner);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize SFU node", exception);
        }
    }

    private String ownerKey(UUID roomId) {
        return "sfu:meeting:" + roomId + ":owner";
    }
}
