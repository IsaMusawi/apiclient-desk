package com.apiclient.ui;

import com.apiclient.core.CoreRequestEngine;
import com.apiclient.core.HttpRequestData;
import com.apiclient.core.HttpResponseData;
import com.apiclient.stress.StressTestOrchestrator;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.apiclient.storage.WorkspaceState;
import java.awt.Frame;

import javax.swing.AbstractAction;
import javax.swing.DefaultListModel;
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
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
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

    private final ExecutorService requestExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "apiclient-http-worker");
        t.setDaemon(true);
        return t;
    });

    private boolean darkMode;
    private boolean updatingEnvBox;
    private boolean updatingTheme;
    private List<HistoryItem> allHistory = new ArrayList<>();

    // Top controls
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
    private final JLabel statusLabel = new JLabel("Siap.");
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
        fileMenu.add(menuItem("Tutup Tab Aktif", KeyStroke.getKeyStroke(KeyEvent.VK_W, shortcut),
                this::closeActiveTab));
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

        // Environment
        JMenu envMenu = new JMenu("Environment");
        envMenu.add(menuItem("Kelola Environment...", null, this::showEnvironmentDialog));

        // Tools
        JMenu toolsMenu = new JMenu("Tools");
        toolsMenu.add(menuItem("Base64 Encoder / Decoder...", null, () -> Base64ToolDialog.showDialog(this)));
        menuBar.add(toolsMenu);

        // View
        JMenu viewMenu = new JMenu("View");
        viewMenu.add(menuItem("Ganti Tema (Dark / Light)", null, () -> applyTheme(!darkMode)));

        menuBar.add(fileMenu);
        menuBar.add(reqMenu);
        menuBar.add(envMenu);
        menuBar.add(viewMenu);
        return menuBar;
    }

    private void buildLayout() {
        JPanel root = new JPanel(new BorderLayout());
        root.add(buildToolbar(), BorderLayout.NORTH);

        JTabbedPane sidebarTabs = new JTabbedPane();
        sidebarTabs.addTab("Collections", buildCollectionsPanel());
        sidebarTabs.addTab("History", buildHistoryPanel());
        sidebarTabs.setPreferredSize(new Dimension(280, 600));

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebarTabs, requestTabsPane);
        mainSplit.setResizeWeight(0.22);
        mainSplit.setContinuousLayout(true);

        root.add(mainSplit, BorderLayout.CENTER);
        root.add(buildStatusBar(), BorderLayout.SOUTH);

        setContentPane(root);
    }

    private JToolBar buildToolbar() {
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        bar.setBorder(new EmptyBorder(4, 6, 4, 6));

        JButton newTabBtn = new JButton("+ Tab");
        newTabBtn.addActionListener(e -> openNewTab());

        JButton saveBtn = new JButton("Save");
        saveBtn.addActionListener(e -> saveActiveTab(false));

        JButton importCurlBtn = new JButton("Import cURL");
        importCurlBtn.addActionListener(e -> importCurl());

        JButton exportCurlBtn = new JButton("Export cURL");
        exportCurlBtn.addActionListener(e -> exportCurl());

        JButton stressBtn = new JButton("Stress Test");
        stressBtn.addActionListener(e -> openStressTestTab());

        JButton manageEnvBtn = new JButton("Env...");
        manageEnvBtn.addActionListener(e -> showEnvironmentDialog());

        envBox.setMaximumSize(new Dimension(230, 30));
        envBox.setPreferredSize(new Dimension(190, 28));

        bar.add(newTabBtn);
        bar.addSeparator();
        bar.add(saveBtn);
        bar.addSeparator();
        bar.add(importCurlBtn);
        bar.add(exportCurlBtn);
        bar.add(stressBtn);
        bar.addSeparator();
        bar.add(new JLabel(" Environment: "));
        bar.add(envBox);
        bar.add(manageEnvBtn);
        bar.addSeparator();
        bar.add(themeToggle);
        return bar;
    }

    private JPanel buildCollectionsPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(new EmptyBorder(4, 4, 4, 4));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton newColBtn = new JButton("+ Koleksi");
        JButton newFolderBtn = new JButton("+ Folder");
        JButton deleteBtn = new JButton("Hapus");
        JButton refreshBtn = new JButton("Muat Ulang");

        newColBtn.addActionListener(e -> createCollectionPrompt());
        newFolderBtn.addActionListener(e -> createFolderInSelected());
        deleteBtn.addActionListener(e -> deleteSelectedTreeItem());
        refreshBtn.addActionListener(e -> refreshCollectionsTree());

        actions.add(newColBtn);
        actions.add(newFolderBtn);
        actions.add(deleteBtn);
        actions.add(refreshBtn);

        collectionTree.setRootVisible(false);
        collectionTree.setShowsRootHandles(true);
        collectionTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);

        panel.add(actions, BorderLayout.NORTH);
        panel.add(new JScrollPane(collectionTree), BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildHistoryPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(new EmptyBorder(4, 4, 4, 4));

        JPanel top = new JPanel(new BorderLayout(4, 4));
        historySearchField.setToolTipText("Filter history berdasarkan URL, method, atau status");
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton refreshBtn = new JButton("Refresh");
        JButton clearBtn = new JButton("Clear");
        refreshBtn.addActionListener(e -> refreshHistory());
        clearBtn.addActionListener(e -> clearHistory());
        btns.add(refreshBtn);
        btns.add(clearBtn);

        top.add(historySearchField, BorderLayout.CENTER);
        top.add(btns, BorderLayout.EAST);

        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(historyList), BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setBorder(new EmptyBorder(3, 8, 4, 8));
        bar.add(statusLabel, BorderLayout.WEST);
        bar.add(secretBackendLabel, BorderLayout.EAST);
        return bar;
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
        requestTabsPane.setTabComponentAt(idx, createStressTabHeader(stressPanel, title));
        requestTabsPane.setSelectedIndex(idx);
        setStatus("Stress Test Dashboard dibuka.");
    }

    private JPanel createStressTabHeader(StressTestPanel panel, String title) {
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        header.setOpaque(false);

        JLabel titleLabel = new JLabel(title);
        JButton closeBtn = new JButton("x");
        closeBtn.setBorderPainted(false);
        closeBtn.setContentAreaFilled(false);
        closeBtn.setFocusable(false);
        closeBtn.setMargin(new Insets(0, 4, 0, 2));
        closeBtn.setToolTipText("Tutup tab Stress Test");
        closeBtn.addActionListener(e -> {
            panel.emergencyStop();
            int idx = requestTabsPane.indexOfComponent(panel);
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
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        header.setOpaque(false);

        JLabel titleLabel = new JLabel(tab.getTabTitle());
        JButton closeBtn = new JButton("x");
        closeBtn.setBorderPainted(false);
        closeBtn.setContentAreaFilled(false);
        closeBtn.setFocusable(false);
        closeBtn.setMargin(new Insets(0, 4, 0, 2));
        closeBtn.setToolTipText("Tutup tab");
        closeBtn.addActionListener(e -> closeTab(tab));

        header.add(titleLabel);
        header.add(closeBtn);
        return header;
    }

    private void refreshTabTitles() {
        SwingUtilities.invokeLater(() -> {
            for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
                Component comp = requestTabsPane.getComponentAt(i);
                if (comp instanceof RequestTabPanel tab) {
                    String title = tab.getTabTitle();
                    requestTabsPane.setTitleAt(i, title);
                    Component header = requestTabsPane.getTabComponentAt(i);
                    if (header instanceof JPanel panel && panel.getComponentCount() > 0
                            && panel.getComponent(0) instanceof JLabel lbl) {
                        lbl.setText(title);
                    }
                }
            }
        });
    }

    private RequestTabPanel getActiveTab() {
        Component comp = requestTabsPane.getSelectedComponent();
        return comp instanceof RequestTabPanel tab ? tab : null;
    }

    private void closeActiveTab() {
        Component comp = requestTabsPane.getSelectedComponent();
        if (comp instanceof RequestTabPanel tab) {
            closeTab(tab);
        } else if (comp instanceof StressTestPanel stressPanel) {
            stressPanel.emergencyStop();
            requestTabsPane.remove(stressPanel);
            if (requestTabsPane.getTabCount() == 0) {
                openNewTab();
            }
        }
    }

    private boolean closeTab(RequestTabPanel tab) {
        if (tab.isDirty()) {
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
        tab.cancelActiveRequest();
        int idx = requestTabsPane.indexOfComponent(tab);
        if (idx >= 0) {
            requestTabsPane.removeTabAt(idx);
        }
        if (requestTabsPane.getTabCount() == 0) {
            openNewTab();
        }
        return true;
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
            rootNode.removeAllChildren();
            List<CollectionItem> collections = nonNullList(bridge.listCollections());
            for (CollectionItem col : collections) {
                DefaultMutableTreeNode colNode = new DefaultMutableTreeNode(
                        new TreeNodeData(NodeKind.COLLECTION, col.id(), null, null, col.name(), null));
                List<FolderItem> folders = nonNullList(bridge.listFolders(col.id()));
                List<SavedRequestRecord> requests = nonNullList(bridge.listRequests(col.id()));

                Map<String, DefaultMutableTreeNode> folderNodes = new LinkedHashMap<>();
                for (FolderItem f : folders) {
                    TreeNodeData data = new TreeNodeData(NodeKind.FOLDER, col.id(), f.id(), null, f.name(), null);
                    folderNodes.put(f.id(), new DefaultMutableTreeNode(data));
                }
                for (FolderItem f : folders) {
                    DefaultMutableTreeNode node = folderNodes.get(f.id());
                    String parentId = f.parentFolderId();
                    if (parentId != null && folderNodes.containsKey(parentId)) {
                        folderNodes.get(parentId).add(node);
                    } else {
                        colNode.add(node);
                    }
                }
                for (SavedRequestRecord rec : requests) {
                    SavedRequest req = rec.request();
                    String label = "[" + req.method().name() + "] " + req.name();
                    DefaultMutableTreeNode reqNode = new DefaultMutableTreeNode(
                            new TreeNodeData(NodeKind.REQUEST, col.id(), rec.folderId(), req.id(), label, req));
                    if (rec.folderId() != null && folderNodes.containsKey(rec.folderId())) {
                        folderNodes.get(rec.folderId()).add(reqNode);
                    } else {
                        colNode.add(reqNode);
                    }
                }
                rootNode.add(colNode);
            }
            treeModel.reload();
            for (int i = 0; i < collectionTree.getRowCount(); i++) {
                collectionTree.expandRow(i);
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
            }
            bridge.deleteCollection(data.collectionId());
        } else if (data.kind() == NodeKind.FOLDER) {
            Set<String> folderIds = collectDescendantFolderIds(data.collectionId(), data.folderId());
            for (SavedRequestRecord rec : nonNullList(bridge.listRequests(data.collectionId()))) {
                if (rec.folderId() != null && folderIds.contains(rec.folderId())) {
                    deleteAuthForRequest(rec.request().id());
                }
            }
            bridge.deleteFolder(data.collectionId(), data.folderId());
        } else if (data.kind() == NodeKind.REQUEST) {
            deleteAuthForRequest(data.requestId());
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
                popup.addSeparator();
            }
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
        dialog.setSize(760, 460);
        dialog.setLocationRelativeTo(this);

        DefaultListModel<EnvironmentItem> envModel = new DefaultListModel<>();
        JList<EnvironmentItem> envList = new JList<>(envModel);
        envList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        KeyValueTableModel varModel = new KeyValueTableModel(true);
        JTable varTable = new JTable(varModel);
        varTable.setRowHeight(24);
        varTable.getColumnModel().getColumn(0).setMaxWidth(60);

        Runnable loadList = () -> {
            EnvironmentItem prev = envList.getSelectedValue();
            String prevId = prev == null ? null : prev.id();
            envModel.clear();

            // Selalu tampilkan Global di baris paling atas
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

        JPanel left = new JPanel(new BorderLayout(0, 4));
        left.setPreferredSize(new Dimension(200, 300));
        left.add(leftBtns, BorderLayout.NORTH);
        left.add(new JScrollPane(envList), BorderLayout.CENTER);

        JPanel rightBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        rightBtns.add(addVarBtn);
        rightBtns.add(delVarBtn);
        rightBtns.add(saveVarBtn);

        JLabel hint = new JLabel("Catatan: simpan password/token sensitif di tab Auth (OS SecretStore), bukan di variabel biasa.");
        JPanel right = new JPanel(new BorderLayout(0, 4));
        right.add(rightBtns, BorderLayout.NORTH);
        right.add(new JScrollPane(varTable), BorderLayout.CENTER);
        right.add(hint, BorderLayout.SOUTH);

        JButton closeBtn = new JButton("Tutup");
        closeBtn.addActionListener(e -> dialog.dispose());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        bottom.add(closeBtn);

        JPanel content = new JPanel(new BorderLayout(8, 6));
        content.setBorder(new EmptyBorder(8, 8, 8, 8));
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
        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof RequestTabPanel tab) {
                tab.applyTheme(dark);
            }
        }
        updatingTheme = true;
        try {
            themeToggle.setSelected(dark);
            themeToggle.setText(dark ? "Light Mode" : "Dark Mode");
        } finally {
            updatingTheme = false;
        }
        refreshTabTitles();
    }

    private void applyLookAndFeel(boolean dark) {
        String className = dark ? "com.formdev.flatlaf.FlatDarkLaf" : "com.formdev.flatlaf.FlatLightLaf";
        try {
            UIManager.setLookAndFeel(className);
            Class<?> flatLafClass = Class.forName("com.formdev.flatlaf.FlatLaf");
            flatLafClass.getMethod("updateUI").invoke(null);
            return;
        } catch (Exception ignored) {
            // fallback standar Swing
        }
        SwingUtilities.updateComponentTreeUI(this);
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
                    ts.method() == null ? com.apiclient.core.HttpMethod.GET : ts.method(),
                    ts.url() == null ? "" : ts.url(),
                    nonNullList(ts.queryParams()),
                    nonNullList(ts.headers()),
                    ts.bodyType() == null ? com.apiclient.core.BodyType.NONE : ts.bodyType(),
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
        for (RequestTabPanel tab : tabs) {
            tab.cancelActiveRequest();
        }

        for (int i = 0; i < requestTabsPane.getTabCount(); i++) {
            Component comp = requestTabsPane.getComponentAt(i);
            if (comp instanceof StressTestPanel stressPanel) {
                stressPanel.emergencyStop();
            }
        }

        saveWorkspaceState();
        requestExecutor.shutdownNow();
        dispose();
    }

    private void updateSecretBackendLabel() {
        String mode = secretStore.isOsBacked() ? "OS-backed" : "Memory-only";
        secretBackendLabel.setText("Secrets: " + secretStore.backendName() + " (" + mode + ")");
    }

    private void setStatus(String message) {
        statusLabel.setText(message);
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
    }
}