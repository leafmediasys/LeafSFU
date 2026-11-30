package com.app.leafsfu.transport;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Hashtable;
import java.util.Vector;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.crypto.params.AsymmetricKeyParameter;
import org.bouncycastle.crypto.util.PrivateKeyFactory;
import org.bouncycastle.tls.AbstractTlsClient;
import org.bouncycastle.tls.Certificate;
import org.bouncycastle.tls.CertificateRequest;
import org.bouncycastle.tls.CipherSuite;
import org.bouncycastle.tls.DTLSClientProtocol;
import org.bouncycastle.tls.DTLSServerProtocol;
import org.bouncycastle.tls.DTLSTransport;
import org.bouncycastle.tls.DatagramTransport;
import org.bouncycastle.tls.HashAlgorithm;
import org.bouncycastle.tls.ProtocolVersion;
import org.bouncycastle.tls.SRTPProtectionProfile;
import org.bouncycastle.tls.SignatureAndHashAlgorithm;
import org.bouncycastle.tls.SignatureAlgorithm;
import org.bouncycastle.tls.TlsAuthentication;
import org.bouncycastle.tls.TlsSRTPUtils;
import org.bouncycastle.tls.TlsServerCertificate;
import org.bouncycastle.tls.UseSRTPData;
import org.bouncycastle.tls.crypto.TlsCryptoParameters;
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner;
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto;
import org.junit.jupiter.api.Test;

class WebRtcDtlsServerTest {

    @Test
    void completesDtlsSrtpHandshakeAndExportsMatchingKeys() throws Exception {
        DtlsSrtpIdentity serverIdentity = new DtlsSrtpIdentity();
        DtlsSrtpIdentity clientIdentity = new DtlsSrtpIdentity();
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (DatagramSocket serverSocket = new DatagramSocket(0, loopback);
                DatagramSocket clientSocket = new DatagramSocket(0, loopback);
                ExecutorService executor = Executors.newFixedThreadPool(2)) {
            serverSocket.setSoTimeout(3000);
            clientSocket.setSoTimeout(3000);
            SocketDatagramTransport serverTransport =
                    new SocketDatagramTransport(serverSocket, clientSocket.getLocalSocketAddress());
            SocketDatagramTransport clientTransport =
                    new SocketDatagramTransport(clientSocket, serverSocket.getLocalSocketAddress());
            WebRtcDtlsServer server = new WebRtcDtlsServer(
                    serverIdentity, fingerprint(clientIdentity.certificate().getEncoded()));
            TestTlsClient client = new TestTlsClient(
                    clientIdentity, fingerprint(serverIdentity.certificate().getEncoded()));

            Future<byte[]> serverExporter = executor.submit(() -> {
                DTLSTransport transport = new DTLSServerProtocol().accept(server, serverTransport);
                try {
                    return server.exportSrtpKeyingMaterial();
                } finally {
                    transport.close();
                }
            });
            Future<byte[]> clientExporter = executor.submit(() -> {
                DTLSTransport transport = new DTLSClientProtocol().connect(client, clientTransport);
                try {
                    return client.exportSrtpKeyingMaterial();
                } finally {
                    transport.close();
                }
            });

            assertArrayEquals(
                    serverExporter.get(10, TimeUnit.SECONDS),
                    clientExporter.get(10, TimeUnit.SECONDS));
            assertEquals(
                    SRTPProtectionProfile.SRTP_AES128_CM_HMAC_SHA1_80,
                    server.selectedSrtpProfile());
        } finally {
            // Socket and transport lifetimes are scoped to this test.
        }
    }

