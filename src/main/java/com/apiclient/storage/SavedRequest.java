package com.apiclient.storage;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SavedRequest(
        String id,
        String name,
        HttpMethod method,
        String url,
        List<KeyValuePair> queryParams,
        List<KeyValuePair> headers,
        BodyType bodyType,
        String rawBody,
        List<KeyValuePair> formFields,
        boolean followRedirects,
        int responseTimeoutSeconds,
        long updatedAt
) {
    public SavedRequest {
        id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id;
        name = (name == null || name.isBlank()) ? "Request Baru" : name.trim();
        method = method == null ? HttpMethod.GET : method;
        url = url == null ? "" : url;
        queryParams = queryParams == null ? List.of() : List.copyOf(queryParams);
        headers = headers == null ? List.of() : List.copyOf(headers);
        bodyType = bodyType == null ? BodyType.NONE : bodyType;
        rawBody = rawBody == null ? "" : rawBody;
        formFields = formFields == null ? List.of() : List.copyOf(formFields);
        responseTimeoutSeconds = responseTimeoutSeconds <= 0
                ? HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS
                : responseTimeoutSeconds;
    }

    public HttpRequestData toRequestData() {
        return new HttpRequestData(
                method,
                url,
                queryParams,
                headers,
                bodyType,
                rawBody,
                formFields,
                HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                responseTimeoutSeconds,
                followRedirects
        );
    }

    public static SavedRequest fromRequestData(String id, String name, HttpRequestData data) {
        return new SavedRequest(
                id,
                name,
                data.method(),
                data.url(),
                data.queryParams(),
                data.headers(),
                data.bodyType(),
                data.rawBody(),
                data.formFields(),
                data.followRedirects(),
                data.responseTimeoutSeconds(),
                System.currentTimeMillis()
        );
    }
}