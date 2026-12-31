package io.github.josuam.milosmap.waypoints;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Members;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Im aufgeklappten Set: Linienart und Dicke, mit denen seine Gebiete gezeichnet werden; alles als Bildchen. */
final class SetStyleRows {
    private SetStyleRows() {}

    /** Der Haken rechts in der Kopfzeile: ob das Set mit Wegpunkten, Gebieten und Häusern auf der Karte liegt. */
    static void shown(SidePanel panel, String id, int offset) {
        boolean on = !SetStyles.hidden(id);
        panel.row("wp_on_" + id, offset, 20, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered, true);
            g.fill(x + 4, y + 4, x + 16, y + 16, 0xFF303030);
            g.outline(x + 4, y + 4, 12, 12, on ? GuiStyle.GOOD : 0xFF101010);
            if (on) Icons.draw(g, "check", x + 4, y + 4, GuiStyle.GOOD);
        }, at -> {
            SetStyles.flip(id);
            panel.rebuild();
        }, on ? "milosmap_waypoints.set_on_tip" : "milosmap_waypoints.set_off_tip");
    }

    static void build(SidePanel panel, String id) {
        SetStyles.Style style = SetStyles.of(id);
        if (style == null || style.shared() && !(Members.team() && Members.has("gebietssets"))) return;
        int step = INNER / AreaRules.LINES.size();
        for (int i = 0; i < AreaRules.LINES.size(); i++) {
            String line = AreaRules.LINES.get(i);
            panel.row("wp_line_" + id + "_" + line, PAD + i * step, step - 2, ROW, (g, x, y, w, hovered) -> {
                GuiStyle.button(g, x, y, w, ROW, hovered || line.equals(style.line()), true);
                sample(g, line, x + 5, y + ROW / 2 - 1, w - 10);
            }, at -> SetStyles.line(style, line.equals(style.line()) ? "" : line, style.width(), panel::rebuild),
                    "milosmap_areas.line." + line);
            if (style.shared()) panel.team();
        }
        panel.gap(ROW + GAP);
        int narrow = INNER / AreaRules.THICKEST;
        for (int i = 1; i <= AreaRules.THICKEST; i++) {
            int width = i;
            panel.row("wp_thick_" + id + "_" + i, PAD + (i - 1) * narrow, narrow - 2, ROW, (g, x, y, w, hovered) -> {
                GuiStyle.button(g, x, y, w, ROW, hovered || width == style.width(), true);
                g.fill(x + 5, y + (ROW - width) / 2, x + w - 5, y + (ROW - width) / 2 + width, GuiStyle.WHITE);
            }, at -> SetStyles.line(style, style.line(), width == style.width() ? 0 : width, panel::rebuild),
                    "milosmap_areas.thickness");
            if (style.shared()) panel.team();
        }
        panel.gap(ROW + GAP);
    }

    private static void sample(GuiGraphicsExtractor g, String line, int x, int y, int w) {
        switch (line) {
            case "gestrichelt" -> {
                for (int at = 0; at < w; at += 8) g.fill(x + at, y, x + Math.min(w, at + 5), y + 2, GuiStyle.WHITE);
            }
            case "gepunktet" -> {
                for (int at = 0; at < w; at += 4) g.fill(x + at, y, x + Math.min(w, at + 2), y + 2, GuiStyle.WHITE);
            }
            case "schraffiert" -> {
                for (int at = 0; at + 8 <= w; at += 5) {
                    for (int i = 0; i < 8; i++) g.fill(x + at + i, y + 4 - i, x + at + i + 1, y + 6 - i, GuiStyle.WHITE);
                }
            }
            default -> g.fill(x, y, x + w, y + 2, GuiStyle.WHITE);
        }
    }
}
