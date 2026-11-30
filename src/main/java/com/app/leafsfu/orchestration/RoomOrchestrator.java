package com.app.leafsfu.orchestration;

import com.app.leafsfu.room.Room;
import com.app.leafsfu.room.RoomRegistry;
import java.util.Comparator;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class RoomOrchestrator {
    private final RoomRegistry roomRegistry;
    private final SfuNodeIdentity nodeIdentity;
    private final SfuNodeRegistry nodeRegistry;
    private final RoomDirectory roomDirectory;

    public RoomOrchestrator(
            RoomRegistry roomRegistry,
            SfuNodeIdentity nodeIdentity,
            SfuNodeRegistry nodeRegistry,
            RoomDirectory roomDirectory) {
        this.roomRegistry = roomRegistry;
        this.nodeIdentity = nodeIdentity;
        this.nodeRegistry = nodeRegistry;
        this.roomDirectory = roomDirectory;
    }

    public Room createRoom() {
        SfuNode selected = nodeRegistry.findLiveNodes().stream()
                .filter(node -> node.status() == SfuNodeStatus.HEALTHY)
                .min(Comparator.comparingDouble(node -> node.capacity().loadFactor()))
                .orElse(nodeIdentity.node());
        UUID roomId = UUID.randomUUID();
        SfuNode owner = roomDirectory.claimOwner(roomId, selected);
        return roomRegistry.createRoom(roomId, owner);
    }

    public JoinDecision evaluateJoin(UUID roomId) {
        SfuNode local = nodeIdentity.node();
        SfuNode owner = roomDirectory.getOwner(roomId).orElseGet(() ->
                roomDirectory.claimOwner(roomId, local));

        if (owner.id().equals(local.id())) {
            return local.canAcceptPeers()
                    ? JoinDecision.acceptLocal(roomId, local)
                    : JoinDecision.reject(roomId, "SFU node is at peer capacity");
        }
        if (owner.canAcceptPeers()) {
            return JoinDecision.redirect(roomId, owner);
        }
        if (local.canAcceptPeers() && owner.canAcceptRelays()) {
            return JoinDecision.serveViaRelay(roomId, local, owner);
        }
        return JoinDecision.reject(roomId, "No node or relay capacity is available");
    }

    public java.util.Optional<SfuNode> owner(UUID roomId) {
        return roomDirectory.getOwner(roomId);
    }
}
