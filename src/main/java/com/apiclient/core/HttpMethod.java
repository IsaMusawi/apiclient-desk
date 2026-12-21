package com.apiclient.core;

public enum HttpMethod {
    GET(false),
    POST(true),
    PUT(true),
    PATCH(true),
    DELETE(true),
    HEAD(false),
    OPTIONS(false);

    private final boolean supportsBody;

    HttpMethod(boolean supportsBody) {
        this.supportsBody = supportsBody;
    }

    public boolean supportsBody() {
        return supportsBody;
    }
}