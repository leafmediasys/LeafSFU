package com.app.leafsfu.room;

import com.app.leafsfu.orchestration.SfuNode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Service;

@Service
public class RoomRegistry {
    private final ConcurrentMap<UUID, Room> rooms = new ConcurrentHashMap<>();

    public Room createRoom(SfuNode ownerNode) {
        return createRoom(UUID.randomUUID(), ownerNode);
    }

    public Room createRoom(UUID roomId, SfuNode ownerNode) {
        Room room = new Room(roomId, Instant.now(), ownerNode);
        rooms.put(roomId, room);
        return room;
    }

    public Room getOrCreate(UUID roomId, SfuNode ownerNode) {
        return rooms.computeIfAbsent(roomId,
                id -> new Room(id, Instant.now(), ownerNode));
    }

    public Optional<Room> find(UUID roomId) {
        return Optional.ofNullable(rooms.get(roomId));
    }

    public int activePeerCount() {
        return rooms.values().stream().mapToInt(Room::peerCount).sum();
    }

    public boolean delete(UUID roomId) {
        Room room = rooms.remove(roomId);
        if (room == null) {
            return false;
        }
        room.closeAll();
        return true;
    }
}
