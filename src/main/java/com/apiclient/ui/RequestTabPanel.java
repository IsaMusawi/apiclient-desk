package com.apiclient.ui;

import com.apiclient.core.BodyType;
import com.apiclient.core.CoreRequestEngine;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.security.AuthApplier;
import com.apiclient.security.AuthConfig;
import com.apiclient.storage.HistoryRepository;
import com.apiclient.storage.SavedRequest;
import com.apiclient.storage.VariableResolver;
import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

public class RequestTabPanel extends JPanel {

    private static final Logger log = LoggerFactory.getLogger(RequestTabPanel.class);

    private final CoreRequestEngine engine;
    private final HistoryRepository historyRepository;
    private final ExecutorService requestExecutor;
    private final VariablesSupplier variablesSupplier;
    private final Runnable onTabMetaChanged;
    private final Runnable onHistoryUpdated;
    private final AuthPanel authPanel;

    private final AtomicReference<ActiveCall> activeCallRef = new AtomicReference<>();
    private final VariableCompletionProvider completionProvider = new VariableCompletionProvider();

    private String collectionId;
    private String folderId;
    private String requestId;
    private String savedName;
    private boolean dirty;
    private boolean loading;
    private boolean darkMode;

    private HttpResponseData lastResponse;
    private String lastSyntaxStyle = SyntaxConstants.SYNTAX_STYLE_NONE;

    // Request Bar
    private final JComboBox<HttpMethod> methodBox = new JComboBox<>(HttpMethod.values());
    private final JTextField urlField = new JTextField();
    private final JButton sendButton = new JButton("Send");
    private final JButton cancelButton = new JButton("Cancel");

    // Request Tabs
    private final KeyValueTableModel paramsModel = new KeyValueTableModel(true);
    private final KeyValueTableModel headersModel = new KeyValueTableModel(true);
    private final KeyValueTableModel formModel = new KeyValueTableModel(true);
    private JTable paramsTable;
    private JTable headersTable;
    private JTable formTable;

    private final JComboBox<BodyType> bodyTypeBox = new JComboBox<>(BodyType.values());
    private final JButton formatBodyButton = new JButton("Format");
    private final CardLayout bodyCardLayout = new CardLayout();
    private final JPanel bodyCardPanel = new JPanel(bodyCardLayout);
    private final RSyntaxTextArea requestBodyArea = createCodeArea(true);

    // Response Area
    private final JLabel statusBadgeLabel = new JLabel("Status: -");
    private final JLabel timeLabel = new JLabel("Time: -");
    private final JLabel sizeLabel = new JLabel("Size: -");
    private final JLabel protocolLabel = new JLabel("");
    private final JToggleButton prettyToggle = new JToggleButton("Pretty", true);
    private final RSyntaxTextArea responseBodyArea = createCodeArea(false);
    private final KeyValueTableModel responseHeadersModel = new KeyValueTableModel(false);
    private final JLabel statusLineLabel = new JLabel("Siap. Gunakan {{variabel}} di URL, Header, Params, atau Body.");

    public RequestTabPanel(
            CoreRequestEngine engine,
            HistoryRepository historyRepository,
            ExecutorService requestExecutor,
            VariablesSupplier variablesSupplier,
            boolean darkMode,
            Runnable onTabMetaChanged,
            Runnable onHistoryUpdated
    ) {
        super(new BorderLayout(0, 8));
        this.engine = engine;
        this.historyRepository = historyRepository;
        this.requestExecutor = requestExecutor;
        this.variablesSupplier = variablesSupplier;
        this.darkMode = darkMode;
        this.onTabMetaChanged = onTabMetaChanged;
        this.onHistoryUpdated = onHistoryUpdated;
        this.authPanel = new AuthPanel(engine, requestExecutor, this::markDirty);

        setBorder(new EmptyBorder(8, 8, 6, 8));
        buildLayout();
        installAutoCompletion();
        seedDefaults();
        bindEvents();
        applyTheme(darkMode);
        updateVariables(variablesSupplier.get());
    }

