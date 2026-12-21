package com.apiclient.storage;

import com.apiclient.core.HttpMethod;

public record HistoryEntry(
        long id,
        long executedAt,
        HttpMethod method,
        String url,
        int statusCode,
        double elapsedMillis,
        long sizeBytes,
        String requestJson,
        String errorMessage
) {
}