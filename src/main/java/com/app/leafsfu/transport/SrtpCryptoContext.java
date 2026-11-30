package com.app.leafsfu.transport;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class SrtpCryptoContext {
    private static final int MASTER_KEY_LENGTH = 16;
    private static final int MASTER_SALT_LENGTH = 14;
    private static final int AUTH_TAG_LENGTH = 10;
    private static final long MAX_ROC = 0xffff_ffffL;
    private static final long MAX_SRTCP_INDEX = 0x7fff_ffffL;

    private final byte[] encryptionKey;
    private final byte[] authenticationKey;
    private final byte[] salt;
    private final byte[] rtcpEncryptionKey;
    private final byte[] rtcpAuthenticationKey;
    private final byte[] rtcpSalt;
    private final Map<Long, RtpState> rtpStates = new HashMap<>();
    private final Map<Long, RtcpState> rtcpStates = new HashMap<>();

    public SrtpCryptoContext(byte[] key, byte[] salt) {
        if (key == null || key.length != MASTER_KEY_LENGTH
                || salt == null || salt.length != MASTER_SALT_LENGTH) {
            throw new IllegalArgumentException("SRTP AES_CM profile requires a 16-byte key and 14-byte salt");
        }

        encryptionKey = deriveSessionKey(key, salt, 0, MASTER_KEY_LENGTH);
        authenticationKey = deriveSessionKey(key, salt, 1, 20);
        this.salt = deriveSessionKey(key, salt, 2, MASTER_SALT_LENGTH);
        rtcpEncryptionKey = deriveSessionKey(key, salt, 3, MASTER_KEY_LENGTH);
        rtcpAuthenticationKey = deriveSessionKey(key, salt, 4, 20);
        rtcpSalt = deriveSessionKey(key, salt, 5, MASTER_SALT_LENGTH);
    }

    public static KeyPairMaterial fromDtlsExporter(byte[] exporter, boolean serverSide) {
        if (exporter == null || exporter.length != 60) {
            throw new IllegalArgumentException("DTLS-SRTP exporter must contain 60 bytes");
        }
        byte[] clientKey = Arrays.copyOfRange(exporter, 0, 16);
        byte[] serverKey = Arrays.copyOfRange(exporter, 16, 32);
        byte[] clientSalt = Arrays.copyOfRange(exporter, 32, 46);
        byte[] serverSalt = Arrays.copyOfRange(exporter, 46, 60);
        return serverSide
                ? new KeyPairMaterial(
                        new SrtpCryptoContext(clientKey, clientSalt),
                        new SrtpCryptoContext(serverKey, serverSalt))
                : new KeyPairMaterial(
                        new SrtpCryptoContext(serverKey, serverSalt),
                        new SrtpCryptoContext(clientKey, clientSalt));
    }

    public synchronized byte[] protectRtp(byte[] packet) throws GeneralSecurityException {
        int headerLength = rtpHeaderLength(packet);
        int sequence = unsignedShort(packet, 2);
        long ssrc = unsignedInt(packet, 8);
        RtpState state = rtpStates.computeIfAbsent(ssrc, ignored -> new RtpState());
        long index = estimateRtpIndex(sequence, state.highestIndex);
        byte[] encrypted = Arrays.copyOf(packet, packet.length + AUTH_TAG_LENGTH);
        crypt(encrypted, headerLength, packet.length - headerLength, ssrc, index);
        byte[] roc = intBytes((int) (index >>> 16));
        byte[] tag = authenticate(Arrays.copyOf(encrypted, packet.length), roc);
        System.arraycopy(tag, 0, encrypted, packet.length, AUTH_TAG_LENGTH);
        state.highestIndex = Math.max(state.highestIndex, index);
        return encrypted;
    }

    public synchronized byte[] unprotectRtp(byte[] packet) throws GeneralSecurityException {
        if (packet == null || packet.length < 12 + AUTH_TAG_LENGTH) {
            throw new GeneralSecurityException("Truncated SRTP packet");
        }
        int clearLength = packet.length - AUTH_TAG_LENGTH;
        int headerLength = rtpHeaderLength(packet, clearLength);
        int sequence = unsignedShort(packet, 2);
        long ssrc = unsignedInt(packet, 8);
        RtpState state = rtpStates.computeIfAbsent(ssrc, ignored -> new RtpState());
        long index = estimateRtpIndex(sequence, state.highestIndex);
        if (isReplay(index, state.highestIndex, state.replayWindow)) {
            throw new GeneralSecurityException("SRTP packet is outside the replay window");
        }
        byte[] expected = authenticate(Arrays.copyOf(packet, clearLength), intBytes((int) (index >>> 16)));
        byte[] actual = Arrays.copyOfRange(packet, clearLength, packet.length);
        if (!MessageDigest.isEqual(Arrays.copyOf(expected, AUTH_TAG_LENGTH), actual)) {
            throw new GeneralSecurityException("SRTP authentication failed");
        }
        byte[] plain = Arrays.copyOf(packet, clearLength);
        crypt(plain, headerLength, clearLength - headerLength, ssrc, index);
        long[] replayState = markReplay(index, state.highestIndex, state.replayWindow);
        state.highestIndex = replayState[0];
        state.replayWindow = replayState[1];
        return plain;
    }

    public synchronized byte[] protectRtcp(byte[] packet) throws GeneralSecurityException {
        validateRtcp(packet);
        long ssrc = unsignedInt(packet, 4);
        RtcpState state = rtcpStates.computeIfAbsent(ssrc, ignored -> new RtcpState());
        if (state.nextIndex > MAX_SRTCP_INDEX) {
            throw new GeneralSecurityException("SRTCP index exhausted");
        }
        long index = state.nextIndex++;
        byte[] protectedPacket = Arrays.copyOf(packet, packet.length + 4 + AUTH_TAG_LENGTH);
        crypt(protectedPacket, 8, packet.length - 8, ssrc, index,
                rtcpEncryptionKey, rtcpSalt);
        writeInt(protectedPacket, packet.length, (int) (index | 0x8000_0000L));
        byte[] tag = authenticate(
                Arrays.copyOf(protectedPacket, packet.length + 4), null, rtcpAuthenticationKey);
        System.arraycopy(tag, 0, protectedPacket, packet.length + 4, AUTH_TAG_LENGTH);
        return protectedPacket;
    }

    public synchronized byte[] unprotectRtcp(byte[] packet) throws GeneralSecurityException {
        if (packet == null || packet.length < 8 + 4 + AUTH_TAG_LENGTH) {
            throw new GeneralSecurityException("Truncated SRTCP packet");
        }
        int indexOffset = packet.length - AUTH_TAG_LENGTH - 4;
        int indexValue = (int) unsignedInt(packet, indexOffset);
        long index = indexValue & 0x7fff_ffffL;
        long ssrc = unsignedInt(packet, 4);
        RtcpState state = rtcpStates.computeIfAbsent(ssrc, ignored -> new RtcpState());
        if (isReplay(index, state.highestIndex, state.replayWindow)) {
            throw new GeneralSecurityException("SRTCP packet is outside the replay window");
        }
        int clearLength = packet.length - AUTH_TAG_LENGTH;
        byte[] expected = authenticate(
                Arrays.copyOf(packet, clearLength), null, rtcpAuthenticationKey);
        byte[] actual = Arrays.copyOfRange(packet, clearLength, packet.length);
        if (!MessageDigest.isEqual(Arrays.copyOf(expected, AUTH_TAG_LENGTH), actual)) {
            throw new GeneralSecurityException("SRTCP authentication failed");
        }
        byte[] plain = Arrays.copyOf(packet, indexOffset);
        if ((indexValue & 0x8000_0000) != 0) {
            crypt(plain, 8, plain.length - 8, ssrc, index,
                    rtcpEncryptionKey, rtcpSalt);
        }
        validateRtcp(plain);
        long[] replayState = markReplay(index, state.highestIndex, state.replayWindow);
        state.highestIndex = replayState[0];
        state.replayWindow = replayState[1];
        return plain;
    }

    private static long estimateRtpIndex(int sequence, long highestIndex) {
        if (highestIndex < 0) {
            return sequence;
        }
        long roc = highestIndex >>> 16;
        int lastSequence = (int) (highestIndex & 0xffff);
        if (lastSequence > 0xc000 && sequence < 0x4000) {
            roc = Math.min(MAX_ROC, roc + 1);
        } else if (lastSequence < 0x4000 && sequence > 0xc000 && roc > 0) {
            roc--;
        }
        return (roc << 16) | sequence;
    }

    private static final class RtpState {
        private long highestIndex = -1;
        private long replayWindow;
    }

    private static final class RtcpState {
        private long highestIndex = -1;
        private long replayWindow;
        private long nextIndex;
    }

    private void crypt(byte[] packet, int offset, int length, long ssrc, long index)
            throws GeneralSecurityException {
        crypt(packet, offset, length, ssrc, index, encryptionKey, salt);
    }

    private static void crypt(
            byte[] packet,
            int offset,
            int length,
            long ssrc,
            long index,
            byte[] key,
            byte[] salt) throws GeneralSecurityException {
        byte[] iv = new byte[16];
        System.arraycopy(salt, 0, iv, 0, salt.length);
        xorInt(iv, 4, (int) ssrc);
        xorLong(iv, 8, index << 16);
        Cipher aesCtr = Cipher.getInstance("AES/CTR/NoPadding");
        aesCtr.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        byte[] transformed = aesCtr.doFinal(packet, offset, length);
        System.arraycopy(transformed, 0, packet, offset, transformed.length);
    }

    private byte[] authenticate(byte[] packet, byte[] roc) throws GeneralSecurityException {
        return authenticate(packet, roc, authenticationKey);
    }

    private static byte[] authenticate(byte[] packet, byte[] roc, byte[] key)
            throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        mac.update(packet);
        if (roc != null) {
            mac.update(roc);
        }
        return mac.doFinal();
    }

    static byte[] deriveSessionKey(
            byte[] masterKey, byte[] masterSalt, int label, int outputLength) {
        try {
            byte[] iv = new byte[16];
            System.arraycopy(masterSalt, 0, iv, 0, masterSalt.length);
            iv[7] ^= (byte) label;
            Cipher aesCtr = Cipher.getInstance("AES/CTR/NoPadding");
            aesCtr.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(masterKey, "AES"), new IvParameterSpec(iv));
            return aesCtr.doFinal(new byte[outputLength]);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not derive SRTP session key", exception);
        }
    }

    private static int rtpHeaderLength(byte[] packet) throws GeneralSecurityException {
        return rtpHeaderLength(packet, packet == null ? 0 : packet.length);
    }

    private static int rtpHeaderLength(byte[] packet, int packetLength) throws GeneralSecurityException {
        if (packet == null || packetLength < 12 || (packet[0] & 0xc0) != 0x80) {
            throw new GeneralSecurityException("Invalid RTP packet");
        }
        int headerLength = 12 + (packet[0] & 0x0f) * 4;
        if (headerLength > packetLength) {
            throw new GeneralSecurityException("Truncated RTP CSRC list");
        }
        if ((packet[0] & 0x10) != 0) {
            if (headerLength + 4 > packetLength) {
                throw new GeneralSecurityException("Truncated RTP extension header");
            }
            int extensionWords = unsignedShort(packet, headerLength + 2);
            headerLength += 4 + extensionWords * 4;
            if (headerLength > packetLength) {
                throw new GeneralSecurityException("Truncated RTP extension data");
            }
        }
        return headerLength;
    }

    private static void validateRtcp(byte[] packet) throws GeneralSecurityException {
        if (packet == null || packet.length < 8 || (packet[0] & 0xc0) != 0x80) {
            throw new GeneralSecurityException("Invalid RTCP packet");
        }
        int declaredLength = (unsignedShort(packet, 2) + 1) * 4;
        if (declaredLength > packet.length) {
            throw new GeneralSecurityException("Truncated RTCP packet");
        }
    }

    private static boolean isReplay(long index, long highestIndex, long replayWindow) {
        if (highestIndex < 0 || index > highestIndex) {
            return false;
        }
        long difference = highestIndex - index;
        return difference >= 64 || (replayWindow & (1L << difference)) != 0;
    }

    private static long[] markReplay(long index, long highestIndex, long replayWindow) {
        if (highestIndex < 0) {
            return new long[] { index, 1L };
        }
        if (index > highestIndex) {
            long difference = index - highestIndex;
            long shifted = difference >= 64 ? 0 : replayWindow << difference;
            return new long[] { index, shifted | 1L };
        }
        return new long[] { highestIndex, replayWindow | (1L << (highestIndex - index)) };
    }

    private static int unsignedShort(byte[] packet, int offset) {
        return ((packet[offset] & 0xff) << 8) | (packet[offset + 1] & 0xff);
    }

    private static long unsignedInt(byte[] packet, int offset) {
        return ((long) (packet[offset] & 0xff) << 24)
                | ((long) (packet[offset + 1] & 0xff) << 16)
                | ((long) (packet[offset + 2] & 0xff) << 8)
                | (packet[offset + 3] & 0xffL);
    }

    private static byte[] intBytes(int value) {
        return new byte[] {
                (byte) (value >>> 24), (byte) (value >>> 16),
                (byte) (value >>> 8), (byte) value
        };
    }

    private static void writeInt(byte[] output, int offset, int value) {
        output[offset] = (byte) (value >>> 24);
        output[offset + 1] = (byte) (value >>> 16);
        output[offset + 2] = (byte) (value >>> 8);
        output[offset + 3] = (byte) value;
    }

    private static void xorLong(byte[] iv, int offset, long value) {
        for (int i = 7; i >= 0; i--) {
            iv[offset + i] ^= (byte) value;
            value >>>= 8;
        }
    }

    private static void xorInt(byte[] iv, int offset, int value) {
        iv[offset] ^= (byte) (value >>> 24);
        iv[offset + 1] ^= (byte) (value >>> 16);
        iv[offset + 2] ^= (byte) (value >>> 8);
        iv[offset + 3] ^= (byte) value;
    }

    public record KeyPairMaterial(SrtpCryptoContext inbound, SrtpCryptoContext outbound) {
    }
}
