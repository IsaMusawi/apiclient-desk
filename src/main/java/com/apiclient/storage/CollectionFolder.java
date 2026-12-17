package com.apiclient.storage;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CollectionFolder(
        String id,
        String name,
        List<CollectionFolder> folders,
        List<SavedRequest> requests
) {
    public CollectionFolder {
        id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id;
        name = (name == null || name.isBlank()) ? "Folder Baru" : name.trim();
        folders = folders == null ? List.of() : List.copyOf(folders);
        requests = requests == null ? List.of() : List.copyOf(requests);
    }
}