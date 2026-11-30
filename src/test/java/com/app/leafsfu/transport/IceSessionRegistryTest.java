package com.app.leafsfu.transport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class IceSessionRegistryTest {
    private static final String CLIENT_UFRAG = "browserufrag";
    private static final String CLIENT_PASSWORD = "browser-password";

    @Test
    void authenticBindingCheckReturnsSignedResponseAndNominatesCandidate() throws Exception {
        IceSessionRegistry registry = new IceSessionRegistry();
        UUID roomId = UUID.randomUUID();
        IceSessionRegistry.IceSession session =
                createSession(registry, roomId);
        InetSocketAddress remote = new InetSocketAddress(
                InetAddress.getByName("192.0.2.10"), 54321);
        byte[] request = bindingRequest(session, session.password(), true);

        Optional<byte[]> response = registry.handleBindingRequest(request, remote);

        assertTrue(response.isPresent());
        assertTrue(registry.isNominatedAddress(remote));
        assertTrue(StunMessage.isStun(response.get()));
        assertTrue(hasValidIntegrity(response.get(), session.password()));
        assertFalse(hasValidIntegrity(response.get(), CLIENT_PASSWORD));
    }

    @Test
    void rejectsChecksWithInvalidPasswordAndDoesNotNominateCandidate() throws Exception {
        IceSessionRegistry registry = new IceSessionRegistry();
        IceSessionRegistry.IceSession session =
                createSession(registry, UUID.randomUUID());
        InetSocketAddress remote = new InetSocketAddress(
                InetAddress.getByName("192.0.2.11"), 54322);
        byte[] request = bindingRequest(session, "wrong-password", true);

        assertTrue(registry.handleBindingRequest(request, remote).isEmpty());
        assertFalse(registry.isNominatedAddress(remote));
    }

    @Test
    void respondsToAuthenticatedConnectivityCheckWithoutNominatingUntilUseCandidate() throws Exception {
        IceSessionRegistry registry = new IceSessionRegistry();
        IceSessionRegistry.IceSession session =
                createSession(registry, UUID.randomUUID());
        InetSocketAddress remote = new InetSocketAddress(
                InetAddress.getByName("192.0.2.12"), 54323);

        assertTrue(registry.handleBindingRequest(
                bindingRequest(session, session.password(), false), remote).isPresent());
        assertFalse(registry.isNominatedAddress(remote));
    }

    @Test
    void rejectsControlledAgentAndInvalidFingerprint() throws Exception {
        IceSessionRegistry registry = new IceSessionRegistry();
        IceSessionRegistry.IceSession session =
                createSession(registry, UUID.randomUUID());
        InetSocketAddress remote = new InetSocketAddress(
                InetAddress.getByName("192.0.2.13"), 54324);

        assertTrue(registry.handleBindingRequest(
                bindingRequest(session, session.password(), false, false), remote).isEmpty());

        byte[] badFingerprint = bindingRequest(session, session.password(), false);
        badFingerprint[badFingerprint.length - 1] ^= 0x01;
        assertTrue(registry.handleBindingRequest(badFingerprint, remote).isEmpty());
    }

    @Test
    void rejectsChecksWithIncorrectUsernameFragments() throws Exception {
        IceSessionRegistry registry = new IceSessionRegistry();
        IceSessionRegistry.IceSession session = createSession(registry, UUID.randomUUID());
        InetSocketAddress remote = new InetSocketAddress(
                InetAddress.getByName("192.0.2.14"), 54325);

        assertTrue(registry.handleBindingRequest(
                bindingRequest(session.ufrag(), "wrongremote", session.password(), true),
                remote).isEmpty());
        assertFalse(registry.isNominatedAddress(remote));
    }

    private static byte[] bindingRequest(
            IceSessionRegistry.IceSession session, String password, boolean nominate)
            throws Exception {
        return bindingRequest(session, password, nominate, true);
    }

    private static IceSessionRegistry.IceSession createSession(
            IceSessionRegistry registry, UUID roomId) {
        return registry.create(UUID.randomUUID(), roomId, "peer-1",
                "AA:BB:CC", "sendonly", CLIENT_UFRAG);
    }

    private static byte[] bindingRequest(
            IceSessionRegistry.IceSession session,
            String password,
            boolean nominate,
            boolean controlling) throws Exception {
        return bindingRequest(session.ufrag(), CLIENT_UFRAG, password, nominate, controlling);
    }

    private static byte[] bindingRequest(
            String localUfrag,
            String remoteUfrag,
            String password,
            boolean nominate) throws Exception {
        return bindingRequest(localUfrag, remoteUfrag, password, nominate, true);
    }

    private static byte[] bindingRequest(
            String localUfrag,
            String remoteUfrag,
            String password,
            boolean nominate,
            boolean controlling) throws Exception {
        byte[] transactionId = new byte[12];
        java.security.SecureRandom.getInstanceStrong().nextBytes(transactionId);
        ByteArrayOutputStream attributes = new ByteArrayOutputStream();
        writeAttribute(attributes, 0x0006,
                (localUfrag + ":" + remoteUfrag).getBytes(StandardCharsets.UTF_8));
        writeAttribute(attributes, 0x0024, ByteBuffer.allocate(4).putInt(0x6e0001ff).array());
        writeAttribute(attributes, controlling ? 0x802a : 0x8029,
                ByteBuffer.allocate(8).putLong(1L).array());
        if (nominate) {
            writeAttribute(attributes, 0x0025, new byte[0]);
        }

        byte[] header = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
                .putShort((short) StunMessage.BINDING_REQUEST)
                .putShort((short) (attributes.size() + 24))
                .putInt(StunMessage.MAGIC_COOKIE)
                .put(transactionId)
                .array();
        byte[] signedData = join(header, attributes.toByteArray());
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(password.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        writeAttribute(attributes, 0x0008, mac.doFinal(signedData));
        int finalLength = attributes.size() + 8;
        byte[] finalHeader = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
                .putShort((short) StunMessage.BINDING_REQUEST)
                .putShort((short) finalLength)
                .putInt(StunMessage.MAGIC_COOKIE)
                .put(transactionId)
                .array();
        byte[] fingerprintInput = join(finalHeader, attributes.toByteArray());
        java.util.zip.CRC32 crc32 = new java.util.zip.CRC32();
        crc32.update(fingerprintInput);
        writeAttribute(attributes, 0x8028, ByteBuffer.allocate(4)
                .putInt((int) crc32.getValue() ^ 0x5354554e).array());
        return join(finalHeader, attributes.toByteArray());
    }

    private static boolean hasValidIntegrity(byte[] packet, String password) throws Exception {
        int offset = 20;
        while (offset + 4 <= packet.length) {
            int type = Short.toUnsignedInt(ByteBuffer.wrap(packet, offset, 2).getShort());
            int length = Short.toUnsignedInt(ByteBuffer.wrap(packet, offset + 2, 2).getShort());
            if (type == 0x0008) {
                byte[] integrity = java.util.Arrays.copyOfRange(packet, offset + 4, offset + 24);
                StunMessage.BindingRequest signedMessage = new StunMessage.BindingRequest(
                        "", integrity, offset, java.util.Arrays.copyOfRange(packet, 8, 20), false);
                return StunMessage.verifyMessageIntegrity(packet, signedMessage, password);
            }
            offset += 4 + ((length + 3) & ~3);
        }
        return false;
    }

    private static void writeAttribute(ByteArrayOutputStream output, int type, byte[] value)
            throws Exception {
        output.write((type >>> 8) & 0xff);
        output.write(type & 0xff);
        output.write((value.length >>> 8) & 0xff);
        output.write(value.length & 0xff);
        output.write(value);
        for (int i = value.length; i % 4 != 0; i++) {
            output.write(0);
        }
    }

    private static byte[] join(byte[] first, byte[] second) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream(first.length + second.length);
        output.write(first);
        output.write(second);
        return output.toByteArray();
    }
}
