package dev.trama.ime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Predictor {
    private static final String[] QWERTY = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final Point[] KEY_POSITIONS = new Point[26];
    static {
        for (int row = 0; row < QWERTY.length; row++) {
            String keys = QWERTY[row];
            for (int col = 0; col < keys.length(); col++) {
                double inset = row == 0 ? 0 : row == 1 ? .5 : 1.5;
                KEY_POSITIONS[keys.charAt(col) - 'a'] = new Point(col + inset + .5, row + .5);
            }
        }
    }

    static final class Point {
        final double x;
        final double y;
        Point(double x, double y) { this.x = x; this.y = y; }
        double distance(Point other) { return Math.hypot(x - other.x, y - other.y); }
    }

    private static final class Candidate {
        final String word;
        final double score;
        Candidate(String word, double score) { this.word = word; this.score = score; }
    }

    static List<String> suggest(List<Lexicon> dictionaries, Set<String> saved, Usage usage,
                                Usage.Context context, String rawPrefix, double recent, long now) {
        String prefix = Lexicon.fold(rawPrefix);
        if (prefix.length() > 48) return Collections.emptyList();
        Map<String, Double> pool = new HashMap<>();
        Set<String> learned = learned(saved, usage, context);
        for (String word : learned) {
            String plain = Lexicon.fold(word);
            if (plain.startsWith(prefix)) pool.put(word, saved.contains(word) ? 6.0 : 0.0);
        }
        if (!prefix.isEmpty()) {
            for (Lexicon dictionary : dictionaries) {
                for (Lexicon.Entry entry : dictionary.prefix(prefix, 480)) {
                    double commonness = dictionary.commonness(entry.word);
                    boolean exact = entry.plain.equals(prefix);
                    if (!exact && commonness == 0 && prefix.length() < 5) continue;
                    double score = 1.2 + .20 * entry.weight + .27 * commonness
                        - .46 * (entry.plain.length() - prefix.length());
                    if (entry.word.startsWith(Usage.normalize(rawPrefix))) score += .45;
                    pool.merge(entry.word, score, Math::max);
                }
            }
            if (prefix.length() >= 3 && prefix.length() <= 22)
                addCorrections(pool, dictionaries, learned, prefix);
        }
        List<Candidate> ordered = new ArrayList<>();
        for (var entry : pool.entrySet()) {
            String word = entry.getKey();
            double score = entry.getValue() + usage.rankWord(context, word, now, recent);
            ordered.add(new Candidate(word, score));
        }
        return best(ordered, 8);
    }

    private static void addCorrections(Map<String, Double> pool, List<Lexicon> dictionaries,
                                       Set<String> learned, String prefix) {
        Map<String, Double> variants = new HashMap<>();
        for (int i = 0; i <= prefix.length(); i++) {
            String before = prefix.substring(0, i);
            String after = prefix.substring(i);
            for (char letter = 'a'; letter <= 'z'; letter++) variants.put(before + letter + after, -.45);
            if (i == prefix.length()) break;
            char typed = prefix.charAt(i);
            String rest = after.substring(1);
            variants.put(before + rest, -.35);
            if (i + 1 < prefix.length())
                variants.put(before + rest.charAt(0) + typed + rest.substring(1), .15);
            if (typed < 'a' || typed > 'z') continue;
            for (char letter = 'a'; letter <= 'z'; letter++) {
                if (letter == typed) continue;
                double distance = KEY_POSITIONS[typed - 'a'].distance(KEY_POSITIONS[letter - 'a']);
                variants.merge(before + letter + rest, .3 - .62 * distance, Math::max);
            }
        }
        variants.remove(prefix);
        for (var variant : variants.entrySet()) {
            for (Lexicon dictionary : dictionaries) {
                for (Lexicon.Entry entry : dictionary.exact(variant.getKey())) {
                    double commonness = dictionary.commonness(entry.word);
                    if (commonness == 0) continue;
                    pool.merge(entry.word, variant.getValue() + .18 * entry.weight + .24 * commonness, Math::max);
                }
            }
        }
        for (String word : learned) {
            Double score = variants.get(Lexicon.fold(word));
            if (score != null) pool.merge(word, score + .5, Math::max);
        }
    }

    static List<String> swipe(List<Lexicon> dictionaries, Set<String> saved, Usage usage,
                              Usage.Context context, List<Point> gesture, double recent, long now) {
        if (gesture.size() < 3) return Collections.emptyList();
        Point[] trace = resample(gesture.toArray(new Point[0]), 15);
        char first = nearest(trace[0]);
        char last = nearest(trace[trace.length - 1]);
        String observed = observed(gesture);
        if (observed.length() < 2) return Collections.emptyList();
        Map<String, Double> scores = new HashMap<>();
        double[][] roughRows = new double[2][observed.length() + 1];
        int minimum = 2;
        int maximum = Math.min(18, observed.length() + 4);
        for (Lexicon dictionary : dictionaries) {
            for (char a : endpoints(first, trace[0])) {
                for (char b : endpoints(last, trace[trace.length - 1])) {
                    for (int row : dictionary.swipeRows(a, b)) {
                        int length = dictionary.plainLength(row);
                        if (length < minimum || length > maximum) continue;
                        String plain = dictionary.plain(row);
                        double rough = rough(plain, observed, roughRows);
                        if (rough > 1.45 + .22 * Math.max(length, observed.length())) continue;
                        Lexicon.Entry word = dictionary.entry(row);
                        double commonness = dictionary.commonness(word.word);
                        double score = geometry(plain, trace, rough) + .07 * word.weight
                            + .12 * commonness - (commonness == 0 ? .85 : 0);
                        score += Math.min(3, .30 * usage.rankWord(context, word.word, now, recent));
                        scores.merge(word.word, score, Math::max);
                    }
                }
            }
        }
        for (String word : learned(saved, usage, context)) {
            String plain = Lexicon.fold(word);
            if (plain.length() < minimum || plain.length() > maximum || !ascii(plain)) continue;
            double rough = rough(plain, observed, roughRows);
            if (rough > 1.5 + .23 * Math.max(plain.length(), observed.length())) continue;
            scores.merge(word, geometry(plain, trace, rough)
                + Math.min(3.5, .40 * usage.rankWord(context, word, now, recent))
                + (saved.contains(word) ? .5 : 0), Math::max);
        }
        List<Candidate> candidates = new ArrayList<>();
        for (var item : scores.entrySet()) if (item.getValue() > -8)
            candidates.add(new Candidate(item.getKey(), item.getValue()));
        return best(candidates, 5);
    }

    private static char[] endpoints(char nearest, Point actual) {
        char alternate = nearest;
        double best = .82;
        for (char other = 'a'; other <= 'z'; other++) {
            if (other == nearest) continue;
            double distance = actual.distance(KEY_POSITIONS[other - 'a']);
            if (distance < best) {
                best = distance;
                alternate = other;
            }
        }
        return alternate == nearest ? new char[]{nearest} : new char[]{nearest, alternate};
    }

    private static Set<String> learned(Set<String> saved, Usage usage, Usage.Context context) {
        Set<String> result = new LinkedHashSet<>(saved);
        result.addAll(usage.candidates(Usage.WORDS));
        result.addAll(usage.candidates(Usage.bigram(context)));
        result.addAll(usage.candidates(Usage.trigram(context)));
        return result;
    }

    private static String observed(List<Point> gesture) {
        StringBuilder letters = new StringBuilder();
        for (Point point : resample(gesture.toArray(new Point[0]), 40)) {
            char letter = nearest(point);
            if (letters.length() == 0 || letter != letters.charAt(letters.length() - 1)) letters.append(letter);
        }
        return letters.toString();
    }

    private static double rough(String word, String observed, double[][] rows) {
        for (int j = 0; j <= observed.length(); j++) rows[0][j] = j * .16;
        char last = 0;
        int current = 0;
        for (int i = 0; i < word.length(); i++) {
            char letter = word.charAt(i);
            if (letter == last) continue;
            last = letter;
            current ^= 1;
            double[] row = rows[current];
            double[] prior = rows[current ^ 1];
            row[0] = prior[0] + 1.1;
            for (int j = 1; j <= observed.length(); j++) {
                char touched = observed.charAt(j - 1);
                double change = Math.min(1.15, .65 * KEY_POSITIONS[letter - 'a']
                    .distance(KEY_POSITIONS[touched - 'a']));
                row[j] = Math.min(prior[j - 1] + change, Math.min(row[j - 1] + .16, prior[j] + 1.1));
            }
        }
        return rows[current][observed.length()];
    }

    private static double geometry(String word, Point[] trace, double rough) {
        Point[] keys = new Point[word.length()];
        for (int i = 0; i < word.length(); i++) keys[i] = KEY_POSITIONS[word.charAt(i) - 'a'];
        Point[] path = resample(keys, trace.length);
        double distance = 0;
        for (int i = 0; i < trace.length; i++) distance += path[i].distance(trace[i]);
        double endpoints = path[0].distance(trace[0]) + path[path.length - 1].distance(trace[trace.length - 1]);
        return -4.1 * distance / trace.length - .47 * rough - .92 * endpoints - .025 * word.length();
    }

    private static Point[] resample(Point[] path, int samples) {
        Point[] points = new Point[samples];
        double[] distance = new double[path.length];
        for (int i = 1; i < path.length; i++) distance[i] = distance[i - 1] + path[i - 1].distance(path[i]);
        double total = distance[distance.length - 1];
        if (total == 0) {
            Arrays.fill(points, path[0]);
            return points;
        }
        int segment = 1;
        points[0] = path[0];
        for (int i = 1; i < samples - 1; i++) {
            double offset = i * total / (samples - 1);
            while (segment < path.length - 1 && distance[segment] < offset) segment++;
            Point a = path[segment - 1];
            Point b = path[segment];
            double t = (offset - distance[segment - 1]) / (distance[segment] - distance[segment - 1]);
            points[i] = new Point(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y));
        }
        points[samples - 1] = path[path.length - 1];
        return points;
    }

    static char nearest(Point point) {
        int nearest = 0;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < KEY_POSITIONS.length; i++) {
            double distance = point.distance(KEY_POSITIONS[i]);
            if (distance < best) {
                best = distance;
                nearest = i;
            }
        }
        return (char) ('a' + nearest);
    }

    private static boolean ascii(String word) {
        for (int i = 0; i < word.length(); i++) if (word.charAt(i) < 'a' || word.charAt(i) > 'z') return false;
        return true;
    }

    private static List<String> best(List<Candidate> candidates, int count) {
        candidates.sort(Comparator.comparingDouble((Candidate c) -> c.score).reversed()
            .thenComparingInt(c -> c.word.length()).thenComparing(c -> c.word));
        List<String> words = new ArrayList<>();
        for (int i = 0; i < Math.min(count, candidates.size()); i++) words.add(candidates.get(i).word);
        return words;
    }
}
