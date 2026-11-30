package com.app.leafsfu.transport;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Date;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.springframework.stereotype.Component;

@Component
public final class DtlsSrtpIdentity {
    private final KeyPair keyPair;
    private final X509Certificate certificate;
    private final String sha256Fingerprint;

    public DtlsSrtpIdentity() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048, new SecureRandom());
            keyPair = generator.generateKeyPair();
            X500Name subject = new X500Name("CN=Meet SFU DTLS");
            JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                    subject,
                    BigInteger.valueOf(System.currentTimeMillis()),
                    new Date(System.currentTimeMillis() - 60_000),
                    new Date(System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000),
                    subject,
                    keyPair.getPublic());
            X509CertificateHolder holder = builder.build(
                    new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate()));
            certificate = new JcaX509CertificateConverter().getCertificate(holder);

            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(certificate.getEncoded());
            StringBuilder fingerprint = new StringBuilder();
            for (byte value : digest) {
                if (fingerprint.length() > 0) {
                    fingerprint.append(':');
                }
                fingerprint.append(String.format("%02X", value & 0xff));
            }
            sha256Fingerprint = fingerprint.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not create DTLS identity", exception);
        }
    }

    public X509Certificate certificate() {
        return certificate;
    }

    public KeyPair keyPair() {
        return keyPair;
    }

    public String sha256Fingerprint() {
        return sha256Fingerprint;
    }
}
