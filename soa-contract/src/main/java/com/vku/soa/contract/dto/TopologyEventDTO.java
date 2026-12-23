package com.vku.soa.contract.dto;

import java.io.Serializable;

public class TopologyEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String timestamp;
    private String eventType;
    private String serviceName;
    private String nodeId;
    private String endpoint;
    private String status;

    public TopologyEventDTO() {}

    public TopologyEventDTO(String timestamp, String eventType, String serviceName,
                            String nodeId, String endpoint, String status) {
        this.timestamp = timestamp;
        this.eventType = eventType;
        this.serviceName = serviceName;
        this.nodeId = nodeId;
        this.endpoint = endpoint;
        this.status = status;
    }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getServiceName() { return serviceName; }
    public void setServiceName(String serviceName) { this.serviceName = serviceName; }
    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
