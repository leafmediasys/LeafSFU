package com.app.leafsfu.transport;

public record IceCandidateInfo(
        String foundation,
        String protocol,
        String address,
        int port,
        String type) {
}
