package dev.trama.ime;

import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.KeyCharacterMap;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.ImageButton;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

public final class TramaIme extends InputMethodService implements KeyboardSurface.Listener {
    private static final String[] LANGUAGE_LABELS = {"PT+EN", "PT", "EN"};
    private Profile profile;
    private ReleaseUpdates updates;
    private volatile Lexicon portuguese, english;
    private LinearLayout root, modes, strip;
    private final Runnable updateListener = () -> {
        if (modes != null && isInputViewShown()) rebuildModes();
    };
    private KeyboardSurface surface;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable update = this::refreshSuggestions;
    private boolean privateField, codeField, toolbar;
    private int inputType;
    private String draft = "";
    private String draftBefore = "";
    private List<String> predictions = Collections.emptyList();
    private List<String> swipeAlternatives = Collections.emptyList();
    private String swipeCommitted;
    private Usage.Context swipeContext;

    @Override public void onCreate() {
        super.onCreate();
        profile = Profile.get(this);
        updates = ReleaseUpdates.get(this);
        updates.observe(updateListener);
        profile.setKeyboardListener(() -> applyProfile(false));
        var loader = Executors.newSingleThreadExecutor();
        loader.execute(() -> {
            portuguese = openLexicon("pt_BR");
            english = openLexicon("en_US");
            handler.post(() -> {
                refreshSuggestions();
                if (surface != null) surface.refreshAdaptive();
            });
        });
        loader.shutdown();
    }

    private Lexicon openLexicon(String code) {
        String frequency = code.equals("pt_BR") ? "pt_br" : "en";
        try (var entries = getAssets().open("dictionaries/" + code + ".tsv.gz");
             var counts = getAssets().open("frequency/" + frequency + ".txt.gz")) {
            return Lexicon.load(entries, counts);
        } catch (IOException error) {
            Log.e("Trama", "Falha ao abrir dicionário " + code, error);
            return null;
        }
    }

