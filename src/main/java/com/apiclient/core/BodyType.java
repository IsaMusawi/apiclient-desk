package com.apiclient.core;

public enum BodyType {
    NONE("None"),
    JSON("JSON"),
    XML("XML"),
    RAW_TEXT("Text"),
    FORM_URLENCODED("x-www-form-urlencoded");

    private final String label;

    BodyType(String label) {
        this.label = label;
    }

    @Override
    public String toString() {
        return label;
    }
}