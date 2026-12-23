package com.apiclient.automation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class RuntimeVariableScope {

    private final ConcurrentHashMap<String, String> baseVars = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> envOverrides = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> sessionOverrides = new ConcurrentHashMap<>();

    public RuntimeVariableScope(Map<String, String> initialBaseVars) {
        if (initialBaseVars != null) {
            for (Map.Entry<String, String> e : initialBaseVars.entrySet()) {
                if (e.getKey() != null && !e.getKey().isBlank()) {
                    baseVars.put(e.getKey().trim(), e.getValue() == null ? "" : e.getValue());
                }
            }
        }
    }

    public void putSession(String key, String value) {
        if (key != null && !key.isBlank()) {
            sessionOverrides.put(key.trim(), value == null ? "" : value);
        }
    }

    public void putEnvOverride(String key, String value) {
        if (key != null && !key.isBlank()) {
            envOverrides.put(key.trim(), value == null ? "" : value);
        }
    }

    public void clearSession() {
        sessionOverrides.clear();
    }

    public Map<String, String> snapshotMerged() {
        Map<String, String> merged = new LinkedHashMap<>();
        merged.putAll(baseVars);
        merged.putAll(envOverrides);
        merged.putAll(sessionOverrides);
        return Collections.unmodifiableMap(merged);
    }

    public Map<String, String> snapshotEnvOverrides() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(envOverrides));
    }

    public Map<String, String> snapshotSessionOverrides() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(sessionOverrides));
    }
}