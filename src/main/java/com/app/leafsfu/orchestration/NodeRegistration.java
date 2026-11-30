package com.app.leafsfu.orchestration;

import jakarta.annotation.PostConstruct;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class NodeRegistration {
    private final SfuNodeIdentity identity;
    private final SfuNodeRegistry registry;

    public NodeRegistration(SfuNodeIdentity identity, SfuNodeRegistry registry) {
        this.identity = identity;
        this.registry = registry;
    }

    @PostConstruct
    public void register() {
        registry.register(identity.node());
    }

    @Scheduled(fixedDelayString = "${sfu.node.heartbeat-ms}")
    public void heartbeat() {
        registry.register(identity.node());
    }
}
