package com.app.leafsfu.relay;

@FunctionalInterface
public interface RelayFrameListener {
    void onFrame(RelayPacket packet);
}
