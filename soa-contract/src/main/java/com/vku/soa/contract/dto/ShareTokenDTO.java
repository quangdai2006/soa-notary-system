package com.vku.soa.contract.dto;

import java.io.Serializable;

public class ShareTokenDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String tokenId;
    private String docId;
    private String shareCode;
    private String expiresAtIso;
    private int maxUses;
    private int usedCount;
    private boolean revoked;
    private String note;

    public ShareTokenDTO() {}

    public ShareTokenDTO(String tokenId, String docId, String shareCode, String expiresAtIso,
                         int maxUses, int usedCount, boolean revoked, String note) {
        this.tokenId = tokenId;
        this.docId = docId;
        this.shareCode = shareCode;
        this.expiresAtIso = expiresAtIso;
        this.maxUses = maxUses;
        this.usedCount = usedCount;
        this.revoked = revoked;
        this.note = note;
    }

    public String getTokenId() { return tokenId; }
    public void setTokenId(String tokenId) { this.tokenId = tokenId; }
    public String getDocId() { return docId; }
    public void setDocId(String docId) { this.docId = docId; }
    public String getShareCode() { return shareCode; }
    public void setShareCode(String shareCode) { this.shareCode = shareCode; }
    public String getExpiresAtIso() { return expiresAtIso; }
    public void setExpiresAtIso(String expiresAtIso) { this.expiresAtIso = expiresAtIso; }
    public int getMaxUses() { return maxUses; }
    public void setMaxUses(int maxUses) { this.maxUses = maxUses; }
    public int getUsedCount() { return usedCount; }
    public void setUsedCount(int usedCount) { this.usedCount = usedCount; }
    public boolean isRevoked() { return revoked; }
    public void setRevoked(boolean revoked) { this.revoked = revoked; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}