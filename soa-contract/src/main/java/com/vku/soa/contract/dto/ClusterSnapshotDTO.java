package com.vku.soa.contract.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class ClusterSnapshotDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String gatewayId;
    private List<ServiceNodeInfo> nodes = new ArrayList<>();
    private List<TopologyEventDTO> recentEvents = new ArrayList<>();
    private ClusterMetricsDTO metrics;
    private long crlVersion;
    private boolean chaosEnabled;
    private boolean chaosSagaFailArmed;

    public ClusterSnapshotDTO() {}

    public ClusterSnapshotDTO(String gatewayId, List<ServiceNodeInfo> nodes,
                              List<TopologyEventDTO> recentEvents, ClusterMetricsDTO metrics,
                              long crlVersion, boolean chaosEnabled, boolean chaosSagaFailArmed) {
        this.gatewayId = gatewayId;
        this.nodes = nodes != null ? new ArrayList<>(nodes) : new ArrayList<>();
        this.recentEvents = recentEvents != null ? new ArrayList<>(recentEvents) : new ArrayList<>();
        this.metrics = metrics;
        this.crlVersion = crlVersion;
        this.chaosEnabled = chaosEnabled;
        this.chaosSagaFailArmed = chaosSagaFailArmed;
    }

    public String getGatewayId() { return gatewayId; }
    public void setGatewayId(String gatewayId) { this.gatewayId = gatewayId; }
    public List<ServiceNodeInfo> getNodes() { return nodes; }
    public void setNodes(List<ServiceNodeInfo> nodes) { this.nodes = nodes != null ? new ArrayList<>(nodes) : new ArrayList<>(); }
    public List<TopologyEventDTO> getRecentEvents() { return recentEvents; }
    public void setRecentEvents(List<TopologyEventDTO> recentEvents) { this.recentEvents = recentEvents != null ? new ArrayList<>(recentEvents) : new ArrayList<>(); }
    public ClusterMetricsDTO getMetrics() { return metrics; }
    public void setMetrics(ClusterMetricsDTO metrics) { this.metrics = metrics; }
    public long getCrlVersion() { return crlVersion; }
    public void setCrlVersion(long crlVersion) { this.crlVersion = crlVersion; }
    public boolean isChaosEnabled() { return chaosEnabled; }
    public void setChaosEnabled(boolean chaosEnabled) { this.chaosEnabled = chaosEnabled; }
    public boolean isChaosSagaFailArmed() { return chaosSagaFailArmed; }
    public void setChaosSagaFailArmed(boolean chaosSagaFailArmed) { this.chaosSagaFailArmed = chaosSagaFailArmed; }
}