    @Override public View onCreateInputView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = insets.getSystemWindowInsetBottom();
            if (view.getPaddingBottom() != bottom) view.setPadding(0, 0, 0, bottom);
            return insets;
        });
        modes = new LinearLayout(this);
        modes.setGravity(Gravity.CENTER_VERTICAL);
        strip = new LinearLayout(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        surface = new KeyboardSurface(this, this);
        root.addView(modes, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(profile.state.heights().modes)));
        root.addView(strip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(profile.state.heights().suggestions)));
        root.addView(surface);
        applyProfile(true);
        return root;
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onStartInput(EditorInfo editor, boolean restarting) {
        super.onStartInput(editor, restarting);
        if (!restarting && surface != null) surface.resetShiftForInput();
        draft = draftBefore = "";
        clearSwipe();
        toolbar = false;
        predictions = Collections.emptyList();
        inputType = editor.inputType;
        int kind = inputType & InputType.TYPE_MASK_CLASS;
        int variation = editor.inputType & InputType.TYPE_MASK_VARIATION;
        boolean textPassword = kind == InputType.TYPE_CLASS_TEXT &&
            (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
        privateField = kind != InputType.TYPE_CLASS_TEXT || textPassword
            || (editor.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        codeField = kind == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_URI
            || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            || (editor.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0);
    }

    @Override public void onStartInputView(EditorInfo editor, boolean restarting) {
        super.onStartInputView(editor, restarting);
        applyProfile(false);
        updates.check();
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        finalizeSwipe();
        finishDraft(before());
        profile.flush();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onFinishInput() {
        handler.removeCallbacks(update);
        finalizeSwipe();
        finishDraft(before());
        profile.flush();
        draft = draftBefore = "";
        clearSwipe();
        super.onFinishInput();
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        updates.removeObserver(updateListener);
        profile.setKeyboardListener(null);
        profile.flush();
        super.onDestroy();
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd,
                                             int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
        scheduleSuggestions();
    }

    private void applyProfile(boolean resetPage) {
        if (surface == null) return;
        Profile.State state = profile.state;
        KeyboardDimensions.Heights heights = state.heights();
        Palette palette = state.palette();
        int kind = inputType & InputType.TYPE_MASK_CLASS;
        boolean numeric = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE
            || kind == InputType.TYPE_CLASS_DATETIME;
        modes.setVisibility(numeric ? View.GONE : View.VISIBLE);
        root.setBackgroundColor(palette.colors[0]);
        int typingHeight = KeyboardDimensions.fitTyping(heights.typing,
            getResources().getConfiguration().screenHeightDp, heights.bottom,
            heights.suggestions, numeric ? 0 : heights.modes);
        modes.getLayoutParams().height = dp(heights.modes);
        strip.getLayoutParams().height = dp(heights.suggestions);
        surface.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            dp(typingHeight) + dp(heights.bottom)));
        surface.setEditor(privateField, inputType);
        surface.configure(state, resetPage);
        refreshCapitalization();
        rebuildModes();
        scheduleSuggestions();
        refreshStrip();
    }

    private void rebuildModes() {
        modes.removeAllViews();
        modes.setBackgroundColor(profile.state.palette().colors[8]);
        for (int i = 0; i < Layouts.MODES.length; i++) {
            int mode = i;
            chip(modes, Layouts.MODES[i], mode == profile.state.mode, 1.25f, 12, () -> {
                if (profile.state.mode == mode) return;
                profile.state.mode = mode;
                profile.changed();
                applyProfile(true);
            });
        }
        chip(modes, "⋯", toolbar, .68f, 17, () -> {
            toolbar = !toolbar;
            rebuildModes();
            refreshStrip();
        }).setContentDescription("Ferramentas do teclado");
        UpdateRelease release = updates.available();
        if (release != null) {
            TextView download = chip(modes, "↓", true, .65f, 17,
                () -> ReleaseUpdates.openDownload(this, release));
            String description = "Trama " + release.version + " disponível. Baixar APK";
            download.setContentDescription(description);
            download.setTooltipText(description);
        }
        chip(modes, "⚙", false, .68f, 16, () -> {
            Intent intent = new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        }).setContentDescription("Configurações");
    }

    private void scheduleSuggestions() {
        handler.removeCallbacks(update);
        handler.postDelayed(update, 30);
    }

    private void refreshSuggestions() {
        if (surface == null || !isInputViewShown()) return;
        refreshCapitalization();
        if (!privateField && swipeCommitted != null && !before().endsWith(swipeCommitted)) clearSwipe();
        Usage.Context context = context();
        Profile.State state = profile.state;
        predictions = privateField ? Collections.emptyList()
            : Predictor.suggest(dictionaries(), state.dictionary, state.usage, context, context.prefix,
                state.recent / 100.0, System.currentTimeMillis());
        refreshStrip();
        surface.refreshAdaptive();
    }

    private List<Lexicon> dictionaries() {
        List<Lexicon> result = new ArrayList<>(2);
        if (profile.state.language != 2 && portuguese != null) result.add(portuguese);
        if (profile.state.language != 1 && english != null) result.add(english);
        return result;
    }

    private void refreshStrip() {
        if (strip == null) return;
        strip.removeAllViews();
        strip.setBackgroundColor(profile.state.palette().colors[8]);
        if (toolbar) {
            clipboardButton(KeyboardSurface.PASTE);
            clipboardButton(KeyboardSurface.COPY);
            chip(strip, "Tudo", false, 1.18f, 12, () -> key(KeyboardSurface.ALL));
            chip(strip, "←", false, .7f, 16, () -> key(KeyboardSurface.LEFT));
            chip(strip, "→", false, .7f, 16, () -> key(KeyboardSurface.RIGHT));
            languageChip();
            return;
        }
        if (privateField) {
            chip(strip, "Entrada privada", false, 1, 13, null);
            return;
        }
        if (swipeCommitted != null && !swipeAlternatives.isEmpty()) {
            for (int i = 0; i < Math.min(3, swipeAlternatives.size()); i++) {
                String word = swipeAlternatives.get(i);
                chip(strip, word, i == 0, 1, 14, () -> acceptSwipe(word));
            }
            languageChip();
            return;
        }
        String raw = rawPrefix(before());
        if (!raw.isEmpty()) {
            TextView literal = chip(strip, raw, true, 1, 14, () -> accept(raw));
            literal.setOnLongClickListener(view -> {
                String word = Usage.normalize(raw);
                if (word.length() > 50 || profile.state.dictionary.size() >= 5_000) return false;
                profile.state.dictionary.add(word);
                profile.changed();
                literal.announceForAccessibility("Palavra salva");
                android.widget.Toast.makeText(this, "Palavra salva", android.widget.Toast.LENGTH_SHORT).show();
                return true;
            });
        }
        int visible = raw.isEmpty() ? 3 : 2;
        for (String word : predictions) {
            if (word.equals(Usage.normalize(raw))) continue;
            chip(strip, word, false, 1, 14, () -> accept(word));
            if (--visible == 0) break;
        }
        if (strip.getChildCount() == 0) {
            TextView hint = chip(strip, modeHint(), false, 3.2f, 12, null);
            hint.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            hint.setPadding(dp(12), 0, dp(4), 0);
        }
        languageChip();
    }

    private void languageChip() {
        chip(strip, LANGUAGE_LABELS[profile.state.language], false, .85f, 11, () -> {
            profile.state.language = (profile.state.language + 1) % 3;
            profile.changed();
            refreshSuggestions();
        }).setContentDescription("Idioma " + LANGUAGE_LABELS[profile.state.language]);
    }

    private String modeHint() {
        switch (profile.state.mode) {
            case Layouts.FLICKS: return "Deslize para os cantos";
            case Layouts.RADIAL: return "Centro → grupo → letra";
            case Layouts.ADAPTIVE: return "Deslize entre os caracteres";
            default: return profile.state.swipe ? "Toque ou deslize entre letras" : "Digite para ver sugestões";
        }
    }

    private void clipboardButton(String action) {
        ImageButton button = new ImageButton(this);
        button.setContentDescription(Corners.description(action));
        button.setTooltipText(Corners.description(action));
        button.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        button.setImageDrawable(ClipboardIcons.icon(action, profile.state.palette().colors[9]));
        button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        int vertical = dp(Math.max(3, Math.min(8, (profile.state.heights().suggestions - 18) / 2)));
        button.setPadding(dp(8), vertical, dp(8), vertical);
        button.setOnClickListener(view -> key(action));
        strip.addView(button, new LinearLayout.LayoutParams(dp(39), ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView chip(LinearLayout row, String text, boolean active, float weight, int size, Runnable action) {
        Palette palette = profile.state.palette();
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        label.setSingleLine(true);
        label.setIncludeFontPadding(false);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(palette.colors[active ? 5 : 9]);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (active) {
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(9));
            shape.setColor(palette.colors[4]);
            label.setBackground(shape);
        }
        if (action != null) label.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        int barHeight = row == modes ? profile.state.heights().modes : profile.state.heights().suggestions;
        int margin = dp(barHeight < 33 ? 1 : 3);
        params.setMargins(dp(2), margin, dp(2), margin);
        row.addView(label, params);
        return label;
    }

    @Override public List<String> adaptive() {
        return Layouts.adaptive(privateField ? new Usage() : profile.state.usage,
            context(), predictions, privateField ? 0 : profile.state.adaptive, System.currentTimeMillis());
    }

    private void refreshCapitalization() {
        if (surface == null) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || privateField || codeField || !profile.state.autoCaps) {
            surface.setAutomaticShift(false, null);
            return;
        }
        CharSequence prefix = connection.getTextBeforeCursor(144, 0);
        updateCapitalization(prefix == null ? null : prefix.toString());
    }

    private void updateCapitalization(String before) {
        if (surface == null) return;
        boolean enabled = profile.state.autoCaps && !privateField && !codeField;
        surface.setAutomaticShift(enabled && Capitalization.sentenceStart(before), enabled ? before : null);
    }

    @Override public void shortcut(String value, int modifiers) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        finalizeSwipe();
        finishDraft(before());
        CornerAction action = CornerAction.find(value);
        if (action != null && action.androidKey != null) {
            int keyCode = KeyEvent.keyCodeFromString("KEYCODE_" + action.androidKey);
            if (action == CornerAction.WORD_LEFT || action == CornerAction.WORD_RIGHT)
                modifiers |= KeyEvent.META_CTRL_ON;
            sendShortcutKey(connection, keyCode, modifiers);
        } else if (value.codePointCount(0, value.length()) == 1) {
            KeyEvent[] keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                .getEvents(value.toLowerCase(Locale.ROOT).toCharArray());
            if (keys != null) {
                for (KeyEvent key : keys) {
                    if (key.getAction() == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(key.getKeyCode()))
                        sendShortcutKey(connection, key.getKeyCode(), modifiers | key.getMetaState());
                }
            }
        }
        scheduleSuggestions();
    }

    private void sendShortcutKey(InputConnection connection, int keyCode, int modifiers) {
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return;
        long time = android.os.SystemClock.uptimeMillis();
        int flags = KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE;
        connection.sendKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0, modifiers,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags));
        connection.sendKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_UP, keyCode, 0, modifiers,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags));
    }

    @Override public void key(String value) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        String before = before();
        boolean literal = value.startsWith(Corners.LITERAL);
        if (literal) value = value.substring(Corners.LITERAL.length());
        if (value.isEmpty()) return;
        if (!literal && (KeyboardSurface.DELETE.equals(value) || Corners.actionIndex(value) >= 0)) {
            erase(connection, value, before);
            scheduleSuggestions();
            return;
        }
        finalizeSwipe();
        if (!literal && value.startsWith("@") && value.length() > 1) {
            finishDraft(before);
            switch (value) {
                case KeyboardSurface.ENTER:
                    if (!sendDefaultEditorAction(true)) {
                        sendKeyChar('\n');
                        updateCapitalization(before + "\n");
                    }
                    break;
                case KeyboardSurface.COPY: connection.performContextMenuAction(android.R.id.copy); break;
                case KeyboardSurface.PASTE: connection.performContextMenuAction(android.R.id.paste); break;
                case Corners.CUT: connection.performContextMenuAction(android.R.id.cut); break;
                case Corners.UNDO: connection.performContextMenuAction(android.R.id.undo); break;
                case Corners.REDO: connection.performContextMenuAction(android.R.id.redo); break;
                case Corners.ESCAPE: sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE); break;
                case KeyboardSurface.ALL: connection.performContextMenuAction(android.R.id.selectAll); break;
                case KeyboardSurface.LEFT: sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT); break;
                case KeyboardSurface.RIGHT: sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT); break;
                default: break;
            }
        } else {
            boolean wordCharacter = value.length() <= 60 && (Usage.WORD.matcher(value).matches()
                || ("'".equals(value) && !draft.isEmpty()));
            if (!privateField && draft.length() > 0 && !before.endsWith(draft)) draft = draftBefore = "";
            if (!wordCharacter) finishDraft(before);
            EditorInfo editor = getCurrentInputEditorInfo();
            if (editor != null && editor.inputType == InputType.TYPE_NULL && value.length() == 1) {
                sendKeyChar(value.charAt(0));
            } else if (connection.commitText(value, 1)) {
                updateCapitalization(before + value);
                if (canLearn() && wordCharacter) {
                    if (draft.isEmpty()) draftBefore = before;
                    if (draft.length() < 60) draft += value;
                } else if (canLearn() && value.length() <= 128) {
                    profile.state.usage.characters(new Usage.Context(before, codeField), value, System.currentTimeMillis());
                    profile.changed();
                }
            }
        }
        scheduleSuggestions();
    }

    private void erase(InputConnection connection, String action, String before) {
        clearSwipe();
        CharSequence selected = connection.getSelectedText(0);
        if (selected != null && selected.length() > 0) {
            connection.commitText("", 1);
            draft = draftBefore = "";
            return;
        }
        boolean forward = Corners.FORWARD.equals(action) || Corners.FORWARD_WORD.equals(action);
        boolean word = Corners.ERASE_WORD.equals(action) || Corners.FORWARD_WORD.equals(action);
        if (word) {
            CharSequence around = forward ? connection.getTextAfterCursor(256, 0)
                : connection.getTextBeforeCursor(256, 0);
            if (around != null && around.length() > 0) {
                int length = Deletion.wordLength(around, forward);
                connection.deleteSurroundingText(forward ? 0 : length, forward ? length : 0);
            } else {
                sendDownUpKeyEvents(forward ? KeyEvent.KEYCODE_FORWARD_DEL : KeyEvent.KEYCODE_DEL);
            }
            if (!forward) draft = draftBefore = "";
            return;
        }
        CharSequence around = forward ? connection.getTextAfterCursor(64, 0)
            : connection.getTextBeforeCursor(64, 0);
        int length = graphemeLength(around, forward);
        boolean removed = length > 0
            ? connection.deleteSurroundingText(forward ? 0 : length, forward ? length : 0)
            : connection.deleteSurroundingTextInCodePoints(forward ? 0 : 1, forward ? 1 : 0);
        if (!removed) {
            sendDownUpKeyEvents(forward ? KeyEvent.KEYCODE_FORWARD_DEL : KeyEvent.KEYCODE_DEL);
            if (!forward) draft = draftBefore = "";
        } else if (!forward) {
            if (!draft.isEmpty() && before.endsWith(draft))
                draft = draft.substring(0, Math.max(0, draft.length() - Math.max(1, length)));
            else draft = draftBefore = "";
        }
    }

    private static int graphemeLength(CharSequence text, boolean forward) {
        if (text == null || text.length() == 0) return 0;
        android.icu.text.BreakIterator iterator = android.icu.text.BreakIterator.getCharacterInstance();
        iterator.setText(text.toString());
        if (forward) return iterator.following(0);
        return text.length() - iterator.preceding(text.length());
    }

    @Override public void swipe(List<Predictor.Point> points, boolean upper) {
        if (privateField) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        String before = before();
        finalizeSwipe();
        finishDraft(before);
        String leading = rawPrefix(before).isEmpty() ? "" : " ";
        Usage.Context context = new Usage.Context(before + leading, codeField);
        Profile.State state = profile.state;
        List<String> candidates = Predictor.swipe(dictionaries(), state.dictionary, state.usage,
            context, points, state.recent / 100.0, System.currentTimeMillis());
        if (candidates.isEmpty()) return;
        if (upper) {
            for (int i = 0; i < candidates.size(); i++) candidates.set(i, uppercaseFirst(candidates.get(i)));
        }
        String word = candidates.get(0) + " ";
        if (connection.commitText(leading + word, 1)) {
            swipeContext = context;
            swipeCommitted = word;
            swipeAlternatives = candidates;
            refreshStrip();
        }
        scheduleSuggestions();
    }

    private void acceptSwipe(String selected) {
        if (swipeCommitted == null) return;
        String corrected = selected + " ";
        if (replace(swipeCommitted, corrected)) {
            Usage.Context learnedFrom = swipeContext;
            clearSwipe();
            learn(learnedFrom, selected);
            refreshSuggestions();
        }
    }

    private void accept(String selected) {
        String before = before();
        String raw = rawPrefix(before);
        String word = !raw.isEmpty() && Character.isUpperCase(raw.codePointAt(0))
            ? uppercaseFirst(selected) : selected;
        Usage.Context context = new Usage.Context(before.substring(0, before.length() - raw.length()), codeField);
        if (replace(raw, word + " ")) {
            clearSwipe();
            draft = draftBefore = "";
            learn(context, word);
            refreshSuggestions();
        }
    }

    private boolean replace(String oldText, String replacement) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || !before().endsWith(oldText)) return false;
        CharSequence selection = connection.getSelectedText(0);
        if (selection != null && selection.length() > 0) return false;
        connection.beginBatchEdit();
        try {
            boolean removed = oldText.isEmpty() || connection.deleteSurroundingText(oldText.length(), 0);
            if (!removed) return false;
            if (connection.commitText(replacement, 1)) return true;
            if (!oldText.isEmpty()) connection.commitText(oldText, 1);
            return false;
        } finally {
            connection.endBatchEdit();
        }
    }

    private void finalizeSwipe() {
        if (swipeCommitted == null) return;
        if (before().endsWith(swipeCommitted)) learn(swipeContext, swipeCommitted.trim());
        clearSwipe();
    }

    private void clearSwipe() {
        swipeCommitted = null;
        swipeAlternatives = Collections.emptyList();
        swipeContext = null;
    }

    private void finishDraft(String before) {
        if (!draft.isEmpty() && before.endsWith(draft)) {
            String word = draft.endsWith("'") ? draft.substring(0, draft.length() - 1) : draft;
            if (Usage.WORD.matcher(word).matches()) learn(new Usage.Context(draftBefore, codeField), word);
        }
        draft = draftBefore = "";
    }

    private void learn(Usage.Context context, String word) {
        if (!canLearn() || context == null) return;
        long now = System.currentTimeMillis();
        profile.state.usage.word(context, word, now);
        profile.state.usage.characters(context, word, now);
        profile.changed();
    }

    private boolean canLearn() { return !privateField && profile.state.learn; }

    private Usage.Context context() { return new Usage.Context(before(), !privateField && codeField); }

    private String before() {
        if (privateField) return "";
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return "";
        CharSequence text = connection.getTextBeforeCursor(144, 0);
        return text == null ? "" : text.toString();
    }

    private static String rawPrefix(String before) {
        java.util.regex.Matcher matcher = Usage.WORD.matcher(before);
        while (matcher.find()) if (matcher.end() == before.length()) return matcher.group();
        return "";
    }

    private static String uppercaseFirst(String word) {
        if (word.isEmpty()) return word;
        int end = word.offsetByCodePoints(0, 1);
        return word.substring(0, end).toUpperCase(Locale.ROOT) + word.substring(end);
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
