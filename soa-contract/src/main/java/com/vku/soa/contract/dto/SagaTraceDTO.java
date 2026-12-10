package com.vku.soa.contract.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class SagaTraceDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String txId;
    private final String correlationId;
    private String finalState;
    private final List<String> stepLogs = new ArrayList<>();

    public SagaTraceDTO(String txId, String correlationId) {
        this.txId = txId;
        this.correlationId = correlationId;
        this.finalState = "STARTED";
    }

    public void addStep(String stepInfo) { this.stepLogs.add(stepInfo); }
    public String getTxId() { return txId; }
    public String getCorrelationId() { return correlationId; }
    public String getFinalState() { return finalState; }
    public void setFinalState(String finalState) { this.finalState = finalState; }
    public List<String> getStepLogs() { return stepLogs; }
}