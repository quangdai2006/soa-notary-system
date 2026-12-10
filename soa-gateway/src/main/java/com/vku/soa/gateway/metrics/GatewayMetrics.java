package com.vku.soa.gateway.metrics;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public class GatewayMetrics {
    private final AtomicLong totalNotarizeRequests = new AtomicLong(0);
    private final AtomicLong committedCount = new AtomicLong(0);
    private final AtomicLong compensatedCount = new AtomicLong(0);
    private final AtomicLong conflictCount = new AtomicLong(0);
    private final AtomicLong verifyRequests = new AtomicLong(0);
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

    public void recordVerify() {
        verifyRequests.incrementAndGet();
    }

    public Map<String, Object> snapshot() {
        long total = totalNotarizeRequests.get();
        double avgMs = total == 0 ? 0.0 : (double) totalLatencyMs.get() / total;
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("totalNotarizeRequests", total);
        map.put("committedCount", committedCount.get());
        map.put("compensatedCount", compensatedCount.get());
        map.put("conflictCount", conflictCount.get());
        map.put("verifyRequests", verifyRequests.get());
        map.put("avgLatencyMs", Math.round(avgMs * 100.0) / 100.0);
        return map;
    }
}