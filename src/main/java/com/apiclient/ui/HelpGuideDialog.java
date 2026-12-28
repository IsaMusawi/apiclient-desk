package com.apiclient.ui;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class HelpGuideDialog extends JDialog {

    private static final String HELP_DIR = "/help/";
    private static final String INDEX_FILE = HELP_DIR + "index.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final DefaultListModel<HelpTopic> topicModel = new DefaultListModel<>();
    private final JList<HelpTopic> topicList = new JList<>(topicModel);
    private final JEditorPane contentPane = new JEditorPane();

    public HelpGuideDialog(JFrame owner, String initialTopicId) {
        super(owner, "Panduan Pengguna (Help)", false);
        setSize(860, 580);
        setLocationRelativeTo(owner);

        contentPane.setContentType("text/html");
        contentPane.setEditable(false);

        topicList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        topicList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                loadSelectedTopic();
            }
        });

        loadIndex(initialTopicId);

        JScrollPane leftScroll = new JScrollPane(topicList);
        leftScroll.setPreferredSize(new Dimension(220, 400));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                leftScroll, new JScrollPane(contentPane));
        split.setDividerLocation(220);

        JButton closeBtn = new JButton("Tutup");
        closeBtn.addActionListener(e -> dispose());

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        bottom.add(closeBtn);

        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(new EmptyBorder(8, 8, 8, 8));
        root.add(split, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
    }

    public static void showDialog(JFrame owner) {
        new HelpGuideDialog(owner, null).setVisible(true);
    }

    public static void showTopic(JFrame owner, String topicId) {
        new HelpGuideDialog(owner, topicId).setVisible(true);
    }

    private void loadIndex(String initialTopicId) {
        try (InputStream in = HelpGuideDialog.class.getResourceAsStream(INDEX_FILE)) {
            if (in == null) {
                contentPane.setText("<html><body><p>File indeks panduan tidak ditemukan: "
                        + INDEX_FILE + "</p></body></html>");
                return;
            }
            List<HelpTopic> topics = MAPPER.readValue(in, new TypeReference<List<HelpTopic>>() {});
            int selectIdx = 0;
            for (int i = 0; i < topics.size(); i++) {
                HelpTopic t = topics.get(i);
                topicModel.addElement(t);
                if (initialTopicId != null && initialTopicId.equals(t.id())) {
                    selectIdx = i;
                }
            }
            if (!topicModel.isEmpty()) {
                topicList.setSelectedIndex(selectIdx);
            }
        } catch (IOException ex) {
            contentPane.setText("<html><body><p>Gagal memuat daftar panduan: "
                    + ex.getMessage() + "</p></body></html>");
        }
    }

    private void loadSelectedTopic() {
        HelpTopic topic = topicList.getSelectedValue();
        if (topic == null || topic.file() == null) {
            return;
        }
        String path = HELP_DIR + topic.file();
        try (InputStream in = HelpGuideDialog.class.getResourceAsStream(path)) {
            if (in == null) {
                contentPane.setText("<html><body><p>File panduan tidak ditemukan: "
                        + path + "</p></body></html>");
                return;
            }
            String html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            contentPane.setText(html);
            contentPane.setCaretPosition(0);
        } catch (IOException ex) {
            contentPane.setText("<html><body><p>Gagal membaca panduan: "
                    + ex.getMessage() + "</p></body></html>");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HelpTopic(String id, String title, String file) {
        @Override
        public String toString() {
            return title == null ? id : title;
        }
    }
}