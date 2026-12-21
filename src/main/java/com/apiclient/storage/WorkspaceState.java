package com.apiclient.storage;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.KeyValuePair;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkspaceState(
        boolean darkMode,
        String activeEnvironmentId,
        Integer windowX,
        Integer windowY,
        Integer windowWidth,
        Integer windowHeight,
        boolean windowMaximized,
        int activeTabIndex,
        List<TabState> openTabs
) {
    private static final Logger log = LoggerFactory.getLogger(WorkspaceState.class);
    // private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public static WorkspaceState defaults() {
        return new WorkspaceState(true, null, null, null, 1280, 800, false, 0, List.of());
    }

    public static WorkspaceState load(Path file) {
        if (file == null || !Files.exists(file)) {
            return defaults();
        }
        try {
            WorkspaceState loaded = MAPPER.readValue(file.toFile(), WorkspaceState.class);
            return loaded == null ? defaults() : loaded;
        } catch (Exception ex) {
            log.warn("Gagal membaca workspace-state.json, menggunakan default: {}", ex.getMessage());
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
        Path tmp = Files.createTempFile(parent, "workspace-state-", ".tmp");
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

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TabState(
            String collectionId,
            String folderId,
            String requestId,
            String savedName,
            HttpMethod method,
            String url,
            List<KeyValuePair> queryParams,
            List<KeyValuePair> headers,
            BodyType bodyType,
            String rawBody,
            List<KeyValuePair> formFields,
            boolean dirty
    ) {
    }
}