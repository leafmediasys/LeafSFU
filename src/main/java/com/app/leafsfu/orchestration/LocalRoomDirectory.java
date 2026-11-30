package com.app.leafsfu.orchestration;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

@Repository
@Primary
@ConditionalOnProperty(name = "sfu.memcached.enabled", havingValue = "false", matchIfMissing = true)
public class LocalRoomDirectory implements RoomDirectory {
    private final ConcurrentHashMap<UUID, SfuNode> owners = new ConcurrentHashMap<>();

    @Override
    public Optional<SfuNode> getOwner(UUID roomId) {
        return Optional.ofNullable(owners.get(roomId));
    }

    @Override
    public SfuNode claimOwner(UUID roomId, SfuNode owner) {
        return owners.computeIfAbsent(roomId, id -> owner);
    }

    @Override
    public void remove(UUID roomId) {
        owners.remove(roomId);
    }
}
