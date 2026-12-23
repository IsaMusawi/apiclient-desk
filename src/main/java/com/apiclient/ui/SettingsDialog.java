package com.apiclient.ui;

import com.apiclient.core.AppSettings;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

public class SettingsDialog extends JDialog {

    private AppSettings result;

    private final JSpinner connectTimeoutSpinner;
    private final JSpinner responseTimeoutSpinner;
    private final JSpinner maxPreviewMbSpinner;
    private final JCheckBox followRedirectsCheck;
    private final JCheckBox trustAllSslCheck;
    private final JCheckBox proxyEnabledCheck;
    private final JTextField proxyHostField;
    private final JSpinner proxyPortSpinner;

    public SettingsDialog(JFrame owner, AppSettings current) {
        super(owner, "Pengaturan Aplikasi (Settings)", true);
        AppSettings cfg = current == null ? AppSettings.defaults() : current;

        connectTimeoutSpinner = new JSpinner(new SpinnerNumberModel(cfg.connectTimeoutSeconds(), 1, 300, 1));
        responseTimeoutSpinner = new JSpinner(new SpinnerNumberModel(cfg.responseTimeoutSeconds(), 1, 600, 5));
        maxPreviewMbSpinner = new JSpinner(new SpinnerNumberModel(cfg.maxPreviewMb(), 1, 50, 1));
        followRedirectsCheck = new JCheckBox("Otomatis ikuti redirect (HTTP 3xx)", cfg.followRedirects());
        trustAllSslCheck = new JCheckBox("Izinkan self-signed SSL/TLS certificate (khusus dev lokal)", cfg.trustAllSsl());
        proxyEnabledCheck = new JCheckBox("Aktifkan HTTP Proxy", cfg.proxyEnabled());
        proxyHostField = new JTextField(cfg.proxyHost(), 20);
        proxyPortSpinner = new JSpinner(new SpinnerNumberModel(cfg.proxyPort(), 1, 65535, 1));

        buildLayout();
        pack();
        setMinimumSize(new java.awt.Dimension(460, 340));
        setLocationRelativeTo(owner);
    }

    public static AppSettings showDialog(JFrame owner, AppSettings current) {
        SettingsDialog dlg = new SettingsDialog(owner, current);
        dlg.setVisible(true);
        return dlg.result;
    }

    private void buildLayout() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        int r = 0;
        addRow(form, r++, "Connect Timeout (detik):", connectTimeoutSpinner);
        addRow(form, r++, "Response Timeout (detik):", responseTimeoutSpinner);
        addRow(form, r++, "Maks. Preview Response (MB):", maxPreviewMbSpinner);

        addFullRow(form, r++, followRedirectsCheck);
        addFullRow(form, r++, trustAllSslCheck);
        addFullRow(form, r++, proxyEnabledCheck);
        addRow(form, r++, "Proxy Host:", proxyHostField);
        addRow(form, r++, "Proxy Port:", proxyPortSpinner);

        Runnable syncProxyFields = () -> {
            boolean enabled = proxyEnabledCheck.isSelected();
            proxyHostField.setEnabled(enabled);
            proxyPortSpinner.setEnabled(enabled);
        };
        proxyEnabledCheck.addActionListener(e -> syncProxyFields.run());
        syncProxyFields.run();

        JButton resetBtn = new JButton("Reset Default");
        resetBtn.addActionListener(e -> {
            AppSettings d = AppSettings.defaults();
            connectTimeoutSpinner.setValue(d.connectTimeoutSeconds());
            responseTimeoutSpinner.setValue(d.responseTimeoutSeconds());
            maxPreviewMbSpinner.setValue(d.maxPreviewMb());
            followRedirectsCheck.setSelected(d.followRedirects());
            trustAllSslCheck.setSelected(d.trustAllSsl());
            proxyEnabledCheck.setSelected(d.proxyEnabled());
            proxyHostField.setText(d.proxyHost());
            proxyPortSpinner.setValue(d.proxyPort());
            syncProxyFields.run();
        });

        JButton cancelBtn = new JButton("Batal");
        cancelBtn.addActionListener(e -> dispose());

        JButton saveBtn = new JButton("Simpan");
        saveBtn.addActionListener(e -> {
            result = new AppSettings(
                    (Integer) connectTimeoutSpinner.getValue(),
                    (Integer) responseTimeoutSpinner.getValue(),
                    followRedirectsCheck.isSelected(),
                    trustAllSslCheck.isSelected(),
                    proxyEnabledCheck.isSelected(),
                    proxyHostField.getText(),
                    (Integer) proxyPortSpinner.getValue(),
                    (Integer) maxPreviewMbSpinner.getValue()
            );
            dispose();
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        buttons.add(resetBtn);
        buttons.add(cancelBtn);
        buttons.add(saveBtn);

        JPanel root = new JPanel(new BorderLayout(0, 4));
        root.setBorder(new EmptyBorder(6, 6, 6, 6));
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private static void addRow(JPanel panel, int row, String label, java.awt.Component comp) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(4, 4, 4, 8);
        gc.anchor = GridBagConstraints.WEST;
        gc.gridx = 0;
        gc.gridy = row;
        panel.add(new JLabel(label), gc);

        gc.gridx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1.0;
        panel.add(comp, gc);
    }

    private static void addFullRow(JPanel panel, int row, java.awt.Component comp) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(6, 4, 2, 4);
        gc.anchor = GridBagConstraints.WEST;
        gc.gridx = 0;
        gc.gridy = row;
        gc.gridwidth = 2;
        gc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(comp, gc);
    }
}