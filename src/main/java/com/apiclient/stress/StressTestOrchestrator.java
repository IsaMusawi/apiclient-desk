package com.apiclient.stress;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public final class StressTestOrchestrator implements AutoCloseable {

    @FunctionalInterface
    public interface RequestRunner {
        RequestResult execute() throws Exception;
    }

    public record RequestResult(int statusCode, long bytes) {
    }

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private ExecutorService virtualExecutor;
    private ScheduledExecutorService metricsScheduler;

    public boolean isRunning() {
        return running.get();
    }

    public void start(
            StressTestConfig config,
            RequestRunner runner,
            Consumer<MetricsSnapshot> onSnapshot,
            Consumer<MetricsSnapshot> onFinished
    ) {
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Stress test sedang berjalan.");
        }
        stopRequested.set(false);

        StressMetricsCollector collector = new StressMetricsCollector();
        Semaphore vuPermits = new Semaphore(config.virtualUsers());
        AtomicLong issuedCount = new AtomicLong(0L);
        long startNanos = System.nanoTime();
        long deadlineNanos = config.durationSeconds() > 0
                ? startNanos + TimeUnit.SECONDS.toNanos(config.durationSeconds())
                : Long.MAX_VALUE;
        long maxRequests = config.totalRequests() > 0 ? config.totalRequests() : Long.MAX_VALUE;

        virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();
        metricsScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "stress-metrics-ticker");
            t.setDaemon(true);
            return t;
        });

        metricsScheduler.scheduleAtFixedRate(() -> {
            if (onSnapshot != null) {
                onSnapshot.accept(collector.snapshot());
            }
        }, 250L, 333L, TimeUnit.MILLISECONDS);

        Thread coordinator = new Thread(() -> {
            try {
                if (config.loadMode() == StressTestConfig.LoadMode.OPEN_LOOP && config.targetRps() > 0) {
                    runOpenLoop(config, runner, collector, vuPermits, issuedCount, startNanos, deadlineNanos, maxRequests);
                } else {
                    runClosedLoop(config, runner, collector, issuedCount, deadlineNanos, maxRequests);
                }
            } finally {
                stopScheduler();
                shutdownExecutor();
                running.set(false);
                if (onFinished != null) {
                    onFinished.accept(collector.snapshot());
                }
            }
        }, "stress-coordinator");
        coordinator.setDaemon(true);
        coordinator.start();
    }

    private void runClosedLoop(
            StressTestConfig config,
            RequestRunner runner,
            StressMetricsCollector collector,
            AtomicLong issuedCount,
            long deadlineNanos,
            long maxRequests
    ) {
        int totalVu = config.virtualUsers();
        long rampDelayMs = (config.rampUpSeconds() > 0 && totalVu > 1)
                ? (config.rampUpSeconds() * 1000L) / totalVu
                : 0L;
        long minIntervalNanos = config.targetRps() > 0
                ? Math.max(1L, 1_000_000_000L / config.targetRps())
                : 0L;
        AtomicLong nextAllowedNanos = new AtomicLong(System.nanoTime());

        CountDownLatch latch = new CountDownLatch(totalVu);
        for (int i = 0; i < totalVu; i++) {
            if (stopRequested.get()) {
                latch.countDown();
                continue;
            }
            virtualExecutor.submit(() -> {
                collector.onVuStarted();
                try {
                    while (!stopRequested.get() && System.nanoTime() < deadlineNanos) {
                        if (issuedCount.incrementAndGet() > maxRequests) {
                            break;
                        }
                        if (minIntervalNanos > 0L) {
                            paceTokenBucket(nextAllowedNanos, minIntervalNanos);
                        }
                        if (stopRequested.get()) {
                            break;
                        }
                        executeOne(runner, collector);
                    }
                } finally {
                    collector.onVuFinished();
                    latch.countDown();
                }
            });

            if (rampDelayMs > 0L && i < totalVu - 1) {
                sleepQuietly(rampDelayMs);
            }
        }
        awaitLatch(latch);
    }

    private void runOpenLoop(
            StressTestConfig config,
            RequestRunner runner,
            StressMetricsCollector collector,
            Semaphore vuPermits,
            AtomicLong issuedCount,
            long startNanos,
            long deadlineNanos,
            long maxRequests
    ) {
        long intervalNanos = Math.max(1L, 1_000_000_000L / config.targetRps());
        long nextTickNanos = startNanos;

        while (!stopRequested.get() && System.nanoTime() < deadlineNanos) {
            if (issuedCount.incrementAndGet() > maxRequests) {
                break;
            }
            long waitNanos = nextTickNanos - System.nanoTime();
            if (waitNanos > 0L) {
                sleepNanos(waitNanos);
            }
            nextTickNanos += intervalNanos;

            if (!vuPermits.tryAcquire()) {
                continue;
            }
            virtualExecutor.submit(() -> {
                collector.onVuStarted();
                try {
                    executeOne(runner, collector);
                } finally {
                    collector.onVuFinished();
                    vuPermits.release();
                }
            });
        }
    }

    private static void executeOne(RequestRunner runner, StressMetricsCollector collector) {
        long t0 = System.nanoTime();
        try {
            RequestResult result = runner.execute();
            long elapsed = System.nanoTime() - t0;
            collector.recordSuccess(result.statusCode(), elapsed, result.bytes());
        } catch (Exception ex) {
            long elapsed = System.nanoTime() - t0;
            collector.recordNetworkError(elapsed);
        }
    }

    private void paceTokenBucket(AtomicLong nextAllowedNanos, long minIntervalNanos) {
        while (!stopRequested.get()) {
            long current = nextAllowedNanos.get();
            long now = System.nanoTime();
            long target = Math.max(current, now) + minIntervalNanos;
            if (nextAllowedNanos.compareAndSet(current, target)) {
                long wait = current - now;
                if (wait > 0L) {
                    sleepNanos(wait);
                }
                return;
            }
        }
    }

    public void emergencyStop() {
        stopRequested.set(true);
        stopScheduler();
        if (virtualExecutor != null) {
            virtualExecutor.shutdownNow();
        }
    }

    private void stopScheduler() {
        if (metricsScheduler != null) {
            metricsScheduler.shutdownNow();
            metricsScheduler = null;
        }
    }

    private void shutdownExecutor() {
        if (virtualExecutor != null) {
            virtualExecutor.shutdown();
            try {
                if (!virtualExecutor.awaitTermination(2L, TimeUnit.SECONDS)) {
                    virtualExecutor.shutdownNow();
                }
            } catch (InterruptedException ex) {
                virtualExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
            virtualExecutor = null;
        }
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleepNanos(long nanos) {
        long ms = nanos / 1_000_000L;
        int ns = (int) (nanos % 1_000_000L);
        try {
            Thread.sleep(ms, ns);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        emergencyStop();
        shutdownExecutor();
    }
}