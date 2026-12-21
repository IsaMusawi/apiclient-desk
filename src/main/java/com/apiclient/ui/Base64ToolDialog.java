package com.apiclient.ui;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;

public class Base64ToolDialog extends JDialog {

    private final JCheckBox urlSafeCheck = new JCheckBox("URL-Safe (tanpa + / dan padding =)");
    private final JTextArea textInput = createMonoArea(true);
    private final JTextArea textOutput = createMonoArea(false);

    private final JTextField filePathField = new JTextField();
    private final JCheckBox dataUriCheck = new JCheckBox("Sertakan prefix Data URI (data:mime;base64,...)");
    private final JTextArea fileOutputArea = createMonoArea(true);
    private final JLabel fileStatusLabel = new JLabel("Pilih file untuk di-encode, atau tempel Base64 untuk disimpan sebagai file.");

    public Base64ToolDialog(JFrame owner) {
        super(owner, "Base64 Encoder / Decoder", false);
        setSize(760, 540);
        setLocationRelativeTo(owner);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Teks", buildTextTab());
        tabs.addTab("File", buildFileTab());

        JButton closeBtn = new JButton("Tutup");
        closeBtn.addActionListener(e -> dispose());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        bottom.add(closeBtn);

        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(new EmptyBorder(8, 8, 8, 8));
        root.add(tabs, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
    }

    public static void showDialog(JFrame owner) {
        new Base64ToolDialog(owner).setVisible(true);
    }

    private JPanel buildTextTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(new EmptyBorder(8, 4, 4, 4));

        JButton encodeBtn = new JButton("Encode →");
        JButton decodeBtn = new JButton("← Decode");
        JButton swapBtn = new JButton("Tukar");
        JButton copyBtn = new JButton("Copy Hasil");
        JButton clearBtn = new JButton("Clear");

        encodeBtn.addActionListener(e -> encodeText());
        decodeBtn.addActionListener(e -> decodeText());
        swapBtn.addActionListener(e -> {
            String tmp = textInput.getText();
            textInput.setText(textOutput.getText());
            textOutput.setText(tmp);
        });
        copyBtn.addActionListener(e -> copyToClipboard(textOutput.getText()));
        clearBtn.addActionListener(e -> {
            textInput.setText("");
            textOutput.setText("");
        });

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        controls.add(encodeBtn);
        controls.add(decodeBtn);
        controls.add(swapBtn);
        controls.add(copyBtn);
        controls.add(clearBtn);
        controls.add(urlSafeCheck);

        JPanel center = new JPanel(new java.awt.GridLayout(2, 1, 0, 8));
        center.add(wrapWithLabel("Input:", new JScrollPane(textInput)));
        center.add(wrapWithLabel("Hasil:", new JScrollPane(textOutput)));

        panel.add(controls, BorderLayout.NORTH);
        panel.add(center, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildFileTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(new EmptyBorder(8, 4, 4, 4));

        filePathField.setEditable(false);
        JButton browseBtn = new JButton("Pilih File...");
        JButton encodeFileBtn = new JButton("Encode File → Base64");
        JButton copyBase64Btn = new JButton("Copy Base64");
        JButton saveTxtBtn = new JButton("Simpan ke .txt");
        JButton decodeToFileBtn = new JButton("Decode Base64 → Simpan File");

        browseBtn.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                File f = chooser.getSelectedFile();
                filePathField.setText(f.getAbsolutePath());
                fileStatusLabel.setText("File dipilih: " + f.getName() + " (" + f.length() + " bytes)");
            }
        });
        encodeFileBtn.addActionListener(e -> encodeFileToBase64());
        copyBase64Btn.addActionListener(e -> copyToClipboard(fileOutputArea.getText()));
        saveTxtBtn.addActionListener(e -> saveTextOutputToFile());
        decodeToFileBtn.addActionListener(e -> decodeBase64ToFile());

        JPanel filePickRow = new JPanel(new BorderLayout(6, 0));
        filePickRow.add(new JLabel("File sumber:"), BorderLayout.WEST);
        filePickRow.add(filePathField, BorderLayout.CENTER);
        filePickRow.add(browseBtn, BorderLayout.EAST);

        JPanel optionsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        optionsRow.add(encodeFileBtn);
        optionsRow.add(copyBase64Btn);
        optionsRow.add(saveTxtBtn);
        optionsRow.add(decodeToFileBtn);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(filePickRow, BorderLayout.NORTH);
        top.add(dataUriCheck, BorderLayout.CENTER);
        top.add(optionsRow, BorderLayout.SOUTH);

        panel.add(top, BorderLayout.NORTH);
        panel.add(wrapWithLabel("Base64 Data:", new JScrollPane(fileOutputArea)), BorderLayout.CENTER);
        panel.add(fileStatusLabel, BorderLayout.SOUTH);
        return panel;
    }

    private void encodeText() {
        String raw = textInput.getText();
        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
        String encoded = urlSafeCheck.isSelected()
                ? Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                : Base64.getEncoder().encodeToString(bytes);
        textOutput.setText(encoded);
        textOutput.setCaretPosition(0);
    }

    private void decodeText() {
        try {
            String cleaned = cleanBase64(textInput.getText());
            byte[] decoded = decodeBytes(cleaned, urlSafeCheck.isSelected());
            textOutput.setText(new String(decoded, StandardCharsets.UTF_8));
            textOutput.setCaretPosition(0);
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, "Format Base64 tidak valid: " + ex.getMessage(),
                    "Error Decode", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void encodeFileToBase64() {
        String path = filePathField.getText();
        if (path == null || path.isBlank()) {
            JOptionPane.showMessageDialog(this, "Pilih file sumber terlebih dahulu.",
                    "Validasi", JOptionPane.WARNING_MESSAGE);
            return;
        }
        File file = new File(path);
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            String encoded = urlSafeCheck.isSelected()
                    ? Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                    : Base64.getEncoder().encodeToString(bytes);
            if (dataUriCheck.isSelected()) {
                String mime = Files.probeContentType(file.toPath());
                if (mime == null || mime.isBlank()) {
                    mime = "application/octet-stream";
                }
                encoded = "data:" + mime + ";base64," + encoded;
            }
            fileOutputArea.setText(encoded);
            fileOutputArea.setCaretPosition(0);
            fileStatusLabel.setText("Berhasil encode: " + file.getName() + " (" + bytes.length + " bytes -> " + encoded.length() + " chars)");
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Gagal membaca file: " + ex.getMessage(),
                    "Error File", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveTextOutputToFile() {
        String content = fileOutputArea.getText();
        if (content == null || content.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Area Base64 masih kosong.",
                    "Validasi", JOptionPane.WARNING_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("encoded-base64.txt"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                Files.writeString(chooser.getSelectedFile().toPath(), content, StandardCharsets.UTF_8);
                fileStatusLabel.setText("Tersimpan ke: " + chooser.getSelectedFile().getName());
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Gagal menyimpan file: " + ex.getMessage(),
                        "Error Simpan", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void decodeBase64ToFile() {
        String raw = fileOutputArea.getText();
        if (raw == null || raw.isBlank()) {
            JOptionPane.showMessageDialog(this, "Tempel data Base64 terlebih dahulu.",
                    "Validasi", JOptionPane.WARNING_MESSAGE);
            return;
        }
        byte[] decoded;
        try {
            decoded = decodeBytes(cleanBase64(raw), urlSafeCheck.isSelected());
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, "Format Base64 tidak valid: " + ex.getMessage(),
                    "Error Decode", JOptionPane.ERROR_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("decoded-output.bin"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                Files.write(chooser.getSelectedFile().toPath(), decoded);
                fileStatusLabel.setText("Berhasil decode ke: " + chooser.getSelectedFile().getName() + " (" + decoded.length + " bytes)");
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Gagal menulis file: " + ex.getMessage(),
                        "Error Simpan", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static byte[] decodeBytes(String cleaned, boolean urlSafe) {
        if (urlSafe || cleaned.contains("-") || cleaned.contains("_")) {
            return Base64.getUrlDecoder().decode(cleaned);
        }
        return Base64.getDecoder().decode(cleaned);
    }

    private static String cleanBase64(String input) {
        if (input == null) {
            return "";
        }
        String trimmed = input.trim();
        int commaIdx = trimmed.indexOf(",");
        if (trimmed.startsWith("data:") && commaIdx > 0) {
            trimmed = trimmed.substring(commaIdx + 1);
        }
        return trimmed.replaceAll("\\s+", "");
    }

    private void copyToClipboard(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        fileStatusLabel.setText("Tersalin ke clipboard.");
    }

    private static JTextArea createMonoArea(boolean editable) {
        JTextArea area = new JTextArea();
        area.setEditable(editable);
        area.setLineWrap(true);
        area.setWrapStyleWord(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        return area;
    }

    private static JPanel wrapWithLabel(String title, java.awt.Component comp) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.add(new JLabel(title), BorderLayout.NORTH);
        p.add(comp, BorderLayout.CENTER);
        return p;
    }
}