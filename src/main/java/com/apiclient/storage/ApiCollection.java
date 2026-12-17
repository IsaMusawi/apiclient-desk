package com.apiclient.storage;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ApiCollection(
        int schemaVersion,
        String id,
        String name,
        List<CollectionFolder> folders,
        List<SavedRequest> requests,
        long updatedAt
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public ApiCollection {
        schemaVersion = schemaVersion <= 0 ? CURRENT_SCHEMA_VERSION : schemaVersion;
        id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id;
        name = (name == null || name.isBlank()) ? "Koleksi Baru" : name.trim();
        folders = folders == null ? List.of() : List.copyOf(folders);
        requests = requests == null ? List.of() : List.copyOf(requests);
    }
}