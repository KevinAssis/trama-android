package dev.trama.ime;

enum CornerAction {
    LEFT("@left", "←", "Caractere anterior", "DPAD_LEFT"),
    RIGHT("@right", "→", "Próximo caractere", "DPAD_RIGHT"),
    UP("@up", "↑", "Linha acima", "DPAD_UP"),
    DOWN("@down", "↓", "Linha abaixo", "DPAD_DOWN"),
    WORD_LEFT("@wordLeft", "⇤", "Palavra anterior", "DPAD_LEFT"),
    WORD_RIGHT("@wordRight", "⇥", "Próxima palavra", "DPAD_RIGHT"),
    HOME("@home", "↖", "Início da linha", "MOVE_HOME"),
    END("@end", "↘", "Fim da linha", "MOVE_END"),
    PAGE_UP("@pageUp", "Pg↑", "Página acima no texto", "PAGE_UP"),
    PAGE_DOWN("@pageDown", "Pg↓", "Página abaixo no texto", "PAGE_DOWN"),
    TAB("@tab", "⇥", "Tab", "TAB"),
    SHIFT("@shift", "⇧", "Shift", null),
    CTRL("@ctrl", "Ctrl", "Ctrl", null),
    ALT("@alt", "Alt", "Alt", null),
    META("@meta", "Meta", "Meta", null),
    FN("@fn", "Fn", "Fn (1–0, - e =)", null),
    F1("@f1", "F1", "F1", "F1"),
    F2("@f2", "F2", "F2", "F2"),
    F3("@f3", "F3", "F3", "F3"),
    F4("@f4", "F4", "F4", "F4"),
    F5("@f5", "F5", "F5", "F5"),
    F6("@f6", "F6", "F6", "F6"),
    F7("@f7", "F7", "F7", "F7"),
    F8("@f8", "F8", "F8", "F8"),
    F9("@f9", "F9", "F9", "F9"),
    F10("@f10", "F10", "F10", "F10"),
    F11("@f11", "F11", "F11", "F11"),
    F12("@f12", "F12", "F12", "F12");

    final String value, label, description, androidKey;

    CornerAction(String value, String label, String description, String androidKey) {
        this.value = value;
        this.label = label;
        this.description = description;
        this.androidKey = androidKey;
    }

    private static final java.util.Map<String, CornerAction> ACTIONS = new java.util.HashMap<>();
    private static final CornerAction[] FUNCTIONS = {
        F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12
    };

    static {
        for (CornerAction action : values()) ACTIONS.put(action.value, action);
    }

    static CornerAction find(String value) { return ACTIONS.get(value); }

    static CornerAction functionFor(String value) {
        if (value.length() != 1) return null;
        int index = "1234567890-=".indexOf(value.charAt(0));
        return index < 0 ? null : FUNCTIONS[index];
    }
}
