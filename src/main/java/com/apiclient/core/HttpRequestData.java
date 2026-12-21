package com.apiclient.core;

import java.util.List;

public record HttpRequestData(
        HttpMethod method,
        String url,
        List<KeyValuePair> queryParams,
        List<KeyValuePair> headers,
        BodyType bodyType,
        String rawBody,
        List<KeyValuePair> formFields,
        int connectTimeoutSeconds,
        int responseTimeoutSeconds,
        boolean followRedirects
) {
    public static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 15;
    public static final int DEFAULT_RESPONSE_TIMEOUT_SECONDS = 30;
}