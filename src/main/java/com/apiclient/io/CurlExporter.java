package com.apiclient.io;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.security.AuthApplier;
import com.apiclient.security.AuthConfig;
import com.apiclient.security.ReportSanitizer;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class CurlExporter {

    public enum Dialect {
        POSIX,
        WINDOWS_CMD
    }

    private CurlExporter() {
    }

    public static String export(HttpRequestData request, AuthConfig auth, Dialect dialect, boolean sanitize) {
        HttpRequestData prepared = AuthApplier.apply(request, auth);
        if (sanitize) {
            prepared = ReportSanitizer.sanitizeRequest(prepared);
        }

        String cont = dialect == Dialect.WINDOWS_CMD ? " ^\n  " : " \\\n  ";
        StringBuilder sb = new StringBuilder();
        sb.append("curl -X ").append(prepared.method().name());

        if (prepared.followRedirects()) {
            sb.append(" -L");
        }

        String fullUrl = buildFullUrl(prepared);
        sb.append(cont).append(quote(fullUrl, dialect));

        for (KeyValuePair h : prepared.headers()) {
            if (!h.enabled() || h.key() == null || h.key().isBlank()) {
                continue;
            }
            sb.append(cont).append("-H ").append(quote(h.key().trim() + ": " + nonNull(h.value()), dialect));
        }

        if (prepared.bodyType() == BodyType.FORM_URLENCODED) {
            for (KeyValuePair f : prepared.formFields()) {
                if (!f.enabled() || f.key() == null || f.key().isBlank()) {
                    continue;
                }
                sb.append(cont).append("--data-urlencode ")
                        .append(quote(f.key().trim() + "=" + nonNull(f.value()), dialect));
            }
        } else if (prepared.bodyType() != BodyType.NONE && prepared.rawBody() != null && !prepared.rawBody().isEmpty()) {
            sb.append(cont).append("--data-raw ").append(quote(prepared.rawBody(), dialect));
        }

        return sb.toString();
    }

    private static String buildFullUrl(HttpRequestData request) {
        String base = nonNull(request.url());
        StringBuilder qs = new StringBuilder();
        for (KeyValuePair p : request.queryParams()) {
            if (!p.enabled() || p.key() == null || p.key().isBlank()) {
                continue;
            }
            if (qs.length() > 0) {
                qs.append('&');
            }
            qs.append(encodeKeepPlaceholder(p.key().trim()))
                    .append('=')
                    .append(encodeKeepPlaceholder(nonNull(p.value())));
        }
        if (qs.length() == 0) {
            return base;
        }
        return base + (base.contains("?") ? "&" : "?") + qs;
    }

    private static String encodeKeepPlaceholder(String val) {
        if (val.startsWith("{{") && val.endsWith("}}")) {
            return val;
        }
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
    }

    private static String quote(String val, Dialect dialect) {
        if (dialect == Dialect.WINDOWS_CMD) {
            String escaped = val
                    .replace("\"", "\"\"")
                    .replace("%", "%%")
                    .replace("\r\n", " ")
                    .replace("\n", " ");
            return "\"" + escaped + "\"";
        }
        return "'" + val.replace("'", "'\\''") + "'";
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }
}