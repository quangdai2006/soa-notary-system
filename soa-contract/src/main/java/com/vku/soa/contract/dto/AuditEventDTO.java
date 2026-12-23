package com.vku.soa.contract.dto;

import java.io.Serializable;

public class AuditEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String timestampIso;
    private String correlationId;
    private String clientId;
    private ClientRole role;
    private String method;
    private String path;
    private int httpStatus;
    private String action;
    private String detail;

    public AuditEventDTO() {}

    public AuditEventDTO(String timestampIso, String correlationId, String clientId,
                         ClientRole role, String method, String path,
                         int httpStatus, String action, String detail) {
        this.timestampIso = timestampIso;
        this.correlationId = correlationId;
        this.clientId = clientId;
        this.role = role;
        this.method = method;
        this.path = path;
        this.httpStatus = httpStatus;
        this.action = action;
        this.detail = detail;
    }

    public String getTimestampIso() { return timestampIso; }
    public void setTimestampIso(String timestampIso) { this.timestampIso = timestampIso; }
    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }
    public ClientRole getRole() { return role; }
    public void setRole(ClientRole role) { this.role = role; }
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public int getHttpStatus() { return httpStatus; }
    public void setHttpStatus(int httpStatus) { this.httpStatus = httpStatus; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
}
