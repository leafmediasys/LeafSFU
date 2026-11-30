package com.app.leafsfu.recording;

import java.time.Instant;
import java.util.UUID;

public final class RoomRecordingSession {
    private final String id = UUID.randomUUID().toString();
    private final UUID roomId;
    private final Instant startedAt = Instant.now();
    private String status = "STARTED";

    public RoomRecordingSession(UUID roomId) {
        this.roomId = roomId;
    }

    public String id() { return id; }
    public UUID roomId() { return roomId; }
    public Instant startedAt() { return startedAt; }
    public synchronized String status() { return status; }
    public synchronized void stop() { status = "STOPPED"; }
}
