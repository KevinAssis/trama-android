package dev.trama.ime;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

final class Profile {
    private static final int LIMIT_BYTES = 12 * 1024 * 1024;
    private static Profile singleton;

    static Profile get(Context context) {
        if (singleton == null) singleton = new Profile(context.getApplicationContext());
        return singleton;
    }

    static final class State {
        int mode = 0;
        int language = 0;
        int recent = 35;
        int adaptive = 30;
        int flick = 52;
        final KeyboardDimensions.Heights[] modeHeights = {
            new KeyboardDimensions.Heights(), new KeyboardDimensions.Heights(),
            new KeyboardDimensions.Heights(), new KeyboardDimensions.Heights()
        };

        KeyboardDimensions.Heights heights() { return modeHeights[mode]; }

        int tools = 0;
        int fontSize = 20;
        int spacing = 8;
        boolean trace = true;
        boolean editShortcuts;
        final Map<String, String> corners = new LinkedHashMap<>();
        boolean releaseSpace = false;
        boolean centerSpace;
        boolean learn = true;
        boolean haptics = true;
        boolean swipe = true;
        boolean autoCaps = true;
        boolean returnToMain;
        String theme = "Jardim";
        final Set<String> dictionary = new LinkedHashSet<>();
        final Map<String, Palette> themes = new LinkedHashMap<>();
        final Usage usage = new Usage();

        Palette palette() {
            Palette custom = themes.get(theme);
            return custom != null ? custom : Palette.BUILT_IN.getOrDefault(theme, Palette.BUILT_IN.get("Jardim"));
        }
    }

    State state;
    private final AtomicFile file;
    private final Handler handler = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();
    private boolean dirty;
    private Runnable keyboardListener;

    void setKeyboardListener(Runnable listener) { keyboardListener = listener; }

    void visualChange() {
        changed();
        if (keyboardListener != null) keyboardListener.run();
    }
    private final Runnable save = this::flush;

