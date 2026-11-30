package com.app.leafsfu.transport;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Hashtable;
import org.bouncycastle.crypto.params.AsymmetricKeyParameter;
import org.bouncycastle.crypto.util.PrivateKeyFactory;
import org.bouncycastle.tls.AbstractTlsServer;
import org.bouncycastle.tls.Certificate;
import org.bouncycastle.tls.CertificateRequest;
import org.bouncycastle.tls.CipherSuite;
import org.bouncycastle.tls.ClientCertificateType;
import org.bouncycastle.tls.HashAlgorithm;
import org.bouncycastle.tls.ProtocolVersion;
import org.bouncycastle.tls.SRTPProtectionProfile;
import org.bouncycastle.tls.SignatureAndHashAlgorithm;
import org.bouncycastle.tls.SignatureAlgorithm;
import org.bouncycastle.tls.TlsSRTPUtils;
import org.bouncycastle.tls.crypto.TlsCryptoParameters;
import org.bouncycastle.tls.UseSRTPData;
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner;
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto;

public final class WebRtcDtlsServer extends AbstractTlsServer {
    private static final String SRTP_EXPORTER_LABEL = "EXTRACTOR-dtls_srtp";

    private final DtlsSrtpIdentity identity;
    private final String expectedClientFingerprint;
    private final BcTlsCrypto bcCrypto;
    private int selectedSrtpProfile = -1;
    private byte[] srtpKeyingMaterial;

    public WebRtcDtlsServer(DtlsSrtpIdentity identity, String expectedClientFingerprint) {
        super(new BcTlsCrypto());
        this.identity = identity;
        this.expectedClientFingerprint = normalizeFingerprint(expectedClientFingerprint);
        this.bcCrypto = (BcTlsCrypto) getCrypto();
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
    public void processClientExtensions(Hashtable extensions) throws IOException {
        super.processClientExtensions(extensions);
        UseSRTPData offered = TlsSRTPUtils.getUseSRTPExtension(extensions);
        if (offered == null) {
            throw new IOException("Client did not offer the DTLS-SRTP extension");
        }
        for (int profile : offered.getProtectionProfiles()) {
            if (profile == SRTPProtectionProfile.SRTP_AES128_CM_HMAC_SHA1_80) {
                selectedSrtpProfile = profile;
                break;
            }
        }
        if (selectedSrtpProfile < 0) {
            throw new IOException("Client offered no supported SRTP protection profile");
        }
    }

    @Override
    public Hashtable getServerExtensions() throws IOException {
        Hashtable extensions = super.getServerExtensions();
        if (selectedSrtpProfile < 0) {
            throw new IOException("DTLS-SRTP profile was not negotiated");
        }
        TlsSRTPUtils.addUseSRTPExtension(
                extensions, new UseSRTPData(new int[] { selectedSrtpProfile }, new byte[0]));
        return extensions;
    }

    @Override
    public org.bouncycastle.tls.TlsCredentials getCredentials() throws IOException {
        try {
            org.bouncycastle.tls.crypto.TlsCertificate tlsCertificate =
                    bcCrypto.createCertificate(identity.certificate().getEncoded());
            Certificate certificate = new Certificate(
                    new org.bouncycastle.tls.crypto.TlsCertificate[] { tlsCertificate });
            AsymmetricKeyParameter privateKey =
                    PrivateKeyFactory.createKey(identity.keyPair().getPrivate().getEncoded());
            return new BcDefaultTlsCredentialedSigner(
                    new TlsCryptoParameters(context),
                    bcCrypto,
                    privateKey,
                    certificate,
                    new SignatureAndHashAlgorithm(HashAlgorithm.sha256, SignatureAlgorithm.rsa));
        } catch (Exception exception) {
            throw new IOException("Could not create DTLS server credentials", exception);
        }
    }

    @Override
    public CertificateRequest getCertificateRequest() throws IOException {
        java.util.Vector<SignatureAndHashAlgorithm> algorithms = new java.util.Vector<>();
        algorithms.add(new SignatureAndHashAlgorithm(HashAlgorithm.sha256, SignatureAlgorithm.ecdsa));
        algorithms.add(new SignatureAndHashAlgorithm(HashAlgorithm.sha256, SignatureAlgorithm.rsa));
        return new CertificateRequest(
                new short[] { ClientCertificateType.ecdsa_sign, ClientCertificateType.rsa_sign },
                algorithms,
                new java.util.Vector<>());
    }

    @Override
    public void notifyClientCertificate(Certificate clientCertificate) throws IOException {
        if (clientCertificate == null || clientCertificate.isEmpty()) {
            throw new IOException("WebRTC client did not provide a DTLS certificate");
        }
        try {
            byte[] encoded = clientCertificate.getCertificateAt(0).getEncoded();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(encoded);
            if (!MessageDigest.isEqual(digest, parseFingerprint(expectedClientFingerprint))) {
                throw new IOException("DTLS client certificate does not match the SDP fingerprint");
            }
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    @Override
    public void notifyHandshakeComplete() throws IOException {
        super.notifyHandshakeComplete();
        srtpKeyingMaterial = context.exportKeyingMaterial(SRTP_EXPORTER_LABEL, null, 60);
    }

    public byte[] exportSrtpKeyingMaterial() throws IOException {
        if (srtpKeyingMaterial == null || selectedSrtpProfile < 0) {
            throw new IOException("DTLS-SRTP handshake is incomplete");
        }
        return srtpKeyingMaterial.clone();
    }

    public int selectedSrtpProfile() {
        return selectedSrtpProfile;
    }

    private static String normalizeFingerprint(String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) {
            throw new IllegalArgumentException("Expected client DTLS fingerprint is required");
        }
        return fingerprint.replace(":", "").replaceAll("\\s", "").toUpperCase(java.util.Locale.ROOT);
    }

    private static byte[] parseFingerprint(String fingerprint) throws IOException {
        String normalized = normalizeFingerprint(fingerprint);
        if (normalized.length() != 64) {
            throw new IOException("Invalid SHA-256 DTLS fingerprint in SDP");
        }
        byte[] digest = new byte[32];
        for (int i = 0; i < digest.length; i++) {
            try {
                digest[i] = (byte) Integer.parseInt(normalized.substring(i * 2, i * 2 + 2), 16);
            } catch (NumberFormatException exception) {
                throw new IOException("Invalid SHA-256 DTLS fingerprint in SDP", exception);
            }
        }
        return digest;
    }
}
