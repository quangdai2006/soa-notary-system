package com.vku.soa.contract.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class SignedCrlSnapshotDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long version;
    private String issuedAtIso;
    private String keyId;
    private List<RevocationRecordDTO> entries = new ArrayList<>();
    private String signatureBase64;

    public SignedCrlSnapshotDTO() {}

    public SignedCrlSnapshotDTO(long version, String issuedAtIso, String keyId,
                                List<RevocationRecordDTO> entries, String signatureBase64) {
        this.version = version;
        this.issuedAtIso = issuedAtIso;
        this.keyId = keyId;
        this.entries = entries != null ? new ArrayList<>(entries) : new ArrayList<>();
        this.signatureBase64 = signatureBase64;
    }

    public String toCanonicalPayload() {
        return buildCanonicalPayload(version, issuedAtIso, keyId, entries);
    }

    public static String buildCanonicalPayload(long version, String issuedAtIso, String keyId,
                                               List<RevocationRecordDTO> entries) {
        String joined = "";
        if (entries != null && !entries.isEmpty()) {
            List<RevocationRecordDTO> sorted = new ArrayList<>(entries);
            sorted.sort(Comparator.comparing(
                    RevocationRecordDTO::getCertificateId,
                    Comparator.nullsFirst(String::compareTo)
            ));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < sorted.size(); i++) {
                RevocationRecordDTO r = sorted.get(i);
                if (i > 0) sb.append(';');
                String hash = r.getSha256Hex() == null ? "" : r.getSha256Hex().toLowerCase(Locale.ROOT);
                sb.append(safe(r.getCertificateId())).append(',')
                  .append(safe(r.getDocId())).append(',')
                  .append(hash).append(',')
                  .append(safe(r.getRevokedAtIso()));
            }
            joined = sb.toString();
        }
        return "CRL-V2|" + version + "|" + safe(issuedAtIso) + "|" + safe(keyId) + "|" + joined;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public String getIssuedAtIso() { return issuedAtIso; }
    public void setIssuedAtIso(String issuedAtIso) { this.issuedAtIso = issuedAtIso; }
    public String getKeyId() { return keyId; }
    public void setKeyId(String keyId) { this.keyId = keyId; }
    public List<RevocationRecordDTO> getEntries() { return entries; }
    public void setEntries(List<RevocationRecordDTO> entries) { this.entries = entries != null ? new ArrayList<>(entries) : new ArrayList<>(); }
    public String getSignatureBase64() { return signatureBase64; }
    public void setSignatureBase64(String signatureBase64) { this.signatureBase64 = signatureBase64; }
}
