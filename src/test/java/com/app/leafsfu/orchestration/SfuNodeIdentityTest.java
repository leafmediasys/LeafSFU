package com.app.leafsfu.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.app.leafsfu.room.RoomRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SfuNodeIdentityTest {

    @Test
    void reportsCurrentPeerCountAcrossRooms() {
        RoomRegistry rooms = new RoomRegistry();
        SfuNodeIdentity identity = new SfuNodeIdentity(
                "node-1", "http://localhost:445", "tcp://localhost:9444",
                100, 10, rooms);
        var firstRoom = rooms.createRoom(UUID.randomUUID(), null);
        var secondRoom = rooms.createRoom(UUID.randomUUID(), null);

        assertEquals(0, identity.node().capacity().activePeers());

        firstRoom.addPeer("peer-1");
        firstRoom.addPeer("peer-2");
        secondRoom.addPeer("peer-3");
        assertEquals(3, identity.node().capacity().activePeers());

        firstRoom.removePeer("peer-1");
        assertEquals(2, identity.node().capacity().activePeers());
    }
}
