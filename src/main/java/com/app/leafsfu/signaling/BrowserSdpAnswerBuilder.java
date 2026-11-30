package com.app.leafsfu.signaling;

import java.util.ArrayList;
import java.util.List;
import com.app.leafsfu.transport.IceSessionRegistry.MediaTrack;
import com.app.leafsfu.transport.IceSessionRegistry.IceSession;

public final class BrowserSdpAnswerBuilder {
    private final String hostAddress;
    private final String addressType;
    private final int mediaPort;
    private final String fingerprint;

    public BrowserSdpAnswerBuilder(
            String hostAddress,
            int mediaPort,
            String fingerprint) {
        this.hostAddress = normalizeHostAddress(hostAddress);
        this.addressType = this.hostAddress.indexOf(':') >= 0 ? "IP6" : "IP4";
        this.mediaPort = mediaPort;
        this.fingerprint = fingerprint;
    }

    public String buildAnswer(String offerSdp, IceSession iceSession, List<MediaTrack> tracks) {
        return buildAnswer(offerSdp, iceSession, tracks, null);
    }

    public String buildAnswer(
            String offerSdp,
            IceSession iceSession,
            List<MediaTrack> tracks,
            String operation) {
        if (offerSdp == null || offerSdp.isBlank()) {
            return "";
        }
        if (iceSession == null) {
            throw new IllegalArgumentException("ICE session is required");
        }

        List<MediaSection> sections = parseSections(offerSdp);
        List<String> bundledMids = sections.stream()
                .filter(MediaSection::accepted)
                .map(section -> section.mid)
                .filter(mid -> mid != null)
                .toList();
        StringBuilder answer = new StringBuilder()
                .append("v=0\r\n")
                .append("o=- 0 0 IN ").append(addressType).append(' ').append(hostAddress).append("\r\n")
                .append("s=SFU\r\n")
                .append("t=0 0\r\n");
        if (!bundledMids.isEmpty()) {
            answer.append("a=group:BUNDLE ").append(String.join(" ", bundledMids)).append("\r\n");
        }
        answer.append("a=ice-lite\r\n")
                .append("a=ice-ufrag:").append(iceSession.ufrag()).append("\r\n")
                .append("a=ice-pwd:").append(iceSession.password()).append("\r\n")
                .append("a=fingerprint:sha-256 ").append(fingerprint).append("\r\n")
                .append("a=setup:passive\r\n");

        for (int i = 0; i < sections.size(); i++) {
            MediaTrack track = tracks != null && i < tracks.size() ? tracks.get(i) : null;
            appendSection(answer, sections.get(i), iceSession, track, operation);
        }
        return answer.toString();
    }

    private List<MediaSection> parseSections(String offerSdp) {
        List<MediaSection> sections = new ArrayList<>();
        MediaSection current = null;
        for (String line : offerSdp.split("\\R")) {
            String text = line.trim();
            if (text.startsWith("m=")) {
                current = new MediaSection(text.substring(2));
                sections.add(current);
            } else if (current != null) {
                current.addAttribute(text);
            }
        }
        return sections;
    }

