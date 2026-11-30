package com.app.leafsfu.transport;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class SrtpCryptoContextTest {

    @Test
    void derivesRtpSessionKeysUsingTheRfc3711TestVector() {
        byte[] masterKey = hex("E1F97A0D3E018BE0D64FA32C06DE4139");
        byte[] masterSalt = hex("0EC675AD498AFEEBB6960B3AABE6");

        assertArrayEquals(
                hex("C61E7A93744F39EE10734AFE3FF7A087"),
                SrtpCryptoContext.deriveSessionKey(masterKey, masterSalt, 0, 16));
        assertArrayEquals(
                hex("CEBE321F6FF7716B6FD4AB49AF256A156D38BAA4"),
                SrtpCryptoContext.deriveSessionKey(masterKey, masterSalt, 1, 20));
        assertArrayEquals(
                hex("30CBBC08863D8C85D49DB34A9AE1"),
                SrtpCryptoContext.deriveSessionKey(masterKey, masterSalt, 2, 14));
    }

    @Test
    void protectsAndUnprotectsRtpWithAuthentication() throws Exception {
        SrtpCryptoContext sender = context(0x10);
        SrtpCryptoContext receiver = context(0x10);
        byte[] plain = rtpPacket(42);

        byte[] protectedPacket = sender.protectRtp(plain);

        assertArrayEquals(plain, receiver.unprotectRtp(protectedPacket));
        assertThrows(GeneralSecurityException.class, () -> receiver.unprotectRtp(protectedPacket));
        protectedPacket[protectedPacket.length - 1] ^= 0x01;
        assertThrows(GeneralSecurityException.class,
                () -> context(0x10).unprotectRtp(protectedPacket));
    }

    @Test
    void protectsAndUnprotectsRtcpWithAuthentication() throws Exception {
        SrtpCryptoContext sender = context(0x20);
        SrtpCryptoContext receiver = context(0x20);
        byte[] plain = {
                (byte) 0x80, (byte) 200, 0, 6,
                0x01, 0x02, 0x03, 0x04,
                0, 0, 0, 1, 0, 0, 0, 2,
                0, 0, 0, 3, 0, 0, 0, 4,
                0, 0, 0, 5
        };

        byte[] protectedPacket = sender.protectRtcp(plain);

        assertArrayEquals(plain, receiver.unprotectRtcp(protectedPacket));
        assertThrows(GeneralSecurityException.class, () -> receiver.unprotectRtcp(protectedPacket));
        protectedPacket[protectedPacket.length - 1] ^= 0x01;
        assertThrows(GeneralSecurityException.class,
                () -> context(0x20).unprotectRtcp(protectedPacket));
    }

    @Test
    void derivesOppositeInboundAndOutboundKeysForDtlsRoles() throws Exception {
        byte[] exporter = new byte[60];
        for (int i = 0; i < exporter.length; i++) {
            exporter[i] = (byte) i;
        }
        var client = SrtpCryptoContext.fromDtlsExporter(exporter, false);
        var server = SrtpCryptoContext.fromDtlsExporter(exporter, true);
        byte[] packet = rtpPacket(100);

        assertArrayEquals(packet, server.inbound().unprotectRtp(client.outbound().protectRtp(packet)));
    }

    @Test
    void canTryOtherTransportKeyAfterAuthenticationFails() throws Exception {
        SrtpCryptoContext cameraReceiver = context(0x41);
        SrtpCryptoContext screenReceiver = context(0x42);
        byte[] cameraPacket = context(0x41).protectRtp(rtpPacket(42, 0x11111111));

        assertThrows(GeneralSecurityException.class,
                () -> screenReceiver.unprotectRtp(cameraPacket));
        assertArrayEquals(rtpPacket(42, 0x11111111),
                cameraReceiver.unprotectRtp(cameraPacket));
    }

    @Test
    void tracksRtpSequenceAndReplayStateIndependentlyForEachSsrc() throws Exception {
        SrtpCryptoContext sender = context(0x30);
        SrtpCryptoContext receiver = context(0x30);
        byte[] audioFirst = rtpPacket(40_000, 0x11111111);
        byte[] videoFirst = rtpPacket(100, 0x22222222);
        byte[] audioNext = rtpPacket(40_001, 0x11111111);
        byte[] videoNext = rtpPacket(101, 0x22222222);

        assertArrayEquals(audioFirst, receiver.unprotectRtp(sender.protectRtp(audioFirst)));
        assertArrayEquals(videoFirst, receiver.unprotectRtp(sender.protectRtp(videoFirst)));
        assertArrayEquals(audioNext, receiver.unprotectRtp(sender.protectRtp(audioNext)));
        assertArrayEquals(videoNext, receiver.unprotectRtp(sender.protectRtp(videoNext)));
    }

    private static SrtpCryptoContext context(int seed) {
        byte[] key = new byte[16];
        byte[] salt = new byte[14];
        Arrays.fill(key, (byte) seed);
        Arrays.fill(salt, (byte) (seed + 1));
        return new SrtpCryptoContext(key, salt);
    }

    private static byte[] hex(String value) {
        byte[] bytes = new byte[value.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }

    private static byte[] rtpPacket(int sequence) {
        return rtpPacket(sequence, 0x01020304);
    }

    private static byte[] rtpPacket(int sequence, int ssrc) {
        return new byte[] {
                (byte) 0x90, (byte) 0x60,
                (byte) (sequence >>> 8), (byte) sequence,
                0, 0, 0, 1,
                (byte) (ssrc >>> 24), (byte) (ssrc >>> 16),
                (byte) (ssrc >>> 8), (byte) ssrc,
                (byte) 0xBE, (byte) 0xDE, 0, 1,
                0x10, 0, 0, 0,
                11, 12, 13, 14, 15, 16
        };
    }
}
