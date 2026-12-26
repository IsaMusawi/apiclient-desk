package com.apiclient.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AppSettings(
        int connectTimeoutSeconds,
        int responseTimeoutSeconds,
        boolean followRedirects,
        boolean trustAllSsl,
        String customCaCertPath,
        boolean proxyEnabled,
        String proxyHost,
        int proxyPort,
        int maxPreviewMb
) {
    private static final Logger log = LoggerFactory.getLogger(AppSettings.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public AppSettings {
        connectTimeoutSeconds = Math.max(1, Math.min(connectTimeoutSeconds, 300));
        responseTimeoutSeconds = Math.max(1, Math.min(responseTimeoutSeconds, 600));
        customCaCertPath = customCaCertPath == null ? "" : customCaCertPath.trim();
        proxyHost = proxyHost == null ? "" : proxyHost.trim();
        proxyPort = (proxyPort <= 0 || proxyPort > 65535) ? 8080 : proxyPort;
        maxPreviewMb = Math.max(1, Math.min(maxPreviewMb, 50));
    }

    public static AppSettings defaults() {
        return new AppSettings(
                HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                true,
                false,
                "",
                false,
                "",
                8080,
                5
        );
    }

    public int maxPreviewBytes() {
        return maxPreviewMb * 1024 * 1024;
    }

    public static AppSettings load(Path file) {
        if (file == null || !Files.exists(file)) {
            return defaults();
        }
        try {
            AppSettings loaded = MAPPER.readValue(file.toFile(), AppSettings.class);
            return loaded == null ? defaults() : loaded;
        } catch (Exception ex) {
            log.warn("Gagal membaca app-settings.json, menggunakan default: {}", ex.getMessage());
            return defaults();
        }
    }

    public void save(Path file) throws IOException {
        if (file == null) {
            return;
        }
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = Files.createTempFile(parent, "app-settings-", ".tmp");
        try {
            MAPPER.writeValue(tmp.toFile(), this);
            try {
                Files.move(tmp, file,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
