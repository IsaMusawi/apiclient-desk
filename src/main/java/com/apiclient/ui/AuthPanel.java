package com.apiclient.ui;

import com.apiclient.core.CoreRequestEngine;
import com.apiclient.security.AuthConfig;
import com.apiclient.security.AuthType;
import com.apiclient.security.OAuth2Client;
import com.apiclient.security.OAuth2Client.OAuthTokenResult;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.concurrent.ExecutorService;

public class AuthPanel extends JPanel {

    private final JComboBox<AuthType> typeBox = new JComboBox<>(AuthType.values());
    private final JCheckBox showSecretsBox = new JCheckBox("Tampilkan secret");
    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cards = new JPanel(cardLayout);

    // API Key
    private final JTextField apiKeyNameField = new JTextField(24);
    private final JPasswordField apiKeyValueField = new JPasswordField(24);
    private final JComboBox<String> apiKeyInBox = new JComboBox<>(new String[]{AuthConfig.IN_HEADER, AuthConfig.IN_QUERY});

    // Basic
    private final JTextField basicUserField = new JTextField(24);
    private final JPasswordField basicPassField = new JPasswordField(24);

    // Bearer
    private final JPasswordField bearerTokenField = new JPasswordField(32);

    // OAuth 2.0
    private final JTextField oauthAuthUrlField = new JTextField(32);
    private final JTextField oauthTokenUrlField = new JTextField(32);
    private final JTextField oauthClientIdField = new JTextField(24);
    private final JPasswordField oauthClientSecretField = new JPasswordField(24);
    private final JTextField oauthScopeField = new JTextField(24);
    private final JTextField oauthRedirectField = new JTextField(AuthConfig.DEFAULT_REDIRECT_URI, 28);
    private final JPasswordField oauthAccessTokenField = new JPasswordField(32);
    private final JButton fetchTokenButton = new JButton("Ambil Token");
    private final JLabel oauthStatusLabel = new JLabel(" ");

    private final char defaultEchoChar;
    private final Runnable onChanged;
    private final CoreRequestEngine engine;
    private final ExecutorService executor;
    private boolean loading;

    public AuthPanel(CoreRequestEngine engine, ExecutorService executor, Runnable onChanged) {
        super(new BorderLayout(0, 8));
        this.engine = engine;
        this.executor = executor;
        this.onChanged = onChanged == null ? () -> {} : onChanged;
        this.defaultEchoChar = bearerTokenField.getEchoChar();

        setBorder(new EmptyBorder(6, 6, 6, 6));
        buildUi();
        bindEvents();
    }

