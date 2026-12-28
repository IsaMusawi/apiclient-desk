package com.apiclient.ui;

import com.apiclient.automation.AssertionRule;
import com.apiclient.automation.AssertionRule.AssertionType;
import com.apiclient.automation.AutomationMetaStore.AutomationSpec;
import com.apiclient.automation.VariableExtractor;
import com.apiclient.automation.VariableExtractor.Source;
import com.apiclient.automation.VariableExtractor.TargetScope;

import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;

public class AutomationRulesDialog extends JDialog {

    private final AssertionTableModel assertionModel = new AssertionTableModel();
    private final JTable assertionTable = new JTable(assertionModel);

    private final ExtractorTableModel extractorModel = new ExtractorTableModel();
    private final JTable extractorTable = new JTable(extractorModel);

    private AutomationSpec result;

    public AutomationRulesDialog(JFrame owner, String requestLabel, AutomationSpec current) {
        super(owner, "Assertions & Extractors — " + requestLabel, true);
        setSize(860, 480);
        setLocationRelativeTo(owner);

        if (current != null) {
            assertionModel.setRows(current.assertions());
            extractorModel.setRows(current.extractors());
        }

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Assertions", buildAssertionsTab());
        tabs.addTab("Variable Extractors", buildExtractorsTab());

        JButton saveBtn = new JButton("Simpan");
        JButton cancelBtn = new JButton("Batal");

        saveBtn.addActionListener(e -> onSave());
        cancelBtn.addActionListener(e -> dispose());

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        bottom.add(cancelBtn);
        bottom.add(saveBtn);

        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(new EmptyBorder(8, 8, 8, 8));
        root.add(tabs, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
    }

    public static AutomationSpec showDialog(JFrame owner, String requestLabel, AutomationSpec current) {
        AutomationRulesDialog dialog = new AutomationRulesDialog(owner, requestLabel, current);
        dialog.setVisible(true);
        return dialog.result;
    }

    private JPanel buildAssertionsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(6, 4, 4, 4));

        assertionTable.setRowHeight(25);
        assertionTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        TableColumn typeCol = assertionTable.getColumnModel().getColumn(1);
        typeCol.setCellEditor(new DefaultCellEditor(new JComboBox<>(AssertionType.values())));

        assertionTable.getColumnModel().getColumn(0).setPreferredWidth(90);
        assertionTable.getColumnModel().getColumn(1).setPreferredWidth(150);
        assertionTable.getColumnModel().getColumn(2).setPreferredWidth(130);
        assertionTable.getColumnModel().getColumn(3).setPreferredWidth(170);
        assertionTable.getColumnModel().getColumn(4).setPreferredWidth(160);

        JButton addStatusBtn = new JButton("+ Status 200");
        JButton addBtn = new JButton("+ Tambah Rule");
        JButton removeBtn = new JButton("- Hapus");

        addStatusBtn.addActionListener(e -> assertionModel.addRow(AssertionRule.statusEquals(200)));
        addBtn.addActionListener(e -> assertionModel.addRow(
                new AssertionRule("rule-" + (assertionModel.getRowCount() + 1),
                        AssertionType.JSON_PATH_EQUALS, "", "$.id", "")
        ));
        removeBtn.addActionListener(e -> {
            stopEditing(assertionTable);
            int row = assertionTable.getSelectedRow();
            if (row >= 0) {
                assertionModel.removeRow(row);
            }
        });

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        toolbar.add(addStatusBtn);
        toolbar.add(addBtn);
        toolbar.add(removeBtn);

        JLabel hint = new JLabel(
                "Catatan: HEADER_CONTAINS memakai kolom Header Name; JSON_PATH_EQUALS memakai kolom JSONPath; "
                        + "STATUS_EQUALS & MAX_DURATION_MS cukup isi kolom Expected."
        );

        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(new JScrollPane(assertionTable), BorderLayout.CENTER);
        panel.add(hint, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildExtractorsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(6, 4, 4, 4));

        extractorTable.setRowHeight(25);
        extractorTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        TableColumn sourceCol = extractorTable.getColumnModel().getColumn(0);
        sourceCol.setCellEditor(new DefaultCellEditor(new JComboBox<>(Source.values())));

        TableColumn scopeCol = extractorTable.getColumnModel().getColumn(3);
        scopeCol.setCellEditor(new DefaultCellEditor(new JComboBox<>(TargetScope.values())));

        extractorTable.getColumnModel().getColumn(0).setPreferredWidth(120);
        extractorTable.getColumnModel().getColumn(1).setPreferredWidth(240);
        extractorTable.getColumnModel().getColumn(2).setPreferredWidth(140);
        extractorTable.getColumnModel().getColumn(3).setPreferredWidth(140);
        extractorTable.getColumnModel().getColumn(4).setPreferredWidth(70);

