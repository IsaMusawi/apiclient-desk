package com.apiclient.stress;

import com.apiclient.core.HttpRequestData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.security.ReportSanitizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public final class StressReportExporter {

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private StressReportExporter() {
    }

    public static String toCsv(
            HttpRequestData request,
            StressTestConfig config,
            MetricsSnapshot summary,
            List<MetricsSnapshot> timeSeries,
            ReportSanitizer sanitizer
    ) {
        ReportSanitizer safe = sanitizer == null ? new ReportSanitizer() : sanitizer;
        String safeUrl = safe.sanitizeUrl(request.url());

        StringBuilder sb = new StringBuilder();
        sb.append("# APIClient Stress Test Report (Sanitized)\n");
        sb.append("# Method,").append(csvEscape(request.method().name())).append('\n');
        sb.append("# URL,").append(csvEscape(safeUrl)).append('\n');
        sb.append("# VirtualUsers,").append(config.virtualUsers()).append('\n');
        sb.append("# LoadMode,").append(config.loadMode().name()).append('\n');
        sb.append("# TargetRPS,").append(config.targetRps()).append('\n');
        sb.append("# RampUpSeconds,").append(config.rampUpSeconds()).append('\n');
        sb.append("# TotalRequests,").append(summary.totalRequests()).append('\n');
        sb.append("# SuccessCount,").append(summary.successCount()).append('\n');
        sb.append("# ErrorCount,").append(summary.errorCount()).append('\n');
        sb.append("# ErrorRatePercent,").append(String.format(Locale.US, "%.2f", summary.errorRatePercent())).append('\n');
        sb.append("# AvgRPS,").append(String.format(Locale.US, "%.2f", summary.averageRps())).append('\n');
        sb.append("# MinMs,").append(String.format(Locale.US, "%.2f", summary.minMs())).append('\n');
        sb.append("# AvgMs,").append(String.format(Locale.US, "%.2f", summary.avgMs())).append('\n');
        sb.append("# MaxMs,").append(String.format(Locale.US, "%.2f", summary.maxMs())).append('\n');
        sb.append("# P50Ms,").append(String.format(Locale.US, "%.2f", summary.p50Ms())).append('\n');
        sb.append("# P95Ms,").append(String.format(Locale.US, "%.2f", summary.p95Ms())).append('\n');
        sb.append("# P99Ms,").append(String.format(Locale.US, "%.2f", summary.p99Ms())).append('\n');
        sb.append("# Status2xx,").append(summary.status2xx()).append('\n');
        sb.append("# Status3xx,").append(summary.status3xx()).append('\n');
        sb.append("# Status4xx,").append(summary.status4xx()).append('\n');
        sb.append("# Status5xx,").append(summary.status5xx()).append('\n');
        sb.append("# NetworkErrors,").append(summary.networkErrors()).append('\n');
        sb.append("# TotalBytes,").append(summary.totalBytes()).append("\n\n");

        sb.append("timestampMs,elapsedSeconds,activeVu,totalRequests,currentRps,errorRatePercent,avgMs,p50Ms,p95Ms,p99Ms,status2xx,status3xx,status4xx,status5xx,networkErrors\n");
        if (timeSeries != null) {
            for (MetricsSnapshot s : timeSeries) {
                sb.append(s.timestampMillis()).append(',')
                        .append(String.format(Locale.US, "%.2f", s.elapsedSeconds())).append(',')
                        .append(s.activeVirtualUsers()).append(',')
                        .append(s.totalRequests()).append(',')
                        .append(String.format(Locale.US, "%.2f", s.currentRps())).append(',')
                        .append(String.format(Locale.US, "%.2f", s.errorRatePercent())).append(',')
                        .append(String.format(Locale.US, "%.2f", s.avgMs())).append(',')
                        .append(String.format(Locale.US, "%.2f", s.p50Ms())).append(',')
                        .append(String.format(Locale.US, "%.2f", s.p95Ms())).append(',')
                        .append(String.format(Locale.US, "%.2f", s.p99Ms())).append(',')
                        .append(s.status2xx()).append(',')
                        .append(s.status3xx()).append(',')
                        .append(s.status4xx()).append(',')
                        .append(s.status5xx()).append(',')
                        .append(s.networkErrors()).append('\n');
            }
        }
        return sb.toString();
    }

    public static String toJson(
            HttpRequestData request,
            StressTestConfig config,
            MetricsSnapshot summary,
            List<MetricsSnapshot> timeSeries,
            ReportSanitizer sanitizer
    ) throws IOException {
        ReportSanitizer safe = sanitizer == null ? new ReportSanitizer() : sanitizer;

        ObjectNode root = MAPPER.createObjectNode();
        ObjectNode reqNode = root.putObject("request");
        reqNode.put("method", request.method().name());
        reqNode.put("url", safe.sanitizeUrl(request.url()));

        ArrayNode headersArr = reqNode.putArray("headers");
        for (KeyValuePair h : safe.sanitizeHeaders(request.headers())) {
            ObjectNode hn = headersArr.addObject();
            hn.put("enabled", h.enabled());
            hn.put("key", h.key());
            hn.put("value", h.value());
        }

        ObjectNode cfgNode = root.putObject("config");
        cfgNode.put("virtualUsers", config.virtualUsers());
        cfgNode.put("durationSeconds", config.durationSeconds());
        cfgNode.put("totalRequests", config.totalRequests());
        cfgNode.put("rampUpSeconds", config.rampUpSeconds());
        cfgNode.put("targetRps", config.targetRps());
        cfgNode.put("loadMode", config.loadMode().name());

        ObjectNode sumNode = root.putObject("summary");
        writeSnapshot(sumNode, summary);

        ArrayNode tsArr = root.putArray("timeSeries");
        if (timeSeries != null) {
            for (MetricsSnapshot s : timeSeries) {
                writeSnapshot(tsArr.addObject(), s);
            }
        }
        return MAPPER.writeValueAsString(root);
    }

    public static void writeToFile(Path file, String content) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static void writeSnapshot(ObjectNode node, MetricsSnapshot s) {
        node.put("timestampMillis", s.timestampMillis());
        node.put("elapsedSeconds", round2(s.elapsedSeconds()));
        node.put("activeVirtualUsers", s.activeVirtualUsers());
        node.put("totalRequests", s.totalRequests());
        node.put("successCount", s.successCount());
        node.put("errorCount", s.errorCount());
        node.put("currentRps", round2(s.currentRps()));
        node.put("averageRps", round2(s.averageRps()));
        node.put("errorRatePercent", round2(s.errorRatePercent()));
        node.put("minMs", round2(s.minMs()));
        node.put("avgMs", round2(s.avgMs()));
        node.put("maxMs", round2(s.maxMs()));
        node.put("p50Ms", round2(s.p50Ms()));
        node.put("p95Ms", round2(s.p95Ms()));
        node.put("p99Ms", round2(s.p99Ms()));
        node.put("status2xx", s.status2xx());
        node.put("status3xx", s.status3xx());
        node.put("status4xx", s.status4xx());
        node.put("status5xx", s.status5xx());
        node.put("networkErrors", s.networkErrors());
        node.put("totalBytes", s.totalBytes());
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String csvEscape(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}