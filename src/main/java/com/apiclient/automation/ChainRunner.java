package com.apiclient.automation;

import com.apiclient.automation.ChainRunReport.ChainStepResult;
import com.apiclient.automation.ChainRunReport.ChainStepSpec;
import com.apiclient.automation.ChainRunReport.RunSummary;
import com.apiclient.automation.ChainRunReport.StepStatus;
import com.apiclient.core.CoreRequestEngine;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.security.AuthApplier;
import com.apiclient.security.AuthConfig;
import com.apiclient.storage.ApiCollection;
import com.apiclient.storage.CollectionFolder;
import com.apiclient.storage.SavedRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

public final class ChainRunner {

    @FunctionalInterface
    public interface AuthResolver {
        AuthConfig resolve(SavedRequest request);
    }

    @FunctionalInterface
    public interface EnvFlushCallback {
        void flush(Map<String, String> envOverrides) throws Exception;
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ChainRunner.class);
    private final CoreRequestEngine engine;
    private final AutomationEvaluator evaluator;
    private final ExecutorService runnerExecutor;
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private final AtomicReference<CoreRequestEngine.RequestExecution> activeExec = new AtomicReference<>();
    private final AtomicReference<Future<?>> activeFuture = new AtomicReference<>();

    public ChainRunner(CoreRequestEngine engine) {
        this(engine, new AutomationEvaluator());
    }

    public ChainRunner(CoreRequestEngine engine, AutomationEvaluator evaluator) {
        this.engine = Objects.requireNonNull(engine, "engine wajib diisi");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator wajib diisi");
        this.runnerExecutor = Executors.newVirtualThreadPerTaskExecutor();
    }

    public void cancel() {
        cancelRequested.set(true);
        CoreRequestEngine.RequestExecution exec = activeExec.get();
        if (exec != null) {
            runnerExecutor.execute(exec::cancel);
        }
        Future<?> f = activeFuture.get();
        if (f != null) {
            f.cancel(true);
        }
    }

    public void shutdown() {
        cancel();
        runnerExecutor.shutdownNow();
    }

    public static List<ChainStepSpec> flattenCollection(
            ApiCollection collection,
            Function<SavedRequest, List<AssertionRule>> assertionProvider,
            Function<SavedRequest, List<VariableExtractor>> extractorProvider
    ) {
        List<ChainStepSpec> out = new ArrayList<>();
        if (collection == null) {
            return out;
        }
        for (SavedRequest req : collection.requests()) {
            out.add(new ChainStepSpec(
                    collection.name(),
                    req,
                    assertionProvider == null ? List.of() : assertionProvider.apply(req),
                    extractorProvider == null ? List.of() : extractorProvider.apply(req)
            ));
        }
        flattenFolders(collection.folders(), collection.name(), assertionProvider, extractorProvider, out);
        return out;
    }

    public static List<ChainStepSpec> flattenFolder(
            String rootPath,
            CollectionFolder folder,
            Function<SavedRequest, List<AssertionRule>> assertionProvider,
            Function<SavedRequest, List<VariableExtractor>> extractorProvider
    ) {
        List<ChainStepSpec> out = new ArrayList<>();
        if (folder == null) {
            return out;
        }
        String path = (rootPath == null || rootPath.isBlank()) ? folder.name() : rootPath + " / " + folder.name();
        for (SavedRequest req : folder.requests()) {
            out.add(new ChainStepSpec(
                    path,
                    req,
                    assertionProvider == null ? List.of() : assertionProvider.apply(req),
                    extractorProvider == null ? List.of() : extractorProvider.apply(req)
            ));
        }
        flattenFolders(folder.folders(), path, assertionProvider, extractorProvider, out);
        return out;
    }

    private static void flattenFolders(
            List<CollectionFolder> folders,
            String prefix,
            Function<SavedRequest, List<AssertionRule>> assertionProvider,
            Function<SavedRequest, List<VariableExtractor>> extractorProvider,
            List<ChainStepSpec> out
    ) {
        if (folders == null) {
            return;
        }
        for (CollectionFolder f : folders) {
            String path = prefix.isEmpty() ? f.name() : prefix + " / " + f.name();
            for (SavedRequest req : f.requests()) {
                out.add(new ChainStepSpec(
                        path,
                        req,
                        assertionProvider == null ? List.of() : assertionProvider.apply(req),
                        extractorProvider == null ? List.of() : extractorProvider.apply(req)
                ));
            }
            flattenFolders(f.folders(), path, assertionProvider, extractorProvider, out);
        }
    }

    public Future<?> runAsync(
            String targetName,
            List<ChainStepSpec> steps,
            RuntimeVariableScope scope,
            ChainRunConfig config,
            AuthResolver authResolver,
            EnvFlushCallback envFlushCallback,
            Consumer<ChainStepResult> onStepCompleted,
            Consumer<RunSummary> onCompleted
    ) {
        cancelRequested.set(false);
        Future<?> future = runnerExecutor.submit(() -> {
            RunSummary summary = executeBlocking(
                    targetName,
                    steps,
                    scope,
                    config,
                    authResolver,
                    envFlushCallback,
                    onStepCompleted
            );
            if (onCompleted != null) {
                onCompleted.accept(summary);
            }
        });
        activeFuture.set(future);
        return future;
    }