    private void buildUi() {
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        top.add(new JLabel("Tipe Auth:"));
        top.add(typeBox);
        top.add(showSecretsBox);

        JPanel nonePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 14));
        nonePanel.add(new JLabel("Request ini tidak memakai header atau parameter otentikasi."));

        JPanel apiKeyPanel = formPanel();
        addRow(apiKeyPanel, 0, "Nama Key:", apiKeyNameField);
        addRow(apiKeyPanel, 1, "Nilai Value:", apiKeyValueField);
        addRow(apiKeyPanel, 2, "Kirim di:", apiKeyInBox);

        JPanel basicPanel = formPanel();
        addRow(basicPanel, 0, "Username:", basicUserField);
        addRow(basicPanel, 1, "Password:", basicPassField);

        JPanel bearerPanel = formPanel();
        addRow(bearerPanel, 0, "Token:", bearerTokenField);

        JPanel oauthPanel = formPanel();
        addRow(oauthPanel, 0, "Auth URL (PKCE):", oauthAuthUrlField);
        addRow(oauthPanel, 1, "Token URL:", oauthTokenUrlField);
        addRow(oauthPanel, 2, "Client ID:", oauthClientIdField);
        addRow(oauthPanel, 3, "Client Secret:", oauthClientSecretField);
        addRow(oauthPanel, 4, "Scope:", oauthScopeField);
        addRow(oauthPanel, 5, "Redirect URI:", oauthRedirectField);
        addRow(oauthPanel, 6, "Access Token:", oauthAccessTokenField);
        JPanel oauthActionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        oauthActionRow.add(fetchTokenButton);
        oauthActionRow.add(oauthStatusLabel);
        addRow(oauthPanel, 7, "", oauthActionRow);

        cards.add(nonePanel, "NONE");
        cards.add(apiKeyPanel, "API_KEY");
        cards.add(basicPanel, "BASIC");
        cards.add(bearerPanel, "BEARER");
        cards.add(oauthPanel, "OAUTH2");

        add(top, BorderLayout.NORTH);
        add(cards, BorderLayout.CENTER);
        updateCard();
    }

    private void bindEvents() {
        typeBox.addActionListener(e -> {
            updateCard();
            fireChanged();
        });
        showSecretsBox.addActionListener(e -> {
            char echo = showSecretsBox.isSelected() ? (char) 0 : defaultEchoChar;
            apiKeyValueField.setEchoChar(echo);
            basicPassField.setEchoChar(echo);
            bearerTokenField.setEchoChar(echo);
            oauthClientSecretField.setEchoChar(echo);
            oauthAccessTokenField.setEchoChar(echo);
        });
        apiKeyInBox.addActionListener(e -> fireChanged());
        fetchTokenButton.addActionListener(e -> fetchOAuthToken());
    }

    private void updateCard() {
        AuthType t = (AuthType) typeBox.getSelectedItem();
        if (t == null || t == AuthType.NONE) {
            cardLayout.show(cards, "NONE");
        } else if (t == AuthType.API_KEY) {
            cardLayout.show(cards, "API_KEY");
        } else if (t == AuthType.BASIC) {
            cardLayout.show(cards, "BASIC");
        } else if (t == AuthType.BEARER) {
            cardLayout.show(cards, "BEARER");
        } else {
            cardLayout.show(cards, "OAUTH2");
            boolean isPkce = t == AuthType.OAUTH2_AUTH_CODE_PKCE;
            oauthAuthUrlField.setEnabled(isPkce);
            oauthRedirectField.setEnabled(isPkce);
        }
    }

    private void fetchOAuthToken() {
        if (engine == null || executor == null) {
            oauthStatusLabel.setText("Engine OAuth belum terhubung.");
            return;
        }
        AuthConfig cfg = getAuthConfig();
        fetchTokenButton.setEnabled(false);
        oauthStatusLabel.setText("Meminta token...");

        executor.submit(() -> {
            try {
                OAuth2Client client = new OAuth2Client(engine);
                OAuthTokenResult res = cfg.type() == AuthType.OAUTH2_CLIENT_CREDENTIALS
                        ? client.fetchClientCredentials(cfg)
                        : client.fetchAuthCodePkce(cfg,
                        msg -> SwingUtilities.invokeLater(() -> oauthStatusLabel.setText(msg)), 120);
                SwingUtilities.invokeLater(() -> {
                    oauthAccessTokenField.setText(res.accessToken());
                    String expInfo = res.expiresInSeconds() > 0 ? " (expires " + res.expiresInSeconds() + "s)" : "";
                    oauthStatusLabel.setText("Token berhasil diterima" + expInfo);
                    fetchTokenButton.setEnabled(true);
                    fireChanged();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    oauthStatusLabel.setText("Gagal: " + ex.getMessage());
                    fetchTokenButton.setEnabled(true);
                });
            }
        });
    }

    public AuthConfig getAuthConfig() {
        AuthType t = (AuthType) typeBox.getSelectedItem();
        return new AuthConfig(
                t == null ? AuthType.NONE : t,
                apiKeyNameField.getText().trim(),
                new String(apiKeyValueField.getPassword()),
                (String) apiKeyInBox.getSelectedItem(),
                basicUserField.getText(),
                new String(basicPassField.getPassword()),
                new String(bearerTokenField.getPassword()),
                oauthAuthUrlField.getText().trim(),
                oauthTokenUrlField.getText().trim(),
                oauthClientIdField.getText().trim(),
                new String(oauthClientSecretField.getPassword()),
                oauthScopeField.getText().trim(),
                oauthRedirectField.getText().trim(),
                new String(oauthAccessTokenField.getPassword())
        );
    }

    public void setAuthConfig(AuthConfig cfg) {
        AuthConfig a = cfg == null ? AuthConfig.none() : cfg;
        loading = true;
        try {
            typeBox.setSelectedItem(a.type());
            apiKeyNameField.setText(a.apiKeyName());
            apiKeyValueField.setText(a.apiKeyValue());
            apiKeyInBox.setSelectedItem(a.apiKeyIn());
            basicUserField.setText(a.basicUsername());
            basicPassField.setText(a.basicPassword());
            bearerTokenField.setText(a.bearerToken());
            oauthAuthUrlField.setText(a.oauthAuthUrl());
            oauthTokenUrlField.setText(a.oauthTokenUrl());
            oauthClientIdField.setText(a.oauthClientId());
            oauthClientSecretField.setText(a.oauthClientSecret());
            oauthScopeField.setText(a.oauthScope());
            oauthRedirectField.setText(a.oauthRedirectUri());
            oauthAccessTokenField.setText(a.oauthAccessToken());
            updateCard();
        } finally {
            loading = false;
        }
    }

    private void fireChanged() {
        if (!loading) {
            onChanged.run();
        }
    }

    private static JPanel formPanel() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(6, 6, 6, 6));
        return p;
    }

    private static void addRow(JPanel panel, int row, String label, java.awt.Component comp) {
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
}