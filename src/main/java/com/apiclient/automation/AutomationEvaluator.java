package com.apiclient.automation;

import com.apiclient.automation.AssertionRule.AssertionResult;
import com.apiclient.automation.VariableExtractor.ExtractionResult;
import com.apiclient.automation.VariableExtractor.Source;
import com.apiclient.automation.VariableExtractor.TargetScope;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.storage.VariableResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AutomationEvaluator {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    public record PreRequestOutcome(
            HttpRequestData resolvedRequest,
            Set<String> unresolvedVariables
    ) {
    }

    public record PostResponseOutcome(
            List<AssertionResult> assertions,
            List<ExtractionResult> extractions,
            boolean allAssertionsPassed,
            boolean allRequiredExtractionsPassed
    ) {
    }

    public PreRequestOutcome prepareRequest(HttpRequestData rawRequest, RuntimeVariableScope scope) {
        Map<String, String> vars = scope.snapshotMerged();
        Set<String> unresolved = VariableResolver.findUnresolved(rawRequest, vars);
        HttpRequestData resolved = VariableResolver.resolveRequest(rawRequest, vars);
        return new PreRequestOutcome(resolved, unresolved);
    }

    public PostResponseOutcome evaluateResponse(
            HttpResponseData response,
            List<AssertionRule> rules,
            List<VariableExtractor> extractors,
            RuntimeVariableScope scope
    ) {
        List<AssertionResult> assertionResults = new ArrayList<>();
        boolean allAssertionsOk = true;
        if (rules != null) {
            for (AssertionRule rule : rules) {
                AssertionResult res = evaluateAssertion(response, rule);
                assertionResults.add(res);
                if (!res.passed()) {
                    allAssertionsOk = false;
                }
            }
        }

        List<ExtractionResult> extractionResults = new ArrayList<>();
        boolean allRequiredOk = true;
        if (extractors != null) {
            for (VariableExtractor extractor : extractors) {
                ExtractionResult res = applyExtractor(response, extractor, scope);
                extractionResults.add(res);
                if (extractor.required() && !res.extracted()) {
                    allRequiredOk = false;
                }
            }
        }

        return new PostResponseOutcome(assertionResults, extractionResults, allAssertionsOk, allRequiredOk);
    }

    private AssertionResult evaluateAssertion(HttpResponseData response, AssertionRule rule) {
        return switch (rule.type()) {
            case STATUS_EQUALS -> {
                String actual = String.valueOf(response.statusCode());
                boolean ok = actual.equals(rule.expected().trim());
                yield new AssertionResult(rule.id(), rule.type(), ok, actual, rule.expected(),
                        ok ? "OK" : "Status tidak sesuai");
            }
            case HEADER_CONTAINS -> {
                String val = findHeaderValue(response.headers(), rule.headerName());
                String actual = val == null ? "" : val;
                boolean ok = val != null && actual.contains(rule.expected());
                yield new AssertionResult(rule.id(), rule.type(), ok, actual, rule.expected(),
                        ok ? "OK" : "Header tidak mengandung nilai yang diharapkan");
            }
            case JSON_PATH_EQUALS -> {
                String actual = extractJsonPath(response.body(), rule.jsonPath());
                boolean ok = actual != null && actual.equals(rule.expected());
                yield new AssertionResult(rule.id(), rule.type(), ok,
                        actual == null ? "<null>" : actual, rule.expected(),
                        ok ? "OK" : "JSON path tidak sesuai");
            }
            case MAX_DURATION_MS -> {
                double maxMs;
                try {
                    maxMs = Double.parseDouble(rule.expected().trim());
                } catch (NumberFormatException ex) {
                    yield new AssertionResult(rule.id(), rule.type(), false,
                            String.valueOf(response.elapsedMillis()), rule.expected(),
                            "Expected MAX_DURATION_MS bukan angka valid");
                }
                boolean ok = response.elapsedMillis() <= maxMs;
                String actual = String.format(Locale.US, "%.2f", response.elapsedMillis());
                yield new AssertionResult(rule.id(), rule.type(), ok, actual, rule.expected(),
                        ok ? "OK" : "Durasi melebihi batas");
            }
        };
    }

    private ExtractionResult applyExtractor(
            HttpResponseData response,
            VariableExtractor extractor,
            RuntimeVariableScope scope
    ) {
        String extracted = null;
        if (extractor.source() == Source.HEADER) {
            extracted = findHeaderValue(response.headers(), extractor.expression());
        } else if (extractor.source() == Source.BODY_JSON) {
            extracted = extractJsonPath(response.body(), extractor.expression());
        } else if (extractor.source() == Source.REGEX) {
            extracted = extractRegex(response.body(), extractor.expression());
        }

        if (extracted == null) {
            return new ExtractionResult(
                    extractor.targetKey(),
                    extractor.scope(),
                    false,
                    null,
                    "Nilai tidak ditemukan untuk ekspresi: " + extractor.expression()
            );
        }

        if (extractor.scope() == TargetScope.ENV) {
            scope.putEnvOverride(extractor.targetKey(), extracted);
        } else {
            scope.putSession(extractor.targetKey(), extracted);
        }

        return new ExtractionResult(extractor.targetKey(), extractor.scope(), true, extracted, "OK");
    }

    private static String findHeaderValue(List<KeyValuePair> headers, String name) {
        if (headers == null || name == null || name.isBlank()) {
            return null;
        }
        String target = name.trim().toLowerCase(Locale.ROOT);
        for (KeyValuePair h : headers) {
            if (h.isActive() && h.key() != null && h.key().trim().toLowerCase(Locale.ROOT).equals(target)) {
                return h.value();
            }
        }
        return null;
    }

    private static String extractJsonPath(String body, String path) {
        if (body == null || body.isBlank() || path == null || path.isBlank()) {
            return null;
        }
        try {
            JsonNode current = JSON_MAPPER.readTree(body);
            String normalized = path.trim();
            if (normalized.startsWith("$.")) {
                normalized = normalized.substring(2);
            } else if (normalized.equals("$")) {
                return nodeToScalar(current);
            }

            String[] segments = normalized.split("\\.");
            for (String seg : segments) {
                if (current == null || current.isMissingNode() || current.isNull()) {
                    return null;
                }
                int bracketIdx = seg.indexOf('[');
                if (bracketIdx >= 0) {
                    String prop = seg.substring(0, bracketIdx);
                    if (!prop.isEmpty()) {
                        current = current.path(prop);
                    }
                    int closeIdx = seg.indexOf(']', bracketIdx);
                    if (closeIdx > bracketIdx + 1) {
                        int index = Integer.parseInt(seg.substring(bracketIdx + 1, closeIdx).trim());
                        current = current.path(index);
                    } else {
                        return null;
                    }
                } else {
                    current = current.path(seg);
                }
            }
            if (current == null || current.isMissingNode() || current.isNull()) {
                return null;
            }
            return nodeToScalar(current);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String nodeToScalar(JsonNode node) {
        if (node.isValueNode()) {
            return node.asText();
        }
        return node.toString();
    }

    private static String extractRegex(String body, String patternStr) {
        if (body == null || patternStr == null || patternStr.isBlank()) {
            return null;
        }
        try {
            Pattern p = Pattern.compile(patternStr);
            Matcher m = p.matcher(body);
            if (!m.find()) {
                return null;
            }
            return m.groupCount() >= 1 ? m.group(1) : m.group(0);
        } catch (Exception ex) {
            return null;
        }
    }
}