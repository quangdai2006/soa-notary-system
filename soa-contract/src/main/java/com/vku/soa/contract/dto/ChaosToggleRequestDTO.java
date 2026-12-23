package com.vku.soa.contract.dto;

import java.io.Serializable;

public class ChaosToggleRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String mode;

    public ChaosToggleRequestDTO() {}

    public ChaosToggleRequestDTO(String mode) {
        this.mode = mode;
    }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
}
