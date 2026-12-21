package com.apiclient.io;

import com.apiclient.core.BodyType;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.io.CollectionPortModel.ImportReport;
import com.apiclient.io.CollectionPortModel.ImportedCollection;
import com.apiclient.io.CollectionPortModel.ImportedFolder;
import com.apiclient.io.CollectionPortModel.ImportedRequest;
import com.apiclient.security.AuthConfig;
import com.apiclient.security.AuthType;
import com.apiclient.security.ReportSanitizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CollectionJsonCodec {

    public static final String NATIVE_FORMAT = "apiclient-collection/v1";
    public static final String POSTMAN_V21_SCHEMA =
            "https://schema.getpostman.com/json/collection/v2.1.0/collection.json";

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private CollectionJsonCodec() {
    }

    public static ImportReport importFromFile(Path file) throws IOException {
        String json = Files.readString(file, StandardCharsets.UTF_8);
        return importFromJson(json);
    }

    public static ImportReport importFromJson(String json) throws IOException {
        JsonNode root = MAPPER.readTree(json);
        if (root == null || !root.isObject()) {
            throw new IOException("File JSON koleksi tidak valid (root harus berupa objek).");
        }
        String format = root.path("format").asText("");
        if (NATIVE_FORMAT.equals(format)) {
            return parseNative(root);
        }
        String schema = root.path("info").path("schema").asText("");
        if (schema.contains("v2.1") || schema.contains("v2.0") || (root.has("info") && root.has("item"))) {
            return parsePostmanV21(root);
        }
        throw new IOException("Format koleksi JSON tidak dikenali. Gunakan format "
                + NATIVE_FORMAT + " atau Postman Collection v2.1.");
    }

    public static String exportNativeJson(ImportedCollection collection, boolean sanitizeSecrets) throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("format", NATIVE_FORMAT);
        root.put("name", collection.name());
        root.put("description", collection.description() == null ? "" : collection.description());

        ArrayNode foldersArr = root.putArray("folders");
        for (ImportedFolder f : collection.folders()) {
            foldersArr.add(writeNativeFolder(f, sanitizeSecrets));
        }
        ArrayNode reqArr = root.putArray("requests");
        for (ImportedRequest r : collection.requests()) {
            reqArr.add(writeNativeRequest(r, sanitizeSecrets));
        }
        return MAPPER.writeValueAsString(root);
    }

    public static String exportPostmanV21Json(ImportedCollection collection, boolean sanitizeSecrets) throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        ObjectNode info = root.putObject("info");
        info.put("name", collection.name());
        info.put("description", collection.description() == null ? "" : collection.description());
        info.put("schema", POSTMAN_V21_SCHEMA);

        ArrayNode items = root.putArray("item");
        for (ImportedFolder f : collection.folders()) {
            items.add(writePostmanFolder(f, sanitizeSecrets));
        }
        for (ImportedRequest r : collection.requests()) {
            items.add(writePostmanRequest(r, sanitizeSecrets));
        }
        return MAPPER.writeValueAsString(root);
    }

    public static void writeToFile(Path file, String jsonContent) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(file, jsonContent, StandardCharsets.UTF_8);
    }

    // ---- Native parser/writer ----

    private static ImportReport parseNative(JsonNode root) {
        String name = root.path("name").asText("Imported Collection");
        String desc = root.path("description").asText("");
        List<ImportedFolder> folders = new ArrayList<>();
        for (JsonNode f : root.path("folders")) {
            folders.add(readNativeFolder(f));
        }
        List<ImportedRequest> requests = new ArrayList<>();
        for (JsonNode r : root.path("requests")) {
            requests.add(readNativeRequest(r));
        }
        return new ImportReport(new ImportedCollection(name, desc, folders, requests),
                NATIVE_FORMAT, List.of());
    }

    private static ImportedFolder readNativeFolder(JsonNode node) {
        String name = node.path("name").asText("Folder");
        List<ImportedFolder> subs = new ArrayList<>();
        for (JsonNode sf : node.path("folders")) {
            subs.add(readNativeFolder(sf));
        }
        List<ImportedRequest> reqs = new ArrayList<>();
        for (JsonNode r : node.path("requests")) {
            reqs.add(readNativeRequest(r));
        }
        return new ImportedFolder(name, subs, reqs);
    }

    private static ImportedRequest readNativeRequest(JsonNode node) {
        String name = node.path("name").asText("Request");
        HttpMethod method = FormatLookup.resolveMethod(node.path("method").asText("GET"));
        String url = node.path("url").asText("");
        List<KeyValuePair> params = readNativePairs(node.path("queryParams"));
        List<KeyValuePair> headers = readNativePairs(node.path("headers"));
        BodyType bodyType = FormatLookup.resolveBodyTypeByName(node.path("bodyType").asText("NONE"));
        String rawBody = node.path("rawBody").asText("");
        List<KeyValuePair> formFields = readNativePairs(node.path("formFields"));
        AuthConfig auth = readNativeAuth(node.path("auth"));

        HttpRequestData req = new HttpRequestData(
                method, url, params, headers, bodyType, rawBody, formFields,
                HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                true
        );
        return new ImportedRequest(name, req, auth);
    }

    private static List<KeyValuePair> readNativePairs(JsonNode arr) {
        List<KeyValuePair> out = new ArrayList<>();
        for (JsonNode item : arr) {
            out.add(new KeyValuePair(
                    item.path("enabled").asBoolean(true),
                    item.path("key").asText(""),
                    item.path("value").asText("")
            ));
        }
        return out;
    }

    private static AuthConfig readNativeAuth(JsonNode node) {
        if (node == null || !node.isObject()) {
            return AuthConfig.none();
        }
        AuthType type;
        try {
            type = AuthType.valueOf(node.path("type").asText("NONE"));
        } catch (IllegalArgumentException ex) {
            type = AuthType.NONE;
        }
        return new AuthConfig(
                type,
                node.path("apiKeyName").asText(""),
                node.path("apiKeyValue").asText(""),
                node.path("apiKeyIn").asText(AuthConfig.IN_HEADER),
                node.path("basicUsername").asText(""),
                node.path("basicPassword").asText(""),
                node.path("bearerToken").asText(""),
                node.path("oauthAuthUrl").asText(""),
                node.path("oauthTokenUrl").asText(""),
                node.path("oauthClientId").asText(""),
                node.path("oauthClientSecret").asText(""),
                node.path("oauthScope").asText(""),
                node.path("oauthRedirectUri").asText(AuthConfig.DEFAULT_REDIRECT_URI),
                node.path("oauthAccessToken").asText("")
        );
    }

    private static ObjectNode writeNativeFolder(ImportedFolder folder, boolean sanitize) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("name", folder.name());
        ArrayNode subs = node.putArray("folders");
        for (ImportedFolder sf : folder.subFolders()) {
            subs.add(writeNativeFolder(sf, sanitize));
        }
        ArrayNode reqs = node.putArray("requests");
        for (ImportedRequest r : folder.requests()) {
            reqs.add(writeNativeRequest(r, sanitize));
        }
        return node;
    }

    private static ObjectNode writeNativeRequest(ImportedRequest reqItem, boolean sanitize) {
        HttpRequestData req = sanitize ? ReportSanitizer.sanitizeRequest(reqItem.request()) : reqItem.request();
        AuthConfig auth = sanitize ? ReportSanitizer.sanitizeAuth(reqItem.auth()) : reqItem.auth();

        ObjectNode node = MAPPER.createObjectNode();
        node.put("name", reqItem.name());
        node.put("method", req.method().name());
        node.put("url", req.url());
        writeNativePairs(node.putArray("queryParams"), req.queryParams());
        writeNativePairs(node.putArray("headers"), req.headers());
        node.put("bodyType", req.bodyType().name());
        node.put("rawBody", req.rawBody());
        writeNativePairs(node.putArray("formFields"), req.formFields());
        writeNativeAuth(node.putObject("auth"), auth);
        return node;
    }

    private static void writeNativePairs(ArrayNode arr, List<KeyValuePair> pairs) {
        for (KeyValuePair p : pairs) {
            ObjectNode item = arr.addObject();
            item.put("enabled", p.enabled());
            item.put("key", p.key());
            item.put("value", p.value());
        }
    }

    private static void writeNativeAuth(ObjectNode node, AuthConfig auth) {
        AuthConfig a = auth == null ? AuthConfig.none() : auth;
        node.put("type", a.type().name());
        node.put("apiKeyName", a.apiKeyName());
        node.put("apiKeyValue", a.apiKeyValue());
        node.put("apiKeyIn", a.apiKeyIn());
        node.put("basicUsername", a.basicUsername());
        node.put("basicPassword", a.basicPassword());
        node.put("bearerToken", a.bearerToken());
        node.put("oauthAuthUrl", a.oauthAuthUrl());
        node.put("oauthTokenUrl", a.oauthTokenUrl());
        node.put("oauthClientId", a.oauthClientId());
        node.put("oauthClientSecret", a.oauthClientSecret());
        node.put("oauthScope", a.oauthScope());
        node.put("oauthRedirectUri", a.oauthRedirectUri());
        node.put("oauthAccessToken", a.oauthAccessToken());
    }

    // ---- Postman v2.1 parser/writer ----

    private static ImportReport parsePostmanV21(JsonNode root) {
        String name = root.path("info").path("name").asText("Postman Collection");
        String desc = readPostmanDescription(root.path("info").path("description"));
        List<String> warnings = new ArrayList<>();
        AuthConfig collectionAuth = readPostmanAuth(root.path("auth"), warnings);

        List<ImportedFolder> folders = new ArrayList<>();
        List<ImportedRequest> requests = new ArrayList<>();
        for (JsonNode item : root.path("item")) {
            readPostmanItem(item, collectionAuth, folders, requests, warnings);
        }
        if (root.has("event") && root.path("event").isArray() && !root.path("event").isEmpty()) {
            warnings.add("Collection pre-request/test scripts Postman dilewati (scripting di Fase 4).");
        }
        return new ImportReport(new ImportedCollection(name, desc, folders, requests),
                "Postman Collection v2.1", warnings);
    }

    private static void readPostmanItem(JsonNode item, AuthConfig inheritedAuth,
                                        List<ImportedFolder> foldersOut, List<ImportedRequest> requestsOut,
                                        List<String> warnings) {
        String name = item.path("name").asText("Item");
        if (item.has("item") && item.path("item").isArray()) {
            AuthConfig folderAuth = item.has("auth") ? readPostmanAuth(item.path("auth"), warnings) : inheritedAuth;
            List<ImportedFolder> subFolders = new ArrayList<>();
            List<ImportedRequest> subReqs = new ArrayList<>();
            for (JsonNode child : item.path("item")) {
                readPostmanItem(child, folderAuth, subFolders, subReqs, warnings);
            }
            foldersOut.add(new ImportedFolder(name, subFolders, subReqs));
            return;
        }
        if (item.has("request")) {
            JsonNode reqNode = item.path("request");
            if (item.has("event") && !item.path("event").isEmpty()) {
                warnings.add("Script Postman pada '" + name + "' dilewati.");
            }
            requestsOut.add(readPostmanRequest(name, reqNode, inheritedAuth, warnings));
        }
    }

    private static ImportedRequest readPostmanRequest(String name, JsonNode reqNode,
                                                      AuthConfig inheritedAuth, List<String> warnings) {
        if (reqNode.isTextual()) {
            HttpRequestData simple = new HttpRequestData(
                    HttpMethod.GET, reqNode.asText(""), List.of(), List.of(),
                    BodyType.NONE, "", List.of(),
                    HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                    HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                    true
            );
            return new ImportedRequest(name, simple, inheritedAuth);
        }

        HttpMethod method = FormatLookup.resolveMethod(reqNode.path("method").asText("GET"));

        String urlStr;
        List<KeyValuePair> queryParams = new ArrayList<>();
        JsonNode urlNode = reqNode.path("url");
        if (urlNode.isTextual()) {
            urlStr = urlNode.asText("");
        } else {
            String raw = urlNode.path("raw").asText("");
            int qIdx = raw.indexOf('?');
            urlStr = qIdx >= 0 ? raw.substring(0, qIdx) : raw;
            for (JsonNode q : urlNode.path("query")) {
                queryParams.add(new KeyValuePair(
                        !q.path("disabled").asBoolean(false),
                        q.path("key").asText(""),
                        q.path("value").asText("")
                ));
            }
        }

        List<KeyValuePair> headers = new ArrayList<>();
        for (JsonNode h : reqNode.path("header")) {
            headers.add(new KeyValuePair(
                    !h.path("disabled").asBoolean(false),
                    h.path("key").asText(""),
                    h.path("value").asText("")
            ));
        }

        BodyType bodyType = BodyType.NONE;
        String rawBody = "";
        List<KeyValuePair> formFields = new ArrayList<>();
        JsonNode bodyNode = reqNode.path("body");
        if (bodyNode.isObject()) {
            String mode = bodyNode.path("mode").asText("none").toLowerCase(Locale.ROOT);
            switch (mode) {
                case "raw" -> {
                    rawBody = bodyNode.path("raw").asText("");
                    String lang = bodyNode.path("options").path("raw").path("language").asText("");
                    if ("json".equalsIgnoreCase(lang) || rawBody.trim().startsWith("{") || rawBody.trim().startsWith("[")) {
                        bodyType = BodyType.JSON;
                    } else if ("xml".equalsIgnoreCase(lang) || rawBody.trim().startsWith("<")) {
                        bodyType = BodyType.XML;
                    } else {
                        bodyType = FormatLookup.resolvePlainTextBodyType();
                    }
                }
                case "urlencoded" -> {
                    bodyType = BodyType.FORM_URLENCODED;
                    for (JsonNode f : bodyNode.path("urlencoded")) {
                        formFields.add(new KeyValuePair(
                                !f.path("disabled").asBoolean(false),
                                f.path("key").asText(""),
                                f.path("value").asText("")
                        ));
                    }
                }
                case "formdata" -> {
                    bodyType = BodyType.FORM_URLENCODED;
                    for (JsonNode f : bodyNode.path("formdata")) {
                        formFields.add(new KeyValuePair(
                                !f.path("disabled").asBoolean(false),
                                f.path("key").asText(""),
                                f.path("value").asText("")
                        ));
                    }
                    warnings.add("Body formdata pada '" + name + "' dikonversi ke form fields (upload file di Fase 3).");
                }
                default -> bodyType = BodyType.NONE;
            }
        }

        AuthConfig auth = reqNode.has("auth") ? readPostmanAuth(reqNode.path("auth"), warnings) : inheritedAuth;
        HttpRequestData reqData = new HttpRequestData(
                method, urlStr, queryParams, headers, bodyType, rawBody, formFields,
                HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                true
        );
        return new ImportedRequest(name, reqData, auth);
    }

    private static AuthConfig readPostmanAuth(JsonNode authNode, List<String> warnings) {
        if (authNode == null || !authNode.isObject()) {
            return AuthConfig.none();
        }
        String type = authNode.path("type").asText("noauth").toLowerCase(Locale.ROOT);
        return switch (type) {
            case "apikey" -> {
                String k = findPostmanKv(authNode.path("apikey"), "key");
                String v = findPostmanKv(authNode.path("apikey"), "value");
                String in = findPostmanKv(authNode.path("apikey"), "in");
                yield AuthConfig.apiKey(k, v, "query".equalsIgnoreCase(in) ? AuthConfig.IN_QUERY : AuthConfig.IN_HEADER);
            }
            case "basic" -> AuthConfig.basic(
                    findPostmanKv(authNode.path("basic"), "username"),
                    findPostmanKv(authNode.path("basic"), "password")
            );
            case "bearer" -> AuthConfig.bearer(findPostmanKv(authNode.path("bearer"), "token"));
            case "oauth2" -> {
                JsonNode arr = authNode.path("oauth2");
                yield new AuthConfig(
                        AuthType.OAUTH2_AUTH_CODE_PKCE,
                        "", "", AuthConfig.IN_HEADER, "", "", "",
                        findPostmanKv(arr, "authUrl"),
                        findPostmanKv(arr, "accessTokenUrl"),
                        findPostmanKv(arr, "clientId"),
                        findPostmanKv(arr, "clientSecret"),
                        findPostmanKv(arr, "scope"),
                        findPostmanKv(arr, "redirect_uri"),
                        findPostmanKv(arr, "accessToken")
                );
            }
            case "noauth" -> AuthConfig.none();
            default -> {
                warnings.add("Tipe auth Postman belum didukung penuh: " + type);
                yield AuthConfig.none();
            }
        };
    }

    private static String findPostmanKv(JsonNode arr, String targetKey) {
        for (JsonNode entry : arr) {
            if (targetKey.equals(entry.path("key").asText(""))) {
                return entry.path("value").asText("");
            }
        }
        return "";
    }

    private static String readPostmanDescription(JsonNode desc) {
        if (desc == null || desc.isMissingNode()) {
            return "";
        }
        return desc.isTextual() ? desc.asText("") : desc.path("content").asText("");
    }

    private static ObjectNode writePostmanFolder(ImportedFolder folder, boolean sanitize) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("name", folder.name());
        ArrayNode items = node.putArray("item");
        for (ImportedFolder sf : folder.subFolders()) {
            items.add(writePostmanFolder(sf, sanitize));
        }
        for (ImportedRequest r : folder.requests()) {
            items.add(writePostmanRequest(r, sanitize));
        }
        return node;
    }

    private static ObjectNode writePostmanRequest(ImportedRequest reqItem, boolean sanitize) {
        HttpRequestData req = sanitize ? ReportSanitizer.sanitizeRequest(reqItem.request()) : reqItem.request();
        AuthConfig auth = sanitize ? ReportSanitizer.sanitizeAuth(reqItem.auth()) : reqItem.auth();

        ObjectNode item = MAPPER.createObjectNode();
        item.put("name", reqItem.name());
        ObjectNode reqObj = item.putObject("request");
        reqObj.put("method", req.method().name());

        ArrayNode headers = reqObj.putArray("header");
        for (KeyValuePair h : req.headers()) {
            ObjectNode hn = headers.addObject();
            hn.put("key", h.key());
            hn.put("value", h.value());
            hn.put("disabled", !h.enabled());
        }

        ObjectNode urlObj = reqObj.putObject("url");
        urlObj.put("raw", req.url());
        ArrayNode queryArr = urlObj.putArray("query");
        for (KeyValuePair p : req.queryParams()) {
            ObjectNode qn = queryArr.addObject();
            qn.put("key", p.key());
            qn.put("value", p.value());
            qn.put("disabled", !p.enabled());
        }

        if (req.bodyType() == BodyType.FORM_URLENCODED) {
            ObjectNode body = reqObj.putObject("body");
            body.put("mode", "urlencoded");
            ArrayNode arr = body.putArray("urlencoded");
            for (KeyValuePair f : req.formFields()) {
                ObjectNode fn = arr.addObject();
                fn.put("key", f.key());
                fn.put("value", f.value());
                fn.put("disabled", !f.enabled());
            }
        } else if (req.bodyType() != BodyType.NONE) {
            ObjectNode body = reqObj.putObject("body");
            body.put("mode", "raw");
            body.put("raw", req.rawBody());
            String lang = req.bodyType() == BodyType.JSON ? "json"
                    : (req.bodyType() == BodyType.XML ? "xml" : "text");
            body.putObject("options").putObject("raw").put("language", lang);
        }

        if (auth != null && auth.type() != AuthType.NONE) {
            ObjectNode authObj = reqObj.putObject("auth");
            switch (auth.type()) {
                case API_KEY -> {
                    authObj.put("type", "apikey");
                    ArrayNode a = authObj.putArray("apikey");
                    addPostmanKv(a, "key", auth.apiKeyName());
                    addPostmanKv(a, "value", auth.apiKeyValue());
                    addPostmanKv(a, "in", auth.apiKeyIn().toLowerCase(Locale.ROOT));
                }
                case BASIC -> {
                    authObj.put("type", "basic");
                    ArrayNode a = authObj.putArray("basic");
                    addPostmanKv(a, "username", auth.basicUsername());
                    addPostmanKv(a, "password", auth.basicPassword());
                }
                case BEARER -> {
                    authObj.put("type", "bearer");
                    addPostmanKv(authObj.putArray("bearer"), "token", auth.bearerToken());
                }
                case OAUTH2_CLIENT_CREDENTIALS, OAUTH2_AUTH_CODE_PKCE -> {
                    authObj.put("type", "oauth2");
                    ArrayNode a = authObj.putArray("oauth2");
                    addPostmanKv(a, "accessToken", auth.oauthAccessToken());
                    addPostmanKv(a, "authUrl", auth.oauthAuthUrl());
                    addPostmanKv(a, "accessTokenUrl", auth.oauthTokenUrl());
                    addPostmanKv(a, "clientId", auth.oauthClientId());
                    addPostmanKv(a, "clientSecret", auth.oauthClientSecret());
                    addPostmanKv(a, "scope", auth.oauthScope());
                }
                default -> {
                }
            }
        }
        return item;
    }

    private static void addPostmanKv(ArrayNode arr, String key, String value) {
        ObjectNode n = arr.addObject();
        n.put("key", key);
        n.put("value", value == null ? "" : value);
        n.put("type", "string");
    }
}