        JButton addJsonBtn = new JButton("+ Dari JSON");
        JButton addHeaderBtn = new JButton("+ Dari Header");
        JButton addRegexBtn = new JButton("+ Dari Regex");
        JButton removeBtn = new JButton("- Hapus");

        addJsonBtn.addActionListener(e -> extractorModel.addRow(
                new VariableExtractor(Source.BODY_JSON, "$.data.token", "token", TargetScope.SESSION_OVERRIDE, false)
        ));
        addHeaderBtn.addActionListener(e -> extractorModel.addRow(
                new VariableExtractor(Source.HEADER, "Set-Cookie", "cookie", TargetScope.SESSION_OVERRIDE, false)
        ));
        addRegexBtn.addActionListener(e -> extractorModel.addRow(
                new VariableExtractor(Source.REGEX, "token=([A-Za-z0-9._-]+)", "token", TargetScope.SESSION_OVERRIDE, false)
        ));
        removeBtn.addActionListener(e -> {
            stopEditing(extractorTable);
            int row = extractorTable.getSelectedRow();
            if (row >= 0) {
                extractorModel.removeRow(row);
            }
        });

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        toolbar.add(addJsonBtn);
        toolbar.add(addHeaderBtn);
        toolbar.add(addRegexBtn);
        toolbar.add(removeBtn);

