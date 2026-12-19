package dev.trama.ime;

final class Deletion {
    private Deletion() {}

    static int wordLength(CharSequence text, boolean forward) {
        int cursor = forward ? 0 : text.length();
        int end = forward ? text.length() : 0;
        while (cursor != end) {
            int cp = codePoint(text, cursor, forward);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) break;
            cursor += step(cp, forward);
        }
        if (cursor != end) {
            int first = codePoint(text, cursor, forward);
            if (word(first)) {
                while (cursor != end) {
                    int cp = codePoint(text, cursor, forward);
                    if (!word(cp)) break;
                    cursor += step(cp, forward);
                }
            } else {
                cursor += step(first, forward);
            }
        }
        return forward ? cursor : text.length() - cursor;
    }

    private static int codePoint(CharSequence text, int cursor, boolean forward) {
        return forward ? Character.codePointAt(text, cursor) : Character.codePointBefore(text, cursor);
    }

    private static int step(int cp, boolean forward) {
        return Character.charCount(cp) * (forward ? 1 : -1);
    }

    private static boolean word(int cp) {
        int type = Character.getType(cp);
        return Character.isLetterOrDigit(cp) || type == Character.NON_SPACING_MARK
            || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK
            || cp == '_' || cp == '\'' || cp == '’';
    }
}
