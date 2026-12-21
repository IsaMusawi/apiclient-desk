package com.apiclient.storage;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

public class CollectionRepository {

    private static final Logger log = LoggerFactory.getLogger(CollectionRepository.class);

    private final WorkspacePaths paths;

    public CollectionRepository(WorkspacePaths paths) {
        this.paths = paths;
    }

    public List<ApiCollection> loadCollections() throws IOException {
        paths.ensureDirectories();
        List<ApiCollection> result = new ArrayList<>();
        try (Stream<Path> stream = Files.list(paths.collectionsDir())) {
            List<Path> files = stream
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .toList();
            for (Path file : files) {
                try {
                    result.add(JsonAtomicStore.read(file, ApiCollection.class));
                } catch (IOException ex) {
                    log.warn("Melewati file koleksi rusak: {}", file, ex);
                }
            }
        }
        if (result.isEmpty()) {
            ApiCollection starter = createStarterCollection();
            saveCollection(starter);
            result.add(starter);
        }
        result.sort(Comparator.comparing(ApiCollection::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    public void saveCollection(ApiCollection collection) throws IOException {
        paths.ensureDirectories();
        Path target = paths.collectionsDir().resolve(JsonAtomicStore.safeId(collection.id()) + ".json");
        ApiCollection stamped = new ApiCollection(
                ApiCollection.CURRENT_SCHEMA_VERSION,
                collection.id(),
                collection.name(),
                collection.folders(),
                collection.requests(),
                System.currentTimeMillis()
        );
        JsonAtomicStore.writeAtomic(target, stamped);
    }

    public void deleteCollection(String collectionId) throws IOException {
        Path target = paths.collectionsDir().resolve(JsonAtomicStore.safeId(collectionId) + ".json");
        Files.deleteIfExists(target);
    }

    public EnvironmentProfile loadGlobalEnvironment() throws IOException {
        paths.ensureDirectories();
        if (Files.exists(paths.globalEnvFile())) {
            return JsonAtomicStore.read(paths.globalEnvFile(), EnvironmentProfile.class);
        }
        EnvironmentProfile global = new EnvironmentProfile(
                EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                EnvironmentProfile.GLOBAL_ID,
                "Global",
                List.of(new KeyValuePair(true, "userAgent", "DesktopApiClient/0.2.0")),
                System.currentTimeMillis()
        );
        saveGlobalEnvironment(global);
        return global;
    }

    public void saveGlobalEnvironment(EnvironmentProfile global) throws IOException {
        paths.ensureDirectories();
        EnvironmentProfile normalized = new EnvironmentProfile(
                EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                EnvironmentProfile.GLOBAL_ID,
                "Global",
                global.variables(),
                System.currentTimeMillis()
        );
        JsonAtomicStore.writeAtomic(paths.globalEnvFile(), normalized);
    }

    public List<EnvironmentProfile> loadEnvironments() throws IOException {
        paths.ensureDirectories();
        List<EnvironmentProfile> result = new ArrayList<>();
        try (Stream<Path> stream = Files.list(paths.environmentsDir())) {
            List<Path> files = stream
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .toList();
            for (Path file : files) {
                try {
                    result.add(JsonAtomicStore.read(file, EnvironmentProfile.class));
                } catch (IOException ex) {
                    log.warn("Melewati file environment rusak: {}", file, ex);
                }
            }
        }
        if (result.isEmpty()) {
            EnvironmentProfile starterEnv = new EnvironmentProfile(
                    EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                    UUID.randomUUID().toString(),
                    "Local",
                    List.of(new KeyValuePair(true, "baseUrl", "https://httpbin.org")),
                    System.currentTimeMillis()
            );
            saveEnvironment(starterEnv);
            result.add(starterEnv);
        }
        result.sort(Comparator.comparing(EnvironmentProfile::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    public void saveEnvironment(EnvironmentProfile env) throws IOException {
        paths.ensureDirectories();
        if (EnvironmentProfile.GLOBAL_ID.equals(env.id())) {
            saveGlobalEnvironment(env);
            return;
        }
        Path target = paths.environmentsDir().resolve(JsonAtomicStore.safeId(env.id()) + ".json");
        EnvironmentProfile stamped = new EnvironmentProfile(
                EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                env.id(),
                env.name(),
                env.variables(),
                System.currentTimeMillis()
        );
        JsonAtomicStore.writeAtomic(target, stamped);
    }

    public void deleteEnvironment(String envId) throws IOException {
        if (EnvironmentProfile.GLOBAL_ID.equals(envId)) {
            return;
        }
        Path target = paths.environmentsDir().resolve(JsonAtomicStore.safeId(envId) + ".json");
        Files.deleteIfExists(target);
    }

    // ---- Helper manipulasi immutability koleksi/folder/request ----

    public static ApiCollection upsertRequest(ApiCollection col, String targetFolderId, SavedRequest req) {
        boolean[] replaced = {false};
        List<SavedRequest> updatedRoot = replaceInRequests(col.requests(), req, replaced);
        List<CollectionFolder> updatedFolders = replaceInFolders(col.folders(), req, replaced);

        if (!replaced[0]) {
            if (targetFolderId == null) {
                List<SavedRequest> appended = new ArrayList<>(updatedRoot);
                appended.add(req);
                updatedRoot = appended;
            } else {
                updatedFolders = appendRequestToFolder(updatedFolders, targetFolderId, req);
            }
        }
        return new ApiCollection(col.schemaVersion(), col.id(), col.name(), updatedFolders, updatedRoot, System.currentTimeMillis());
    }

    public static ApiCollection deleteRequest(ApiCollection col, String requestId) {
        List<SavedRequest> root = col.requests().stream()
                .filter(r -> !r.id().equals(requestId))
                .toList();
        List<CollectionFolder> folders = deleteRequestFromFolders(col.folders(), requestId);
        return new ApiCollection(col.schemaVersion(), col.id(), col.name(), folders, root, System.currentTimeMillis());
    }

    public static ApiCollection addFolder(ApiCollection col, String parentFolderId, String folderName) {
        CollectionFolder newFolder = new CollectionFolder(UUID.randomUUID().toString(), folderName, List.of(), List.of());
        if (parentFolderId == null) {
            List<CollectionFolder> folders = new ArrayList<>(col.folders());
            folders.add(newFolder);
            return new ApiCollection(col.schemaVersion(), col.id(), col.name(), folders, col.requests(), System.currentTimeMillis());
        }
        List<CollectionFolder> folders = addSubfolder(col.folders(), parentFolderId, newFolder);
        return new ApiCollection(col.schemaVersion(), col.id(), col.name(), folders, col.requests(), System.currentTimeMillis());
    }

    public static ApiCollection renameFolder(ApiCollection col, String folderId, String newName) {
        return new ApiCollection(
                col.schemaVersion(),
                col.id(),
                col.name(),
                renameFolderRec(col.folders(), folderId, newName),
                col.requests(),
                System.currentTimeMillis()
        );
    }

    public static ApiCollection deleteFolder(ApiCollection col, String folderId) {
        return new ApiCollection(
                col.schemaVersion(),
                col.id(),
                col.name(),
                deleteFolderRec(col.folders(), folderId),
                col.requests(),
                System.currentTimeMillis()
        );
    }

    public record FolderOption(String folderId, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    public static List<FolderOption> flattenFolders(ApiCollection col) {
        List<FolderOption> out = new ArrayList<>();
        out.add(new FolderOption(null, "(Root Koleksi)"));
        flattenFoldersRec(col.folders(), "", out);
        return out;
    }

    private static void flattenFoldersRec(List<CollectionFolder> folders, String prefix, List<FolderOption> out) {
        for (CollectionFolder f : folders) {
            String path = prefix.isEmpty() ? f.name() : prefix + " / " + f.name();
            out.add(new FolderOption(f.id(), path));
            flattenFoldersRec(f.folders(), path, out);
        }
    }

    private static List<SavedRequest> replaceInRequests(List<SavedRequest> list, SavedRequest target, boolean[] replaced) {
        List<SavedRequest> out = new ArrayList<>(list.size());
        for (SavedRequest item : list) {
            if (item.id().equals(target.id())) {
                out.add(target);
                replaced[0] = true;
            } else {
                out.add(item);
            }
        }
        return out;
    }

    private static List<CollectionFolder> replaceInFolders(List<CollectionFolder> folders, SavedRequest target, boolean[] replaced) {
        List<CollectionFolder> out = new ArrayList<>(folders.size());
        for (CollectionFolder f : folders) {
            List<SavedRequest> reqs = replaceInRequests(f.requests(), target, replaced);
            List<CollectionFolder> subs = replaceInFolders(f.folders(), target, replaced);
            out.add(new CollectionFolder(f.id(), f.name(), subs, reqs));
        }
        return out;
    }

    private static List<CollectionFolder> appendRequestToFolder(List<CollectionFolder> folders, String folderId, SavedRequest req) {
        List<CollectionFolder> out = new ArrayList<>(folders.size());
        for (CollectionFolder f : folders) {
            if (f.id().equals(folderId)) {
                List<SavedRequest> reqs = new ArrayList<>(f.requests());
                reqs.add(req);
                out.add(new CollectionFolder(f.id(), f.name(), f.folders(), reqs));
            } else {
                out.add(new CollectionFolder(f.id(), f.name(), appendRequestToFolder(f.folders(), folderId, req), f.requests()));
            }
        }
        return out;
    }

    private static List<CollectionFolder> deleteRequestFromFolders(List<CollectionFolder> folders, String requestId) {
        List<CollectionFolder> out = new ArrayList<>(folders.size());
        for (CollectionFolder f : folders) {
            List<SavedRequest> reqs = f.requests().stream().filter(r -> !r.id().equals(requestId)).toList();
            out.add(new CollectionFolder(f.id(), f.name(), deleteRequestFromFolders(f.folders(), requestId), reqs));
        }
        return out;
    }

    private static List<CollectionFolder> addSubfolder(List<CollectionFolder> folders, String parentId, CollectionFolder child) {
        List<CollectionFolder> out = new ArrayList<>(folders.size());
        for (CollectionFolder f : folders) {
            if (f.id().equals(parentId)) {
                List<CollectionFolder> subs = new ArrayList<>(f.folders());
                subs.add(child);
                out.add(new CollectionFolder(f.id(), f.name(), subs, f.requests()));
            } else {
                out.add(new CollectionFolder(f.id(), f.name(), addSubfolder(f.folders(), parentId, child), f.requests()));
            }
        }
        return out;
    }

    private static List<CollectionFolder> renameFolderRec(List<CollectionFolder> folders, String folderId, String newName) {
        List<CollectionFolder> out = new ArrayList<>(folders.size());
        for (CollectionFolder f : folders) {
            String name = f.id().equals(folderId) ? newName : f.name();
            out.add(new CollectionFolder(f.id(), name, renameFolderRec(f.folders(), folderId, newName), f.requests()));
        }
        return out;
    }

    private static List<CollectionFolder> deleteFolderRec(List<CollectionFolder> folders, String folderId) {
        List<CollectionFolder> out = new ArrayList<>(folders.size());
        for (CollectionFolder f : folders) {
            if (!f.id().equals(folderId)) {
                out.add(new CollectionFolder(f.id(), f.name(), deleteFolderRec(f.folders(), folderId), f.requests()));
            }
        }
        return out;
    }

    private ApiCollection createStarterCollection() {
        List<KeyValuePair> defaultHeaders = List.of(
                new KeyValuePair(true, "Accept", "application/json, */*"),
                new KeyValuePair(true, "User-Agent", "{{userAgent}}")
        );

        SavedRequest getSample = new SavedRequest(
                UUID.randomUUID().toString(),
                "GET Echo",
                HttpMethod.GET,
                "{{baseUrl}}/get",
                List.of(new KeyValuePair(true, "source", "apiclient")),
                defaultHeaders,
                BodyType.NONE,
                "",
                List.of(),
                true,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                System.currentTimeMillis()
        );

        SavedRequest postSample = new SavedRequest(
                UUID.randomUUID().toString(),
                "POST JSON Echo",
                HttpMethod.POST,
                "{{baseUrl}}/post",
                List.of(),
                defaultHeaders,
                BodyType.JSON,
                "{\n  \"hello\": \"world\"\n}",
                List.of(),
                true,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                System.currentTimeMillis()
        );

        CollectionFolder sampleFolder = new CollectionFolder(
                UUID.randomUUID().toString(),
                "Contoh HTTPBin",
                List.of(),
                List.of(getSample, postSample)
        );

        return new ApiCollection(
                ApiCollection.CURRENT_SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                "Contoh Lokal",
                List.of(sampleFolder),
                List.of(),
                System.currentTimeMillis()
        );
    }
}