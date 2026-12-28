package com.apiclient.ui;

import com.apiclient.automation.AutomationMetaStore;
import com.apiclient.automation.ChainRunReport.ChainStepSpec;
import com.apiclient.automation.ChainRunner;
import com.apiclient.core.BodyType;
import com.apiclient.core.CoreRequestEngine;
import com.apiclient.core.HttpMethod;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.core.KeyValuePair;
import com.apiclient.io.CollectionPortModel.ImportReport;
import com.apiclient.io.CollectionPortModel.ImportedCollection;
import com.apiclient.io.CollectionPortModel.ImportedFolder;
import com.apiclient.io.CollectionPortModel.ImportedRequest;
import com.apiclient.io.CurlParser.ParsedCurlResult;
import com.apiclient.security.AuthApplier;
import com.apiclient.security.AuthConfig;
import com.apiclient.security.SecretStore;
import com.apiclient.storage.HistoryRepository;
import com.apiclient.storage.SavedRequest;
import com.apiclient.storage.VariableResolver;
import com.apiclient.storage.WorkspaceState;
import com.apiclient.stress.StressTestOrchestrator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.AbstractAction;
import javax.swing.Box;
import javax.swing.DefaultListModel;
import javax.swing.DropMode;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainFrame extends JFrame {

    private static final Logger log = LoggerFactory.getLogger(MainFrame.class);

    private final CoreRequestEngine engine;
    private final HistoryRepository historyRepository;
    private final SecretStore secretStore;
    private final WorkspaceBridge bridge;
    private final AuthMetaStore authMetaStore;
    private final Path workspaceStateFile;
    private final Path appSettingsFile;
    private final AutomationMetaStore automationMetaStore;

    private final ExecutorService requestExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "apiclient-http-worker");
        t.setDaemon(true);
        return t;
    });

    private boolean darkMode;
    private boolean updatingEnvBox;
    private boolean updatingTheme;
    private boolean exiting;
    private final JTextField collectionSearchField = new JTextField();
    private List<HistoryItem> allHistory = new ArrayList<>();

    // Top controls
    private JToolBar mainToolbar;
    private final JComboBox<EnvOption> envBox = new JComboBox<>();
    private final JToggleButton themeToggle = new JToggleButton();

    // Sidebar - Collections
    private final DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("Collections");
    private final DefaultTreeModel treeModel = new DefaultTreeModel(rootNode);
    private final JTree collectionTree = new JTree(treeModel);

    // Sidebar - History
    private final JTextField historySearchField = new JTextField();
    private final DefaultListModel<HistoryItem> historyListModel = new DefaultListModel<>();
    private final JList<HistoryItem> historyList = new JList<>(historyListModel);

    // Center tabs & status
    private final JTabbedPane requestTabsPane = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
    private JPanel statusBarPanel;
    private final JLabel statusLabel = new JLabel("Siap. Gunakan {{variabel}} di URL, Header, Params, atau Body.");
    private final JLabel secretBackendLabel = new JLabel();

    public MainFrame(
            CoreRequestEngine engine,
            HistoryRepository historyRepository,
            SecretStore secretStore,
            Path workspaceDir,
            WorkspaceBridge bridge,
            WorkspaceState initialState
    ) {
        super("APIClient Desktop");
        WorkspaceState state = initialState == null ? WorkspaceState.defaults() : initialState;

        this.engine = engine;
        this.historyRepository = historyRepository;
        this.secretStore = secretStore;
        this.bridge = bridge;
        this.authMetaStore = new AuthMetaStore(workspaceDir.resolve("auth-meta.json"));
        this.workspaceStateFile = workspaceDir.resolve("workspace-state.json");
        this.appSettingsFile = workspaceDir.resolve("app-settings.json");
        this.automationMetaStore = new AutomationMetaStore(workspaceDir.resolve("automation-meta.json"));
        this.darkMode = state.darkMode();

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(980, 640));
        restoreWindowBounds(state);

        setJMenuBar(buildMenuBar());
        buildLayout();
        bindEvents();
        installShortcuts();

        refreshEnvironments(state.activeEnvironmentId());
        refreshCollectionsTree();
        refreshHistory();

        restoreOpenTabs(state);
        applyTheme(darkMode);
        updateSecretBackendLabel();
    }

    private JMenuBar buildMenuBar() {
        int shortcut = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JMenuBar menuBar = new JMenuBar();

        // File
        JMenu fileMenu = new JMenu("File");
        fileMenu.add(menuItem("Request Baru", KeyStroke.getKeyStroke(KeyEvent.VK_T, shortcut), this::openNewTab));
        fileMenu.add(menuItem("Simpan Request", KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcut),
                () -> saveActiveTab(false)));
        fileMenu.add(menuItem("Simpan Sebagai...",
                KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcut | InputEvent.SHIFT_DOWN_MASK),
                () -> saveActiveTab(true)));
        fileMenu.addSeparator();
        fileMenu.add(menuItem("Import cURL...", KeyStroke.getKeyStroke(KeyEvent.VK_I, shortcut),
                this::importCurl));
        fileMenu.add(menuItem("Export cURL...", KeyStroke.getKeyStroke(KeyEvent.VK_E, shortcut),
                this::exportCurl));
        fileMenu.addSeparator();
        fileMenu.add(menuItem("Import Koleksi JSON (Native / Postman v2.1)...", null, this::importCollectionJson));
        fileMenu.add(menuItem("Export Koleksi Terpilih (Native JSON)...", null,
                () -> exportSelectedCollection(false)));
        fileMenu.add(menuItem("Export Koleksi Terpilih (Postman v2.1)...", null,
                () -> exportSelectedCollection(true)));
        fileMenu.addSeparator();

        JMenuItem closeCurrentItem = menuItem(
                "Tutup Tab Aktif",
                KeyStroke.getKeyStroke(KeyEvent.VK_W, shortcut),
                this::closeActiveTab
        );
        JMenuItem closeLeftItem = menuItem(
                "Tutup Tab di Sebelah Kiri",
                null,
                this::closeTabsToLeftOfActive
        );
        JMenuItem closeRightItem = menuItem(
                "Tutup Tab di Sebelah Kanan",
                null,
                this::closeTabsToRightOfActive
        );
        JMenuItem closeAllItem = menuItem(
                "Tutup Semua Tab",
                KeyStroke.getKeyStroke(KeyEvent.VK_W, shortcut | InputEvent.SHIFT_DOWN_MASK),
                this::closeAllTabs
        );

        fileMenu.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                int count = requestTabsPane.getTabCount();
                int idx = requestTabsPane.getSelectedIndex();
                closeCurrentItem.setEnabled(idx >= 0);
                closeLeftItem.setEnabled(idx > 0);
                closeRightItem.setEnabled(idx >= 0 && idx < count - 1);
                closeAllItem.setEnabled(count > 0);
            }

            @Override
            public void menuDeselected(MenuEvent e) {
            }

            @Override
            public void menuCanceled(MenuEvent e) {
            }
        });

        fileMenu.add(closeCurrentItem);
        fileMenu.add(closeLeftItem);
        fileMenu.add(closeRightItem);
        fileMenu.add(closeAllItem);
        fileMenu.addSeparator();
        fileMenu.add(menuItem("Keluar", null, this::attemptExit));

        // Request
        JMenu reqMenu = new JMenu("Request");
        reqMenu.add(menuItem("Kirim Request", KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, shortcut), () -> {
            RequestTabPanel tab = getActiveTab();
            if (tab != null) {
                tab.sendRequest();
            }
        }));
        reqMenu.add(menuItem("Batalkan Request", KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), () -> {
            RequestTabPanel tab = getActiveTab();
            if (tab != null) {
                tab.cancelActiveRequest();
            }
        }));
        reqMenu.addSeparator();
        reqMenu.add(menuItem("Buka Stress Test Dashboard", null, this::openStressTestTab));
        reqMenu.add(menuItem("Run Chain Koleksi Terpilih...", null, this::runChainForSelected));

        // Environment
        JMenu envMenu = new JMenu("Environment");
        envMenu.add(menuItem("Kelola Environment...", null, this::showEnvironmentDialog));

        // Tools
        JMenu toolsMenu = new JMenu("Tools");
        toolsMenu.add(menuItem("Base64 Encoder / Decoder...", null, () -> Base64ToolDialog.showDialog(this)));
        toolsMenu.add(menuItem("Settings...", null, this::openSettingsDialog));

        // View
        JMenu viewMenu = new JMenu("View");
        viewMenu.add(menuItem("Ganti Tema (Dark / Light)", null, () -> applyTheme(!darkMode)));

        // Help
        JMenu helpMenu = new JMenu("Help");
        helpMenu.add(menuItem("Panduan Chaining (Login & Token)...", null,
                () -> HelpGuideDialog.showDialog(this)));

        menuBar.add(fileMenu);
        menuBar.add(reqMenu);
        menuBar.add(envMenu);
        menuBar.add(viewMenu);
        menuBar.add(toolsMenu);
        menuBar.add(helpMenu);

        return menuBar;
    }

    private void buildLayout() {
        JPanel root = new JPanel(new BorderLayout());
        root.add(buildToolbar(), BorderLayout.NORTH);

        JTabbedPane sidebarTabs = new JTabbedPane();
        sidebarTabs.putClientProperty(
                FlatClientProperties.TABBED_PANE_TAB_TYPE,
                FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED
        );
        sidebarTabs.addTab("Collections", buildCollectionsPanel());
        sidebarTabs.addTab("History", buildHistoryPanel());
        sidebarTabs.setPreferredSize(new Dimension(300, 600));

        requestTabsPane.putClientProperty(
                FlatClientProperties.TABBED_PANE_TAB_TYPE,
                FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED
        );

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebarTabs, requestTabsPane);
        mainSplit.setResizeWeight(0.22);
        mainSplit.setContinuousLayout(true);
        mainSplit.setBorder(null);
        mainSplit.setDividerSize(5);

        root.add(mainSplit, BorderLayout.CENTER);
        root.add(buildStatusBar(), BorderLayout.SOUTH);

        setContentPane(root);
    }

    private JToolBar buildToolbar() {
        mainToolbar = new JToolBar();
        mainToolbar.setFloatable(false);
        mainToolbar.setOpaque(true);
        mainToolbar.setBorder(new EmptyBorder(6, 10, 6, 10));

        JButton newTabBtn = toolbarButton("New Tab", new PlusIcon(), "Request baru (Ctrl+T)");
        newTabBtn.addActionListener(e -> openNewTab());

        JButton saveBtn = toolbarButton("Save", null, "Simpan request (Ctrl+S)");
        saveBtn.addActionListener(e -> saveActiveTab(false));

        JButton importCurlBtn = toolbarButton("Import cURL", null, "Import perintah cURL (Ctrl+I)");
        importCurlBtn.addActionListener(e -> importCurl());

        JButton exportCurlBtn = toolbarButton("Export cURL", null, "Export ke cURL (Ctrl+E)");
        exportCurlBtn.addActionListener(e -> exportCurl());

        JButton stressBtn = toolbarButton("Stress Test", new BoltIcon(), "Buka Stress Test Dashboard");
        stressBtn.addActionListener(e -> openStressTestTab());

        JButton chainBtn = toolbarButton("Run Chain", new PlayIcon(), "Jalankan chain koleksi/folder terpilih");
        chainBtn.addActionListener(e -> runChainForSelected());

        JButton manageEnvBtn = toolbarButton("Env...", null, "Kelola Environment & Global Variables");
        manageEnvBtn.addActionListener(e -> showEnvironmentDialog());

        envBox.setMinimumSize(new Dimension(130, 30));
        envBox.setMaximumSize(new Dimension(220, 30));
        envBox.setPreferredSize(new Dimension(185, 30));

        themeToggle.putClientProperty(
                FlatClientProperties.BUTTON_TYPE,
                FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON
        );
        themeToggle.setFocusable(false);

        mainToolbar.add(newTabBtn);
        mainToolbar.add(saveBtn);
        mainToolbar.addSeparator(new Dimension(12, 20));
        mainToolbar.add(importCurlBtn);
        mainToolbar.add(exportCurlBtn);
        mainToolbar.addSeparator(new Dimension(12, 20));
        mainToolbar.add(stressBtn);
        mainToolbar.add(chainBtn);

        mainToolbar.add(Box.createHorizontalGlue());

        JLabel envLabel = new JLabel("Env: ");
        envLabel.setFont(envLabel.getFont().deriveFont(Font.BOLD, 12f));
        mainToolbar.add(envLabel);
        mainToolbar.add(envBox);
        mainToolbar.add(Box.createHorizontalStrut(4));
        mainToolbar.add(manageEnvBtn);
        mainToolbar.addSeparator(new Dimension(12, 20));
        mainToolbar.add(themeToggle);

        return mainToolbar;
    }

    private JButton toolbarButton(String text, Icon icon, String tooltip) {
        JButton btn = new JButton(text, icon);
        btn.setToolTipText(tooltip);
        btn.setFocusable(false);
        btn.putClientProperty(
                FlatClientProperties.BUTTON_TYPE,
                FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON
        );
        return btn;
    }

    private JPanel buildCollectionsPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(8, 8, 8, 6));

        collectionSearchField.putClientProperty(
                FlatClientProperties.PLACEHOLDER_TEXT, "Cari koleksi, method, atau URL...");
        collectionSearchField.putClientProperty(
                FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        collectionSearchField.putClientProperty(
                FlatClientProperties.TEXT_FIELD_LEADING_ICON, new SearchIcon());
        collectionSearchField.setToolTipText("Cari koleksi, folder, method, nama request, atau URL");

        JPanel leftActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        leftActions.setOpaque(false);
        JButton newColBtn = toolbarButton("+ Koleksi", null, "Buat koleksi baru");
        JButton newFolderBtn = toolbarButton("+ Folder", null, "Buat folder di koleksi terpilih");
        newColBtn.addActionListener(e -> createCollectionPrompt());
        newFolderBtn.addActionListener(e -> createFolderInSelected());
        leftActions.add(newColBtn);
        leftActions.add(newFolderBtn);

        JPanel rightActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        rightActions.setOpaque(false);
        JButton refreshBtn = toolbarButton("", new RefreshIcon(), "Muat ulang koleksi");
        JButton deleteBtn = toolbarButton("", new TrashIcon(), "Hapus item terpilih");
        refreshBtn.addActionListener(e -> refreshCollectionsTree());
        deleteBtn.addActionListener(e -> deleteSelectedTreeItem());
        rightActions.add(refreshBtn);
        rightActions.add(deleteBtn);

        JPanel actionsRow = new JPanel(new BorderLayout(4, 0));
        actionsRow.setOpaque(false);
        actionsRow.add(leftActions, BorderLayout.WEST);
        actionsRow.add(rightActions, BorderLayout.EAST);

        JPanel north = new JPanel(new BorderLayout(0, 6));
        north.setOpaque(false);
        north.add(collectionSearchField, BorderLayout.NORTH);
        north.add(actionsRow, BorderLayout.SOUTH);

        collectionTree.setRootVisible(false);
        collectionTree.setShowsRootHandles(true);
        collectionTree.setRowHeight(28);
        collectionTree.setCellRenderer(new CollectionTreeRenderer());
        collectionTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        installTreeDragAndDrop();

        JScrollPane scroll = new JScrollPane(collectionTree);
        scroll.setBorder(new EmptyBorder(2, 0, 0, 0));

        panel.add(north, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildHistoryPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(8, 8, 8, 6));

        historySearchField.putClientProperty(
                FlatClientProperties.PLACEHOLDER_TEXT, "Filter URL, method, atau status...");
        historySearchField.putClientProperty(
                FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        historySearchField.putClientProperty(
                FlatClientProperties.TEXT_FIELD_LEADING_ICON, new SearchIcon());
        historySearchField.setToolTipText("Filter history berdasarkan URL, method, atau status");

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        btns.setOpaque(false);
        JButton refreshBtn = toolbarButton("", new RefreshIcon(), "Refresh history");
        JButton clearBtn = toolbarButton("", new TrashIcon(), "Bersihkan seluruh history");
        refreshBtn.addActionListener(e -> refreshHistory());
        clearBtn.addActionListener(e -> clearHistory());
        btns.add(refreshBtn);
        btns.add(clearBtn);

        JPanel top = new JPanel(new BorderLayout(4, 0));
        top.setOpaque(false);
        top.add(historySearchField, BorderLayout.CENTER);
        top.add(btns, BorderLayout.EAST);

        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyList.setCellRenderer(new HistoryListRenderer());

        JScrollPane scroll = new JScrollPane(historyList);
        scroll.setBorder(new EmptyBorder(2, 0, 0, 0));

        panel.add(top, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildStatusBar() {
        statusBarPanel = new JPanel(new BorderLayout(8, 0));
        statusBarPanel.setOpaque(true);
        statusBarPanel.setBorder(new EmptyBorder(4, 10, 4, 10));

        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 11.5f));
        secretBackendLabel.setFont(secretBackendLabel.getFont().deriveFont(Font.PLAIN, 11.5f));

        statusBarPanel.add(statusLabel, BorderLayout.WEST);
        statusBarPanel.add(secretBackendLabel, BorderLayout.EAST);
        return statusBarPanel;
    }

    private void bindEvents() {
        envBox.addActionListener(e -> {
            if (updatingEnvBox) {
                return;
            }
            broadcastVariables();
            EnvOption selected = (EnvOption) envBox.getSelectedItem();
            setStatus("Environment aktif: " + (selected == null ? "Tanpa Environment" : selected.name()));
        });

        themeToggle.addActionListener(e -> {
            if (!updatingTheme) {
                applyTheme(themeToggle.isSelected());
            }
        });

        collectionTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    openSelectedTreeRequest();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowTreePopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowTreePopup(e);
            }
        });

        historySearchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                filterHistory();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                filterHistory();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                filterHistory();
            }
        });

        historyList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    HistoryItem item = historyList.getSelectedValue();
                    if (item != null && item.request() != null) {
                        RequestTabPanel tab = openNewTab();
                        tab.loadSavedRequest(item.request(), null, null, false);
                        setStatus("Membuka history: " + item.request().method() + " " + item.request().url());
                    }
                }
            }
        });

        collectionSearchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refreshCollectionsTree();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refreshCollectionsTree();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refreshCollectionsTree();
            }
        });

        requestTabsPane.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowTabPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowTabPopup(e);
            }
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                attemptExit();
            }
        });
    }

    private void installShortcuts() {
        int shortcut = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JComponent root = getRootPane();

        bindShortcut(root, "newTab", KeyStroke.getKeyStroke(KeyEvent.VK_N, shortcut), this::openNewTab);
        bindShortcut(root, "sendRequest", KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, shortcut), () -> {
            RequestTabPanel tab = getActiveTab();
            if (tab != null) {
                tab.sendRequest();
            }
        });
    }

    private static void bindShortcut(JComponent comp, String name, KeyStroke ks, Runnable action) {
        comp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ks, name);
        comp.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    // ---- Tab Management ----

    public RequestTabPanel openNewTab() {
        RequestTabPanel tab = new RequestTabPanel(
                engine,
                historyRepository,
                requestExecutor,
                this::getActiveVariables,
                darkMode,
                this::refreshTabTitles,
                this::refreshHistory
        );
        tab.setPostResponseHook(this::runAutomationForSingleRequest);
        tab.setStatusListener(this::setStatus);
        requestTabsPane.addTab(tab.getTabTitle(), tab);
        int idx = requestTabsPane.indexOfComponent(tab);
        requestTabsPane.setTabComponentAt(idx, createTabHeader(tab));
        requestTabsPane.setSelectedIndex(idx);
        refreshTabTitles();
        return tab;
    }

    public void openStressTestTab() {
        RequestTabPanel activeTab = getActiveTab();
        int defaultIdx = 0;

        List<RequestTabPanel> initialTabs = new ArrayList<>();
        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof RequestTabPanel tab) {
                if (tab == activeTab) {
                    defaultIdx = initialTabs.size();
                }
                initialTabs.add(tab);
            }
        }

        StressTestPanel.TargetListSupplier targetSupplier = () -> {
            List<StressTestPanel.TargetOption> options = new ArrayList<>();
            for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
                Component comp = requestTabsPane.getComponentAt(i);
                if (comp instanceof RequestTabPanel tab) {
                    HttpRequestData preview = resolveRequestVariables(tab.buildRequestData());
                    String url = preview.url() == null ? "" : preview.url().trim();
                    String label = tab.getBaseTitle() + "  —  " + preview.method().name() + " " + url;
                    options.add(new StressTestPanel.TargetOption(
                            label,
                            () -> AuthApplier.apply(
                                    resolveRequestVariables(tab.buildRequestData()),
                                    tab.getAuthConfig()
                            )
                    ));
                }
            }
            return options;
        };

        StressTestPanel.RunnerFactory runnerFactory = req -> () -> {
            CoreRequestEngine.RequestExecution exec = engine.prepare(req);
            HttpResponseData resp = exec.execute();
            return new StressTestOrchestrator.RequestResult(resp.statusCode(), resp.sizeBytes());
        };

        StressTestPanel stressPanel = new StressTestPanel(targetSupplier, defaultIdx, runnerFactory);
        String title = "Stress Test";
        requestTabsPane.addTab(title, stressPanel);
        int idx = requestTabsPane.indexOfComponent(stressPanel);
        requestTabsPane.setTabComponentAt(idx, createClosableTabHeader(title, stressPanel::emergencyStop, stressPanel));
        requestTabsPane.setSelectedIndex(idx);
        setStatus("Stress Test Dashboard dibuka.");
    }

    public void flushEnvOverridesToGlobal(Map<String, String> envOverrides) {
        if (envOverrides == null || envOverrides.isEmpty()) {
            return;
        }
        EnvironmentItem global = bridge.loadGlobalEnvironment();
        Map<String, KeyValuePair> merged = new LinkedHashMap<>();
        if (global != null) {
            for (KeyValuePair kv : global.variables()) {
                merged.put(kv.key(), kv);
            }
        }
        for (Map.Entry<String, String> entry : envOverrides.entrySet()) {
            merged.put(entry.getKey(), new KeyValuePair(true, entry.getKey(), entry.getValue()));
        }
        bridge.saveGlobalEnvironment(
                new EnvironmentItem("global", "Global", List.copyOf(merged.values()))
        );
        SwingUtilities.invokeLater(() -> refreshEnvironments(null));
    }

    public String runAutomationForSingleRequest(String requestId, HttpResponseData response) {
        if (requestId == null || requestId.isBlank() || response == null) {
            return "";
        }
        AutomationMetaStore.AutomationSpec spec = automationMetaStore.get(requestId);
        if (spec.assertions().isEmpty() && spec.extractors().isEmpty()) {
            return "";
        }

        com.apiclient.automation.RuntimeVariableScope scope =
                new com.apiclient.automation.RuntimeVariableScope(getActiveVariables());
        com.apiclient.automation.AutomationEvaluator evaluator =
                new com.apiclient.automation.AutomationEvaluator();
        com.apiclient.automation.AutomationEvaluator.PostResponseOutcome outcome =
                evaluator.evaluateResponse(response, spec.assertions(), spec.extractors(), scope);

        Map<String, String> envOverrides = scope.snapshotEnvOverrides();
        if (!envOverrides.isEmpty()) {
            flushEnvOverridesToGlobal(envOverrides);
        }

        int passCount = 0;
        for (com.apiclient.automation.AssertionRule.AssertionResult a : outcome.assertions()) {
            if (a.passed()) {
                passCount++;
            }
        }

        StringBuilder msg = new StringBuilder();
        if (!outcome.assertions().isEmpty()) {
            msg.append("Assertions: ").append(passCount).append("/").append(outcome.assertions().size());
        }
        if (!envOverrides.isEmpty()) {
            if (!msg.isEmpty()) {
                msg.append(" | ");
            }
            msg.append("Saved to Env: ").append(String.join(", ", envOverrides.keySet()));
        }
        String summary = msg.toString();
        if (!summary.isBlank()) {
            setStatus(summary);
        }
        return summary;
    }

    public void openChainRunnerTab(String targetName, List<ChainStepSpec> steps) {
        ChainRunner.EnvFlushCallback flushCb = this::flushEnvOverridesToGlobal;

        ChainRunnerPanel panel = new ChainRunnerPanel(
                engine,
                targetName,
                steps,
                this::getActiveVariables,
                req -> loadAuthForRequest(req.id()),
                flushCb
        );
        String title = "Chain: " + targetName;
        requestTabsPane.addTab(title, panel);
        int idx = requestTabsPane.indexOfComponent(panel);
        requestTabsPane.setTabComponentAt(idx, createClosableTabHeader(title, panel::emergencyStop, panel));
        requestTabsPane.setSelectedIndex(idx);
        setStatus("Chain Runner dibuka untuk: " + targetName);
    }

    private void runChainForSelected() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null || data.collectionId() == null) {
            List<CollectionItem> cols = nonNullList(bridge.listCollections());
            if (cols.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Belum ada koleksi untuk dijalankan.",
                        "Run Chain", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            Object picked = JOptionPane.showInputDialog(
                    this,
                    "Pilih koleksi untuk dijalankan sebagai chain:",
                    "Run Chain",
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    cols.toArray(new CollectionItem[0]),
                    cols.get(0)
            );
            if (!(picked instanceof CollectionItem col)) {
                return;
            }
            data = new TreeNodeData(NodeKind.COLLECTION, col.id(), null, null, col.name(), null);
        }

        List<SavedRequestRecord> allRecords = nonNullList(bridge.listRequests(data.collectionId()));
        List<ChainStepSpec> steps = new ArrayList<>();
        String folderPath = data.label();

        if (data.kind() == NodeKind.FOLDER && data.folderId() != null) {
            Set<String> allowedFolders = collectDescendantFolderIds(data.collectionId(), data.folderId());
            for (SavedRequestRecord rec : allRecords) {
                if (rec.folderId() != null && allowedFolders.contains(rec.folderId())) {
                    AutomationMetaStore.AutomationSpec spec = automationMetaStore.get(rec.request().id());
                    steps.add(new ChainStepSpec(
                            folderPath, rec.request(), spec.assertions(), spec.extractors())
                    );
                }
            }
        } else {
            for (SavedRequestRecord rec : allRecords) {
                AutomationMetaStore.AutomationSpec spec = automationMetaStore.get(rec.request().id());
                steps.add(new ChainStepSpec(
                        folderPath, rec.request(), spec.assertions(), spec.extractors())
                );
            }
        }

        if (steps.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Tidak ada request pada target yang dipilih.",
                    "Run Chain", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        openChainRunnerTab(folderPath, steps);
    }

    private JPanel createClosableTabHeader(String title, Runnable onCloseStop, Component tabComponent) {
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 1));
        header.setOpaque(false);

        JLabel titleLabel = new JLabel(title);
        JButton closeBtn = createCloseTabButton("Tutup tab", () -> {
            if (onCloseStop != null) {
                onCloseStop.run();
            }
            int idx = requestTabsPane.indexOfComponent(tabComponent);
            if (idx >= 0) {
                requestTabsPane.removeTabAt(idx);
            }
            if (requestTabsPane.getTabCount() == 0) {
                openNewTab();
            }
        });

        header.add(titleLabel);
        header.add(closeBtn);
        return header;
    }

    private JPanel createTabHeader(RequestTabPanel tab) {
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 1));
        header.setOpaque(false);

        JLabel methodLabel = new JLabel();
        methodLabel.setFont(methodLabel.getFont().deriveFont(Font.BOLD, 10.5f));
        updateTabMethodLabel(methodLabel, tab);

        JLabel titleLabel = new JLabel(tab.getTabTitle());
        JButton closeBtn = createCloseTabButton("Tutup tab", () -> closeTab(tab));

        header.add(methodLabel);
        header.add(titleLabel);
        header.add(closeBtn);
        return header;
    }

    private JButton createCloseTabButton(String tooltip, Runnable action) {
        JButton btn = new JButton(new CloseIcon());
        btn.setFocusable(false);
        btn.setToolTipText(tooltip);
        btn.setMargin(new Insets(2, 2, 2, 2));
        btn.putClientProperty(
                FlatClientProperties.BUTTON_TYPE,
                FlatClientProperties.BUTTON_TYPE_BORDERLESS
        );
        btn.addActionListener(e -> action.run());
        return btn;
    }

    private void refreshTabTitles() {
        SwingUtilities.invokeLater(() -> {
            for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
                Component comp = requestTabsPane.getComponentAt(i);
                if (comp instanceof RequestTabPanel tab) {
                    String title = tab.getTabTitle();
                    requestTabsPane.setTitleAt(i, title);
                    Component header = requestTabsPane.getTabComponentAt(i);
                    if (header instanceof JPanel panel && panel.getComponentCount() >= 2
                            && panel.getComponent(0) instanceof JLabel methodLbl
                            && panel.getComponent(1) instanceof JLabel titleLbl) {
                        updateTabMethodLabel(methodLbl, tab);
                        titleLbl.setText(title);
                    }
                }
            }
        });
    }

    private void updateTabMethodLabel(JLabel lbl, RequestTabPanel tab) {
        HttpMethod method = tab.getSelectedMethod();
        if (method == null) {
            lbl.setText("");
            return;
        }
        lbl.setText(shortMethodLabel(method));
        lbl.setForeground(methodColor(method, darkMode));
    }

    private RequestTabPanel getActiveTab() {
        Component comp = requestTabsPane.getSelectedComponent();
        return comp instanceof RequestTabPanel tab ? tab : null;
    }

    private void maybeShowTabPopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int idx = requestTabsPane.indexAtLocation(e.getX(), e.getY());
        if (idx < 0) {
            return;
        }
        Component anchor = requestTabsPane.getComponentAt(idx);
        int count = requestTabsPane.getTabCount();

        JPopupMenu popup = new JPopupMenu();

        JMenuItem closeCurrentItem = menuItem("Tutup Tab Ini", null,
                () -> closeTabs(List.of(anchor), anchor));
        JMenuItem closeLeftItem = menuItem("Tutup Tab di Sebelah Kiri", null,
                () -> closeTabsToLeftOf(anchor));
        JMenuItem closeRightItem = menuItem("Tutup Tab di Sebelah Kanan", null,
                () -> closeTabsToRightOf(anchor));
        JMenuItem closeAllItem = menuItem("Tutup Semua Tab", null,
                this::closeAllTabs);

        closeLeftItem.setEnabled(idx > 0);
        closeRightItem.setEnabled(idx < count - 1);
        closeAllItem.setEnabled(count > 0);

        popup.add(closeCurrentItem);
        popup.addSeparator();
        popup.add(closeLeftItem);
        popup.add(closeRightItem);
        popup.add(closeAllItem);
        popup.show(requestTabsPane, e.getX(), e.getY());
    }

    private void closeActiveTab() {
        Component comp = requestTabsPane.getSelectedComponent();
        if (comp != null) {
            closeTabs(List.of(comp), comp);
        }
    }

    private void closeTabsToLeftOfActive() {
        Component comp = requestTabsPane.getSelectedComponent();
        if (comp != null) {
            closeTabsToLeftOf(comp);
        }
    }

    private void closeTabsToRightOfActive() {
        Component comp = requestTabsPane.getSelectedComponent();
        if (comp != null) {
            closeTabsToRightOf(comp);
        }
    }

    private void closeTabsToLeftOf(Component anchor) {
        int anchorIdx = requestTabsPane.indexOfComponent(anchor);
        if (anchorIdx <= 0) {
            return;
        }
        List<Component> targets = new ArrayList<>();
        for (int i = 0; i < anchorIdx; i++) {
            targets.add(requestTabsPane.getComponentAt(i));
        }
        closeTabs(targets, anchor);
    }

    private void closeTabsToRightOf(Component anchor) {
        int anchorIdx = requestTabsPane.indexOfComponent(anchor);
        int count = requestTabsPane.getTabCount();
        if (anchorIdx < 0 || anchorIdx >= count - 1) {
            return;
        }
        List<Component> targets = new ArrayList<>();
        for (int i = anchorIdx + 1; i < count; i++) {
            targets.add(requestTabsPane.getComponentAt(i));
        }
        closeTabs(targets, anchor);
    }

    private void closeAllTabs() {
        int count = requestTabsPane.getTabCount();
        if (count == 0) {
            return;
        }
        List<Component> targets = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            targets.add(requestTabsPane.getComponentAt(i));
        }
        closeTabs(targets, null);
    }

    private boolean closeTab(RequestTabPanel tab) {
        return closeTabs(List.of(tab), tab);
    }

    private boolean closeTabs(List<Component> targets, Component anchor) {
        if (targets == null || targets.isEmpty()) {
            return true;
        }

        // Tahap 1: Konfirmasi semua tab dirty sebelum menghentikan proses atau menutup tab.
        for (Component comp : targets) {
            if (comp instanceof RequestTabPanel tab && tab.isDirty()) {
                requestTabsPane.setSelectedComponent(tab);
                int choice = JOptionPane.showConfirmDialog(
                        this,
                        "Tab \"" + tab.getBaseTitle() + "\" memiliki perubahan belum disimpan.\nSimpan sebelum menutup?",
                        "Perubahan Belum Disimpan",
                        JOptionPane.YES_NO_CANCEL_OPTION,
                        JOptionPane.WARNING_MESSAGE
                );
                if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) {
                    return false;
                }
                if (choice == JOptionPane.YES_OPTION && !saveTab(tab, false)) {
                    return false;
                }
            }
        }

        Component activeBefore = requestTabsPane.getSelectedComponent();
        boolean activeClosed = activeBefore != null && targets.contains(activeBefore);

        // Tahap 2: Hentikan request/worker aktif lalu hapus semua tab target.
        int closedCount = 0;
        for (Component comp : targets) {
            int idx = requestTabsPane.indexOfComponent(comp);
            if (idx < 0) {
                continue;
            }
            stopTabActivity(comp);
            requestTabsPane.removeTabAt(idx);
            closedCount++;
        }

        if (requestTabsPane.getTabCount() == 0) {
            openNewTab();
        } else if (activeClosed && anchor != null && requestTabsPane.indexOfComponent(anchor) >= 0) {
            requestTabsPane.setSelectedComponent(anchor);
        }

        if (closedCount > 1) {
            setStatus(closedCount + " tab ditutup.");
        }
        return true;
    }

    private void stopTabActivity(Component comp) {
        if (comp instanceof RequestTabPanel tab) {
            tab.cancelActiveRequest();
        } else if (comp instanceof StressTestPanel stressPanel) {
            stressPanel.emergencyStop();
        } else if (comp instanceof ChainRunnerPanel chainPanel) {
            chainPanel.emergencyStop();
        }
    }

    // ---- Save & Auth Persistence ----

    private void saveActiveTab(boolean forceSaveAs) {
        RequestTabPanel tab = getActiveTab();
        if (tab != null) {
            saveTab(tab, forceSaveAs);
        }
    }

    private boolean saveTab(RequestTabPanel tab, boolean forceSaveAs) {
        if (!forceSaveAs && tab.getCollectionId() != null && tab.getRequestId() != null) {
            SavedRequest req = tab.toSavedRequest(tab.getSavedName());
            SavedRequest saved = bridge.saveRequest(tab.getCollectionId(), tab.getFolderId(), req);
            saveAuthForRequest(saved.id(), tab.getAuthConfig());
            tab.bindSavedIdentity(tab.getCollectionId(), tab.getFolderId(), saved.id(), saved.name());
            refreshCollectionsTree();
            setStatus("Tersimpan: " + saved.name());
            return true;
        }

        List<CollectionItem> collections = nonNullList(bridge.listCollections());
        if (collections.isEmpty()) {
            String newColName = JOptionPane.showInputDialog(this,
                    "Belum ada koleksi. Masukkan nama koleksi baru:", "Buat Koleksi", JOptionPane.PLAIN_MESSAGE);
            if (newColName == null || newColName.isBlank()) {
                return false;
            }
            CollectionItem created = bridge.createCollection(newColName.trim(), "");
            collections = List.of(created);
        }

        JComboBox<CollectionItem> colBox = new JComboBox<>(collections.toArray(new CollectionItem[0]));
        JComboBox<FolderOption> folderBox = new JComboBox<>();
        JTextField nameField = new JTextField(tab.getBaseTitle(), 26);

        Runnable reloadFolders = () -> {
            folderBox.removeAllItems();
            folderBox.addItem(new FolderOption(null, "(Root koleksi)"));
            CollectionItem col = (CollectionItem) colBox.getSelectedItem();
            if (col != null) {
                for (FolderItem f : nonNullList(bridge.listFolders(col.id()))) {
                    folderBox.addItem(new FolderOption(f.id(), f.name()));
                }
            }
        };
        colBox.addActionListener(e -> reloadFolders.run());
        reloadFolders.run();

        JPanel form = new JPanel(new GridBagLayout());
        addFormRow(form, 0, "Nama Request:", nameField);
        addFormRow(form, 1, "Koleksi:", colBox);
        addFormRow(form, 2, "Folder:", folderBox);

        int choice = JOptionPane.showConfirmDialog(this, form, "Simpan Request",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return false;
        }

        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Nama request wajib diisi.", "Validasi", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        CollectionItem targetCol = (CollectionItem) colBox.getSelectedItem();
        FolderOption targetFolder = (FolderOption) folderBox.getSelectedItem();
        if (targetCol == null) {
            return false;
        }
        String folderId = targetFolder == null ? null : targetFolder.id();

        SavedRequest raw = SavedRequest.fromRequestData(null, name, tab.buildRequestData());
        SavedRequest saved = bridge.saveRequest(targetCol.id(), folderId, raw);
        saveAuthForRequest(saved.id(), tab.getAuthConfig());
        tab.bindSavedIdentity(targetCol.id(), folderId, saved.id(), saved.name());
        refreshCollectionsTree();
        setStatus("Tersimpan ke koleksi \"" + targetCol.name() + "\": " + saved.name());
        return true;
    }

    private void saveAuthForRequest(String requestId, AuthConfig auth) {
        if (requestId == null || requestId.isBlank()) {
            return;
        }
        AuthConfig safe = auth == null ? AuthConfig.none() : auth;
        try {
            authMetaStore.put(requestId, safe.withoutSecrets());
        } catch (IOException ex) {
            log.warn("Gagal menyimpan metadata auth untuk request {}: {}", requestId, ex.getMessage());
        }
        AuthApplier.saveSecrets(secretStore, "req:" + requestId, safe);
    }

    private AuthConfig loadAuthForRequest(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return AuthConfig.none();
        }
        AuthConfig meta = authMetaStore.get(requestId);
        return AuthApplier.loadSecrets(secretStore, "req:" + requestId, meta);
    }

    private void deleteAuthForRequest(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return;
        }
        try {
            authMetaStore.delete(requestId);
        } catch (IOException ex) {
            log.warn("Gagal menghapus metadata auth untuk request {}: {}", requestId, ex.getMessage());
        }
        String prefix = "req:" + requestId;
        deleteSecretQuietly(prefix + ":apiKeyValue");
        deleteSecretQuietly(prefix + ":basicPassword");
        deleteSecretQuietly(prefix + ":bearerToken");
        deleteSecretQuietly(prefix + ":oauthClientSecret");
        deleteSecretQuietly(prefix + ":oauthAccessToken");
    }

    private void deleteSecretQuietly(String key) {
        try {
            secretStore.delete(key);
        } catch (Exception ex) {
            log.warn("Gagal menghapus secret {}: {}", key, ex.getMessage());
        }
    }

    // ---- cURL & Collection Import/Export ----

    private void importCurl() {
        ParsedCurlResult result = CurlDialog.showImportDialog(this);
        if (result == null) {
            return;
        }
        RequestTabPanel tab = openNewTab();
        tab.applyImportedCurl(result.request(), result.auth());
        setStatus("cURL berhasil di-import ke tab baru.");
    }

    private void exportCurl() {
        RequestTabPanel tab = getActiveTab();
        if (tab == null) {
            return;
        }
        CurlDialog.showExportDialog(this, tab.buildRequestData(), tab.getAuthConfig());
    }

    private void importCollectionJson() {
        ImportReport report = CollectionIoHelper.chooseAndImport(this);
        if (report == null) {
            return;
        }
        ImportedCollection imported = report.collection();
        CollectionItem col = bridge.createCollection(imported.name(), imported.description());
        for (ImportedFolder folder : nonNullList(imported.folders())) {
            importFolderRecursive(col.id(), null, folder);
        }
        for (ImportedRequest req : nonNullList(imported.requests())) {
            SavedRequest raw = SavedRequest.fromRequestData(null, req.name(), req.request());
            SavedRequest saved = bridge.saveRequest(col.id(), null, raw);
            saveAuthForRequest(saved.id(), req.auth());
        }
        refreshCollectionsTree();
        setStatus("Koleksi \"" + col.name() + "\" berhasil di-import (" + report.detectedFormat() + ").");
    }

    private void importFolderRecursive(String collectionId, String parentFolderId, ImportedFolder folder) {
        FolderItem created = bridge.createFolder(collectionId, parentFolderId, folder.name());
        for (ImportedFolder sub : nonNullList(folder.subFolders())) {
            importFolderRecursive(collectionId, created.id(), sub);
        }
        for (ImportedRequest req : nonNullList(folder.requests())) {
            SavedRequest raw = SavedRequest.fromRequestData(null, req.name(), req.request());
            SavedRequest saved = bridge.saveRequest(collectionId, created.id(), raw);
            saveAuthForRequest(saved.id(), req.auth());
        }
    }

    private void exportSelectedCollection(boolean postmanV21) {
        CollectionItem target = resolveSelectedCollection();
        if (target == null) {
            List<CollectionItem> cols = nonNullList(bridge.listCollections());
            if (cols.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Belum ada koleksi untuk di-export.",
                        "Export Koleksi", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            Object picked = JOptionPane.showInputDialog(this,
                    "Pilih koleksi yang ingin di-export:",
                    "Export Koleksi",
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    cols.toArray(new CollectionItem[0]),
                    cols.get(0));
            if (!(picked instanceof CollectionItem ci)) {
                return;
            }
            target = ci;
        }

        List<FolderItem> allFolders = nonNullList(bridge.listFolders(target.id()));
        List<SavedRequestRecord> allRequests = nonNullList(bridge.listRequests(target.id()));
        Set<String> visited = new HashSet<>();

        List<ImportedFolder> rootFolders = new ArrayList<>();
        for (FolderItem f : allFolders) {
            if (f.parentFolderId() == null || f.parentFolderId().isBlank()) {
                rootFolders.add(buildImportedFolder(f, allFolders, allRequests, visited));
            }
        }
        List<ImportedRequest> rootRequests = new ArrayList<>();
        for (SavedRequestRecord rec : allRequests) {
            if (rec.folderId() == null || rec.folderId().isBlank()) {
                AuthConfig auth = loadAuthForRequest(rec.request().id());
                rootRequests.add(new ImportedRequest(rec.request().name(), toRequestData(rec.request()), auth));
            }
        }

        ImportedCollection exportModel = new ImportedCollection(
                target.name(), target.description(), rootFolders, rootRequests);
        CollectionIoHelper.chooseAndExport(this, exportModel, postmanV21);
    }

    private ImportedFolder buildImportedFolder(
            FolderItem folder,
            List<FolderItem> allFolders,
            List<SavedRequestRecord> allRequests,
            Set<String> visited
    ) {
        if (!visited.add(folder.id())) {
            return new ImportedFolder(folder.name(), List.of(), List.of());
        }
        List<ImportedFolder> subs = new ArrayList<>();
        for (FolderItem candidate : allFolders) {
            if (folder.id().equals(candidate.parentFolderId())) {
                subs.add(buildImportedFolder(candidate, allFolders, allRequests, visited));
            }
        }
        List<ImportedRequest> reqs = new ArrayList<>();
        for (SavedRequestRecord rec : allRequests) {
            if (folder.id().equals(rec.folderId())) {
                AuthConfig auth = loadAuthForRequest(rec.request().id());
                reqs.add(new ImportedRequest(rec.request().name(), toRequestData(rec.request()), auth));
            }
        }
        return new ImportedFolder(folder.name(), subs, reqs);
    }

    // ---- Collections Tree ----

    public void refreshCollectionsTree() {
        SwingUtilities.invokeLater(() -> {
            String q = collectionSearchField.getText() == null
                    ? ""
                    : collectionSearchField.getText().trim().toLowerCase(Locale.ROOT);
            rootNode.removeAllChildren();
            List<CollectionItem> collections = nonNullList(bridge.listCollections());
            for (CollectionItem col : collections) {
                boolean colMatch = q.isEmpty() || col.name().toLowerCase(Locale.ROOT).contains(q);
                DefaultMutableTreeNode colNode = new DefaultMutableTreeNode(
                        new TreeNodeData(NodeKind.COLLECTION, col.id(), null, null, col.name(), null));
                List<FolderItem> folders = nonNullList(bridge.listFolders(col.id()));
                List<SavedRequestRecord> requests = nonNullList(bridge.listRequests(col.id()));

                Map<String, DefaultMutableTreeNode> folderNodes = new LinkedHashMap<>();
                for (FolderItem f : folders) {
                    TreeNodeData data = new TreeNodeData(NodeKind.FOLDER, col.id(), f.id(), null, f.name(), null);
                    folderNodes.put(f.id(), new DefaultMutableTreeNode(data));
                }
                for (SavedRequestRecord rec : requests) {
                    SavedRequest req = rec.request();
                    String label = "[" + req.method().name() + "] " + req.name();
                    String hay = (req.method().name() + " " + req.name() + " " + (req.url() == null ? "" : req.url()))
                            .toLowerCase(Locale.ROOT);
                    if (!q.isEmpty() && !colMatch && !hay.contains(q)) {
                        continue;
                    }
                    DefaultMutableTreeNode reqNode = new DefaultMutableTreeNode(
                            new TreeNodeData(NodeKind.REQUEST, col.id(), rec.folderId(), req.id(), label, req));
                    if (rec.folderId() != null && folderNodes.containsKey(rec.folderId())) {
                        folderNodes.get(rec.folderId()).add(reqNode);
                    } else {
                        colNode.add(reqNode);
                    }
                }
                for (FolderItem f : folders) {
                    DefaultMutableTreeNode node = folderNodes.get(f.id());
                    boolean folderMatch = q.isEmpty() || colMatch || f.name().toLowerCase(Locale.ROOT).contains(q);
                    if (!folderMatch && node.getChildCount() == 0) {
                        continue;
                    }
                    String parentId = f.parentFolderId();
                    if (parentId != null && folderNodes.containsKey(parentId)) {
                        folderNodes.get(parentId).add(node);
                    } else {
                        colNode.add(node);
                    }
                }
                if (q.isEmpty() || colMatch || colNode.getChildCount() > 0) {
                    rootNode.add(colNode);
                }
            }
            treeModel.reload();
            for (int i = 0; i < collectionTree.getRowCount(); i++) {
                collectionTree.expandRow(i);
            }
        });
    }

    private void renameSelectedTreeItem() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null) {
            return;
        }
        String currentName = data.kind() == NodeKind.REQUEST && data.request() != null
                ? data.request().name()
                : data.label();
        String newName = JOptionPane.showInputDialog(this, "Nama baru:", currentName);
        if (newName == null || newName.isBlank()) {
            return;
        }
        String trimmed = newName.trim();
        if (data.kind() == NodeKind.COLLECTION) {
            bridge.renameCollection(data.collectionId(), trimmed);
        } else if (data.kind() == NodeKind.FOLDER) {
            bridge.renameFolder(data.collectionId(), data.folderId(), trimmed);
        } else if (data.kind() == NodeKind.REQUEST) {
            SavedRequest renamed = bridge.renameRequest(data.collectionId(), data.folderId(), data.requestId(), trimmed);
            if (renamed != null) {
                for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
                    Component comp = requestTabsPane.getComponentAt(i);
                    if (comp instanceof RequestTabPanel tab && data.requestId().equals(tab.getRequestId())) {
                        tab.bindSavedIdentity(data.collectionId(), data.folderId(), renamed.id(), renamed.name());
                    }
                }
                refreshTabTitles();
            }
        }
        refreshCollectionsTree();
        setStatus("Berhasil mengubah nama menjadi \"" + trimmed + "\".");
    }

    private void duplicateSelectedRequest() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null || data.kind() != NodeKind.REQUEST || data.request() == null) {
            return;
        }
        SavedRequest orig = data.request();
        SavedRequest copy = SavedRequest.fromRequestData(null, orig.name() + " (Copy)", toRequestData(orig));
        SavedRequest saved = bridge.saveRequest(data.collectionId(), data.folderId(), copy);
        try {
            AuthConfig meta = authMetaStore.get(orig.id());
            authMetaStore.put(saved.id(), meta.withoutSecrets());
        } catch (IOException ex) {
            log.warn("Gagal menyalin metadata auth saat duplicate request {}", orig.id(), ex);
        }
        refreshCollectionsTree();
        setStatus("Request diduplikasi: " + saved.name());
    }

    private void installTreeDragAndDrop() {
        collectionTree.setDragEnabled(true);
        collectionTree.setDropMode(DropMode.ON);
        collectionTree.setTransferHandler(new TransferHandler() {
            @Override
            public int getSourceActions(JComponent c) {
                return MOVE;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                TreeNodeData data = getSelectedTreeNodeData();
                if (data == null || data.kind() != NodeKind.REQUEST) {
                    return null;
                }
                String folderPart = data.folderId() == null ? "" : data.folderId();
                return new StringSelection(data.collectionId() + "|" + folderPart + "|" + data.requestId());
            }

            @Override
            public boolean canImport(TransferSupport support) {
                if (!support.isDrop() || !support.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                    return false;
                }
                JTree.DropLocation loc = (JTree.DropLocation) support.getDropLocation();
                TreePath path = loc.getPath();
                if (path == null) {
                    return false;
                }
                Object last = path.getLastPathComponent();
                if (!(last instanceof DefaultMutableTreeNode node)
                        || !(node.getUserObject() instanceof TreeNodeData target)) {
                    return false;
                }
                return target.kind() == NodeKind.COLLECTION || target.kind() == NodeKind.FOLDER;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                try {
                    String payload = (String) support.getTransferable().getTransferData(DataFlavor.stringFlavor);
                    String[] parts = payload.split("\\|", -1);
                    if (parts.length < 3) {
                        return false;
                    }
                    String srcColId = parts[0];
                    String srcFolderId = parts[1].isEmpty() ? null : parts[1];
                    String reqId = parts[2];

                    JTree.DropLocation loc = (JTree.DropLocation) support.getDropLocation();
                    DefaultMutableTreeNode targetNode = (DefaultMutableTreeNode) loc.getPath().getLastPathComponent();
                    TreeNodeData target = (TreeNodeData) targetNode.getUserObject();
                    if (!srcColId.equals(target.collectionId())) {
                        return false;
                    }
                    String dstFolderId = target.kind() == NodeKind.FOLDER ? target.folderId() : null;
                    bridge.moveRequest(srcColId, srcFolderId, dstFolderId, reqId);
                    refreshCollectionsTree();
                    setStatus("Request berhasil dipindahkan.");
                    return true;
                } catch (Exception ex) {
                    log.warn("Gagal drag & drop request", ex);
                    return false;
                }
            }
        });
    }

    private TreeNodeData getSelectedTreeNodeData() {
        TreePath path = collectionTree.getSelectionPath();
        if (path == null) {
            return null;
        }
        Object obj = path.getLastPathComponent();
        if (obj instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof TreeNodeData data) {
            return data;
        }
        return null;
    }

    private CollectionItem resolveSelectedCollection() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null || data.collectionId() == null) {
            return null;
        }
        for (CollectionItem col : nonNullList(bridge.listCollections())) {
            if (data.collectionId().equals(col.id())) {
                return col;
            }
        }
        return null;
    }

    private void openSelectedTreeRequest() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null || data.kind() != NodeKind.REQUEST || data.request() == null) {
            return;
        }
        SavedRequest req = data.request();
        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof RequestTabPanel tab && req.id().equals(tab.getRequestId())) {
                requestTabsPane.setSelectedIndex(i);
                return;
            }
        }
        RequestTabPanel tab = openNewTab();
        tab.loadSavedRequest(req, data.collectionId(), data.folderId(), true);
        tab.setAuthConfig(loadAuthForRequest(req.id()));
        setStatus("Membuka request: " + req.name());
    }

    private void createCollectionPrompt() {
        String name = JOptionPane.showInputDialog(this, "Nama koleksi baru:", "Buat Koleksi", JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        bridge.createCollection(name.trim(), "");
        refreshCollectionsTree();
        setStatus("Koleksi \"" + name.trim() + "\" dibuat.");
    }

    private void createFolderInSelected() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null || data.collectionId() == null) {
            JOptionPane.showMessageDialog(this, "Pilih koleksi atau folder tujuan terlebih dahulu.",
                    "Buat Folder", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String name = JOptionPane.showInputDialog(this, "Nama folder baru:", "Buat Folder", JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        String parentFolderId = data.kind() == NodeKind.FOLDER ? data.folderId() : null;
        bridge.createFolder(data.collectionId(), parentFolderId, name.trim());
        refreshCollectionsTree();
    }

    private void deleteSelectedTreeItem() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null) {
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(this,
                "Hapus \"" + data.label() + "\"?", "Konfirmasi Hapus", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        if (data.kind() == NodeKind.COLLECTION) {
            for (SavedRequestRecord rec : nonNullList(bridge.listRequests(data.collectionId()))) {
                deleteAuthForRequest(rec.request().id());
                try {
                    automationMetaStore.delete(rec.request().id());
                } catch (IOException e) {
                    log.warn("Gagal menghapus automation-meta untuk {}", rec.request().id(), e);
                }
            }
            bridge.deleteCollection(data.collectionId());
        } else if (data.kind() == NodeKind.FOLDER) {
            Set<String> folderIds = collectDescendantFolderIds(data.collectionId(), data.folderId());
            for (SavedRequestRecord rec : nonNullList(bridge.listRequests(data.collectionId()))) {
                if (rec.folderId() != null && folderIds.contains(rec.folderId())) {
                    deleteAuthForRequest(rec.request().id());
                    try {
                        automationMetaStore.delete(rec.request().id());
                    } catch (IOException e) {
                        log.warn("Gagal menghapus automation-meta untuk {}", rec.request().id(), e);
                    }
                }
            }
            bridge.deleteFolder(data.collectionId(), data.folderId());
        } else if (data.kind() == NodeKind.REQUEST) {
            deleteAuthForRequest(data.requestId());
            try {
                automationMetaStore.delete(data.requestId());
            } catch (IOException e) {
                log.warn("Gagal menghapus automation-meta untuk {}", data.requestId(), e);
            }
            bridge.deleteRequest(data.collectionId(), data.folderId(), data.requestId());
        }
        refreshCollectionsTree();
    }

    private Set<String> collectDescendantFolderIds(String collectionId, String rootFolderId) {
        Set<String> ids = new HashSet<>();
        ids.add(rootFolderId);
        List<FolderItem> all = nonNullList(bridge.listFolders(collectionId));
        boolean added = true;
        while (added) {
            added = false;
            for (FolderItem f : all) {
                if (f.parentFolderId() != null && ids.contains(f.parentFolderId()) && ids.add(f.id())) {
                    added = true;
                }
            }
        }
        return ids;
    }

    private void maybeShowTreePopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int row = collectionTree.getRowForLocation(e.getX(), e.getY());
        if (row >= 0) {
            collectionTree.setSelectionRow(row);
        }
        TreeNodeData data = getSelectedTreeNodeData();
        JPopupMenu popup = new JPopupMenu();
        if (data == null) {
            popup.add(menuItem("+ Koleksi Baru", null, this::createCollectionPrompt));
        } else {
            if (data.kind() == NodeKind.REQUEST) {
                popup.add(menuItem("Buka Request", null, this::openSelectedTreeRequest));
                popup.add(menuItem("Duplicate Request", null, this::duplicateSelectedRequest));
                popup.add(menuItem("Atur Assertions & Extractors...", null, this::editAutomationForSelected));
                popup.addSeparator();
            } else if (data.kind() == NodeKind.COLLECTION || data.kind() == NodeKind.FOLDER) {
                popup.add(menuItem("Run Chain", null, this::runChainForSelected));
                popup.addSeparator();
            }
            popup.add(menuItem("Rename...", null, this::renameSelectedTreeItem));
            popup.add(menuItem("+ Folder Baru", null, this::createFolderInSelected));
            popup.add(menuItem("Export Koleksi (Native JSON)...", null, () -> exportSelectedCollection(false)));
            popup.add(menuItem("Export Koleksi (Postman v2.1)...", null, () -> exportSelectedCollection(true)));
            popup.addSeparator();
            popup.add(menuItem("Hapus", null, this::deleteSelectedTreeItem));
        }
        popup.show(collectionTree, e.getX(), e.getY());
    }

    // ---- History ----

    public void refreshHistory() {
        Runnable task = () -> {
            allHistory = new ArrayList<>(nonNullList(bridge.listHistory()));
            filterHistory();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }

    private void filterHistory() {
        String q = historySearchField.getText() == null ? "" : historySearchField.getText().trim().toLowerCase(Locale.ROOT);
        historyListModel.clear();
        for (HistoryItem item : allHistory) {
            if (q.isEmpty() || item.toString().toLowerCase(Locale.ROOT).contains(q)) {
                historyListModel.addElement(item);
            }
        }
    }

    private void clearHistory() {
        int confirm = JOptionPane.showConfirmDialog(this, "Hapus seluruh riwayat request?",
                "Clear History", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        bridge.clearHistory();
        refreshHistory();
        setStatus("History dibersihkan.");
    }

    // ---- Environments ----

    public Map<String, String> getActiveVariables() {
        Map<String, String> merged = new LinkedHashMap<>();
        EnvironmentItem global = bridge.loadGlobalEnvironment();
        if (global != null) {
            merged.putAll(global.toMap());
        }
        EnvOption selected = (EnvOption) envBox.getSelectedItem();
        if (selected != null && selected.variables() != null) {
            merged.putAll(selected.variables());
        }
        return merged;
    }

    private void refreshEnvironments(String keepEnvId) {
        updatingEnvBox = true;
        try {
            Object prev = envBox.getSelectedItem();
            String desiredId = keepEnvId != null
                    ? keepEnvId
                    : (prev instanceof EnvOption opt ? opt.id() : null);

            envBox.removeAllItems();
            envBox.addItem(new EnvOption(null, "Tanpa Environment", Collections.emptyMap()));

            int selectedIndex = 0;
            List<EnvironmentItem> envs = nonNullList(bridge.listEnvironments());
            for (int i = 0; i < envs.size(); i++) {
                EnvironmentItem env = envs.get(i);
                envBox.addItem(new EnvOption(env.id(), env.name(), env.toMap()));
                if (desiredId != null && desiredId.equals(env.id())) {
                    selectedIndex = i + 1;
                }
            }
            envBox.setSelectedIndex(selectedIndex);
        } finally {
            updatingEnvBox = false;
        }
        broadcastVariables();
    }

    private void broadcastVariables() {
        Map<String, String> vars = getActiveVariables();
        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof RequestTabPanel tab) {
                tab.updateVariables(vars);
            }
        }
    }

    private void showEnvironmentDialog() {
        JDialog dialog = new JDialog(this, "Kelola Environment", true);
        dialog.setSize(780, 480);
        dialog.setLocationRelativeTo(this);

        DefaultListModel<EnvironmentItem> envModel = new DefaultListModel<>();
        JList<EnvironmentItem> envList = new JList<>(envModel);
        envList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        envList.setFixedCellHeight(28);
        KeyValueTableModel varModel = new KeyValueTableModel(true);
        JTable varTable = new JTable(varModel);
        varTable.setRowHeight(26);
        varTable.getColumnModel().getColumn(0).setMaxWidth(60);

        Runnable loadList = () -> {
            EnvironmentItem prev = envList.getSelectedValue();
            String prevId = prev == null ? null : prev.id();
            envModel.clear();

            EnvironmentItem global = bridge.loadGlobalEnvironment();
            envModel.addElement(new EnvironmentItem("global", "Global (Semua Env)", global.variables()));

            int idx = 0;
            List<EnvironmentItem> items = nonNullList(bridge.listEnvironments());
            for (int i = 0; i < items.size(); i++) {
                EnvironmentItem item = items.get(i);
                envModel.addElement(item);
                if (prevId != null && prevId.equals(item.id())) {
                    idx = i + 1;
                }
            }
            if (!envModel.isEmpty()) {
                envList.setSelectedIndex(idx);
            }
        };

        envList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) {
                return;
            }
            EnvironmentItem sel = envList.getSelectedValue();
            if (sel == null) {
                varModel.setRows(List.of());
            } else {
                varModel.setRows(sel.variables());
            }
        });

        JButton addEnvBtn = new JButton("+ Env");
        addEnvBtn.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(dialog, "Nama environment baru:", "Tambah Environment",
                    JOptionPane.PLAIN_MESSAGE);
            if (name == null || name.isBlank()) {
                return;
            }
            EnvironmentItem created = bridge.createEnvironment(name.trim());
            loadList.run();
            for (int i = 0; i < envModel.size(); i++) {
                if (envModel.get(i).id().equals(created.id())) {
                    envList.setSelectedIndex(i);
                    break;
                }
            }
            refreshEnvironments(created.id());
        });

        JButton delEnvBtn = new JButton("Hapus Env");
        delEnvBtn.addActionListener(e -> {
            EnvironmentItem sel = envList.getSelectedValue();
            if (sel == null) {
                return;
            }
            if ("global".equals(sel.id())) {
                JOptionPane.showMessageDialog(dialog,
                        "Global Environment tidak dapat dihapus.",
                        "Informasi", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(dialog,
                    "Hapus environment \"" + sel.name() + "\"?", "Hapus", JOptionPane.YES_NO_OPTION);
            if (confirm != JOptionPane.YES_OPTION) {
                return;
            }
            bridge.deleteEnvironment(sel.id());
            loadList.run();
            refreshEnvironments(null);
        });

        JButton addVarBtn = new JButton("+ Variabel");
        addVarBtn.addActionListener(e -> varModel.addRow(true, "", ""));

        JButton delVarBtn = new JButton("- Variabel");
        delVarBtn.addActionListener(e -> {
            stopEditing(varTable);
            int row = varTable.getSelectedRow();
            if (row >= 0) {
                varModel.removeRow(row);
            }
        });

        JButton saveVarBtn = new JButton("Simpan Variabel");
        saveVarBtn.putClientProperty(
                FlatClientProperties.STYLE,
                "background: #2563EB; hoverBackground: #1D4ED8; pressedBackground: #1E40AF; foreground: #FFFFFF; borderWidth: 0; arc: 8;"
        );
        saveVarBtn.addActionListener(e -> {
            stopEditing(varTable);
            EnvironmentItem sel = envList.getSelectedValue();
            if (sel == null) {
                return;
            }
            EnvironmentItem updated = new EnvironmentItem(sel.id(), sel.name(), varModel.getRows());
            if ("global".equals(sel.id())) {
                bridge.saveGlobalEnvironment(updated);
                loadList.run();
                refreshEnvironments(null);
                setStatus("Variabel Global Environment tersimpan.");
            } else {
                bridge.saveEnvironment(updated);
                loadList.run();
                refreshEnvironments(updated.id());
                setStatus("Variabel environment \"" + updated.name() + "\" tersimpan.");
            }
        });

        JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        leftBtns.add(addEnvBtn);
        leftBtns.add(delEnvBtn);

        JPanel left = new JPanel(new BorderLayout(0, 6));
        left.setPreferredSize(new Dimension(210, 300));
        left.add(leftBtns, BorderLayout.NORTH);
        left.add(new JScrollPane(envList), BorderLayout.CENTER);

        JPanel rightBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        rightBtns.add(addVarBtn);
        rightBtns.add(delVarBtn);
        rightBtns.add(saveVarBtn);

        JLabel hint = new JLabel("Catatan: simpan password/token sensitif di tab Auth (OS SecretStore), bukan di variabel biasa.");
        hint.setForeground(darkMode ? new Color(0x94A3B8) : new Color(0x64748B));
        hint.setFont(hint.getFont().deriveFont(Font.PLAIN, 11.5f));

        JPanel right = new JPanel(new BorderLayout(0, 6));
        right.add(rightBtns, BorderLayout.NORTH);
        right.add(new JScrollPane(varTable), BorderLayout.CENTER);
        right.add(hint, BorderLayout.SOUTH);

        JButton closeBtn = new JButton("Tutup");
        closeBtn.addActionListener(e -> dialog.dispose());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        bottom.add(closeBtn);

        JPanel content = new JPanel(new BorderLayout(10, 8));
        content.setBorder(new EmptyBorder(12, 12, 10, 12));
        content.add(left, BorderLayout.WEST);
        content.add(right, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);

        loadList.run();
        dialog.setContentPane(content);
        dialog.setVisible(true);
    }

    // ---- Theme & Lifecycle ----

    public void applyTheme(boolean dark) {
        this.darkMode = dark;
        applyLookAndFeel(dark);

        Color borderColor = dark ? new Color(0x313846) : new Color(0xD8DEE9);
        Color chromeBg = dark ? new Color(0x1B1F27) : new Color(0xF1F5F9);
        Color statusFg = dark ? new Color(0xCBD5E1) : new Color(0x334155);
        Color mutedFg = dark ? new Color(0x94A3B8) : new Color(0x64748B);

        if (mainToolbar != null) {
            mainToolbar.setBackground(chromeBg);
            mainToolbar.setBorder(new CompoundBorder(
                    new MatteBorder(0, 0, 1, 0, borderColor),
                    new EmptyBorder(6, 10, 6, 10)
            ));
        }

        if (statusBarPanel != null) {
            statusBarPanel.setBackground(chromeBg);
            statusBarPanel.setBorder(new CompoundBorder(
                    new MatteBorder(1, 0, 0, 0, borderColor),
                    new EmptyBorder(4, 10, 4, 10)
            ));
            statusLabel.setForeground(statusFg);
            secretBackendLabel.setForeground(mutedFg);
        }

        collectionTree.setRowHeight(28);
        collectionTree.repaint();
        historyList.repaint();
        envBox.repaint();

        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof RequestTabPanel tab) {
                tab.applyTheme(dark);
            }
        }

        updatingTheme = true;
        try {
            themeToggle.setSelected(dark);
            themeToggle.setText(dark ? "Light" : "Dark");
            themeToggle.setToolTipText(dark ? "Ganti ke Light Mode" : "Ganti ke Dark Mode");
            themeToggle.setIcon(new ThemeIcon(dark));
        } finally {
            updatingTheme = false;
        }
        refreshTabTitles();
    }

    private void applyLookAndFeel(boolean dark) {
        String primary = dark
                ? "com.formdev.flatlaf.themes.FlatMacDarkLaf"
                : "com.formdev.flatlaf.themes.FlatMacLightLaf";
        String fallback = dark
                ? "com.formdev.flatlaf.FlatDarkLaf"
                : "com.formdev.flatlaf.FlatLightLaf";
        boolean loaded = trySetLaf(primary) || trySetLaf(fallback);
        if (loaded) {
            applyCustomUiDefaults(dark);
            FlatLaf.updateUI();
            return;
        }
        SwingUtilities.updateComponentTreeUI(this);
    }

    private boolean trySetLaf(String className) {
        try {
            UIManager.setLookAndFeel(className);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void applyCustomUiDefaults(boolean dark) {
        UIManager.put("Button.arc", 8);
        UIManager.put("Component.arc", 8);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("SplitPane.dividerSize", 5);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.rowHeight", 26);
        UIManager.put("Tree.rowHeight", 28);
        UIManager.put("Tree.showsRootHandles", true);
        UIManager.put("TabbedPane.showTabSeparators", false);
        UIManager.put("TabbedPane.tabHeight", 34);
        UIManager.put("TabbedPane.underlineColor", new Color(0x3B82F6));
        UIManager.put("TabbedPane.inactiveUnderlineColor", new Color(0x3B82F6));
        UIManager.put("TabbedPane.hoverColor",
                dark ? new Color(0x283040) : new Color(0xE2E8F0));
        UIManager.put("TabbedPane.selectedBackground",
                dark ? new Color(0x252D3C) : new Color(0xEFF6FF));
        UIManager.put("Tree.selectionBackground",
                dark ? new Color(0x253B5E) : new Color(0xDBEAFE));
        UIManager.put("Tree.selectionForeground",
                dark ? new Color(0xF8FAFC) : new Color(0x0F172A));
        UIManager.put("Tree.selectionInactiveBackground",
                dark ? new Color(0x223047) : new Color(0xE2E8F0));
        UIManager.put("Tree.selectionInactiveForeground",
                dark ? new Color(0xE2E8F0) : new Color(0x1E293B));
    }

    private void restoreWindowBounds(WorkspaceState state) {
        int w = state.windowWidth() != null && state.windowWidth() >= 980 ? state.windowWidth() : 1280;
        int h = state.windowHeight() != null && state.windowHeight() >= 640 ? state.windowHeight() : 800;
        setSize(w, h);
        if (state.windowX() != null && state.windowY() != null) {
            setLocation(state.windowX(), state.windowY());
        } else {
            setLocationRelativeTo(null);
        }
        if (state.windowMaximized()) {
            setExtendedState(getExtendedState() | Frame.MAXIMIZED_BOTH);
        }
    }

    private void restoreOpenTabs(WorkspaceState state) {
        List<WorkspaceState.TabState> savedTabs = state.openTabs();
        if (savedTabs == null || savedTabs.isEmpty()) {
            openNewTab();
            return;
        }
        for (WorkspaceState.TabState ts : savedTabs) {
            RequestTabPanel tab = openNewTab();
            boolean hasIdentity = ts.collectionId() != null && !ts.collectionId().isBlank()
                    && ts.requestId() != null && !ts.requestId().isBlank();
            HttpRequestData reqData = new HttpRequestData(
                    ts.method() == null ? HttpMethod.GET : ts.method(),
                    ts.url() == null ? "" : ts.url(),
                    nonNullList(ts.queryParams()),
                    nonNullList(ts.headers()),
                    ts.bodyType() == null ? BodyType.NONE : ts.bodyType(),
                    ts.rawBody() == null ? "" : ts.rawBody(),
                    nonNullList(ts.formFields()),
                    HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                    HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                    true
            );
            String name = (ts.savedName() != null && !ts.savedName().isBlank()) ? ts.savedName() : "Request";
            SavedRequest savedReq = SavedRequest.fromRequestData(ts.requestId(), name, reqData);
            tab.loadSavedRequest(savedReq, ts.collectionId(), ts.folderId(), hasIdentity);
            if (hasIdentity) {
                tab.setAuthConfig(loadAuthForRequest(ts.requestId()));
            }
            if (ts.dirty()) {
                tab.markDirty();
            }
        }
        int targetIdx = state.activeTabIndex();
        if (targetIdx >= 0 && targetIdx < requestTabsPane.getTabCount()) {
            requestTabsPane.setSelectedIndex(targetIdx);
        }
        refreshTabTitles();
    }

    private void saveWorkspaceState() {
        try {
            EnvOption selectedEnv = (EnvOption) envBox.getSelectedItem();
            String envId = selectedEnv == null ? null : selectedEnv.id();

            boolean maximized = (getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
            Integer x = maximized ? null : getX();
            Integer y = maximized ? null : getY();
            Integer w = maximized ? null : getWidth();
            Integer h = maximized ? null : getHeight();

            List<WorkspaceState.TabState> tabStates = new ArrayList<>();
            int selectedRequestTabIdx = 0;
            Component activeComp = requestTabsPane.getSelectedComponent();

            for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
                Component comp = requestTabsPane.getComponentAt(i);
                if (comp instanceof RequestTabPanel tab) {
                    if (comp == activeComp) {
                        selectedRequestTabIdx = tabStates.size();
                    }
                    HttpRequestData data = tab.buildRequestData();
                    tabStates.add(new WorkspaceState.TabState(
                            tab.getCollectionId(),
                            tab.getFolderId(),
                            tab.getRequestId(),
                            tab.getSavedName(),
                            data.method(),
                            data.url(),
                            data.queryParams(),
                            data.headers(),
                            data.bodyType(),
                            data.rawBody(),
                            data.formFields(),
                            tab.isDirty()
                    ));
                }
            }

            WorkspaceState state = new WorkspaceState(
                    darkMode,
                    envId,
                    x,
                    y,
                    w,
                    h,
                    maximized,
                    selectedRequestTabIdx,
                    tabStates
            );
            state.save(workspaceStateFile);
        } catch (IOException ex) {
            log.warn("Gagal menyimpan workspace-state.json: {}", ex.getMessage());
        }
    }

    private void attemptExit() {
        if (exiting) {
            return;
        }

        List<RequestTabPanel> tabs = new ArrayList<>();
        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof RequestTabPanel tab) {
                tabs.add(tab);
            }
        }
        for (RequestTabPanel tab : tabs) {
            if (tab.isDirty()) {
                requestTabsPane.setSelectedComponent(tab);
                int choice = JOptionPane.showConfirmDialog(
                        this,
                        "Request \"" + tab.getBaseTitle() + "\" belum disimpan.\nSimpan sebelum keluar?",
                        "Keluar APIClient",
                        JOptionPane.YES_NO_CANCEL_OPTION,
                        JOptionPane.WARNING_MESSAGE
                );
                if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) {
                    return;
                }
                if (choice == JOptionPane.YES_OPTION && !saveTab(tab, false)) {
                    return;
                }
            }
        }

        exiting = true;

        for (RequestTabPanel tab : tabs) {
            tab.cancelActiveRequest();
        }

        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof StressTestPanel stressPanel) {
                stressPanel.emergencyStop();
            } else if (comp instanceof ChainRunnerPanel chainPanel) {
                chainPanel.emergencyStop();
            }
        }

        saveWorkspaceState();

        try {
            requestExecutor.shutdownNow();
        } finally {
            try {
                if (engine != null) {
                    engine.close();
                }
            } catch (Exception ex) {
                log.warn("Gagal menutup CoreRequestEngine: {}", ex.getMessage());
            }
            try {
                if (bridge != null) {
                    bridge.close();
                }
            } catch (Exception ex) {
                log.warn("Gagal menutup WorkspaceBridge: {}", ex.getMessage());
            }
            if (historyRepository != null) {
                try {
                    historyRepository.close();
                } catch (Exception ex) {
                    log.warn("Gagal menutup HistoryRepository: {}", ex.getMessage());
                }
            }
            dispose();
        }
    }

    private void updateSecretBackendLabel() {
        String mode = secretStore.isOsBacked() ? "OS-backed" : "Memory-only";
        secretBackendLabel.setText("Secrets: " + secretStore.backendName() + " (" + mode + ")");
    }

    private void setStatus(String message) {
        if (SwingUtilities.isEventDispatchThread()) {
            statusLabel.setText(message);
        } else {
            SwingUtilities.invokeLater(() -> statusLabel.setText(message));
        }
    }

    // ---- Helpers ----

    private static JMenuItem menuItem(String title, KeyStroke shortcut, Runnable action) {
        JMenuItem item = new JMenuItem(title);
        if (shortcut != null) {
            item.setAccelerator(shortcut);
        }
        item.addActionListener(e -> action.run());
        return item;
    }

    private static void addFormRow(JPanel panel, int row, String label, Component comp) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(4, 4, 4, 6);
        gc.anchor = GridBagConstraints.WEST;
        gc.gridx = 0;
        gc.gridy = row;
        panel.add(new JLabel(label), gc);

        gc.gridx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1.0;
        panel.add(comp, gc);
    }

    private static void stopEditing(JTable table) {
        if (table != null && table.isEditing() && table.getCellEditor() != null) {
            table.getCellEditor().stopCellEditing();
        }
    }

    private static HttpRequestData toRequestData(SavedRequest req) {
        return new HttpRequestData(
                req.method(),
                req.url(),
                req.queryParams(),
                req.headers(),
                req.bodyType(),
                req.rawBody(),
                req.formFields(),
                HttpRequestData.DEFAULT_CONNECT_TIMEOUT_SECONDS,
                HttpRequestData.DEFAULT_RESPONSE_TIMEOUT_SECONDS,
                true
        );
    }

    private HttpRequestData resolveRequestVariables(HttpRequestData raw) {
        if (raw == null) {
            return null;
        }
        Map<String, String> vars = getActiveVariables();
        if (vars == null || vars.isEmpty()) {
            return raw;
        }
        String resolvedUrl = VariableResolver.resolve(raw.url(), vars);
        String resolvedBody = raw.rawBody() == null ? "" : VariableResolver.resolve(raw.rawBody(), vars);
        List<KeyValuePair> resolvedParams = resolvePairs(raw.queryParams(), vars);
        List<KeyValuePair> resolvedHeaders = resolvePairs(raw.headers(), vars);
        List<KeyValuePair> resolvedForm = resolvePairs(raw.formFields(), vars);
        return new HttpRequestData(
                raw.method(),
                resolvedUrl,
                resolvedParams,
                resolvedHeaders,
                raw.bodyType(),
                resolvedBody,
                resolvedForm,
                raw.connectTimeoutSeconds(),
                raw.responseTimeoutSeconds(),
                raw.followRedirects()
        );
    }

    private static List<KeyValuePair> resolvePairs(List<KeyValuePair> pairs, Map<String, String> vars) {
        if (pairs == null || pairs.isEmpty()) {
            return List.of();
        }
        List<KeyValuePair> out = new ArrayList<>(pairs.size());
        for (KeyValuePair p : pairs) {
            String key = p.key() == null ? "" : VariableResolver.resolve(p.key(), vars);
            String val = p.value() == null ? "" : VariableResolver.resolve(p.value(), vars);
            out.add(new KeyValuePair(p.enabled(), key, val));
        }
        return out;
    }

    private static <T> List<T> nonNullList(List<T> input) {
        return input == null ? Collections.emptyList() : input;
    }

    // ---- Auth Metadata Store (non-secret saja) ----

    private static final class AuthMetaStore {
        private final Path metaFile;
        private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

        AuthMetaStore(Path metaFile) {
            this.metaFile = metaFile;
        }

        synchronized void put(String requestId, AuthConfig sanitizedAuth) throws IOException {
            ObjectNode root = readRoot();
            root.set(requestId, mapper.valueToTree(sanitizedAuth.withoutSecrets()));
            writeRoot(root);
        }

        synchronized AuthConfig get(String requestId) {
            try {
                ObjectNode root = readRoot();
                JsonNode node = root.get(requestId);
                if (node == null || !node.isObject()) {
                    return AuthConfig.none();
                }
                return mapper.treeToValue(node, AuthConfig.class);
            } catch (Exception ex) {
                log.warn("Gagal membaca metadata auth untuk {}: {}", requestId, ex.getMessage());
                return AuthConfig.none();
            }
        }

        synchronized void delete(String requestId) throws IOException {
            if (!Files.exists(metaFile)) {
                return;
            }
            ObjectNode root = readRoot();
            if (root.remove(requestId) != null) {
                writeRoot(root);
            }
        }

        private ObjectNode readRoot() throws IOException {
            if (!Files.exists(metaFile)) {
                return mapper.createObjectNode();
            }
            JsonNode node = mapper.readTree(metaFile.toFile());
            return node instanceof ObjectNode obj ? obj : mapper.createObjectNode();
        }

        private void writeRoot(ObjectNode root) throws IOException {
            Path parent = metaFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = Files.createTempFile(parent, "auth-meta-", ".tmp");
            try {
                mapper.writeValue(tmp.toFile(), root);
                try {
                    Files.move(tmp, metaFile,
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(tmp, metaFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
    }

    private void editAutomationForSelected() {
        TreeNodeData data = getSelectedTreeNodeData();
        if (data == null || data.kind() != NodeKind.REQUEST || data.requestId() == null) {
            return;
        }
        AutomationMetaStore.AutomationSpec current = automationMetaStore.get(data.requestId());
        AutomationMetaStore.AutomationSpec updated =
                AutomationRulesDialog.showDialog(this, data.label(), current);
        if (updated == null) {
            return;
        }
        try {
            automationMetaStore.put(data.requestId(), updated);
            setStatus("Assertions & Extractors tersimpan untuk: " + data.label());
        } catch (IOException ex) {
            log.warn("Gagal menyimpan automation-meta untuk {}: {}", data.requestId(), ex.getMessage());
            JOptionPane.showMessageDialog(this,
                    "Gagal menyimpan aturan otomasi:\n" + ex.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    // ---- Models & Workspace Bridge ----

    private enum NodeKind {
        COLLECTION,
        FOLDER,
        REQUEST
    }

    private record TreeNodeData(
            NodeKind kind,
            String collectionId,
            String folderId,
            String requestId,
            String label,
            SavedRequest request
    ) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record EnvOption(String id, String name, Map<String, String> variables) {
        @Override
        public String toString() {
            return name;
        }
    }

    private record FolderOption(String id, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    public record CollectionItem(String id, String name, String description) {
        @Override
        public String toString() {
            return name;
        }
    }

    public record FolderItem(String id, String collectionId, String parentFolderId, String name) {
    }

    public record SavedRequestRecord(String folderId, SavedRequest request) {
    }

    public record EnvironmentItem(String id, String name, List<KeyValuePair> variables) {
        public EnvironmentItem {
            variables = variables == null ? List.of() : List.copyOf(variables);
        }

        public Map<String, String> toMap() {
            Map<String, String> map = new LinkedHashMap<>();
            for (KeyValuePair pair : variables) {
                if (pair.enabled() && pair.key() != null && !pair.key().isBlank()) {
                    map.put(pair.key().trim(), pair.value() == null ? "" : pair.value());
                }
            }
            return map;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public record HistoryItem(String label, SavedRequest request) {
        @Override
        public String toString() {
            return label;
        }
    }

    public interface WorkspaceBridge {
        List<CollectionItem> listCollections();
        CollectionItem createCollection(String name, String description);
        void deleteCollection(String collectionId);

        List<FolderItem> listFolders(String collectionId);
        FolderItem createFolder(String collectionId, String parentFolderId, String name);
        void deleteFolder(String collectionId, String folderId);

        List<SavedRequestRecord> listRequests(String collectionId);
        SavedRequest saveRequest(String collectionId, String folderId, SavedRequest request);
        void deleteRequest(String collectionId, String folderId, String requestId);

        List<EnvironmentItem> listEnvironments();
        EnvironmentItem createEnvironment(String name);
        void saveEnvironment(EnvironmentItem env);
        void deleteEnvironment(String envId);

        List<HistoryItem> listHistory();
        void clearHistory();

        EnvironmentItem loadGlobalEnvironment();
        void saveGlobalEnvironment(EnvironmentItem env);

        default void renameCollection(String collectionId, String newName) {}

        default FolderItem renameFolder(String collectionId, String folderId, String newName) {
            return null;
        }

        default SavedRequest renameRequest(String collectionId, String folderId, String requestId, String newName) {
            return null;
        }

        default SavedRequest moveRequest(String collectionId, String fromFolderId, String toFolderId, String requestId) {
            return null;
        }

        default void close() {}
    }

    private void openSettingsDialog() {
        com.apiclient.core.AppSettings updated =
                SettingsDialog.showDialog(this, engine.getSettings());
        if (updated == null) {
            return;
        }
        engine.applySettings(updated);
        try {
            updated.save(appSettingsFile);
            setStatus("Pengaturan tersimpan & diterapkan.");
        } catch (IOException ex) {
            log.warn("Gagal menyimpan app-settings.json: {}", ex.getMessage());
            JOptionPane.showMessageDialog(this,
                    "Pengaturan aktif untuk sesi ini, tetapi gagal disimpan ke disk:\n" + ex.getMessage(),
                    "Peringatan Settings", JOptionPane.WARNING_MESSAGE);
        }
    }

    // ---- UI Styling Helpers, Renderers & Lightweight Vector Icons ----

    private static String shortMethodLabel(HttpMethod method) {
        if (method == HttpMethod.DELETE) {
            return "DEL";
        }
        if (method == HttpMethod.OPTIONS) {
            return "OPT";
        }
        return method.name();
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

    private static Color statusColor(String statusText, boolean dark) {
        if (statusText != null && statusText.startsWith("2")) {
            return dark ? new Color(0x4ADE80) : new Color(0x15803D);
        }
        if (statusText != null && statusText.startsWith("3")) {
            return dark ? new Color(0x60A5FA) : new Color(0x1D4ED8);
        }
        if (statusText != null && statusText.startsWith("4")) {
            return dark ? new Color(0xFBBF24) : new Color(0xB45309);
        }
        return dark ? new Color(0xF87171) : new Color(0xB91C1C);
    }

    private static final class PillLabel extends JLabel {
        private Color pillBg = new Color(0x334155);

        PillLabel() {
            setOpaque(false);
            setHorizontalAlignment(CENTER);
            setFont(getFont().deriveFont(Font.BOLD, 9.5f));
            setBorder(new EmptyBorder(1, 5, 1, 5));
        }

        void configure(String text, Color fg, Color bg) {
            setText(text);
            setForeground(fg);
            this.pillBg = bg;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(pillBg);
            g2.fillRoundRect(0, 1, getWidth(), getHeight() - 2, 6, 6);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private final class CollectionTreeRenderer implements TreeCellRenderer {
        private final JPanel rowPanel = new JPanel(new BorderLayout(6, 0));
        private final PillLabel methodPill = new PillLabel();
        private final JLabel textLabel = new JLabel();
        private final FolderIcon folderIcon = new FolderIcon();
        private final CollectionIcon collectionIcon = new CollectionIcon();

        CollectionTreeRenderer() {
            rowPanel.setBorder(new EmptyBorder(2, 6, 2, 8));
            methodPill.setPreferredSize(new Dimension(46, 18));
        }

        @Override
        public Component getTreeCellRendererComponent(
                JTree tree, Object value, boolean selected, boolean expanded,
                boolean leaf, int row, boolean hasFocus
        ) {
            rowPanel.removeAll();
            rowPanel.setOpaque(selected);
            Color fg = selected
                    ? UIManager.getColor("Tree.selectionForeground")
                    : UIManager.getColor("Tree.textForeground");
            if (fg == null) {
                fg = darkMode ? new Color(0xE2E8F0) : new Color(0x1E293B);
            }
            if (selected) {
                Color selBg = UIManager.getColor("Tree.selectionBackground");
                rowPanel.setBackground(selBg != null ? selBg : new Color(0x253B5E));
            }
            textLabel.setForeground(fg);

            if (value instanceof DefaultMutableTreeNode node
                    && node.getUserObject() instanceof TreeNodeData data) {
                if (data.kind() == NodeKind.COLLECTION) {
                    textLabel.setIcon(collectionIcon);
                    textLabel.setFont(textLabel.getFont().deriveFont(Font.BOLD, 12.5f));
                    textLabel.setText(data.label());
                    rowPanel.add(textLabel, BorderLayout.CENTER);
                } else if (data.kind() == NodeKind.FOLDER) {
                    textLabel.setIcon(folderIcon);
                    textLabel.setFont(textLabel.getFont().deriveFont(Font.PLAIN, 12.5f));
                    textLabel.setText(data.label());
                    rowPanel.add(textLabel, BorderLayout.CENTER);
                } else if (data.kind() == NodeKind.REQUEST && data.request() != null) {
                    HttpMethod m = data.request().method();
                    Color accent = methodColor(m, darkMode);
                    Color tint = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), darkMode ? 40 : 28);
                    methodPill.configure(shortMethodLabel(m), accent, tint);
                    textLabel.setIcon(null);
                    textLabel.setFont(textLabel.getFont().deriveFont(Font.PLAIN, 12.5f));
                    textLabel.setText(data.request().name());
                    rowPanel.add(methodPill, BorderLayout.WEST);
                    rowPanel.add(textLabel, BorderLayout.CENTER);
                } else {
                    textLabel.setIcon(null);
                    textLabel.setFont(textLabel.getFont().deriveFont(Font.PLAIN, 12.5f));
                    textLabel.setText(data.label());
                    rowPanel.add(textLabel, BorderLayout.CENTER);
                }
            } else {
                textLabel.setIcon(null);
                textLabel.setText(String.valueOf(value));
                rowPanel.add(textLabel, BorderLayout.CENTER);
            }
            return rowPanel;
        }
    }

    private final class HistoryListRenderer implements ListCellRenderer<HistoryItem> {
        private final JPanel rowPanel = new JPanel(new BorderLayout(6, 2));
        private final JPanel topRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        private final PillLabel statusPill = new PillLabel();
        private final JLabel methodLabel = new JLabel();
        private final JLabel urlLabel = new JLabel();

        HistoryListRenderer() {
            rowPanel.setBorder(new EmptyBorder(6, 8, 6, 8));
            topRow.setOpaque(false);
            methodLabel.setFont(methodLabel.getFont().deriveFont(Font.BOLD, 10.5f));
            urlLabel.setFont(urlLabel.getFont().deriveFont(Font.PLAIN, 11.5f));
            topRow.add(statusPill);
            topRow.add(methodLabel);
            rowPanel.add(topRow, BorderLayout.NORTH);
            rowPanel.add(urlLabel, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(
                JList<? extends HistoryItem> list, HistoryItem item,
                int index, boolean isSelected, boolean cellHasFocus
        ) {
            rowPanel.setOpaque(true);
            Color altBg = darkMode ? new Color(0x232730) : new Color(0xF8FAFC);
            rowPanel.setBackground(isSelected
                    ? list.getSelectionBackground()
                    : (index % 2 == 1 ? altBg : list.getBackground()));

            String rawLabel = item == null || item.label() == null ? "" : item.label();
            String status = null;
            String remainder = rawLabel;
            if (rawLabel.startsWith("[")) {
                int end = rawLabel.indexOf(']');
                if (end > 1 && end <= 8) {
                    status = rawLabel.substring(1, end).trim();
                    remainder = rawLabel.substring(end + 1).trim();
                }
            }

            if (status != null && !status.isEmpty()) {
                Color sColor = statusColor(status, darkMode);
                Color sTint = new Color(sColor.getRed(), sColor.getGreen(), sColor.getBlue(), darkMode ? 40 : 28);
                statusPill.configure(status, sColor, sTint);
                statusPill.setVisible(true);
            } else {
                statusPill.setVisible(false);
            }

            if (item != null && item.request() != null) {
                HttpMethod m = item.request().method();
                methodLabel.setText(m.name());
                methodLabel.setForeground(methodColor(m, darkMode));
                String url = item.request().url() == null ? "" : item.request().url().trim();
                urlLabel.setText(url.isEmpty() ? remainder : url);
            } else {
                methodLabel.setText("");
                urlLabel.setText(remainder);
            }
            urlLabel.setForeground(isSelected
                    ? list.getSelectionForeground()
                    : (darkMode ? new Color(0xCBD5E1) : new Color(0x334155)));
            return rowPanel;
        }
    }

    private abstract static class MiniVectorIcon implements Icon {
        private final int size;

        MiniVectorIcon(int size) {
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        protected Color baseColor(Component c) {
            Color fg = UIManager.getColor("Label.foreground");
            return fg != null ? fg : (c != null ? c.getForeground() : Color.GRAY);
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);
            paint(g2, c, size);
            g2.dispose();
        }

        abstract void paint(Graphics2D g2, Component c, int s);
    }

    private static final class PlusIcon extends MiniVectorIcon {
        PlusIcon() { super(14); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(baseColor(c));
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(7, 2, 7, 12);
            g2.drawLine(2, 7, 12, 7);
        }
    }

    private static final class SearchIcon extends MiniVectorIcon {
        SearchIcon() { super(14); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(new Color(0x94A3B8));
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawOval(2, 2, 8, 8);
            g2.drawLine(9, 9, 12, 12);
        }
    }

    private static final class CloseIcon extends MiniVectorIcon {
        CloseIcon() { super(11); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(new Color(0x94A3B8));
            g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(2, 2, 9, 9);
            g2.drawLine(9, 2, 2, 9);
        }
    }

    private static final class PlayIcon extends MiniVectorIcon {
        PlayIcon() { super(14); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(new Color(0x22C55E));
            int[] xs = {3, 12, 3};
            int[] ys = {2, 7, 12};
            g2.fillPolygon(xs, ys, 3);
        }
    }

    private static final class BoltIcon extends MiniVectorIcon {
        BoltIcon() { super(14); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(new Color(0xF59E0B));
            int[] xs = {8, 3, 7, 6, 11, 7};
            int[] ys = {1, 8, 8, 13, 6, 6};
            g2.fillPolygon(xs, ys, 6);
        }
    }

    private static final class TrashIcon extends MiniVectorIcon {
        TrashIcon() { super(14); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(new Color(0xEF4444));
            g2.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(2, 4, 12, 4);
            g2.drawLine(5, 2, 9, 2);
            g2.drawRoundRect(4, 4, 6, 8, 2, 2);
        }
    }

    private static final class RefreshIcon extends MiniVectorIcon {
        RefreshIcon() { super(14); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(baseColor(c));
            g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawArc(2, 2, 10, 10, 45, 280);
            g2.drawLine(10, 2, 12, 5);
            g2.drawLine(9, 5, 12, 5);
        }
    }

    private static final class FolderIcon extends MiniVectorIcon {
        FolderIcon() { super(15); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(new Color(0xFBBF24));
            g2.fillRoundRect(1, 4, 13, 9, 3, 3);
            g2.fillRoundRect(1, 2, 6, 4, 2, 2);
        }
    }

    private static final class CollectionIcon extends MiniVectorIcon {
        CollectionIcon() { super(15); }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(new Color(0x3B82F6));
            g2.fillRoundRect(2, 2, 11, 11, 3, 3);
            g2.setColor(Color.WHITE);
            g2.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(5, 6, 10, 6);
            g2.drawLine(5, 9, 8, 9);
        }
    }

    private static final class ThemeIcon extends MiniVectorIcon {
        private final boolean sun;
        ThemeIcon(boolean sun) { super(14); this.sun = sun; }
        @Override void paint(Graphics2D g2, Component c, int s) {
            g2.setColor(sun ? new Color(0xFBBF24) : new Color(0x60A5FA));
            if (sun) {
                g2.fillOval(4, 4, 6, 6);
                g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(7, 1, 7, 2);
                g2.drawLine(7, 12, 7, 13);
                g2.drawLine(1, 7, 2, 7);
                g2.drawLine(12, 7, 13, 7);
            } else {
                g2.fillOval(3, 2, 9, 10);
                Color bg = UIManager.getColor("ToolBar.background");
                if (bg == null) {
                    bg = UIManager.getColor("Panel.background");
                }
                g2.setColor(bg != null ? bg : new Color(0xF1F5F9));
                g2.fillOval(6, 1, 8, 9);
            }
        }
    }
}