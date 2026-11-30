package com.app.leafsfu.room;

import com.app.leafsfu.orchestration.SfuNode;
import com.app.leafsfu.peer.Peer;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class Room {
    private final UUID id;
    private final Instant createdAt;
    private final SfuNode ownerNode;
    private final Map<String, Peer> peers = new ConcurrentHashMap<>();

    public Room(UUID id, Instant createdAt, SfuNode ownerNode) {
        this.id = id;
        this.createdAt = createdAt;
        this.ownerNode = ownerNode;
    }

    public UUID id() { return id; }
    public Instant createdAt() { return createdAt; }
    public SfuNode ownerNode() { return ownerNode; }
    public Map<String, Peer> peers() { return Map.copyOf(peers); }
    public int peerCount() { return peers.size(); }

    public Peer addPeer(String peerId) {
        return peers.computeIfAbsent(peerId, Peer::new);
    }

    public Peer removePeer(String peerId) {
        Peer peer = peers.remove(peerId);
        if (peer != null) {
            peer.closeAll();
        }
        return peer;
    }

    public void closeAll() {
        peers.values().forEach(Peer::closeAll);
        peers.clear();
    }
}
