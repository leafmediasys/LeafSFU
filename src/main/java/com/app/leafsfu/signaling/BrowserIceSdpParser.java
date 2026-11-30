package com.app.leafsfu.signaling;

import java.util.ArrayList;
import java.util.List;

public final class BrowserIceSdpParser {
    public record IceCandidate(String foundation, String protocol, String address, int port, String type) {
    }

    public List<IceCandidate> parseCandidates(String sdp) {
        List<IceCandidate> candidates = new ArrayList<>();
        if (sdp == null) {
            return candidates;
        }
        for (String line : sdp.split("\\R")) {
            String text = line.trim();
            if (!text.startsWith("a=candidate:")) {
                continue;
            }
            String[] parts = text.substring("a=candidate:".length()).split("\\s+");
            if (parts.length >= 8) {
                candidates.add(new IceCandidate(
                        parts[0], parts[2], parts[4],
                        parsePort(parts[5]), parts[7]));
            }
        }
        return candidates;
    }

    private int parsePort(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }
}
