package dev.trama.ime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class ModelTest {
    private static final long NOW = 18_000_000;

    public static void main(String[] args) throws Exception {
        Corners.loadDefaults(Files.newInputStream(Path.of("assets/layouts/qwerty-us.tsv")));
        Lexicon pt = load("pt_BR");
        Lexicon en = load("en_US");
        check(pt.size() > 300_000 && en.size() > 45_000, "compact dictionaries");
        for (String word : List.of("olá", "você", "amanhã", "casa", "casas", "falamos", "andando"))
            check(pt.contains(word), "PT-BR contains " + word);
        for (String word : List.of("hello", "world", "running", "played", "computer"))
            check(en.contains(word), "EN-US contains " + word);
        Usage usage = new Usage();
        check(suggest(List.of(pt), usage, "voc", Set.of()).contains("você"), "accented completion");
        check(suggest(List.of(en), usage, "helo", Set.of()).contains("hello"), "one-letter correction");
        check(suggest(List.of(en), usage, "tra", Set.of("tramafrase")).contains("tramafrase"),
            "manually added word");

        for (int i = 0; i < 20; i++) {
            usage.word(new Usage.Context("quero escrever ", false), "agora", NOW);
            usage.word(new Usage.Context("hora de ", false), "dormir", NOW);
            usage.word(new Usage.Context("obj::", true), "campo", NOW);
        }
        check(suggest(List.of(pt, en), usage, "quero escrever ", Set.of()).get(0).equals("agora"),
            "word sequence");
        check(suggest(List.of(pt, en), usage, "hora de ", Set.of()).get(0).equals("dormir"),
            "different previous words");
        check(suggest(List.of(pt, en), usage, "obj::", Set.of()).get(0).equals("campo"),
            "code context");

        Usage times = new Usage();
        Usage.Context plain = new Usage.Context("", false);
        for (int i = 0; i < 40; i++) times.word(plain, "antiga", NOW - 4 * 3_600_000L);
        for (int i = 0; i < 4; i++) times.word(plain, "recente", NOW);
        check(times.rankWord(plain, "antiga", NOW, 0) > times.rankWord(plain, "recente", NOW, 0),
            "long term");
        check(times.rankWord(plain, "antiga", NOW, 1) < times.rankWord(plain, "recente", NOW, 1),
            "recent preference");

        Usage.Context code = new Usage.Context("obj::chave", false);
        for (int i = 0; i < 30; i++) usage.characters(code, "[", NOW);
        List<String> codeLayout = Layouts.adaptive(usage, code, List.of(), 92, NOW);
        check(codeLayout.indexOf("[") < 20, "learned symbol promoted to front page");
        check(codeLayout.containsAll(List.of(" ", "ç", "ã", "@", "[", "0", "~", "…", "€")),
            "full adaptive inventory");
        check(Layouts.adaptive(new Usage(), plain, List.of(), 0, NOW)
            .equals(Layouts.adaptive(new Usage(), plain, List.of(), 0, NOW)), "stable ordering on ties");

        List<String> noisy = suggest(List.of(pt), usage, "iin", Set.of());
        check(!noisy.contains("iinxé") && !noisy.contains("iinxés"), "rare completions suppressed");
        check(suggest(List.of(pt, en), usage, "mari", Set.of()).contains("maria"), "common proper name");
        check(Corners.decodePoints("U+1F9D1 U+1F3FD U+200D U+1F4BB").equals("🧑🏽‍💻"), "Unicode sequence");
        check(Corners.decodePoints("U+0000").codePointAt(0) == 0, "Unicode control");
        check(Corners.validBinding("text:" + "𐍈"), "supplementary plane binding");
        try {
            Corners.decodePoints("U+D800");
            throw new AssertionError("surrogate is not a scalar");
        } catch (IllegalArgumentException expected) {}
        check(Deletion.wordLength("alpha βeta ", false) == 5, "delete previous word and whitespace");
        check(Deletion.wordLength("  próxima palavra", true) == 9, "delete next word and whitespace");
        check(Deletion.wordLength("𐍈!", true) == 2, "delete Unicode word");

        List<GestureLayout.Target> dense = GestureLayout.floating(390, 204, 30, 19, 16, 2, 1);
        List<GestureLayout.Target> sparse = GestureLayout.floating(390, 204, 30, 19, 28, 20, 1);
        check(dense.size() > sparse.size() && dense.size() >= 40, "more visible targets at higher density");
        for (GestureLayout.Target slot : dense) {
            float dx = Math.max(0, Math.abs(slot.x - 195) - slot.width / 2);
            float dy = Math.max(0, Math.abs(slot.y - 102) - slot.height / 2);
            check(Math.hypot(dx, dy) > 19, "floating targets clear of the hub");
        }
        check(GestureLayout.radial(390, 204, 19, 20, 8, 1).size() >= 32, "radial inventory at rest");
        TraceSelection<String> gesture = new TraceSelection<>();
        check(gesture.update("e", 30, true, 4).equals("e"), "outbound inner target");
        check(gesture.update("k", 70, true, 4).equals("k"), "outbound outer target");
        check(gesture.update("e", 33, true, 4).equals("k"), "inbound target keeps chosen letter");
        gesture.reset();
        check(gesture.update(null, 0, false, 4) == null, "hub resets selection");
        check(gesture.update("v", 80, true, 4).equals("v"), "new page may be entered inward");

        check(Corners.binding(java.util.Map.of(), 'c', 2).equals("."), "Unexpected point at c southwest");
        check(Corners.binding(java.util.Map.of(), 'c', 3).equals(Corners.COPY), "copy at c southeast");
        check(Corners.binding(java.util.Map.of(), 'v', 2).equals(","), "Unexpected comma at v southwest");
        check(Corners.binding(java.util.Map.of(), 'v', 3).equals(Corners.PASTE), "paste at v southeast");
        check(Corners.binding(java.util.Map.of(), Corners.BACKSPACE, 1).equals(Corners.FORWARD), "forward delete");
        check(Corners.binding(java.util.Map.of(), Corners.BACKSPACE, 2).equals(Corners.ERASE_WORD), "delete word");
        check(Corners.binding(java.util.Map.of(), Corners.BACKSPACE, 3).equals(Corners.FORWARD_WORD), "forward word");
        check(Corners.applyAccent(Corners.accent(Corners.binding(java.util.Map.of(), 'f', 0)), "e").equals("ê"),
            "compose a corner accent");

        StringBuilder emitted = new StringBuilder();
        AdaptiveStroke<String> stroke = new AdaptiveStroke<>(8, key -> !" ".equals(key), emitted::append);
        stroke.begin("a", 0, 0, 0, 0);
        stroke.update("r", 20, 0, 0, 32, true);
        stroke.update("o", 20, 20, .05, 65, true);
        stroke.update("m", 36, 10, .07, 100, true);
        stroke.update("a", 48, 18, 0, 142, true);
        check(emitted.toString().equals("arom"), "adaptive stroke emits intermediate letters before lift");
        stroke.lift(48, 18);
        check(emitted.toString().equals("aroma"), "adaptive stroke emits the final letter once");
        emitted.setLength(0);
        stroke.begin("k", 0, 0, 0, 0);
        stroke.update("e", 10, 0, .18, 8, true);
        stroke.update("e", 14, 0, .57, 12, true);
        stroke.update("v", 26, 0, 0, 21, true);
        stroke.lift(26, 0);
        check(emitted.toString().equals("kv"), "adaptive stroke skips a clipped intermediate target");
        emitted.setLength(0);
        stroke.begin("k", 0, 0, 0, 0);
        stroke.update("m", 20, 0, .40, 20, true);
        stroke.update("m", 32, 0, 0, 52, true);
        stroke.update("m", 44, 0, .40, 85, true);
        stroke.update("e", 60, 0, 0, 100, true);
        stroke.lift(60, 0);
        check(emitted.toString().equals("ke"), "slow continuous crossing is not a pause");
        emitted.setLength(0);
        stroke.begin("k", 0, 0, 0, 0);
        stroke.update("m", 20, 0, 0, 26, true);
        stroke.update("m", 21, 0, .02, 73, true);
        stroke.update("e", 40, 0, 0, 96, true);
        stroke.lift(40, 0);
        check(emitted.toString().equals("kme"), "brief stop registers a letter on a straight path");

        emitted.setLength(0);
        stroke.begin(null, 0, 0, Float.POSITIVE_INFINITY, 0);
        stroke.update(" ", 10, 0, 0, 20, true);
        stroke.update(null, 20, 0, Float.POSITIVE_INFINITY, 40, true);
        stroke.lift(22, 0);
        check(emitted.length() == 0, "passing straight through the central space is neutral");
        stroke.begin(null, 0, 0, Float.POSITIVE_INFINITY, 0);
        stroke.update(" ", 10, 0, 0, 20, true);
        stroke.lift(10, 0);
        check(emitted.toString().equals(" "), "lifting on the central space selects it");

        check(KeyboardDimensions.typingFromLegacyHeight(270) == 203, "migrate existing typing height");
        check(KeyboardDimensions.fitTyping(203, 800, 26, 40, 39) == 203, "compact controls keep typing height");
        check(KeyboardDimensions.fitTyping(203, 800, 80, 54, 54) == 203, "tall controls keep typing height");
        check(KeyboardDimensions.fitTyping(300, 360, 44, 40, 39) == 147, "fit to a short screen");
        check(KeyboardDimensions.fitTyping(300, 360, 44, 40, 0) == 186, "hidden mode bar uses no height");

        check(Capitalization.sentenceStart(""), "capitalize empty field");
        check(Capitalization.sentenceStart("Fim."), "capitalize immediately after period");
        check(Capitalization.sentenceStart("Tudo bem? "), "capitalize after question and space");
        check(Capitalization.sentenceStart("Ele disse “Oi!” "), "capitalize after closing quote");
        check(Capitalization.sentenceStart("Linhas\n  "), "capitalize new line");
        check(!Capitalization.sentenceStart("Olá, "), "keep case after comma");
        check(!Capitalization.sentenceStart("Início da pa"), "keep case within a word");

        String update = "https://github.com/" + UpdateRelease.REPOSITORY
            + "/releases/download/v0.4.10/trama-0.4.10.apk";
        check(UpdateRelease.newer("0.4.9", "v0.4.10", "trama-0.4.10.apk", update) != null,
            "versions use numeric comparison");
        check(UpdateRelease.newer("0.4.10", "v0.4.10", "trama-0.4.10.apk", update) == null,
            "installed release has no update");
        check(UpdateRelease.newer("0.4.11", "v0.4.10", "trama-0.4.10.apk", update) == null,
            "older release has no update");
        check(UpdateRelease.newer("0.4.9", "v0.4.10-beta", "trama-0.4.10.apk", update) == null,
            "prereleases are excluded");
        check(UpdateRelease.newer("0.4.9", "v0.4.10", "other.apk", update) == null,
            "update requires the official APK filename");
        check(UpdateRelease.newer("0.4.9", "v0.4.10", "trama-0.4.10.apk", update + "?other") == null,
            "update requires the exact GitHub download URL");
        check(Corners.validBinding(CornerAction.WORD_LEFT.value) && Corners.validBinding(CornerAction.CTRL.value),
            "navigation and modifiers persist in custom corners");
        check(CornerAction.functionFor("1") == CornerAction.F1 && CornerAction.functionFor("=") == CornerAction.F12,
            "Fn maps the full F1–F12 range");
        check(CornerAction.functionFor("ç") == null, "Fn leaves unrelated characters available");

        checkSwipe(pt, "voce", "você");
        checkSwipe(pt, "casa", "casa");
        checkSwipe(en, "helo", "hello");
        checkSwipe(en, "world", "world");
        System.out.println("Dicionários, correção, memória, adaptação e swipe passaram.");
    }

    private static List<String> suggest(List<Lexicon> lang, Usage usage, String text, Set<String> saved) {
        Usage.Context context = new Usage.Context(text, false);
        return Predictor.suggest(lang, saved, usage, context, context.prefix, .35, NOW);
    }

    private static void checkSwipe(Lexicon lexicon, String keys, String expected) {
        List<Predictor.Point> path = new ArrayList<>();
        path.add(point(keys.charAt(0)));
        for (int i = 1; i < keys.length(); i++) {
            Predictor.Point from = point(keys.charAt(i - 1));
            Predictor.Point to = point(keys.charAt(i));
            for (int step = 1; step <= 8; step++) {
                double part = step / 8.0;
                path.add(new Predictor.Point(from.x + part * (to.x - from.x), from.y + part * (to.y - from.y)));
            }
        }
        List<String> words = Predictor.swipe(List.of(lexicon), Set.of(), new Usage(),
            new Usage.Context("", false), path, .35, NOW);
        System.out.println(keys + " → " + words);
        check(!words.isEmpty() && words.get(0).equals(expected), "swipe " + keys + " ranks " + expected + " first");
    }

    private static Predictor.Point point(char key) {
        for (int row = 0; row < Layouts.ROWS.length; row++) {
            int col = Layouts.ROWS[row].indexOf(key);
            if (col >= 0) return new Predictor.Point(col + (row == 0 ? .5 : row == 1 ? 1 : 2), row + .5);
        }
        throw new IllegalArgumentException();
    }

    private static Lexicon load(String code) throws Exception {
        return Lexicon.load(Files.newInputStream(Path.of("assets/dictionaries", code + ".tsv.gz")),
            Files.newInputStream(Path.of("assets/frequency", code.equals("pt_BR") ? "pt_br.txt.gz" : "en.txt.gz")));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
