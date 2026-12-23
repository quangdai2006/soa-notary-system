package com.vku.soa.contract.dto;

import java.io.Serializable;

public class ClusterMetricsDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private long totalNotarizeRequests;
    private long committedCount;
    private long compensatedCount;
    private long conflictCount;
    private long verifyRequests;
    private long revokedCount;
    private long auth401Count;
    private long auth403Count;
    private long payload413Count;
    private double avgLatencyMs;
    private long usedHeapMb;
    private long maxHeapMb;

    public ClusterMetricsDTO() {}

    public ClusterMetricsDTO(long totalNotarizeRequests, long committedCount, long compensatedCount,
                             long conflictCount, long verifyRequests, long revokedCount,
                             long auth401Count, long auth403Count, long payload413Count,
                             double avgLatencyMs, long usedHeapMb, long maxHeapMb) {
        this.totalNotarizeRequests = totalNotarizeRequests;
        this.committedCount = committedCount;
        this.compensatedCount = compensatedCount;
        this.conflictCount = conflictCount;
        this.verifyRequests = verifyRequests;
        this.revokedCount = revokedCount;
        this.auth401Count = auth401Count;
        this.auth403Count = auth403Count;
        this.payload413Count = payload413Count;
        this.avgLatencyMs = avgLatencyMs;
        this.usedHeapMb = usedHeapMb;
        this.maxHeapMb = maxHeapMb;
    }

    public long getTotalNotarizeRequests() { return totalNotarizeRequests; }
    public void setTotalNotarizeRequests(long totalNotarizeRequests) { this.totalNotarizeRequests = totalNotarizeRequests; }
    public long getCommittedCount() { return committedCount; }
    public void setCommittedCount(long committedCount) { this.committedCount = committedCount; }
    public long getCompensatedCount() { return compensatedCount; }
    public void setCompensatedCount(long compensatedCount) { this.compensatedCount = compensatedCount; }
    public long getConflictCount() { return conflictCount; }
    public void setConflictCount(long conflictCount) { this.conflictCount = conflictCount; }
    public long getVerifyRequests() { return verifyRequests; }
    public void setVerifyRequests(long verifyRequests) { this.verifyRequests = verifyRequests; }
    public long getRevokedCount() { return revokedCount; }
    public void setRevokedCount(long revokedCount) { this.revokedCount = revokedCount; }
    public long getAuth401Count() { return auth401Count; }
    public void setAuth401Count(long auth401Count) { this.auth401Count = auth401Count; }
    public long getAuth403Count() { return auth403Count; }
    public void setAuth403Count(long auth403Count) { this.auth403Count = auth403Count; }
    public long getPayload413Count() { return payload413Count; }
    public void setPayload413Count(long payload413Count) { this.payload413Count = payload413Count; }
    public double getAvgLatencyMs() { return avgLatencyMs; }
    public void setAvgLatencyMs(double avgLatencyMs) { this.avgLatencyMs = avgLatencyMs; }
    public long getUsedHeapMb() { return usedHeapMb; }
    public void setUsedHeapMb(long usedHeapMb) { this.usedHeapMb = usedHeapMb; }
    public long getMaxHeapMb() { return maxHeapMb; }
    public void setMaxHeapMb(long maxHeapMb) { this.maxHeapMb = maxHeapMb; }
}
