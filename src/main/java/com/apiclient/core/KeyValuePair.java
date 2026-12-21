package com.apiclient.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record KeyValuePair(boolean enabled, String key, String value) {
    public boolean isActive() {
        return enabled && key != null && !key.isBlank();
    }
}