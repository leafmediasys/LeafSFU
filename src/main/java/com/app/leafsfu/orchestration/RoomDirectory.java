package com.app.leafsfu.orchestration;

import java.util.Optional;
import java.util.UUID;

public interface RoomDirectory {
    Optional<SfuNode> getOwner(UUID roomId);
    SfuNode claimOwner(UUID roomId, SfuNode owner);
    void remove(UUID roomId);
}
