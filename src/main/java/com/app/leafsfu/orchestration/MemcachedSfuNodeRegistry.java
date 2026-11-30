package com.app.leafsfu.orchestration;

import com.app.leafsfu.coordination.MemcachedIndex;
import com.app.leafsfu.coordination.MemcachedSupport.MemcachedStore;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import net.spy.memcached.CASResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "sfu.memcached.enabled", havingValue = "true")
public class MemcachedSfuNodeRegistry implements SfuNodeRegistry {
    private static final int NODE_TTL_SECONDS = 30;
    private static final String NODE_INDEX_KEY = "sfu:nodes";

    private final MemcachedStore memcached;
    private final MemcachedIndex index;
    private final ObjectMapper objectMapper;

    public MemcachedSfuNodeRegistry(
            MemcachedStore memcached, MemcachedIndex index, ObjectMapper objectMapper) {
        this.memcached = memcached;
        this.index = index;
        this.objectMapper = objectMapper;
    }

    @Override
    public void register(SfuNode node) {
        put(withHeartbeat(node));
        index.add(NODE_INDEX_KEY, node.id());
    }

    @Override
    public void heartbeat(String nodeId) {
        find(nodeId).ifPresent(node -> put(new SfuNode(
                node.id(), node.endpoint(), node.relayEndpoint(), node.status(),
                node.capacity(), Instant.now())));
    }

    @Override
    public Optional<SfuNode> find(String nodeId) {
        String value = memcached.get(nodeKey(nodeId));
        if (value == null) {
            return Optional.empty();
        }
        try {
            SfuNode node = objectMapper.readValue(value, SfuNode.class);
            return node.heartbeatAt().isAfter(Instant.now().minusSeconds(NODE_TTL_SECONDS))
                    ? Optional.of(node)
                    : Optional.empty();
        } catch (JacksonException exception) {
            throw new IllegalStateException("Invalid Memcached SFU node entry", exception);
        }
    }

    @Override
    public List<SfuNode> findLiveNodes() {
        return index.get(NODE_INDEX_KEY).stream()
                .map(nodeId -> find(nodeId)
                        .map(Optional::of)
                        .orElseGet(() -> {
                            index.remove(NODE_INDEX_KEY, nodeId);
                            return Optional.<SfuNode>empty();
                        }))
                .flatMap(Optional::stream)
                .toList();
    }

    @Override
    public void remove(String nodeId) {
        memcached.delete(nodeKey(nodeId));
        index.remove(NODE_INDEX_KEY, nodeId);
    }

    private void put(SfuNode node) {
        try {
            memcached.set(
                    nodeKey(node.id()),
                    NODE_TTL_SECONDS,
                    objectMapper.writeValueAsString(node));
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize SFU node", exception);
        }
    }

    private SfuNode withHeartbeat(SfuNode node) {
        return new SfuNode(node.id(), node.endpoint(), node.relayEndpoint(),
                node.status(), node.capacity(), Instant.now());
    }

    private String nodeKey(String nodeId) {
        return "sfu:node:" + nodeId;
    }
}
