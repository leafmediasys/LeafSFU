package com.app.leafsfu.transport;

import java.io.ByteArrayOutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Optional;
import java.util.zip.CRC32;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class StunMessage {
    public static final int BINDING_REQUEST = 0x0001;
    public static final int BINDING_SUCCESS = 0x0101;
    public static final int MAGIC_COOKIE = 0x2112A442;

    private static final int USERNAME = 0x0006;
    private static final int MESSAGE_INTEGRITY = 0x0008;
    private static final int XOR_MAPPED_ADDRESS = 0x0020;
    private static final int PRIORITY = 0x0024;
    private static final int USE_CANDIDATE = 0x0025;
    private static final int ICE_CONTROLLING = 0x802A;
    private static final int ICE_CONTROLLED = 0x8029;
    private static final int FINGERPRINT = 0x8028;
    private static final int FINGERPRINT_XOR = 0x5354554e;
    private static final int HEADER_LENGTH = 20;

    private StunMessage() {
    }

    public static boolean isStun(byte[] packet) {
        return packet != null && packet.length >= HEADER_LENGTH
                && (packet[0] & 0xc0) == 0
                && ByteBuffer.wrap(packet, 4, 4).getInt() == MAGIC_COOKIE
                && declaredLengthMatches(packet);
    }

    public static Optional<BindingRequest> parseBindingRequest(byte[] packet) {
        if (!isStun(packet) || unsignedShort(packet, 0) != BINDING_REQUEST) {
            return Optional.empty();
        }

        String username = null;
        byte[] integrity = null;
        int integrityOffset = -1;
        boolean hasPriority = false;
        boolean hasControllingRole = false;
        boolean useCandidate = false;
        int offset = HEADER_LENGTH;
        while (offset < packet.length) {
            int type = unsignedShort(packet, offset);
            int length = unsignedShort(packet, offset + 2);
            int valueOffset = offset + 4;
            if (valueOffset + length > packet.length) {
                return Optional.empty();
            }
            switch (type) {
                case USERNAME -> username = new String(
                        packet, valueOffset, length, StandardCharsets.UTF_8);
                case MESSAGE_INTEGRITY -> {
                    if (length != 20) {
                        return Optional.empty();
                    }
                    integrity = Arrays.copyOfRange(packet, valueOffset, valueOffset + length);
                    integrityOffset = offset;
                }
                case PRIORITY -> hasPriority = length == 4;
                case ICE_CONTROLLING -> hasControllingRole = length == 8;
                case USE_CANDIDATE -> useCandidate = length == 0;
                case FINGERPRINT -> {
                    if (length != 4 || !verifyFingerprint(packet, offset)) {
                        return Optional.empty();
                    }
                    if (valueOffset + paddedLength(length) != packet.length) {
                        return Optional.empty();
                    }
                }
                default -> {
                }
            }
            offset = valueOffset + paddedLength(length);
        }

        if (username == null || username.isBlank() || integrity == null
                || !hasPriority || !hasControllingRole || integrityOffset < HEADER_LENGTH) {
            return Optional.empty();
        }
        return Optional.of(new BindingRequest(
                username, integrity, integrityOffset,
                Arrays.copyOfRange(packet, 8, 20), useCandidate));
    }

    public static boolean verifyMessageIntegrity(byte[] packet, BindingRequest request, String password) {
        if (packet == null || request == null || password == null || password.isBlank()) {
            return false;
        }
        try {
            byte[] signedMessage = Arrays.copyOf(packet, request.integrityOffset());
            ByteBuffer.wrap(signedMessage).order(ByteOrder.BIG_ENDIAN)
                    .putShort(2, (short) (request.integrityOffset() + 24 - HEADER_LENGTH));
            byte[] expected = hmacSha1(password.getBytes(StandardCharsets.UTF_8), signedMessage);
            return java.security.MessageDigest.isEqual(expected, request.integrity());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not validate STUN MESSAGE-INTEGRITY", exception);
        }
    }

    public static byte[] bindingSuccess(
            BindingRequest request,
            InetSocketAddress mappedAddress,
            String password) {
        if (request == null || mappedAddress == null || mappedAddress.isUnresolved()
                || password == null || password.isBlank()) {
            throw new IllegalArgumentException("A valid STUN request, mapped address, and password are required");
        }
        try {
            ByteArrayOutputStream attributes = new ByteArrayOutputStream();
            writeXorMappedAddress(attributes, request.transactionId(), mappedAddress);

            byte[] integrityInput = messagePrefix(request.transactionId(), attributes.size() + 24);
            integrityInput = append(integrityInput, attributes.toByteArray());
            byte[] integrity = hmacSha1(
                    password.getBytes(StandardCharsets.UTF_8), integrityInput);
            writeAttribute(attributes, MESSAGE_INTEGRITY, integrity);

            byte[] fingerprintInput = messagePrefix(request.transactionId(), attributes.size() + 8);
            fingerprintInput = append(fingerprintInput, attributes.toByteArray());
            CRC32 crc32 = new CRC32();
            crc32.update(fingerprintInput);
            writeAttribute(attributes, FINGERPRINT,
                    ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
                            .putInt((int) crc32.getValue() ^ FINGERPRINT_XOR).array());

            return append(messagePrefix(request.transactionId(), attributes.size()), attributes.toByteArray());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not create STUN MESSAGE-INTEGRITY", exception);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Could not encode STUN response", exception);
        }
    }

    private static void writeXorMappedAddress(
            ByteArrayOutputStream attributes,
            byte[] transactionId,
            InetSocketAddress address) throws java.io.IOException {
        InetAddress ip = address.getAddress();
        byte[] rawAddress = ip.getAddress();
        if (!(ip instanceof Inet4Address) && !(ip instanceof Inet6Address)) {
            throw new IllegalArgumentException("Unsupported mapped address family");
        }

        byte[] mask = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
                .putInt(MAGIC_COOKIE).put(transactionId).array();
        ByteBuffer value = ByteBuffer.allocate(rawAddress.length + 4).order(ByteOrder.BIG_ENDIAN);
        value.put((byte) 0);
        value.put((byte) (ip instanceof Inet4Address ? 0x01 : 0x02));
        value.putShort((short) (address.getPort() ^ (MAGIC_COOKIE >>> 16)));
        for (int i = 0; i < rawAddress.length; i++) {
            value.put((byte) (rawAddress[i] ^ mask[i]));
        }
        writeAttribute(attributes, XOR_MAPPED_ADDRESS, value.array());
    }

    private static byte[] messagePrefix(byte[] transactionId, int attributesLength) {
        return ByteBuffer.allocate(HEADER_LENGTH).order(ByteOrder.BIG_ENDIAN)
                .putShort((short) BINDING_SUCCESS)
                .putShort((short) attributesLength)
                .putInt(MAGIC_COOKIE)
                .put(transactionId)
                .array();
    }

    private static byte[] hmacSha1(byte[] key, byte[] input) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        return mac.doFinal(input);
    }

    private static void writeAttribute(ByteArrayOutputStream output, int type, byte[] value)
            throws java.io.IOException {
        DataOutput.writeShort(output, type);
        DataOutput.writeShort(output, value.length);
        output.write(value);
        int padding = paddedLength(value.length) - value.length;
        for (int i = 0; i < padding; i++) {
            output.write(0);
        }
    }

    private static int unsignedShort(byte[] packet, int offset) {
        return ((packet[offset] & 0xff) << 8) | (packet[offset + 1] & 0xff);
    }

    private static int paddedLength(int length) {
        return (length + 3) & ~3;
    }

    private static boolean declaredLengthMatches(byte[] packet) {
        return packet.length >= HEADER_LENGTH
                && unsignedShort(packet, 2) == packet.length - HEADER_LENGTH;
    }

    private static boolean verifyFingerprint(byte[] packet, int attributeOffset) {
        CRC32 crc32 = new CRC32();
        crc32.update(packet, 0, attributeOffset);
        int expected = (int) crc32.getValue() ^ FINGERPRINT_XOR;
        return ByteBuffer.wrap(packet, attributeOffset + 4, 4)
                .order(ByteOrder.BIG_ENDIAN).getInt() == expected;
    }

    private static byte[] append(byte[] first, byte[] second) throws java.io.IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(first.length + second.length);
        output.write(first);
        output.write(second);
        return output.toByteArray();
    }

    public record BindingRequest(
            String username,
            byte[] integrity,
            int integrityOffset,
            byte[] transactionId,
            boolean useCandidate) {
        public BindingRequest {
            integrity = Arrays.copyOf(integrity, integrity.length);
            transactionId = Arrays.copyOf(transactionId, transactionId.length);
        }

        @Override
        public byte[] integrity() {
            return Arrays.copyOf(integrity, integrity.length);
        }

        @Override
        public byte[] transactionId() {
            return Arrays.copyOf(transactionId, transactionId.length);
        }
    }

    private static final class DataOutput {
        private DataOutput() {}

        private static void writeShort(ByteArrayOutputStream output, int value)
                throws java.io.IOException {
            output.write((value >>> 8) & 0xff);
            output.write(value & 0xff);
        }
    }
}
