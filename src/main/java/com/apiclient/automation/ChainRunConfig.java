package com.apiclient.automation;

public record ChainRunConfig(
        boolean stopOnFail,
        long delayBetweenStepsMs,
        int maxSteps,
        boolean flushEnvToDiskOnFinish
) {
    public static final int DEFAULT_MAX_STEPS = 500;

    public ChainRunConfig {
        delayBetweenStepsMs = Math.max(0L, delayBetweenStepsMs);
        maxSteps = maxSteps <= 0 ? DEFAULT_MAX_STEPS : maxSteps;
    }

    public static ChainRunConfig defaults() {
        return new ChainRunConfig(true, 0L, DEFAULT_MAX_STEPS, false);
    }
}