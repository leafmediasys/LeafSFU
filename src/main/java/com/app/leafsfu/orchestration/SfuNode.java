package com.app.leafsfu.orchestration;

import java.net.URI;
import java.time.Instant;

public record SfuNode(
        String id,
        URI endpoint,
        URI relayEndpoint,
        SfuNodeStatus status,
        SfuNodeCapacity capacity,
        Instant heartbeatAt) {

    public boolean canAcceptPeers() {
        return status == SfuNodeStatus.HEALTHY && capacity.hasPeerCapacity();
    }

    public boolean canAcceptRelays() {
        return status != SfuNodeStatus.UNAVAILABLE && capacity.hasRelayCapacity();
    }
}
