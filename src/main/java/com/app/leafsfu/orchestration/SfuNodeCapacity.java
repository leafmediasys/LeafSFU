package com.app.leafsfu.orchestration;

public record SfuNodeCapacity(
        int maxPeers,
        int activePeers,
        int maxRelays,
        int activeRelays) {

    public boolean hasPeerCapacity() {
        return activePeers < maxPeers;
    }

    public boolean hasRelayCapacity() {
        return activeRelays < maxRelays;
    }

    public double loadFactor() {
        int peersFactor = maxPeers == 0 ? 100 : activePeers * 100 / maxPeers;
        int relayFactor = maxRelays == 0 ? 100 : activeRelays * 100 / maxRelays;
        return (peersFactor + relayFactor) / 2.0;
    }

    public SfuNodeCapacity withActivePeers(int value) {
        return new SfuNodeCapacity(maxPeers, value, maxRelays, activeRelays);
    }

    public SfuNodeCapacity withActiveRelays(int value) {
        return new SfuNodeCapacity(maxPeers, activePeers, maxRelays, value);
    }
}
