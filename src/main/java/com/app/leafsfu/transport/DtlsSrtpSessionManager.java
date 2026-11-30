package com.app.leafsfu.transport;

import com.app.leafsfu.transport.IceSessionRegistry.MediaTrack;
import com.app.leafsfu.media.RtpPayloadTypeMapper;
import com.app.leafsfu.router.MediaRouter;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bouncycastle.tls.DTLSServerProtocol;
import org.bouncycastle.tls.DTLSTransport;
import org.bouncycastle.tls.DatagramTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class DtlsSrtpSessionManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(DtlsSrtpSessionManager.class);
    private static final int DATAGRAM_LIMIT = 1500;

    private final IceSessionRegistry iceSessions;
    private final DtlsSrtpIdentity identity;
    private final MediaRouter mediaRouter;
    private final ObjectProvider<UdpSocketEndpoint> udpEndpointProvider;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<java.util.UUID, Association> byTransportId = new ConcurrentHashMap<>();
    private final Map<InetSocketAddress, Set<Association>> byRemoteAddress = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(true);

    public DtlsSrtpSessionManager(
            IceSessionRegistry iceSessions,
            DtlsSrtpIdentity identity,
            MediaRouter mediaRouter,
            ObjectProvider<UdpSocketEndpoint> udpEndpointProvider) {
        this.iceSessions = iceSessions;
        this.identity = identity;
        this.mediaRouter = mediaRouter;
        this.udpEndpointProvider = udpEndpointProvider;
    }

    public void receiveDatagram(
            InetSocketAddress remoteAddress,
            IceSessionRegistry.IceSession iceSession,
            byte[] packet) {
        if (isDtlsRecord(packet)) {
            Association association = byTransportId.computeIfAbsent(
                    iceSession.transportId(), ignored -> {
                        Association created = new Association(iceSession, remoteAddress);
                        byRemoteAddress.computeIfAbsent(
                                remoteAddress, address -> ConcurrentHashMap.newKeySet()).add(created);
                        executor.submit(() -> runHandshake(created));
                        return created;
                    });
            association.transport.offer(packet);
            return;
        }

        Set<Association> sources = byRemoteAddress.get(remoteAddress);
        if (sources == null) {
            return;
        }
        for (Association source : sources) {
            if (source.established() && source.handleMedia(packet)) {
                return;
            }
        }
    }

    public void removeTransport(java.util.UUID transportId) {
        Association association = byTransportId.remove(transportId);
        if (association != null) {
            association.close();
        }
    }

    public void removePeer(java.util.UUID roomId, String peerId) {
        byTransportId.entrySet().removeIf(entry -> {
            Association association = entry.getValue();
            if (association.iceSession.roomId().equals(roomId)
                    && association.iceSession.peerId().equals(peerId)) {
                association.close();
                return true;
            }
            return false;
        });
    }

    public void removeRoom(java.util.UUID roomId) {
        byTransportId.entrySet().removeIf(entry -> {
            Association association = entry.getValue();
            if (association.iceSession.roomId().equals(roomId)) {
                association.close();
                return true;
            }
            return false;
        });
    }

    private void runHandshake(Association association) {
        WebRtcDtlsServer server = new WebRtcDtlsServer(
                identity, association.iceSession.expectedClientFingerprint());
        try {
            DTLSTransport dtls = new DTLSServerProtocol().accept(server, association.transport);
            byte[] exporter = server.exportSrtpKeyingMaterial();
            association.establish(dtls, SrtpCryptoContext.fromDtlsExporter(exporter, true));
            LOGGER.info("DTLS-SRTP established for room {} peer {} at {}",
                    association.iceSession.roomId(),
                    association.iceSession.peerId(),
                    association.iceSession.nominatedAddress());
            receiveDtlsControlRecords(association);
        } catch (IOException | RuntimeException exception) {
            association.close();
            LOGGER.warn("DTLS-SRTP handshake failed for room {} peer {}: {}",
                    association.iceSession.roomId(),
                    association.iceSession.peerId(),
                    exception.getMessage());
        }
    }

    private void receiveDtlsControlRecords(Association association) {
        byte[] buffer = new byte[DATAGRAM_LIMIT];
        while (running.get() && association.established()) {
            try {
                int received = association.dtls.receive(buffer, 0, buffer.length, 1000);
                if (received > 0) {
                    LOGGER.debug("Ignoring {} bytes of DTLS application data for peer {}",
                            received, association.iceSession.peerId());
                }
            } catch (IOException exception) {
                association.close();
                LOGGER.debug("DTLS connection closed for peer {}: {}",
                        association.iceSession.peerId(), exception.getMessage());
            }
        }
    }

    private void forward(Association source, byte[] clearPacket, boolean rtcp) {
        if (rtcp) {
            try {
                for (byte[] rtcpPacket : RtcpCompoundPacket.split(clearPacket)) {
                    MediaTrack track = findRtcpTrack(source.iceSession, rtcpPacket);
                    if (track != null) {
                        forwardPacket(source, track, rtcpPacket, true);
                    }
                }
            } catch (IllegalArgumentException exception) {
                LOGGER.debug("Ignoring invalid RTCP compound packet from peer {}: {}",
                        source.iceSession.peerId(), exception.getMessage());
            }
            return;
        }

        MediaTrack sourceTrack = findPublishedTrack(
                source.iceSession, unsignedInt(clearPacket, 8));
        if (sourceTrack == null) {
            return;
        }
        forwardPacket(source, sourceTrack, clearPacket, false);
    }

    private void forwardPacket(
            Association source,
            MediaTrack sourceTrack,
            byte[] clearPacket,
            boolean rtcp) {
        boolean publisher = source.iceSession.acceptsInboundMedia();
        if (!rtcp && publisher && !mediaRouter.isProducerActive(sourceTrack.producerId())) {
            return;
        }
        for (Association destination : byTransportId.values()) {
            if (destination == source
                    || !destination.established()
                    || !destination.iceSession.roomId().equals(source.iceSession.roomId())
                    || destination.iceSession.peerId().equals(source.iceSession.peerId())
                    || (publisher
                            ? !destination.iceSession.subscribedTracks().stream()
                                    .anyMatch(track -> track.producerId().equals(sourceTrack.producerId()))
                            : !destination.iceSession.publishedTracks().stream()
                                    .anyMatch(track -> track.producerId().equals(sourceTrack.producerId())))) {
                continue;
            }
            try {
                MediaTrack receivingTrack = publisher
                        ? destination.iceSession.subscribedTracks().stream()
                                .filter(track -> track.producerId().equals(sourceTrack.producerId()))
                                .findFirst()
                                .orElseThrow()
                        : sourceTrack;
                byte[] outboundPacket = rtcp ? clearPacket
                        : RtpPayloadTypeMapper.rewritePayloadType(
                                clearPacket, receivingTrack.payloadTypeMap());
                byte[] protectedPacket = rtcp
                        ? destination.keys.outbound().protectRtcp(outboundPacket)
                        : destination.keys.outbound().protectRtp(outboundPacket);
                udpEndpointProvider.getObject().send(
                        destination.iceSession.nominatedAddress(), protectedPacket);
            } catch (IOException | java.security.GeneralSecurityException exception) {
                LOGGER.debug("Could not forward media to peer {}: {}",
                        destination.iceSession.peerId(), exception.getMessage());
            }
        }
    }

    private static MediaTrack findPublishedTrack(
            IceSessionRegistry.IceSession session, long ssrc) {
        return session.publishedTracks().stream()
                .filter(track -> track.ssrc() == ssrc)
                .findFirst()
                .orElse(null);
    }

    private static MediaTrack findRtcpTrack(
            IceSessionRegistry.IceSession session, byte[] packet) {
        if (packet.length < 8) {
            return null;
        }
        long mediaSsrc = RtcpCompoundPacket.feedbackMediaSsrc(packet)
                .orElseGet(() -> unsignedInt(packet, 4));
        MediaTrack track = findPublishedTrack(session, mediaSsrc);
        if (track != null) {
            return track;
        }
        return session.subscribedTracks().stream()
                .filter(candidate -> candidate.ssrc() == mediaSsrc)
                .findFirst()
                .orElse(null);
    }

    private static long unsignedInt(byte[] packet, int offset) {
        if (packet == null || packet.length < offset + 4) {
            return -1;
        }
        return ((long) (packet[offset] & 0xff) << 24)
                | ((long) (packet[offset + 1] & 0xff) << 16)
                | ((long) (packet[offset + 2] & 0xff) << 8)
                | (packet[offset + 3] & 0xffL);
    }

    private static int unsignedShort(byte[] packet, int offset) {
        return ((packet[offset] & 0xff) << 8) | (packet[offset + 1] & 0xff);
    }

    private static boolean isDtlsRecord(byte[] packet) {
        return packet != null
                && packet.length >= 13
                && (packet[0] & 0xff) >= 20
                && (packet[0] & 0xff) <= 64
                && (packet[1] & 0xff) == 0xfe;
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        byTransportId.values().forEach(Association::close);
        byTransportId.clear();
        byRemoteAddress.clear();
        executor.shutdownNow();
    }

    private final class Association {
        private final IceSessionRegistry.IceSession iceSession;
        private final InetSocketAddress remoteAddress;
        private final QueuedDatagramTransport transport;
        private volatile DTLSTransport dtls;
        private volatile SrtpCryptoContext.KeyPairMaterial keys;

        private Association(
                IceSessionRegistry.IceSession iceSession,
                InetSocketAddress remoteAddress) {
            this.iceSession = iceSession;
            this.remoteAddress = remoteAddress;
            this.transport = new QueuedDatagramTransport(remoteAddress);
        }

        private void establish(
                DTLSTransport dtls,
                SrtpCryptoContext.KeyPairMaterial keys) {
            this.dtls = dtls;
            this.keys = keys;
        }

        private boolean established() {
            return dtls != null && keys != null;
        }

        private boolean handleMedia(byte[] packet) {
            if (packet == null || packet.length < 2) {
                return false;
            }
            boolean rtcp = (packet[1] & 0xff) >= 200 && (packet[1] & 0xff) <= 211;
            try {
                byte[] clear = rtcp
                        ? keys.inbound().unprotectRtcp(packet)
                        : keys.inbound().unprotectRtp(packet);
                if (iceSession.acceptsInboundMedia() || rtcp) {
                    forward(this, clear, rtcp);
                }
                return true;
            } catch (java.security.GeneralSecurityException exception) {
                LOGGER.debug("Dropping invalid SRTP packet from peer {}: {}",
                        iceSession.peerId(), exception.getMessage());
                return false;
            }
        }

        private void close() {
            transport.close();
            if (dtls != null) {
                try {
                    dtls.close();
                } catch (IOException exception) {
                    LOGGER.debug("Could not close DTLS transport: {}", exception.getMessage());
                }
            }
            Set<Association> associations = byRemoteAddress.get(remoteAddress);
            if (associations != null) {
                associations.remove(this);
                if (associations.isEmpty()) {
                    byRemoteAddress.remove(remoteAddress, associations);
                }
            }
        }
    }

    private final class QueuedDatagramTransport implements DatagramTransport {
        private final InetSocketAddress remoteAddress;
        private final BlockingQueue<byte[]> incoming = new LinkedBlockingQueue<>();
        private final AtomicBoolean closed = new AtomicBoolean();

        private QueuedDatagramTransport(InetSocketAddress remoteAddress) {
            this.remoteAddress = remoteAddress;
        }

        private void offer(byte[] packet) {
            if (closed.get() || packet == null || packet.length > DATAGRAM_LIMIT) {
                return;
            }
            incoming.offer(Arrays.copyOf(packet, packet.length));
        }

        @Override
        public int getReceiveLimit() {
            return DATAGRAM_LIMIT;
        }

        @Override
        public int getSendLimit() {
            return DATAGRAM_LIMIT;
        }

        @Override
        public int receive(byte[] buffer, int offset, int length, int waitMillis) throws IOException {
            if (closed.get()) {
                return -1;
            }
            try {
                byte[] packet = incoming.poll(Math.max(waitMillis, 1), TimeUnit.MILLISECONDS);
                if (packet == null) {
                    return -1;
                }
                if (packet.length > length) {
                    throw new IOException("Received DTLS record exceeds buffer");
                }
                System.arraycopy(packet, 0, buffer, offset, packet.length);
                return packet.length;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for DTLS datagram", exception);
            }
        }

        @Override
        public void send(byte[] buffer, int offset, int length) throws IOException {
            if (closed.get()) {
                throw new IOException("DTLS datagram transport is closed");
            }
            udpEndpointProvider.getObject().send(
                    remoteAddress, Arrays.copyOfRange(buffer, offset, offset + length));
        }

        @Override
        public void close() {
            closed.set(true);
            incoming.clear();
        }
    }
}
