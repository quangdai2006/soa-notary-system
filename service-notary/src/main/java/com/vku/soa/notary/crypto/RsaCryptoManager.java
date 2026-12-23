package com.vku.soa.notary.crypto;

import com.vku.soa.contract.dto.LedgerEntryDTO;
import com.vku.soa.contract.dto.PublicKeyInfoDTO;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

public class RsaCryptoManager {
    private static final String CANONICAL_RECEIPT_FORMAT = "docId|sha256Hex|author|timestampIso";
    private static final String CANONICAL_CRL_FORMAT = "CRL-V2|version|issuedAtIso|keyId|entries";

    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final String keyId;

    public RsaCryptoManager(Path keyDir) throws Exception {
        Files.createDirectories(keyDir);
        Path pubPath = keyDir.resolve("notary_public.key");
        Path privPath = keyDir.resolve("notary_private.key");

        if (Files.exists(pubPath) && Files.exists(privPath)) {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            this.publicKey = kf.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(pubPath)));
            this.privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(privPath)));
        } else {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            KeyPair kp = kpg.generateKeyPair();
            this.publicKey = kp.getPublic();
            this.privateKey = kp.getPrivate();
            Files.write(pubPath, publicKey.getEncoded());
            Files.write(privPath, privateKey.getEncoded());
        }
        this.keyId = computeKeyId(this.publicKey);
    }

    public String getKeyId() {
        return keyId;
    }

    public String getPublicKeyBase64() {
        return Base64.getEncoder().encodeToString(publicKey.getEncoded());
    }

    public String getPublicKeyPem() {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(publicKey.getEncoded());
        return "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----\n";
    }

    public PublicKeyInfoDTO getPublicKeyInfo() {
        return new PublicKeyInfoDTO(
                "RSA-2048",
                "SHA256withRSA",
                keyId,
                getPublicKeyBase64(),
                getPublicKeyPem(),
                CANONICAL_RECEIPT_FORMAT,
                CANONICAL_CRL_FORMAT
        );
    }

    public String signText(String payload) throws Exception {
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(privateKey);
        signer.update(payload.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(signer.sign());
    }

    public boolean verifyText(String payload, String signatureBase64) throws Exception {
        if (payload == null || signatureBase64 == null || signatureBase64.isBlank()) {
            return false;
        }
        byte[] sigBytes;
        try {
            sigBytes = Base64.getDecoder().decode(signatureBase64);
        } catch (IllegalArgumentException e) {
            return false;
        }
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(publicKey);
        verifier.update(payload.getBytes(StandardCharsets.UTF_8));
        return verifier.verify(sigBytes);
    }

    public String signCanonical(String docId, String sha256Hex, String author, String timestampIso) throws Exception {
        return signText(LedgerEntryDTO.canonicalReceiptPayload(docId, sha256Hex, author, timestampIso));
    }

    public boolean verifyCanonical(String docId, String sha256Hex, String author,
                                   String timestampIso, String signatureBase64) throws Exception {
        return verifyText(LedgerEntryDTO.canonicalReceiptPayload(docId, sha256Hex, author, timestampIso), signatureBase64);
    }

    private static String computeKeyId(PublicKey pub) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(pub.getEncoded());
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 8; i++) {
            sb.append(String.format("%02X", digest[i]));
        }
        return sb.toString();
    }
}
