package com.vku.soa.contract.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class AuditTrailResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String correlationId;
    private List<AuditEventDTO> events = new ArrayList<>();
    private SagaTraceDTO sagaTrace;

    public AuditTrailResponseDTO() {}

    public AuditTrailResponseDTO(String correlationId, List<AuditEventDTO> events, SagaTraceDTO sagaTrace) {
        this.correlationId = correlationId;
        this.events = events != null ? new ArrayList<>(events) : new ArrayList<>();
        this.sagaTrace = sagaTrace;
    }

    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public List<AuditEventDTO> getEvents() { return events; }
    public void setEvents(List<AuditEventDTO> events) { this.events = events != null ? new ArrayList<>(events) : new ArrayList<>(); }
    public SagaTraceDTO getSagaTrace() { return sagaTrace; }
    public void setSagaTrace(SagaTraceDTO sagaTrace) { this.sagaTrace = sagaTrace; }
}
