package com.apiclient.security;

public enum AuthType {
    NONE("No Auth"),
    API_KEY("API Key"),
    BASIC("Basic Auth"),
    BEARER("Bearer Token"),
    OAUTH2_CLIENT_CREDENTIALS("OAuth 2.0 (Client Credentials)"),
    OAUTH2_AUTH_CODE_PKCE("OAuth 2.0 (Auth Code + PKCE)");

    private final String label;

    AuthType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}