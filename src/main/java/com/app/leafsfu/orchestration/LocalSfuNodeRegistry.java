package com.app.leafsfu.orchestration;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

@Repository
@Primary
@ConditionalOnProperty(name = "sfu.memcached.enabled", havingValue = "false", matchIfMissing = true)
public class LocalSfuNodeRegistry implements SfuNodeRegistry {
    private final ConcurrentHashMap<String, SfuNode> nodes = new ConcurrentHashMap<>();

    @Override
    public void register(SfuNode node) {
        nodes.put(node.id(), withHeartbeat(node));
    }

    @Override
    public void heartbeat(String nodeId) {
        nodes.computeIfPresent(nodeId, (id, node) ->
                new SfuNode(node.id(), node.endpoint(), node.relayEndpoint(),
                        node.status(), node.capacity(), Instant.now()));
    }

    @Override
    public Optional<SfuNode> find(String nodeId) {
        return Optional.ofNullable(nodes.get(nodeId));
    }

    @Override
    public List<SfuNode> findLiveNodes() {
        Instant cutoff = Instant.now().minusSeconds(30);
        return nodes.values().stream()
                .filter(node -> node.heartbeatAt().isAfter(cutoff))
                .toList();
    }

    @Override
    public void remove(String nodeId) {
        nodes.remove(nodeId);
    }

    private SfuNode withHeartbeat(SfuNode node) {
        return new SfuNode(node.id(), node.endpoint(), node.relayEndpoint(),
                node.status(), node.capacity(), Instant.now());
    }
}
