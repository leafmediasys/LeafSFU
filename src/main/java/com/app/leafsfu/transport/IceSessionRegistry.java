package com.app.leafsfu.transport;

import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

@Service
public class IceSessionRegistry {
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, IceSession> sessionsByLocalUfrag = new ConcurrentHashMap<>();

    public IceSession create(
            UUID transportId,
            UUID roomId,
            String peerId,
            String expectedClientFingerprint,
            String offerDirection,
            String expectedClientUfrag) {
        if (expectedClientUfrag == null || expectedClientUfrag.isBlank()) {
            throw new IllegalArgumentException("Remote ICE username fragment is required");
        }
        byte[] ufragBytes = new byte[6];
        byte[] passwordBytes = new byte[24];
        secureRandom.nextBytes(ufragBytes);
        secureRandom.nextBytes(passwordBytes);
        String ufrag = Base64.getUrlEncoder().withoutPadding().encodeToString(ufragBytes);
        String password = Base64.getUrlEncoder().withoutPadding().encodeToString(passwordBytes);
        IceSession session = new IceSession(
                transportId, roomId, peerId, ufrag, password,
                expectedClientFingerprint, offerDirection, expectedClientUfrag);
        sessionsByLocalUfrag.put(ufrag, session);
        return session;
    }

    public Optional<byte[]> handleBindingRequest(
            byte[] packet,
            InetSocketAddress remoteAddress) {
        Optional<StunMessage.BindingRequest> parsed = StunMessage.parseBindingRequest(packet);
        if (parsed.isEmpty() || remoteAddress == null || remoteAddress.isUnresolved()) {
            return Optional.empty();
        }

        StunMessage.BindingRequest request = parsed.get();
        int separator = request.username().lastIndexOf(':');
        if (separator <= 0 || separator == request.username().length() - 1) {
            return Optional.empty();
        }
        String localUfrag = request.username().substring(0, separator);
        String remoteUfrag = request.username().substring(separator + 1);
        IceSession session = sessionsByLocalUfrag.get(localUfrag);
        if (session == null || !session.expectedClientUfrag().equals(remoteUfrag)
                || !StunMessage.verifyMessageIntegrity(packet, request, session.password())) {
            return Optional.empty();
        }

        if (request.useCandidate()) {
            session.nominate(remoteAddress);
        }
        return Optional.of(StunMessage.bindingSuccess(
                request, remoteAddress, session.password()));
    }

    public Optional<IceSession> find(String localUfrag) {
        return Optional.ofNullable(sessionsByLocalUfrag.get(localUfrag));
    }

    public Optional<MediaTrack> findPublishedTrack(UUID roomId, UUID producerId) {
        return sessionsByLocalUfrag.values().stream()
                .filter(session -> session.roomId().equals(roomId))
                .flatMap(session -> session.publishedTracks().stream())
                .filter(track -> track.producerId().equals(producerId))
                .findFirst();
    }

    public void remove(UUID transportId) {
        sessionsByLocalUfrag.entrySet().removeIf(entry ->
                entry.getValue().transportId().equals(transportId));
    }

    public void removePeer(UUID roomId, String peerId) {
        sessionsByLocalUfrag.entrySet().removeIf(entry -> {
            IceSession session = entry.getValue();
            return session.roomId().equals(roomId) && session.peerId().equals(peerId);
        });
    }

    public void removeRoom(UUID roomId) {
        sessionsByLocalUfrag.entrySet().removeIf(entry ->
                entry.getValue().roomId().equals(roomId));
    }

    public boolean isNominatedAddress(InetSocketAddress address) {
        return findNominatedAddress(address).isPresent();
    }

    public Optional<IceSession> findNominatedAddress(InetSocketAddress address) {
        return sessionsByLocalUfrag.values().stream()
                .filter(session -> session.nominated()
                        && session.nominatedAddress().equals(address))
                .max(Comparator.comparingLong(IceSession::nominatedAtNanos));
    }

    public static final class IceSession {
        private final UUID transportId;
        private final UUID roomId;
        private final String peerId;
        private final String ufrag;
        private final String password;
        private final String expectedClientFingerprint;
        private final String offerDirection;
        private final String expectedClientUfrag;
        private volatile InetSocketAddress nominatedAddress = UNNOMINATED;
        private volatile long nominatedAtNanos;
        private volatile List<MediaTrack> publishedTracks = List.of();
        private volatile List<MediaTrack> subscribedTracks = List.of();

        private static final InetSocketAddress UNNOMINATED =
                new InetSocketAddress("0.0.0.0", 0);

        private IceSession(
                UUID transportId,
                UUID roomId,
                String peerId,
                String ufrag,
                String password,
                String expectedClientFingerprint,
                String offerDirection,
                String expectedClientUfrag) {
            this.transportId = transportId;
            this.roomId = roomId;
            this.peerId = peerId;
            this.ufrag = ufrag;
            this.password = password;
            this.expectedClientFingerprint = expectedClientFingerprint;
            this.offerDirection = offerDirection;
            this.expectedClientUfrag = expectedClientUfrag;
        }

        public UUID transportId() { return transportId; }
        public UUID roomId() { return roomId; }
        public String peerId() { return peerId; }
        public String ufrag() { return ufrag; }
        public String password() { return password; }
        public String expectedClientFingerprint() { return expectedClientFingerprint; }
        public String offerDirection() { return offerDirection; }
        public String expectedClientUfrag() { return expectedClientUfrag; }

        public boolean acceptsInboundMedia() {
            return "sendonly".equals(offerDirection) || "sendrecv".equals(offerDirection);
        }

        public boolean sendsOutboundMedia() {
            return "recvonly".equals(offerDirection) || "sendrecv".equals(offerDirection);
        }

        public List<MediaTrack> publishedTracks() {
            return publishedTracks;
        }

        public List<MediaTrack> subscribedTracks() {
            return subscribedTracks;
        }

        public void setPublishedTracks(List<MediaTrack> tracks) {
            publishedTracks = List.copyOf(tracks);
        }

        public void setSubscribedTracks(List<MediaTrack> tracks) {
            subscribedTracks = List.copyOf(tracks);
        }

        public InetSocketAddress nominatedAddress() {
            return nominatedAddress;
        }

        public boolean nominated() {
            return nominatedAddress.getPort() != 0;
        }

        public long nominatedAtNanos() {
            return nominatedAtNanos;
        }

        private void nominate(InetSocketAddress address) {
            nominatedAddress = address;
            nominatedAtNanos = System.nanoTime();
        }
    }

    public record MediaTrack(
            UUID producerId,
            long ssrc,
            String kind,
            String source,
            String streamId,
            String trackId,
            List<RtpCodec> codecs,
            Map<Integer, Integer> payloadTypeMap) {
        public MediaTrack(
                UUID producerId,
                long ssrc,
                String kind,
                String source,
                String streamId,
                String trackId) {
            this(producerId, ssrc, kind, source, streamId, trackId, List.of(), Map.of());
        }

        public MediaTrack {
            codecs = List.copyOf(codecs);
            payloadTypeMap = Map.copyOf(payloadTypeMap);
        }

        public MediaTrack withPayloadTypeMap(Map<Integer, Integer> mapping) {
            return new MediaTrack(
                    producerId, ssrc, kind, source, streamId, trackId, codecs, mapping);
        }
    }

    public record RtpCodec(
            int payloadType,
            String name,
            int clockRate,
            Integer channels,
            String fmtp) {
    }
}