        JLabel hint = new JLabel(
                "Catatan: SESSION_OVERRIDE hanya berlaku selama sesi Chain Runner; ENV akan di-flush ke Global Environment."
        );

        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(new JScrollPane(extractorTable), BorderLayout.CENTER);
        panel.add(hint, BorderLayout.SOUTH);
        return panel;
    }

    private void onSave() {
        stopEditing(assertionTable);
        stopEditing(extractorTable);

        List<AssertionRule> assertions = new ArrayList<>();
        for (int i = 0; i < assertionModel.getRowCount(); i++) {
            AssertionRow row = assertionModel.rows.get(i);
            String id = row.id == null || row.id.isBlank() ? "rule-" + (i + 1) : row.id.trim();
            AssertionType type = row.type == null ? AssertionType.STATUS_EQUALS : row.type;
            String headerName = row.headerName == null ? "" : row.headerName.trim();
            String jsonPath = row.jsonPath == null ? "" : row.jsonPath.trim();
            String expected = row.expected == null ? "" : row.expected.trim();

            if (type == AssertionType.STATUS_EQUALS) {
                try {
                    Integer.parseInt(expected);
                } catch (NumberFormatException ex) {
                    showValidationError("Assertion baris " + (i + 1) + ": Expected harus berupa angka status HTTP.");
                    return;
                }
            } else if (type == AssertionType.MAX_DURATION_MS) {
                try {
                    double ms = Double.parseDouble(expected);
                    if (ms <= 0) {
                        showValidationError("Assertion baris " + (i + 1) + ": MAX_DURATION_MS harus > 0.");
                        return;
                    }
                } catch (NumberFormatException ex) {
                    showValidationError("Assertion baris " + (i + 1) + ": Expected harus berupa angka milidetik.");
                    return;
                }
            } else if (type == AssertionType.HEADER_CONTAINS && headerName.isEmpty()) {
                showValidationError("Assertion baris " + (i + 1) + ": Header Name wajib diisi untuk HEADER_CONTAINS.");
                return;
            } else if (type == AssertionType.JSON_PATH_EQUALS && jsonPath.isEmpty()) {
                showValidationError("Assertion baris " + (i + 1) + ": JSONPath wajib diisi untuk JSON_PATH_EQUALS.");
                return;
            }

            assertions.add(new AssertionRule(id, type, headerName, jsonPath, expected));
        }

        List<VariableExtractor> extractors = new ArrayList<>();
        for (int i = 0; i < extractorModel.getRowCount(); i++) {
            ExtractorRow row = extractorModel.rows.get(i);
            Source source = row.source == null ? Source.BODY_JSON : row.source;
            String expression = row.expression == null ? "" : row.expression.trim();
            String targetKey = row.targetKey == null ? "" : row.targetKey.trim();
            TargetScope scope = row.scope == null ? TargetScope.SESSION_OVERRIDE : row.scope;
            boolean required = row.required;

            if (expression.isEmpty() || targetKey.isEmpty()) {
                showValidationError("Extractor baris " + (i + 1) + ": Expression dan Target Key wajib diisi.");
                return;
            }

            extractors.add(new VariableExtractor(source, expression, targetKey, scope, required));
        }

        this.result = new AutomationSpec(assertions, extractors);
        dispose();
    }

    private void showValidationError(String message) {
        JOptionPane.showMessageDialog(this, message, "Validasi", JOptionPane.WARNING_MESSAGE);
    }

    private static void stopEditing(JTable table) {
        if (table != null && table.isEditing() && table.getCellEditor() != null) {
            table.getCellEditor().stopCellEditing();
        }
    }

    // ---- Models ----

    private static final class AssertionRow {
        String id;
        AssertionType type;
        String headerName;
        String jsonPath;
        String expected;

        AssertionRow(String id, AssertionType type, String headerName, String jsonPath, String expected) {
            this.id = id;
            this.type = type;
            this.headerName = headerName;
            this.jsonPath = jsonPath;
            this.expected = expected;
        }
    }

    private static final class AssertionTableModel extends AbstractTableModel {
        private final String[] columns = {"ID", "Type", "Header Name", "JSONPath", "Expected"};
        final List<AssertionRow> rows = new ArrayList<>();

        void setRows(List<AssertionRule> rules) {
            rows.clear();
            if (rules != null) {
                for (AssertionRule r : rules) {
                    rows.add(new AssertionRow(r.id(), r.type(), r.headerName(), r.jsonPath(), r.expected()));
                }
            }
            fireTableDataChanged();
        }

        void addRow(AssertionRule rule) {
            rows.add(new AssertionRow(rule.id(), rule.type(), rule.headerName(), rule.jsonPath(), rule.expected()));
            int idx = rows.size() - 1;
            fireTableRowsInserted(idx, idx);
        }

        void removeRow(int index) {
            rows.remove(index);
            fireTableRowsDeleted(index, index);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return true;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            AssertionRow r = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.id;
                case 1 -> r.type;
                case 2 -> r.headerName;
                case 3 -> r.jsonPath;
                case 4 -> r.expected;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            AssertionRow r = rows.get(rowIndex);
            switch (columnIndex) {
                case 0 -> r.id = aValue == null ? "" : aValue.toString();
                case 1 -> r.type = aValue instanceof AssertionType t ? t : AssertionType.STATUS_EQUALS;
                case 2 -> r.headerName = aValue == null ? "" : aValue.toString();
                case 3 -> r.jsonPath = aValue == null ? "" : aValue.toString();
                case 4 -> r.expected = aValue == null ? "" : aValue.toString();
                default -> {
                }
            }
            fireTableCellUpdated(rowIndex, columnIndex);
        }
    }

    private static final class ExtractorRow {
        Source source;
        String expression;
        String targetKey;
        TargetScope scope;
        boolean required;

        ExtractorRow(Source source, String expression, String targetKey, TargetScope scope, boolean required) {
            this.source = source;
            this.expression = expression;
            this.targetKey = targetKey;
            this.scope = scope;
            this.required = required;
        }
    }

    private static final class ExtractorTableModel extends AbstractTableModel {
        private final String[] columns = {"Source", "Expression", "Target Key", "Scope", "Required"};
        final List<ExtractorRow> rows = new ArrayList<>();

        void setRows(List<VariableExtractor> extractors) {
            rows.clear();
            if (extractors != null) {
                for (VariableExtractor ex : extractors) {
                    rows.add(new ExtractorRow(ex.source(), ex.expression(), ex.targetKey(), ex.scope(), ex.required()));
                }
            }
            fireTableDataChanged();
        }

        void addRow(VariableExtractor ex) {
            rows.add(new ExtractorRow(ex.source(), ex.expression(), ex.targetKey(), ex.scope(), ex.required()));
            int idx = rows.size() - 1;
            fireTableRowsInserted(idx, idx);
        }

        void removeRow(int index) {
            rows.remove(index);
            fireTableRowsDeleted(index, index);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            if (columnIndex == 4) {
                return Boolean.class;
            }
            return super.getColumnClass(columnIndex);
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return true;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ExtractorRow r = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.source;
                case 1 -> r.expression;
                case 2 -> r.targetKey;
                case 3 -> r.scope;
                case 4 -> r.required;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            ExtractorRow r = rows.get(rowIndex);
            switch (columnIndex) {
                case 0 -> r.source = aValue instanceof Source s ? s : Source.BODY_JSON;
                case 1 -> r.expression = aValue == null ? "" : aValue.toString();
                case 2 -> r.targetKey = aValue == null ? "" : aValue.toString();
                case 3 -> r.scope = aValue instanceof TargetScope sc ? sc : TargetScope.SESSION_OVERRIDE;
                case 4 -> r.required = Boolean.TRUE.equals(aValue);
                default -> {
                }
            }
            fireTableCellUpdated(rowIndex, columnIndex);
        }
    }
}