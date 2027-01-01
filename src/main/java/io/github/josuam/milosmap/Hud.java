package io.github.josuam.milosmap;

import java.util.ArrayList;
import java.util.List;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.core.HudLayout;
import io.github.josuam.milosmap.core.Notices;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.minimap.MinimapRenderer;
import io.github.josuam.milosmap.minimap.VoiceHeads;
import io.github.josuam.milosmap.share.core.NetStats;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.tasks.TaskFeature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;

/** Meldungen für Chat und Karte sowie die Anzeigen im Spiel. */
public final class Hud {
    private static final Notices<Component> NOTICES = new Notices<>(4);
    /** So breit wird eine Meldung höchstens. */
    private static final int WIDEST = 260;

    /** Ein Stück des Blocks oben links: wie groß es ist und wie es an seine Stelle gezeichnet wird. */
    private record Part(int width, int height, Painter painter) {}

    private interface Painter {
        void draw(GuiGraphicsExtractor g, int x, int y);
    }

    private Hud() {}

    private static boolean important;
    private static int lastProgress = -1;

    public static void notice(Component text) { MilosMapClient.chat(text); }

    public static void important(Component text) {
        Minecraft.getInstance().execute(() -> {
            important = true;
            notice(text);
        });
    }

    /** Eine Meldung, die ausschließlich in einer bereits geöffneten Karte erscheint. */
    public static void mapOnly(Component text) {
        if (Minecraft.getInstance().gui.screen() instanceof io.github.josuam.milosmap.mapscreen.MapScreen)
            remember(text);
    }

    static void remember(Component text) {
        NOTICES.add(text, Math.max(4000, Math.min(8000, text.getString().length() * 90L)));
    }

    public static boolean unread() { return important; }
    public static void mapOpened() { important = false; }

    public static Component mapNotice() {
        var visible = NOTICES.visible(System.currentTimeMillis());
        return visible.isEmpty() ? null : visible.getLast();
    }

    public static Component progress() {
        if (MilosMapClient.rendering || io.github.josuam.milosmap.capture.XaeroTransfer.running())
            return Component.literal(Math.clamp((int) (MilosMapClient.renderProgress * 100), 0, 100) + "%");
        return SharedMap.setupLine();
    }

    static void tickProgress() {
        Component progress = progress();
        if (progress == null) { lastProgress = -1; return; }
        String text = progress.getString();
        if (!text.matches("[0-9]{1,3}%")) return;
        int now = Integer.parseInt(text.substring(0, text.length() - 1));
        int milestone = now / 25;
        if (milestone > lastProgress) {
            lastProgress = milestone;
            notice(progress);
        }
    }

    static void clear() {
        lastProgress = -1;
        important = false;
        NOTICES.clear();
    }

