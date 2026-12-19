package dev.trama.ime;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

final class Lexicon {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final int ALPHABET = 26;

    static final class Entry {
        final String plain;
        final String word;
        final int weight;

        Entry(String plain, String word, int weight) {
            this.plain = plain;
            this.word = word;
            this.weight = weight;
        }
    }

    private final byte[] data;
    private final java.util.Map<String, Integer> frequency;
    private final int[] offsets;
    private final int[][] swipe = new int[ALPHABET * ALPHABET][];

    private Lexicon(byte[] data, java.util.Map<String, Integer> frequency) {
        this.data = data;
        this.frequency = frequency;
        int count = 0;
        for (byte value : data) if (value == '\n') count++;
        offsets = new int[count + 1];
        for (int i = 0, row = 0; i < data.length; i++)
            if (data[i] == '\n') offsets[++row] = i + 1;
        int[] bucketSizes = new int[swipe.length];
        for (int row = 0; row < count; row++) {
            int bucket = bucket(row);
            if (bucket >= 0) bucketSizes[bucket]++;
        }
        for (int i = 0; i < swipe.length; i++) swipe[i] = new int[bucketSizes[i]];
        Arrays.fill(bucketSizes, 0);
        for (int row = 0; row < count; row++) {
            int bucket = bucket(row);
            if (bucket >= 0) swipe[bucket][bucketSizes[bucket]++] = row;
        }
    }

    static Lexicon load(InputStream asset, InputStream frequencyAsset) throws IOException {
        java.util.Map<String, Integer> frequency = new java.util.HashMap<>(70_000);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(frequencyAsset), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                int split = line.lastIndexOf(' ');
                if (split <= 0) continue;
                String word = Usage.normalize(line.substring(0, split));
                if (Usage.WORD.matcher(word).matches()) {
                    int count = Integer.parseInt(line.substring(split + 1).trim());
                    frequency.merge(word, count, Math::max);
                }
            }
        }

        try (InputStream stream = new GZIPInputStream(asset);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[32_768];
            int read;
            while ((read = stream.read(chunk)) != -1) bytes.write(chunk, 0, read);
            return new Lexicon(bytes.toByteArray(), frequency);
        }
    }

    static String fold(String value) {
        return MARKS.matcher(Normalizer.normalize(Usage.normalize(value), Normalizer.Form.NFD)).replaceAll("");
    }

    List<Entry> prefix(String prefix, int limit) {
        byte[] target = prefix.getBytes(StandardCharsets.UTF_8);
        int start = lower(target);
        if (start == size() || compare(start, target) != 0) return java.util.Collections.emptyList();
        int end = start + 1;
        int max = size();
        while (end < max) {
            int middle = (end + max) >>> 1;
            if (compare(middle, target) == 0) end = middle + 1;
            else max = middle;
        }
        List<Entry> entries = new ArrayList<>(Math.min(limit, end - start));
        int step = Math.max(1, (end - start + limit - 1) / limit);
        // Preserve the exact forms even when a one-letter prefix spans thousands of words.
        int row = start;
        while (row < end && data[offsets[row] + target.length] == '\t' && entries.size() < limit)
            entries.add(entry(row++));
        while (row < end) {
            if (entries.size() < limit && (row - start) % step == 0) {
                entries.add(entry(row));
            } else if (plainLength(row) <= target.length + 3) {
                Entry value = entry(row);
                if (frequency.containsKey(value.word)) entries.add(value);
            }
            row++;
        }
        return entries;
    }

    List<Entry> exact(String text) {
        byte[] target = text.getBytes(StandardCharsets.UTF_8);
        List<Entry> entries = new ArrayList<>();
        for (int row = lower(target); row < size() && compare(row, target) == 0
             && data[offsets[row] + target.length] == '\t'; row++) entries.add(entry(row));
        return entries;
    }

    boolean contains(String text) {
        for (Entry value : exact(fold(text))) if (value.word.equals(text)) return true;
        return false;
    }

    double commonness(String word) {
        return Math.log1p(frequency.getOrDefault(word, 0));
    }

    int size() { return offsets.length - 1; }

    int[] swipeRows(char first, char last) {
        return swipe[(first - 'a') * ALPHABET + last - 'a'];
    }

    int plainLength(int row) { return firstTab(row) - offsets[row]; }

    String plain(int row) {
        return new String(data, offsets[row], plainLength(row), StandardCharsets.UTF_8);
    }

    Entry entry(int row) {
        int start = offsets[row];
        int tab = firstTab(row);
        int end = offsets[row + 1];
        return new Entry(new String(data, start, tab - start, StandardCharsets.UTF_8),
            new String(data, tab + 1, end - tab - 4, StandardCharsets.UTF_8), data[end - 2] - '0');
    }

    private int lower(byte[] target) {
        int start = 0;
        int end = size();
        while (start < end) {
            int middle = (start + end) >>> 1;
            if (compare(middle, target) < 0) start = middle + 1;
            else end = middle;
        }
        return start;
    }

    private int compare(int row, byte[] target) {
        int start = offsets[row];
        for (int i = 0; i < target.length; i++) {
            int value = data[start + i] & 255;
            if (value == '\t') return -1;
            int difference = value - (target[i] & 255);
            if (difference != 0) return difference;
        }
        return 0;
    }

    private int firstTab(int row) {
        int tab = offsets[row];
        while (data[tab] != '\t') tab++;
        return tab;
    }

    private int bucket(int row) {
        int start = offsets[row];
        int end = firstTab(row);
        if (end - start < 2 || end - start > 18) return -1;
        for (int i = start; i < end; i++) if (data[i] < 'a' || data[i] > 'z') return -1;
        return (data[start] - 'a') * ALPHABET + data[end - 1] - 'a';
    }
}
