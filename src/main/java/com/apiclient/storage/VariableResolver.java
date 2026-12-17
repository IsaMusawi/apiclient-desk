package com.apiclient.storage;

import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VariableResolver {

    private static final Pattern VAR_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*}}");
    private static final int MAX_PASSES = 3;

    private VariableResolver() {
    }

    public static Map<String, String> merge(EnvironmentProfile global, EnvironmentProfile active) {
        Map<String, String> merged = new LinkedHashMap<>();
        if (global != null) {
            merged.putAll(global.toActiveMap());
        }
        if (active != null) {
            merged.putAll(active.toActiveMap());
        }
        return merged;
    }

    public static String resolve(String input, Map<String, String> variables) {
        if (input == null || input.isEmpty() || variables == null || variables.isEmpty()) {
            return input == null ? "" : input;
        }
        String current = input;
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            Matcher matcher = VAR_PATTERN.matcher(current);
            StringBuilder sb = new StringBuilder(current.length());
            boolean replacedAny = false;
            while (matcher.find()) {
                String name = matcher.group(1);
                if (variables.containsKey(name)) {
                    String replacement = variables.get(name);
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement == null ? "" : replacement));
                    replacedAny = true;
                } else {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                }
            }
            matcher.appendTail(sb);
            current = sb.toString();
            if (!replacedAny) {
                break;
            }
        }
        return current;
    }

    public static HttpRequestData resolveRequest(HttpRequestData raw, Map<String, String> variables) {
        return new HttpRequestData(
                raw.method(),
                resolve(raw.url(), variables),
                resolvePairs(raw.queryParams(), variables),
                resolvePairs(raw.headers(), variables),
                raw.bodyType(),
                resolve(raw.rawBody(), variables),
                resolvePairs(raw.formFields(), variables),
                raw.connectTimeoutSeconds(),
                raw.responseTimeoutSeconds(),
                raw.followRedirects()
        );
    }

    public static Set<String> findUnresolved(HttpRequestData raw, Map<String, String> variables) {
        Set<String> missing = new LinkedHashSet<>();
        collectUnresolved(raw.url(), variables, missing);
        for (KeyValuePair kv : raw.queryParams()) {
            if (kv.isActive()) {
                collectUnresolved(kv.key(), variables, missing);
                collectUnresolved(kv.value(), variables, missing);
            }
        }
        for (KeyValuePair kv : raw.headers()) {
            if (kv.isActive()) {
                collectUnresolved(kv.key(), variables, missing);
                collectUnresolved(kv.value(), variables, missing);
            }
        }
        if (raw.method().supportsBody()) {
            collectUnresolved(raw.rawBody(), variables, missing);
            for (KeyValuePair kv : raw.formFields()) {
                if (kv.isActive()) {
                    collectUnresolved(kv.key(), variables, missing);
                    collectUnresolved(kv.value(), variables, missing);
                }
            }
        }
        return missing;
    }

    private static List<KeyValuePair> resolvePairs(List<KeyValuePair> pairs, Map<String, String> variables) {
        List<KeyValuePair> result = new ArrayList<>(pairs.size());
        for (KeyValuePair kv : pairs) {
            if (kv.enabled()) {
                result.add(new KeyValuePair(
                        true,
                        resolve(kv.key(), variables),
                        resolve(kv.value(), variables)
                ));
            } else {
                result.add(kv);
            }
        }
        return result;
    }

    private static void collectUnresolved(String text, Map<String, String> variables, Set<String> missing) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Matcher matcher = VAR_PATTERN.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (variables == null || !variables.containsKey(name)) {
                missing.add(name);
            }
        }
    }
}