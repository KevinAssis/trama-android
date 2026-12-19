package dev.trama.ime;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

final class Corners {
    private static Map<Character, String[]> defaults = Collections.emptyMap();
    static final String LETTERS = "qwertyuiopasdfghjklzxcvbnm";
    static final char BACKSPACE = '⌫';
    static final String KEYS = LETTERS + ",." + BACKSPACE;
    static final String COPY = "@copy";
    static final String PASTE = "@paste";
    static final String CUT = "@cut";
    static final String ESCAPE = "@escape";
    static final String UNDO = "@undo";
    static final String REDO = "@redo";
    static final String[] POSITIONS = {"↖ Superior esquerdo", "↗ Superior direito",
        "↙ Inferior esquerdo", "↘ Inferior direito", "● Centro"};
    static final String ERASE_WORD = "@eraseWord";
    static final String FORWARD = "@forward";
    static final String FORWARD_WORD = "@forwardWord";
    static final String[] ACTIONS = {ERASE_WORD, FORWARD, FORWARD_WORD};
    static final String[] LABELS = {"‹W", "⌦", "W›"};
    static final String[] DESCRIPTIONS = {"Apagar palavra anterior", "Apagar caractere à frente",
        "Apagar palavra à frente"};
    static final String LITERAL = "text:";
    private static final String ACCENT = "@accent:";
    private static final String MARKS = "\u0300\u0301\u0302\u0303\u0304\u0308\u0327";
    private static final String SPACING = "`´^~¯¨¸";

    static String id(char key, int slot) { return key + "/" + slot; }

    static boolean validPosition(String id) {
        return id.length() == 3 && KEYS.indexOf(id.charAt(0)) >= 0 && id.charAt(1) == '/'
            && id.charAt(2) >= '0' && id.charAt(2) <= '4';
    }

    static boolean validBinding(String binding) {
        if (binding.isEmpty()) return true;
        if (actionIndex(binding) >= 0 || CornerAction.find(binding) != null || clipboard(binding)
            || ESCAPE.equals(binding) || UNDO.equals(binding) || REDO.equals(binding) || accent(binding) >= 0)
            return true;
        if (!binding.startsWith(LITERAL) || binding.length() > 8_192) return false;
        String text = binding.substring(LITERAL.length());
        return StandardCharsets.UTF_8.newEncoder().canEncode(text);
    }

    static String binding(Map<String, String> overrides, char key, int slot) {
        String custom = overrides.get(id(key, slot));
        if (custom != null) return custom;
        if (slot == 4) return String.valueOf(key);
        String[] row = defaults.get(key);
        return row == null ? "" : row[slot];
    }

    static void loadDefaults(InputStream stream) throws IOException {
        Map<Character, String[]> mapping = new HashMap<>();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] fields = line.split("\t", -1);
                if (fields.length != 5 || fields[0].length() != 1 || KEYS.indexOf(fields[0].charAt(0)) < 0)
                    throw new IOException("Linha de layout inválida");
                String[] slots = new String[4];
                for (int slot = 0; slot < slots.length; slot++) {
                    String value = fields[slot + 1];
                    if ("\\0".equals(value)) value = "";
                    else if ("\\t".equals(value)) value = "\t";
                    else if ("\\\\".equals(value)) value = "\\";
                    slots[slot] = value;
                }
                if (mapping.put(fields[0].charAt(0), slots) != null)
                    throw new IOException("Tecla duplicada no layout");
            }
        }
        defaults = mapping;
    }

    static boolean clipboard(String binding) {
        return COPY.equals(binding) || PASTE.equals(binding) || CUT.equals(binding);
    }

    static int accent(String binding) {
        if (!binding.startsWith(ACCENT) || binding.length() != ACCENT.length() + 1) return -1;
        int index = binding.charAt(ACCENT.length()) - '0';
        return index >= 0 && index < MARKS.length() ? index : -1;
    }

    static String applyAccent(int accent, String value) {
        if (" ".equals(value)) return String.valueOf(SPACING.charAt(accent));
        if (value.length() == 1 && Character.isLetter(value.charAt(0)))
            return java.text.Normalizer.normalize(value + MARKS.charAt(accent), java.text.Normalizer.Form.NFC);
        return SPACING.charAt(accent) + value;
    }

    static String decodePoints(String input) {
        StringBuilder text = new StringBuilder();
        for (String part : input.trim().split("\\s+")) {
            if (!part.matches("(?i)(?:U\\+)?[0-9a-f]{1,6}"))
                throw new IllegalArgumentException("Use valores como U+1F600 ou U+0061 U+0301.");
            int start = part.regionMatches(true, 0, "U+", 0, 2) ? 2 : 0;
            int code = Integer.parseInt(part.substring(start), 16);
            if (!Character.isValidCodePoint(code) || (code >= 0xD800 && code <= 0xDFFF))
                throw new IllegalArgumentException("O valor precisa ser um ponto de código Unicode válido.");
            text.appendCodePoint(code);
        }
        return text.toString();
    }

    static int actionIndex(String binding) {
        for (int i = 0; i < ACTIONS.length; i++)
            if (ACTIONS[i].equals(binding)) return i;
        return -1;
    }

    static String label(String binding) {
        int action = actionIndex(binding);
        if (action >= 0) return LABELS[action];
        CornerAction shortcut = CornerAction.find(binding);
        if (shortcut != null) return shortcut.label;
        int accent = accent(binding);
        if (accent >= 0) return "◌" + MARKS.charAt(accent);
        if (ESCAPE.equals(binding)) return "Esc";
        if (UNDO.equals(binding)) return "↶";
        if (REDO.equals(binding)) return "↷";
        String text = binding.startsWith(LITERAL) ? binding.substring(LITERAL.length()) : binding;
        if (text.equals(" ")) return "␣";
        if (text.equals("\n")) return "↵";
        if (text.equals("\t")) return "⇥";
        return text;
    }

    static String description(String binding) {
        int action = actionIndex(binding);
        if (action >= 0) return DESCRIPTIONS[action];
        CornerAction shortcut = CornerAction.find(binding);
        if (shortcut != null) return shortcut.description;
        if (COPY.equals(binding)) return "Copiar";
        if (PASTE.equals(binding)) return "Colar";
        if (CUT.equals(binding)) return "Recortar";
        if (UNDO.equals(binding)) return "Desfazer";
        if (REDO.equals(binding)) return "Refazer";
        return label(binding);
    }
}
