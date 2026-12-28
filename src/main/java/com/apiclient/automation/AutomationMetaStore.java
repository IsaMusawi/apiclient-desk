package com.apiclient.automation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

public final class AutomationMetaStore {

    private static final Logger log = LoggerFactory.getLogger(AutomationMetaStore.class);

    private final Path metaFile;
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AutomationSpec(
            List<AssertionRule> assertions,
            List<VariableExtractor> extractors
    ) {
        public AutomationSpec {
            assertions = assertions == null ? List.of() : List.copyOf(assertions);
            extractors = extractors == null ? List.of() : List.copyOf(extractors);
        }

        public static AutomationSpec empty() {
            return new AutomationSpec(List.of(), List.of());
        }
    }

    public AutomationMetaStore(Path metaFile) {
        this.metaFile = metaFile;
    }

    public synchronized void put(String requestId, AutomationSpec spec) throws IOException {
        if (requestId == null || requestId.isBlank()) {
            return;
        }
        AutomationSpec safe = spec == null ? AutomationSpec.empty() : spec;
        ObjectNode root = readRoot();
        root.set(requestId, mapper.valueToTree(safe));
        writeRoot(root);
    }

    public synchronized AutomationSpec get(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return AutomationSpec.empty();
        }
        try {
            ObjectNode root = readRoot();
            JsonNode node = root.get(requestId);
            if (node == null || !node.isObject()) {
                return AutomationSpec.empty();
            }
            AutomationSpec spec = mapper.treeToValue(node, AutomationSpec.class);
            return spec == null ? AutomationSpec.empty() : spec;
        } catch (Exception ex) {
            log.warn("Gagal membaca automation-meta untuk {}: {}", requestId, ex.getMessage());
            return AutomationSpec.empty();
        }
    }

    public synchronized void delete(String requestId) throws IOException {
        if (requestId == null || requestId.isBlank() || !Files.exists(metaFile)) {
            return;
        }
        ObjectNode root = readRoot();
        if (root.remove(requestId) != null) {
            writeRoot(root);
        }
    }

    private ObjectNode readRoot() throws IOException {
        if (!Files.exists(metaFile)) {
            return mapper.createObjectNode();
        }
        JsonNode node = mapper.readTree(metaFile.toFile());
        return node instanceof ObjectNode obj ? obj : mapper.createObjectNode();
    }

    private void writeRoot(ObjectNode root) throws IOException {
        Path parent = metaFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = Files.createTempFile(parent, "automation-meta-", ".tmp");
        try {
            mapper.writeValue(tmp.toFile(), root);
            try {
                Files.move(tmp, metaFile,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, metaFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}