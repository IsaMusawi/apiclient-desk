package com.apiclient.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.awt.Font;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Locale;

public final class ResponseFormatter {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private ResponseFormatter() {
    }

    public static String detectSyntaxStyle(String contentType, String body) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("json")) {
            return SyntaxConstants.SYNTAX_STYLE_JSON;
        }
        if (ct.contains("xml")) {
            return SyntaxConstants.SYNTAX_STYLE_XML;
        }
        if (ct.contains("html")) {
            return SyntaxConstants.SYNTAX_STYLE_HTML;
        }
        if (body != null) {
            String trimmed = body.stripLeading();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                return SyntaxConstants.SYNTAX_STYLE_JSON;
            }
            if (trimmed.startsWith("<?xml")) {
                return SyntaxConstants.SYNTAX_STYLE_XML;
            }
            if (trimmed.toLowerCase(Locale.ROOT).startsWith("<!doctype html")
                    || trimmed.toLowerCase(Locale.ROOT).startsWith("<html")) {
                return SyntaxConstants.SYNTAX_STYLE_HTML;
            }
        }
        return SyntaxConstants.SYNTAX_STYLE_NONE;
    }

    public static String formatBody(String body, String syntaxStyle) {
        if (body == null || body.isBlank()) {
            return body == null ? "" : body;
        }
        if (SyntaxConstants.SYNTAX_STYLE_JSON.equals(syntaxStyle)) {
            return prettyJson(body);
        }
        if (SyntaxConstants.SYNTAX_STYLE_XML.equals(syntaxStyle)) {
            return prettyXml(body);
        }
        return body;
    }

    public static String prettyJson(String raw) {
        try {
            JsonNode node = JSON_MAPPER.readTree(raw);
            return JSON_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(node);
        } catch (Exception ignored) {
            return raw;
        }
    }

    public static String prettyXml(String raw) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbf.setExpandEntityReferences(false);

            Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(raw)));
            TransformerFactory tf = TransformerFactory.newInstance();
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");

            Transformer transformer = tf.newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,
                    raw.stripLeading().startsWith("<?xml") ? "no" : "yes");

            StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(writer));
            return writer.toString();
        } catch (Exception ignored) {
            return raw;
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.US, "%.2f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    public static void applyEditorTheme(RSyntaxTextArea area, boolean dark) {
        String resource = dark
                ? "/org/fife/ui/rsyntaxtextarea/themes/dark.xml"
                : "/org/fife/ui/rsyntaxtextarea/themes/default.xml";
        try (InputStream in = ResponseFormatter.class.getResourceAsStream(resource)) {
            if (in != null) {
                Theme theme = Theme.load(in);
                theme.apply(area);
            }
        } catch (IOException ignored) {
            // Biarkan fallback theme default editor
        }
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    }
}