package com.apiclient.stress;

import org.HdrHistogram.Histogram;
import org.HdrHistogram.Recorder;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

public final class StressMetricsCollector {

    private static final long MAX_TRACKABLE_MICROS = TimeUnit.SECONDS.toMicros(60);

    private final Recorder histogramRecorder = new Recorder(MAX_TRACKABLE_MICROS, 3);
    private final Histogram accumulatedHistogram = new Histogram(MAX_TRACKABLE_MICROS, 3);

    private final AtomicInteger activeVu = new AtomicInteger(0);
    private final LongAdder totalRequests = new LongAdder();
    private final LongAdder successCount = new LongAdder();
    private final LongAdder errorCount = new LongAdder();
    private final LongAdder status2xx = new LongAdder();
    private final LongAdder status3xx = new LongAdder();
    private final LongAdder status4xx = new LongAdder();
    private final LongAdder status5xx = new LongAdder();
    private final LongAdder networkErrors = new LongAdder();
    private final LongAdder totalBytes = new LongAdder();

    private final long startNanos = System.nanoTime();
    private long lastSnapshotNanos = startNanos;
    private long lastSnapshotTotal = 0L;

    public void onVuStarted() {
        activeVu.incrementAndGet();
    }

    public void onVuFinished() {
        activeVu.decrementAndGet();
    }

    public void recordSuccess(int statusCode, long elapsedNanos, long bytes) {
        totalRequests.increment();
        totalBytes.add(Math.max(0L, bytes));
        recordLatency(elapsedNanos);

        if (statusCode >= 200 && statusCode < 300) {
            status2xx.increment();
            successCount.increment();
        } else if (statusCode >= 300 && statusCode < 400) {
            status3xx.increment();
            successCount.increment();
        } else if (statusCode >= 400 && statusCode < 500) {
            status4xx.increment();
            errorCount.increment();
        } else if (statusCode >= 500) {
            status5xx.increment();
            errorCount.increment();
        } else {
            errorCount.increment();
        }
    }

    public void recordNetworkError(long elapsedNanos) {
        totalRequests.increment();
        errorCount.increment();
        networkErrors.increment();
        recordLatency(elapsedNanos);
    }

    private void recordLatency(long elapsedNanos) {
        long micros = Math.max(1L, TimeUnit.NANOSECONDS.toMicros(elapsedNanos));
        long clamped = Math.min(micros, MAX_TRACKABLE_MICROS);
        histogramRecorder.recordValue(clamped);
    }

    public synchronized MetricsSnapshot snapshot() {
        Histogram interval = histogramRecorder.getIntervalHistogram();
        accumulatedHistogram.add(interval);

        long nowNanos = System.nanoTime();
        double elapsedSec = Math.max(0.001, (nowNanos - startNanos) / 1_000_000_000.0);
        double intervalSec = Math.max(0.001, (nowNanos - lastSnapshotNanos) / 1_000_000_000.0);

        long total = totalRequests.sum();
        long delta = Math.max(0L, total - lastSnapshotTotal);
        double currentRps = delta / intervalSec;
        double avgRps = total / elapsedSec;

        lastSnapshotNanos = nowNanos;
        lastSnapshotTotal = total;

        long errors = errorCount.sum();
        double errRate = total == 0L ? 0.0 : (errors * 100.0) / total;

        boolean hasData = accumulatedHistogram.getTotalCount() > 0L;
        double minMs = hasData ? accumulatedHistogram.getMinValue() / 1000.0 : 0.0;
        double avgMs = hasData ? accumulatedHistogram.getMean() / 1000.0 : 0.0;
        double maxMs = hasData ? accumulatedHistogram.getMaxValue() / 1000.0 : 0.0;
        double p50Ms = hasData ? accumulatedHistogram.getValueAtPercentile(50.0) / 1000.0 : 0.0;
        double p95Ms = hasData ? accumulatedHistogram.getValueAtPercentile(95.0) / 1000.0 : 0.0;
        double p99Ms = hasData ? accumulatedHistogram.getValueAtPercentile(99.0) / 1000.0 : 0.0;

        return new MetricsSnapshot(
                System.currentTimeMillis(),
                elapsedSec,
                activeVu.get(),
                total,
                successCount.sum(),
                errors,
                currentRps,
                avgRps,
                errRate,
                minMs,
                avgMs,
                maxMs,
                p50Ms,
                p95Ms,
                p99Ms,
                status2xx.sum(),
                status3xx.sum(),
                status4xx.sum(),
                status5xx.sum(),
                networkErrors.sum(),
                totalBytes.sum()
        );
    }
}