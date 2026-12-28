package com.apiclient.ui;

import com.apiclient.automation.AssertionRule;
import com.apiclient.automation.ChainRunConfig;
import com.apiclient.automation.ChainRunReport.ChainStepResult;
import com.apiclient.automation.ChainRunReport.ChainStepSpec;
import com.apiclient.automation.ChainRunReport.RunSummary;
import com.apiclient.automation.ChainRunner;
import com.apiclient.automation.RuntimeVariableScope;
import com.apiclient.automation.VariableExtractor;
import com.apiclient.core.CoreRequestEngine;
import com.apiclient.security.AuthConfig;
import com.apiclient.storage.ApiCollection;
import com.apiclient.storage.CollectionFolder;
import com.apiclient.storage.SavedRequest;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

public class ChainRunnerPanel extends JPanel {

    private final ChainRunner runner;
    private final RequestTabPanel.VariablesSupplier baseVariablesSupplier;
    private final ChainRunner.AuthResolver authResolver;
    private final ChainRunner.EnvFlushCallback envFlushCallback;

    private final String targetName;
    private final List<ChainStepSpec> steps;

    private final JCheckBox stopOnFailBox = new JCheckBox("Stop on Fail", true);
    private final JCheckBox flushEnvBox = new JCheckBox("Simpan ENV Override ke Disk saat Selesai", false);
    private final JSpinner delaySpinner = new JSpinner(new SpinnerNumberModel(0, 0, 60000, 100));

    private final JButton runButton = new JButton("Run Chain");
    private final JButton cancelButton = new JButton("Cancel");

    private final JLabel summaryLabel = new JLabel("Siap menjalankan chain.");
    private final DefaultTableModel tableModel = new DefaultTableModel(
            new Object[]{"#", "Folder", "Request", "Status", "HTTP", "Time (ms)", "Assertions", "Detail"},
            0
    ) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable resultsTable = new JTable(tableModel);
    private final JTextArea varsArea = new JTextArea(5, 60);

    public ChainRunnerPanel(
            CoreRequestEngine engine,
            String targetName,
            List<ChainStepSpec> steps,
            RequestTabPanel.VariablesSupplier baseVariablesSupplier,
            ChainRunner.AuthResolver authResolver,
            ChainRunner.EnvFlushCallback envFlushCallback
    ) {
        super(new BorderLayout(0, 8));
        Objects.requireNonNull(engine, "engine wajib diisi");
        this.runner = new ChainRunner(engine);
        this.targetName = (targetName == null || targetName.isBlank()) ? "Chain" : targetName.trim();
        this.steps = steps == null ? List.of() : List.copyOf(steps);
        this.baseVariablesSupplier = baseVariablesSupplier == null ? Map::of : baseVariablesSupplier;
        this.authResolver = authResolver;
        this.envFlushCallback = envFlushCallback;

        setBorder(new EmptyBorder(8, 8, 8, 8));
        buildLayout();
        bindEvents();
    }

    public static List<ChainStepSpec> stepsFromCollection(
            ApiCollection collection,
            Function<SavedRequest, List<AssertionRule>> assertionProvider,
            Function<SavedRequest, List<VariableExtractor>> extractorProvider
    ) {
        return ChainRunner.flattenCollection(collection, assertionProvider, extractorProvider);
    }

    public static List<ChainStepSpec> stepsFromFolder(
            String rootPath,
            CollectionFolder folder,
            Function<SavedRequest, List<AssertionRule>> assertionProvider,
            Function<SavedRequest, List<VariableExtractor>> extractorProvider
    ) {
        return ChainRunner.flattenFolder(rootPath, folder, assertionProvider, extractorProvider);
    }