    private static String fingerprint(byte[] certificate) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate);
        StringBuilder value = new StringBuilder();
        for (byte b : digest) {
            if (!value.isEmpty()) value.append(':');
            value.append(String.format("%02X", b & 0xff));
        }
        return value.toString();
    }

    private static final class TestTlsClient extends AbstractTlsClient {
        private final DtlsSrtpIdentity identity;
        private final String expectedServerFingerprint;
        private final BcTlsCrypto crypto;
        private byte[] srtpKeyingMaterial;

        private TestTlsClient(DtlsSrtpIdentity identity, String expectedServerFingerprint) {
            super(new BcTlsCrypto());
            this.identity = identity;
            this.expectedServerFingerprint = expectedServerFingerprint;
            this.crypto = (BcTlsCrypto) getCrypto();
        }

        @Override
        protected int[] getSupportedCipherSuites() {
            return new int[] { CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256 };
        }

        @Override
        public ProtocolVersion[] getProtocolVersions() {
            return new ProtocolVersion[] { ProtocolVersion.DTLSv12 };
        }

        @Override
        public Hashtable getClientExtensions() throws IOException {
            Hashtable extensions = super.getClientExtensions();
            TlsSRTPUtils.addUseSRTPExtension(
                    extensions,
                    new UseSRTPData(
                            new int[] { SRTPProtectionProfile.SRTP_AES128_CM_HMAC_SHA1_80 },
                            new byte[0]));
            return extensions;
        }

        @Override
        public TlsAuthentication getAuthentication() {
            return new TlsAuthentication() {
                @Override
                public void notifyServerCertificate(TlsServerCertificate serverCertificate)
                        throws IOException {
                    try {
                        byte[] certificate =
                                serverCertificate.getCertificate().getCertificateAt(0).getEncoded();
                        byte[] actual = MessageDigest.getInstance("SHA-256").digest(certificate);
                        if (!MessageDigest.isEqual(actual, parseFingerprint(expectedServerFingerprint))) {
                            throw new IOException("Unexpected server DTLS certificate");
                        }
                    } catch (java.security.GeneralSecurityException exception) {
                        throw new IOException("Could not validate server certificate", exception);
                    }
                }

                @Override
                public org.bouncycastle.tls.TlsCredentials getClientCredentials(
                        CertificateRequest request) throws IOException {
                    try {
                        org.bouncycastle.tls.crypto.TlsCertificate tlsCertificate =
                                crypto.createCertificate(identity.certificate().getEncoded());
                        Certificate certificate = new Certificate(
                                new org.bouncycastle.tls.crypto.TlsCertificate[] { tlsCertificate });
                        AsymmetricKeyParameter privateKey = PrivateKeyFactory.createKey(
                                identity.keyPair().getPrivate().getEncoded());
                        return new BcDefaultTlsCredentialedSigner(
                                new TlsCryptoParameters(context),
                                crypto,
                                privateKey,
                                certificate,
                                new SignatureAndHashAlgorithm(
                                        HashAlgorithm.sha256, SignatureAlgorithm.rsa));
                    } catch (Exception exception) {
                        throw new IOException("Could not create client DTLS credentials", exception);
                    }
                }
            };
        }

        @Override
        public void notifyHandshakeComplete() throws IOException {
            super.notifyHandshakeComplete();
            srtpKeyingMaterial =
                    context.exportKeyingMaterial("EXTRACTOR-dtls_srtp", null, 60);
        }

        private byte[] exportSrtpKeyingMaterial() throws IOException {
            if (srtpKeyingMaterial == null) {
                throw new IOException("DTLS-SRTP handshake is incomplete");
            }
            return srtpKeyingMaterial.clone();
        }

        private static byte[] parseFingerprint(String fingerprint) {
            return Arrays.stream(fingerprint.split(":"))
                    .mapToInt(value -> Integer.parseInt(value, 16))
                    .collect(
                            () -> new java.io.ByteArrayOutputStream(32),
                            (output, value) -> output.write(value),
                            (left, right) -> {
                                try {
                                    right.writeTo(left);
                                } catch (IOException exception) {
                                    throw new IllegalStateException(exception);
                                }
                            })
                    .toByteArray();
        }
    }

    private static final class SocketDatagramTransport implements DatagramTransport {
        private final DatagramSocket socket;
        private final InetSocketAddress remoteAddress;

        private SocketDatagramTransport(DatagramSocket socket, java.net.SocketAddress remoteAddress) {
            this.socket = socket;
            this.remoteAddress = (InetSocketAddress) remoteAddress;
        }

        @Override
        public int getReceiveLimit() {
            return 1500;
        }

        @Override
        public int getSendLimit() {
            return 1500;
        }

        @Override
        public int receive(byte[] buffer, int offset, int length, int waitMillis) throws IOException {
            socket.setSoTimeout(Math.max(waitMillis, 1));
            DatagramPacket packet = new DatagramPacket(buffer, offset, length);
            try {
                socket.receive(packet);
                if (!packet.getSocketAddress().equals(remoteAddress)) {
                    return -1;
                }
                return packet.getLength();
            } catch (SocketTimeoutException exception) {
                return -1;
            }
        }

        @Override
        public void send(byte[] buffer, int offset, int length) throws IOException {
            socket.send(new DatagramPacket(buffer, offset, length, remoteAddress));
        }

        @Override
        public void close() {
        }
    }
}
