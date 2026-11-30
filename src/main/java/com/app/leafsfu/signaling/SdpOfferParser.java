package com.app.leafsfu.signaling;

import java.util.ArrayList;
import java.util.List;

public final class SdpOfferParser {
    public List<SdpMediaSection> parse(String sdp) {
        List<SdpMediaSection> sections = new ArrayList<>();
        if (sdp == null) {
            return sections;
        }
        for (String line : sdp.split("\\R")) {
            String text = line.trim();
            if (!text.startsWith("m=")) {
                continue;
            }
            String[] parts = text.substring(2).split("\\s+", 4);
            if (parts.length >= 3) {
                sections.add(new SdpMediaSection(
                        parts[0], parsePort(parts[1]), parts[2],
                        parts.length == 4 ? parts[3] : ""));
            }
        }
        return sections;
    }

    private int parsePort(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }
}
