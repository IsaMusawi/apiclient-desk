package com.apiclient.ui;

import com.apiclient.io.CollectionJsonCodec;
import com.apiclient.io.CollectionPortModel.ImportReport;
import com.apiclient.io.CollectionPortModel.ImportedCollection;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Component;
import java.io.File;
import java.nio.file.Path;

public final class CollectionIoHelper {

    private CollectionIoHelper() {
    }

    public static ImportReport chooseAndImport(Component parent) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Import Koleksi JSON (Native / Postman v2.1)");
        chooser.setFileFilter(new FileNameExtensionFilter("JSON Files (*.json)", "json"));
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        Path file = chooser.getSelectedFile().toPath();
        try {
            ImportReport report = CollectionJsonCodec.importFromFile(file);
            StringBuilder msg = new StringBuilder("Format terdeteksi: ")
                    .append(report.detectedFormat())
                    .append("\nKoleksi: ").append(report.collection().name());
            if (!report.warnings().isEmpty()) {
                msg.append("\n\nCatatan:\n- ").append(String.join("\n- ", report.warnings()));
            }
            JOptionPane.showMessageDialog(parent, msg.toString(),
                    "Import Berhasil", JOptionPane.INFORMATION_MESSAGE);
            return report;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent,
                    "Gagal import koleksi:\n" + ex.getMessage(),
                    "Error Import", JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    public static void chooseAndExport(Component parent, ImportedCollection collection, boolean postmanV21) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(postmanV21 ? "Export Postman Collection v2.1" : "Export Koleksi Native JSON");
        chooser.setFileFilter(new FileNameExtensionFilter("JSON Files (*.json)", "json"));
        chooser.setSelectedFile(new File(sanitizeFilename(collection.name())
                + (postmanV21 ? ".postman_collection.json" : ".apiclient.json")));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        int sanitizeChoice = JOptionPane.showConfirmDialog(
                parent,
                "Samarkan token, password, cookie, dan API key sebelum export? (Disarankan)",
                "Report Sanitizer",
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (sanitizeChoice == JOptionPane.CANCEL_OPTION || sanitizeChoice == JOptionPane.CLOSED_OPTION) {
            return;
        }
        boolean sanitize = sanitizeChoice == JOptionPane.YES_OPTION;
        Path target = chooser.getSelectedFile().toPath();
        try {
            String json = postmanV21
                    ? CollectionJsonCodec.exportPostmanV21Json(collection, sanitize)
                    : CollectionJsonCodec.exportNativeJson(collection, sanitize);
            CollectionJsonCodec.writeToFile(target, json);
            JOptionPane.showMessageDialog(parent,
                    "Koleksi tersimpan ke:\n" + target,
                    "Export Berhasil", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent,
                    "Gagal export koleksi:\n" + ex.getMessage(),
                    "Error Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String sanitizeFilename(String name) {
        if (name == null || name.isBlank()) {
            return "collection";
        }
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}