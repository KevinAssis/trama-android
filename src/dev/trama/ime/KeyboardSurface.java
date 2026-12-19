package dev.trama.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class KeyboardSurface extends View {
    static final String SHIFT = "@shift", SYMBOLS = "@symbols", DELETE = "@delete",
        ENTER = "@enter", LEFT = "@left", RIGHT = "@right", COPY = Corners.COPY,
        PASTE = Corners.PASTE, ALL = "@all", PREVIOUS = "@previous", NEXT = "@next", HUB = "@hub";

    interface Listener {
        void key(String value);
        default void shortcut(String value, int modifiers) { key(value); }
        void swipe(List<Predictor.Point> points, boolean uppercase);
        List<String> adaptive();
    }

    private static final class Key {
        final String value;
        final String label;
        final RectF box;
        final String[] corners;

        Key(String value, String label, RectF box, String[] corners) {
            this.value = value;
            this.label = label;
            this.box = box;
            this.corners = corners;
        }
    }

    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final List<Key> keys = new ArrayList<>();
    private final List<Key> choices = new ArrayList<>();
    private final List<Predictor.Point> glide = new ArrayList<>();
    private final List<Predictor.Point> trace = new ArrayList<>();
    private final TraceSelection<Key> selection = new TraceSelection<>();
    private final java.util.Map<Key, GestureLayout.Target> radialTargets = new java.util.LinkedHashMap<>();
    private final float density;
    private Profile.State config;
    private Palette palette;
    private Palette previewPalette;
    private int page;
    private boolean privateField;
    private int numberType;
    private int configuredMode = -1;
    private boolean shifted;
    private boolean automaticShift;
    private boolean automaticShiftDismissed;
    private int shortcutModifiers;
    private boolean functionPending;
    private String capitalizationContext;
    private boolean returnPending;
    private boolean caps;
    private long shiftTime = -1;
    private float rowHeight, typingHeight, bottomHeight;
    private float hubX, hubY, hubRadius;
    private int pageCapacity = 1;
    private int pointer = -1;
    private Key pressed, current, pending;
    private int corner = -1;
    private int deadAccent = -1;
    private static final int CORNER_ACTION = 0x01020000;
    private float x0, y0, x, y;
    private boolean dragged, rejected, edge, enteredHub, emitted, releaseEligible, deleteRepeated;
    private int radialStart = -1, radialSector = -1, radialTurns;
    private final AdaptiveStroke<Key> adaptiveStroke;
    private long sampleTime;
    private boolean centerSpaceArmed;
    private String longVariants;
    private List<String> adaptiveTokens;
    private int accessibilityFocus = View.NO_ID;
    private String repeatedKey;
    private final Runnable repeatDelete = new Runnable() {
        @Override public void run() {
            if (pointer < 0 || repeatedKey == null) return;
            String action = repeatedKey;
            trigger(action);
            deleteRepeated = true;
            postDelayed(this, Corners.ERASE_WORD.equals(action) || Corners.FORWARD_WORD.equals(action) ? 125 : 55);
        }
    };
    private final Runnable openVariants = () -> {
        if (pointer < 0 || pressed == null || dragged || pressed.value.length() != 1) return;
        longVariants = Layouts.VARIANTS.get(pressed.value.charAt(0));
        if (longVariants != null) {
            haptic();
            invalidate();
        }
    };

    KeyboardSurface(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        density = getResources().getDisplayMetrics().density;
        adaptiveStroke = new AdaptiveStroke<>(dp(3.2f), key -> !HUB.equals(key.value), this::emitFieldKey);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setFocusable(true);
    }

    void setEditor(boolean sensitive, int type) {
        privateField = sensitive;
        deadAccent = -1;
        int kind = type & InputType.TYPE_MASK_CLASS;
        numberType = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE
            || kind == InputType.TYPE_CLASS_DATETIME ? type : 0;
    }

    void configure(Profile.State newConfig, boolean resetPage) {
        config = newConfig;
        palette = previewPalette == null ? config.palette() : previewPalette;
        if (resetPage || configuredMode != newConfig.mode) {
            page = 0;
            deadAccent = -1;
        }
        configuredMode = newConfig.mode;
        accessibilityFocus = View.NO_ID;
        if (newConfig.mode == Layouts.ADAPTIVE) updateAdaptiveTokens();
        rebuild();
    }

    void resetShiftForInput() {
        shifted = caps = automaticShift = automaticShiftDismissed = false;
        shiftTime = -1;
        capitalizationContext = null;
        shortcutModifiers = 0;
        functionPending = false;
        deadAccent = -1;
    }

    void setAutomaticShift(boolean enabled, String context) {
        boolean wasUpper = uppercase();
        if (!java.util.Objects.equals(capitalizationContext, context)) automaticShiftDismissed = false;
        capitalizationContext = context;
        automaticShift = enabled;
        if (wasUpper != uppercase()) refreshCase();
    }

    private boolean uppercase() {
        return caps || shifted || (automaticShift && !automaticShiftDismissed);
    }

    private void refreshCase() {
        if (!gestureField() || pointer < 0) rebuild();
        else invalidate();
    }

    void setPreviewPalette(Palette override) {
        previewPalette = override;
        palette = override == null ? config.palette() : override;
        invalidate();
    }

    void refreshAdaptive() {
        if (config.mode == Layouts.ADAPTIVE && pointer < 0) refreshPositions();
    }

    private void refreshPositions() {
        updateAdaptiveTokens();
        rebuild();
        announceLayoutChanged();
    }

    private void updateAdaptiveTokens() {
        adaptiveTokens = new ArrayList<>(listener.adaptive());
        if (config.centerSpace) adaptiveTokens.remove(" ");
    }

    private void announceLayoutChanged() {
        if (!isShown() || getParent() == null) return;
        android.view.accessibility.AccessibilityManager manager = getContext()
            .getSystemService(android.view.accessibility.AccessibilityManager.class);
        if (!manager.isEnabled()) return;
        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        event.setContentChangeTypes(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE);
        event.setSource(this);
        event.setPackageName(getContext().getPackageName());
        getParent().requestSendAccessibilityEvent(this, event);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { rebuild(); }

    private void rebuild() {
        keys.clear();
        choices.clear();
        radialTargets.clear();
        if (config == null || getWidth() == 0 || getHeight() == 0) return;
        bottomHeight = Math.min(dp(config.heights().bottom), Math.max(1, getHeight() - 3));
        typingHeight = getHeight() - bottomHeight;
        rowHeight = typingHeight / 3f;
        if (numberType != 0) numberPad();
        else if (config.mode == Layouts.RADIAL) radial();
        else if (config.mode == Layouts.ADAPTIVE) adaptive();
        else grid();
        invalidate();
    }

    private void grid() {
        if (page != 0) {
            String[] rows = page == 1
                ? new String[]{"1234567890", "@#$%&*-+()", "!?\"'/:;_"}
                : new String[]{"[]{}<>€£ªº", "\\|^~=\u0060…•.,", "àâãáéêíóõúç"};
            for (int row = 0; row < rows.length; row++) {
                String values = rows[row];
                float width = getWidth() / (float) values.length();
                for (int i = 0; i < values.length(); i++)
                    add(String.valueOf(values.charAt(i)), String.valueOf(values.charAt(i)),
                        i * width, row * rowHeight, width, rowHeight, null);
            }
            bottom(new String[]{SYMBOLS, SHIFT, ",", " ", ".", DELETE, ENTER},
                new String[]{"ABC", page == 1 ? "≠" : "123", ",", "Espaço", ".", "⌫", "↵"},
                new float[]{1.4f, 1, .8f, 3.2f, .8f, 1.4f, 1.4f});
            return;
        }
        float width = getWidth() / 10f;
        int letter = 0;
        for (int row = 0; row < Layouts.ROWS.length; row++) {
            String values = Layouts.ROWS[row];
            float offset = row == 0 ? 0 : row == 1 ? .5f : 1.5f;
            for (int col = 0; col < values.length(); col++) {
                String value = String.valueOf(values.charAt(col));
                String label = uppercase() ? value.toUpperCase(Locale.ROOT) : value;
                float left = (col + offset) * width;
                if (config.mode == Layouts.FLICKS)
                    addCornerKey(Corners.LETTERS.charAt(letter), left, row * rowHeight, width, rowHeight);
                else add(value, label, left, row * rowHeight, width, rowHeight, null);
                letter++;
            }
        }
        add(SHIFT, caps ? "⇪" : "⇧", 0, 2 * rowHeight, 1.5f * width, rowHeight, null);
        addDelete(8.5f * width, 2 * rowHeight, 1.5f * width, rowHeight);
        bottom(new String[]{SYMBOLS, ",", " ", ".", ENTER},
            new String[]{"?123", ",", "Espaço", ".", "↵"}, new float[]{1.5f, 1, 5, 1, 1.5f});
    }

    private void addCornerKey(char base, float x, float y, float width, float height) {
        String value = Corners.binding(config.corners, base, 4);
        String label = value.equals(String.valueOf(base)) && uppercase()
            ? value.toUpperCase(Locale.ROOT) : Corners.label(value);
        add(value, label, x, y, width, height, cornerBindings(base));
    }

    private String[] cornerBindings(char base) {
        String[] bindings = new String[4];
        for (int slot = 0; slot < bindings.length; slot++) {
            String binding = Corners.binding(config.corners, base, slot);
            bindings[slot] = binding.isEmpty() ? null : binding;
        }
        return bindings;
    }

    private void addDelete(float x, float y, float width, float height) {
        boolean gestures = numberType == 0 && (config.mode == Layouts.FLICKS || config.editShortcuts);
        add(DELETE, "⌫", x, y, width, height, gestures ? cornerBindings(Corners.BACKSPACE) : null);
    }

    private void numberPad() {
        int kind = numberType & InputType.TYPE_MASK_CLASS;
        String extras = kind == InputType.TYPE_CLASS_PHONE ? "+*#"
            : kind == InputType.TYPE_CLASS_DATETIME ? "/:-" : "";
        if ((numberType & InputType.TYPE_NUMBER_FLAG_SIGNED) != 0 && kind == InputType.TYPE_CLASS_NUMBER)
            extras += "-+";
        if ((numberType & InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0 && kind == InputType.TYPE_CLASS_NUMBER)
            extras += ".,";
        float digitWidth = getWidth() / (extras.isEmpty() ? 3f : 4f);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                String value = String.valueOf(row * 3 + col + 1);
                add(value, value, digitWidth * col, rowHeight * row, digitWidth, rowHeight, null);
            }
            if (row < extras.length()) {
                String value = String.valueOf(extras.charAt(row));
                add(value, value, digitWidth * 3, rowHeight * row, digitWidth, rowHeight, null);
            }
        }
        if (extras.length() == 4) {
            String value = String.valueOf(extras.charAt(3));
            bottom(new String[]{DELETE, "0", ENTER, value}, new String[]{"⌫", "0", "↵", value},
                new float[]{1, 1, 1, 1});
        } else {
            bottom(new String[]{DELETE, "0", ENTER}, new String[]{"⌫", "0", "↵"},
                new float[]{1, 1, 1});
        }
    }

    private void radial() {
        setupHub();
        List<GestureLayout.Target> targets = GestureLayout.radial(getWidth(), typingHeight,
            hubRadius, dp(config.fontSize), dp(config.spacing), density);
        pageCapacity = Math.max(1, targets.size());
        int pages = Math.max(1, (Layouts.RADIAL_TOKENS.length() + pageCapacity - 1) / pageCapacity);
        page %= pages;
        for (int i = 0; i < targets.size() && page * pageCapacity + i < Layouts.RADIAL_TOKENS.length(); i++) {
            String value = Layouts.RADIAL_TOKENS.substring(page * pageCapacity + i, page * pageCapacity + i + 1);
            GestureLayout.Target target = targets.get(i);
            Key key = targetKey(value, target);
            choices.add(key);
            radialTargets.put(key, target);
        }
        bottom(new String[]{SYMBOLS, SHIFT, ",", " ", ".", DELETE, ENTER},
            new String[]{(page + 1) + "/" + pages, caps ? "⇪" : "⇧", ",", "Espaço", ".", "⌫", "↵"},
            new float[]{1.25f, 1, .8f, 3.6f, .8f, 1.25f, 1.3f});
    }

    private void setupHub() {
        hubX = getWidth() / 2f;
        hubY = rowHeight * 1.50f;
        hubRadius = Math.min(dp(19), rowHeight * .33f);
        add(HUB, "●", hubX - hubRadius, hubY - hubRadius, 2 * hubRadius, 2 * hubRadius, null);
    }

    private Key targetKey(String value, GestureLayout.Target target) {
        return new Key(value, " ".equals(value) ? "␣" : value,
            new RectF(target.x - target.width / 2, target.y - target.height / 2,
                target.x + target.width / 2, target.y + target.height / 2), null);
    }

    private void adaptive() {
        setupHub();
        float width = getWidth();
        float edgeWidth = Math.min(dp(31), width * .083f);
        add(PREVIOUS, "‹", 0, 0, edgeWidth, typingHeight, null);
        add(NEXT, "›", width - edgeWidth, 0, edgeWidth, typingHeight, null);
        List<GestureLayout.Target> slots = GestureLayout.floating(width, typingHeight,
            edgeWidth, hubRadius, dp(config.fontSize), dp(config.spacing), density);
        pageCapacity = Math.max(1, slots.size());
        int total = symbolPages() + (config.tools == 0 ? 1 : 0);
        page %= total;
        int start = page * pageCapacity;
        if (adaptiveTokens != null && page < symbolPages()) {
            for (int i = 0; i < slots.size() && start + i < adaptiveTokens.size(); i++)
                choices.add(targetKey(adaptiveTokens.get(start + i), slots.get(i)));
        } else if (config.tools == 0) {
            String[] actions = {PASTE, COPY, ALL, LEFT, RIGHT};
            String[] labels = {"", "", "Tudo", "←", "→"};
            for (int i = 0; i < actions.length; i++) {
                float cy = rowHeight * (.39f + i * .51f);
                float cx = i % 2 == 0 ? width * .28f : width * .72f;
                float halfWidth = dp(Corners.clipboard(actions[i]) ? 18 : 28);
                choices.add(new Key(actions[i], labels[i],
                    new RectF(cx - halfWidth, cy - dp(16), cx + halfWidth, cy + dp(16)), null));
            }
        }
        if (config.tools != 0) {
            String[] actions = config.tools == 1
                ? new String[]{PASTE, COPY, ALL, SHIFT, " ", LEFT, RIGHT, DELETE, ENTER}
                : new String[]{SHIFT, " ", LEFT, RIGHT, DELETE, ENTER, ALL, COPY, PASTE};
            String[] labels = config.tools == 1
                ? new String[]{"", "", "Tudo", "⇧", "␣", "←", "→", "⌫", "↵"}
                : new String[]{"⇧", "␣", "←", "→", "⌫", "↵", "Tudo", "", ""};
            float[] widths = config.tools == 1
                ? new float[]{.82f, .82f, 1.05f, .85f, 1.65f, .85f, .85f, 1.05f, 1.05f}
                : new float[]{.85f, 1.65f, .85f, .85f, 1.05f, 1.05f, 1.05f, .82f, .82f};
            bottom(actions, labels, widths);
        } else {
            bottom(new String[]{SHIFT, LEFT, " ", RIGHT, DELETE, ENTER},
                new String[]{caps ? "⇪" : "⇧", "←", "Espaço", "→", "⌫", "↵"},
                new float[]{1.15f, 1.1f, 4, 1.1f, 1.3f, 1.35f});
        }
    }

    private int symbolPages() {
        return adaptiveTokens == null ? 1 : (adaptiveTokens.size() + pageCapacity - 1) / pageCapacity;
    }

    private void bottom(String[] values, String[] labels, float[] widths) {
        float total = 0;
        for (float width : widths) total += width;
        float x = 0;
        for (int i = 0; i < values.length; i++) {
            float width = widths[i] * getWidth() / total;
            if (DELETE.equals(values[i])) addDelete(x, typingHeight, width, bottomHeight);
            else if (config.mode == Layouts.FLICKS && page == 0 && numberType == 0
                && (",".equals(values[i]) || ".".equals(values[i])))
                addCornerKey(values[i].charAt(0), x, typingHeight, width, bottomHeight);
            else add(values[i], labels[i], x, typingHeight, width, bottomHeight, null);
            x += width;
        }
    }

    private void add(String value, String label, float x, float y, float w, float h, String[] corners) {
        keys.add(new Key(value, label, new RectF(x, y, x + w, y + h), corners));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (palette == null) return;
        canvas.drawColor(palette.colors[0]);
        boolean radial = numberType == 0 && config.mode == Layouts.RADIAL;
        boolean floating = numberType == 0 && config.mode == Layouts.ADAPTIVE;
        if (radial || floating) {
            paint.setColor(palette.colors[6]);
            paint.setStrokeWidth(dp(Math.max(1, palette.stroke)));
            paint.setStyle(Paint.Style.STROKE);
            if (radial) {
                float inset = dp(11);
                canvas.drawLine(inset, inset, getWidth() - inset, typingHeight - inset, paint);
                canvas.drawLine(getWidth() - inset, inset, inset, typingHeight - inset, paint);
            } else {
                canvas.drawCircle(hubX, hubY, hubRadius + dp(3), paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
        for (Key key : keys) {
            boolean pressedKey = (key == pressed && (!dragged || corner >= 0))
                || modifierActive(key.value);
            drawKey(canvas, key, pressedKey, !pressedKey && key == current, false);
        }
        for (Key key : choices)
            drawKey(canvas, key, key == pressed && !dragged, key == pending || key == current, true);
        if (floating) {
            int total = symbolPages() + (config.tools == 0 ? 1 : 0);
            float indicatorY = hubY;
            if (config.centerSpace) {
                text(canvas, "␣", hubX, hubY - hubRadius * .41f, dp(15), palette.colors[5], true);
                indicatorY += hubRadius * .42f;
            }
            text(canvas, (page + 1) + "/" + total, hubX, indicatorY,
                dp(config.centerSpace ? 9 : 11), palette.colors[5], true);
        }
        if (config.trace && dragged && trace.size() > 1) drawTrace(canvas);
        if (longVariants != null) drawVariants(canvas);
    }

    private void drawKey(Canvas canvas, Key key, boolean selected, boolean hovered, boolean floating) {
        RectF box = new RectF(key.box);
        float gap = Math.min(dp(palette.gap) / 2f, Math.min(box.width(), box.height()) / 5f);
        box.inset(gap, gap);
        boolean hub = HUB.equals(key.value);
        float maxRadius = Math.min(box.width(), box.height()) / 2f;
        float radius = hub ? maxRadius : Math.min(maxRadius, dp(palette.radius));
        int background = selected ? 4 : hovered ? 10 : hub ? 12 : 1;
        int foreground = selected || hub ? 5 : hovered ? 11 : 2;
        paint.setColor(palette.colors[background]);
        canvas.drawRoundRect(box, radius, radius, paint);
        if (palette.stroke > 0 && !selected) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(palette.stroke * .65f));
            paint.setColor(palette.colors[6]);
            canvas.drawRoundRect(box, radius, radius, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        String label = key.label.replace('\n', ' ').replace('\r', ' ');
        if (floating && !key.value.startsWith("@") && uppercase()) label = label.toUpperCase(Locale.ROOT);
        if (hub && config.mode == Layouts.ADAPTIVE) label = "";
        float max = Math.min(dp(config.fontSize), box.height() * .75f);
        float size = fit(label, max, box.width() - dp(3));
        if (Corners.clipboard(key.value)) {
            paint.setColor(palette.colors[foreground]);
            ClipboardIcons.draw(canvas, paint, key.value, box.centerX(), box.centerY(), max);
        } else {
            text(canvas, label, box.centerX(), box.centerY(), size, palette.colors[foreground], true);
        }
        if (key.corners == null) return;
        float cornerSize = Math.min(dp(config.fontSize * .53f), box.height() * .25f);
        for (int i = 0; i < 4; i++) {
            if (key.corners[i] == null) continue;
            String binding = key.corners[i];
            int hintColor = palette.colors[selected ? 5 : hovered ? 11 : 3];
            if (Corners.clipboard(binding)) {
                float offset = cornerSize * .65f + dp(2);
                paint.setColor(hintColor);
                ClipboardIcons.draw(canvas, paint, binding, i % 2 == 0 ? box.left + offset : box.right - offset,
                    i < 2 ? box.top + offset : box.bottom - offset, cornerSize * 1.22f);
                continue;
            }
            String hint = Corners.label(binding);
            if (hint.trim().isEmpty()) hint = "·";
            float hintSize = fit(hint, cornerSize, box.width() * .46f);
            paint.setTextSize(hintSize);
            float offset = Math.max(dp(3), paint.measureText(hint) / 2 + dp(2));
            float cx = i % 2 == 0 ? box.left + offset : box.right - offset;
            float cy = i < 2 ? box.top + cornerSize * .65f : box.bottom - cornerSize * .65f;
            text(canvas, hint, cx, cy, hintSize, modifierActive(binding) ? palette.colors[4] : hintColor,
                (pressed == key && corner == i) || modifierActive(binding)
                    || (deadAccent >= 0 && Corners.accent(binding) == deadAccent));
        }
    }

    private float fit(String label, float max, float width) {
        paint.setTextSize(max);
        float measured = paint.measureText(label);
        return measured <= width ? max : Math.max(dp(4), max * width / measured);
    }

    private void text(Canvas canvas, String label, float x, float y, float size, int color, boolean bold) {
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT);
        canvas.drawText(label, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private void drawTrace(Canvas canvas) {
        path.reset();
        for (int i = 0; i < trace.size(); i++) {
            Predictor.Point point = trace.get(i);
            if (i == 0) path.moveTo((float) point.x, (float) point.y);
            else path.lineTo((float) point.x, (float) point.y);
        }
        paint.setColor(palette.colors[7]);
        paint.setAlpha(Math.round(paint.getAlpha() * .78f));
        paint.setStrokeWidth(dp(3));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
    }

    private void drawVariants(Canvas canvas) {
        for (int i = 0; i < longVariants.length(); i++) {
            float width = dp(36);
            float left = variantStart() + i * width;
            String value = String.valueOf(longVariants.charAt(i));
            if (uppercase()) value = value.toUpperCase(Locale.ROOT);
            float cy = Math.max(rowHeight * .40f, pressed.box.top - rowHeight * .34f);
            drawKey(canvas, new Key(value, value, new RectF(left, cy - dp(17), left + width, cy + dp(17)),
                null), i == variantIndex(), false, false);
        }
    }

    private float variantStart() {
        float width = dp(36);
        return Math.max(0, Math.min(getWidth() - longVariants.length() * width,
            x0 - width / 2));
    }

    private int variantIndex() {
        return Math.max(0, Math.min(longVariants.length() - 1, (int) ((x - variantStart()) / dp(36))));
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            stopGesture();
            pointer = event.getPointerId(0);
            x0 = x = event.getX();
            y0 = y = event.getY();
            pressed = current = hit(x, y);
            enteredHub = pressed == null || HUB.equals(pressed.value) || choices.contains(pressed);
            sampleTime = event.getEventTime();
            centerSpaceArmed = pressed == null || !HUB.equals(pressed.value);
            if (adaptiveField()) {
                Key target = choices.contains(pressed) ? pressed : null;
                adaptiveStroke.begin(target, x, y, targetDistance(target), sampleTime);
            } else if (gestureField() && choices.contains(pressed)) {
                pending = selection.update(pressed, (float) Math.hypot(x - hubX, y - hubY), true, dp(4));
            }
            if (config.trace) trace.add(new Predictor.Point(x, y));
            armRepeat(pressed == null ? null : pressed.value);
            if (config.mode <= Layouts.FLICKS && pressed != null && pressed.value.length() == 1)
                postDelayed(openVariants, ViewConfiguration.getLongPressTimeout());
            if (canGlide()) addGlide(x, y);
            invalidate();
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            stopGesture();
            return true;
        }
        int index = event.findPointerIndex(pointer);
        if (index < 0) return true;
        if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < event.getHistorySize(); i++)
                sample(event.getHistoricalX(index, i), event.getHistoricalY(index, i), event.getHistoricalEventTime(i));
            sample(event.getX(index), event.getY(index), event.getEventTime());
            invalidate();
        } else if (action == MotionEvent.ACTION_UP
            || (action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == index)) {
            sample(event.getX(index), event.getY(index), event.getEventTime());
            release();
            performClick();
            boolean returnNow = returnPending;
            stopGesture();
            if (returnNow) returnToMainPage();
            if (config.mode == Layouts.ADAPTIVE) refreshAdaptive();
            else rebuild();
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    private void sample(float newX, float newY, long time) {
        if (config.trace && trace.size() < 1_200) trace.add(new Predictor.Point(newX, newY));
        if (!gestureField()) {
            move(newX, newY, true, time);
        } else {
            float fromX = x;
            float fromY = y;
            long fromTime = sampleTime;
            int steps = Math.min(48, Math.max(1, (int) Math.ceil(Math.hypot(newX - x, newY - y) / dp(5))));
            for (int i = 1; i <= steps; i++)
                move(fromX + (newX - fromX) * i / steps, fromY + (newY - fromY) * i / steps,
                    i == steps, fromTime + (time - fromTime) * i / steps);
        }
        sampleTime = time;
    }

    private boolean adaptiveField() { return numberType == 0 && config.mode == Layouts.ADAPTIVE; }

    private boolean gestureField() {
        return numberType == 0 && (config.mode == Layouts.ADAPTIVE || config.mode == Layouts.RADIAL);
    }

    private void move(float newX, float newY, boolean sampled, long time) {
        x = newX;
        y = newY;
        float dx = x - x0;
        float dy = y - y0;
        float movement = (float) Math.hypot(dx, dy);
        if (movement >= dp(9)) dragged = true;
        if (longVariants != null) return;
        current = hit(x, y);
        if (gestureField() && (pressed == null || !DELETE.equals(pressed.value))) {
            if (adaptiveField()) moveAdaptive(sampled, time);
            else moveRadial();
            return;
        }
        if (canGlide() && movement > dp(8)) addGlide(x, y);
        if (pressed == null || pressed.corners == null) {
            if (dragged && pressed != null && !pressed.box.contains(x, y)) armRepeat(null);
            return;
        }
        float threshold = dp(9 + config.flick * .19f);
        boolean diagonal = Math.abs(dx) > threshold * .47f && Math.abs(dy) > threshold * .47f;
        boolean balanced = Math.min(Math.abs(dx), Math.abs(dy)) > .32f * Math.max(Math.abs(dx), Math.abs(dy));
        if (movement >= threshold && diagonal && balanced) {
            corner = (dy > 0 ? 2 : 0) + (dx > 0 ? 1 : 0);
            rejected = pressed.corners[corner] == null;
            armRepeat(pressed.corners[corner]);
        } else {
            corner = -1;
            rejected = movement > threshold && !pressed.box.contains(x, y);
            armRepeat(!dragged || pressed.box.contains(x, y) ? pressed.value : null);
        }
    }

    private void armRepeat(String value) {
        String action = value != null && (DELETE.equals(value) || Corners.actionIndex(value) >= 0) ? value : null;
        if (java.util.Objects.equals(action, repeatedKey)) return;
        removeCallbacks(repeatDelete);
        repeatedKey = action;
        if (action != null) postDelayed(repeatDelete, 390);
    }

    private boolean fieldDragAllowed() {
        return dragged && (enteredHub || edge || (pressed != null
            && (PREVIOUS.equals(pressed.value) || NEXT.equals(pressed.value))));
    }

    private void moveAdaptive(boolean sampled, long time) {
        if (!fieldDragAllowed()) return;
        boolean atEdge = (x < keys.get(1).box.right || x > keys.get(2).box.left)
            && y >= 0 && y < typingHeight;
        if (atEdge) {
            if (!edge) {
                adaptiveStroke.edge(x, y);
                switchPage(x < getWidth() / 2f ? PREVIOUS : NEXT);
                pending = null;
                enteredHub = true;
                edge = true;
                haptic();
            }
            return;
        }
        edge = false;
        boolean atCenter = current != null && HUB.equals(current.value)
            && Math.hypot(x - hubX, y - hubY) <= hubRadius;
        if (!atCenter) centerSpaceArmed = true;
        Key target = choices.contains(current) || (atCenter && config.centerSpace && centerSpaceArmed)
            ? current : null;
        adaptiveStroke.update(target, x, y, targetDistance(target), time, sampled);
        pending = adaptiveStroke.highlight();
    }

    private void moveRadial() {
        if (!fieldDragAllowed()) return;
        float radius = (float) Math.hypot(x - hubX, y - hubY);
        if (radius <= hubRadius * .89f) {
            commitRadial();
            enteredHub = true;
            return;
        }
        Key target = choices.contains(current) ? current : null;
        Key selected = selection.update(target, radius, targetDistance(target) <= .65f, dp(4));
        Key loop = radialLoop(radius);
        pending = loop == null ? selected : loop;
    }

    private float targetDistance(Key target) {
        if (target == null) return Float.POSITIVE_INFINITY;
        float dx = (x - target.box.centerX()) / (target.box.width() * .5f);
        float dy = (y - target.box.centerY()) / (target.box.height() * .5f);
        return dx * dx + dy * dy;
    }

    private Key radialLoop(float radius) {
        if (radius < hubRadius + dp(13) || y >= typingHeight) return loopKey();
        double angle = Math.atan2((y - hubY) * getWidth() / (typingHeight), x - hubX);
        int sector = ((int) Math.round((angle + Math.PI / 2) / (Math.PI / 2)) + 4) % 4;
        if (radialStart < 0) {
            radialStart = radialSector = sector;
        } else if (sector != radialSector) {
            double center = (sector - 1) * Math.PI / 2;
            double distance = Math.abs(Math.atan2(Math.sin(angle - center), Math.cos(angle - center)));
            int diff = (sector - radialSector + 4) % 4;
            if (distance < .61 && diff != 2) {
                radialTurns += diff == 1 ? 1 : -1;
                radialSector = sector;
            }
        }
        return loopKey();
    }

    private Key loopKey() {
        if (radialTurns == 0) return null;
        int lane = ((radialStart + (radialTurns > 0 ? 0 : 3)) % 4) * 2 + (radialTurns > 0 ? 0 : 1);
        int rank = Math.abs(radialTurns) - 1;
        Key deepest = null;
        for (var entry : radialTargets.entrySet()) {
            GestureLayout.Target slot = entry.getValue();
            if (slot.lane != lane || slot.rank > rank) continue;
            deepest = entry.getKey();
        }
        return deepest;
    }

    private void emitFieldKey(Key key) {
        String value = HUB.equals(key.value) ? " " : key.value;
        trigger(value);
        emitted = true;
        releaseEligible = (value.length() == 1 || !value.startsWith("@")) && !" ".equals(value);
    }

    private void commitRadial() {
        if (pending != null) emitFieldKey(pending);
        pending = null;
        selection.reset();
        radialStart = radialSector = -1;
        radialTurns = 0;
    }

    private void release() {
        if (longVariants != null) {
            trigger(String.valueOf(longVariants.charAt(variantIndex())));
            return;
        }
        if (gestureField() && (pressed == null || !DELETE.equals(pressed.value))) {
            if (dragged && !edge) {
                if (adaptiveField()) adaptiveStroke.lift(x, y);
                else commitRadial();
            }
            else if (!dragged && pressed != null && !deleteRepeated) {
                if (HUB.equals(pressed.value)) {
                    if (config.mode == Layouts.RADIAL || config.centerSpace) trigger(" ");
                } else {
                    trigger(pressed.value);
                }
            }
            if (config.mode == Layouts.ADAPTIVE && emitted && releaseEligible && config.releaseSpace)
                trigger(" ");
            return;
        }
        if (pressed == null || rejected || deleteRepeated) return;
        if (corner >= 0 && pressed.corners != null) {
            trigger(pressed.corners[corner]);
        } else if (canGlide() && glide.size() >= 4 && dragged &&
                   Math.hypot(x - x0, y - y0) >= dp(23) && distinctGlide()) {
            boolean upper = uppercase();
            consumeShift();
            listener.swipe(new ArrayList<>(glide), upper);
            rebuild();
        } else if (!dragged || current == pressed) {
            trigger(pressed.value);
        }
    }

    private boolean canGlide() {
        return !privateField && config.mode == Layouts.QWERTY && config.swipe && page == 0
            && pressed != null && pressed.value.length() == 1
            && pressed.value.charAt(0) >= 'a' && pressed.value.charAt(0) <= 'z';
    }

    private boolean distinctGlide() {
        char first = Predictor.nearest(glide.get(0));
        for (Predictor.Point point : glide) if (Predictor.nearest(point) != first) return true;
        return false;
    }

    private void addGlide(float px, float py) {
        if (py < 0 || py >= typingHeight || glide.size() >= 240) return;
        Predictor.Point point = new Predictor.Point(px / (getWidth() / 10f), py / rowHeight);
        if (glide.isEmpty() || glide.get(glide.size() - 1).distance(point) >= .12) glide.add(point);
    }

    private static int modifier(CornerAction action) {
        if (action == CornerAction.CTRL) return KeyEvent.META_CTRL_ON;
        if (action == CornerAction.ALT) return KeyEvent.META_ALT_ON;
        if (action == CornerAction.META) return KeyEvent.META_META_ON;
        return 0;
    }

    private boolean modifierActive(String value) {
        CornerAction action = CornerAction.find(value);
        if (action == CornerAction.SHIFT) return (page == 0 || config.mode > Layouts.FLICKS) && uppercase();
        return action == CornerAction.FN ? functionPending : (shortcutModifiers & modifier(action)) != 0;
    }

    private void sendShortcut(String value) {
        int modifiers = shortcutModifiers | (shifted ? KeyEvent.META_SHIFT_ON : 0);
        shortcutModifiers = 0;
        functionPending = false;
        shifted = false;
        shiftTime = -1;
        listener.shortcut(value, modifiers);
        refreshCase();
    }

    private void trigger(String value) {
        if (value == null || value.isEmpty() || HUB.equals(value)) return;
        CornerAction shortcut = CornerAction.find(value);
        int mod = modifier(shortcut);
        if (mod != 0 || shortcut == CornerAction.FN) {
            if (mod != 0) shortcutModifiers ^= mod;
            else functionPending = !functionPending;
            invalidate();
            haptic();
            return;
        }
        if (shortcut != null && shortcut.androidKey != null) {
            sendShortcut(value);
            haptic();
            return;
        }
        int accent = Corners.accent(value);
        if (accent >= 0) {
            if (deadAccent == accent) {
                deadAccent = -1;
                sendText(Corners.applyAccent(accent, " "), false, false);
            } else deadAccent = accent;
            invalidate();
            haptic();
            return;
        }
        if (deadAccent >= 0 && !SHIFT.equals(value)) {
            int mark = deadAccent;
            deadAccent = -1;
            invalidate();
            if (DELETE.equals(value)) return;
            if (!value.startsWith(Corners.LITERAL) && !(value.startsWith("@") && value.length() > 1)) {
                boolean upper = uppercase();
                String composed = Corners.applyAccent(mark, upper ? value.toUpperCase(Locale.ROOT) : value);
                sendText(Corners.LITERAL + composed, Character.isLetter(value.codePointAt(0)), false);
                haptic();
                return;
            }
        }
        if (SHIFT.equals(value)) {
            if (page != 0 && config.mode <= Layouts.FLICKS) {
                page = page == 1 ? 2 : 1;
            } else {
                long now = android.os.SystemClock.uptimeMillis();
                if (caps) {
                    caps = shifted = false;
                    automaticShiftDismissed = automaticShift;
                    shiftTime = -1;
                } else if (shiftTime >= 0 && now - shiftTime < 350) {
                    caps = true;
                    shifted = false;
                    shiftTime = -1;
                } else {
                    boolean upper = uppercase();
                    shifted = !upper;
                    automaticShiftDismissed = upper && automaticShift;
                    shiftTime = now;
                }
            }
            rebuild();
        } else if (SYMBOLS.equals(value)) {
            int radialPages = Math.max(1, (Layouts.RADIAL_TOKENS.length() + pageCapacity - 1) / pageCapacity);
            page = config.mode == Layouts.RADIAL ? (page + 1) % radialPages : page == 0 ? 1 : 0;
            rebuild();
            announceLayoutChanged();
        } else if (PREVIOUS.equals(value) || NEXT.equals(value)) {
            switchPage(value);
        } else {
            boolean letter = value.codePointCount(0, value.length()) == 1
                && Character.isLetter(value.codePointAt(0));
            if (value.startsWith("@") && value.length() > 1) {
                listener.key(value);
            } else {
                String literal = value.startsWith(Corners.LITERAL) ? value.substring(Corners.LITERAL.length()) : value;
                CornerAction function = functionPending ? CornerAction.functionFor(literal) : null;
                functionPending = false;
                if (function != null || shortcutModifiers != 0)
                    sendShortcut(function == null ? literal : function.value);
                else sendText(value, letter, letter);
            }
        }
        haptic();
    }

    private void consumeShift() {
        shifted = automaticShift = automaticShiftDismissed = false;
        shiftTime = -1;
    }

    private void sendText(String value, boolean consumeCase, boolean applyCase) {
        String text = applyCase && uppercase() ? value.toUpperCase(Locale.ROOT) : value;
        if (consumeCase) consumeShift();
        else shiftTime = -1;
        listener.key(text);
        if (config.returnToMain && page != 0) {
            if (pointer < 0) returnToMainPage();
            else returnPending = true;
        }
        if (consumeCase) refreshCase();
    }

    private void returnToMainPage() {
        if (page == 0) return;
        page = 0;
        rebuild();
        announceLayoutChanged();
    }

    private void switchPage(String value) {
        int pages = symbolPages() + (config.tools == 0 ? 1 : 0);
        page = (page + pages + (NEXT.equals(value) ? 1 : -1)) % pages;
        rebuild();
        announceLayoutChanged();
    }

    private Key hit(float x, float y) {
        for (Key key : keys) if (key.box.contains(x, y)) return key;
        Key nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (Key key : choices) {
            if (!key.box.contains(x, y)) continue;
            double offset = Math.hypot(x - key.box.centerX(), y - key.box.centerY());
            if (offset < distance) {
                nearest = key;
                distance = offset;
            }
        }
        return nearest;
    }

    private void haptic() {
        if (config.haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void stopGesture() {
        removeCallbacks(openVariants);
        armRepeat(null);
        pointer = -1;
        pressed = current = pending = null;
        dragged = rejected = edge = enteredHub = emitted = releaseEligible = deleteRepeated = false;
        corner = radialStart = radialSector = -1;
        radialTurns = 0;
        selection.reset();
        adaptiveStroke.reset();
        centerSpaceArmed = returnPending = false;
        longVariants = null;
        glide.clear();
        trace.clear();
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        stopGesture();
        super.onDetachedFromWindow();
    }

    @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        return new AccessibilityNodeProvider() {
            @Override public AccessibilityNodeInfo createAccessibilityNodeInfo(int id) {
                if (id == View.NO_ID) {
                    AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain(KeyboardSurface.this);
                    onInitializeAccessibilityNodeInfo(info);
                    for (int i = 0; i < keys.size() + choices.size(); i++) info.addChild(KeyboardSurface.this, i);
                    return info;
                }
                Key key = virtualKey(id);
                if (key == null) return null;
                AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain(KeyboardSurface.this, id);
                info.setPackageName(getContext().getPackageName());
                info.setClassName("android.widget.Button");
                info.setSource(KeyboardSurface.this, id);
                info.setParent(KeyboardSurface.this);
                info.setContentDescription(spoken(key));
                info.setEnabled(true);
                boolean clickable = canClick(key);
                info.setClickable(clickable);
                info.setFocusable(true);
                info.setVisibleToUser(isShown());
                info.setAccessibilityFocused(accessibilityFocus == id);
                Rect bounds = new Rect();
                key.box.roundOut(bounds);
                info.setBoundsInParent(bounds);
                int[] screen = new int[2];
                getLocationOnScreen(screen);
                RectF scaled = new RectF(bounds);
                scaled.left *= getScaleX();
                scaled.right *= getScaleX();
                scaled.top *= getScaleY();
                scaled.bottom *= getScaleY();
                scaled.offset(screen[0], screen[1]);
                scaled.roundOut(bounds);
                info.setBoundsInScreen(bounds);
                if (clickable) info.addAction(AccessibilityNodeInfo.ACTION_CLICK);
                if (key.corners != null) {
                    for (int slot = 0; slot < key.corners.length; slot++) {
                        if (key.corners[slot] != null) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            CORNER_ACTION + slot, Corners.description(key.corners[slot])));
                    }
                }
                info.addAction(accessibilityFocus == id
                    ? AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                    : AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
                return info;
            }

            @Override public boolean performAction(int id, int action, Bundle args) {
                Key key = virtualKey(id);
                if (key == null) return false;
                int slot = action - CORNER_ACTION;
                if (key.corners != null && slot >= 0 && slot < key.corners.length && key.corners[slot] != null) {
                    trigger(key.corners[slot]);
                    refreshAdaptive();
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                    if (!canClick(key)) return false;
                    if (HUB.equals(key.value)) trigger(" ");
                    else trigger(key.value);
                    refreshAdaptive();
                    return true;
                }
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS
                    || action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) {
                    boolean focus = action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS;
                    accessibilityFocus = focus ? id : View.NO_ID;
                    AccessibilityEvent event = AccessibilityEvent.obtain(focus
                        ? AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
                        : AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);
                    event.setContentDescription(spoken(key));
                    event.setClassName("android.widget.Button");
                    event.setPackageName(getContext().getPackageName());
                    event.setSource(KeyboardSurface.this, id);
                    if (getParent() != null) getParent().requestSendAccessibilityEvent(KeyboardSurface.this, event);
                    return true;
                }
                return false;
            }
        };
    }

    private Key virtualKey(int id) {
        if (id >= 0 && id < keys.size()) return keys.get(id);
        int choice = id - keys.size();
        return choice >= 0 && choice < choices.size() ? choices.get(choice) : null;
    }

    private boolean canClick(Key key) {
        return !HUB.equals(key.value) || !adaptiveField() || config.centerSpace;
    }

    private String spoken(Key key) {
        switch (key.value) {
            case SHIFT: return "Maiúsculas";
            case DELETE: return "Apagar";
            case ENTER: return "Enter";
            case LEFT: return "Cursor para a esquerda";
            case RIGHT: return "Cursor para a direita";
            case HUB: return adaptiveField() && config.centerSpace ? "Espaço no centro" : "Centro";
            case NEXT: return "Próxima página";
            case PREVIOUS: return "Página anterior";
            case " ": return "Espaço";
            default:
                return Corners.actionIndex(key.value) >= 0 || CornerAction.find(key.value) != null
                    || Corners.clipboard(key.value) ? Corners.description(key.value) : key.label;
        }
    }

    private float dp(float value) { return value * density; }
}
