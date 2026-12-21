package com.apiclient.core;

import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.entity.UrlEncodedFormEntity;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.ProtocolVersion;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.apache.hc.core5.net.URIBuilder;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class CoreRequestEngine implements Closeable {

    public static final int MAX_PREVIEW_BYTES = 5 * 1024 * 1024; // 5 MB

    private final CloseableHttpClient httpClient;

    public CoreRequestEngine() {
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS))
                .setSocketTimeout(Timeout.ofSeconds(HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS))
                .setValidateAfterInactivity(TimeValue.ofSeconds(10))
                .build();

        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(connectionConfig)
                .setMaxConnTotal(50)
                .setMaxConnPerRoute(20)
                .build();

        this.httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .evictExpiredConnections()
                .evictIdleConnections(TimeValue.ofMinutes(1))
                .build();
    }

    public RequestExecution prepare(HttpRequestData data) throws URISyntaxException {
        URI uri = buildUri(data.url(), data.queryParams());
        HttpUriRequestBase request = new HttpUriRequestBase(data.method().name(), uri);

        RequestConfig config = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.ofSeconds(5))
                .setResponseTimeout(Timeout.ofSeconds(Math.max(1, data.responseTimeoutSeconds())))
                .setRedirectsEnabled(data.followRedirects())
                .build();
        request.setConfig(config);

        for (KeyValuePair header : data.headers()) {
            if (header.isActive()) {
                request.addHeader(header.key().trim(), header.value() == null ? "" : header.value());
            }
        }

        if (data.method().supportsBody()) {
            attachBody(request, data);
        }

        return new RequestExecution(httpClient, request);
    }

    private URI buildUri(String rawUrl, List<KeyValuePair> queryParams) throws URISyntaxException {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("URL tidak boleh kosong.");
        }
        String normalized = rawUrl.trim();
        if (!normalized.contains("://")) {
            normalized = "http://" + normalized;
        }

        URIBuilder builder = new URIBuilder(normalized);
        for (KeyValuePair param : queryParams) {
            if (param.isActive()) {
                builder.addParameter(param.key().trim(), param.value() == null ? "" : param.value());
            }
        }

        URI uri = builder.build();
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("Skema URL harus http atau https.");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("Host URL tidak valid.");
        }
        return uri;
    }

    private void attachBody(HttpUriRequestBase request, HttpRequestData data) {
        if (data.bodyType() == null || data.bodyType() == BodyType.NONE) {
            return;
        }

        switch (data.bodyType()) {
            case JSON -> {
                ContentType ct = resolveContentType(request, ContentType.APPLICATION_JSON);
                request.setEntity(new StringEntity(data.rawBody() == null ? "" : data.rawBody(), ct));
            }
            case XML -> {
                ContentType ct = resolveContentType(request, ContentType.APPLICATION_XML.withCharset(StandardCharsets.UTF_8));
                request.setEntity(new StringEntity(data.rawBody() == null ? "" : data.rawBody(), ct));
            }
            case RAW_TEXT -> {
                ContentType ct = resolveContentType(request, ContentType.TEXT_PLAIN.withCharset(StandardCharsets.UTF_8));
                request.setEntity(new StringEntity(data.rawBody() == null ? "" : data.rawBody(), ct));
            }
            case FORM_URLENCODED -> {
                List<NameValuePair> pairs = new ArrayList<>();
                for (KeyValuePair field : data.formFields()) {
                    if (field.isActive()) {
                        pairs.add(new BasicNameValuePair(field.key().trim(), field.value() == null ? "" : field.value()));
                    }
                }
                request.setEntity(new UrlEncodedFormEntity(pairs, StandardCharsets.UTF_8));
            }
            case NONE -> {
                // Tidak ada entity
            }
        }
    }

    private ContentType resolveContentType(HttpUriRequestBase request, ContentType fallback) {
        Header existing = request.getFirstHeader("Content-Type");
        if (existing == null || existing.getValue() == null || existing.getValue().isBlank()) {
            return fallback;
        }
        try {
            ContentType parsed = ContentType.parse(existing.getValue());
            return parsed.getCharset() != null ? parsed : parsed.withCharset(StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    @Override
    public void close() throws IOException {
        httpClient.close();
    }

    public static final class RequestExecution {
        private final CloseableHttpClient client;
        private final HttpUriRequestBase request;

        private RequestExecution(CloseableHttpClient client, HttpUriRequestBase request) {
            this.client = client;
            this.request = request;
        }

        public HttpResponseData execute() throws IOException {
            long startNanos = System.nanoTime();
            HttpClientResponseHandler<HttpResponseData> handler = (ClassicHttpResponse response) -> {
                int code = response.getCode();
                String reason = response.getReasonPhrase();
                ProtocolVersion version = response.getVersion();
                String protocol = version != null ? version.format() : "HTTP/1.1";

                List<KeyValuePair> responseHeaders = new ArrayList<>();
                for (Header h : response.getHeaders()) {
                    responseHeaders.add(new KeyValuePair(true, h.getName(), h.getValue()));
                }

                Header ctHeader = response.getFirstHeader("Content-Type");
                String contentTypeRaw = ctHeader != null ? ctHeader.getValue() : "";
                Charset charset = extractCharset(contentTypeRaw);

                long totalBytes = 0;
                boolean truncated = false;
                String bodyText = "";

                HttpEntity entity = response.getEntity();
                if (entity != null) {
                    ByteArrayOutputStream previewBuffer = new ByteArrayOutputStream(8192);
                    byte[] chunk = new byte[8192];
                    try (InputStream in = entity.getContent()) {
                        int read;
                        while ((read = in.read(chunk)) != -1) {
                            if (Thread.currentThread().isInterrupted() || request.isAborted()) {
                                throw new InterruptedIOException("Request dibatalkan pengguna.");
                            }
                            totalBytes += read;
                            int remaining = MAX_PREVIEW_BYTES - previewBuffer.size();
                            if (remaining > 0) {
                                int toWrite = Math.min(read, remaining);
                                previewBuffer.write(chunk, 0, toWrite);
                                if (toWrite < read) {
                                    truncated = true;
                                }
                            } else {
                                truncated = true;
                            }
                        }
                    }
                    bodyText = previewBuffer.toString(charset);
                }

                double elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0;
                return new HttpResponseData(
                        code,
                        reason,
                        protocol,
                        responseHeaders,
                        bodyText,
                        contentTypeRaw,
                        elapsedMs,
                        totalBytes,
                        truncated
                );
            };

            return client.execute(request, handler);
        }

        public void cancel() {
            request.abort();
        }

        public boolean isAborted() {
            return request.isAborted();
        }

        private Charset extractCharset(String rawContentType) {
            if (rawContentType == null || rawContentType.isBlank()) {
                return StandardCharsets.UTF_8;
            }
            try {
                ContentType parsed = ContentType.parse(rawContentType);
                Charset cs = parsed.getCharset();
                return cs != null ? cs : StandardCharsets.UTF_8;
            } catch (Exception ignored) {
                return StandardCharsets.UTF_8;
            }
        }
    }
}