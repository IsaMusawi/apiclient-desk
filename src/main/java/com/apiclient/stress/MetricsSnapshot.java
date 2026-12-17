package com.apiclient.stress;

public record MetricsSnapshot(
        long timestampMillis,
        double elapsedSeconds,
        int activeVirtualUsers,
        long totalRequests,
        long successCount,
        long errorCount,
        double currentRps,
        double averageRps,
        double errorRatePercent,
        double minMs,
        double avgMs,
        double maxMs,
        double p50Ms,
        double p95Ms,
        double p99Ms,
        long status2xx,
        long status3xx,
        long status4xx,
        long status5xx,
        long networkErrors,
        long totalBytes
) {
}