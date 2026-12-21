package com.apiclient.security;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ReportSanitizer {

    public static final String REDACTED = "***REDACTED***";

    private static final Set<String> DEFAULT_SENSITIVE_HEADERS = Set.of(
            "authorization",
            "proxy-authorization",
            "cookie",
            "set-cookie",
            "x-api-key",
            "api-key",
            "x-auth-token",
            "x-access-token",
            "x-csrf-token"
    );

    private static final Set<String> DEFAULT_SENSITIVE_PARAMS = Set.of(
            "api_key",
            "apikey",
            "key",
            "token",
            "access_token",
            "refresh_token",
            "client_secret",
            "password",
            "secret",
            "sig",
            "signature"
    );

    private static final Pattern QUERY_PARAM_PATTERN = Pattern.compile("([?&])([^=&]+)=([^&#]*)");
    private static final ReportSanitizer DEFAULT_INSTANCE = new ReportSanitizer();

    private final Set<String> sensitiveHeaders;
    private final Set<String> sensitiveParams;

    public ReportSanitizer() {
        this(List.of());
    }

    public ReportSanitizer(List<String> customSensitiveKeys) {
        Set<String> headers = new HashSet<>(DEFAULT_SENSITIVE_HEADERS);
        Set<String> params = new HashSet<>(DEFAULT_SENSITIVE_PARAMS);
        if (customSensitiveKeys != null) {
            for (String key : customSensitiveKeys) {
                if (key != null && !key.isBlank()) {
                    String normalized = key.trim().toLowerCase(Locale.ROOT);
                    headers.add(normalized);
                    params.add(normalized);
                }
            }
        }
        this.sensitiveHeaders = Set.copyOf(headers);
        this.sensitiveParams = Set.copyOf(params);
    }

    // ---- Static helpers yang dipakai CollectionJsonCodec & CurlExporter ----

    public static HttpRequestData sanitizeRequest(HttpRequestData request) {
        if (request == null) {
            return null;
        }
        String cleanUrl = DEFAULT_INSTANCE.sanitizeUrl(request.url());
        List<KeyValuePair> cleanParams = DEFAULT_INSTANCE.sanitizePairs(request.queryParams());
        List<KeyValuePair> cleanHeaders = DEFAULT_INSTANCE.sanitizeHeaders(request.headers());
        List<KeyValuePair> cleanFormFields = request.bodyType() == BodyType.FORM_URLENCODED
                ? DEFAULT_INSTANCE.sanitizePairs(request.formFields())
                : request.formFields();

        return new HttpRequestData(
                request.method(),
                cleanUrl,
                cleanParams,
                cleanHeaders,
                request.bodyType(),
                request.rawBody(),
                cleanFormFields,
                request.connectTimeoutSeconds(),
                request.responseTimeoutSeconds(),
                request.followRedirects()
        );
    }

    public static AuthConfig sanitizeAuth(AuthConfig auth) {
        if (auth == null || auth.type() == AuthType.NONE) {
            return auth == null ? AuthConfig.none() : auth;
        }
        return new AuthConfig(
                auth.type(),
                auth.apiKeyName(),
                maskIfNotBlank(auth.apiKeyValue()),
                auth.apiKeyIn(),
                auth.basicUsername(),
                maskIfNotBlank(auth.basicPassword()),
                maskIfNotBlank(auth.bearerToken()),
                auth.oauthAuthUrl(),
                auth.oauthTokenUrl(),
                auth.oauthClientId(),
                maskIfNotBlank(auth.oauthClientSecret()),
                auth.oauthScope(),
                auth.oauthRedirectUri(),
                maskIfNotBlank(auth.oauthAccessToken())
        );
    }

    private static String maskIfNotBlank(String value) {
        return (value == null || value.isBlank()) ? "" : REDACTED;
    }

    // ---- Instance methods untuk Stress Test Report & Export ----

    public String sanitizeUrl(String url) {
        if (url == null || url.isBlank() || !url.contains("?")) {
            return url == null ? "" : url;
        }
        Matcher matcher = QUERY_PARAM_PATTERN.matcher(url);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String prefix = matcher.group(1);
            String key = matcher.group(2);
            String value = matcher.group(3);
            String normalized = key.toLowerCase(Locale.ROOT);
            if (isSensitiveParam(normalized)) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(prefix + key + "=" + REDACTED));
            } else {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(prefix + key + "=" + value));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public List<KeyValuePair> sanitizeHeaders(List<KeyValuePair> headers) {
        if (headers == null || headers.isEmpty()) {
            return List.of();
        }
        List<KeyValuePair> result = new ArrayList<>(headers.size());
        for (KeyValuePair pair : headers) {
            if (pair == null) {
                continue;
            }
            String key = pair.key() == null ? "" : pair.key().trim();
            if (isSensitiveHeader(key.toLowerCase(Locale.ROOT))) {
                result.add(new KeyValuePair(pair.enabled(), key, REDACTED));
            } else {
                result.add(pair);
            }
        }
        return result;
    }

    public List<KeyValuePair> sanitizePairs(List<KeyValuePair> pairs) {
        if (pairs == null || pairs.isEmpty()) {
            return List.of();
        }
        List<KeyValuePair> result = new ArrayList<>(pairs.size());
        for (KeyValuePair pair : pairs) {
            if (pair == null) {
                continue;
            }
            String key = pair.key() == null ? "" : pair.key().trim();
            if (isSensitiveParam(key.toLowerCase(Locale.ROOT))) {
                result.add(new KeyValuePair(pair.enabled(), key, REDACTED));
            } else {
                result.add(pair);
            }
        }
        return result;
    }

    public String sanitizeErrorText(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        String sanitized = sanitizeUrl(message);
        sanitized = sanitized.replaceAll("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+", "$1" + REDACTED);
        sanitized = sanitized.replaceAll("(?i)(Basic\\s+)[A-Za-z0-9+/=]+", "$1" + REDACTED);
        return sanitized;
    }

    private boolean isSensitiveHeader(String lowerKey) {
        return sensitiveHeaders.contains(lowerKey)
                || lowerKey.contains("secret")
                || lowerKey.contains("token")
                || lowerKey.contains("password");
    }

    private boolean isSensitiveParam(String lowerKey) {
        return sensitiveParams.contains(lowerKey)
                || lowerKey.contains("secret")
                || lowerKey.contains("token")
                || lowerKey.contains("password");
    }
}