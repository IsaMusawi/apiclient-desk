package com.apiclient.security;

public record AuthConfig(
        AuthType type,
        String apiKeyName,
        String apiKeyValue,
        String apiKeyIn,
        String basicUsername,
        String basicPassword,
        String bearerToken,
        String oauthAuthUrl,
        String oauthTokenUrl,
        String oauthClientId,
        String oauthClientSecret,
        String oauthScope,
        String oauthRedirectUri,
        String oauthAccessToken
) {
    public static final String IN_HEADER = "HEADER";
    public static final String IN_QUERY = "QUERY";
    public static final String DEFAULT_REDIRECT_URI = "http://127.0.0.1:0/callback";

    public AuthConfig {
        type = type == null ? AuthType.NONE : type;
        apiKeyName = nonNull(apiKeyName);
        apiKeyValue = nonNull(apiKeyValue);
        apiKeyIn = IN_QUERY.equalsIgnoreCase(apiKeyIn) ? IN_QUERY : IN_HEADER;
        basicUsername = nonNull(basicUsername);
        basicPassword = nonNull(basicPassword);
        bearerToken = nonNull(bearerToken);
        oauthAuthUrl = nonNull(oauthAuthUrl);
        oauthTokenUrl = nonNull(oauthTokenUrl);
        oauthClientId = nonNull(oauthClientId);
        oauthClientSecret = nonNull(oauthClientSecret);
        oauthScope = nonNull(oauthScope);
        oauthRedirectUri = (oauthRedirectUri == null || oauthRedirectUri.isBlank())
                ? DEFAULT_REDIRECT_URI : oauthRedirectUri.trim();
        oauthAccessToken = nonNull(oauthAccessToken);
    }

    public static AuthConfig none() {
        return new AuthConfig(AuthType.NONE, "", "", IN_HEADER,
                "", "", "", "", "", "", "", "", DEFAULT_REDIRECT_URI, "");
    }

    public static AuthConfig apiKey(String name, String value, String location) {
        return new AuthConfig(AuthType.API_KEY, name, value, location,
                "", "", "", "", "", "", "", "", DEFAULT_REDIRECT_URI, "");
    }

    public static AuthConfig basic(String username, String password) {
        return new AuthConfig(AuthType.BASIC, "", "", IN_HEADER,
                username, password, "", "", "", "", "", "", DEFAULT_REDIRECT_URI, "");
    }

    public static AuthConfig bearer(String token) {
        return new AuthConfig(AuthType.BEARER, "", "", IN_HEADER,
                "", "", token, "", "", "", "", "", DEFAULT_REDIRECT_URI, "");
    }

    public AuthConfig withOAuthAccessToken(String token) {
        return new AuthConfig(type, apiKeyName, apiKeyValue, apiKeyIn,
                basicUsername, basicPassword, bearerToken,
                oauthAuthUrl, oauthTokenUrl, oauthClientId, oauthClientSecret,
                oauthScope, oauthRedirectUri, token);
    }

    public AuthConfig withoutSecrets() {
        return new AuthConfig(type, apiKeyName, "", apiKeyIn,
                basicUsername, "", "",
                oauthAuthUrl, oauthTokenUrl, oauthClientId, "",
                oauthScope, oauthRedirectUri, "");
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }
}