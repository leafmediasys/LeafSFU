package com.app.leafsfu.signaling;

public record SdpMediaSection(
        String media,
        int port,
        String protocol,
        String description) {
}
