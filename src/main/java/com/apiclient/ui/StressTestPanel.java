package com.apiclient.ui;

import com.apiclient.core.HttpRequestData;
import com.apiclient.security.ReportSanitizer;
import com.apiclient.stress.MetricsSnapshot;
import com.apiclient.stress.StressReportExporter;
import com.apiclient.stress.StressTestConfig;
import com.apiclient.stress.StressTestOrchestrator;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class StressTestPanel extends JPanel {

    @FunctionalInterface
    public interface RequestSupplier {
        HttpRequestData get();
    }

    @FunctionalInterface
    public interface TargetListSupplier {
        List<TargetOption> list();
    }

    @FunctionalInterface
    public interface RunnerFactory {
        StressTestOrchestrator.RequestRunner create(HttpRequestData request);
    }

    public record TargetOption(String label, RequestSupplier supplier) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final TargetListSupplier targetListSupplier;
    private final RunnerFactory runnerFactory;
    private final StressTestOrchestrator orchestrator = new StressTestOrchestrator();
    private final ReportSanitizer sanitizer = new ReportSanitizer();

    private final List<MetricsSnapshot> timeSeries = new ArrayList<>();
    private HttpRequestData lastRunRequest;
    private StressTestConfig lastRunConfig;
    private MetricsSnapshot lastSnapshot;

    // Target Picker
    private final JComboBox<TargetOption> targetBox = new JComboBox<>();
    private final JButton refreshTargetsButton = new JButton("Refresh Tab");

    // Config Controls
    private final JSpinner vuSpinner = new JSpinner(new SpinnerNumberModel(10, 1, 5000, 1));
    private final JSpinner durationSpinner = new JSpinner(new SpinnerNumberModel(30, 0, 3600, 5));
    private final JSpinner totalReqSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 1_000_000, 100));
    private final JSpinner rampUpSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 600, 1));
    private final JSpinner rpsSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 20000, 10));
    private final JComboBox<StressTestConfig.LoadMode> modeBox =
            new JComboBox<>(StressTestConfig.LoadMode.values());
    private final JCheckBox overrideCapCheck = new JCheckBox("Override hard cap");

    // Action Buttons
    private final JButton startButton = new JButton("Start Stress Test");
    private final JButton stopButton = new JButton("Emergency Stop");
    private final JButton exportCsvButton = new JButton("Export CSV");
    private final JButton exportJsonButton = new JButton("Export JSON");

    // Metric Cards
    private final JLabel rpsValueLabel = createCardValue("0.0");
    private final JLabel vuValueLabel = createCardValue("0");
    private final JLabel totalValueLabel = createCardValue("0");
    private final JLabel errorRateValueLabel = createCardValue("0.0%");
    private final JLabel p50ValueLabel = createCardValue("0.0 ms");
    private final JLabel p95ValueLabel = createCardValue("0.0 ms");
    private final JLabel p99ValueLabel = createCardValue("0.0 ms");
    private final JLabel statusDistLabel = new JLabel("2xx: 0  |  3xx: 0  |  4xx: 0  |  5xx: 0  |  Net Err: 0");
    private final JLabel footerLabel = new JLabel("Siap menjalankan uji beban.");

    private final LatencyChartCanvas chartCanvas = new LatencyChartCanvas();

    public StressTestPanel(TargetListSupplier targetListSupplier, int defaultIndex, RunnerFactory runnerFactory) {
        super(new BorderLayout(0, 8));
        this.targetListSupplier = targetListSupplier;
        this.runnerFactory = runnerFactory;

        setBorder(new EmptyBorder(10, 10, 8, 10));
        buildLayout();
        bindEvents();
        refreshTargets(defaultIndex);
    }

    private void buildLayout() {
        JPanel topPanel = new JPanel(new BorderLayout(0, 6));

        // Baris pilih target tab
        JPanel targetBar = new JPanel(new BorderLayout(8, 0));
        targetBar.setBorder(BorderFactory.createTitledBorder("Target Request (Tab Terbuka)"));
        targetBox.setPreferredSize(new Dimension(520, 28));
        targetBar.add(targetBox, BorderLayout.CENTER);
        targetBar.add(refreshTargetsButton, BorderLayout.EAST);

        // Panel konfigurasi beban
        JPanel configPanel = new JPanel(new BorderLayout(0, 6));
        configPanel.setBorder(BorderFactory.createTitledBorder("Konfigurasi Beban"));

        JPanel fields = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        fields.add(new JLabel("VU:"));
        fields.add(vuSpinner);
        fields.add(new JLabel("Durasi (detik):"));
        fields.add(durationSpinner);
        fields.add(new JLabel("Max Req (0=∞):"));
        fields.add(totalReqSpinner);
        fields.add(new JLabel("Ramp-up (d):"));
        fields.add(rampUpSpinner);
        fields.add(new JLabel("Target RPS (0=max):"));
        fields.add(rpsSpinner);
        fields.add(new JLabel("Mode:"));
        fields.add(modeBox);
        fields.add(overrideCapCheck);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        stopButton.setEnabled(false);
        stopButton.setForeground(new Color(225, 85, 85));
        exportCsvButton.setEnabled(false);
        exportJsonButton.setEnabled(false);

        actions.add(startButton);
        actions.add(stopButton);
        actions.add(exportCsvButton);
        actions.add(exportJsonButton);

        configPanel.add(fields, BorderLayout.NORTH);
        configPanel.add(actions, BorderLayout.SOUTH);

        topPanel.add(targetBar, BorderLayout.NORTH);
        topPanel.add(configPanel, BorderLayout.SOUTH);

        JPanel cards = new JPanel(new GridLayout(1, 7, 8, 0));
        cards.add(wrapCard("RPS Live", rpsValueLabel));
        cards.add(wrapCard("Active VU", vuValueLabel));
        cards.add(wrapCard("Total Req", totalValueLabel));
        cards.add(wrapCard("Error Rate", errorRateValueLabel));
        cards.add(wrapCard("p50 Latency", p50ValueLabel));
        cards.add(wrapCard("p95 Latency", p95ValueLabel));
        cards.add(wrapCard("p99 Latency", p99ValueLabel));

        JPanel center = new JPanel(new BorderLayout(0, 8));
        center.add(cards, BorderLayout.NORTH);
        center.add(chartCanvas, BorderLayout.CENTER);

        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(new EmptyBorder(4, 2, 0, 2));
        statusBar.add(statusDistLabel, BorderLayout.WEST);
        statusBar.add(footerLabel, BorderLayout.EAST);

        add(topPanel, BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        add(statusBar, BorderLayout.SOUTH);
    }

    private void bindEvents() {
        refreshTargetsButton.addActionListener(e -> refreshTargets(targetBox.getSelectedIndex()));
        startButton.addActionListener(e -> startTest());
        stopButton.addActionListener(e -> emergencyStop());
        exportCsvButton.addActionListener(e -> exportReport(true));
        exportJsonButton.addActionListener(e -> exportReport(false));
    }

    public void refreshTargets(int preferredIndex) {
        List<TargetOption> options = targetListSupplier.list();
        targetBox.removeAllItems();
        if (options == null || options.isEmpty()) {
            return;
        }
        for (TargetOption opt : options) {
            targetBox.addItem(opt);
        }
        int safeIdx = (preferredIndex >= 0 && preferredIndex < options.size()) ? preferredIndex : 0;
        targetBox.setSelectedIndex(safeIdx);
    }

    private void startTest() {
        TargetOption selected = (TargetOption) targetBox.getSelectedItem();
        if (selected == null || selected.supplier() == null) {
            JOptionPane.showMessageDialog(this, "Pilih tab request target terlebih dahulu.",
                    "Validasi", JOptionPane.WARNING_MESSAGE);
            return;
        }

        HttpRequestData req = selected.supplier().get();
        if (req == null || req.url() == null || req.url().isBlank()) {
            String trimmedUrl = req.url().trim();
            if (trimmedUrl.contains("{{") || trimmedUrl.contains("}}")) {
                JOptionPane.showMessageDialog(
                        this,
                        "URL masih mengandung variabel yang belum ter-resolve:\n" + trimmedUrl
                                + "\n\nPastikan Environment aktif sudah dipilih dan variabel tersebut terisi.",
                        "Validasi URL",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
            String lowerUrl = trimmedUrl.toLowerCase(Locale.ROOT);
            if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
                JOptionPane.showMessageDialog(
                        this,
                        "URL harus diawali http:// atau https:// :\n" + trimmedUrl,
                        "Validasi URL",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }

            JOptionPane.showMessageDialog(this, "URL request pada tab terpilih belum diisi.",
                    "Validasi", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (!StressTestConfig.isLocalOrAllowedTarget(req.url(), Set.of())) {
            int ok = JOptionPane.showConfirmDialog(
                    this,
                    "Target bukan localhost/loopback:\n" + sanitizer.sanitizeUrl(req.url())
                            + "\n\nPastikan Anda memiliki izin eksplisit untuk melakukan stress test ke target ini.\nLanjutkan?",
                    "Konfirmasi Otorisasi Target",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (ok != JOptionPane.YES_OPTION) {
                return;
            }
        }

        StressTestConfig config = new StressTestConfig(
                (Integer) vuSpinner.getValue(),
                (Integer) durationSpinner.getValue(),
                ((Integer) totalReqSpinner.getValue()).longValue(),
                (Integer) rampUpSpinner.getValue(),
                (Integer) rpsSpinner.getValue(),
                (StressTestConfig.LoadMode) modeBox.getSelectedItem(),
                overrideCapCheck.isSelected(),
                Set.of()
        );

        timeSeries.clear();
        chartCanvas.reset();
        lastRunRequest = req;
        lastRunConfig = config;
        lastSnapshot = null;

        setRunningState(true);
        footerLabel.setText("Menjalankan uji beban...");

        StressTestOrchestrator.RequestRunner runner = runnerFactory.create(req);
        orchestrator.start(
                config,
                runner,
                snapshot -> SwingUtilities.invokeLater(() -> onSnapshot(snapshot)),
                finalSnapshot -> SwingUtilities.invokeLater(() -> onFinished(finalSnapshot))
        );
    }

    public void emergencyStop() {
        orchestrator.emergencyStop();
        footerLabel.setText("Emergency Stop dipicu — menghentikan worker...");
    }

    private void onSnapshot(MetricsSnapshot s) {
        lastSnapshot = s;
        timeSeries.add(s);
        chartCanvas.push(s.currentRps(), s.p95Ms());
        updateMetricLabels(s);
    }

    private void onFinished(MetricsSnapshot s) {
        lastSnapshot = s;
        timeSeries.add(s);
        chartCanvas.push(s.currentRps(), s.p95Ms());
        updateMetricLabels(s);
        setRunningState(false);
        footerLabel.setText(String.format(Locale.US, "Selesai dalam %.1f s (%d request).",
                s.elapsedSeconds(), s.totalRequests()));
    }

    private void updateMetricLabels(MetricsSnapshot s) {
        rpsValueLabel.setText(String.format(Locale.US, "%.1f", s.currentRps()));
        vuValueLabel.setText(String.valueOf(s.activeVirtualUsers()));
        totalValueLabel.setText(String.valueOf(s.totalRequests()));
        errorRateValueLabel.setText(String.format(Locale.US, "%.1f%%", s.errorRatePercent()));
        p50ValueLabel.setText(String.format(Locale.US, "%.1f ms", s.p50Ms()));
        p95ValueLabel.setText(String.format(Locale.US, "%.1f ms", s.p95Ms()));
        p99ValueLabel.setText(String.format(Locale.US, "%.1f ms", s.p99Ms()));
        statusDistLabel.setText(String.format(
                Locale.US,
                "2xx: %d  |  3xx: %d  |  4xx: %d  |  5xx: %d  |  Net Err: %d  |  Avg: %.1f ms",
                s.status2xx(), s.status3xx(), s.status4xx(), s.status5xx(), s.networkErrors(), s.avgMs()
        ));
    }

    private void setRunningState(boolean running) {
        startButton.setEnabled(!running);
        stopButton.setEnabled(running);
        targetBox.setEnabled(!running);
        refreshTargetsButton.setEnabled(!running);
        boolean hasReport = !running && lastSnapshot != null;
        exportCsvButton.setEnabled(hasReport);
        exportJsonButton.setEnabled(hasReport);
    }

    private void exportReport(boolean csv) {
        if (lastRunRequest == null || lastRunConfig == null || lastSnapshot == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(csv ? "Ekspor Laporan CSV" : "Ekspor Laporan JSON");
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path file = chooser.getSelectedFile().toPath();
        String ext = csv ? ".csv" : ".json";
        if (!file.toString().toLowerCase(Locale.ROOT).endsWith(ext)) {
            file = Path.of(file.toString() + ext);
        }
        try {
            String content = csv
                    ? StressReportExporter.toCsv(lastRunRequest, lastRunConfig, lastSnapshot, timeSeries, sanitizer)
                    : StressReportExporter.toJson(lastRunRequest, lastRunConfig, lastSnapshot, timeSeries, sanitizer);
            StressReportExporter.writeToFile(file, content);
            footerLabel.setText("Laporan tersimpan: " + file.getFileName());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Gagal menyimpan laporan: " + ex.getMessage(),
                    "Error Ekspor", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static JLabel createCardValue(String initial) {
        JLabel lbl = new JLabel(initial);
        lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, 16f));
        return lbl;
    }

    private static JPanel wrapCard(String title, JLabel valueLabel) {
        JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(100, 105, 115, 90)),
                new EmptyBorder(8, 10, 8, 10)
        ));
        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.PLAIN, 11f));
        titleLabel.setForeground(new Color(150, 155, 165));
        card.add(titleLabel, BorderLayout.NORTH);
        card.add(valueLabel, BorderLayout.CENTER);
        return card;
    }

    private static final class LatencyChartCanvas extends JPanel {
        private static final int MAX_POINTS = 120;
        private final List<Double> rpsPoints = new ArrayList<>();
        private final List<Double> p95Points = new ArrayList<>();

        LatencyChartCanvas() {
            setPreferredSize(new Dimension(600, 220));
            setBorder(BorderFactory.createTitledBorder("Grafik Real-Time (Biru: RPS | Oranye: p95 ms)"));
        }

        void reset() {
            rpsPoints.clear();
            p95Points.clear();
            repaint();
        }

        void push(double rps, double p95Ms) {
            if (rpsPoints.size() >= MAX_POINTS) {
                rpsPoints.remove(0);
                p95Points.remove(0);
            }
            rpsPoints.add(rps);
            p95Points.add(p95Ms);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int pad = 28;
            int w = getWidth() - pad * 2;
            int h = getHeight() - pad * 2;
            if (w <= 10 || h <= 10) {
                g2.dispose();
                return;
            }

            g2.setColor(new Color(120, 125, 135, 70));
            g2.drawRect(pad, pad, w, h);

            drawSeries(g2, rpsPoints, pad, w, h, new Color(90, 175, 245));
            drawSeries(g2, p95Points, pad, w, h, new Color(240, 175, 75));
            g2.dispose();
        }

        private void drawSeries(Graphics2D g2, List<Double> values, int pad, int w, int h, Color color) {
            if (values.size() < 2) {
                return;
            }
            double max = 1.0;
            for (double v : values) {
                if (v > max) {
                    max = v;
                }
            }
            g2.setColor(color);
            g2.setStroke(new BasicStroke(2f));
            int n = values.size();
            for (int i = 1; i < n; i++) {
                int x1 = pad + (i - 1) * w / Math.max(1, MAX_POINTS - 1);
                int x2 = pad + i * w / Math.max(1, MAX_POINTS - 1);
                int y1 = pad + h - (int) ((values.get(i - 1) / max) * h);
                int y2 = pad + h - (int) ((values.get(i) / max) * h);
                g2.drawLine(x1, y1, x2, y2);
            }
        }
    }
}