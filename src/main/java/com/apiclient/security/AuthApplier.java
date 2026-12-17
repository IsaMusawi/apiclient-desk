package com.apiclient.security;

import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.storage.VariableResolver;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

public final class AuthApplier {

    private AuthApplier() {
    }

    public static AuthConfig resolveVariables(AuthConfig auth, Map<String, String> vars) {
        if (auth == null || auth.type() == AuthType.NONE || vars == null || vars.isEmpty()) {
            return auth == null ? AuthConfig.none() : auth;
        }
        return new AuthConfig(
                auth.type(),
                resolve(auth.apiKeyName(), vars),
                resolve(auth.apiKeyValue(), vars),
                auth.apiKeyIn(),
                resolve(auth.basicUsername(), vars),
                resolve(auth.basicPassword(), vars),
                resolve(auth.bearerToken(), vars),
                resolve(auth.oauthAuthUrl(), vars),
                resolve(auth.oauthTokenUrl(), vars),
                resolve(auth.oauthClientId(), vars),
                resolve(auth.oauthClientSecret(), vars),
                resolve(auth.oauthScope(), vars),
                resolve(auth.oauthRedirectUri(), vars),
                resolve(auth.oauthAccessToken(), vars)
        );
    }

    public static HttpRequestData apply(HttpRequestData request, AuthConfig auth) {
        if (auth == null || auth.type() == AuthType.NONE) {
            return request;
        }

        List<KeyValuePair> params = new ArrayList<>(request.queryParams());
        List<KeyValuePair> headers = new ArrayList<>(request.headers());

        switch (auth.type()) {
            case API_KEY -> {
                if (!auth.apiKeyName().isBlank()) {
                    if (AuthConfig.IN_QUERY.equalsIgnoreCase(auth.apiKeyIn())) {
                        removeByKey(params, auth.apiKeyName(), false);
                        params.add(new KeyValuePair(true, auth.apiKeyName(), auth.apiKeyValue()));
                    } else {
                        removeByKey(headers, auth.apiKeyName(), true);
                        headers.add(new KeyValuePair(true, auth.apiKeyName(), auth.apiKeyValue()));
                    }
                }
            }
            case BASIC -> {
                String raw = auth.basicUsername() + ":" + auth.basicPassword();
                String encoded = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
                removeByKey(headers, "Authorization", true);
                headers.add(new KeyValuePair(true, "Authorization", "Basic " + encoded));
            }
            case BEARER -> {
                if (!auth.bearerToken().isBlank()) {
                    removeByKey(headers, "Authorization", true);
                    headers.add(new KeyValuePair(true, "Authorization", "Bearer " + auth.bearerToken().trim()));
                }
            }
            case OAUTH2_CLIENT_CREDENTIALS, OAUTH2_AUTH_CODE_PKCE -> {
                if (!auth.oauthAccessToken().isBlank()) {
                    removeByKey(headers, "Authorization", true);
                    headers.add(new KeyValuePair(true, "Authorization", "Bearer " + auth.oauthAccessToken().trim()));
                }
            }
            default -> {
            }
        }

        return new HttpRequestData(
                request.method(),
                request.url(),
                params,
                headers,
                request.bodyType(),
                request.rawBody(),
                request.formFields(),
                request.connectTimeoutSeconds(),
                request.responseTimeoutSeconds(),
                request.followRedirects()
        );
    }

    public static void saveSecrets(SecretStore store, String keyPrefix, AuthConfig auth) {
        if (store == null || keyPrefix == null || keyPrefix.isBlank() || auth == null) {
            return;
        }
        try {
            store.put(keyPrefix + ":apiKeyValue", auth.apiKeyValue());
            store.put(keyPrefix + ":basicPassword", auth.basicPassword());
            store.put(keyPrefix + ":bearerToken", auth.bearerToken());
            store.put(keyPrefix + ":oauthClientSecret", auth.oauthClientSecret());
            store.put(keyPrefix + ":oauthAccessToken", auth.oauthAccessToken());
        } catch (Exception ignored) {
        }
    }

    public static AuthConfig loadSecrets(SecretStore store, String keyPrefix, AuthConfig base) {
        if (store == null || keyPrefix == null || keyPrefix.isBlank() || base == null) {
            return base == null ? AuthConfig.none() : base;
        }
        return new AuthConfig(
                base.type(),
                base.apiKeyName(),
                pick(store, keyPrefix + ":apiKeyValue", base.apiKeyValue()),
                base.apiKeyIn(),
                base.basicUsername(),
                pick(store, keyPrefix + ":basicPassword", base.basicPassword()),
                pick(store, keyPrefix + ":bearerToken", base.bearerToken()),
                base.oauthAuthUrl(),
                base.oauthTokenUrl(),
                base.oauthClientId(),
                pick(store, keyPrefix + ":oauthClientSecret", base.oauthClientSecret()),
                base.oauthScope(),
                base.oauthRedirectUri(),
                pick(store, keyPrefix + ":oauthAccessToken", base.oauthAccessToken())
        );
    }

    private static String pick(SecretStore store, String key, String fallback) {
        if (fallback != null && !fallback.isEmpty()) {
            return fallback;
        }
        try {
            String stored = store.get(key);
            return stored == null ? "" : stored;
        } catch (Exception ex) {
            return "";
        }
    }

    private static void removeByKey(List<KeyValuePair> list, String key, boolean ignoreCase) {
        list.removeIf(p -> p.key() != null && (ignoreCase
                ? p.key().equalsIgnoreCase(key)
                : p.key().equals(key)));
    }

    private static String resolve(String value, Map<String, String> vars) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return VariableResolver.resolve(value, vars);
    }
}