    private void buildLayout() {
        JPanel topBar = new JPanel(new BorderLayout(8, 0));
        methodBox.setPreferredSize(new Dimension(110, 34));
        urlField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        sendButton.setPreferredSize(new Dimension(86, 34));
        cancelButton.setPreferredSize(new Dimension(80, 34));
        cancelButton.setEnabled(false);

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightControls.add(sendButton);
        rightControls.add(cancelButton);

        topBar.add(methodBox, BorderLayout.WEST);
        topBar.add(urlField, BorderLayout.CENTER);
        topBar.add(rightControls, BorderLayout.EAST);

        JTabbedPane requestTabs = new JTabbedPane();
        paramsTable = createEditableTable(paramsModel);
        headersTable = createEditableTable(headersModel);
        requestTabs.addTab("Params", wrapEditableTable(paramsTable, paramsModel));
        requestTabs.addTab("Headers", wrapEditableTable(headersTable, headersModel));
        requestTabs.addTab("Body", buildBodyTab());
        requestTabs.addTab("Auth", authPanel);

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, requestTabs, buildResponsePanel());
        splitPane.setResizeWeight(0.42);
        splitPane.setContinuousLayout(true);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setBorder(new EmptyBorder(2, 2, 0, 2));
        footer.add(statusLineLabel, BorderLayout.WEST);

        add(topBar, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
    }

