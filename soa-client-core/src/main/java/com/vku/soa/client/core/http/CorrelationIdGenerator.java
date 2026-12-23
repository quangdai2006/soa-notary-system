package com.vku.soa.client.core.http;

import java.util.Locale;
import java.util.UUID;

public final class CorrelationIdGenerator {
    private CorrelationIdGenerator() {}

    public static String nextId() {
        String hex = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return "CID-" + hex.toUpperCase(Locale.ROOT);
    }
}