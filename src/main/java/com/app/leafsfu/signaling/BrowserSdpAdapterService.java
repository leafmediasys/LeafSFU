package com.app.leafsfu.signaling;

import com.app.leafsfu.media.MediaControlService;
import com.app.leafsfu.media.RtpPayloadTypeMapper;
import com.app.leafsfu.producer.MediaKind;
import com.app.leafsfu.producer.Producer;
import com.app.leafsfu.transport.DtlsSrtpIdentity;
import com.app.leafsfu.transport.DtlsSrtpSessionManager;
import com.app.leafsfu.transport.IceSessionRegistry;
import com.app.leafsfu.transport.IceSessionRegistry.MediaTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class BrowserSdpAdapterService {
    private static final Logger LOGGER = LoggerFactory.getLogger(BrowserSdpAdapterService.class);
    private static final Pattern FINGERPRINT_PATTERN =
            Pattern.compile("(?im)^a=fingerprint:sha-256\\s+([0-9a-f:]{95})\\s*$");
    private static final Pattern ICE_UFRAG_PATTERN =
            Pattern.compile("(?im)^a=ice-ufrag:([^\\s]+)\\s*$");
    private static final Pattern ICE_PASSWORD_PATTERN =
            Pattern.compile("(?im)^a=ice-pwd:([^\\s]+)\\s*$");
    private static final Pattern SSRC_PATTERN = Pattern.compile("^a=ssrc:(\\d+)(?:\\s|$)");
    private static final Pattern RTPMAP_PATTERN =
            Pattern.compile("^a=rtpmap:(\\d+)\\s+([^/]+)/([0-9]+)(?:/([0-9]+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FMTP_PATTERN =
            Pattern.compile("^a=fmtp:(\\d+)\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private final SdpOfferParser offerParser = new SdpOfferParser();
    private final BrowserSdpAnswerBuilder answerBuilder;
    private final DtlsSrtpIdentity dtlsIdentity;
    private final IceSessionRegistry iceSessions;
    private final DtlsSrtpSessionManager dtlsSessions;
    private final MediaControlService media;

    public BrowserSdpAdapterService(
            @Value("${sfu.media.host}") String hostAddress,
            @Value("${sfu.media.udp-port}") int udpPort,
            IceSessionRegistry iceSessions,
            DtlsSrtpIdentity dtlsIdentity,
            DtlsSrtpSessionManager dtlsSessions,
            MediaControlService media) {
        this.dtlsIdentity = dtlsIdentity;
        this.iceSessions = iceSessions;
        this.dtlsSessions = dtlsSessions;
        this.media = media;
        answerBuilder = new BrowserSdpAnswerBuilder(
                hostAddress, udpPort, dtlsIdentity.sha256Fingerprint());
    }

    public record WebRtcOfferResponse(
            UUID transportId,
            String sdp,
            String answerSdp,
            List<ProducerResponse> producers,
            java.util.List<SdpMediaSection> mediaSections) {
    }

    public record ProducerResponse(
            UUID id,
            UUID producerId,
            String peerId,
            String kind,
            String source,
            boolean active,
            String state) {
    }

    public WebRtcOfferResponse handleOffer(
            UUID roomId,
            String peerId,
            String sdp,
            String requestedDirection,
            List<UUID> requestedProducerIds,
            String requestedSource) {
        UUID transportId = UUID.randomUUID();
        Matcher fingerprintMatcher = FINGERPRINT_PATTERN.matcher(sdp == null ? "" : sdp);
        if (!fingerprintMatcher.find()) {
            throw new IllegalArgumentException("Offer is missing a SHA-256 DTLS fingerprint");
        }
        Matcher remoteUfragMatcher = ICE_UFRAG_PATTERN.matcher(sdp);
        Matcher remotePasswordMatcher = ICE_PASSWORD_PATTERN.matcher(sdp);
        if (!remoteUfragMatcher.find() || !remotePasswordMatcher.find()) {
            throw new IllegalArgumentException("Offer is missing ICE username fragment or password");
        }
        List<OfferedMedia> offeredMedia = parseMedia(sdp);
        String direction = parseFirstDirection(sdp);
        String operation = requestedDirection == null || requestedDirection.isBlank()
                ? (direction.equals("recvonly") ? "receive" : "send")
                : requestedDirection.toLowerCase(Locale.ROOT);
        IceSessionRegistry.IceSession iceSession = iceSessions.create(
                transportId, roomId, peerId, fingerprintMatcher.group(1), direction,
                remoteUfragMatcher.group(1));
        List<ProducerResponse> createdProducers = new ArrayList<>();
        List<MediaTrack> tracksForAnswer = new ArrayList<>();

        if ("send".equals(operation)) {
            List<MediaTrack> publishedTracks = new ArrayList<>();
            for (OfferedMedia section : offeredMedia) {
                if (!section.supportedMedia() || section.ssrc() == 0) {
                    continue;
                }
                MediaKind kind = MediaKind.valueOf(section.media().toUpperCase(Locale.ROOT));
                String source = requestedSource == null || requestedSource.isBlank()
                        ? kind.name().toLowerCase(Locale.ROOT)
                        : requestedSource;
                Producer producer = media.createWebRtcProducer(
                        roomId, peerId, transportId, kind, section.ssrc(), source);
                MediaTrack track = toTrack(producer, roomId, section.codecs, java.util.Map.of());
                publishedTracks.add(track);
                createdProducers.add(toResponse(peerId, producer));
            }
            if (publishedTracks.isEmpty()) {
                iceSessions.remove(transportId);
                throw new IllegalArgumentException(
                        "Sending SDP did not contain an audio or video SSRC; no producer was created");
            }
            iceSession.setPublishedTracks(publishedTracks);
        } else if ("receive".equals(operation)) {
            List<MediaTrack> subscribedTracks = new ArrayList<>();
            List<UUID> producerIds = requestedProducerIds == null
                    ? List.of() : requestedProducerIds;
            int mediaIndex = 0;
            for (OfferedMedia section : offeredMedia) {
                if (!section.supportedMedia()) {
                    tracksForAnswer.add(null);
                    continue;
                }
                if (mediaIndex < producerIds.size()) {
                    UUID producerId = producerIds.get(mediaIndex);
                    Producer producer = media.findProducerIfPresent(roomId, producerId).orElse(null);
                    if (producer == null) {
                        LOGGER.debug(
                                "Skipping stale producer {} while creating receive transport for peer {} in room {}",
                                producerId, peerId, roomId);
                        tracksForAnswer.add(null);
                        mediaIndex++;
                        continue;
                    }
                    List<com.app.leafsfu.transport.IceSessionRegistry.RtpCodec> sourceCodecs =
                            iceSessions.findPublishedTrack(roomId, producer.id())
                                    .map(MediaTrack::codecs)
                                    .orElse(List.of());
                    java.util.Map<Integer, Integer> payloadTypeMap =
                            RtpPayloadTypeMapper.buildMap(sourceCodecs, section.codecs);
                    if ("video".equalsIgnoreCase(producer.kind().name())
                            && (sourceCodecs.isEmpty() || payloadTypeMap.isEmpty())) {
                        LOGGER.warn(
                                "No compatible video RTP payload types for producer {}: "
                                        + "publisher codecs {}, subscriber codecs {}",
                                producer.id(), sourceCodecs, section.codecs);
                    } else {
                        LOGGER.debug("Video RTP payload mapping for producer {}: {}",
                                producer.id(), payloadTypeMap);
                    }
                    MediaTrack track = toTrack(
                            producer, roomId, section.codecs, payloadTypeMap);
                    subscribedTracks.add(track);
                    tracksForAnswer.add(track);
                } else {
                    tracksForAnswer.add(null);
                }
                mediaIndex++;
            }
            iceSession.setSubscribedTracks(subscribedTracks);
        } else {
            iceSessions.remove(transportId);
            throw new IllegalArgumentException("direction must be 'send' or 'receive'");
        }

        String answer = answerBuilder.buildAnswer(sdp, iceSession, tracksForAnswer, operation);
        return new WebRtcOfferResponse(
                transportId,
                answer,
                answer,
                createdProducers,
                offerParser.parse(sdp));
    }

    private static MediaTrack toTrack(
            Producer producer,
            UUID roomId,
            List<com.app.leafsfu.transport.IceSessionRegistry.RtpCodec> codecs,
            java.util.Map<Integer, Integer> payloadTypeMap) {
        return new MediaTrack(
                producer.id(),
                producer.ssrc(),
                producer.kind().name().toLowerCase(Locale.ROOT),
                producer.source(),
                "room-" + roomId + "-producer-" + producer.id(),
                "track-" + producer.id(),
                codecs,
                payloadTypeMap);
    }

    private static ProducerResponse toResponse(String peerId, Producer producer) {
        return new ProducerResponse(
                producer.id(),
                producer.id(),
                peerId,
                producer.kind().name().toLowerCase(Locale.ROOT),
                producer.source(),
                producer.state() == com.app.leafsfu.producer.ProducerState.ACTIVE,
                producer.state().name());
    }

    private static List<OfferedMedia> parseMedia(String sdp) {
        List<OfferedMedia> sections = new ArrayList<>();
        OfferedMedia current = null;
        if (sdp == null) {
            return sections;
        }
        for (String line : sdp.split("\\R")) {
            String text = line.trim();
            if (text.startsWith("m=")) {
                String[] parts = text.substring(2).split("\\s+");
                current = new OfferedMedia(parts[0]);
                sections.add(current);
            } else if (current != null) {
                Matcher rtpmapMatcher = RTPMAP_PATTERN.matcher(text);
                if (rtpmapMatcher.matches()) {
                    int payloadType = Integer.parseInt(rtpmapMatcher.group(1));
                    current.codecNames.put(payloadType, rtpmapMatcher.group(2));
                    current.codecClockRates.put(payloadType, Integer.parseInt(rtpmapMatcher.group(3)));
                    current.codecChannels.put(
                            payloadType,
                            rtpmapMatcher.group(4) == null
                                    ? null : Integer.valueOf(rtpmapMatcher.group(4)));
                }
                Matcher fmtpMatcher = FMTP_PATTERN.matcher(text);
                if (fmtpMatcher.matches()) {
                    current.codecFmtp.put(Integer.parseInt(fmtpMatcher.group(1)), fmtpMatcher.group(2));
                }
                if (text.equals("a=sendrecv") || text.equals("a=sendonly")
                        || text.equals("a=recvonly") || text.equals("a=inactive")) {
                    current.direction = text.substring(2);
                }
                Matcher ssrcMatcher = SSRC_PATTERN.matcher(text);
                if (current.ssrc == 0 && ssrcMatcher.find()) {
                    current.ssrc = Long.parseUnsignedLong(ssrcMatcher.group(1));
                }
            }
        }
        for (OfferedMedia media : sections) {
            media.finishCodecs();
        }
        return sections;
    }

    private static String parseFirstDirection(String sdp) {
        boolean inMediaSection = false;
        if (sdp != null) {
            for (String line : sdp.split("\\R")) {
                String attribute = line.trim();
                if (attribute.startsWith("m=")) {
                    inMediaSection = true;
                } else if (inMediaSection && (attribute.equals("a=sendrecv")
                        || attribute.equals("a=sendonly")
                        || attribute.equals("a=recvonly")
                        || attribute.equals("a=inactive"))) {
                    return attribute.substring(2);
                }
            }
        }
        return "sendrecv";
    }

    public void removeTransport(UUID transportId) {
        dtlsSessions.removeTransport(transportId);
        iceSessions.remove(transportId);
    }

    public void removePeer(UUID roomId, String peerId) {
        dtlsSessions.removePeer(roomId, peerId);
        iceSessions.removePeer(roomId, peerId);
    }

    public void removeRoom(UUID roomId) {
        dtlsSessions.removeRoom(roomId);
        iceSessions.removeRoom(roomId);
    }

    private static final class OfferedMedia {
        private final String media;
        private String direction = "sendrecv";
        private long ssrc;
        private final java.util.Map<Integer, String> codecNames = new java.util.HashMap<>();
        private final java.util.Map<Integer, Integer> codecClockRates = new java.util.HashMap<>();
        private final java.util.Map<Integer, Integer> codecChannels = new java.util.HashMap<>();
        private final java.util.Map<Integer, String> codecFmtp = new java.util.HashMap<>();
        private List<com.app.leafsfu.transport.IceSessionRegistry.RtpCodec> codecs = List.of();

        private OfferedMedia(String media) {
            this.media = media;
        }

        private String media() {
            return media;
        }

        private long ssrc() {
            return ssrc;
        }

        private boolean supportedMedia() {
            return "audio".equals(media) || "video".equals(media);
        }

        private void finishCodecs() {
            codecs = codecNames.entrySet().stream()
                    .map(entry -> new com.app.leafsfu.transport.IceSessionRegistry.RtpCodec(
                            entry.getKey(),
                            entry.getValue(),
                            codecClockRates.get(entry.getKey()),
                            codecChannels.get(entry.getKey()),
                            codecFmtp.get(entry.getKey())))
                    .toList();
        }
    }
}
