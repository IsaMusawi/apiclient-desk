package com.apiclient.ui;

import com.apiclient.core.KeyValuePair;
import com.apiclient.storage.CollectionRepository;
import com.apiclient.storage.EnvironmentProfile;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class EnvironmentDialog extends JDialog {

    private final CollectionRepository repository;
    private final DefaultListModel<EnvironmentProfile> listModel = new DefaultListModel<>();
    private final JList<EnvironmentProfile> envList = new JList<>(listModel);
    private final KeyValueTableModel varsModel = new KeyValueTableModel(true);
    private final JTable varsTable = new JTable(varsModel);
    private final JLabel selectedTitle = new JLabel("Variabel");

    private final List<String> deletedIds = new ArrayList<>();
    private EnvironmentProfile currentEditing;
    private boolean saved;

    public EnvironmentDialog(JFrame owner, EnvironmentProfile global, List<EnvironmentProfile> envs, CollectionRepository repository) {
        super(owner, "Kelola Environment & Variabel", true);
        this.repository = repository;

        setSize(760, 480);
        setLocationRelativeTo(owner);

        listModel.addElement(global);
        for (EnvironmentProfile env : envs) {
            listModel.addElement(env);
        }

        buildLayout();
        envList.setSelectedIndex(0);
    }

    private void buildLayout() {
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Left side: list of environments
        JPanel leftPanel = new JPanel(new BorderLayout(0, 6));
        envList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        envList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                flushCurrentToModel();
                loadSelected();
            }
        });

        JPanel leftButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton addEnvBtn = new JButton("+ Baru");
        JButton renameBtn = new JButton("Rename");
        JButton deleteBtn = new JButton("Hapus");

        addEnvBtn.addActionListener(e -> onAddEnv());
        renameBtn.addActionListener(e -> onRenameEnv());
        deleteBtn.addActionListener(e -> onDeleteEnv());

        leftButtons.add(addEnvBtn);
        leftButtons.add(renameBtn);
        leftButtons.add(deleteBtn);

        leftPanel.add(leftButtons, BorderLayout.NORTH);
        leftPanel.add(new JScrollPane(envList), BorderLayout.CENTER);

        // Right side: variables table
        JPanel rightPanel = new JPanel(new BorderLayout(0, 6));
        JPanel rightTop = new JPanel(new BorderLayout());
        selectedTitle.setFont(selectedTitle.getFont().deriveFont(13f).deriveFont(java.awt.Font.BOLD));
        rightTop.add(selectedTitle, BorderLayout.WEST);

        JPanel tableBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton addVarBtn = new JButton("+ Variabel");
        JButton removeVarBtn = new JButton("- Hapus");

        addVarBtn.addActionListener(e -> {
            varsModel.addRow(true, "", "");
            int last = varsModel.getRowCount() - 1;
            varsTable.setRowSelectionInterval(last, last);
            varsTable.editCellAt(last, 1);
            if (varsTable.getEditorComponent() != null) {
                varsTable.getEditorComponent().requestFocusInWindow();
            }
        });
        removeVarBtn.addActionListener(e -> {
            stopEditing();
            int row = varsTable.getSelectedRow();
            if (row >= 0) {
                varsModel.removeRow(row);
            }
        });
        tableBtns.add(addVarBtn);
        tableBtns.add(removeVarBtn);
        rightTop.add(tableBtns, BorderLayout.EAST);

        varsTable.setRowHeight(24);
        varsTable.setFillsViewportHeight(true);
        varsTable.getColumnModel().getColumn(0).setMaxWidth(60);
        varsTable.getColumnModel().getColumn(0).setPreferredWidth(50);

        JLabel warningLabel = new JLabel(
                "Catatan: simpan nilai non-rahasia saja (OS Keyring untuk secret hadir di Tahap 2)."
        );
        warningLabel.setForeground(new Color(210, 165, 80));

        rightPanel.add(rightTop, BorderLayout.NORTH);
        rightPanel.add(new JScrollPane(varsTable), BorderLayout.CENTER);
        rightPanel.add(warningLabel, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPanel, rightPanel);
        split.setDividerLocation(230);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton cancelBtn = new JButton("Batal");
        JButton saveBtn = new JButton("Simpan & Tutup");
        cancelBtn.addActionListener(e -> dispose());
        saveBtn.addActionListener(e -> onSaveAll());
        footer.add(cancelBtn);
        footer.add(saveBtn);

        root.add(split, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private void onAddEnv() {
        String name = JOptionPane.showInputDialog(this, "Nama Environment:", "Environment Baru", JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        flushCurrentToModel();
        EnvironmentProfile created = new EnvironmentProfile(
                EnvironmentProfile.CURRENT_SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                name.trim(),
                List.of(new KeyValuePair(true, "", "")),
                System.currentTimeMillis()
        );
        listModel.addElement(created);
        envList.setSelectedValue(created, true);
    }

    private void onRenameEnv() {
        EnvironmentProfile selected = envList.getSelectedValue();
        if (selected == null || EnvironmentProfile.GLOBAL_ID.equals(selected.id())) {
            JOptionPane.showMessageDialog(this, "Profil Global tidak bisa diganti nama.");
            return;
        }
        String newName = JOptionPane.showInputDialog(this, "Nama baru:", selected.name());
        if (newName == null || newName.isBlank()) {
            return;
        }
        flushCurrentToModel();
        int idx = envList.getSelectedIndex();
        EnvironmentProfile current = listModel.get(idx);
        EnvironmentProfile renamed = new EnvironmentProfile(
                current.schemaVersion(),
                current.id(),
                newName.trim(),
                current.variables(),
                System.currentTimeMillis()
        );
        listModel.set(idx, renamed);
        currentEditing = renamed;
        selectedTitle.setText("Variabel — " + renamed.name());
    }

    private void onDeleteEnv() {
        EnvironmentProfile selected = envList.getSelectedValue();
        if (selected == null || EnvironmentProfile.GLOBAL_ID.equals(selected.id())) {
            JOptionPane.showMessageDialog(this, "Profil Global tidak dapat dihapus.");
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(
                this,
                "Hapus environment '" + selected.name() + "'?",
                "Konfirmasi Hapus",
                JOptionPane.YES_NO_OPTION
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        deletedIds.add(selected.id());
        currentEditing = null;
        listModel.removeElement(selected);
        envList.setSelectedIndex(0);
    }

    private void flushCurrentToModel() {
        stopEditing();
        if (currentEditing == null) {
            return;
        }
        for (int i = 0; i < listModel.size(); i++) {
            EnvironmentProfile item = listModel.get(i);
            if (item.id().equals(currentEditing.id())) {
                listModel.set(i, new EnvironmentProfile(
                        item.schemaVersion(),
                        item.id(),
                        item.name(),
                        varsModel.getRows(),
                        System.currentTimeMillis()
                ));
                break;
            }
        }
    }

    private void loadSelected() {
        EnvironmentProfile selected = envList.getSelectedValue();
        currentEditing = selected;
        if (selected == null) {
            selectedTitle.setText("Variabel");
            varsModel.setRows(List.of());
            return;
        }
        selectedTitle.setText("Variabel — " + selected.name()
                + (EnvironmentProfile.GLOBAL_ID.equals(selected.id()) ? " (berlaku di semua environment)" : ""));
        varsModel.setRows(selected.variables());
    }

    private void onSaveAll() {
        flushCurrentToModel();
        try {
            for (String deletedId : deletedIds) {
                repository.deleteEnvironment(deletedId);
            }
            for (int i = 0; i < listModel.size(); i++) {
                repository.saveEnvironment(listModel.get(i));
            }
            saved = true;
            dispose();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Gagal menyimpan environment: " + ex.getMessage(),
                    "Error Penyimpanan", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void stopEditing() {
        if (varsTable.isEditing() && varsTable.getCellEditor() != null) {
            varsTable.getCellEditor().stopCellEditing();
        }
    }

    public boolean isSaved() {
        return saved;
    }
}