    private void appendSection(
            StringBuilder answer,
            MediaSection section,
            IceSession iceSession,
            MediaTrack track,
            String operation) {
        boolean accepted = section.accepted();
        answer.append("m=").append(section.media)
                .append(' ').append(accepted ? mediaPort : 0)
                .append(' ').append(section.protocol)
                .append(' ').append(String.join(" ", section.payloadTypes))
                .append("\r\n")
                .append("c=IN ").append(addressType).append(' ').append(hostAddress).append("\r\n");

        if (section.mid != null) {
            answer.append("a=mid:").append(section.mid).append("\r\n");
        }
        if (!accepted) {
            answer.append("a=inactive\r\n");
            return;
        }

        answer.append("a=ice-ufrag:").append(iceSession.ufrag()).append("\r\n")
                .append("a=ice-pwd:").append(iceSession.password()).append("\r\n")
                .append("a=fingerprint:sha-256 ").append(fingerprint).append("\r\n")
                .append("a=setup:").append(section.answerSetup()).append("\r\n")
                .append("a=").append(section.answerDirection(operation)).append("\r\n");

        if (section.hasAttribute("a=rtcp-mux")) {
            answer.append("a=rtcp-mux\r\n");
        }
        if (section.hasAttribute("a=rtcp-rsize")) {
            answer.append("a=rtcp-rsize\r\n");
        }
        for (String attribute : section.codecAttributes) {
            answer.append(attribute).append("\r\n");
        }
        if ("sendonly".equals(section.answerDirection(operation))
                && track != null && track.ssrc() != 0) {
            String streamId = track.streamId();
            String trackId = track.trackId();
            answer.append("a=msid:").append(streamId).append(' ').append(trackId).append("\r\n")
                    .append("a=ssrc:").append(track.ssrc()).append(" cname:sfu\r\n")
                    .append("a=ssrc:").append(track.ssrc()).append(" msid:")
                    .append(streamId).append(' ').append(trackId).append("\r\n");
        }

        answer.append("a=candidate:1 1 UDP")
                .append(" 2122260223 ").append(hostAddress).append(' ')
                .append(mediaPort).append(" typ host");
        answer.append("\r\n")
                .append("a=end-of-candidates\r\n");
    }

    private static String normalizeHostAddress(String hostAddress) {
        if (hostAddress != null && hostAddress.length() > 2
                && hostAddress.charAt(0) == '['
                && hostAddress.charAt(hostAddress.length() - 1) == ']') {
            return hostAddress.substring(1, hostAddress.length() - 1);
        }
        return hostAddress;
    }

    private static final class MediaSection {
        private final String media;
        private final int offeredPort;
        private final String protocol;
        private final List<String> payloadTypes;
        private final List<String> codecAttributes = new ArrayList<>();
        private String mid;
        private String direction = "sendrecv";
        private String setup = "actpass";
        private boolean rtcpMux;
        private boolean rtcpRsize;

        private MediaSection(String mediaLine) {
            String[] parts = mediaLine.split("\\s+");
            media = parts[0];
            offeredPort = parts.length > 1 ? parsePort(parts[1]) : 0;
            protocol = parts.length > 2 ? parts[2] : "UDP/TLS/RTP/SAVPF";
            payloadTypes = new ArrayList<>();
            for (int i = 3; i < parts.length; i++) {
                payloadTypes.add(parts[i]);
            }
        }

        private void addAttribute(String attribute) {
            if (attribute.startsWith("a=mid:")) {
                mid = attribute.substring("a=mid:".length());
            } else if (attribute.startsWith("a=setup:")) {
                setup = attribute.substring("a=setup:".length());
            } else if (attribute.equals("a=rtcp-mux")) {
                rtcpMux = true;
            } else if (attribute.equals("a=rtcp-rsize")) {
                rtcpRsize = true;
            } else if (attribute.equals("a=sendrecv")
                    || attribute.equals("a=sendonly")
                    || attribute.equals("a=recvonly")
                    || attribute.equals("a=inactive")) {
                direction = attribute.substring(2);
            } else if (attribute.startsWith("a=rtpmap:")
                    || attribute.startsWith("a=fmtp:")
                    || attribute.startsWith("a=rtcp-fb:")) {
                codecAttributes.add(attribute);
            }
        }

        private boolean hasAttribute(String attribute) {
            return "a=rtcp-mux".equals(attribute) ? rtcpMux : rtcpRsize;
        }

        private boolean accepted() {
            return offeredPort != 0
                    && ("audio".equals(media) || "video".equals(media))
                    && !payloadTypes.isEmpty();
        }

        private String answerSetup() {
            return "passive".equals(setup) ? "active" : "passive";
        }

        private String answerDirection(String operation) {
            if ("send".equals(operation)) {
                return "sendonly".equals(direction) || "sendrecv".equals(direction)
                        ? "recvonly" : "inactive";
            }
            if ("receive".equals(operation)) {
                return "recvonly".equals(direction) || "sendrecv".equals(direction)
                        ? "sendonly" : "inactive";
            }
            return switch (direction) {
                case "sendonly" -> "recvonly";
                case "recvonly" -> "sendonly";
                default -> direction;
            };
        }

        private static int parsePort(String value) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException exception) {
                return 0;
            }
        }
    }
}
