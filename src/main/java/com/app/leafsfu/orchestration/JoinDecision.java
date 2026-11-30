package com.app.leafsfu.orchestration;

import java.util.UUID;

public record JoinDecision(
        DecisionType type,
        UUID roomId,
        String assignedNodeId,
        String signalingEndpoint,
        String relayEndpoint,
        String reason) {

    public enum DecisionType {
        ACCEPT_LOCAL,
        REDIRECT_TO_OWNER,
        SERVE_VIA_RELAY,
        REJECT_CAPACITY
    }

    public static JoinDecision acceptLocal(UUID roomId, SfuNode node) {
        return new JoinDecision(DecisionType.ACCEPT_LOCAL, roomId, node.id(),
                node.endpoint().toString(), null, null);
    }

    public static JoinDecision redirect(UUID roomId, SfuNode owner) {
        return new JoinDecision(DecisionType.REDIRECT_TO_OWNER, roomId, owner.id(),
                owner.endpoint().toString(), owner.relayEndpoint().toString(),
                "Connect to the room owner");
    }

    public static JoinDecision serveViaRelay(UUID roomId, SfuNode local, SfuNode owner) {
        return new JoinDecision(DecisionType.SERVE_VIA_RELAY, roomId, local.id(),
                local.endpoint().toString(), owner.relayEndpoint().toString(),
                "Serve media locally through an inter-node relay");
    }

    public static JoinDecision reject(UUID roomId, String reason) {
        return new JoinDecision(DecisionType.REJECT_CAPACITY, roomId, null, null, null, reason);
    }
}
