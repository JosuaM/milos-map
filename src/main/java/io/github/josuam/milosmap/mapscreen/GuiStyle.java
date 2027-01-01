package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.Compat;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Minecraft-looking surfaces of the map screen: vanilla buttons and dark panels with a gray rim. */
public final class GuiStyle {
    private static final Identifier BUTTON = Identifier.fromNamespaceAndPath("minecraft", "widget/button");
    private static final Identifier BUTTON_HIGHLIGHTED = Identifier.fromNamespaceAndPath("minecraft", "widget/button_highlighted");
    private static final Identifier BUTTON_DISABLED = Identifier.fromNamespaceAndPath("minecraft", "widget/button_disabled");

    public static final int WHITE = 0xFFFFFFFF;
    public static final int MUTED = 0xFFB0B0B0;
    public static final int GOOD = 0xFF80E090;
    public static final int BAD = 0xFFE0A0A0;
    public static final int ACCENT = 0xFF55FFFF;
    /** Was nur das Team sieht und darf, dezent markiert. */
    public static final int TEAM = 0xFFE0A030;

    private GuiStyle() {}

    /** Ob der Punkt im Rechteck liegt (linke und obere Kante dazu, rechte und untere nicht). */
    static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    /** Der Wert in den Grenzen; anders als {@code Math.clamp} ohne Fehler, wenn das Fenster so klein ist, dass sie sich kreuzen. */
    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Der übersetzte Text als Zeichenkette. */
    static String text(String key) {
        return Component.translatable(key).getString();
    }

    /** Der Klickton des Spiels, für alles, was wie ein Knopf wirkt. */
    public static void clickSound() {
        AbstractWidget.playButtonClickSound(Minecraft.getInstance().getSoundManager());
    }

    /** A normal button of the game. {@code active false} uses the disabled, darker sprite. */
    public static void button(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hovered, boolean active) {
        Identifier sprite = !active ? BUTTON_DISABLED : hovered ? BUTTON_HIGHLIGHTED : BUTTON;
        Compat.sprite(g, sprite, x, y, w, h);
    }

    /** The dark Minecraft menu surface: almost black, with a light gray outer rim and a dark inner rim. */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xF0181818);
        g.outline(x, y, w, h, 0xFF8A8A8A);
        if (w > 2 && h > 2) g.outline(x + 1, y + 1, w - 2, h - 2, 0xFF303030);
    }

    /** Wie {@link #panel}, aber durchscheinend: die Karte bleibt dahinter zu sehen. */
    public static void glass(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xC0181818);
        g.outline(x, y, w, h, 0xFF8A8A8A);
    }

    /** A dark clickable row, as Minecraft's small selection menus use it. */
    public static void inset(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hovered, boolean chosen) {
        g.fill(x, y, x + w, y + h, chosen ? 0xFF203040 : hovered ? 0xFF252525 : 0xFF101010);
        g.outline(x, y, w, h, hovered || chosen ? 0xFFA0A0A0 : 0xFF505050);
    }

    /** One square button with one of the mod's Material icons in the middle. */
    public static void iconButton(GuiGraphicsExtractor g, int x, int y, String symbol, boolean hovered, boolean chosen) {
        button(g, x, y, 20, 20, hovered || chosen, true);
        Icons.draw(g, symbol, x + 4, y + 4);
    }

    /** Ein Knopf, dessen Symbol selbst orange ist: so sieht Team-Funktion aus, ohne Seitenstrich. */
    public static void teamButton(GuiGraphicsExtractor g, int x, int y, String symbol, boolean hovered, boolean chosen) {
        button(g, x, y, 20, 20, hovered || chosen, true);
        Icons.draw(g, symbol, x + 4, y + 4, TEAM);
    }

    /** Der Punkt am Symbol fürs Verbinden: grün, solange gesendet wird, gelb verbunden ohne Gebiet, grau aus. */
    public static void connectionDot(GuiGraphicsExtractor g, int x, int y) {
        int dot = ShareClient.working() ? 0xFF40E060 : ShareConfig.enabled ? 0xFFE0C040 : 0xFF707070;
        g.fill(x + 14, y + 14, x + 18, y + 18, dot);
        g.outline(x + 13, y + 13, 6, 6, 0xFF101010);
    }

    /** Der feine orangene Rahmen um etwas, das nur das Team darf (wenn es kein Symbol gibt). */
    public static void teamMark(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.outline(x, y, w, h, TEAM);
    }

    /** Small black tooltip with a gray rim. */
    private static boolean collecting;
    private static Runnable pending;

    /** Ab jetzt werden Hinweise nur gemerkt, bis {@link #flushTooltips} sie über allem anderen zeichnet (Karte). */
    public static void collectTooltips() {
        collecting = true;
        pending = null;
    }

    /** Zeichnet den zuletzt gemerkten Hinweis in einer eigenen Ebene über Knöpfen, Fenstern und Menüs. */
    public static void flushTooltips(GuiGraphicsExtractor g) {
        collecting = false;
        Runnable last = pending;
        pending = null;
        if (last == null) return;
        g.nextStratum();
        last.run();
    }

    public static void tooltip(GuiGraphicsExtractor g, Font font, String words, int x, int y, int screenWidth, int screenHeight) {
        if (collecting) pending = () -> paintTooltip(g, font, words, x, y, screenWidth, screenHeight);
        else paintTooltip(g, font, words, x, y, screenWidth, screenHeight);
    }

    private static void paintTooltip(GuiGraphicsExtractor g, Font font, String words, int x, int y, int screenWidth, int screenHeight) {
        var lines = font.split(net.minecraft.network.chat.Component.literal(words), Math.max(12, Math.min(320, screenWidth - 12)));
        int w = 0;
        for (var line : lines) w = Math.max(w, font.width(line));
        w += 8;
        int h = lines.size() * 10 + 4;
        x = Math.max(2, Math.min(x, screenWidth - w - 2));
        y = Math.max(2, Math.min(y, screenHeight - h - 2));
        panel(g, x, y, w, h);
        for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), x + 4, y + 3 + i * 10, WHITE);
    }
}
