package com.apiclient.ui;

import com.apiclient.storage.ApiCollection;
import com.apiclient.storage.CollectionFolder;
import com.apiclient.storage.CollectionRepository;
import com.apiclient.storage.EnvironmentProfile;
import com.apiclient.storage.HistoryEntry;
import com.apiclient.storage.HistoryRepository;
import com.apiclient.storage.JsonAtomicStore;
import com.apiclient.storage.SavedRequest;
import com.apiclient.ui.MainFrame.CollectionItem;
import com.apiclient.ui.MainFrame.EnvironmentItem;
import com.apiclient.ui.MainFrame.FolderItem;
import com.apiclient.ui.MainFrame.HistoryItem;
import com.apiclient.ui.MainFrame.SavedRequestRecord;
import com.apiclient.ui.MainFrame.WorkspaceBridge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class WorkspaceBridgeFactory {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceBridgeFactory.class);

    private WorkspaceBridgeFactory() {
    }

    public static WorkspaceBridge create(CollectionRepository collectionRepo, HistoryRepository historyRepo) {
        return new WorkspaceBridge() {

            @Override
            public List<CollectionItem> listCollections() {
                try {
                    List<ApiCollection> cols = collectionRepo.loadCollections();
                    List<CollectionItem> out = new ArrayList<>(cols.size());
                    for (ApiCollection c : cols) {
                        out.add(new CollectionItem(c.id(), c.name(), ""));
                    }
                    return out;
                } catch (IOException ex) {
                    log.warn("Gagal memuat koleksi", ex);
                    return Collections.emptyList();
                }
            }

            @Override
            public CollectionItem createCollection(String name, String description) {
                ApiCollection col = new ApiCollection(
                        ApiCollection.CURRENT_SCHEMA_VERSION,
                        UUID.randomUUID().toString(),
                        name,
                        List.of(),
                        List.of(),
                        System.currentTimeMillis()
                );
                saveCollectionQuietly(col);
                return new CollectionItem(col.id(), col.name(), description == null ? "" : description);
            }

            @Override
            public void deleteCollection(String collectionId) {
                try {
                    collectionRepo.deleteCollection(collectionId);
                } catch (IOException ex) {
                    log.warn("Gagal menghapus koleksi {}", collectionId, ex);
                }
            }

            @Override
            public List<FolderItem> listFolders(String collectionId) {
                ApiCollection col = findCollection(collectionId);
                if (col == null) {
                    return Collections.emptyList();
                }
                List<FolderItem> out = new ArrayList<>();
                collectFolders(collectionId, null, col.folders(), out);
                return out;
            }

            @Override
            public FolderItem createFolder(String collectionId, String parentFolderId, String name) {
                ApiCollection col = findCollection(collectionId);
                if (col == null) {
                    return null;
                }
                ApiCollection updated = CollectionRepository.addFolder(col, parentFolderId, name);
                saveCollectionQuietly(updated);
                List<FolderItem> all = listFolders(collectionId);
                for (int i = all.size() - 1; i >= 0; i--) {
                    FolderItem f = all.get(i);
                    boolean sameParent = (parentFolderId == null && f.parentFolderId() == null)
                            || (parentFolderId != null && parentFolderId.equals(f.parentFolderId()));
                    if (sameParent && name.equals(f.name())) {
                        return f;
                    }
                }
                return all.isEmpty() ? null : all.get(all.size() - 1);
            }

            @Override
            public void deleteFolder(String collectionId, String folderId) {
                ApiCollection col = findCollection(collectionId);
                if (col == null) {
                    return;
                }
                ApiCollection updated = CollectionRepository.deleteFolder(col, folderId);
                saveCollectionQuietly(updated);
            }

            @Override
            public List<SavedRequestRecord> listRequests(String collectionId) {
                ApiCollection col = findCollection(collectionId);
                if (col == null) {
                    return Collections.emptyList();
                }
                List<SavedRequestRecord> out = new ArrayList<>();
                for (SavedRequest req : col.requests()) {
                    out.add(new SavedRequestRecord(null, req));
                }
                collectRequests(col.folders(), out);
                return out;
            }

            @Override
            public SavedRequest saveRequest(String collectionId, String folderId, SavedRequest request) {
                ApiCollection col = findCollection(collectionId);
                if (col == null) {
                    return request;
                }
                ApiCollection updated = CollectionRepository.upsertRequest(col, folderId, request);
                saveCollectionQuietly(updated);
                return request;
            }

            @Override
            public void deleteRequest(String collectionId, String folderId, String requestId) {
                ApiCollection col = findCollection(collectionId);
                if (col == null) {
                    return;
                }
                ApiCollection updated = CollectionRepository.deleteRequest(col, requestId);
                saveCollectionQuietly(updated);
            }

            @Override
            public List<EnvironmentItem> listEnvironments() {
                try {
                    List<EnvironmentProfile> envs = collectionRepo.loadEnvironments();
                    List<EnvironmentItem> out = new ArrayList<>(envs.size());
                    for (EnvironmentProfile env : envs) {
                        out.add(new EnvironmentItem(env.id(), env.name(), env.variables()));
                    }
                    return out;
                } catch (IOException ex) {
                    log.warn("Gagal memuat environment", ex);
                    return Collections.emptyList();
                }
            }

            @Override
            public EnvironmentItem createEnvironment(String name) {
                EnvironmentProfile env = new EnvironmentProfile(
                        EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                        UUID.randomUUID().toString(),
                        name,
                        List.of(),
                        System.currentTimeMillis()
                );
                try {
                    collectionRepo.saveEnvironment(env);
                } catch (IOException ex) {
                    log.warn("Gagal membuat environment {}", name, ex);
                }
                return new EnvironmentItem(env.id(), env.name(), env.variables());
            }

            @Override
            public void saveEnvironment(EnvironmentItem env) {
                EnvironmentProfile profile = new EnvironmentProfile(
                        EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                        env.id(),
                        env.name(),
                        env.variables(),
                        System.currentTimeMillis()
                );
                try {
                    collectionRepo.saveEnvironment(profile);
                } catch (IOException ex) {
                    log.warn("Gagal menyimpan environment {}", env.name(), ex);
                }
            }

            @Override
            public void deleteEnvironment(String envId) {
                try {
                    collectionRepo.deleteEnvironment(envId);
                } catch (IOException ex) {
                    log.warn("Gagal menghapus environment {}", envId, ex);
                }
            }

            @Override
            public List<HistoryItem> listHistory() {
                List<HistoryEntry> entries = historyRepo.listRecent("", 200);
                List<HistoryItem> out = new ArrayList<>(entries.size());
                for (HistoryEntry entry : entries) {
                    try {
                        SavedRequest req = JsonAtomicStore.fromJson(entry.requestJson(), SavedRequest.class);
                        String statusText = entry.statusCode() > 0 ? String.valueOf(entry.statusCode()) : "ERR";
                        String label = "[" + statusText + "] " + entry.method().name() + " " + entry.url();
                        out.add(new HistoryItem(label, req));
                    } catch (IOException ex) {
                        log.warn("Gagal membaca snapshot history id={}", entry.id(), ex);
                    }
                }
                return out;
            }

            @Override
            public void clearHistory() {
                historyRepo.clearAll();
            }

            private ApiCollection findCollection(String collectionId) {
                try {
                    for (ApiCollection c : collectionRepo.loadCollections()) {
                        if (c.id().equals(collectionId)) {
                            return c;
                        }
                    }
                } catch (IOException ex) {
                    log.warn("Gagal mencari koleksi {}", collectionId, ex);
                }
                return null;
            }

            private void saveCollectionQuietly(ApiCollection col) {
                try {
                    collectionRepo.saveCollection(col);
                } catch (IOException ex) {
                    log.warn("Gagal menyimpan koleksi {}", col.name(), ex);
                }
            }

            private static void collectFolders(
                    String collectionId,
                    String parentId,
                    List<CollectionFolder> folders,
                    List<FolderItem> out
            ) {
                for (CollectionFolder f : folders) {
                    out.add(new FolderItem(f.id(), collectionId, parentId, f.name()));
                    collectFolders(collectionId, f.id(), f.folders(), out);
                }
            }

            private static void collectRequests(List<CollectionFolder> folders, List<SavedRequestRecord> out) {
                for (CollectionFolder f : folders) {
                    for (SavedRequest req : f.requests()) {
                        out.add(new SavedRequestRecord(f.id(), req));
                    }
                    collectRequests(f.folders(), out);
                }
            }

            @Override
            public EnvironmentItem loadGlobalEnvironment() {
                try {
                    EnvironmentProfile global = collectionRepo.loadGlobalEnvironment();
                    if (global == null) {
                        return new EnvironmentItem(EnvironmentProfile.GLOBAL_ID, "Global", List.of());
                    }
                    return new EnvironmentItem(EnvironmentProfile.GLOBAL_ID, "Global", global.variables());
                } catch (IOException ex) {
                    log.warn("Gagal memuat global environment", ex);
                    return new EnvironmentItem(EnvironmentProfile.GLOBAL_ID, "Global", List.of());
                }
            }

            @Override
            public void saveGlobalEnvironment(EnvironmentItem env) {
                EnvironmentProfile profile = new EnvironmentProfile(
                        EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                        EnvironmentProfile.GLOBAL_ID,
                        "Global",
                        env.variables(),
                        System.currentTimeMillis()
                );
                try {
                    collectionRepo.saveGlobalEnvironment(profile);
                } catch (IOException ex) {
                    log.warn("Gagal menyimpan global environment", ex);
                }
            }

            @Override
            public void renameCollection(String collectionId, String newName) {
                ApiCollection col = findCollection(collectionId);
                if (col == null || newName == null || newName.isBlank()) {
                    return;
                }
                ApiCollection updated = new ApiCollection(
                        col.schemaVersion(),
                        col.id(),
                        newName.trim(),
                        col.folders(),
                        col.requests(),
                        System.currentTimeMillis()
                );
                saveCollectionQuietly(updated);
            }

            @Override
            public FolderItem renameFolder(String collectionId, String folderId, String newName) {
                ApiCollection col = findCollection(collectionId);
                if (col == null || folderId == null || newName == null || newName.isBlank()) {
                    return null;
                }
                ApiCollection updated = CollectionRepository.renameFolder(col, folderId, newName.trim());
                saveCollectionQuietly(updated);
                for (FolderItem f : listFolders(collectionId)) {
                    if (folderId.equals(f.id())) {
                        return f;
                    }
                }
                return null;
            }

            @Override
            public SavedRequest renameRequest(String collectionId, String folderId, String requestId, String newName) {
                ApiCollection col = findCollection(collectionId);
                if (col == null || requestId == null || newName == null || newName.isBlank()) {
                    return null;
                }
                SavedRequest existing = findRequestRecursive(col.requests(), col.folders(), requestId);
                if (existing == null) {
                    return null;
                }
                SavedRequest renamed = SavedRequest.fromRequestData(
                        existing.id(),
                        newName.trim(),
                        toRequestDataFromSaved(existing)
                );
                ApiCollection updated = CollectionRepository.upsertRequest(col, folderId, renamed);
                saveCollectionQuietly(updated);
                return renamed;
            }

            @Override
            public SavedRequest moveRequest(String collectionId, String fromFolderId, String toFolderId, String requestId) {
                ApiCollection col = findCollection(collectionId);
                if (col == null || requestId == null) {
                    return null;
                }
                SavedRequest existing = findRequestRecursive(col.requests(), col.folders(), requestId);
                if (existing == null) {
                    return null;
                }
                ApiCollection removed = CollectionRepository.deleteRequest(col, requestId);
                ApiCollection moved = CollectionRepository.upsertRequest(removed, toFolderId, existing);
                saveCollectionQuietly(moved);
                return existing;
            }

            @Override
            public void close() {
                if (historyRepo != null) {
                    try {
                        historyRepo.close();
                    } catch (Exception ex) {
                        log.warn("Gagal menutup HistoryRepository", ex);
                    }
                }
            }

            private static SavedRequest findRequestRecursive(
                    List<SavedRequest> rootReqs,
                    List<CollectionFolder> folders,
                    String requestId
            ) {
                if (rootReqs != null) {
                    for (SavedRequest r : rootReqs) {
                        if (requestId.equals(r.id())) {
                            return r;
                        }
                    }
                }
                if (folders != null) {
                    for (CollectionFolder f : folders) {
                        SavedRequest found = findRequestRecursive(f.requests(), f.folders(), requestId);
                        if (found != null) {
                            return found;
                        }
                    }
                }
                return null;
            }

            private static com.apiclient.core.HttpRequestData toRequestDataFromSaved(SavedRequest req) {
                return new com.apiclient.core.HttpRequestData(
                        req.method(),
                        req.url(),
                        req.queryParams(),
                        req.headers(),
                        req.bodyType(),
                        req.rawBody(),
                        req.formFields(),
                        com.apiclient.core.HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                        com.apiclient.core.HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                        true
                );
            }
        };
    }
}