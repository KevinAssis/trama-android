package dev.trama.ime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Layouts {
    static final int QWERTY = 0, FLICKS = 1, RADIAL = 2, ADAPTIVE = 3;
    static final String[] MODES = {"QWERTY", "Cantos", "Radial", "Adapt."};
    static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    static final String ACCENTS = "áàâãäéèêëíìîïóòôõöúùûüçñ";
    static final String SIGNS = ".,;:!?'\"()[]{}<>+-=*/\\_@#$%&|^`~ºª€£…•";
    static final String DIGITS = "1234567890";
    static final String LETTER_PRIOR = "etaosrinudmclpvghbfqzjxkwy";
    static final String RADIAL_TOKENS = inventory("etaoinrslducmphbfgvjzqxkwyç .,!?-'\"/");


    static final Map<Character, String> VARIANTS = new HashMap<>();
    static {
        VARIANTS.put('a', "áàãâä");
        VARIANTS.put('e', "éêèë");
        VARIANTS.put('i', "íîìï");
        VARIANTS.put('o', "óõôòö");
        VARIANTS.put('u', "úüûù");
        VARIANTS.put('c', "ç");
        VARIANTS.put('n', "ñ");
        VARIANTS.put('s', "ß");
        VARIANTS.put('.', "…•");
        VARIANTS.put('-', "–—");
        VARIANTS.put('?', "¿");
        VARIANTS.put('!', "¡");
    }

    private static String inventory(String first) {
        String combined = first + LETTER_PRIOR + DIGITS + SIGNS + ACCENTS + "ß–—¿¡";
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < combined.length(); i++) {
            String value = combined.substring(i, i + 1);
            if (result.indexOf(value) < 0) result.append(value);
        }
        return result.toString();
    }

    static List<String> adaptive(Usage usage, Usage.Context context, List<String> words,
                                 int flexibility, long now) {
        Set<String> tokens = new LinkedHashSet<>();
        String baseline = LETTER_PRIOR + " .,!?" + DIGITS + SIGNS + ACCENTS + "ß–—¿¡";
        for (int i = 0; i < baseline.length(); i++) tokens.add(String.valueOf(baseline.charAt(i)));
        Map<String, Double> predicted = new HashMap<>();
        String prefix = Lexicon.fold(context.prefix);
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            if (!Lexicon.fold(word).startsWith(prefix)) continue;
            String next = word.length() > context.prefix.length()
                ? word.substring(context.prefix.length(), context.prefix.length() + 1) : " ";
            predicted.merge(next, (words.size() - i) * .15, Double::sum);
        }
        Map<String, Double> scores = new HashMap<>();
        double recent = flexibility / 200.0;
        double inertia = .25 + (100 - flexibility) * .34;
        int index = 0;
        for (String token : tokens) {
            double anchor = inertia * (1 - index++ / (double) tokens.size());
            double score = usage.rankCharacter(context, token, now, recent) + anchor;
            score += (flexibility / 65.0 + .08) * predicted.getOrDefault(token, 0.0);
            if (context.code && Usage.CODE_SYMBOLS.contains(token)) score += flexibility / 42.0;
            scores.put(token, score);
        }
        List<String> ranked = new ArrayList<>(tokens);
        ranked.sort(Comparator.comparingDouble((String token) -> scores.get(token)).reversed());
        return ranked;
    }
}
