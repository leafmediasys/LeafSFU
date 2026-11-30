package com.app.leafsfu.media;

import com.app.leafsfu.consumer.Consumer;
import com.app.leafsfu.peer.Peer;
import com.app.leafsfu.producer.MediaKind;
import com.app.leafsfu.producer.Producer;
import com.app.leafsfu.producer.ProducerRegistry;
import com.app.leafsfu.room.Room;
import com.app.leafsfu.room.RoomRegistry;
import com.app.leafsfu.router.MediaRouter;
import com.app.leafsfu.transport.TransportDirection;
import com.app.leafsfu.transport.WebRtcTransport;
import tools.jackson.databind.JsonNode;
import java.net.InetSocketAddress;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class MediaControlService {
    private final RoomRegistry rooms;
    private final ProducerRegistry producerRegistry;
    private final MediaRouter router;

    public MediaControlService(
            RoomRegistry rooms,
            ProducerRegistry producerRegistry,
            MediaRouter router) {
        this.rooms = rooms;
        this.producerRegistry = producerRegistry;
        this.router = router;
    }

    public Producer createProducer(
            UUID roomId,
            String peerId,
            JsonNode rtpParameters,
            JsonNode appData) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.addPeer(peerId);
        MediaKind kind = appData != null && "video".equalsIgnoreCase(appData.path("kind").asText(""))
                ? MediaKind.VIDEO : MediaKind.AUDIO;
        Producer producer = new Producer(
                UUID.randomUUID(), UUID.randomUUID(), kind, rtpParameters, appData);
        peer.addProducer(producer);
        router.registerProducer(producer);
        producerRegistry.register(roomId, peerId, producer);
        return producer;
    }

    public Producer createWebRtcProducer(
            UUID roomId,
            String peerId,
            UUID transportId,
            MediaKind kind,
            long ssrc,
            String source) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.addPeer(peerId);
        Producer producer = new Producer(
                UUID.randomUUID(), transportId, kind, null, null, ssrc, source);
        peer.addProducer(producer);
        router.registerProducer(producer);
        producerRegistry.register(roomId, peerId, producer);
        return producer;
    }

    public Producer findProducer(UUID roomId, UUID producerId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        return room.peers().values().stream()
                .map(peer -> peer.producers().get(producerId))
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Producer not found"));
    }

    public java.util.Optional<Producer> findProducerIfPresent(UUID roomId, UUID producerId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        return room.peers().values().stream()
                .map(peer -> peer.producers().get(producerId))
                .filter(java.util.Objects::nonNull)
                .findFirst();
    }

    public Producer findProducer(UUID roomId, String peerId, UUID producerId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.peers().get(peerId);
        if (peer == null || !peer.producers().containsKey(producerId)) {
            throw new IllegalArgumentException("Producer not found");
        }
        return peer.producers().get(producerId);
    }

    public Producer removeProducer(UUID roomId, String peerId, UUID producerId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.peers().get(peerId);
        if (peer == null) {
            throw new IllegalArgumentException("Peer not found");
        }
        Producer producer = peer.removeProducer(producerId);
        if (producer != null) {
            producer.close();
            router.unregisterProducer(producerId);
            producerRegistry.remove(producerId);
        }
        return producer;
    }

    public void removeProducersForTransport(UUID roomId, String peerId, UUID transportId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.peers().get(peerId);
        if (peer == null) {
            return;
        }

        peer.producers().values().stream()
                .filter(producer -> producer.transportId().equals(transportId))
                .map(Producer::id)
                .toList()
                .forEach(producerId -> removeProducer(roomId, peerId, producerId));
    }

    public boolean removePeer(UUID roomId, String peerId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.peers().get(peerId);
        if (peer == null) {
            return false;
        }

        peer.producers().keySet().forEach(producerId -> removeProducer(roomId, peerId, producerId));
        peer.consumers().keySet().forEach(consumerId -> removeConsumer(roomId, peerId, consumerId));
        room.removePeer(peerId);
        return true;
    }

    public Consumer createConsumer(
            UUID roomId,
            String peerId,
            UUID producerId,
            JsonNode rtpParameters) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.addPeer(peerId);
        Consumer consumer = new Consumer(
                UUID.randomUUID(), producerId, UUID.randomUUID(), rtpParameters);
        peer.addConsumer(consumer);
        router.registerConsumer(consumer);
        return consumer;
    }

    public Consumer findConsumer(UUID roomId, String peerId, UUID consumerId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.peers().get(peerId);
        if (peer == null || !peer.consumers().containsKey(consumerId)) {
            throw new IllegalArgumentException("Consumer not found");
        }
        return peer.consumers().get(consumerId);
    }

    public Consumer removeConsumer(UUID roomId, String peerId, UUID consumerId) {
        Room room = rooms.find(roomId)
                .orElseThrow(() -> new IllegalArgumentException("Room not found"));
        Peer peer = room.peers().get(peerId);
        if (peer == null) {
            throw new IllegalArgumentException("Peer not found");
        }
        Consumer consumer = peer.removeConsumer(consumerId);
        if (consumer != null) {
            consumer.close();
            router.unregisterConsumer(consumerId);
        }
        return consumer;
    }

    public WebRtcTransport createTransport(
            UUID roomId,
            String peerId,
            TransportDirection direction,
            InetSocketAddress remoteAddress) {
        rooms.find(roomId).orElseThrow(() -> new IllegalArgumentException("Room not found"));
        rooms.find(roomId).get().addPeer(peerId);
        return new WebRtcTransport(UUID.randomUUID(), direction, remoteAddress);
    }
}
