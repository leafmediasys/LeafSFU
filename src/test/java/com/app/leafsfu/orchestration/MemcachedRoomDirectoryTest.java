package com.app.leafsfu.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.app.leafsfu.coordination.MemcachedSupport.MemcachedStore;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class MemcachedRoomDirectoryTest {

    private final MemcachedStore memcached = mock(MemcachedStore.class);
    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final MemcachedRoomDirectory directory =
            new MemcachedRoomDirectory(memcached, objectMapper);

    @Test
    void claimsRoomOwnerAtomicallyWithTtl() {
        UUID roomId = UUID.randomUUID();
        SfuNode owner = node("node-a");
        when(memcached.add(eq("sfu:meeting:" + roomId + ":owner"), eq(86400), anyString()))
                .thenReturn(true);

        assertEquals(owner, directory.claimOwner(roomId, owner));

        verify(memcached).add(eq("sfu:meeting:" + roomId + ":owner"), eq(86400), anyString());
    }

    @Test
    void returnsExistingOwnerWhenAnotherNodeClaimedTheRoom() throws Exception {
        UUID roomId = UUID.randomUUID();
        SfuNode existingOwner = node("node-a");
        when(memcached.add(eq("sfu:meeting:" + roomId + ":owner"), eq(86400), anyString()))
                .thenReturn(false);
        when(memcached.get("sfu:meeting:" + roomId + ":owner"))
                .thenReturn(objectMapper.writeValueAsString(existingOwner));

        assertEquals(existingOwner, directory.claimOwner(roomId, node("node-b")));
    }

    private SfuNode node(String id) {
        return new SfuNode(
                id,
                URI.create("http://" + id + ":445"),
                URI.create("tcp://" + id + ":9444"),
                SfuNodeStatus.HEALTHY,
                new SfuNodeCapacity(100, 0, 20, 0),
                Instant.now());
    }
}
