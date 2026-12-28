package com.apiclient.automation;

import com.apiclient.automation.AssertionRule.AssertionResult;
import com.apiclient.automation.VariableExtractor.ExtractionResult;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.storage.SavedRequest;

import java.util.List;
import java.util.Map;

public final class ChainRunReport {

    public enum StepStatus {
        PASSED,
        FAILED,
        SKIPPED,
        CANCELLED
    }

    public record ChainStepSpec(
            String folderPath,
            SavedRequest request,
            List<AssertionRule> assertions,
            List<VariableExtractor> extractors
    ) {
        public ChainStepSpec {
            folderPath = folderPath == null ? "" : folderPath;
            assertions = assertions == null ? List.of() : List.copyOf(assertions);
            extractors = extractors == null ? List.of() : List.copyOf(extractors);
        }
    }

    public record ChainStepResult(
            int index,
            String folderPath,
            String requestId,
            String requestName,
            StepStatus status,
            int statusCode,
            double elapsedMs,
            long responseBytes,
            List<String> unresolvedVariables,
            List<AssertionResult> assertions,
            List<ExtractionResult> extractions,
            String errorMessage
    ) {
        public ChainStepResult {
            unresolvedVariables = unresolvedVariables == null ? List.of() : List.copyOf(unresolvedVariables);
            assertions = assertions == null ? List.of() : List.copyOf(assertions);
            extractions = extractions == null ? List.of() : List.copyOf(extractions);
        }
    }

    public record RunSummary(
            String targetName,
            int totalSteps,
            int passedSteps,
            int failedSteps,
            int skippedSteps,
            int cancelledSteps,
            double totalDurationMs,
            boolean stoppedEarly,
            List<ChainStepResult> steps,
            Map<String, String> finalSessionOverrides,
            Map<String, String> finalEnvOverrides
    ) {
        public RunSummary {
            steps = steps == null ? List.of() : List.copyOf(steps);
            finalSessionOverrides = finalSessionOverrides == null ? Map.of() : Map.copyOf(finalSessionOverrides);
            finalEnvOverrides = finalEnvOverrides == null ? Map.of() : Map.copyOf(finalEnvOverrides);
        }
    }

    private ChainRunReport() {
    }

    public static ChainStepResult skipped(int index, ChainStepSpec spec, String reason) {
        SavedRequest req = spec.request();
        return new ChainStepResult(
                index,
                spec.folderPath(),
                req.id(),
                req.name(),
                StepStatus.SKIPPED,
                0,
                0.0,
                0L,
                List.of(),
                List.of(),
                List.of(),
                reason
        );
    }

    public static ChainStepResult cancelled(int index, ChainStepSpec spec) {
        SavedRequest req = spec.request();
        return new ChainStepResult(
                index,
                spec.folderPath(),
                req.id(),
                req.name(),
                StepStatus.CANCELLED,
                0,
                0.0,
                0L,
                List.of(),
                List.of(),
                List.of(),
                "Dibatalkan"
        );
    }

    public static ChainStepResult fromExecution(
            int index,
            ChainStepSpec spec,
            HttpRequestData resolvedRequest,
            List<String> unresolved,
            HttpResponseData response,
            AutomationEvaluator.PostResponseOutcome outcome,
            String errorMessage
    ) {
        SavedRequest req = spec.request();
        boolean ok = errorMessage == null
                && response != null
                && outcome != null
                && outcome.allAssertionsPassed()
                && outcome.allRequiredExtractionsPassed();

        StepStatus status = ok ? StepStatus.PASSED : StepStatus.FAILED;
        int code = response != null ? response.statusCode() : 0;
        double elapsed = response != null ? response.elapsedMillis() : 0.0;
        long bytes = response != null ? response.sizeBytes() : 0L;
        List<AssertionResult> assertions = outcome != null ? outcome.assertions() : List.of();
        List<ExtractionResult> extractions = outcome != null ? outcome.extractions() : List.of();

        String msg = errorMessage;
        if (msg == null && !ok && outcome != null) {
            msg = !outcome.allAssertionsPassed()
                    ? "Satu atau lebih assertion gagal"
                    : "Ekstraksi variabel wajib gagal";
        }
        if (resolvedRequest == null) {
            msg = msg == null ? "Request tidak valid" : msg;
        }

        return new ChainStepResult(
                index,
                spec.folderPath(),
                req.id(),
                req.name(),
                status,
                code,
                elapsed,
                bytes,
                unresolved,
                assertions,
                extractions,
                msg
        );
    }
}