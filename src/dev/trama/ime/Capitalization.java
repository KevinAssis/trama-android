package dev.trama.ime;

final class Capitalization {
    private Capitalization() {}

    static boolean sentenceStart(String before) {
        if (before == null) return false;
        int index = before.length();
        while (index > 0) {
            int cp = before.codePointBefore(index);
            if (cp == '\n' || cp == '\r' || cp == 0x2028 || cp == 0x2029) return true;
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) break;
            index -= Character.charCount(cp);
        }
        if (index == 0) return true;
        while (index > 0) {
            int cp = before.codePointBefore(index);
            if ("\"'”’»)]}".indexOf(cp) < 0) break;
            index -= Character.charCount(cp);
        }
        if (index == 0) return false;
        int punctuation = before.codePointBefore(index);
        return punctuation == '.' || punctuation == '!' || punctuation == '?' || punctuation == '…'
            || punctuation == '。' || punctuation == '！' || punctuation == '？';
    }
}
