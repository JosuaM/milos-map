package io.github.josuam.milosmap.drawing;

import io.github.josuam.milosmap.Settings;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Die Farben der Werkzeuge: jedes merkt sich seine eigene, die Auswahl klappt links neben dem Farbfeld aus. */
final class Colors {
    private static final String[] ALL = {"#ff5555", "#ffaa00", "#ffff55", "#55ff55", "#55ffff", "#5599ff", "#ff55ff", "#ffffff", "#9aa0a8"};
    /** Grau: so ist eine Straße, solange niemand anderes wählt. */
    private static final int GREY = 8, EACH = 14, HIGH = 16;

    private Colors() {}

    /** Die gemerkte Farbe zu diesem Schlüssel als {@code #rrggbb}. */
    static String of(String key) {
        String saved = Settings.option(key, "");
        for (String color : ALL) if (color.equals(saved)) return color;
        if (key.equals("planStreetColor")) return ALL[GREY];
        // Früher gab es eine Farbe für alle Werkzeuge, als Nummer gemerkt.
        try {
            return ALL[Math.max(0, Math.min(GREY, Integer.parseInt(Settings.option("drawingColor", "0"))))];
        } catch (NumberFormatException e) {
            return ALL[0];
        }
    }

    static int argb(String color) {
        return 0xFF000000 | Integer.parseInt(color.substring(1), 16);
    }

    static int width() {
        return ALL.length * EACH + 2;
    }

    /** Die Reihe endet rechts bei {@code right}, oben bei {@code top}. */
    static void draw(GuiGraphicsExtractor g, int right, int top, String chosen) {
        int left = right - width();
        g.fill(left, top, right, top + HIGH + 4, 0xE0101010);
        for (int i = 0; i < ALL.length; i++) {
            int x = left + 2 + i * EACH;
            if (ALL[i].equals(chosen)) g.fill(x - 1, top + 1, x + EACH - 1, top + HIGH + 3, 0xFFFFFFFF);
            g.fill(x + 1, top + 3, x + EACH - 3, top + HIGH + 1, argb(ALL[i]));
        }
    }

    static boolean covers(int right, int top, double x, double y) {
        return x >= right - width() && x < right && y >= top && y < top + HIGH + 4;
    }

    /** Die Farbe unter dem Zeiger, {@code null}: keine. */
    static String at(int right, int top, double x, double y) {
        if (!covers(right, top, x, y)) return null;
        int index = (int) Math.floor((x - (right - width()) - 2) / EACH);
        return index >= 0 && index < ALL.length ? ALL[index] : null;
    }
}
