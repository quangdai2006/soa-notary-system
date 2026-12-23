package com.vku.soa.contract.dto;

import java.io.Serializable;

public class PublicKeyInfoDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String algorithm;
    private String signatureAlgorithm;
    private String keyId;
    private String publicKeyBase64;
    private String publicKeyPem;
    private String canonicalReceiptFormat;
    private String canonicalCrlFormat;

    public PublicKeyInfoDTO() {}

    public PublicKeyInfoDTO(String algorithm, String signatureAlgorithm, String keyId,
                            String publicKeyBase64, String publicKeyPem,
                            String canonicalReceiptFormat, String canonicalCrlFormat) {
        this.algorithm = algorithm;
        this.signatureAlgorithm = signatureAlgorithm;
        this.keyId = keyId;
        this.publicKeyBase64 = publicKeyBase64;
        this.publicKeyPem = publicKeyPem;
        this.canonicalReceiptFormat = canonicalReceiptFormat;
        this.canonicalCrlFormat = canonicalCrlFormat;
    }

    public String getAlgorithm() { return algorithm; }
    public void setAlgorithm(String algorithm) { this.algorithm = algorithm; }
    public String getSignatureAlgorithm() { return signatureAlgorithm; }
    public void setSignatureAlgorithm(String signatureAlgorithm) { this.signatureAlgorithm = signatureAlgorithm; }
    public String getKeyId() { return keyId; }
    public void setKeyId(String keyId) { this.keyId = keyId; }
    public String getPublicKeyBase64() { return publicKeyBase64; }
    public void setPublicKeyBase64(String publicKeyBase64) { this.publicKeyBase64 = publicKeyBase64; }
    public String getPublicKeyPem() { return publicKeyPem; }
    public void setPublicKeyPem(String publicKeyPem) { this.publicKeyPem = publicKeyPem; }
    public String getCanonicalReceiptFormat() { return canonicalReceiptFormat; }
    public void setCanonicalReceiptFormat(String canonicalReceiptFormat) { this.canonicalReceiptFormat = canonicalReceiptFormat; }
    public String getCanonicalCrlFormat() { return canonicalCrlFormat; }
    public void setCanonicalCrlFormat(String canonicalCrlFormat) { this.canonicalCrlFormat = canonicalCrlFormat; }
}
