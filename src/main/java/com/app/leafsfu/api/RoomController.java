package com.app.leafsfu.api;

import com.app.leafsfu.consumer.Consumer;
import com.app.leafsfu.media.MediaControlService;
import com.app.leafsfu.orchestration.JoinDecision;
import com.app.leafsfu.orchestration.RoomOrchestrator;
import com.app.leafsfu.producer.Producer;
import com.app.leafsfu.recording.RoomRecordingService;
import com.app.leafsfu.room.Room;
import com.app.leafsfu.room.RoomRegistry;
import com.app.leafsfu.signaling.BrowserSdpAdapterService;
import com.app.leafsfu.transport.TransportDirection;
import com.app.leafsfu.transport.WebRtcTransport;
import tools.jackson.databind.JsonNode;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/rooms")
public class RoomController {
    private final RoomRegistry rooms;
    private final RoomOrchestrator orchestrator;
    private final MediaControlService media;
    private final RoomRecordingService recordings;
    private final BrowserSdpAdapterService sdpAdapter;

    public RoomController(
            RoomRegistry rooms,
            RoomOrchestrator orchestrator,
            MediaControlService media,
            RoomRecordingService recordings,
            BrowserSdpAdapterService sdpAdapter) {
        this.rooms = rooms;
        this.orchestrator = orchestrator;
        this.media = media;
        this.recordings = recordings;
        this.sdpAdapter = sdpAdapter;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RoomResponse createRoom() {
        return toResponse(orchestrator.createRoom());
    }

    @GetMapping("/{roomId}")
    public RoomResponse getRoom(@PathVariable UUID roomId) {
        return toResponse(findRoom(roomId));
    }

    @DeleteMapping("/{roomId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRoom(@PathVariable UUID roomId) {
        if (!rooms.delete(roomId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found");
        }
        sdpAdapter.removeRoom(roomId);
    }

    @PutMapping("/{roomId}/peers/{peerId}")
    public RoomResponse joinRoom(
            @PathVariable UUID roomId,
            @PathVariable String peerId) {
        JoinDecision decision = orchestrator.evaluateJoin(roomId);
        if (decision.type() == JoinDecision.DecisionType.REJECT_CAPACITY) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, decision.reason());
        }
        if (decision.type() == JoinDecision.DecisionType.REDIRECT_TO_OWNER) {
            throw new ResponseStatusException(
                    HttpStatus.TEMPORARY_REDIRECT,
                    "Connect to " + decision.signalingEndpoint());
        }
        Room room = rooms.getOrCreate(roomId, orchestrator.owner(roomId).orElseThrow());
        room.addPeer(peerId);
        return toResponse(room);
    }

    @DeleteMapping("/{roomId}/peers/{peerId}")
    public RoomResponse leaveRoom(
            @PathVariable UUID roomId,
            @PathVariable String peerId) {
        media.removePeer(roomId, peerId);
        sdpAdapter.removePeer(roomId, peerId);
        return toResponse(findRoom(roomId));
    }

    @GetMapping("/{roomId}/producers")
    public List<ProducerInfo> listProducers(@PathVariable UUID roomId) {
        Room room = findRoom(roomId);
        return room.peers().entrySet().stream()
                .flatMap(entry -> entry.getValue().producers().values().stream()
                        .map(producer -> toProducerInfo(entry.getKey(), producer)))
                .toList();
    }

    @GetMapping("/{roomId}/webrtc-producers")
    public List<ProducerInfo> listWebRtcProducers(@PathVariable UUID roomId) {
        return listProducers(roomId);
    }

    @PostMapping("/{roomId}/peers/{peerId}/webrtc-transports")
    @ResponseStatus(HttpStatus.CREATED)
    public BrowserSdpAdapterService.WebRtcOfferResponse createWebRtcTransport(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @RequestBody SdpOfferRequest request) {
        findRoom(roomId);
        return sdpAdapter.handleOffer(
                roomId, peerId, request.sdp(), request.direction(),
                request.producerIds(), request.source());
    }

    @DeleteMapping("/{roomId}/peers/{peerId}/webrtc-transports/{transportId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void closeWebRtcTransport(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID transportId) {
        findRoom(roomId);
        media.removeProducersForTransport(roomId, peerId, transportId);
        sdpAdapter.removeTransport(transportId);
    }

    @PostMapping("/{roomId}/peers/{peerId}/producers/{producerId}/request-keyframe")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestKeyframe(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID producerId) {
        media.findProducer(roomId, peerId, producerId);
    }

    @PostMapping("/{roomId}/peers/{peerId}/transports")
    @ResponseStatus(HttpStatus.CREATED)
    public TransportResponse createTransport(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @RequestBody(required = false) TransportRequest request) {
        TransportDirection direction = request == null
                ? TransportDirection.SEND_AND_RECEIVE
                : request.direction();
        InetSocketAddress remoteAddress = request == null || request.remoteHost() == null
                ? null
                : new InetSocketAddress(request.remoteHost(), request.remotePort());
        WebRtcTransport transport =
                media.createTransport(roomId, peerId, direction, remoteAddress);
        return new TransportResponse(
                transport.id(), transport.direction(), transport.state(), transport.remoteAddress());
    }

    @PostMapping("/{roomId}/peers/{peerId}/transports/{transportId}/connect")
    public TransportResponse connectTransport(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID transportId) {
        return new TransportResponse(
                transportId, TransportDirection.SEND_AND_RECEIVE, "CONNECTED", null);
    }

