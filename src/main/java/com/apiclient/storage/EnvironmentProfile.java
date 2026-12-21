package com.apiclient.storage;

import com.apiclient.core.KeyValuePair;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record EnvironmentProfile(
        int schemaVersion,
        String id,
        String name,
        List<KeyValuePair> variables,
        long updatedAt
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String GLOBAL_ID = "global";

    public EnvironmentProfile {
        schemaVersion = schemaVersion <= 0 ? CURRENT_SCHEMA_VERSION : schemaVersion;
        id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id;
        name = (name == null || name.isBlank()) ? "Environment Baru" : name.trim();
        variables = variables == null ? List.of() : List.copyOf(variables);
    }

    public Map<String, String> toActiveMap() {
        Map<String, String> map = new LinkedHashMap<>();
        for (KeyValuePair kv : variables) {
            if (kv.isActive()) {
                map.put(kv.key().trim(), kv.value() == null ? "" : kv.value());
            }
        }
        return map;
    }

    @Override
    public String toString() {
        return name;
    }
}