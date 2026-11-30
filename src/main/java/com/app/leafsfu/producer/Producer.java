package com.app.leafsfu.producer;

import tools.jackson.databind.JsonNode;
import java.util.Objects;
import java.util.UUID;

public final class Producer {
    private final UUID id;
    private final UUID transportId;
    private final MediaKind kind;
    private final JsonNode rtpParameters;
    private final JsonNode appData;
    private final long ssrc;
    private final String source;
    private ProducerState state = ProducerState.ACTIVE;

    public Producer(UUID id, UUID transportId, MediaKind kind, JsonNode rtpParameters, JsonNode appData) {
        this(id, transportId, kind, rtpParameters, appData, 0,
                kind == null ? null : kind.name().toLowerCase(java.util.Locale.ROOT));
    }

    public Producer(
            UUID id,
            UUID transportId,
            MediaKind kind,
            JsonNode rtpParameters,
            JsonNode appData,
            long ssrc,
            String source) {
        this.id = id == null ? UUID.randomUUID() : id;
        this.transportId = Objects.requireNonNull(transportId);
        this.kind = Objects.requireNonNull(kind);
        this.rtpParameters = rtpParameters;
        this.appData = appData;
        this.ssrc = ssrc;
        this.source = source == null || source.isBlank()
                ? kind.name().toLowerCase(java.util.Locale.ROOT)
                : source;
    }

    public UUID id() { return id; }
    public UUID transportId() { return transportId; }
    public MediaKind kind() { return kind; }
    public JsonNode rtpParameters() { return rtpParameters; }
    public JsonNode appData() { return appData; }
    public long ssrc() { return ssrc; }
    public String source() { return source; }
    public synchronized ProducerState state() { return state; }
    public synchronized void pause() { state = ProducerState.PAUSED; }
    public synchronized void resume() { state = ProducerState.ACTIVE; }
    public synchronized void close() { state = ProducerState.CLOSED; }
}
