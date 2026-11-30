package com.app.leafsfu.media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.app.leafsfu.transport.IceSessionRegistry.RtpCodec;
import java.util.List;
import org.junit.jupiter.api.Test;

class RtpPayloadTypeMapperTest {

    @Test
    void mapsPrimaryAndRtxPayloadTypesBetweenPeerOffers() {
        List<RtpCodec> publisherCodecs = List.of(
                new RtpCodec(120, "VP8", 90000, null, null),
                new RtpCodec(121, "rtx", 90000, null, "apt=120"));
        List<RtpCodec> subscriberCodecs = List.of(
                new RtpCodec(96, "VP8", 90000, null, null),
                new RtpCodec(97, "rtx", 90000, null, "apt=96"));

        var mapping = RtpPayloadTypeMapper.buildMap(publisherCodecs, subscriberCodecs);

        assertEquals(96, mapping.get(120));
        assertEquals(97, mapping.get(121));
    }

    @Test
    void mapsVp8WhenNonNegotiationFmtpParametersDiffer() {
        List<RtpCodec> publisherCodecs = List.of(
                new RtpCodec(120, "VP8", 90000, null, "max-fr=30;max-fs=12288"));
        List<RtpCodec> subscriberCodecs = List.of(
                new RtpCodec(96, "VP8", 90000, null, "max-fr=60"));

        var mapping = RtpPayloadTypeMapper.buildMap(publisherCodecs, subscriberCodecs);

        assertEquals(96, mapping.get(120));
    }

    @Test
    void doesNotMapH264WithDifferentPacketizationModes() {
        List<RtpCodec> publisherCodecs = List.of(
                new RtpCodec(120, "H264", 90000, null,
                        "packetization-mode=1;profile-level-id=42e01f"));
        List<RtpCodec> subscriberCodecs = List.of(
                new RtpCodec(96, "H264", 90000, null,
                        "packetization-mode=0;profile-level-id=42e01f"));

        var mapping = RtpPayloadTypeMapper.buildMap(publisherCodecs, subscriberCodecs);

        assertFalse(mapping.containsKey(120));
    }

    @Test
    void rewritesPayloadTypeWithoutChangingMarkerBitOrPacketPayload() {
        byte[] packet = {
                (byte) 0x80, (byte) (0x80 | 120), 0, 1,
                0, 0, 0, 1, 1, 2, 3, 4, 5, 6
        };

        byte[] rewritten = RtpPayloadTypeMapper.rewritePayloadType(
                packet, java.util.Map.of(120, 96));

        assertEquals((byte) 0x80, rewritten[1] & (byte) 0x80);
        assertEquals(96, rewritten[1] & 0x7f);
        assertArrayEquals(java.util.Arrays.copyOfRange(packet, 2, packet.length),
                java.util.Arrays.copyOfRange(rewritten, 2, rewritten.length));
    }
}
