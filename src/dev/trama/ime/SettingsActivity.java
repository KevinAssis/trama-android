package dev.trama.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.IntConsumer;

public final class SettingsActivity extends Activity {
    private static final int EXPORT = 201, IMPORT = 202;
    private static final int INK = 0xff172f29, MUTED = 0xff49635b, BACKGROUND = 0xfff3f6f1;
    private Profile profile;
    private int shownMode = -1;
    private ReleaseUpdates updates;
    private LinearLayout updateNotice;
    private TextView updateLabel;
    private final Runnable updateListener = this::refreshUpdateNotice;
    private LinearLayout layout, card;
    private TextView activation;
    private ScrollView scroll;
    private KeyboardSurface preview;
    private FrameLayout previewFrame;
    private LinearLayout previewModes, previewSuggestions;
    private TextView previewText;
    private final StringBuilder sampleText = new StringBuilder();
    private int sampleCursor;
    private boolean sampleSelected;
    private String sampleClipboard = "";


    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        profile = Profile.get(this);
        updates = ReleaseUpdates.get(this);
        render();
    }

    @Override protected void onStart() {
        super.onStart();
        updates.observe(updateListener);
        refreshUpdateNotice();
        updates.check();
    }

    @Override protected void onStop() {
        updates.removeObserver(updateListener);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        if (shownMode != profile.state.mode) render();
        updateActivation();
        refreshPreview(false);
    }

    @Override protected void onPause() {
        profile.flush();
        super.onPause();
    }

    private void render() {
        int position = scroll == null ? 0 : scroll.getScrollY();
        Profile.State state = profile.state;
        shownMode = state.mode;
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(BACKGROUND);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        screen.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return insets;
        });
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(16), dp(16), dp(28));
        scroll.addView(layout);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        screen.addView(previewPanel());
        setContentView(screen);
        refreshPreview(true);

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(20), dp(18), dp(20), dp(19));
        hero.setBackground(background(0xff183d37, 22));
        layout.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        TextView title = text("Trama", 34, 0xffeffaf1, true);
        hero.addView(title);
        activation = text("", 14, 0xffb8e3cb, false);
        hero.addView(activation);
        updateActivation();
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(10), 0, 0);
        hero.addView(actions);
        heroButton(actions, "Ativar teclado", () ->
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        heroButton(actions, "Selecionar Trama", () -> getSystemService(InputMethodManager.class)
            .showInputMethodPicker());

        addUpdateNotice();
        section("Digitação");
        selector("Modo inicial", new String[]{"QWERTY", "Cantos", "Radial", "Adaptativo"},
            state.mode, value -> { state.mode = value; refreshPreview(true); });
        KeyboardDimensions.Heights heights = state.heights();
        info("Alturas de " + (state.mode == Layouts.ADAPTIVE ? "Adaptativo" : Layouts.MODES[state.mode])
            + ". Use os botões da prévia para ajustar outro modo.");
        slider("Altura da área de digitação", KeyboardDimensions.MIN_TYPING, KeyboardDimensions.MAX_TYPING,
            heights.typing, " dp", value -> heights.typing = value);
        slider("Altura da fileira inferior", KeyboardDimensions.MIN_BOTTOM, KeyboardDimensions.MAX_BOTTOM,
            heights.bottom, " dp", value -> heights.bottom = value);
        slider("Altura das sugestões", KeyboardDimensions.MIN_BAR, KeyboardDimensions.MAX_BAR,
            heights.suggestions, " dp", value -> heights.suggestions = value);
        slider("Altura da barra de modos", KeyboardDimensions.MIN_BAR, KeyboardDimensions.MAX_BAR,
            heights.modes, " dp", value -> heights.modes = value);
        slider("Tamanho dos caracteres", 11, 32, state.fontSize, " dp", value -> state.fontSize = value);
        slider("Afastamento no Radial e Adaptativo", 0, 22, state.spacing, " dp", value -> state.spacing = value);
        toggle("Mostrar trilha dos gestos", state.trace, value -> state.trace = value);
        toggle("Diagonais do ⌫ nos outros modos", state.editShortcuts, value -> state.editShortcuts = value);
        action("Configurar teclas e diagonais do modo Cantos", this::editCorners);
        selector("Dicionários ativos", new String[]{"Português + English", "Português brasileiro", "English (US)"},
            state.language, value -> state.language = value);
        toggle("Maiúscula automática no início de frase", state.autoCaps, value -> state.autoCaps = value);
        toggle("Voltar à página principal depois de digitar", state.returnToMain, value -> state.returnToMain = value);
        toggle("Swipe no QWERTY", state.swipe, value -> state.swipe = value);
        toggle("Vibração ao digitar", state.haptics, value -> state.haptics = value);
        slider("Distância do deslize nos cantos", 10, 90, state.flick, "", value -> state.flick = value);
        action("Testar o teclado Android em um campo de texto", this::realKeyboardTest);

        section("Aprendizado");
        toggle("Aprender com a digitação", state.learn, value -> state.learn = value);
        slider("Peso do uso recente", 0, 100, state.recent, "%", value -> state.recent = value);
        info("Valores baixos favorecem contagens acumuladas. Valores altos favorecem especialmente o último minuto e a última hora.");
        slider("Mobilidade do modo adaptativo", 0, 100, state.adaptive, "%", value -> state.adaptive = value);
        info("Valores baixos preservam as posições iniciais por mais tempo. Símbolos, auxiliares de edição e letras continuam disponíveis nas páginas laterais.");
        selector("Espaço no Adaptativo", new String[]{"Alvo flutuante", "Círculo central"},
            state.centerSpace ? 1 : 0, value -> state.centerSpace = value == 1);
        toggle("Inserir espaço ao soltar no modo adaptativo", state.releaseSpace, value -> state.releaseSpace = value);
        selector("Atalhos do modo adaptativo", new String[]{"Página de ferramentas", "Fixos na esquerda", "Fixos na direita"},
            state.tools, value -> state.tools = value);

        section("Dicionário pessoal");
        info(state.dictionary.size() + (state.dictionary.size() == 1 ? " palavra salva" : " palavras salvas"));
        action("Adicionar ou remover palavras", () -> editDictionary(""));
        section("Aparência");
        ArrayList<String> names = new ArrayList<>(Palette.BUILT_IN.keySet());
        names.addAll(state.themes.keySet());
        selector("Tema", names.toArray(new String[0]), Math.max(0, names.indexOf(state.theme)),
            value -> state.theme = names.get(value));
        action("Criar tema a partir do atual", () -> editTheme(null));
        if (state.themes.containsKey(state.theme)) action("Editar tema pessoal", () -> editTheme(state.theme));
        section("Gestos");
        info("No ⌫, deslize ↙ para apagar a palavra anterior, ↗ para apagar à frente e ↘ para apagar a próxima palavra.");
        info("Radial mostra as letras ao redor das quatro linhas. Arraste do centro até uma letra e volte ou solte. Também é possível girar em torno do centro e voltar para selecionar pelas linhas.");
        info("No Adaptativo, arraste de uma letra para outra ou volte ao centro entre elas. Passe pelo meio das letras e use as setas laterais para trocar de página sem soltar. O centro pode ser usado para o espaço ou apenas mostrar a página.");
        info("Para salvar uma palavra durante a digitação, segure a sugestão que reproduz o que você digitou.");
        section("Backup");
        info("O arquivo leva o dicionário pessoal, o aprendizado, os temas e os ajustes. Escolha uma pasta no seletor do Android.");
        action("Exportar backup", this::exportBackup);
        action("Restaurar backup", this::importBackup);
        TextView footer = text("Trama 0.4.0  ·  PT-BR e EN-US  ·  Digitação offline", 13, MUTED, false);
        footer.setPadding(dp(4), dp(14), 0, 0);
        layout.addView(footer);
        if (position > 0) scroll.post(() -> scroll.scrollTo(0, position));
    }

    private void addUpdateNotice() {
        updateNotice = new LinearLayout(this);
        updateNotice.setGravity(Gravity.CENTER_VERTICAL);
        updateNotice.setPadding(dp(14), dp(4), dp(8), dp(4));
        updateNotice.setBackground(background(0xffdcefe4, 14));
        updateLabel = text("", 15, INK, true);
        updateNotice.addView(updateLabel, new LinearLayout.LayoutParams(0, -2, 1));
        updateNotice.addView(button("Baixar APK", () -> {
            UpdateRelease release = updates.available();
            if (release != null) ReleaseUpdates.openDownload(this, release);
        }));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        layout.addView(updateNotice, params);
        refreshUpdateNotice();
    }

    private void refreshUpdateNotice() {
        if (updateNotice == null) return;
        UpdateRelease release = updates.available();
        if (release != null) updateLabel.setText("Trama " + release.version + " disponível");
        updateNotice.setVisibility(release == null ? View.GONE : View.VISIBLE);
    }

    private View previewPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        previewSuggestions = new LinearLayout(this);
        previewSuggestions.setGravity(Gravity.CENTER_VERTICAL);
        previewSuggestions.setPadding(dp(12), 0, dp(5), 0);
        previewText = text("", 15, INK, false);
        previewText.setSingleLine(true);
        previewText.setIncludeFontPadding(false);
        previewText.setGravity(Gravity.CENTER_VERTICAL);
        previewText.setEllipsize(android.text.TextUtils.TruncateAt.START);
        previewSuggestions.addView(previewText, new LinearLayout.LayoutParams(0, -1, 1));
        Button clear = button("Limpar", () -> {
            sampleText.setLength(0);
            sampleCursor = 0;
            sampleSelected = false;
            updatePreviewText();
            updatePreviewShift();
            preview.refreshAdaptive();
        });
        clear.setTextSize(12);
        clear.setPadding(dp(8), 0, dp(8), 0);
        clear.setMinimumHeight(0);
        clear.setMinHeight(0);
        previewSuggestions.addView(clear, new LinearLayout.LayoutParams(-2, -1));
        previewModes = new LinearLayout(this);
        panel.addView(previewModes, new LinearLayout.LayoutParams(-1, -2));
        panel.addView(previewSuggestions, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < Layouts.MODES.length; i++) {
            int mode = i;
            Button button = button(Layouts.MODES[i], () -> {
                profile.state.mode = mode;
                profile.visualChange();
                render();
            });
            button.setGravity(Gravity.CENTER);
            button.setPadding(0, 0, 0, 0);
            button.setTextSize(12);
            button.setMinimumHeight(0);
            button.setMinHeight(0);
            if (mode == profile.state.mode)
                button.setBackgroundTintList(ColorStateList.valueOf(0xffb8f3ca));
            previewModes.addView(button, new LinearLayout.LayoutParams(0, -1, 1));
        }
        previewFrame = new FrameLayout(this);
        preview = new KeyboardSurface(this, new KeyboardSurface.Listener() {
            @Override public void key(String value) { previewKey(value); }

            @Override public void swipe(java.util.List<Predictor.Point> points, boolean uppercase) {
                StringBuilder keys = new StringBuilder();
                for (Predictor.Point point : points) {
                    char letter = Predictor.nearest(point);
                    if (keys.length() == 0 || keys.charAt(keys.length() - 1) != letter) keys.append(letter);
                }
                if (keys.length() != 0) {
                    if (uppercase) keys.setCharAt(0, Character.toUpperCase(keys.charAt(0)));
                    previewKey(keys + " ");
                }
            }

            @Override public java.util.List<String> adaptive() {
                Usage.Context context = new Usage.Context(sampleText.substring(0, sampleCursor), false);
                return Layouts.adaptive(profile.state.usage, context, java.util.Collections.emptyList(),
                    profile.state.adaptive, System.currentTimeMillis());
            }
        });
        preview.setContentDescription("Prévia do teclado");
        preview.setPivotY(0);
        previewFrame.addView(preview, new FrameLayout.LayoutParams(-1, -2));
        panel.addView(previewFrame, new LinearLayout.LayoutParams(-1, -2));
        updatePreviewText();
        return panel;
    }

    private void refreshPreview(boolean reset) {
        if (preview == null) return;
        Profile.State state = profile.state;
        KeyboardDimensions.Heights heights = state.heights();
        int height = dp(heights.typing) + dp(heights.bottom);
        float scale = KeyboardDimensions.previewScale(getResources().getConfiguration().screenHeightDp);
        previewModes.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(heights.modes * scale)));
        previewSuggestions.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(heights.suggestions * scale)));
        previewFrame.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.round(height * scale)));
        preview.setLayoutParams(new FrameLayout.LayoutParams(-1, height));
        preview.setScaleY(scale);
        preview.configure(state, reset);
        updatePreviewShift();
    }

    private void updatePreviewShift() {
        String before = sampleText.substring(0, sampleCursor);
        preview.setAutomaticShift(profile.state.autoCaps && Capitalization.sentenceStart(before), before);
    }

    private void updatePreviewText() {
        if (previewText == null) return;
        String value = sampleText.length() == 0 ? "Prévia interativa" : sampleText.toString();
        previewText.setText(value);
        if (sampleSelected) previewText.setBackgroundColor(0xffc4ead1);
        else previewText.setBackgroundColor(Color.TRANSPARENT);
    }

    private void previewKey(String value) {
        boolean literal = value.startsWith(Corners.LITERAL);
        if (literal) value = value.substring(Corners.LITERAL.length());
        int length;
        if (literal || !value.startsWith("@") || value.length() == 1) insertSample(value);
        else switch (value) {
            case KeyboardSurface.DELETE:
                if (sampleSelected) insertSample("");
                else if (sampleCursor > 0) {
                    length = Character.charCount(sampleText.codePointBefore(sampleCursor));
                    sampleText.delete(sampleCursor - length, sampleCursor);
                    sampleCursor -= length;
                }
                break;
            case Corners.ERASE_WORD:
                if (sampleSelected) insertSample("");
                else {
                    length = Deletion.wordLength(sampleText.subSequence(0, sampleCursor), false);
                    sampleText.delete(sampleCursor - length, sampleCursor);
                    sampleCursor -= length;
                }
                break;
            case Corners.FORWARD:
            case Corners.FORWARD_WORD:
                if (sampleSelected) insertSample("");
                else if (sampleCursor < sampleText.length()) {
                    length = Corners.FORWARD.equals(value) ? Character.charCount(sampleText.codePointAt(sampleCursor))
                        : Deletion.wordLength(sampleText.subSequence(sampleCursor, sampleText.length()), true);
                    sampleText.delete(sampleCursor, sampleCursor + length);
                }
                break;
            case KeyboardSurface.LEFT:
                if (sampleCursor > 0) sampleCursor = sampleText.offsetByCodePoints(sampleCursor, -1);
                sampleSelected = false;
                break;
            case KeyboardSurface.RIGHT:
                if (sampleCursor < sampleText.length()) sampleCursor = sampleText.offsetByCodePoints(sampleCursor, 1);
                sampleSelected = false;
                break;
            case "@wordLeft":
                sampleCursor -= Deletion.wordLength(sampleText.subSequence(0, sampleCursor), false);
                sampleSelected = false;
                break;
            case "@wordRight":
                sampleCursor += Deletion.wordLength(sampleText.subSequence(sampleCursor, sampleText.length()), true);
                sampleSelected = false;
                break;
            case "@home": sampleCursor = sampleText.lastIndexOf("\n", sampleCursor - 1) + 1; break;
            case "@end":
                int newline = sampleText.indexOf("\n", sampleCursor);
                sampleCursor = newline < 0 ? sampleText.length() : newline;
                break;
            case "@tab": insertSample("\t"); break;
            case KeyboardSurface.ENTER: insertSample("\n"); break;
            case KeyboardSurface.ALL: sampleSelected = true; break;
            case KeyboardSurface.COPY: if (sampleSelected) sampleClipboard = sampleText.toString(); break;
            case KeyboardSurface.PASTE: insertSample(sampleClipboard); break;
            case Corners.CUT:
                if (sampleSelected) {
                    sampleClipboard = sampleText.toString();
                    insertSample("");
                }
                break;
            default: break;
        }
        updatePreviewText();
        updatePreviewShift();
        preview.post(preview::refreshAdaptive);
    }

    private void insertSample(String value) {
        if (sampleSelected) {
            sampleText.setLength(0);
            sampleCursor = 0;
            sampleSelected = false;
        }
        sampleText.insert(sampleCursor, value);
        sampleCursor += value.length();
    }

    private void realKeyboardTest() {
        EditText input = edit("Digite aqui");
        input.setMinLines(2);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Testar a Trama")
            .setView(input).setPositiveButton("Fechar", null).create();
        dialog.setOnShowListener(view -> {
            input.requestFocus();
            input.postDelayed(() -> getSystemService(InputMethodManager.class)
                .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT), 200);
        });
        dialog.show();
    }

    private void editCorners() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), 0, dp(16), dp(8));
        String[] keys = Corners.KEYS.split("");
        Spinner key = dialogSelector(panel, "Tecla", keys);
        Spinner slot = dialogSelector(panel, "Posição", Corners.POSITIONS);
        ArrayList<String> actions = new ArrayList<>(java.util.Arrays.asList(Corners.ACTIONS));
        for (CornerAction action : CornerAction.values()) actions.add(action.value);
        java.util.Collections.addAll(actions, Corners.COPY, Corners.CUT, Corners.PASTE,
            Corners.UNDO, Corners.REDO, Corners.ESCAPE);
        ArrayList<String> types = new ArrayList<>(java.util.Arrays.asList(
            "Padrão", "Ocultar", "Texto Unicode", "Pontos de código (U+…)"));
        for (String action : actions) types.add(Corners.description(action));
        Spinner kind = dialogSelector(panel, "Conteúdo", types.toArray(new String[0]));
        EditText unicode = edit("Cole ou digite o caractere ou a sequência");
        unicode.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        panel.addView(unicode);
        TextView current = text("", 14, MUTED, false);
        panel.addView(current);
        Runnable readSlot = () -> {
            char letter = Corners.KEYS.charAt(key.getSelectedItemPosition());
            int index = slot.getSelectedItemPosition();
            String value = profile.state.corners.get(Corners.id(letter, index));
            String label = Corners.description(Corners.binding(profile.state.corners, letter, index));
            current.setText(label.isEmpty() ? "Posição vazia" : "Na tecla: " + label);
            int action = actions.indexOf(value);
            kind.setSelection(value == null ? 0 : value.isEmpty() ? 1 : action >= 0 ? 4 + action : 2);
            unicode.setText(value != null && value.startsWith(Corners.LITERAL)
                ? value.substring(Corners.LITERAL.length()) : "");
        };
        onSelected(key, readSlot);
        onSelected(slot, readSlot);
        onSelected(kind, () -> {
            int selected = kind.getSelectedItemPosition();
            unicode.setVisibility(selected == 2 || selected == 3 ? View.VISIBLE : View.GONE);
            unicode.setHint(selected == 3 ? "U+1F600 ou U+0061 U+0301" : "Cole ou digite o caractere ou a sequência");
        });
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Personalizar Cantos")
            .setView(panel).setPositiveButton("Salvar posição", null).setNegativeButton("Fechar", null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            int content = kind.getSelectedItemPosition();
            String binding;
            try {
                if (content == 3) binding = Corners.LITERAL + Corners.decodePoints(unicode.getText().toString());
                else if (content == 2) binding = Corners.LITERAL + unicode.getText();
                else if (content == 0) binding = null;
                else if (content == 1) binding = "";
                else binding = actions.get(content - 4);
            } catch (IllegalArgumentException error) {
                unicode.setError(error.getMessage());
                return;
            }
            if (binding != null && (!Corners.validBinding(binding) || binding.equals(Corners.LITERAL))) {
                unicode.setError("Insira um caractere ou uma sequência Unicode válida.");
                return;
            }
            char targetKey = Corners.KEYS.charAt(key.getSelectedItemPosition());
            int targetSlot = slot.getSelectedItemPosition();
            if (targetKey == Corners.BACKSPACE && targetSlot == 4) {
                notifyResult("O centro do ⌫ apaga um caractere");
                return;
            }
            String id = Corners.id(targetKey, targetSlot);
            if (binding == null) profile.state.corners.remove(id);
            else profile.state.corners.put(id, binding);
            profile.state.mode = Layouts.FLICKS;
            refreshPreview(true);
            profile.visualChange();
            readSlot.run();
            notifyResult("Posição salva");
        }));
        dialog.setOnDismissListener(v -> render());
        dialog.show();
    }

    private Spinner dialogSelector(LinearLayout panel, String name, String[] options) {
        panel.addView(text(name, 14, INK, true));
        Spinner spinner = new Spinner(this);
        spinner.setContentDescription(name);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        panel.addView(spinner, new LinearLayout.LayoutParams(-1, dp(42)));
        return spinner;
    }

    private void onSelected(Spinner spinner, Runnable selected) {
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int i, long id) {
                selected.run();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
    }


    private void updateActivation() {
        if (activation == null) return;
        InputMethodManager manager = getSystemService(InputMethodManager.class);
        boolean enabled = false;
        for (InputMethodInfo info : manager.getEnabledInputMethodList()) {
            if (getPackageName().equals(info.getPackageName())) { enabled = true; break; }
        }
        String current = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = current != null && current.startsWith(getPackageName() + "/");
        activation.setText(selected ? "Teclado selecionado" : enabled ? "Teclado ativado" : "Ative o teclado para começar");
    }

    private void section(String label) {
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(13), dp(15), dp(13));
        card.setBackground(background(0xfffcfefa, 17));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        layout.addView(card, params);
        TextView heading = text(label, 20, INK, true);
        heading.setPadding(0, 0, 0, dp(6));
        card.addView(heading);
    }

    private void info(String message) {
        TextView label = text(message, 14, MUTED, false);
        label.setPadding(0, dp(4), 0, dp(4));
        card.addView(label);
    }

    private void selector(String label, String[] values, int selected, IntConsumer change) {
        TextView title = text(label, 15, INK, true);
        title.setPadding(0, dp(7), 0, 0);
        card.addView(title);
        Spinner spinner = new Spinner(this);
        spinner.setContentDescription(label);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected, false);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View child, int index, long id) {
                if (index == selected && parent.getTag() == null) return;
                parent.setTag(Boolean.TRUE);
                change.accept(index);
                profile.visualChange();
                refreshPreview(false);
                if ("Tema".equals(label) || "Modo inicial".equals(label)) render();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        card.addView(spinner, new LinearLayout.LayoutParams(-1, dp(42)));
    }

    private void toggle(String label, boolean checked, java.util.function.Consumer<Boolean> change) {
        Switch item = new Switch(this);
        item.setText(label);
        item.setTextColor(INK);
        item.setTextSize(15);
        item.setMinHeight(dp(44));
        item.setChecked(checked);
        item.setOnCheckedChangeListener((button, value) -> {
            change.accept(value);
            profile.visualChange();
            refreshPreview(false);
        });
        card.addView(item, new LinearLayout.LayoutParams(-1, -2));
    }

    private void slider(String label, int minimum, int maximum, int current, String unit, IntConsumer setter) {
        TextView value = text(label + " · " + current + unit, 15, INK, true);
        value.setPadding(0, dp(8), 0, 0);
        card.addView(value);
        SeekBar seek = new SeekBar(this);
        seek.setContentDescription(label);
        seek.setMax(maximum - minimum);
        seek.setProgress(current - minimum);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int step, boolean user) {
                int number = step + minimum;
                value.setText(label + " · " + number + unit);
                if (user) {
                    setter.accept(number);
                    profile.visualChange();
                    refreshPreview(false);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        card.addView(seek, new LinearLayout.LayoutParams(-1, dp(38)));
    }

    private void editDictionary(String initial) {
        Profile.State current = profile.state;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), 0, dp(18), 0);
        EditText word = edit("Nova palavra");
        word.setSingleLine(true);
        word.setText(initial);
        content.addView(word);
        ScrollView dictionary = new ScrollView(this);
        LinearLayout entries = new LinearLayout(this);
        entries.setOrientation(LinearLayout.VERTICAL);
        dictionary.addView(entries);
        content.addView(dictionary, new LinearLayout.LayoutParams(-1, dp(220)));
        ArrayList<String> sorted = new ArrayList<>(current.dictionary);
        sorted.sort(java.text.Collator.getInstance(new Locale("pt", "BR")));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Dicionário pessoal")
            .setView(content).setPositiveButton("Adicionar", null).setNegativeButton("Fechar", null).create();
        for (String entry : sorted) {
            Button remove = button(entry + "   ×", () -> new AlertDialog.Builder(this)
                .setTitle("Remover “" + entry + "”?")
                .setPositiveButton("Remover", (notice, which) -> {
                    current.dictionary.remove(entry);
                    profile.changed();
                    dialog.dismiss();
                    render();
                    editDictionary("");
                }).setNegativeButton("Cancelar", null).show());
            remove.setContentDescription("Remover " + entry);
            entries.addView(remove);
        }
        dialog.setOnShowListener(view -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String value = Usage.normalize(word.getText().toString().trim());
            if (value.length() < 1 || value.length() > 50 || !Usage.WORD.matcher(value).matches()) {
                word.setError("Digite uma palavra de até 50 caracteres");
                return;
            }
            if (!current.dictionary.contains(value) && current.dictionary.size() >= 5_000) {
                word.setError("Limite de 5.000 palavras");
                return;
            }
            current.dictionary.add(value);
            profile.changed();
            dialog.dismiss();
            render();
        }));
        dialog.show();
    }

    private void editTheme(String existing) {
        Profile.State current = profile.state;
        Palette base = current.palette();
        ScrollView pane = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), 0, dp(18), dp(12));
        pane.addView(content);
        EditText name = edit("Nome do tema");
        name.setSingleLine(true);
        if (existing != null) name.setText(existing);
        content.addView(name);
        EditText[] colors = new EditText[Palette.ROLES.length];
        for (int i = 0; i < colors.length; i++) {
            TextView label = text(Palette.ROLES[i], 14, INK, true);
            label.setPadding(0, dp(8), 0, 0);
            content.addView(label);
            EditText hex = edit("#RRGGBB ou #AARRGGBB");
            hex.setSingleLine(true);
            hex.setContentDescription(Palette.ROLES[i]);
            hex.setText(String.format(Locale.ROOT, "#%08X", base.colors[i]));
            content.addView(hex);
            colors[i] = hex;
        }
        content.addView(text("Espessura do contorno", 14, INK, true));
        SeekBar stroke = new SeekBar(this);
        stroke.setContentDescription("Espessura do contorno");
        stroke.setMax(6);
        stroke.setProgress(base.stroke);
        content.addView(stroke);
        SeekBar radius = themeSlider(content, "Arredondamento das teclas", 24, base.radius);
        SeekBar gap = themeSlider(content, "Separação das bordas das teclas", 10, base.gap);
        LinearLayout themePanel = new LinearLayout(this);
        themePanel.setOrientation(LinearLayout.VERTICAL);
        FrameLayout themeFrame = new FrameLayout(this);
        KeyboardSurface themePreview = new KeyboardSurface(this, new KeyboardSurface.Listener() {
            @Override public void key(String value) {}
            @Override public void swipe(java.util.List<Predictor.Point> points, boolean upper) {}
            @Override public java.util.List<String> adaptive() { return Layouts.adaptive(current.usage,
                new Usage.Context("", false), java.util.Collections.emptyList(),
                current.adaptive, System.currentTimeMillis()); }
        });
        themePreview.configure(current, true);
        themePreview.setPivotY(0);
        themePreview.setScaleY(.45f);
        int themePreviewHeight = dp(current.heights().typing) + dp(current.heights().bottom);
        themeFrame.addView(themePreview, new FrameLayout.LayoutParams(-1, themePreviewHeight));
        themePanel.addView(themeFrame, new LinearLayout.LayoutParams(-1, Math.round(themePreviewHeight * .45f)));
        themePanel.addView(pane, new LinearLayout.LayoutParams(-1, 0, 1));
        Runnable updateTheme = () -> {
            int[] values = base.colors.clone();
            for (int i = 0; i < colors.length; i++) {
                String hex = colors[i].getText().toString().trim();
                if (hex.matches("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")) values[i] = Color.parseColor(hex);
            }
            themePreview.setPreviewPalette(new Palette(values, stroke.getProgress(), radius.getProgress(), gap.getProgress()));
        };
        for (EditText field : colors) {
            field.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) { updateTheme.run(); }
                @Override public void afterTextChanged(android.text.Editable text) {}
            });
        }
        for (SeekBar control : new SeekBar[]{stroke, radius, gap}) {
            control.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int value, boolean user) { updateTheme.run(); }
                @Override public void onStartTrackingTouch(SeekBar bar) {}
                @Override public void onStopTrackingTouch(SeekBar bar) {}
            });
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(existing == null ? "Criar tema" : "Editar tema")
            .setView(themePanel).setPositiveButton("Salvar", null).setNegativeButton("Cancelar", null);
        if (existing != null) builder.setNeutralButton("Excluir", (dialog, which) ->
            new AlertDialog.Builder(this).setTitle("Excluir “" + existing + "”?")
                .setPositiveButton("Excluir", (confirm, button) -> {
                    current.themes.remove(existing);
                    current.theme = "Jardim";
                    profile.changed();
                    render();
                }).setNegativeButton("Cancelar", null).show());
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(view -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty() || value.length() > 60 || Palette.BUILT_IN.containsKey(value)
                || (!value.equals(existing) && current.themes.containsKey(value))) {
                name.setError("Escolha um nome novo de até 60 caracteres");
                return;
            }
            if (existing == null && current.themes.size() >= 100) {
                name.setError("Limite de 100 temas pessoais");
                return;
            }
            int[] palette = new int[colors.length];
            for (int i = 0; i < colors.length; i++) {
                String hex = colors[i].getText().toString().trim();
                if (!hex.matches("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")) {
                    colors[i].setError("Use #RRGGBB ou #AARRGGBB");
                    colors[i].requestFocus();
                    return;
                }
                palette[i] = Color.parseColor(hex);
            }
            if (existing != null && !existing.equals(value)) current.themes.remove(existing);
            current.themes.put(value, new Palette(palette, stroke.getProgress(), radius.getProgress(), gap.getProgress()));
            current.theme = value;
            profile.changed();
            dialog.dismiss();
            render();
        }));
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1,
            dp(Math.min(620, getResources().getConfiguration().screenHeightDp * .88f)));
    }

    private SeekBar themeSlider(LinearLayout content, String label, int max, int value) {
        content.addView(text(label, 14, INK, true));
        SeekBar bar = new SeekBar(this);
        bar.setContentDescription(label);
        bar.setMax(max);
        bar.setProgress(value);
        content.addView(bar);
        return bar;
    }

    private void exportBackup() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_TITLE, "trama-backup.json");
        startActivityForResult(intent, EXPORT);
    }

    private void importBackup() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent, IMPORT);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == EXPORT) {
            JSONObject snapshot = profile.snapshot();
            profile.io.execute(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException();
                    Profile.write(snapshot, out);
                    notifyResult("Backup exportado");
                } catch (IOException | RuntimeException error) {
                    notifyResult("Não foi possível exportar o backup");
                }
            });
        } else if (request == IMPORT) {
            profile.io.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IOException();
                    Profile.State restored = Profile.read(in);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        new AlertDialog.Builder(this).setTitle("Restaurar o perfil?")
                            .setMessage("O arquivo substituirá o dicionário pessoal, o aprendizado, os temas e os ajustes atuais.")
                            .setPositiveButton("Restaurar", (dialog, which) -> {
                                profile.replace(restored);
                                render();
                                notifyResult("Backup restaurado");
                            }).setNegativeButton("Cancelar", null).show();
                    });
                } catch (IOException | org.json.JSONException | RuntimeException error) {
                    notifyResult("Não foi possível ler o backup da Trama");
                }
            });
        }
    }

    private void notifyResult(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    private void action(String label, Runnable listener) { card.addView(button(label, listener)); }

    private Button button(String label, Runnable listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(INK);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setOnClickListener(view -> listener.run());
        return button;
    }

    private void heroButton(LinearLayout row, String label, Runnable listener) {
        Button button = button(label, listener);
        button.setGravity(Gravity.CENTER);
        button.setTextSize(13);
        button.setBackgroundTintList(ColorStateList.valueOf(0xffb8f3ca));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1);
        params.setMarginEnd(dp(5));
        row.addView(button, params);
    }

    private EditText edit(String hint) {
        EditText field = new EditText(this);
        field.setTextSize(16);
        field.setHint(hint);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        return field;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(radius));
        return result;
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