    private JPanel buildBodyTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(6, 4, 4, 4));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toolbar.add(new JLabel("Tipe Body:"));
        toolbar.add(bodyTypeBox);
        formatBodyButton.setEnabled(false);
        toolbar.add(formatBodyButton);

        JLabel noneLabel = new JLabel("Tidak ada body yang dikirim pada request ini.");
        noneLabel.setBorder(new EmptyBorder(16, 12, 16, 12));
        noneLabel.setForeground(new Color(140, 145, 155));

        formTable = createEditableTable(formModel);

        bodyCardPanel.add(noneLabel, "NONE");
        bodyCardPanel.add(new RTextScrollPane(requestBodyArea), "TEXT");
        bodyCardPanel.add(wrapEditableTable(formTable, formModel), "FORM");
        bodyCardLayout.show(bodyCardPanel, "NONE");

        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(bodyCardPanel, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildResponsePanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(6, 0, 0, 0));

        JPanel metricBar = new JPanel(new BorderLayout());
        metricBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(90, 95, 105, 80)));

        JPanel metricsLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 4));
        statusBadgeLabel.setFont(statusBadgeLabel.getFont().deriveFont(Font.BOLD));
        metricsLeft.add(statusBadgeLabel);
        metricsLeft.add(timeLabel);
        metricsLeft.add(sizeLabel);
        metricsLeft.add(protocolLabel);

        JPanel metricsRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        metricsRight.add(prettyToggle);

        metricBar.add(metricsLeft, BorderLayout.WEST);
        metricBar.add(metricsRight, BorderLayout.EAST);

        JTabbedPane responseTabs = new JTabbedPane();
        responseTabs.addTab("Body", new RTextScrollPane(responseBodyArea));

        JTable responseHeadersTable = new JTable(responseHeadersModel);
        responseHeadersTable.setFillsViewportHeight(true);
        responseHeadersTable.setAutoCreateRowSorter(true);
        responseTabs.addTab("Headers", new JScrollPane(responseHeadersTable));

        panel.add(metricBar, BorderLayout.NORTH);
        panel.add(responseTabs, BorderLayout.CENTER);
        return panel;
    }

    private void installAutoCompletion() {
        AutoCompletion urlAc = new AutoCompletion(completionProvider);
        urlAc.setAutoActivationEnabled(true);
        urlAc.setAutoActivationDelay(100);
        urlAc.setShowDescWindow(false);
        urlAc.setAutoCompleteSingleChoices(false);
        urlAc.install(urlField);

        AutoCompletion bodyAc = new AutoCompletion(completionProvider);
        bodyAc.setAutoActivationEnabled(true);
        bodyAc.setAutoActivationDelay(100);
        bodyAc.setShowDescWindow(false);
        bodyAc.setAutoCompleteSingleChoices(false);
        bodyAc.install(requestBodyArea);
    }

    private void seedDefaults() {
        loading = true;
        try {
            urlField.setText("{{baseUrl}}/get");
            headersModel.addRow(true, "Accept", "application/json, */*");
            headersModel.addRow(true, "User-Agent", "{{userAgent}}");
            paramsModel.addRow(true, "", "");
            formModel.addRow(true, "", "");
            onBodyTypeChanged();
        } finally {
            loading = false;
        }
    }

    private void bindEvents() {
        sendButton.addActionListener(e -> sendRequest());
        urlField.addActionListener(e -> sendRequest());
        cancelButton.addActionListener(e -> cancelActiveRequest());
        prettyToggle.addActionListener(e -> renderResponseBody());
        bodyTypeBox.addActionListener(e -> {
            onBodyTypeChanged();
            markDirty();
        });
        formatBodyButton.addActionListener(e -> formatRequestBody());
        methodBox.addActionListener(e -> markDirty());

        DocumentListener docListener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                markDirty();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                markDirty();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                markDirty();
            }
        };
        urlField.getDocument().addDocumentListener(docListener);
        requestBodyArea.getDocument().addDocumentListener(docListener);

        paramsModel.addTableModelListener(e -> markDirty());
        headersModel.addTableModelListener(e -> markDirty());
        formModel.addTableModelListener(e -> markDirty());
    }

    public void loadSavedRequest(SavedRequest req, String collectionId, String folderId, boolean markAsSaved) {
        loading = true;
        try {
            if (markAsSaved) {
                this.collectionId = collectionId;
                this.folderId = folderId;
                this.requestId = req.id();
                this.savedName = req.name();
            } else {
                this.collectionId = null;
                this.folderId = null;
                this.requestId = null;
                this.savedName = null;
            }
            methodBox.setSelectedItem(req.method());
            urlField.setText(req.url());
            paramsModel.setRows(req.queryParams());
            headersModel.setRows(req.headers());
            bodyTypeBox.setSelectedItem(req.bodyType());
            requestBodyArea.setText(req.rawBody());
            requestBodyArea.setCaretPosition(0);
            formModel.setRows(req.formFields());
            onBodyTypeChanged();
            dirty = false;
        } finally {
            loading = false;
        }
        onTabMetaChanged.run();
    }

    public void bindSavedIdentity(String collectionId, String folderId, String requestId, String name) {
        this.collectionId = collectionId;
        this.folderId = folderId;
        this.requestId = requestId;
        this.savedName = name;
        this.dirty = false;
        onTabMetaChanged.run();
    }

    public HttpRequestData buildRequestData() {
        stopEditing(paramsTable);
        stopEditing(headersTable);
        stopEditing(formTable);

        HttpMethod method = (HttpMethod) methodBox.getSelectedItem();
        BodyType bodyType = (BodyType) bodyTypeBox.getSelectedItem();
        return new HttpRequestData(
                method == null ? HttpMethod.GET : method,
                urlField.getText(),
                paramsModel.getRows(),
                headersModel.getRows(),
                bodyType == null ? BodyType.NONE : bodyType,
                requestBodyArea.getText(),
                formModel.getRows(),
                HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                true
        );
    }

    public SavedRequest toSavedRequest(String overrideName) {
        String name = (overrideName != null && !overrideName.isBlank()) ? overrideName.trim() : getBaseTitle();
        return SavedRequest.fromRequestData(requestId, name, buildRequestData());
    }

    public void sendRequest() {
        if (!sendButton.isEnabled()) {
            return;
        }
        HttpRequestData rawRequest = buildRequestData();
        Map<String, String> vars = variablesSupplier.get();
        Set<String> unresolved = VariableResolver.findUnresolved(rawRequest, vars);
        HttpRequestData resolvedRequest = VariableResolver.resolveRequest(rawRequest, vars);
        AuthConfig resolvedAuth = AuthApplier.resolveVariables(authPanel.getAuthConfig(), vars);
        resolvedRequest = AuthApplier.apply(resolvedRequest, resolvedAuth);

        CoreRequestEngine.RequestExecution execution;
        try {
            
            execution = engine.prepare(resolvedRequest);
        } catch (Exception ex) {
            showError("URL tidak valid", ex.getMessage()
                    + (unresolved.isEmpty() ? "" : "\nVariabel belum terdefinisi: " + unresolved));
            return;
        }

        cancelActiveRequest();
        setBusyState(true);
        statusBadgeLabel.setText("Status: Mengirim...");
        statusBadgeLabel.setForeground(new Color(120, 170, 240));
        timeLabel.setText("Time: -");
        sizeLabel.setText("Size: -");
        protocolLabel.setText("");
        String warning = unresolved.isEmpty() ? "" : " | Variabel belum terdefinisi: " + unresolved;
        statusLineLabel.setText("Mengirim " + resolvedRequest.method() + " " + resolvedRequest.url() + warning);

        ActiveCall callHolder = new ActiveCall(execution, null);
        activeCallRef.set(callHolder);

        Future<?> future = requestExecutor.submit(() -> {
            try {
                HttpResponseData response = execution.execute();
                historyRepository.append(rawRequest, response, null);
                SwingUtilities.invokeLater(() -> {
                    onHistoryUpdated.run();
                    if (activeCallRef.compareAndSet(callHolder, null)) {
                        displayResponse(response, warning);
                        setBusyState(false);
                    }
                });
            } catch (IOException ex) {
                boolean cancelled = execution.isAborted() || Thread.currentThread().isInterrupted();
                if (!cancelled) {
                    historyRepository.append(rawRequest, null, ex.getMessage());
                }
                SwingUtilities.invokeLater(() -> {
                    if (!cancelled) {
                        onHistoryUpdated.run();
                    }
                    if (activeCallRef.compareAndSet(callHolder, null)) {
                        if (cancelled) {
                            showCancelled();
                        } else {
                            showError("Gagal Request", ex.getMessage());
                        }
                        setBusyState(false);
                    }
                });
            } catch (Exception ex) {
                log.error("Kesalahan tak terduga saat mengirim request", ex);
                SwingUtilities.invokeLater(() -> {
                    if (activeCallRef.compareAndSet(callHolder, null)) {
                        showError("Error Internal", ex.getMessage());
                        setBusyState(false);
                    }
                });
            }
        });
        callHolder.future = future;
    }

    public void cancelActiveRequest() {
        ActiveCall current = activeCallRef.getAndSet(null);
        if (current != null) {
            requestExecutor.execute(() -> {
                current.execution.cancel();
                if (current.future != null) {
                    current.future.cancel(true);
                }
            });
            showCancelled();
            setBusyState(false);
        }
    }

    public void updateVariables(Map<String, String> vars) {
        completionProvider.updateVariables(vars);
    }

    public void applyTheme(boolean dark) {
        this.darkMode = dark;
        ResponseFormatter.applyEditorTheme(requestBodyArea, dark);
        ResponseFormatter.applyEditorTheme(responseBodyArea, dark);
        if (lastResponse != null) {
            statusBadgeLabel.setForeground(colorForStatus(lastResponse.statusCode()));
        }
    }

    public String getTabTitle() {
        String base = getBaseTitle();
        return dirty ? "* " + base : base;
    }

    public String getBaseTitle() {
        if (savedName != null && !savedName.isBlank()) {
            return savedName;
        }
        HttpMethod method = (HttpMethod) methodBox.getSelectedItem();
        String m = method == null ? "GET" : method.name();
        String url = urlField.getText() == null ? "" : urlField.getText().trim();
        String compact = url.replaceFirst("^https?://", "");
        if (compact.isBlank()) {
            return m + " Request Baru";
        }
        String combined = m + " " + compact;
        return combined.length() > 26 ? combined.substring(0, 26) + "..." : combined;
    }

    public boolean isDirty() {
        return dirty;
    }

    public String getCollectionId() {
        return collectionId;
    }

    public String getFolderId() {
        return folderId;
    }

    public String getRequestId() {
        return requestId;
    }

    public String getSavedName() {
        return savedName;
    }

    public void markDirty() {
        if (loading) {
            return;
        }
        dirty = true;
        onTabMetaChanged.run();
    }

    private void onBodyTypeChanged() {
        BodyType type = (BodyType) bodyTypeBox.getSelectedItem();
        if (type == null || type == BodyType.NONE) {
            bodyCardLayout.show(bodyCardPanel, "NONE");
            formatBodyButton.setEnabled(false);
            return;
        }
        if (type == BodyType.FORM_URLENCODED) {
            bodyCardLayout.show(bodyCardPanel, "FORM");
            formatBodyButton.setEnabled(false);
            return;
        }
        bodyCardLayout.show(bodyCardPanel, "TEXT");
        switch (type) {
            case JSON -> {
                requestBodyArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JSON);
                formatBodyButton.setEnabled(true);
            }
            case XML -> {
                requestBodyArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_XML);
                formatBodyButton.setEnabled(true);
            }
            default -> {
                requestBodyArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
                formatBodyButton.setEnabled(false);
            }
        }
    }

    private void formatRequestBody() {
        BodyType type = (BodyType) bodyTypeBox.getSelectedItem();
        if (type == BodyType.JSON) {
            requestBodyArea.setText(ResponseFormatter.prettyJson(requestBodyArea.getText()));
            requestBodyArea.setCaretPosition(0);
        } else if (type == BodyType.XML) {
            requestBodyArea.setText(ResponseFormatter.prettyXml(requestBodyArea.getText()));
            requestBodyArea.setCaretPosition(0);
        }
    }

    private void displayResponse(HttpResponseData response, String warning) {
        this.lastResponse = response;
        this.lastSyntaxStyle = ResponseFormatter.detectSyntaxStyle(response.contentType(), response.body());

        statusBadgeLabel.setText("Status: " + response.statusLine());
        statusBadgeLabel.setForeground(colorForStatus(response.statusCode()));
        timeLabel.setText(String.format(Locale.US, "Time: %.1f ms", response.elapsedMillis()));
        sizeLabel.setText("Size: " + ResponseFormatter.formatBytes(response.sizeBytes())
                + (response.truncated() ? " (preview 5 MB)" : ""));
        protocolLabel.setText(response.protocolVersion());

        responseHeadersModel.setRows(response.headers());
        renderResponseBody();
        statusLineLabel.setText("Selesai (" + response.statusCode() + ")"
                + (response.truncated() ? " — Body melebihi 5 MB." : "") + warning);
    }

    private void renderResponseBody() {
        if (lastResponse == null) {
            return;
        }
        responseBodyArea.setSyntaxEditingStyle(lastSyntaxStyle);
        String text = prettyToggle.isSelected() && !lastResponse.truncated()
                ? ResponseFormatter.formatBody(lastResponse.body(), lastSyntaxStyle)
                : lastResponse.body();
        responseBodyArea.setText(text);
        responseBodyArea.setCaretPosition(0);
    }

    private void showCancelled() {
        statusBadgeLabel.setText("Status: Dibatalkan");
        statusBadgeLabel.setForeground(new Color(220, 175, 80));
        statusLineLabel.setText("Request dibatalkan.");
    }

    private void showError(String label, String detail) {
        statusBadgeLabel.setText("Status: " + label);
        statusBadgeLabel.setForeground(new Color(230, 95, 95));
        timeLabel.setText("Time: -");
        sizeLabel.setText("Size: -");
        protocolLabel.setText("");
        responseBodyArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        responseBodyArea.setText(detail == null ? label : detail);
        responseHeadersModel.setRows(List.of());
        lastResponse = null;
        statusLineLabel.setText(label + (detail != null ? ": " + detail : ""));
    }

    private void setBusyState(boolean busy) {
        sendButton.setEnabled(!busy);
        cancelButton.setEnabled(busy);
    }

    private Color colorForStatus(int code) {
        if (code >= 200 && code < 300) {
            return darkMode ? new Color(105, 210, 130) : new Color(25, 135, 65);
        }
        if (code >= 300 && code < 400) {
            return darkMode ? new Color(105, 185, 245) : new Color(20, 110, 190);
        }
        if (code >= 400 && code < 500) {
            return darkMode ? new Color(240, 185, 80) : new Color(190, 120, 10);
        }
        return darkMode ? new Color(240, 105, 105) : new Color(195, 40, 40);
    }

    private JTable createEditableTable(KeyValueTableModel model) {
        JTable table = new JTable(model);
        table.setRowHeight(24);
        table.setFillsViewportHeight(true);
        table.getColumnModel().getColumn(0).setMaxWidth(60);
        table.getColumnModel().getColumn(0).setPreferredWidth(50);
        return table;
    }

    private JPanel wrapEditableTable(JTable table, KeyValueTableModel model) {
        JPanel wrapper = new JPanel(new BorderLayout(0, 4));
        wrapper.setBorder(new EmptyBorder(4, 4, 4, 4));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton addBtn = new JButton("+ Tambah");
        JButton removeBtn = new JButton("- Hapus");

        addBtn.addActionListener(e -> {
            model.addRow(true, "", "");
            int last = model.getRowCount() - 1;
            table.setRowSelectionInterval(last, last);
            table.editCellAt(last, 1);
            if (table.getEditorComponent() != null) {
                table.getEditorComponent().requestFocusInWindow();
            }
        });

        removeBtn.addActionListener(e -> {
            stopEditing(table);
            int row = table.getSelectedRow();
            if (row >= 0) {
                model.removeRow(row);
            }
        });

        buttons.add(addBtn);
        buttons.add(removeBtn);

        wrapper.add(buttons, BorderLayout.NORTH);
        wrapper.add(new JScrollPane(table), BorderLayout.CENTER);
        return wrapper;
    }

    private static RSyntaxTextArea createCodeArea(boolean editable) {
        RSyntaxTextArea area = new RSyntaxTextArea(12, 60);
        area.setEditable(editable);
        area.setCodeFoldingEnabled(true);
        area.setAntiAliasingEnabled(true);
        area.setTabSize(2);
        area.setTabsEmulated(true);
        area.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        return area;
    }

    private static void stopEditing(JTable table) {
        if (table != null && table.isEditing() && table.getCellEditor() != null) {
            table.getCellEditor().stopCellEditing();
        }
    }

    @FunctionalInterface
    public interface VariablesSupplier {
        Map<String, String> get();
    }

    private static final class ActiveCall {
        final CoreRequestEngine.RequestExecution execution;
        volatile Future<?> future;

        ActiveCall(CoreRequestEngine.RequestExecution execution, Future<?> future) {
            this.execution = execution;
            this.future = future;
        }
    }

    public AuthConfig getAuthConfig() {
        return authPanel.getAuthConfig();
    }

    public void setAuthConfig(AuthConfig auth) {
        authPanel.setAuthConfig(auth);
    }

    public void applyImportedCurl(HttpRequestData req, AuthConfig auth) {
        loading = true;
        try {
            methodBox.setSelectedItem(req.method());
            urlField.setText(req.url());
            paramsModel.setRows(req.queryParams());
            headersModel.setRows(req.headers());
            bodyTypeBox.setSelectedItem(req.bodyType());
            requestBodyArea.setText(req.rawBody());
            requestBodyArea.setCaretPosition(0);
            formModel.setRows(req.formFields());
            authPanel.setAuthConfig(auth);
            onBodyTypeChanged();
            dirty = true;
        } finally {
            loading = false;
        }
        onTabMetaChanged.run();
    }
}