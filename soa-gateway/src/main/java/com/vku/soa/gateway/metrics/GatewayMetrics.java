package com.vku.soa.gateway.metrics;

import com.vku.soa.contract.dto.ClusterMetricsDTO;

import java.util.concurrent.atomic.AtomicLong;

public class GatewayMetrics {
    private final AtomicLong totalNotarizeRequests = new AtomicLong(0);
    private final AtomicLong committedCount = new AtomicLong(0);
    private final AtomicLong compensatedCount = new AtomicLong(0);
    private final AtomicLong conflictCount = new AtomicLong(0);
    private final AtomicLong verifyRequests = new AtomicLong(0);
    private final AtomicLong revokedCount = new AtomicLong(0);
    private final AtomicLong auth401Count = new AtomicLong(0);
    private final AtomicLong auth403Count = new AtomicLong(0);
    private final AtomicLong payload413Count = new AtomicLong(0);
    private final AtomicLong totalLatencyMs = new AtomicLong(0);

    public void recordNotarize(String outcome, long durationMs) {
        totalNotarizeRequests.incrementAndGet();
        totalLatencyMs.addAndGet(durationMs);
        switch (outcome) {
            case "COMMITTED" -> committedCount.incrementAndGet();
            case "COMPENSATED" -> compensatedCount.incrementAndGet();
            case "CONFLICT" -> conflictCount.incrementAndGet();
        }
    }

    public void recordVerify() { verifyRequests.incrementAndGet(); }
    public void recordRevoked() { revokedCount.incrementAndGet(); }
    public void recordAuth401() { auth401Count.incrementAndGet(); }
    public void recordAuth403() { auth403Count.incrementAndGet(); }
    public void recordPayload413() { payload413Count.incrementAndGet(); }

    public ClusterMetricsDTO snapshot() {
        long total = totalNotarizeRequests.get();
        double avgMs = total == 0 ? 0.0 : Math.round(((double) totalLatencyMs.get() / total) * 100.0) / 100.0;
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        long maxMb = rt.maxMemory() / (1024 * 1024);
        return new ClusterMetricsDTO(
                total,
                committedCount.get(),
                compensatedCount.get(),
                conflictCount.get(),
                verifyRequests.get(),
                revokedCount.get(),
                auth401Count.get(),
                auth403Count.get(),
                payload413Count.get(),
                avgMs,
                usedMb,
                maxMb
        );
    }
}
