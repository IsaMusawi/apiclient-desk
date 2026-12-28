package com.apiclient.core;

import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.entity.UrlEncodedFormEntity;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.client5.http.ssl.NoopHostnameVerifier;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.ProtocolVersion;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.apache.hc.core5.net.URIBuilder;
import org.apache.hc.core5.ssl.SSLContexts;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;

import java.io.BufferedInputStream;
import java.nio.file.Files; 
import java.nio.file.Path; 
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import javax.net.ssl.TrustManagerFactory;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy; 
import org.apache.hc.core5.ssl.SSLContexts;

import javax.net.ssl.SSLContext;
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

    public static final int MAX_PREVIEW_BYTES = 5 * 1024 * 1024; // 5 MB fallback

    private volatile AppSettings settings;
    private volatile CloseableHttpClient httpClient;

    public CoreRequestEngine() {
        this(AppSettings.defaults());
    }

    public CoreRequestEngine(AppSettings initialSettings) {
        this.settings = initialSettings == null ? AppSettings.defaults() : initialSettings;
        this.httpClient = buildHttpClient(this.settings);
    }

    public AppSettings getSettings() {
        return settings;
    }

    public synchronized void applySettings(AppSettings newSettings) {
        AppSettings safe = newSettings == null ? AppSettings.defaults() : newSettings;
        CloseableHttpClient oldClient = this.httpClient;
        this.settings = safe;
        this.httpClient = buildHttpClient(safe);
        if (oldClient != null) {
            try {
                oldClient.close();
            } catch (IOException ignored) {
                // ignore close error on previous client
            }
        }
    }

    private static CloseableHttpClient buildHttpClient(AppSettings cfg) {
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(cfg.connectTimeoutSeconds()))
                .setSocketTimeout(Timeout.ofSeconds(cfg.responseTimeoutSeconds()))
                .setValidateAfterInactivity(TimeValue.ofSeconds(10))
                .build();

        PoolingHttpClientConnectionManagerBuilder cmBuilder = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(connectionConfig)
                .setMaxConnTotal(50)
                .setMaxConnPerRoute(20);

                if (cfg.trustAllSsl()) {
            try {
                SSLContext sslContext = SSLContexts.custom()
                        .loadTrustMaterial(null, (chain, authType) -> true)
                        .build();
                DefaultClientTlsStrategy tlsStrategy = new DefaultClientTlsStrategy(
                        sslContext,
                        HostnameVerificationPolicy.CLIENT,
                        NoopHostnameVerifier.INSTANCE
                );
                cmBuilder.setTlsSocketStrategy(tlsStrategy);
            } catch (Exception ex) {
                throw new IllegalStateException("Gagal membuat SSLContext trust-all", ex);
            }
        } else if (!cfg.customCaCertPath().isBlank()) {
            try {
                SSLContext sslContext = buildSslContextWithCustomCa(cfg.customCaCertPath());
                DefaultClientTlsStrategy tlsStrategy = new DefaultClientTlsStrategy(sslContext);
                cmBuilder.setTlsSocketStrategy(tlsStrategy);
            } catch (Exception ex) {
                throw new IllegalStateException("Gagal memuat Custom CA Certificate: " + cfg.customCaCertPath(), ex);
            }
        }

        PoolingHttpClientConnectionManager connectionManager = cmBuilder.build();

        HttpClientBuilder clientBuilder = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .evictExpiredConnections()
                .evictIdleConnections(TimeValue.ofMinutes(1));

        if (cfg.proxyEnabled() && !cfg.proxyHost().isBlank()) {
            clientBuilder.setProxy(new HttpHost("http", cfg.proxyHost(), cfg.proxyPort()));
        }

        return clientBuilder.build();
    }

    private static SSLContext buildSslContextWithCustomCa(String caPathStr) throws Exception {
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        Path defaultTrustStore = Path.of(System.getProperty("java.home"), "lib", "security", "cacerts");
        if (Files.isRegularFile(defaultTrustStore)) {
            try (InputStream in = new BufferedInputStream(Files.newInputStream(defaultTrustStore))) {
                trustStore.load(in, "changeit".toCharArray());
            }
        } else {
            trustStore.load(null, null);
        }

        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        int idx = 0;

        // Mendukung input 1 file, folder, atau banyak path dipisah ';'
        for (String rawEntry : caPathStr.split("[;,]")) {
            String trimmed = rawEntry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Path p = Path.of(trimmed);
            if (Files.isDirectory(p)) {
                try (java.util.stream.Stream<Path> stream = Files.list(p)) {
                    for (Path file : stream.toList()) {
                        String name = file.getFileName().toString().toLowerCase();
                        if (Files.isRegularFile(file)
                                && (name.endsWith(".cer") || name.endsWith(".crt") || name.endsWith(".pem"))) {
                            idx = loadCertsIntoKeyStore(cf, trustStore, file, idx);
                        }
                    }
                }
            } else if (Files.isRegularFile(p)) {
                idx = loadCertsIntoKeyStore(cf, trustStore, p, idx);
            } else {
                throw new IOException("File atau folder CA tidak ditemukan: " + p);
            }
        }

        if (idx == 0) {
            throw new IOException("Tidak ada sertifikat X.509 valid yang ditemukan di: " + caPathStr);
        }

        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);

        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tmf.getTrustManagers(), null);
        return ctx;
    }

    private static int loadCertsIntoKeyStore(CertificateFactory cf, KeyStore trustStore, Path file, int startIdx)
            throws Exception {
        int idx = startIdx;
        try (InputStream caIn = new BufferedInputStream(Files.newInputStream(file))) {
            for (Certificate cert : cf.generateCertificates(caIn)) {
                trustStore.setCertificateEntry("custom-ca-" + (idx++), cert);
            }
        }
        return idx;
    }

    public RequestExecution prepare(HttpRequestData data) throws URISyntaxException {
        AppSettings cfg = this.settings;
        URI uri = buildUri(data.url(), data.queryParams());
        HttpUriRequestBase request = new HttpUriRequestBase(data.method().name(), uri);

        int responseTimeout = data.responseTimeoutSeconds() > 0
                ? data.responseTimeoutSeconds()
                : cfg.responseTimeoutSeconds();

        RequestConfig config = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.ofSeconds(5))
                .setResponseTimeout(Timeout.ofSeconds(Math.max(1, responseTimeout)))
                .setRedirectsEnabled(cfg.followRedirects() && data.followRedirects())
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

        return new RequestExecution(this.httpClient, request, cfg.maxPreviewBytes());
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
        if (httpClient != null) {
            httpClient.close();
        }
    }

    public static final class RequestExecution {
        private final CloseableHttpClient client;
        private final HttpUriRequestBase request;
        private final int maxPreviewBytes;

        private RequestExecution(CloseableHttpClient client, HttpUriRequestBase request, int maxPreviewBytes) {
            this.client = client;
            this.request = request;
            this.maxPreviewBytes = Math.max(1024, maxPreviewBytes);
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
                            int remaining = maxPreviewBytes - previewBuffer.size();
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
