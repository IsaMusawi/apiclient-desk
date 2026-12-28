package com.apiclient.ui;

import com.apiclient.core.BodyType;
import com.apiclient.core.CoreRequestEngine;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.security.AuthApplier;
import com.apiclient.security.AuthConfig;
import com.apiclient.storage.HistoryRepository;
import com.apiclient.storage.SavedRequest;
import com.apiclient.storage.VariableResolver;
import com.formdev.flatlaf.FlatClientProperties;
import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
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

    private enum ResponseState {
        EMPTY,
        SENDING,
        SUCCESS,
        CANCELLED,
        ERROR
    }

    private final CoreRequestEngine engine;
    private final HistoryRepository historyRepository;
    private final ExecutorService requestExecutor;
    private final VariablesSupplier variablesSupplier;
    private final Runnable onTabMetaChanged;
    private final Runnable onHistoryUpdated;
    private final AuthPanel authPanel;

    private volatile PostResponseHook postResponseHook;
    private volatile StatusListener statusListener;

    private final AtomicReference<ActiveCall> activeCallRef = new AtomicReference<>();
    private final VariableCompletionProvider completionProvider = new VariableCompletionProvider();

    private volatile String collectionId;
    private volatile String folderId;
    private volatile String requestId;
    private String savedName;
    private boolean dirty;
    private boolean loading;
    private boolean darkMode;

    private HttpResponseData lastResponse;
    private String lastSyntaxStyle = SyntaxConstants.SYNTAX_STYLE_NONE;
    private ResponseState responseState = ResponseState.EMPTY;
    private String lastStatusText = "READY";

    // Request Bar
    private final JComboBox<HttpMethod> methodBox = new JComboBox<>(HttpMethod.values());
    private final JTextField urlField = new JTextField();
    private final JButton sendButton = new JButton("Send");
    private final JButton cancelButton = new JButton("Cancel");

    // Request Tabs
    private final JTabbedPane requestTabs = new JTabbedPane();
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
    private final JLabel noneBodyTitle = new JLabel("Tidak ada body request");
    private final JLabel noneBodySubtitle = new JLabel("Pilih tipe JSON, XML, Text, atau Form untuk mengirim payload.");
    private final RSyntaxTextArea requestBodyArea = createCodeArea(true);

    // Response Area
    private JPanel metricBarPanel;
    private final PillLabel statusPill = new PillLabel("READY");
    private final PillLabel timePill = new PillLabel("");
    private final PillLabel sizePill = new PillLabel("");
    private final PillLabel protocolPill = new PillLabel("");
    private final JButton copyResponseButton = new JButton("Copy");
    private final JToggleButton prettyToggle = new JToggleButton("Pretty", true);

    private final JTabbedPane responseTabs = new JTabbedPane();
    private final CardLayout responseBodyCardLayout = new CardLayout();
    private final JPanel responseBodyCardPanel = new JPanel(responseBodyCardLayout);
    private final JLabel emptyRespTitle = new JLabel("Belum ada respons");
    private final JLabel emptyRespSubtitle = new JLabel("Klik Send atau tekan Ctrl+Enter untuk mengirim request.");
    private final JLabel emptyRespHint = new JLabel("Tip: Gunakan {{variabel}} di URL, Header, Params, atau Body.");
    private final RSyntaxTextArea responseBodyArea = createCodeArea(false);
    private final KeyValueTableModel responseHeadersModel = new KeyValueTableModel(false);

    // Optional fallback footer (hanya tampil jika dipakai di luar MainFrame)
    private JPanel footerPanel;
    private final JLabel statusLineLabel = new JLabel("Siap. Gunakan {{variabel}} di URL, Header, Params, atau Body.");

    private Timer copyResetTimer;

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
        this.authPanel = new AuthPanel(engine, requestExecutor, () -> {
            markDirty();
            refreshRequestTabBadges();
        });

        setBorder(new EmptyBorder(10, 10, 8, 10));
        buildLayout();
        installAutoCompletion();
        seedDefaults();
        bindEvents();
        applyTheme(darkMode);
        refreshRequestTabBadges();
        updateVariables(variablesSupplier.get());
    }

    public void setPostResponseHook(PostResponseHook postResponseHook) {
        this.postResponseHook = postResponseHook;
    }

    public void setStatusListener(StatusListener statusListener) {
        this.statusListener = statusListener;
        if (footerPanel != null) {
            footerPanel.setVisible(statusListener == null);
            revalidate();
        }
    }

    public HttpMethod getSelectedMethod() {
        HttpMethod method = (HttpMethod) methodBox.getSelectedItem();
        return method == null ? HttpMethod.GET : method;
    }

    private void buildLayout() {
        // Request Bar
        JPanel topBar = new JPanel(new BorderLayout(8, 0));

        methodBox.setPreferredSize(new Dimension(112, 36));
        methodBox.setFocusable(false);
        methodBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus
            ) {
                JLabel lbl = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof HttpMethod method) {
                    lbl.setText(method.name());
                    lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, 12f));
                    if (!isSelected) {
                        lbl.setForeground(methodColor(method, darkMode));
                    }
                }
                lbl.setBorder(new EmptyBorder(3, 8, 3, 8));
                return lbl;
            }
        });

        urlField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        urlField.setPreferredSize(new Dimension(200, 36));
        urlField.putClientProperty(
                FlatClientProperties.PLACEHOLDER_TEXT,
                "https://api.example.com/v1/endpoint atau {{baseUrl}}/get"
        );
        urlField.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);

        sendButton.setPreferredSize(new Dimension(102, 36));
        sendButton.setFont(sendButton.getFont().deriveFont(Font.BOLD, 12.5f));
        sendButton.setFocusable(false);
        sendButton.putClientProperty(
                FlatClientProperties.STYLE,
                "background: #2563EB; hoverBackground: #1D4ED8; pressedBackground: #1E40AF; "
                        + "disabledBackground: #475569; foreground: #FFFFFF; borderWidth: 0; focusWidth: 2; arc: 8;"
        );

        cancelButton.setPreferredSize(new Dimension(84, 36));
        cancelButton.setFocusable(false);
        cancelButton.setEnabled(false);
        cancelButton.setVisible(false);
        cancelButton.putClientProperty(
                FlatClientProperties.STYLE,
                "foreground: #F87171; borderColor: #EF4444; arc: 8;"
        );

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightControls.setOpaque(false);
        rightControls.add(sendButton);
        rightControls.add(cancelButton);

        topBar.add(methodBox, BorderLayout.WEST);
        topBar.add(urlField, BorderLayout.CENTER);
        topBar.add(rightControls, BorderLayout.EAST);

        // Request Tabs
        requestTabs.putClientProperty(
                FlatClientProperties.TABBED_PANE_TAB_TYPE,
                FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED
        );
        paramsTable = createEditableTable(paramsModel);
        headersTable = createEditableTable(headersModel);
        requestTabs.addTab("Params", wrapEditableTable(paramsTable, paramsModel));
        requestTabs.addTab("Headers", wrapEditableTable(headersTable, headersModel));
        requestTabs.addTab("Body", buildBodyTab());
        requestTabs.addTab("Auth", authPanel);

        // Split Request / Response
        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, requestTabs, buildResponsePanel());
        splitPane.setResizeWeight(0.42);
        splitPane.setContinuousLayout(true);
        splitPane.setBorder(null);
        splitPane.setDividerSize(5);

        // Fallback Footer
        footerPanel = new JPanel(new BorderLayout());
        footerPanel.setBorder(new EmptyBorder(2, 2, 0, 2));
        statusLineLabel.setFont(statusLineLabel.getFont().deriveFont(Font.PLAIN, 11.5f));
        footerPanel.add(statusLineLabel, BorderLayout.WEST);
        footerPanel.setVisible(statusListener == null);

        add(topBar, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        add(footerPanel, BorderLayout.SOUTH);
    }

    private JPanel buildBodyTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(6, 4, 4, 4));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toolbar.setOpaque(false);
        toolbar.add(new JLabel("Tipe Body:"));
        bodyTypeBox.setFocusable(false);
        toolbar.add(bodyTypeBox);
        formatBodyButton.setEnabled(false);
        formatBodyButton.setFocusable(false);
        formatBodyButton.putClientProperty(
                FlatClientProperties.BUTTON_TYPE,
                FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON
        );
        formatBodyButton.setToolTipText("Rapikan format JSON / XML");
        toolbar.add(formatBodyButton);

        JPanel noneCard = buildCenteredStatePanel(noneBodyTitle, noneBodySubtitle, null);
        formTable = createEditableTable(formModel);

        bodyCardPanel.add(noneCard, "NONE");
        bodyCardPanel.add(new RTextScrollPane(requestBodyArea), "TEXT");
        bodyCardPanel.add(wrapEditableTable(formTable, formModel), "FORM");
        bodyCardLayout.show(bodyCardPanel, "NONE");

        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(bodyCardPanel, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildResponsePanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(4, 0, 0, 0));

        metricBarPanel = new JPanel(new BorderLayout(8, 0));
        metricBarPanel.setOpaque(true);

        JPanel metricsLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 5));
        metricsLeft.setOpaque(false);
        statusPill.setFont(statusPill.getFont().deriveFont(Font.BOLD, 11.5f));
        timePill.setFont(timePill.getFont().deriveFont(Font.BOLD, 11f));
        sizePill.setFont(sizePill.getFont().deriveFont(Font.BOLD, 11f));
        protocolPill.setFont(protocolPill.getFont().deriveFont(Font.BOLD, 10.5f));
        timePill.setVisible(false);
        sizePill.setVisible(false);
        protocolPill.setVisible(false);
        metricsLeft.add(statusPill);
        metricsLeft.add(timePill);
        metricsLeft.add(sizePill);
        metricsLeft.add(protocolPill);

        JPanel metricsRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        metricsRight.setOpaque(false);

        copyResponseButton.setFocusable(false);
        copyResponseButton.setEnabled(false);
        copyResponseButton.setToolTipText("Salin isi response ke clipboard");
        copyResponseButton.putClientProperty(
                FlatClientProperties.BUTTON_TYPE,
                FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON
        );

        prettyToggle.setFocusable(false);
        prettyToggle.setToolTipText("Tampilkan respons dalam format Pretty atau Raw");
        prettyToggle.putClientProperty(
                FlatClientProperties.STYLE,
                "arc: 6;"
        );

        metricsRight.add(copyResponseButton);
        metricsRight.add(prettyToggle);

        metricBarPanel.add(metricsLeft, BorderLayout.WEST);
        metricBarPanel.add(metricsRight, BorderLayout.EAST);

        responseTabs.putClientProperty(
                FlatClientProperties.TABBED_PANE_TAB_TYPE,
                FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED
        );

        JPanel emptyRespCard = buildCenteredStatePanel(emptyRespTitle, emptyRespSubtitle, emptyRespHint);
        responseBodyCardPanel.add(emptyRespCard, "EMPTY");
        responseBodyCardPanel.add(new RTextScrollPane(responseBodyArea), "CONTENT");
        responseBodyCardLayout.show(responseBodyCardPanel, "EMPTY");

        responseTabs.addTab("Body", responseBodyCardPanel);

        JTable responseHeadersTable = new JTable(responseHeadersModel);
        responseHeadersTable.setRowHeight(26);
        responseHeadersTable.setFillsViewportHeight(true);
        responseHeadersTable.setAutoCreateRowSorter(true);
        responseTabs.addTab("Headers", new JScrollPane(responseHeadersTable));

        panel.add(metricBarPanel, BorderLayout.NORTH);
        panel.add(responseTabs, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildCenteredStatePanel(JLabel title, JLabel subtitle, JLabel hint) {
        JPanel outer = new JPanel(new GridBagLayout());
        JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));

        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        title.setHorizontalAlignment(SwingConstants.CENTER);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 14f));
        stack.add(title);

        if (subtitle != null) {
            stack.add(Box.createVerticalStrut(6));
            subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);
            subtitle.setHorizontalAlignment(SwingConstants.CENTER);
            subtitle.setFont(subtitle.getFont().deriveFont(Font.PLAIN, 12.5f));
            stack.add(subtitle);
        }

        if (hint != null) {
            stack.add(Box.createVerticalStrut(10));
            hint.setAlignmentX(Component.CENTER_ALIGNMENT);
            hint.setHorizontalAlignment(SwingConstants.CENTER);
            hint.setFont(hint.getFont().deriveFont(Font.PLAIN, 11.5f));
            stack.add(hint);
        }

        outer.add(stack);
        return outer;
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
        copyResponseButton.addActionListener(e -> copyResponseToClipboard());

        bodyTypeBox.addActionListener(e -> {
            onBodyTypeChanged();
            markDirty();
            refreshRequestTabBadges();
        });
        formatBodyButton.addActionListener(e -> formatRequestBody());
        methodBox.addActionListener(e -> {
            updateMethodBoxColor();
            markDirty();
        });

        DocumentListener docListener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                markDirty();
                refreshRequestTabBadges();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                markDirty();
                refreshRequestTabBadges();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                markDirty();
                refreshRequestTabBadges();
            }
        };
        urlField.getDocument().addDocumentListener(docListener);
        requestBodyArea.getDocument().addDocumentListener(docListener);

        paramsModel.addTableModelListener(e -> {
            markDirty();
            refreshRequestTabBadges();
        });
        headersModel.addTableModelListener(e -> {
            markDirty();
            refreshRequestTabBadges();
        });
        formModel.addTableModelListener(e -> {
            markDirty();
            refreshRequestTabBadges();
        });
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
            updateMethodBoxColor();
            dirty = false;
        } finally {
            loading = false;
        }
        refreshRequestTabBadges();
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
        responseState = ResponseState.SENDING;
        lastStatusText = "SENDING...";
        applyStatusPillStyle();
        timePill.setVisible(false);
        sizePill.setVisible(false);
        protocolPill.setVisible(false);

        String warning = unresolved.isEmpty() ? "" : " | Variabel belum terdefinisi: " + unresolved;
        emitStatus("Mengirim " + resolvedRequest.method() + " " + resolvedRequest.url() + warning);

        String reqIdSnapshot = this.requestId;
        PostResponseHook hookSnapshot = this.postResponseHook;

        ActiveCall callHolder = new ActiveCall(execution, null);
        activeCallRef.set(callHolder);

        Future<?> future = requestExecutor.submit(() -> {
            try {
                HttpResponseData response = execution.execute();
                historyRepository.append(rawRequest, response, null);

                String automationSummary = "";
                if (hookSnapshot != null && reqIdSnapshot != null && !reqIdSnapshot.isBlank()) {
                    try {
                        String res = hookSnapshot.onResponse(reqIdSnapshot, response);
                        if (res != null && !res.isBlank()) {
                            automationSummary = " | " + res;
                        }
                    } catch (Exception hookEx) {
                        log.warn("Gagal menjalankan post-response automation untuk request {}: {}",
                                reqIdSnapshot, hookEx.getMessage());
                    }
                }

                String finalNote = warning + automationSummary;
                SwingUtilities.invokeLater(() -> {
                    onHistoryUpdated.run();
                    if (activeCallRef.compareAndSet(callHolder, null)) {
                        displayResponse(response, finalNote);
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
        updateMethodBoxColor();
        methodBox.repaint();

        Color borderColor = dark ? new Color(0x313846) : new Color(0xD8DEE9);
        Color barBg = dark ? new Color(0x1E232D) : new Color(0xF8FAFC);
        Color titleFg = dark ? new Color(0xCBD5E1) : new Color(0x334155);
        Color mutedFg = dark ? new Color(0x94A3B8) : new Color(0x64748B);
        Color hintFg = dark ? new Color(0x64748B) : new Color(0x94A3B8);

        if (metricBarPanel != null) {
            metricBarPanel.setBackground(barBg);
            metricBarPanel.setBorder(new CompoundBorder(
                    new MatteBorder(1, 0, 1, 0, borderColor),
                    new EmptyBorder(1, 6, 1, 6)
            ));
        }

        noneBodyTitle.setForeground(titleFg);
        noneBodySubtitle.setForeground(mutedFg);
        emptyRespTitle.setForeground(titleFg);
        emptyRespSubtitle.setForeground(mutedFg);
        emptyRespHint.setForeground(hintFg);
        statusLineLabel.setForeground(mutedFg);

        applyStatusPillStyle();
        applyMetaPillStyle();
    }

    public String getTabTitle() {
        String base = getBaseTitle();
        return dirty ? "* " + base : base;
    }

    public String getBaseTitle() {
        if (savedName != null && !savedName.isBlank()) {
            return savedName;
        }
        HttpMethod method = getSelectedMethod();
        String url = urlField.getText() == null ? "" : urlField.getText().trim();
        String compact = url.replaceFirst("^https?://", "");
        if (compact.isBlank()) {
            return method.name() + " Request Baru";
        }
        String combined = method.name() + " " + compact;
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

    private void refreshRequestTabBadges() {
        SwingUtilities.invokeLater(() -> {
            if (requestTabs.getTabCount() < 4) {
                return;
            }
            int paramCount = countActiveRows(paramsModel);
            int headerCount = countActiveRows(headersModel);

            requestTabs.setTitleAt(0, paramCount > 0 ? "Params (" + paramCount + ")" : "Params");
            requestTabs.setTitleAt(1, headerCount > 0 ? "Headers (" + headerCount + ")" : "Headers");

            BodyType bodyType = (BodyType) bodyTypeBox.getSelectedItem();
            boolean hasBody = false;
            if (bodyType == BodyType.FORM_URLENCODED) {
                hasBody = countActiveRows(formModel) > 0;
            } else if (bodyType != null && bodyType != BodyType.NONE) {
                String txt = requestBodyArea.getText();
                hasBody = txt != null && !txt.isBlank();
            }
            requestTabs.setTitleAt(2, hasBody ? "Body \u2022" : "Body");

            AuthConfig authCfg = authPanel.getAuthConfig();
            boolean hasAuth = authCfg != null && !authCfg.equals(AuthConfig.none());
            requestTabs.setTitleAt(3, hasAuth ? "Auth \u2022" : "Auth");
        });
    }

    private static int countActiveRows(KeyValueTableModel model) {
        int count = 0;
        for (KeyValuePair pair : model.getRows()) {
            if (pair != null && pair.isActive()) {
                count++;
            }
        }
        return count;
    }

    private void displayResponse(HttpResponseData response, String warning) {
        this.lastResponse = response;
        this.lastSyntaxStyle = ResponseFormatter.detectSyntaxStyle(response.contentType(), response.body());
        this.responseState = ResponseState.SUCCESS;
        this.lastStatusText = response.statusLine();

        applyStatusPillStyle();

        timePill.setText(String.format(Locale.US, "%.1f ms", response.elapsedMillis()));
        timePill.setVisible(true);

        sizePill.setText(ResponseFormatter.formatBytes(response.sizeBytes())
                + (response.truncated() ? " (preview 5 MB)" : ""));
        sizePill.setVisible(true);

        String proto = response.protocolVersion();
        if (proto != null && !proto.isBlank()) {
            protocolPill.setText(proto);
            protocolPill.setVisible(true);
        } else {
            protocolPill.setVisible(false);
        }
        applyMetaPillStyle();

        List<KeyValuePair> respHeaders = response.headers();
        responseHeadersModel.setRows(respHeaders);
        responseTabs.setTitleAt(1, respHeaders != null && !respHeaders.isEmpty()
                ? "Headers (" + respHeaders.size() + ")"
                : "Headers");

        responseBodyCardLayout.show(responseBodyCardPanel, "CONTENT");
        copyResponseButton.setEnabled(true);
        renderResponseBody();

        emitStatus("Selesai (" + response.statusCode() + ")"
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

    private void copyResponseToClipboard() {
        String text = responseBodyArea.getText();
        if (text == null || text.isEmpty()) {
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        copyResponseButton.setText("Copied!");
        emitStatus("Response disalin ke clipboard.");

        if (copyResetTimer != null && copyResetTimer.isRunning()) {
            copyResetTimer.stop();
        }
        copyResetTimer = new Timer(1500, e -> copyResponseButton.setText("Copy"));
        copyResetTimer.setRepeats(false);
        copyResetTimer.start();
    }

    private void showCancelled() {
        this.responseState = ResponseState.CANCELLED;
        this.lastStatusText = "CANCELLED";
        applyStatusPillStyle();
        emitStatus("Request dibatalkan.");
    }

    private void showError(String label, String detail) {
        this.lastResponse = null;
        this.responseState = ResponseState.ERROR;
        this.lastStatusText = label;

        applyStatusPillStyle();
        timePill.setVisible(false);
        sizePill.setVisible(false);
        protocolPill.setVisible(false);

        responseBodyCardLayout.show(responseBodyCardPanel, "CONTENT");
        responseBodyArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        responseBodyArea.setText(detail == null ? label : detail);
        responseBodyArea.setCaretPosition(0);
        copyResponseButton.setEnabled(true);

        responseHeadersModel.setRows(List.of());
        responseTabs.setTitleAt(1, "Headers");

        emitStatus(label + (detail != null ? ": " + detail : ""));
    }

    private void emitStatus(String message) {
        statusLineLabel.setText(message);
        StatusListener listener = this.statusListener;
        if (listener != null) {
            listener.onStatus(message);
        }
    }

    private void setBusyState(boolean busy) {
        sendButton.setEnabled(!busy);
        sendButton.setText(busy ? "Sending..." : "Send");
        cancelButton.setEnabled(busy);
        cancelButton.setVisible(busy);
        if (cancelButton.getParent() != null) {
            cancelButton.getParent().revalidate();
            cancelButton.getParent().repaint();
        }
    }

    private void updateMethodBoxColor() {
        methodBox.setForeground(methodColor(getSelectedMethod(), darkMode));
    }

    private void applyStatusPillStyle() {
        Color fg;
        switch (responseState) {
            case EMPTY -> fg = darkMode ? new Color(0x94A3B8) : new Color(0x475569);
            case SENDING -> fg = darkMode ? new Color(0x60A5FA) : new Color(0x1D4ED8);
            case CANCELLED -> fg = darkMode ? new Color(0xFBBF24) : new Color(0xB45309);
            case ERROR -> fg = darkMode ? new Color(0xF87171) : new Color(0xB91C1C);
            case SUCCESS -> fg = lastResponse != null
                    ? colorForStatus(lastResponse.statusCode())
                    : (darkMode ? new Color(0x4ADE80) : new Color(0x15803D));
            default -> fg = darkMode ? new Color(0x94A3B8) : new Color(0x475569);
        }
        Color bg = new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), darkMode ? 42 : 28);
        statusPill.configure(lastStatusText, fg, bg);
    }

    private void applyMetaPillStyle() {
        Color fg = darkMode ? new Color(0xCBD5E1) : new Color(0x334155);
        Color bg = darkMode ? new Color(0x2D3544) : new Color(0xE2E8F0);
        timePill.configure(timePill.getText(), fg, bg);
        sizePill.configure(sizePill.getText(), fg, bg);
        protocolPill.configure(protocolPill.getText(), fg, bg);
    }

    private Color colorForStatus(int code) {
        if (code >= 200 && code < 300) {
            return darkMode ? new Color(0x4ADE80) : new Color(0x15803D);
        }
        if (code >= 300 && code < 400) {
            return darkMode ? new Color(0x60A5FA) : new Color(0x1D4ED8);
        }
        if (code >= 400 && code < 500) {
            return darkMode ? new Color(0xFBBF24) : new Color(0xB45309);
        }
        return darkMode ? new Color(0xF87171) : new Color(0xB91C1C);
    }

    private static Color methodColor(HttpMethod method, boolean dark) {
        if (method == null) {
            return dark ? new Color(0x94A3B8) : new Color(0x475569);
        }
        return switch (method) {
            case GET -> dark ? new Color(0x4ADE80) : new Color(0x15803D);
            case POST -> dark ? new Color(0xFBBF24) : new Color(0xB45309);
            case PUT -> dark ? new Color(0x60A5FA) : new Color(0x1D4ED8);
            case PATCH -> dark ? new Color(0xC084FC) : new Color(0x7E22CE);
            case DELETE -> dark ? new Color(0xF87171) : new Color(0xB91C1C);
            default -> dark ? new Color(0x94A3B8) : new Color(0x475569);
        };
    }

    private JTable createEditableTable(KeyValueTableModel model) {
        JTable table = new JTable(model);
        table.setRowHeight(26);
        table.setFillsViewportHeight(true);
        table.getColumnModel().getColumn(0).setMaxWidth(60);
        table.getColumnModel().getColumn(0).setPreferredWidth(50);
        return table;
    }

    private JPanel wrapEditableTable(JTable table, KeyValueTableModel model) {
        JPanel wrapper = new JPanel(new BorderLayout(0, 6));
        wrapper.setBorder(new EmptyBorder(6, 4, 4, 4));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        buttons.setOpaque(false);

        JButton addBtn = new JButton("+ Tambah");
        addBtn.setFocusable(false);
        addBtn.putClientProperty(
                FlatClientProperties.BUTTON_TYPE,
                FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON
        );

        JButton removeBtn = new JButton("- Hapus");
        removeBtn.setFocusable(false);
        removeBtn.putClientProperty(
                FlatClientProperties.BUTTON_TYPE,
                FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON
        );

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

    private static final class PillLabel extends JLabel {
        private Color pillBg = new Color(0x334155);

        PillLabel(String text) {
            super(text);
            setOpaque(false);
            setHorizontalAlignment(CENTER);
            setBorder(new EmptyBorder(3, 9, 3, 9));
        }

        void configure(String text, Color fg, Color bg) {
            setText(text);
            setForeground(fg);
            this.pillBg = bg;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(pillBg);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    @FunctionalInterface
    public interface VariablesSupplier {
        Map<String, String> get();
    }

    @FunctionalInterface
    public interface PostResponseHook {
        String onResponse(String requestId, HttpResponseData response);
    }

    @FunctionalInterface
    public interface StatusListener {
        void onStatus(String message);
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
        refreshRequestTabBadges();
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
            updateMethodBoxColor();
            dirty = true;
        } finally {
            loading = false;
        }
        refreshRequestTabBadges();
        onTabMetaChanged.run();
    }
}