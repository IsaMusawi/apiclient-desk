package com.apiclient.io;

import com.apiclient.core.HttpRequestData;
import com.apiclient.security.AuthConfig;

import java.util.List;

public final class CollectionPortModel {

    private CollectionPortModel() {
    }

    public record ImportedCollection(
            String name,
            String description,
            List<ImportedFolder> folders,
            List<ImportedRequest> requests
    ) {
    }

    public record ImportedFolder(
            String name,
            List<ImportedFolder> subFolders,
            List<ImportedRequest> requests
    ) {
    }

    public record ImportedRequest(
            String name,
            HttpRequestData request,
            AuthConfig auth
    ) {
    }

    public record ImportReport(
            ImportedCollection collection,
            String detectedFormat,
            List<String> warnings
    ) {
    }
}