    private void buildLayout() {
        JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        topBar.add(new JLabel("Target: " + targetName + " (" + steps.size() + " step)"));
        topBar.add(stopOnFailBox);
        topBar.add(new JLabel("Delay (ms):"));
        topBar.add(delaySpinner);
        topBar.add(flushEnvBox);
        topBar.add(runButton);
        cancelButton.setEnabled(false);
        topBar.add(cancelButton);

        resultsTable.setRowHeight(24);
        resultsTable.setFillsViewportHeight(true);

        JPanel varsPanel = new JPanel(new BorderLayout(0, 4));
        varsPanel.setBorder(BorderFactory.createTitledBorder("Runtime Variables (Session & ENV Override)"));
        varsArea.setEditable(false);
        varsArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        varsPanel.add(new JScrollPane(varsArea), BorderLayout.CENTER);

        JPanel bottomPanel = new JPanel(new BorderLayout(0, 4));
        bottomPanel.add(summaryLabel, BorderLayout.NORTH);
        bottomPanel.add(varsPanel, BorderLayout.CENTER);

        add(topBar, BorderLayout.NORTH);
        add(new JScrollPane(resultsTable), BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);
    }

    private void bindEvents() {
        runButton.addActionListener(e -> startChain());
        cancelButton.addActionListener(e -> runner.cancel());
    }

    public void startChain() {
        if (steps.isEmpty()) {
            summaryLabel.setText("Tidak ada request pada target chain ini.");
            return;
        }
        tableModel.setRowCount(0);
        varsArea.setText("");
        setRunning(true);
        summaryLabel.setText("Menjalankan " + steps.size() + " step di luar EDT...");

        Map<String, String> baseVars = baseVariablesSupplier.get();
        RuntimeVariableScope scope = new RuntimeVariableScope(baseVars == null ? Map.of() : baseVars);
        int delayMs = ((Number) delaySpinner.getValue()).intValue();
        ChainRunConfig config = new ChainRunConfig(
                stopOnFailBox.isSelected(),
                delayMs,
                ChainRunConfig.DEFAULT_MAX_STEPS,
                flushEnvBox.isSelected()
        );

        runner.runAsync(
                targetName,
                steps,
                scope,
                config,
                authResolver == null ? req -> AuthConfig.none() : authResolver,
                envFlushCallback,
                stepResult -> SwingUtilities.invokeLater(() -> appendStepRow(stepResult)),
                summary -> SwingUtilities.invokeLater(() -> finishRun(summary))
        );
    }

    public void emergencyStop() {
        runner.shutdown();
    }

    private void appendStepRow(ChainStepResult r) {
        int passed = 0;
        for (AssertionRule.AssertionResult a : r.assertions()) {
            if (a.passed()) {
                passed++;
            }
        }
        String assertionSummary = passed + "/" + r.assertions().size();
        String detail = r.errorMessage() == null ? "" : r.errorMessage();
        tableModel.addRow(new Object[]{
                r.index() + 1,
                r.folderPath(),
                r.requestName(),
                r.status().name(),
                r.statusCode() == 0 ? "-" : r.statusCode(),
                String.format(Locale.US, "%.1f", r.elapsedMs()),
                assertionSummary,
                detail
        });
    }

    private void finishRun(RunSummary summary) {
        setRunning(false);
        summaryLabel.setText(String.format(
                Locale.US,
                "Selesai: %d PASS, %d FAIL, %d SKIP, %d CANCEL | Total: %.1f ms%s",
                summary.passedSteps(),
                summary.failedSteps(),
                summary.skippedSteps(),
                summary.cancelledSteps(),
                summary.totalDurationMs(),
                summary.stoppedEarly() ? " (dihentikan lebih awal)" : ""
        ));

        StringBuilder sb = new StringBuilder();
        if (!summary.finalSessionOverrides().isEmpty()) {
            sb.append("[SESSION_OVERRIDE]\n");
            for (Map.Entry<String, String> e : summary.finalSessionOverrides().entrySet()) {
                sb.append("  ").append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
            }
        }
        if (!summary.finalEnvOverrides().isEmpty()) {
            sb.append("[ENV_OVERRIDE]\n");
            for (Map.Entry<String, String> e : summary.finalEnvOverrides().entrySet()) {
                sb.append("  ").append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
            }
        }
        varsArea.setText(sb.toString());
        varsArea.setCaretPosition(0);
    }

    private void setRunning(boolean running) {
        runButton.setEnabled(!running);
        cancelButton.setEnabled(running);
        stopOnFailBox.setEnabled(!running);
        flushEnvBox.setEnabled(!running);
        delaySpinner.setEnabled(!running);
    }
}