package dev.trama.ime;

import android.graphics.Color;
import java.util.LinkedHashMap;
import java.util.Map;

final class Palette {
    static final String[] ROLES = {"Fundo", "Teclas", "Texto das teclas", "Símbolos",
        "Tecla ao tocar", "Texto ao tocar", "Contorno", "Trilha", "Barra", "Texto da barra",
        "Tecla ao arrastar", "Texto ao arrastar", "Centro"};
    static final int LEGACY_ROLES = 10;
    static final Map<String, Palette> BUILT_IN = new LinkedHashMap<>();
    static {
        add("Jardim", 1, "142D28 203E35 F2FAF3 A1C9B4 BBF3CD 122D22 3B6051 9CF6BE 183630 E0F3E7");
        add("Papel", 0, "F6F3EB FFFFFB 282722 615D50 31584C FFFFFF C5C0AE 247456 E9E6DA 282722");
        add("Grafite", 2, "101217 242832 F4F5F8 B9BFCE F3C970 231A0E 697387 F3C970 181B23 E7EAF1");
        add("Oceano", 1, "0A222E 123649 EAF8FF 97C9DE 70E2F1 08252F 346276 6FE3F3 102C3A EAF8FF");
        add("Cerâmica", 2, "321F22 4E2C2D FFF0E7 EDB7A7 FDB78A 42241E A65F54 F8AC8C 3A2626 FFE8DC");
        add("Neblina", 0, "E8EDF5 F8FAFE 202D46 415776 3B4E83 FFFFFF ACC0D7 3F70AE DBE4F0 202D46");
        add("Estúdio", 1, "201B2B 342A44 F9EFFF D9BFEF E8BEFF 31223E 665479 F4B4FB 292037 F9EFFF");
        add("Terminal", 3, "080F0B 101B13 DAF3C8 99C292 B3FF77 122313 639359 B3FF77 111913 DAF3C8");
        add("Areia", 1, "F0E1CC FFF2DD 3B2C20 604A34 755C42 FFF6EB B9A184 9F582F EAD6BC 392A20");
        add("Alto contraste", 3, "050505 121212 FFFFFF FFE588 FFE56A 111111 F6F6F6 FFE56A 121212 FFFFFF");
        add("Papel Lavanda", 0, "F3EDF9 FCFAFF 342943 695777 654C86 FFFFFF C4B3D4 7957AC E8DEF2 342943");
        add("Papel Rosa", 0, "FAEBEE FFF9FA 442830 82505D 94425E FFFFFF D9A8B7 B84C71 F1DCE1 442830");
        add("Papel Sálvia", 0, "E8EFE5 F5FAF2 26382A 536F56 386148 FFFFFF A9C0A9 477C55 DBE8D9 26382A");
        add("Papel Menta", 0, "E2F2EE F1FAF8 1D3933 40675E 267359 FFFFFF 90C5B5 239477 CDE9DF 1D3933");
        add("Papel Azul", 0, "E7EEF9 F8FAFF 243655 4B6687 365D99 FFFFFF A8B9D3 3D75BC D8E4F5 243655");
        add("Papel Pêssego", 0, "F9EEE1 FFF9F2 493326 79533D 8C5037 FFFFFF D7B299 B56137 F4E1D0 493326");
        add("Papel Amarelo", 0, "F6F1DC FFFAE9 3B341D 6C6135 766423 FFFFFF D5C286 9C7B21 EFE4B9 3B341D");
        add("Papel Cinza", 0, "ECEDED F9FAFA 272B2C 576062 485456 FFFFFF AAB4B5 596A6D E0E5E5 272B2C");
    }

    final int[] colors;
    final int stroke;
    final int radius;
    final int gap;

    Palette(int[] colors, int stroke) {
        this(colors, stroke, 8, 3);
    }

    Palette(int[] colors, int stroke, int radius, int gap) {
        this.colors = java.util.Arrays.copyOf(colors, ROLES.length);
        if (colors.length == LEGACY_ROLES) {
            this.colors[10] = blend(colors[1], colors[4]);
            this.colors[11] = colors[2];
            this.colors[12] = colors[4];
        }
        this.stroke = stroke;
        this.radius = radius;
        this.gap = gap;
    }

    private static int blend(int a, int b) {
        return Color.rgb((3 * Color.red(a) + Color.red(b)) / 4,
            (3 * Color.green(a) + Color.green(b)) / 4,
            (3 * Color.blue(a) + Color.blue(b)) / 4);
    }

    private static void add(String name, int stroke, String hex) {
        String[] values = hex.split(" ");
        int[] colors = new int[values.length];
        for (int i = 0; i < colors.length; i++) colors[i] = Color.parseColor("#" + values[i]);
        BUILT_IN.put(name, new Palette(colors, stroke));
    }
}
