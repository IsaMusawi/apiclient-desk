package com.apiclient.security;

import com.apiclient.core.BodyType;
import com.apiclient.core.CoreRequestEngine;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.core.KeyValuePair;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;

public class OAuth2Client {

    private final CoreRequestEngine engine;
    private final ObjectMapper mapper = new ObjectMapper();
    private final SecureRandom random = new SecureRandom();

    public OAuth2Client(CoreRequestEngine engine) {
        this.engine = engine;
    }

    public OAuthTokenResult fetchClientCredentials(AuthConfig auth) throws IOException {
        if (auth.oauthTokenUrl().isBlank()) {
            throw new IOException("Token URL wajib diisi.");
        }
        List<KeyValuePair> form = new ArrayList<>();
        form.add(new KeyValuePair(true, "grant_type", "client_credentials"));
        if (!auth.oauthClientId().isBlank()) {
            form.add(new KeyValuePair(true, "client_id", auth.oauthClientId()));
        }
        if (!auth.oauthClientSecret().isBlank()) {
            form.add(new KeyValuePair(true, "client_secret", auth.oauthClientSecret()));
        }
        if (!auth.oauthScope().isBlank()) {
            form.add(new KeyValuePair(true, "scope", auth.oauthScope()));
        }
        return postTokenForm(auth.oauthTokenUrl(), form);
    }

    public OAuthTokenResult fetchAuthCodePkce(AuthConfig auth, Consumer<String> statusListener, int timeoutSeconds)
            throws IOException {
        if (auth.oauthAuthUrl().isBlank() || auth.oauthTokenUrl().isBlank() || auth.oauthClientId().isBlank()) {
            throw new IOException("Auth URL, Token URL, dan Client ID wajib diisi untuk Auth Code + PKCE.");
        }

        URI configuredRedirect = URI.create(auth.oauthRedirectUri());
        int requestedPort = configuredRedirect.getPort() > 0 ? configuredRedirect.getPort() : 0;
        String callbackPath = (configuredRedirect.getPath() == null || configuredRedirect.getPath().isBlank())
                ? "/callback" : configuredRedirect.getPath();

        String verifier = randomBase64Url(32);
        String challenge = sha256Base64Url(verifier);
        String state = randomBase64Url(16);

        try (ServerSocket server = new ServerSocket(requestedPort, 2, InetAddress.getLoopbackAddress())) {
            int actualPort = server.getLocalPort();
            String redirectUri = "http://127.0.0.1:" + actualPort + callbackPath;

            String sep = auth.oauthAuthUrl().contains("?") ? "&" : "?";
            StringBuilder authorizeUrl = new StringBuilder(auth.oauthAuthUrl())
                    .append(sep).append("response_type=code")
                    .append("&client_id=").append(enc(auth.oauthClientId()))
                    .append("&redirect_uri=").append(enc(redirectUri))
                    .append("&state=").append(enc(state))
                    .append("&code_challenge=").append(enc(challenge))
                    .append("&code_challenge_method=S256");
            if (!auth.oauthScope().isBlank()) {
                authorizeUrl.append("&scope=").append(enc(auth.oauthScope()));
            }

            if (statusListener != null) {
                statusListener.accept("Menunggu callback di " + redirectUri);
            }
            openBrowser(authorizeUrl.toString(), statusListener);

            String code = waitForAuthCode(server, callbackPath, state, timeoutSeconds);

            List<KeyValuePair> form = new ArrayList<>();
            form.add(new KeyValuePair(true, "grant_type", "authorization_code"));
            form.add(new KeyValuePair(true, "code", code));
            form.add(new KeyValuePair(true, "redirect_uri", redirectUri));
            form.add(new KeyValuePair(true, "client_id", auth.oauthClientId()));
            form.add(new KeyValuePair(true, "code_verifier", verifier));
            if (!auth.oauthClientSecret().isBlank()) {
                form.add(new KeyValuePair(true, "client_secret", auth.oauthClientSecret()));
            }
            return postTokenForm(auth.oauthTokenUrl(), form);
        }
    }

