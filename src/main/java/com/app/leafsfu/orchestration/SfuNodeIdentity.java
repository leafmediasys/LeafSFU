package com.app.leafsfu.orchestration;

import com.app.leafsfu.room.RoomRegistry;
import java.net.URI;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SfuNodeIdentity {
    private final SfuNode node;
    private final RoomRegistry rooms;

    public SfuNodeIdentity(
            @Value("${sfu.node.id}") String id,
            @Value("${sfu.node.endpoint}") String endpoint,
            @Value("${sfu.relay.endpoint}") String relayEndpoint,
            @Value("${sfu.node.max-peers}") int maxPeers,
            @Value("${sfu.node.max-relays}") int maxRelays,
            RoomRegistry rooms) {
        node = new SfuNode(id, URI.create(endpoint), URI.create(relayEndpoint),
                SfuNodeStatus.HEALTHY,
                new SfuNodeCapacity(maxPeers, 0, maxRelays, 0),
                Instant.now());
        this.rooms = rooms;
    }

    public SfuNode node() {
        return new SfuNode(node.id(), node.endpoint(), node.relayEndpoint(), node.status(),
                node.capacity().withActivePeers(rooms.activePeerCount()), node.heartbeatAt());
    }
}