    public RunSummary executeBlocking(
            String targetName,
            List<ChainStepSpec> steps,
            RuntimeVariableScope scope,
            ChainRunConfig config,
            AuthResolver authResolver,
            EnvFlushCallback envFlushCallback,
            Consumer<ChainStepResult> onStepCompleted
    ) {
        ChainRunConfig cfg = config == null ? ChainRunConfig.defaults() : config;
        RuntimeVariableScope varScope = scope == null ? new RuntimeVariableScope(Map.of()) : scope;
        List<ChainStepSpec> safeSteps = steps == null ? List.of() : steps;
        int limit = Math.min(safeSteps.size(), cfg.maxSteps());

        long startNanos = System.nanoTime();
        List<ChainStepResult> results = new ArrayList<>(limit);
        int passed = 0;
        int failed = 0;
        int skipped = 0;
        int cancelled = 0;
        boolean stoppedEarly = false;

        for (int i = 0; i < limit; i++) {
            ChainStepSpec spec = safeSteps.get(i);

            if (cancelRequested.get() || Thread.currentThread().isInterrupted()) {
                ChainStepResult c = ChainRunReport.cancelled(i, spec);
                results.add(c);
                cancelled++;
                stoppedEarly = true;
                notifyStep(onStepCompleted, c);
                break;
            }

            if (stoppedEarly) {
                ChainStepResult s = ChainRunReport.skipped(i, spec, "Dihentikan karena stop-on-fail");
                results.add(s);
                skipped++;
                notifyStep(onStepCompleted, s);
                continue;
            }

            ChainStepResult stepResult = runSingleStep(i, spec, varScope, authResolver);
            results.add(stepResult);
            if (stepResult.status() == StepStatus.PASSED) {
                passed++;
            } else if (stepResult.status() == StepStatus.CANCELLED) {
                cancelled++;
                stoppedEarly = true;
            } else {
                failed++;
                if (cfg.stopOnFail()) {
                    stoppedEarly = true;
                }
            }
            notifyStep(onStepCompleted, stepResult);

            if (!stoppedEarly && cfg.delayBetweenStepsMs() > 0 && i + 1 < limit) {
                try {
                    Thread.sleep(cfg.delayBetweenStepsMs());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    stoppedEarly = true;
                }
            }
        }

        if (cfg.flushEnvToDiskOnFinish() && envFlushCallback != null) {
            Map<String, String> envOverrides = varScope.snapshotEnvOverrides();
            if (!envOverrides.isEmpty()) {
                try {
                    envFlushCallback.flush(envOverrides);
                } catch (Exception ex) {
                    log.warn("Gagal flush ENV override ke disk: {}", ex.getMessage(), ex);
                }
            }
        }

        double totalDurationMs = (System.nanoTime() - startNanos) / 1_000_000.0;
        return new RunSummary(
                targetName == null ? "Chain" : targetName,
                limit,
                passed,
                failed,
                skipped,
                cancelled,
                totalDurationMs,
                stoppedEarly,
                results,
                varScope.snapshotSessionOverrides(),
                varScope.snapshotEnvOverrides()
        );
    }

    private ChainStepResult runSingleStep(
            int index,
            ChainStepSpec spec,
            RuntimeVariableScope scope,
            AuthResolver authResolver
    ) {
        SavedRequest saved = spec.request();
        HttpRequestData raw = saved.toRequestData();

        // Fase 1: Pre-request (resolve variabel dari base + env override + session override)
        AutomationEvaluator.PreRequestOutcome pre = evaluator.prepareRequest(raw, scope);
        HttpRequestData resolved = pre.resolvedRequest();
        List<String> unresolved = new ArrayList<>(pre.unresolvedVariables());

        if (authResolver != null) {
            AuthConfig auth = authResolver.resolve(saved);
            if (auth != null) {
                AuthConfig resolvedAuth = AuthApplier.resolveVariables(auth, scope.snapshotMerged());
                resolved = AuthApplier.apply(resolved, resolvedAuth);
            }
        }

        // Fase 2: HTTP Request
        CoreRequestEngine.RequestExecution exec;
        try {
            exec = engine.prepare(resolved);
        } catch (Exception ex) {
            return ChainRunReport.fromExecution(index, spec, resolved, unresolved, null, null, ex.getMessage());
        }

        activeExec.set(exec);
        try {
            HttpResponseData response = exec.execute();

            // Fase 3 & 4: Post-response assertions, extractors, dan update runtime scope
            AutomationEvaluator.PostResponseOutcome outcome = evaluator.evaluateResponse(
                    response,
                    spec.assertions(),
                    spec.extractors(),
                    scope
            );
            return ChainRunReport.fromExecution(index, spec, resolved, unresolved, response, outcome, null);
        } catch (Exception ex) {
            if (exec.isAborted() || cancelRequested.get() || Thread.currentThread().isInterrupted()) {
                return ChainRunReport.cancelled(index, spec);
            }
            return ChainRunReport.fromExecution(index, spec, resolved, unresolved, null, null, ex.getMessage());
        } finally {
            activeExec.compareAndSet(exec, null);
        }
    }

    private static void notifyStep(Consumer<ChainStepResult> cb, ChainStepResult result) {
        if (cb != null) {
            cb.accept(result);
        }
    }
}