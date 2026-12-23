package com.vku.soa.contract.dto;

import java.io.Serializable;

public class RevokeCertificateRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String reason;

    public RevokeCertificateRequestDTO() {}

    public RevokeCertificateRequestDTO(String reason) {
        this.reason = reason;
    }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}
