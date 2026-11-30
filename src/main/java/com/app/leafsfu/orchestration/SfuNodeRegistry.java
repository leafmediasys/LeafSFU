package com.app.leafsfu.orchestration;

import java.util.List;
import java.util.Optional;

public interface SfuNodeRegistry {
    void register(SfuNode node);
    void heartbeat(String nodeId);
    Optional<SfuNode> find(String nodeId);
    List<SfuNode> findLiveNodes();
    void remove(String nodeId);
}
