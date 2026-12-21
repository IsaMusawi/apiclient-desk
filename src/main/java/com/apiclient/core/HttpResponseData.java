package com.apiclient.core;

import java.util.List;

public record HttpResponseData(
        int statusCode,
        String reasonPhrase,
        String protocolVersion,
        List<KeyValuePair> headers,
        String body,
        String contentType,
        double elapsedMillis,
        long sizeBytes,
        boolean truncated
) {
    public String statusLine() {
        return reasonPhrase == null || reasonPhrase.isBlank()
                ? String.valueOf(statusCode)
                : statusCode + " " + reasonPhrase;
    }
}