    static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        // Beim Tippen im Chat bleibt alles stehen (die Minimap soll dabei nicht verschwinden).
        if (mc.player == null) return;
        // Erst sammeln, was oben links steht: Die Minimap weicht ihm schon in diesem Bild aus.
        List<Part> parts = parts(mc.font, Math.min(WIDEST, g.guiWidth() - 40));
        HudLayout.Heads heads = VoiceHeads.now(g.guiWidth(), g.guiHeight());
        HudLayout.Box list = TaskFeature.pinnedBox();
        HudLayout.Box block = null;
        if (!parts.isEmpty()) {
            int width = 0, height = 0;
            for (Part part : parts) {
                width = Math.max(width, part.width());
                height += part.height();
            }
            block = HudLayout.notices(width, height, heads, list, g.guiWidth());
        }
        MinimapRenderer.avoid(heads, block, list);
        // Ausgeschaltet bleibt nur die Meldung darüber.
        if (Settings.enabled) {
            Features.each(feature -> feature.hud(g));
            if (Settings.network) network(g, mc.font, g.guiWidth());
        }
        if (block == null) return;
        int y = block.y();
        for (Part part : parts) {
            part.painter().draw(g, block.x(), y);
            y += part.height();
        }
    }

    private static List<Part> parts(Font font, int widest) {
        List<Part> parts = new ArrayList<>();
        boolean working = Settings.enabled && Settings.hud && MilosMapClient.store() != null;
        if (working) {
            Component target = Guide.compactLine();
            if (target != null) parts.add(target(font, target));
        }
        if (Settings.enabled && Settings.messung) parts.add(messung(font));
        return parts;
    }

    /** Eine Zeile, nie umgebrochen: Was nicht passt, endet mit „…“. */
    private static Part text(Font font, Component words, int widest, int color) {
        String full = words.getString();
        String line = font.width(full) <= widest ? full : font.plainSubstrByWidth(full, widest - font.width("…")) + "…";
        int width = font.width(line) + 4, height = 10;
        return new Part(width, height + 3, (g, x, y) -> {
            g.fill(x, y, x + width, y + height, 0x90101820);
            g.text(font, line, x + 2, y + 1, color);
        });
    }

    /** Nur ein schlanker dunkler Hinweis: Zielsymbol, Richtung und Entfernung ohne große HUD-Fläche. */
    private static Part target(Font font, Component words) {
        int width = font.width(words) + 20;
        return new Part(width, 15, (g, x, y) -> {
            g.fill(x, y, x + width, y + 14, 0xB0101820);
            Icons.draw(g, "target", x + 3, y + 2);
            g.text(font, words, x + 18, y + 3, 0xFFFFF080);
        });
    }

    /** The measuring values of the map speed, one small line each, below everything else at the top left. */
    private static Part messung(Font font) {
        List<String> lines = Messung.zeilen();
        int w = 0;
        for (String line : lines) w = Math.max(w, font.width(line));
        int width = w + 4, height = lines.size() * 10;
        return new Part(width, height, (g, x, y) -> {
            g.fill(x, y, x + width, y + height, 0x90101820);
            for (int i = 0; i < lines.size(); i++) g.text(font, lines.get(i), x + 2, y + 1 + i * 10, 0xFFC0D8E8);
        });
    }

    /** Sent (green, upwards) and received (blue, downwards) over the last minutes, two seconds per column, at the top right. */
    private static void network(GuiGraphicsExtractor g, Font font, int screen) {
        int columns = NetStats.SECONDS / 2, half = 16, w = columns + 4, x = screen - w - 4, y = 4;
        long now = System.currentTimeMillis() / 1000;
        long[][] values = new long[columns][2];
        long most = 1024; // an almost silent line stays flat
        for (int i = 0; i < columns; i++) {
            long[] a = NetStats.at(now, 2 * i + 1), b = NetStats.at(now, 2 * i + 2);
            values[i][0] = a[0] + b[0];
            values[i][1] = a[1] + b[1];
            most = Math.max(most, Math.max(values[i][0], values[i][1]));
        }
        double upRate = 0, downRate = 0;
        for (int ago = 1; ago <= 5; ago++) {
            long[] one = NetStats.at(now, ago);
            upRate += one[0] / 5.0;
            downRate += one[1] / 5.0;
        }
        long[] total = NetStats.total();
        String rate = "↑ " + NetStats.text(upRate) + "/s  ↓ " + NetStats.text(downRate) + "/s";
        String sum = "Σ ↑ " + NetStats.text(total[0]) + "  ↓ " + NetStats.text(total[1]);
        g.fill(x, y, x + w, y + 2 * half + 24, 0xB0101820);
        g.text(font, rate, x + 2, y + 2, 0xFFFFFFFF);
        int mid = y + 12 + half;
        g.fill(x + 2, mid, x + 2 + columns, mid + 1, 0xFF40505F);
        for (int i = 0; i < columns; i++) {
            int column = x + 2 + columns - 1 - i; // the newest on the right
            int up = (int) Math.ceil(values[i][0] * (double) half / most), down = (int) Math.ceil(values[i][1] * (double) half / most);
            if (up > 0) g.fill(column, mid - up, column + 1, mid, 0xFF60E080);
            if (down > 0) g.fill(column, mid + 1, column + 1, mid + 1 + down, 0xFF50B0FF);
        }
        g.text(font, sum, x + 2, y + 2 * half + 14, 0xFFB0C0D0);
    }
}
