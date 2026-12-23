package com.vku.soa.contract.dto;

import java.io.Serializable;

public class ApiErrorDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String errorCode;
    private String message;
    private String correlationId;
    private String timestampIso;
    private String path;

    public ApiErrorDTO() {}

    public ApiErrorDTO(String errorCode, String message, String correlationId,
                       String timestampIso, String path) {
        this.errorCode = errorCode;
        this.message = message;
        this.correlationId = correlationId;
        this.timestampIso = timestampIso;
        this.path = path;
    }

    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public String getTimestampIso() { return timestampIso; }
    public void setTimestampIso(String timestampIso) { this.timestampIso = timestampIso; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
}
