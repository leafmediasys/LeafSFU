package com.app.leafsfu.api;

import com.app.leafsfu.orchestration.SfuNode;
import com.app.leafsfu.orchestration.SfuNodeIdentity;
import com.app.leafsfu.orchestration.SfuNodeRegistry;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/nodes")
public class NodeController {
    private final SfuNodeIdentity identity;
    private final SfuNodeRegistry registry;

    public NodeController(SfuNodeIdentity identity, SfuNodeRegistry registry) {
        this.identity = identity;
        this.registry = registry;
    }

    @GetMapping
    public List<SfuNode> listNodes() {
        return registry.findLiveNodes();
    }

    @GetMapping("/self")
    public SfuNode self() {
        return identity.node();
    }

    @PostMapping("/heartbeat")
    public SfuNode heartbeat() {
        registry.register(identity.node());
        return identity.node();
    }
}
