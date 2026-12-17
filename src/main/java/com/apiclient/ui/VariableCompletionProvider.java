package com.apiclient.ui;

import org.fife.ui.autocomplete.BasicCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.DefaultCompletionProvider;

import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class VariableCompletionProvider extends DefaultCompletionProvider {

    private static final int MAX_LOOKBACK = 128;

    public VariableCompletionProvider() {
        setAutoActivationRules(true, "{");
    }

    public void updateVariables(Map<String, String> variables) {
        clear();
        if (variables == null || variables.isEmpty()) {
            return;
        }
        List<Completion> items = new ArrayList<>(variables.size());
        variables.forEach((key, value) -> {
            String token = "{{" + key + "}}";
            String preview = value == null ? "" : (value.length() > 40 ? value.substring(0, 40) + "..." : value);
            items.add(new BasicCompletion(this, token, key + " = " + preview));
        });
        addCompletions(items);
    }

    @Override
    public String getAlreadyEnteredText(JTextComponent comp) {
        int caret = comp.getCaretPosition();
        if (caret <= 0) {
            return "";
        }
        Document doc = comp.getDocument();
        int start = Math.max(0, caret - MAX_LOOKBACK);
        String slice;
        try {
            slice = doc.getText(start, caret - start);
        } catch (BadLocationException ex) {
            return "";
        }

        int openIdx = slice.lastIndexOf("{{");
        if (openIdx < 0) {
            return "";
        }
        String tail = slice.substring(openIdx);
        if (tail.contains("}}") || tail.contains("\n") || tail.contains("\r") || tail.contains(" ")) {
            return "";
        }
        return tail;
    }

    @Override
    public boolean isAutoActivateOkay(JTextComponent tc) {
        return getAlreadyEnteredText(tc).startsWith("{{");
    }
}