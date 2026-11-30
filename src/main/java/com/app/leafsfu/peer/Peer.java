package com.app.leafsfu.peer;

import com.app.leafsfu.consumer.Consumer;
import com.app.leafsfu.producer.Producer;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class Peer {
    private final String id;
    private final Map<UUID, Producer> producers = new ConcurrentHashMap<>();
    private final Map<UUID, Consumer> consumers = new ConcurrentHashMap<>();

    public Peer(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Peer ID is required");
        }
        this.id = id;
    }

    public String id() {
        return id;
    }

    public Map<UUID, Producer> producers() {
        return Map.copyOf(producers);
    }

    public Map<UUID, Consumer> consumers() {
        return Map.copyOf(consumers);
    }

    public Producer addProducer(Producer producer) {
        if (producers.putIfAbsent(producer.id(), producer) != null) {
            throw new IllegalStateException("Producer already belongs to peer");
        }
        return producer;
    }

    public Producer removeProducer(UUID id) {
        return producers.remove(id);
    }

    public Consumer addConsumer(Consumer consumer) {
        if (consumers.putIfAbsent(consumer.id(), consumer) != null) {
            throw new IllegalStateException("Consumer already belongs to peer");
        }
        return consumer;
    }

    public Consumer removeConsumer(UUID id) {
        return consumers.remove(id);
    }

    public void closeAll() {
        producers.values().forEach(Producer::close);
        consumers.values().forEach(Consumer::close);
        producers.clear();
        consumers.clear();
    }
}
