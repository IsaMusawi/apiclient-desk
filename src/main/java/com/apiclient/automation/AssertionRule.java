package com.apiclient.automation;

import java.util.Objects;

public record AssertionRule(
        String id,
        AssertionType type,
        String headerName,
        String jsonPath,
        String expected
) {
    public enum AssertionType {
        STATUS_EQUALS,
        HEADER_CONTAINS,
        JSON_PATH_EQUALS,
        MAX_DURATION_MS
    }

    public record AssertionResult(
            String ruleId,
            AssertionType type,
            boolean passed,
            String actual,
            String expected,
            String message
    ) {
    }

    public AssertionRule {
        id = (id == null || id.isBlank()) ? "rule" : id.trim();
        type = Objects.requireNonNull(type, "type wajib diisi");
        headerName = headerName == null ? "" : headerName.trim();
        jsonPath = jsonPath == null ? "" : jsonPath.trim();
        expected = expected == null ? "" : expected;
    }

    public static AssertionRule statusEquals(int expectedStatus) {
        return new AssertionRule("status", AssertionType.STATUS_EQUALS, "", "", String.valueOf(expectedStatus));
    }

    public static AssertionRule headerContains(String headerName, String expectedSubstring) {
        return new AssertionRule("header", AssertionType.HEADER_CONTAINS, headerName, "", expectedSubstring);
    }

    public static AssertionRule jsonPathEquals(String jsonPath, String expectedValue) {
        return new AssertionRule("json", AssertionType.JSON_PATH_EQUALS, "", jsonPath, expectedValue);
    }

    public static AssertionRule maxDurationMs(double maxMs) {
        return new AssertionRule("duration", AssertionType.MAX_DURATION_MS, "", "", String.valueOf(maxMs));
    }
}