    private Profile(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), "profile.json"));
        state = new State();
        if (file.getBaseFile().exists() || new File(file.getBaseFile() + ".bak").exists()) {
            try (InputStream in = file.openRead()) {
                state = read(in);
            } catch (IOException | JSONException error) {
                Log.e("Trama", "Falha ao abrir o perfil", error);
            }
        }
    }

    void changed() {
        if (!dirty) handler.postDelayed(save, 850);
        dirty = true;
    }

    void flush() {
        if (!dirty) return;
        handler.removeCallbacks(save);
        dirty = false;
        JSONObject snapshot = snapshot();
        io.execute(() -> {
            FileOutputStream stream = null;
            try {
                stream = file.startWrite();
                write(snapshot, stream);
                file.finishWrite(stream);
            } catch (IOException | RuntimeException error) {
                if (stream != null) file.failWrite(stream);
                Log.e("Trama", "Falha ao salvar o perfil", error);
                handler.post(() -> {
                    handler.removeCallbacks(save);
                    dirty = true;
                    handler.postDelayed(save, 5_000);
                });
            }
        });
    }

    JSONObject snapshot() {
        State s = state;
        try {
            JSONArray heights = new JSONArray();
            for (KeyboardDimensions.Heights value : s.modeHeights) {
                heights.put(new JSONObject().put("typingHeight", value.typing).put("bottomHeight", value.bottom)
                    .put("suggestionsHeight", value.suggestions).put("modesHeight", value.modes));
            }
            JSONObject settings = new JSONObject()
                .put("mode", s.mode).put("language", s.language).put("recent", s.recent)
                .put("adaptive", s.adaptive).put("flick", s.flick)
                .put("modeHeights", heights)
                .put("fontSize", s.fontSize).put("spacing", s.spacing).put("trace", s.trace)
                .put("editShortcuts", s.editShortcuts).put("tools", s.tools).put("releaseSpace", s.releaseSpace).put("centerSpace", s.centerSpace)
                .put("learn", s.learn)
                .put("haptics", s.haptics).put("swipe", s.swipe)
                .put("autoCaps", s.autoCaps).put("returnToMain", s.returnToMain).put("theme", s.theme);
            JSONObject themes = new JSONObject();
            for (Map.Entry<String, Palette> item : s.themes.entrySet()) {
                Palette palette = item.getValue();
                JSONArray colors = new JSONArray();
                for (int color : palette.colors) colors.put(color);
                themes.put(item.getKey(), new JSONObject().put("colors", colors).put("stroke", palette.stroke)
                    .put("radius", palette.radius).put("gap", palette.gap));
            }
            JSONArray usage = new JSONArray();
            for (var group : s.usage.groups.entrySet()) {
                for (var record : group.getValue().entrySet()) {
                    Usage.Stat stat = record.getValue();
                    usage.put(new JSONArray().put(group.getKey()).put(record.getKey())
                        .put(stat.total).put(stat.minute).put(stat.hour).put(stat.time));
                }
            }
            return new JSONObject().put("format", "trama").put("version", 2)
                .put("settings", settings).put("themes", themes).put("corners", new JSONObject(s.corners))
                .put("dictionary", new JSONArray(s.dictionary)).put("usage", usage);
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    static void write(JSONObject json, OutputStream out) throws IOException {
        out.write(json.toString().getBytes(StandardCharsets.UTF_8));
    }

    static State read(InputStream in) throws IOException, JSONException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] chunk = new byte[16_384];
        int read;
        while ((read = in.read(chunk)) != -1) {
            if (bytes.size() + read > LIMIT_BYTES) throw new IOException("Backup grande demais");
            bytes.write(chunk, 0, read);
        }
        JSONObject doc = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        int version = doc.optInt("version");
        if (!"trama".equals(doc.optString("format")) || (version != 1 && version != 2))
            throw new JSONException("Formato ou versão desconhecidos");
        State s = new State();
        JSONObject cfg = doc.getJSONObject("settings");
        s.mode = bounded(cfg, "mode", s.mode, 0, 3);
        s.language = bounded(cfg, "language", s.language, 0, 2);
        s.recent = bounded(cfg, "recent", s.recent, 0, 100);
        s.adaptive = bounded(cfg, "adaptive", s.adaptive, 0, 100);
        s.flick = bounded(cfg, "flick", s.flick, 10, 90);
        int legacyHeight = bounded(cfg, "height", 270, 205, 360);
        KeyboardDimensions.Heights shared = readHeights(cfg, new KeyboardDimensions.Heights(
            KeyboardDimensions.typingFromLegacyHeight(legacyHeight), KeyboardDimensions.DEFAULT_BOTTOM,
            KeyboardDimensions.DEFAULT_SUGGESTIONS, KeyboardDimensions.DEFAULT_MODES));
        JSONArray modeHeights = cfg.optJSONArray("modeHeights");
        for (int i = 0; i < s.modeHeights.length; i++) {
            JSONObject custom = modeHeights == null ? null : modeHeights.optJSONObject(i);
            s.modeHeights[i] = readHeights(custom == null ? cfg : custom, shared);
        }
        s.fontSize = bounded(cfg, "fontSize", s.fontSize, 11, 32);
        s.spacing = bounded(cfg, "spacing", s.spacing, 0, 22);
        s.trace = cfg.optBoolean("trace", s.trace);
        s.editShortcuts = cfg.optBoolean("editShortcuts", s.editShortcuts);
        JSONObject corners = doc.optJSONObject("corners");
        if (corners != null) {
            for (var it = corners.keys(); it.hasNext();) {
                String position = it.next();
                String binding = corners.getString(position);
                if (!Corners.validPosition(position) || !Corners.validBinding(binding))
                    throw new JSONException("Posição ou texto inválido no modo Cantos");
                s.corners.put(position, binding);
            }
        }
        s.tools = bounded(cfg, "tools", s.tools, 0, 2);
        s.releaseSpace = cfg.optBoolean("releaseSpace", s.releaseSpace);
        s.centerSpace = cfg.optBoolean("centerSpace", s.centerSpace);
        s.learn = cfg.optBoolean("learn", s.learn);
        s.haptics = cfg.optBoolean("haptics", s.haptics);
        s.swipe = cfg.optBoolean("swipe", s.swipe);
        s.autoCaps = cfg.optBoolean("autoCaps", s.autoCaps);
        s.returnToMain = cfg.optBoolean("returnToMain", s.returnToMain);
        s.theme = cfg.optString("theme", s.theme);
        JSONObject themes = doc.getJSONObject("themes");
        if (themes.length() > 100) throw new JSONException("Limite de temas excedido");
        for (var it = themes.keys(); it.hasNext();) {
            String name = it.next();
            JSONObject fields = themes.getJSONObject(name);
            JSONArray encoded = fields.getJSONArray("colors");
            if (name.trim().isEmpty() || name.length() > 60 || Palette.BUILT_IN.containsKey(name)
                || (encoded.length() != Palette.ROLES.length && encoded.length() != Palette.LEGACY_ROLES)) throw new JSONException("Tema inválido");
            int[] colors = new int[encoded.length()];
            for (int i = 0; i < colors.length; i++) colors[i] = encoded.getInt(i);
            s.themes.put(name, new Palette(colors, bounded(fields, "stroke", 1, 0, 6),
                bounded(fields, "radius", 8, 0, 24), bounded(fields, "gap", 3, 0, 10)));
        }
        JSONArray dictionary = doc.getJSONArray("dictionary");
        JSONArray usage = doc.getJSONArray("usage");
        if (dictionary.length() > 5_000 || usage.length() > 32_000)
            throw new JSONException("Limite do perfil excedido");
        for (int i = 0; i < dictionary.length(); i++) {
            String word = Usage.normalize(dictionary.getString(i));
            if (word.length() < 1 || word.length() > 50 || !Usage.WORD.matcher(word).matches())
                throw new JSONException("Palavra inválida");
            s.dictionary.add(word);
        }
        for (int i = 0; i < usage.length(); i++) {
            JSONArray record = usage.getJSONArray(i);
            String group = record.getString(0);
            String token = record.getString(1);
            int count = record.getInt(2);
            double minute = record.getDouble(3);
            double hour = record.getDouble(4);
            long time = record.getLong(5);
            if (group.isEmpty() || group.length() > 140 || token.isEmpty() || token.length() > 50
                || count < 1 || count > 1_000_000 || !Double.isFinite(minute) || minute < 0
                || !Double.isFinite(hour) || hour < 0 || time < 0)
                throw new JSONException("Entrada de aprendizado inválida");
            s.usage.put(group, token, new Usage.Stat(count, minute, hour, time));
        }
        return s;
    }

    void replace(State restored) {
        state = restored;
        visualChange();
        flush();
    }

    private static KeyboardDimensions.Heights readHeights(JSONObject values, KeyboardDimensions.Heights base) {
        return new KeyboardDimensions.Heights(
            bounded(values, "typingHeight", base.typing, KeyboardDimensions.MIN_TYPING, KeyboardDimensions.MAX_TYPING),
            bounded(values, "bottomHeight", base.bottom, KeyboardDimensions.MIN_BOTTOM, KeyboardDimensions.MAX_BOTTOM),
            bounded(values, "suggestionsHeight", base.suggestions, KeyboardDimensions.MIN_BAR, KeyboardDimensions.MAX_BAR),
            bounded(values, "modesHeight", base.modes, KeyboardDimensions.MIN_BAR, KeyboardDimensions.MAX_BAR));
    }

    private static int bounded(JSONObject cfg, String key, int fallback, int min, int max) {
        return Math.max(min, Math.min(max, cfg.optInt(key, fallback)));
    }
}
