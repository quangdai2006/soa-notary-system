package com.vku.soa.contract.dto;

import java.io.Serializable;

public class ServiceNodeInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String serviceName;
    private final String nodeId;
    private final String host;
    private final int port;
    private volatile String status;
    private volatile long lastHeartbeatMs;

    public ServiceNodeInfo(String serviceName, String nodeId, String host, int port) {
        this.serviceName = serviceName;
        this.nodeId = nodeId;
        this.host = host;
        this.port = port;
        this.status = "ONLINE";
        this.lastHeartbeatMs = System.currentTimeMillis();
    }

    public String getServiceName() { return serviceName; }
    public String getNodeId() { return nodeId; }
    public String getHost() { return host; }
    public int getPort() { return port; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getLastHeartbeatMs() { return lastHeartbeatMs; }
    public void setLastHeartbeatMs(long lastHeartbeatMs) { this.lastHeartbeatMs = lastHeartbeatMs; }
}