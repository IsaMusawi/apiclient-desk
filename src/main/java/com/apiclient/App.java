package com.apiclient;

import com.apiclient.core.CoreRequestEngine;
import com.apiclient.storage.CollectionRepository;
import com.apiclient.storage.HistoryRepository;
import com.apiclient.storage.WorkspacePaths;
import com.apiclient.storage.WorkspaceState;
import com.apiclient.ui.MainFrame;
import com.apiclient.ui.WorkspaceBridgeFactory;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public final class App {

    private static final Logger log = LoggerFactory.getLogger(App.class);

    private App() {
    }

    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((t, ex) -> {
            System.err.println("[FATAL] Uncaught exception pada thread " + t.getName() + ":");
            ex.printStackTrace(System.err);
            log.error("Uncaught exception pada thread {}", t.getName(), ex);
        });

        WorkspacePaths paths = WorkspacePaths.defaultLocation();
        WorkspaceState initialState = WorkspaceState.load(paths.workspaceStateFile());

        try {
            if (initialState.darkMode()) {
                FlatDarkLaf.setup();
            } else {
                FlatLightLaf.setup();
            }
            UIManager.put("Button.arc", 6);
            UIManager.put("Component.arc", 6);
            UIManager.put("TextComponent.arc", 6);
            UIManager.put("TabbedPane.showTabSeparators", true);
        } catch (Throwable ex) {
            handleStartupFailure("Gagal memuat tema FlatLaf", ex);
            return;
        }

        SwingUtilities.invokeLater(() -> {
            try {
                paths.ensureDirectories();
                CollectionRepository collectionRepo = new CollectionRepository(paths);
                HistoryRepository historyRepo = new HistoryRepository(paths);

                com.apiclient.core.AppSettings appSettings =
                        com.apiclient.core.AppSettings.load(paths.rootDir().resolve("app-settings.json"));
                CoreRequestEngine engine = new CoreRequestEngine(appSettings);

                com.apiclient.security.SecretStore secretStore =
                        new com.apiclient.security.OsSecretStore(paths.collectionsDir().getParent());
                MainFrame.WorkspaceBridge bridge = WorkspaceBridgeFactory.create(collectionRepo, historyRepo);

                MainFrame frame = new MainFrame(
                        engine,
                        historyRepo,
                        secretStore,
                        paths.collectionsDir().getParent(),
                        bridge,
                        initialState
                );
                frame.setVisible(true);
            } catch (Throwable ex) {
                handleStartupFailure("Gagal membuka jendela utama", ex);
            }
        });
    }

    private static void handleStartupFailure(String title, Throwable ex) {
        System.err.println("[FATAL] " + title + ":");
        ex.printStackTrace(System.err);
        log.error(title, ex);
        try {
            String detail = ex.getClass().getName()
                    + (ex.getMessage() != null ? ": " + ex.getMessage() : "");
            JOptionPane.showMessageDialog(null, detail, title, JOptionPane.ERROR_MESSAGE);
        } catch (Throwable ignored) {
        }
        System.exit(1);
    }
}