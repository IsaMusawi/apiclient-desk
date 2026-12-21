package com.apiclient.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class WorkspacePaths {

    private final Path rootDir;
    private final Path collectionsDir;
    private final Path environmentsDir;
    private final Path globalEnvFile;
    private final Path historyDbFile;
    private final Path workspaceStateFile;

    public WorkspacePaths(Path rootDir) {
        this.rootDir = rootDir.toAbsolutePath().normalize();
        this.collectionsDir = this.rootDir.resolve("collections");
        this.environmentsDir = this.rootDir.resolve("environments");
        this.globalEnvFile = this.rootDir.resolve("global-env.json");
        this.historyDbFile = this.rootDir.resolve("history.db");
        this.workspaceStateFile = this.rootDir.resolve("workspace-state.json");
    }

    public static WorkspacePaths defaultLocation() {
        String override = System.getProperty("apiclient.home");
        if (override != null && !override.isBlank()) {
            return new WorkspacePaths(Path.of(override.trim()));
        }
        return new WorkspacePaths(Path.of(System.getProperty("user.home"), ".apiclient"));
    }

    public void ensureDirectories() throws IOException {
        Files.createDirectories(rootDir);
        Files.createDirectories(collectionsDir);
        Files.createDirectories(environmentsDir);
    }

    public Path rootDir() {
        return rootDir;
    }

    public Path collectionsDir() {
        return collectionsDir;
    }

    public Path environmentsDir() {
        return environmentsDir;
    }

    public Path globalEnvFile() {
        return globalEnvFile;
    }

    public Path historyDbFile() {
        return historyDbFile;
    }

    public Path workspaceStateFile() {
        return workspaceStateFile;
    }
}