package com.apiclient.ui;

import com.apiclient.core.KeyValuePair;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.List;

public class KeyValueTableModel extends AbstractTableModel {

    private final String[] columns;
    private final List<KeyValuePair> rows = new ArrayList<>();
    private final boolean editable;

    public KeyValueTableModel(boolean editable) {
        this.editable = editable;
        this.columns = editable
                ? new String[]{"Aktif", "Key", "Value"}
                : new String[]{"Header", "Value"};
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
        if (editable && columnIndex == 0) {
            return Boolean.class;
        }
        return String.class;
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return editable;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        KeyValuePair pair = rows.get(rowIndex);
        if (editable) {
            return switch (columnIndex) {
                case 0 -> pair.enabled();
                case 1 -> pair.key();
                case 2 -> pair.value();
                default -> "";
            };
        }
        return columnIndex == 0 ? pair.key() : pair.value();
    }

    @Override
    public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
        if (!editable) {
            return;
        }
        KeyValuePair current = rows.get(rowIndex);
        KeyValuePair updated = switch (columnIndex) {
            case 0 -> new KeyValuePair(Boolean.TRUE.equals(aValue), current.key(), current.value());
            case 1 -> new KeyValuePair(current.enabled(), aValue == null ? "" : aValue.toString(), current.value());
            case 2 -> new KeyValuePair(current.enabled(), current.key(), aValue == null ? "" : aValue.toString());
            default -> current;
        };
        rows.set(rowIndex, updated);
        fireTableRowsUpdated(rowIndex, rowIndex);
    }

    public void addRow(boolean enabled, String key, String value) {
        int idx = rows.size();
        rows.add(new KeyValuePair(enabled, key, value));
        fireTableRowsInserted(idx, idx);
    }

    public void removeRow(int index) {
        if (index >= 0 && index < rows.size()) {
            rows.remove(index);
            fireTableRowsDeleted(index, index);
        }
    }

    public void setRows(List<KeyValuePair> newRows) {
        rows.clear();
        if (newRows != null) {
            rows.addAll(newRows);
        }
        fireTableDataChanged();
    }

    public List<KeyValuePair> getRows() {
        return List.copyOf(rows);
    }
}