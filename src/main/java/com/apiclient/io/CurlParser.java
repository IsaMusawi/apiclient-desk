package com.apiclient.io;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.security.AuthConfig;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CurlParser {

    private CurlParser() {
    }

    public static ParsedCurlResult parse(String curlText) {
        if (curlText == null || curlText.isBlank()) {
            throw new IllegalArgumentException("Perintah cURL kosong.");
        }

        boolean cmdMode = curlText.contains("^\r\n") || curlText.contains("^\n") || curlText.contains("^\"");
        String normalized = normalizeContinuations(curlText, cmdMode);
        List<String> tokens = tokenize(normalized, cmdMode);
        if (tokens.isEmpty()) {
            throw new IllegalArgumentException("Tidak ada argumen cURL yang bisa dibaca.");
        }

        int start = tokens.get(0).equalsIgnoreCase("curl") ? 1 : 0;

        HttpMethod explicitMethod = null;
        String rawUrl = null;
        List<KeyValuePair> headers = new ArrayList<>();
        List<KeyValuePair> queryParams = new ArrayList<>();
        List<KeyValuePair> formFields = new ArrayList<>();
        List<String> dataParts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        AuthConfig auth = AuthConfig.none();

        boolean forceGet = false;
        boolean followRedirects = false;
        boolean hasUrlEncodeData = false;
        int connectTimeout = HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS;
        int responseTimeout = HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS;

        for (int i = start; i < tokens.size(); i++) {
            String tok = tokens.get(i);
            switch (tok) {
                case "-X", "--request" -> {
                    if (i + 1 < tokens.size()) {
                        explicitMethod = FormatLookup.resolveMethod(tokens.get(++i));
                    }
                }
                case "-H", "--header" -> {
                    if (i + 1 < tokens.size()) {
                        String hdr = tokens.get(++i);
                        int colon = hdr.indexOf(':');
                        if (colon > 0) {
                            headers.add(new KeyValuePair(true,
                                    hdr.substring(0, colon).trim(),
                                    hdr.substring(colon + 1).trim()));
                        } else {
                            warnings.add("Header dilewati (tanpa ':'): " + hdr);
                        }
                    }
                }
                case "-d", "--data", "--data-raw", "--data-binary", "--data-ascii" -> {
                    if (i + 1 < tokens.size()) {
                        dataParts.add(tokens.get(++i));
                    }
                }
                case "--data-urlencode" -> {
                    if (i + 1 < tokens.size()) {
                        hasUrlEncodeData = true;
                        dataParts.add(tokens.get(++i));
                    }
                }
                case "-F", "--form" -> {
                    if (i + 1 < tokens.size()) {
                        String pair = tokens.get(++i);
                        int eq = pair.indexOf('=');
                        if (eq > 0) {
                            formFields.add(new KeyValuePair(true,
                                    pair.substring(0, eq).trim(),
                                    pair.substring(eq + 1)));
                        }
                        warnings.add("Multipart -F disimpan sebagai form field (upload file penuh di Fase 3).");
                    }
                }
                case "-u", "--user" -> {
                    if (i + 1 < tokens.size()) {
                        String creds = tokens.get(++i);
                        int colon = creds.indexOf(':');
                        if (colon >= 0) {
                            auth = AuthConfig.basic(creds.substring(0, colon), creds.substring(colon + 1));
                        } else {
                            auth = AuthConfig.basic(creds, "");
                        }
                    }
                }
                case "--oauth2-bearer" -> {
                    if (i + 1 < tokens.size()) {
                        auth = AuthConfig.bearer(tokens.get(++i));
                    }
                }
                case "--url" -> {
                    if (i + 1 < tokens.size()) {
                        rawUrl = tokens.get(++i);
                    }
                }
                case "-G", "--get" -> forceGet = true;
                case "-L", "--location" -> followRedirects = true;
                case "-k", "--insecure" -> warnings.add("Opsi -k/--insecure terdeteksi (verifikasi TLS tetap aktif secara default).");
                case "--connect-timeout" -> {
                    if (i + 1 < tokens.size()) {
                        connectTimeout = parsePositiveInt(tokens.get(++i), connectTimeout);
                    }
                }
                case "-m", "--max-time" -> {
                    if (i + 1 < tokens.size()) {
                        responseTimeout = parsePositiveInt(tokens.get(++i), responseTimeout);
                    }
                }
                case "--compressed", "-s", "--silent", "-S", "--show-error", "-v", "--verbose", "-i", "--include", "-sS" -> {
                    // diabaikan dengan aman
                }
                default -> {
                    if (tok.startsWith("-X") && tok.length() > 2) {
                        explicitMethod = FormatLookup.resolveMethod(tok.substring(2));
                    } else if (!tok.startsWith("-") && rawUrl == null) {
                        rawUrl = tok;
                    } else if (tok.startsWith("-")) {
                        warnings.add("Flag tidak dikenal diabaikan: " + tok);
                    }
                }
            }
        }

        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("URL tidak ditemukan di perintah cURL.");
        }

        String baseUrl = extractQueryParams(rawUrl, queryParams);

        BodyType bodyType = BodyType.NONE;
        String rawBody = "";

        if (!dataParts.isEmpty()) {
            if (forceGet) {
                for (String part : dataParts) {
                    parseFormPairs(part, queryParams);
                }
            } else {
                String joined = String.join("&", dataParts);
                String contentType = findHeaderValue(headers, "Content-Type").toLowerCase(Locale.ROOT);
                if (hasUrlEncodeData || contentType.contains("application/x-www-form-urlencoded")) {
                    bodyType = BodyType.FORM_URLENCODED;
                    parseFormPairs(joined, formFields);
                } else if (contentType.contains("json") || looksLikeJson(joined)) {
                    bodyType = BodyType.JSON;
                    rawBody = joined;
                } else if (contentType.contains("xml") || joined.trim().startsWith("<")) {
                    bodyType = BodyType.XML;
                    rawBody = joined;
                } else {
                    bodyType = FormatLookup.resolvePlainTextBodyType();
                    rawBody = joined;
                }
            }
        } else if (!formFields.isEmpty()) {
            bodyType = BodyType.FORM_URLENCODED;
        }

        HttpMethod finalMethod = explicitMethod;
        if (finalMethod == null) {
            finalMethod = (!forceGet && (!dataParts.isEmpty() || !formFields.isEmpty()))
                    ? HttpMethod.POST : HttpMethod.GET;
        }

        HttpRequestData request = new HttpRequestData(
                finalMethod,
                baseUrl,
                queryParams,
                headers,
                bodyType,
                rawBody,
                formFields,
                connectTimeout,
                responseTimeout,
                followRedirects
        );
        return new ParsedCurlResult(request, auth, warnings);
    }

    private static String normalizeContinuations(String text, boolean cmdMode) {
        String s = text.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("\\\\\n[ \t]*", " ");
        if (cmdMode) {
            s = s.replaceAll("\\^\n[ \t]*", " ");
        }
        return s.trim();
    }

    private static List<String> tokenize(String input, boolean cmdMode) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;
        boolean tokenStarted = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (inSingle) {
                if (c == '\'') {
                    inSingle = false;
                } else {
                    current.append(c);
                }
                continue;
            }
            if (inDouble) {
                if (c == '"') {
                    if (cmdMode && i + 1 < input.length() && input.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inDouble = false;
                    }
                } else if (!cmdMode && c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\' || next == '$' || next == '`') {
                        current.append(next);
                        i++;
                    } else if (next == 'n') {
                        current.append('\n');
                        i++;
                    } else if (next == 't') {
                        current.append('\t');
                        i++;
                    } else {
                        current.append(c);
                    }
                } else if (cmdMode && c == '^' && i + 1 < input.length()) {
                    current.append(input.charAt(++i));
                } else {
                    current.append(c);
                }
                continue;
            }

            if (Character.isWhitespace(c)) {
                if (tokenStarted) {
                    out.add(current.toString());
                    current.setLength(0);
                    tokenStarted = false;
                }
            } else if (c == '\'') {
                inSingle = true;
                tokenStarted = true;
            } else if (c == '"') {
                inDouble = true;
                tokenStarted = true;
            } else if (!cmdMode && c == '\\' && i + 1 < input.length()) {
                current.append(input.charAt(++i));
                tokenStarted = true;
            } else if (cmdMode && c == '^' && i + 1 < input.length()) {
                current.append(input.charAt(++i));
                tokenStarted = true;
            } else {
                current.append(c);
                tokenStarted = true;
            }
        }
        if (tokenStarted) {
            out.add(current.toString());
        }
        return out;
    }

    private static String extractQueryParams(String rawUrl, List<KeyValuePair> queryParams) {
        int qIdx = rawUrl.indexOf('?');
        if (qIdx < 0) {
            return rawUrl;
        }
        int hashIdx = rawUrl.indexOf('#', qIdx);
        String base = rawUrl.substring(0, qIdx);
        String query = hashIdx >= 0 ? rawUrl.substring(qIdx + 1, hashIdx) : rawUrl.substring(qIdx + 1);
        parseFormPairs(query, queryParams);
        return hashIdx >= 0 ? base + rawUrl.substring(hashIdx) : base;
    }

    private static void parseFormPairs(String raw, List<KeyValuePair> target) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String k = eq >= 0 ? safeDecode(pair.substring(0, eq)) : safeDecode(pair);
            String v = eq >= 0 ? safeDecode(pair.substring(eq + 1)) : "";
            target.add(new KeyValuePair(true, k, v));
        }
    }

    private static String safeDecode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return value;
        }
    }

    private static String findHeaderValue(List<KeyValuePair> headers, String target) {
        for (KeyValuePair h : headers) {
            if (h.enabled() && h.key() != null && h.key().equalsIgnoreCase(target)) {
                return h.value() == null ? "" : h.value();
            }
        }
        return "";
    }

    private static boolean looksLikeJson(String body) {
        String trimmed = body.trim();
        return (trimmed.startsWith("{") && trimmed.endsWith("}"))
                || (trimmed.startsWith("[") && trimmed.endsWith("]"));
    }

    private static int parsePositiveInt(String val, int fallback) {
        try {
            double d = Double.parseDouble(val);
            return d > 0 ? (int) Math.ceil(d) : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public record ParsedCurlResult(
            HttpRequestData request,
            AuthConfig auth,
            List<String> warnings
    ) {
    }
}