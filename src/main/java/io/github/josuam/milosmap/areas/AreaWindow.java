package io.github.josuam.milosmap.areas;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Das Fenster rechts mit den Angaben zu einem Gebiet: Die Werkzeuge rufen es nach dem Markieren auf ({@link #show}). Hier
 * stehen auch seine Bildchen-Reihen für Art und Status; den Rest baut {@link AreaPanel}.
 */
public final class AreaWindow {
    private AreaWindow() {}

    public static void show(MapView view, String areaId) {
        AreaFeature.select(areaId);
        view.open(AreaPanel.ID);
        view.rebuild();
    }

    /** Die Arten als kleine Bilder ihrer Form, in der Farbe, die das Gebiet gerade hat. */
    static void arts(SidePanel panel, List<String> arts, String chosen, int color, Consumer<String> choose) {
        int step = INNER / arts.size();
        for (int i = 0; i < arts.size(); i++) {
            String art = arts.get(i);
            panel.row("area_art_" + art, PAD + i * step, step - 2, ROW, (g, x, y, w, hovered) -> {
                GuiStyle.button(g, x, y, w, ROW, hovered || art.equals(chosen), true);
                swatch(g, art, x + w / 2 - 8, y + 4, color);
                if (art.equals(chosen)) g.outline(x, y, w, ROW, GuiStyle.WHITE);
            }, at -> choose.accept(art), "milosmap_areas.art." + art);
        }
        panel.gap(ROW + GAP);
    }

    /** Die fünf Status als Farbfelder. */
    static void status(SidePanel panel, String chosen, Consumer<String> choose) {
        int step = INNER / AreaRules.STATUS.size();
        for (int i = 0; i < AreaRules.STATUS.size(); i++) {
            String status = AreaRules.STATUS.get(i);
            panel.row("area_status_" + status, PAD + i * step, step - 2, ROW, (g, x, y, w, hovered) -> {
                g.fill(x, y + 2, x + w, y + ROW - 2, status.equals(chosen) || hovered ? GuiStyle.WHITE : 0xFF000000);
                g.fill(x + 2, y + 4, x + w - 2, y + ROW - 4, 0xFF000000 | AreaRules.statusColor(status));
                if (status.equals("imbau")) io.github.josuam.milosmap.mapscreen.Icons.draw(g, "pickaxe", x + w / 2 - 6, y + 4, 0xFF202020);
            }, at -> choose.accept(status), "milosmap_areas.status." + status);
        }
        panel.gap(ROW + GAP);
    }

    private static void swatch(GuiGraphicsExtractor g, String art, int x, int y, int color) {
        int w = 16, h = 12, solid = 0xFF000000 | color;
        switch (art) {
            case "haus" -> {
                g.fill(x, y, x + w, y + h, 0xFF000000 | AreaRules.shade(color, 0.45));
                g.fill(x + 2, y + 2, x + w - 2, y + h - 2, solid);
            }
            case "feld" -> {
                g.outline(x, y, w, h, solid);
                for (int i = 0; i < w + h; i += 4) {
                    for (int k = 0; k < h; k++) {
                        if (i - k >= 0 && i - k < w) g.fill(x + i - k, y + k, x + i - k + 1, y + k + 1, solid);
                    }
                }
            }
            case "grundstueck" -> {
                for (int i = 0; i < w; i += 4) {
                    g.fill(x + i, y, x + i + 2, y + 2, solid);
                    g.fill(x + i, y + h - 2, x + i + 2, y + h, solid);
                }
                for (int i = 4; i < h - 2; i += 4) {
                    g.fill(x, y + i, x + 2, y + i + 2, solid);
                    g.fill(x + w - 2, y + i, x + w, y + i + 2, solid);
                }
            }
            case "platz" -> {
                g.fill(x, y, x + w, y + h, 0xFFEFE4CC);
                g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFD6C7A6);
            }
            default -> {
                g.fill(x, y, x + w, y + h, 0x40000000 | color);
                g.outline(x, y, w, h, solid);
            }
        }
    }
}
