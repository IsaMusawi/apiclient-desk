package com.apiclient.core;

public record KeyValuePair(boolean enabled, String key, String value) {
    public boolean isActive() {
        return enabled && key != null && !key.isBlank();
    }
}