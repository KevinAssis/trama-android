package dev.trama.ime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Usage {
    static final String WORDS = "word";
    static final String CHARACTERS = "character";
    static final String CODE_SYMBOLS = "{}[]<>/=\\_|&@#$%^*+`~;:";
    static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)*");
    private static final int MAX_GROUP = 256;
    private static final int MAX_ENTRIES = 32_000;
    private static final double MINUTE = 60_000;
    private static final double HOUR = 60 * MINUTE;

    final Map<String, LinkedHashMap<String, Stat>> groups = new HashMap<>();
    private int size;

    static final class Stat {
        final int total;
        final double minute;
        final double hour;
        final long time;

        Stat(int total, double minute, double hour, long time) {
            this.total = total;
            this.minute = minute;
            this.hour = hour;
            this.time = time;
        }

        Stat increment(long now) {
            return new Stat(Math.min(1_000_000, total + 1),
                decay(minute, now, MINUTE) + 1, decay(hour, now, HOUR) + 1, now);
        }

        double decay(double value, long now, double window) {
            return value * Math.exp(-Math.max(0, now - time) / window);
        }

        double score(long now, double recent) {
            double longTerm = Math.log1p(total);
            double shortTerm = Math.log1p(3 * decay(minute, now, MINUTE)
                + 2 * decay(hour, now, HOUR));
            return longTerm * (1 - recent) + shortTerm * recent;
        }
    }

    static final class Context {
        final boolean code;
        final String prior;
        final String penultimate;
        final String prefix;
        final String before;

        Context(String before, boolean codeEditor) {
            this.before = before;
            code = codeEditor || symbolCount(before) >= 2;
            String tail = before.substring(Math.max(0, before.length() - 100));
            int sentence = Math.max(tail.lastIndexOf('\n'), Math.max(tail.lastIndexOf('.'),
                Math.max(tail.lastIndexOf('!'), tail.lastIndexOf('?'))));
            String fragment = tail.substring(sentence + 1);
            Matcher matcher = WORD.matcher(fragment);
            List<String> words = new ArrayList<>();
            String partial = "";
            while (matcher.find()) {
                String token = normalize(matcher.group());
                if (matcher.end() == fragment.length()) partial = token;
                else words.add(token);
            }
            prefix = partial;
            int count = words.size();
            prior = count > 0 ? words.get(count - 1) : "";
            penultimate = count > 1 ? words.get(count - 2) : "";
        }

        String domain() { return code ? "code" : "text"; }

        private static int symbolCount(String value) {
            int count = 0;
            for (int i = Math.max(0, value.length() - 56); i < value.length(); i++) {
                if (CODE_SYMBOLS.indexOf(value.charAt(i)) >= 0) count++;
            }
            return count;
        }
    }

    static String normalize(String value) {
        return java.text.Normalizer.normalize(value.replace('’', '\''), java.text.Normalizer.Form.NFC)
            .toLowerCase(Locale.ROOT);
    }

    void word(Context context, String value, long now) {
        value = normalize(value);
        if (value.length() > 50 || !WORD.matcher(value).matches()) return;
        bump(WORDS, value, now);
        bump(WORDS + "/" + context.domain(), value, now);
        if (!context.prior.isEmpty()) bump(bigram(context), value, now);
        if (!context.penultimate.isEmpty()) bump(trigram(context), value, now);
    }

    void characters(Context context, String value, long now) {
        String before = context.before;
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            i += Character.charCount(cp);
            String token = new String(Character.toChars(Character.toLowerCase(cp)));
            bump(CHARACTERS, token, now);
            bump(CHARACTERS + "/" + context.domain(), token, now);
            int contextLength = Math.min(3, before.codePointCount(Math.max(0, before.length() - 7), before.length()));
            for (int len = 1; len <= contextLength; len++)
                bump(charGroup(context.domain(), before, len), token, now);
            before += token;
        }
    }

    double rankWord(Context context, String value, long now, double recent) {
        return score(WORDS, value, now, recent) * .8
            + score(WORDS + "/" + context.domain(), value, now, recent)
            + 2.3 * score(bigram(context), value, now, recent)
            + 2.8 * score(trigram(context), value, now, recent);
    }

    double rankCharacter(Context context, String value, long now, double recent) {
        double score = .45 * score(CHARACTERS, value, now, recent)
            + .85 * score(CHARACTERS + "/" + context.domain(), value, now, recent);
        String before = context.before;
        int contextLength = Math.min(3, before.codePointCount(Math.max(0, before.length() - 7), before.length()));
        for (int len = 1; len <= contextLength; len++)
            score += (.43 + .19 * len)
                * score(charGroup(context.domain(), before, len), value, now, recent);
        return score;
    }

    Collection<String> candidates(String group) {
        Map<String, Stat> entries = groups.get(group);
        return entries == null ? java.util.Collections.emptySet() : entries.keySet();
    }

    static String bigram(Context context) { return "pair/" + context.domain() + "/" + context.prior; }

    static String trigram(Context context) {
        return "triple/" + context.domain() + "/" + context.penultimate + "/" + context.prior;
    }

    private static String charGroup(String domain, String before, int length) {
        return "char/" + domain + "/" + normalize(before.substring(before.offsetByCodePoints(before.length(), -length)));
    }

    private void bump(String group, String value, long now) {
        Map<String, Stat> entries = groups.get(group);
        Stat stat = entries == null ? null : entries.get(value);
        put(group, value, (stat == null ? new Stat(0, 0, 0, now) : stat).increment(now));
        if (size > MAX_ENTRIES) prune();
    }

    void put(String group, String value, Stat stat) {
        LinkedHashMap<String, Stat> entries = groups.computeIfAbsent(group,
            key -> new LinkedHashMap<>());
        // Updates keep recent entries available in high-diversity contexts.
        if (entries.remove(value) == null) size++;
        entries.put(value, stat);
        if (entries.size() > MAX_GROUP && !group.equals(WORDS)) {
            entries.remove(entries.keySet().iterator().next());
            size--;
        }
    }

    private void prune() {
        List<Long> times = new ArrayList<>();
        for (Map<String, Stat> entries : groups.values())
            for (Stat value : entries.values()) times.add(value.time);
        times.sort(Long::compare);
        long cutoff = times.get(times.size() / 10);
        for (Map<String, Stat> entries : groups.values()) {
            int previous = entries.size();
            entries.values().removeIf(stat -> stat.time <= cutoff && stat.total < 3);
            size += entries.size() - previous;
        }
        if (size > MAX_ENTRIES) {
            for (Map<String, Stat> entries : groups.values()) {
                int previous = entries.size();
                entries.values().removeIf(stat -> stat.time <= cutoff);
                size += entries.size() - previous;
            }
        }
        groups.values().removeIf(Map::isEmpty);
    }

    private double score(String group, String value, long now, double recent) {
        Map<String, Stat> entries = groups.get(group);
        Stat stat = entries == null ? null : entries.get(value);
        return stat == null ? 0 : stat.score(now, recent);
    }
}
