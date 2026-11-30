package com.app.leafsfu.api;

import com.app.leafsfu.orchestration.SfuNodeIdentity;
import com.app.leafsfu.orchestration.SfuNode;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class HealthController {
    private final SfuNodeIdentity identity;
    private final String transport;
    private final boolean memcachedEnabled;

    public HealthController(
            SfuNodeIdentity identity,
            @Value("${sfu.media.transport}") String transport,
            @Value("${sfu.memcached.enabled}") boolean memcachedEnabled) {
        this.identity = identity;
        this.transport = transport;
        this.memcachedEnabled = memcachedEnabled;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        SfuNode node = identity.node();
        return Map.of(
                "status", "UP",
                "nodeId", node.id(),
                "endpoint", node.endpoint().toString(),
                "activePeers", node.capacity().activePeers(),
                "mediaTransport", transport.toUpperCase(),
                "memcachedEnabled", memcachedEnabled);
    }
}
