package dev.trama.ime;

final class KeyboardDimensions {
    static final int MIN_TYPING = 120, MAX_TYPING = 300;
    static final int MIN_BOTTOM = 26, MAX_BOTTOM = 80;
    static final int MIN_BAR = 26, MAX_BAR = 54;
    static final int DEFAULT_TYPING = 203, DEFAULT_BOTTOM = 44;
    static final int DEFAULT_SUGGESTIONS = 40, DEFAULT_MODES = 39;

    private KeyboardDimensions() {}

    static final class Heights {
        int typing, bottom, suggestions, modes;

        Heights() { this(DEFAULT_TYPING, DEFAULT_BOTTOM, DEFAULT_SUGGESTIONS, DEFAULT_MODES); }

        Heights(int typing, int bottom, int suggestions, int modes) {
            this.typing = typing;
            this.bottom = bottom;
            this.suggestions = suggestions;
            this.modes = modes;
        }
    }

    static int typingFromLegacyHeight(int total) {
        return Math.round(total * .75f);
    }

    static int fitTyping(int requested, int screenHeight, int bottom, int suggestions, int modes) {
        if (screenHeight <= 0) return requested;
        int editor = Math.min(100, screenHeight / 4);
        return Math.min(requested, Math.max(72, screenHeight - editor - bottom - suggestions - modes));
    }

    static float previewScale(int screenHeight) {
        int maxStack = MAX_TYPING + MAX_BOTTOM + 2 * MAX_BAR;
        return Math.max(.28f, Math.min(1f, screenHeight * .46f / maxStack));
    }
}
