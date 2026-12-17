package com.apiclient.io;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpMethod;

import java.util.Locale;

final class FormatLookup {

    private FormatLookup() {
    }

    static HttpMethod resolveMethod(String raw) {
        if (raw == null || raw.isBlank()) {
            return HttpMethod.GET;
        }
        String target = raw.trim().toUpperCase(Locale.ROOT);
        for (HttpMethod m : HttpMethod.values()) {
            if (m.name().equalsIgnoreCase(target)) {
                return m;
            }
        }
        return HttpMethod.GET;
    }

    static BodyType resolvePlainTextBodyType() {
        for (BodyType t : BodyType.values()) {
            String n = t.name().toUpperCase(Locale.ROOT);
            if (n.equals("TEXT") || n.equals("RAW") || n.equals("PLAIN") || n.equals("PLAIN_TEXT")) {
                return t;
            }
        }
        return BodyType.NONE;
    }

    static BodyType resolveBodyTypeByName(String raw) {
        if (raw == null || raw.isBlank()) {
            return BodyType.NONE;
        }
        String target = raw.trim().toUpperCase(Locale.ROOT);
        for (BodyType t : BodyType.values()) {
            if (t.name().equalsIgnoreCase(target)) {
                return t;
            }
        }
        if (target.contains("JSON")) {
            return BodyType.JSON;
        }
        if (target.contains("XML")) {
            return BodyType.XML;
        }
        if (target.contains("FORM") || target.contains("URLENCODED")) {
            return BodyType.FORM_URLENCODED;
        }
        if (target.contains("TEXT") || target.contains("RAW") || target.contains("PLAIN")) {
            return resolvePlainTextBodyType();
        }
        return BodyType.NONE;
    }
}