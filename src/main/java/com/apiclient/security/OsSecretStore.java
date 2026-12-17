package com.apiclient.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class OsSecretStore implements SecretStore {

    private static final Logger log = LoggerFactory.getLogger(OsSecretStore.class);
    private static final String SERVICE_NAME = "com.apiclient.desktop";

    private final SecretStore delegate;

    public OsSecretStore(Path workspaceDir) {
        this.delegate = selectBackend(workspaceDir);
        log.info("SecretStore backend aktif: {} (OS-backed: {})",
                delegate.backendName(), delegate.isOsBacked());
    }

    private SecretStore selectBackend(Path workspaceDir) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            try {
                // Smoke check DPAPI tersedia
                byte[] probe = Crypt32Util.cryptProtectData(
                        "ok".getBytes(StandardCharsets.UTF_8),
                        WinCrypt.CRYPTPROTECT_UI_FORBIDDEN
                );
                Crypt32Util.cryptUnprotectData(probe, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN);
                return new WindowsDpapiStore(workspaceDir.resolve("secrets.dpapi.json"));
            } catch (Throwable ex) {
                log.warn("Windows DPAPI tidak tersedia, beralih ke memory store sesi ini: {}", ex.getMessage());
            }
        } else if (os.contains("mac")) {
            if (isCommandAvailable("security", "-h")) {
                return new MacKeychainStore();
            }
        } else {
            if (isCommandAvailable("secret-tool", "--help")) {
                return new LinuxSecretToolStore();
            }
        }
        log.warn("OS Keyring tidak ditemukan. Secret hanya disimpan sementara di memori selama aplikasi berjalan.");
        return new InMemorySecretStore();
    }

    private static boolean isCommandAvailable(String cmd, String arg) {
        try {
            Process p = new ProcessBuilder(cmd, arg)
                    .redirectErrorStream(true)
                    .start();
            boolean finished = p.waitFor(3, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return false;
            }
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    @Override
    public void put(String key, String secret) throws IOException {
        if (key == null || key.isBlank()) {
            return;
        }
        if (secret == null || secret.isEmpty()) {
            delete(key);
            return;
        }
        delegate.put(key, secret);
    }

    @Override
    public String get(String key) throws IOException {
        if (key == null || key.isBlank()) {
            return null;
        }
        return delegate.get(key);
    }

    @Override
    public void delete(String key) throws IOException {
        if (key == null || key.isBlank()) {
            return;
        }
        delegate.delete(key);
    }

    @Override
    public String backendName() {
        return delegate.backendName();
    }

    @Override
    public boolean isOsBacked() {
        return delegate.isOsBacked();
    }

    private static final class WindowsDpapiStore implements SecretStore {
        private final Path storeFile;
        private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

        WindowsDpapiStore(Path storeFile) {
            this.storeFile = storeFile;
        }

        @Override
        public synchronized void put(String key, String secret) throws IOException {
            ObjectNode root = readRoot();
            byte[] encrypted = Crypt32Util.cryptProtectData(
                    secret.getBytes(StandardCharsets.UTF_8),
                    WinCrypt.CRYPTPROTECT_UI_FORBIDDEN
            );
            root.put(key, Base64.getEncoder().encodeToString(encrypted));
            writeRoot(root);
        }

        @Override
        public synchronized String get(String key) throws IOException {
            ObjectNode root = readRoot();
            JsonNode node = root.get(key);
            if (node == null || !node.isTextual() || node.asText().isEmpty()) {
                return null;
            }
            try {
                byte[] encrypted = Base64.getDecoder().decode(node.asText());
                byte[] decrypted = Crypt32Util.cryptUnprotectData(encrypted, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN);
                return new String(decrypted, StandardCharsets.UTF_8);
            } catch (RuntimeException ex) {
                throw new IOException("Gagal mendekripsi secret dengan Windows DPAPI untuk key: " + key, ex);
            }
        }

        @Override
        public synchronized void delete(String key) throws IOException {
            if (!Files.exists(storeFile)) {
                return;
            }
            ObjectNode root = readRoot();
            if (root.remove(key) != null) {
                writeRoot(root);
            }
        }

        @Override
        public String backendName() {
            return "Windows DPAPI";
        }

        @Override
        public boolean isOsBacked() {
            return true;
        }

        private ObjectNode readRoot() throws IOException {
            if (!Files.exists(storeFile)) {
                return mapper.createObjectNode();
            }
            JsonNode node = mapper.readTree(storeFile.toFile());
            if (node instanceof ObjectNode obj) {
                return obj;
            }
            return mapper.createObjectNode();
        }

        private void writeRoot(ObjectNode root) throws IOException {
            Path parent = storeFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = Files.createTempFile(parent, "secrets-", ".tmp");
            try {
                mapper.writeValue(tmp.toFile(), root);
                try {
                    Files.move(tmp, storeFile,
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(tmp, storeFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
    }

    private static final class MacKeychainStore implements SecretStore {

        @Override
        public void put(String key, String secret) throws IOException {
            String escapedService = escapeMacArg(SERVICE_NAME);
            String escapedAccount = escapeMacArg(key);
            String escapedSecret = escapeMacArg(secret);
            String cmd = "add-generic-password -U -s \"" + escapedService
                    + "\" -a \"" + escapedAccount + "\" -w \"" + escapedSecret + "\"\n";
            runWithStdin(new String[]{"security", "-i"}, cmd, "Gagal menyimpan secret ke macOS Keychain");
        }

        @Override
        public String get(String key) throws IOException {
            Process p = new ProcessBuilder("security", "find-generic-password",
                    "-s", SERVICE_NAME, "-a", key, "-w").start();
            try {
                String out = readAll(p.getInputStream());
                boolean done = p.waitFor(5, TimeUnit.SECONDS);
                if (!done) {
                    p.destroyForcibly();
                    throw new IOException("Timeout membaca macOS Keychain");
                }
                if (p.exitValue() != 0) {
                    return null;
                }
                return out.stripTrailing();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException("Operasi macOS Keychain terganggu", ex);
            }
        }

        @Override
        public void delete(String key) throws IOException {
            Process p = new ProcessBuilder("security", "delete-generic-password",
                    "-s", SERVICE_NAME, "-a", key).start();
            try {
                p.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public String backendName() {
            return "macOS Keychain";
        }

        @Override
        public boolean isOsBacked() {
            return true;
        }

        private static String escapeMacArg(String val) {
            return val.replace("\\", "\\\\").replace("\"", "\\\"");
        }
    }

    private static final class LinuxSecretToolStore implements SecretStore {

        @Override
        public void put(String key, String secret) throws IOException {
            runWithStdin(new String[]{
                    "secret-tool", "store",
                    "--label=APIClient " + key,
                    "service", SERVICE_NAME,
                    "account", key
            }, secret, "Gagal menyimpan secret ke Linux libsecret");
        }

        @Override
        public String get(String key) throws IOException {
            Process p = new ProcessBuilder(
                    "secret-tool", "lookup",
                    "service", SERVICE_NAME,
                    "account", key
            ).start();
            try {
                String out = readAll(p.getInputStream());
                boolean done = p.waitFor(5, TimeUnit.SECONDS);
                if (!done) {
                    p.destroyForcibly();
                    throw new IOException("Timeout membaca Linux secret-tool");
                }
                if (p.exitValue() != 0) {
                    return null;
                }
                return out.stripTrailing();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException("Operasi secret-tool terganggu", ex);
            }
        }

        @Override
        public void delete(String key) throws IOException {
            Process p = new ProcessBuilder(
                    "secret-tool", "clear",
                    "service", SERVICE_NAME,
                    "account", key
            ).start();
            try {
                p.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public String backendName() {
            return "Linux Secret Service (secret-tool)";
        }

        @Override
        public boolean isOsBacked() {
            return true;
        }
    }

    private static final class InMemorySecretStore implements SecretStore {
        private final ConcurrentHashMap<String, String> memory = new ConcurrentHashMap<>();

        @Override
        public void put(String key, String secret) {
            memory.put(key, secret);
        }

        @Override
        public String get(String key) {
            return memory.get(key);
        }

        @Override
        public void delete(String key) {
            memory.remove(key);
        }

        @Override
        public String backendName() {
            return "Session Memory (Non-persistent)";
        }

        @Override
        public boolean isOsBacked() {
            return false;
        }
    }

    private static void runWithStdin(String[] command, String stdinData, String errorMsg) throws IOException {
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (OutputStream out = p.getOutputStream()) {
            out.write(stdinData.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        try {
            boolean done = p.waitFor(5, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                throw new IOException(errorMsg + " (timeout)");
            }
            if (p.exitValue() != 0) {
                throw new IOException(errorMsg + " (exit code " + p.exitValue() + ")");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(errorMsg + " (interrupted)", ex);
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        int n;
        while ((n = in.read(chunk)) >= 0) {
            buf.write(chunk, 0, n);
        }
        return buf.toString(StandardCharsets.UTF_8);
    }
}