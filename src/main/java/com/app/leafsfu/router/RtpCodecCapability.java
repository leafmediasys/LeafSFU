package com.app.leafsfu.router;

public record RtpCodecCapability(
        int payloadType,
        String mimeType,
        int clockRate,
        Integer channels) {
}