    @PostMapping("/{roomId}/peers/{peerId}/producers")
    @ResponseStatus(HttpStatus.CREATED)
    public ProducerInfo createProducer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @RequestBody(required = false) ProducerRequest request) {
        JsonNode rtpParameters = request == null ? null : request.rtpParameters();
        JsonNode appData = request == null ? null : request.appData();
        Producer producer = media.createProducer(roomId, peerId, rtpParameters, appData);
        return toProducerInfo(peerId, producer);
    }

    @PostMapping("/{roomId}/peers/{peerId}/producers/{producerId}/pause")
    public ProducerInfo pauseProducer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID producerId) {
        Producer producer = media.findProducer(roomId, peerId, producerId);
        producer.pause();
        return toProducerInfo(peerId, producer);
    }

    @PostMapping("/{roomId}/peers/{peerId}/producers/{producerId}/resume")
    public ProducerInfo resumeProducer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID producerId) {
        Producer producer = media.findProducer(roomId, peerId, producerId);
        producer.resume();
        return toProducerInfo(peerId, producer);
    }

    @DeleteMapping("/{roomId}/peers/{peerId}/producers/{producerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeProducer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID producerId) {
        media.removeProducer(roomId, peerId, producerId);
    }

    @PostMapping("/{roomId}/peers/{peerId}/consumers")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsumerInfo createConsumer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @RequestBody ConsumerRequest request) {
        Consumer consumer = media.createConsumer(
                roomId, peerId, request.producerId(), request.rtpParameters());
        return new ConsumerInfo(
                consumer.id(), consumer.producerId(), consumer.state().name());
    }

    @PostMapping("/{roomId}/peers/{peerId}/consumers/{consumerId}/pause")
    public ConsumerInfo pauseConsumer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID consumerId) {
        Consumer consumer = media.findConsumer(roomId, peerId, consumerId);
        consumer.pause();
        return new ConsumerInfo(
                consumer.id(), consumer.producerId(), consumer.state().name());
    }

    @PostMapping("/{roomId}/peers/{peerId}/consumers/{consumerId}/resume")
    public ConsumerInfo resumeConsumer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID consumerId) {
        Consumer consumer = media.findConsumer(roomId, peerId, consumerId);
        consumer.resume();
        return new ConsumerInfo(
                consumer.id(), consumer.producerId(), consumer.state().name());
    }

    @DeleteMapping("/{roomId}/peers/{peerId}/consumers/{consumerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeConsumer(
            @PathVariable UUID roomId,
            @PathVariable String peerId,
            @PathVariable UUID consumerId) {
        media.removeConsumer(roomId, peerId, consumerId);
    }

    @PostMapping("/{roomId}/recordings/start")
    public Map<String, Object> startRecording(@PathVariable UUID roomId) {
        findRoom(roomId);
        String recordingId = recordings.start(roomId);
        return Map.of("recordingId", recordingId, "status", "STARTED");
    }

    @PostMapping("/{roomId}/recordings/stop")
    public RecordingSummary stopRecording(@PathVariable UUID roomId) {
        recordings.stop(roomId);
        return new RecordingSummary(roomId, null, null, 0, 0);
    }

    @GetMapping("/{roomId}/recordings/status")
    public Map<String, Object> recordingStatus(@PathVariable UUID roomId) {
        return Map.of("status", recordings.status(roomId));
    }

    @GetMapping("/{roomId}/recordings/download")
    public org.springframework.http.ResponseEntity<byte[]> downloadRecording(
            @PathVariable UUID roomId) {
        findRoom(roomId);
        return org.springframework.http.ResponseEntity
                .status(HttpStatus.NOT_IMPLEMENTED)
                .build();
    }

    private Room findRoom(UUID roomId) {
        return rooms.find(roomId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Room not found"));
    }

    private RoomResponse toResponse(Room room) {
        return new RoomResponse(
                room.id(), room.id(), room.createdAt(), room.ownerNode().id(),
                room.ownerNode().endpoint().toString(),
                room.peers().keySet());
    }

    private ProducerInfo toProducerInfo(String peerId, Producer producer) {
        JsonNode appData = producer.appData();
        String source = appData == null ? null : appData.path("source").asText(null);
        if (source == null || source.isBlank()) {
            source = appData == null ? null : appData.path("kind").asText(null);
        }
        if (source == null || source.isBlank()) {
            source = producer.source();
        }
        return new ProducerInfo(
                producer.id(),
                producer.id(),
                peerId,
                producer.kind().name().toLowerCase(java.util.Locale.ROOT),
                source == null || source.isBlank() ? producer.kind().name().toLowerCase(java.util.Locale.ROOT) : source,
                producer.state() == com.app.leafsfu.producer.ProducerState.ACTIVE,
                producer.state().name());
    }

    public record RoomResponse(
            UUID id,
            UUID roomId,
            java.time.Instant createdAt,
            String ownerNodeId,
            String ownerEndpoint,
            java.util.Set<String> peerIds) {
    }

    public record ProducerRequest(JsonNode rtpParameters, JsonNode appData) {
    }

    public record ProducerInfo(
            UUID id,
            UUID producerId,
            String peerId,
            String kind,
            String source,
            boolean active,
            String state) {
    }

    public record ConsumerRequest(UUID producerId, JsonNode rtpParameters) {
    }

    public record ConsumerInfo(UUID id, UUID producerId, String state) {
    }

    public record RecordingSummary(
            UUID roomId,
            String fileName,
            String mimeType,
            long fileSize,
            int durationSeconds) {
    }

    public record TransportRequest(
            TransportDirection direction,
            String remoteHost,
            int remotePort) {
    }

    public record TransportResponse(
            UUID id,
            TransportDirection direction,
            Object state,
            InetSocketAddress remoteAddress) {
    }

    public record SdpOfferRequest(
            String sdp,
            String direction,
            java.util.List<UUID> producerIds,
            String source) {
    }
}
