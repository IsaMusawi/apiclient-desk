package com.apiclient.stress;

import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

public record StressTestConfig(
        int virtualUsers,
        int durationSeconds,
        long totalRequests,
        int rampUpSeconds,
        int targetRps,
        LoadMode loadMode,
        boolean allowHardCapOverride,
        Set<String> stagingAllowlist
) {
    public enum LoadMode {
        CLOSED_LOOP,
        OPEN_LOOP
    }

    public static final int DEFAULT_MAX_VU_HARD_CAP = 500;
    public static final int DEFAULT_MAX_RPS_HARD_CAP = 2000;

    public StressTestConfig {
        int maxVu = allowHardCapOverride ? 5000 : DEFAULT_MAX_VU_HARD_CAP;
        int maxRps = allowHardCapOverride ? 20000 : DEFAULT_MAX_RPS_HARD_CAP;
        virtualUsers = Math.max(1, Math.min(virtualUsers, maxVu));
        durationSeconds = Math.max(0, durationSeconds);
        totalRequests = Math.max(0L, totalRequests);
        rampUpSeconds = Math.max(0, rampUpSeconds);
        targetRps = Math.max(0, Math.min(targetRps, maxRps));
        loadMode = loadMode == null ? LoadMode.CLOSED_LOOP : loadMode;
        stagingAllowlist = stagingAllowlist == null ? Set.of() : Set.copyOf(stagingAllowlist);
    }

    public static boolean isLocalOrAllowedTarget(String url, Set<String> allowlist) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return false;
            }
            String lower = host.toLowerCase(Locale.ROOT);
            if ("localhost".equals(lower) || "127.0.0.1".equals(lower) || "::1".equals(lower) || "[::1]".equals(lower)) {
                return true;
            }
            if (allowlist != null && allowlist.contains(lower)) {
                return true;
            }
            InetAddress addr = InetAddress.getByName(host);
            return addr.isLoopbackAddress();
        } catch (Exception ignored) {
            return false;
        }
    }
}