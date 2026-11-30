package com.app.leafsfu.consumer;

import tools.jackson.databind.JsonNode;
import java.util.UUID;

public final class Consumer {
    private final UUID id;
    private final UUID producerId;
    private final UUID transportId;
    private final JsonNode rtpParameters;
    private ConsumerState state = ConsumerState.ACTIVE;

    public Consumer(UUID id, UUID producerId, UUID transportId, JsonNode rtpParameters) {
        this.id = id == null ? UUID.randomUUID() : id;
        this.producerId = java.util.Objects.requireNonNull(producerId);
        this.transportId = java.util.Objects.requireNonNull(transportId);
        this.rtpParameters = rtpParameters;
    }

    public UUID id() { return id; }
    public UUID producerId() { return producerId; }
    public UUID transportId() { return transportId; }
    public JsonNode rtpParameters() { return rtpParameters; }
    public synchronized ConsumerState state() { return state; }
    public synchronized void pause() { state = ConsumerState.PAUSED; }
    public synchronized void resume() { state = ConsumerState.ACTIVE; }
    public synchronized void close() { state = ConsumerState.CLOSED; }
}
