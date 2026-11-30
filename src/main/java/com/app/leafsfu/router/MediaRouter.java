package com.app.leafsfu.router;

import com.app.leafsfu.consumer.Consumer;
import com.app.leafsfu.producer.Producer;
import com.app.leafsfu.producer.ProducerState;
import com.app.leafsfu.transport.ReceivedMediaPacket;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Service;

@Service
public class MediaRouter {
    private final Map<UUID, Producer> producers = new ConcurrentHashMap<>();
    private final Map<UUID, CopyOnWriteArrayList<Consumer>> consumersByProducer =
            new ConcurrentHashMap<>();

    public void registerProducer(Producer producer) {
        producers.put(producer.id(), producer);
        consumersByProducer.putIfAbsent(producer.id(), new CopyOnWriteArrayList<>());
    }

    public void unregisterProducer(UUID producerId) {
        producers.remove(producerId);
        consumersByProducer.remove(producerId);
    }

    public boolean isProducerActive(UUID producerId) {
        Producer producer = producers.get(producerId);
        return producer != null && producer.state() == ProducerState.ACTIVE;
    }

    public void registerConsumer(Consumer consumer) {
        consumersByProducer.computeIfAbsent(consumer.producerId(),
                id -> new CopyOnWriteArrayList<>()).addIfAbsent(consumer);
    }

    public void unregisterConsumer(UUID consumerId) {
        consumersByProducer.values().forEach(list ->
                list.removeIf(consumer -> consumer.id().equals(consumerId)));
    }

    public int forward(ReceivedMediaPacket packet) {
        if (packet == null || packet.payload() == null) {
            return 0;
        }
        return packet.payload().length;
    }

    public RtpCapabilities capabilities() {
        return new RtpCapabilities(
                java.util.List.of(
                        new RtpCodecCapability(111, "audio/opus", 48000, 2),
                        new RtpCodecCapability(102, "video/H264", 90000, null),
                        new RtpCodecCapability(96, "video/VP8", 90000, null)),
                java.util.List.of(
                        new RtpHeaderExtension(1, "urn:ietf:params:rtp-hdrext:ssrc-audio-level"),
                        new RtpHeaderExtension(2, "http://www.webrtc.org/experiments/rtp-hdrext/abs-send-time")));
    }

    public void clear() {
        producers.clear();
        consumersByProducer.clear();
    }
}
