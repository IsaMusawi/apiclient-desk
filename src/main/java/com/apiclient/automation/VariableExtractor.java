package com.apiclient.automation;

import java.util.Objects;

public record VariableExtractor(
        Source source,
        String expression,
        String targetKey,
        TargetScope scope,
        boolean required
) {
    public enum Source {
        BODY_JSON,
        HEADER,
        REGEX
    }

    public enum TargetScope {
        SESSION_OVERRIDE,
        ENV
    }

    public record ExtractionResult(
            String targetKey,
            TargetScope scope,
            boolean extracted,
            String value,
            String message
    ) {
    }

    public VariableExtractor {
        source = Objects.requireNonNull(source, "source wajib diisi");
        expression = expression == null ? "" : expression.trim();
        targetKey = targetKey == null ? "" : targetKey.trim();
        scope = scope == null ? TargetScope.SESSION_OVERRIDE : scope;
        if (targetKey.isEmpty()) {
            throw new IllegalArgumentException("targetKey extractor tidak boleh kosong.");
        }
    }
}