    private String waitForAuthCode(ServerSocket server, String callbackPath, String expectedState, int timeoutSeconds)
            throws IOException {
        long deadline = System.currentTimeMillis() + Math.max(15, timeoutSeconds) * 1000L;
        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                throw new IOException("Timeout menunggu callback OAuth 2.0 dari browser.");
            }
            server.setSoTimeout((int) Math.min(remaining, 15_000L));
            Socket socket;
            try {
                socket = server.accept();
            } catch (SocketTimeoutException ignored) {
                continue;
            }
            try (Socket client = socket) {
                client.setSoTimeout(5000);
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                String requestLine = reader.readLine();
                if (requestLine == null || requestLine.isBlank()) {
                    continue;
                }
                // Consume headers
                String headerLine;
                while ((headerLine = reader.readLine()) != null && !headerLine.isEmpty()) {
                    // skip
                }
                String[] parts = requestLine.split(" ");
                if (parts.length < 2) {
                    writeHttp(client.getOutputStream(), "400 Bad Request", "Permintaan tidak valid.");
                    continue;
                }
                URI uri = URI.create("http://127.0.0.1" + parts[1]);
                if (!callbackPath.equals(uri.getPath())) {
                    writeHttp(client.getOutputStream(), "404 Not Found", "Halaman tidak ditemukan.");
                    continue;
                }

                String query = uri.getRawQuery() == null ? "" : uri.getRawQuery();
                String code = findQueryParam(query, "code");
                String receivedState = findQueryParam(query, "state");
                String error = findQueryParam(query, "error");
                String errorDesc = findQueryParam(query, "error_description");

                if (error != null && !error.isBlank()) {
                    writeHttp(client.getOutputStream(), "400 Bad Request",
                            "OAuth gagal: " + error + (errorDesc != null ? " - " + errorDesc : ""));
                    throw new IOException("OAuth ditolak: " + error + (errorDesc != null ? " (" + errorDesc + ")" : ""));
                }
                if (receivedState == null || !MessageDigest.isEqual(
                        expectedState.getBytes(StandardCharsets.UTF_8),
                        receivedState.getBytes(StandardCharsets.UTF_8))) {
                    writeHttp(client.getOutputStream(), "400 Bad Request", "State CSRF tidak cocok.");
                    throw new IOException("Validasi state OAuth 2.0 gagal.");
                }
                if (code == null || code.isBlank()) {
                    writeHttp(client.getOutputStream(), "400 Bad Request", "Parameter code tidak ditemukan.");
                    throw new IOException("Parameter authorization code tidak ditemukan.");
                }
                writeHttp(client.getOutputStream(), "200 OK",
                        "Login OAuth 2.0 berhasil. Silakan kembali ke APIClient dan tutup tab ini.");
                return code;
            }
        }
    }

    private OAuthTokenResult postTokenForm(String tokenUrl, List<KeyValuePair> form) throws IOException {
        List<KeyValuePair> headers = List.of(
                new KeyValuePair(true, "Accept", "application/json"),
                new KeyValuePair(true, "Content-Type", "application/x-www-form-urlencoded")
        );
        HttpRequestData req = new HttpRequestData(
                HttpMethod.POST,
                tokenUrl,
                List.of(),
                headers,
                BodyType.FORM_URLENCODED,
                "",
                form,
                HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                true
        );

        CoreRequestEngine.RequestExecution exec;
        try {
            exec = engine.prepare(req);
        } catch (URISyntaxException e) {
            throw new IOException("Gagal Eksekusi Request.");
        }
        HttpResponseData res = exec.execute();

        JsonNode json;
        try {
            json = mapper.readTree(res.body());
        } catch (Exception ex) {
            throw new IOException("Respons token bukan JSON valid (HTTP " + res.statusCode() + "): "
                    + res.body(), ex);
        }

        if (res.statusCode() < 200 || res.statusCode() >= 300 || json.hasNonNull("error")) {
            String err = json.path("error").asText("HTTP " + res.statusCode());
            String desc = json.path("error_description").asText(res.body());
            throw new IOException("Gagal mengambil token: " + err + (desc.isBlank() ? "" : " - " + desc));
        }

        String accessToken = json.path("access_token").asText("");
        if (accessToken.isBlank()) {
            throw new IOException("Field access_token tidak ditemukan di respons server OAuth.");
        }
        String refreshToken = json.path("refresh_token").asText("");
        String tokenType = json.path("token_type").asText("Bearer");
        long expiresIn = json.path("expires_in").asLong(0L);
        return new OAuthTokenResult(accessToken, refreshToken, tokenType, expiresIn);
    }

    private void openBrowser(String url, Consumer<String> statusListener) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception ignored) {
        }
        if (statusListener != null) {
            statusListener.accept("Buka URL ini secara manual di browser: " + url);
        }
    }

    private static void writeHttp(OutputStream out, String status, String message) throws IOException {
        String safeMsg = message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        String html = "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><title>APIClient OAuth</title></head>"
                + "<body style=\"font-family:sans-serif;padding:2rem\"><h2>" + safeMsg + "</h2></body></html>";
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: text/html; charset=UTF-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private static String findQueryParam(String query, String target) {
        if (query == null || query.isEmpty()) {
            return null;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String k = eq >= 0 ? pair.substring(0, eq) : pair;
            if (URLDecoder.decode(k, StandardCharsets.UTF_8).equals(target)) {
                return eq >= 0 ? URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8) : "";
            }
        }
        return null;
    }

    private String randomBase64Url(int byteCount) {
        byte[] bytes = new byte[byteCount];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256Base64Url(String input) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException("SHA-256 tidak tersedia", ex);
        }
    }

    private static String enc(String val) {
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
    }

    public record OAuthTokenResult(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresInSeconds
    ) {
    }
}