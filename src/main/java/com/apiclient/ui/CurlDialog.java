package com.apiclient.ui;

import com.apiclient.core.HttpRequestData;
import com.apiclient.io.CurlExporter;
import com.apiclient.io.CurlExporter.Dialect;
import com.apiclient.io.CurlParser;
import com.apiclient.io.CurlParser.ParsedCurlResult;
import com.apiclient.security.AuthConfig;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;

public final class CurlDialog {

    private CurlDialog() {
    }

    public static ParsedCurlResult showImportDialog(Component parent) {
        JTextArea input = new JTextArea(12, 68);
        input.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        input.setLineWrap(true);

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(6, 6, 6, 6));
        panel.add(new JLabel("Tempel perintah cURL (bash/zsh atau Windows CMD ^):"), BorderLayout.NORTH);
        panel.add(new JScrollPane(input), BorderLayout.CENTER);

        int choice = JOptionPane.showConfirmDialog(
                parent, panel, "Import cURL", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return null;
        }
        try {
            ParsedCurlResult result = CurlParser.parse(input.getText());
            if (!result.warnings().isEmpty()) {
                JOptionPane.showMessageDialog(parent,
                        String.join("\n", result.warnings()),
                        "Catatan Import cURL", JOptionPane.INFORMATION_MESSAGE);
            }
            return result;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent,
                    "Gagal mem-parse cURL:\n" + ex.getMessage(),
                    "Import cURL Error", JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    public static void showExportDialog(Component parent, HttpRequestData request, AuthConfig auth) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(parent), "Export sebagai cURL");
        dialog.setModal(true);
        dialog.setSize(720, 420);
        dialog.setLocationRelativeTo(parent);

        JComboBox<Dialect> dialectBox = new JComboBox<>(Dialect.values());
        JCheckBox sanitizeBox = new JCheckBox("Samarkan secret (Sanitize)", true);
        JTextArea output = new JTextArea();
        output.setEditable(false);
        output.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        Runnable refresh = () -> {
            Dialect d = (Dialect) dialectBox.getSelectedItem();
            output.setText(CurlExporter.export(request, auth,
                    d == null ? Dialect.POSIX : d, sanitizeBox.isSelected()));
            output.setCaretPosition(0);
        };
        dialectBox.addActionListener(e -> refresh.run());
        sanitizeBox.addActionListener(e -> refresh.run());
        refresh.run();

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        top.add(new JLabel("Dialek:"));
        top.add(dialectBox);
        top.add(sanitizeBox);

        JButton copyBtn = new JButton("Copy ke Clipboard");
        copyBtn.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(output.getText()), null);
            copyBtn.setText("Tersalin!");
        });
        JButton closeBtn = new JButton("Tutup");
        closeBtn.addActionListener(e -> dialog.dispose());

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        bottom.add(copyBtn);
        bottom.add(closeBtn);

        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBorder(new EmptyBorder(8, 8, 8, 8));
        content.add(top, BorderLayout.NORTH);
        content.add(new JScrollPane(output), BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);

        dialog.setContentPane(content);
        dialog.setVisible(true);
    }
}