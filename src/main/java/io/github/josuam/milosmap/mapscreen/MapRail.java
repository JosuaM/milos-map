package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.stats.StatsFeature;
import io.github.josuam.milosmap.gallery.GalleryScreen;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.ShareScreen;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import static io.github.josuam.milosmap.mapscreen.GuiStyle.inside;
import static io.github.josuam.milosmap.mapscreen.GuiStyle.text;

/**
 * Die Spalte am rechten Rand (Wegpunkte, Aufgaben, Zeichnen, Postfach, Verwaltung) und der kleine Knopf in der Ecke, hinter
 * dem alles Übrige liegt.
 */
final class MapRail {
    /** Die Spalte rechts von unten nach oben; die Ecke darunter gehört dem kleinen Knopf für den Rest. */
    private static final List<String> RAIL = List.of("settings", "waypoints", "tasks", "finder", "draw", "inbox", "admin");
    private static final List<String> MORE = List.of("share", "help", "gallery", "stats");
    private static final int ICON = 20, ICON_GAP = 4;
    /** Die unterste Stelle der Spalte liegt so viel höher als die Ecke. */
    private static final int RAIL_LIFT = 32;

    private final MapScreen screen;
    private final SidePanel panel;
    /** Ob der Knopf in der Ecke seine Reihe zeigt. */
    private boolean moreOpen;

    MapRail(MapScreen screen, SidePanel panel) {
        this.screen = screen;
        this.panel = panel;
    }

    void toggleMore() {
        moreOpen = !moreOpen;
    }

    /** Klappt die Reihe der Ecke zu. {@code false}: Sie war zu. */
    boolean close() {
        if (!moreOpen) return false;
        moreOpen = false;
        return true;
    }

    /** Linke obere Ecke des Knopfs dieser Kennung in der Spalte, oder {@code null}. */
    int[] position(String id) {
        int slot = 0;
        for (String item : RAIL) {
            if (!available(item)) continue;
            if (item.equals(id)) return new int[] {screen.width - SidePanel.RAIL + 2, screen.height - 6 - ICON - RAIL_LIFT - slot * (ICON + ICON_GAP)};
            slot++;
        }
        return null;
    }

    private boolean available(String id) {
        if (MapScreen.noMap() && !id.equals("settings")) return false;
        if (id.equals("draw")) return Settings.enabled && MilosMapClient.store() != null;
        if (id.equals("stats")) return Settings.enabled && MilosMapClient.store() != null;
        return tab(id) != null;
    }

    private PanelTab tab(String id) {
        for (PanelTab tab : panel.tabs()) if (tab.id().equals(id)) return tab;
        return null;
    }

    /** Die Plätze der Reihe neben dem Knopf in der Ecke, nach links. */
    private List<String> moreItems() {
        List<String> items = new ArrayList<>();
        for (String id : MORE) {
            boolean there = switch (id) {
                case "gallery" -> MilosMapClient.store() != null && !MapScreen.noMap();
                case "share" -> !MapScreen.noMap();
                case "stats" -> available("stats");
                default -> tab(id) != null;
            };
            if (there) items.add(id);
        }
        return items;
    }

    private int[] corner() {
        return new int[] {screen.width - SidePanel.RAIL + 2, screen.height - 6 - ICON};
    }

    /** Mitte des geöffneten 3-Punkte-Eintrags in Bildschirm-x, oder -1, wenn der Eintrag fehlt. */
    int moreX(String id) {
        int index = moreItems().indexOf(id);
        return index < 0 ? -1 : corner()[0] - (index + 1) * (ICON + ICON_GAP) + ICON / 2;
    }

    void draw(GuiGraphicsExtractor g, int mx, int my) {
        String tip = null;
        int rowTip = -1;
        for (String id : RAIL) {
            int[] at = position(id);
            PanelTab tab = tab(id);
            if (at == null || tab == null) continue;
            boolean over = inside(mx, my, at[0], at[1], ICON, ICON);
            if (tab.team()) GuiStyle.teamButton(g, at[0], at[1], tab.symbol(), over, panel.shows(tab));
            else GuiStyle.iconButton(g, at[0], at[1], tab.symbol(), over, panel.shows(tab));
            tab.decorate(g, at[0], at[1]);
            if (over) tip = text(tab.titleKey());
        }
        int[] corner = corner();
        boolean over = inside(mx, my, corner[0], corner[1], ICON, ICON);
        // Dezent: erst unter der Maus ein richtiger Knopf.
        if (over || moreOpen) GuiStyle.iconButton(g, corner[0], corner[1], "dots", over, moreOpen);
        else {
            g.fill(corner[0], corner[1], corner[0] + ICON, corner[1] + ICON, 0x60101010);
            Icons.draw(g, "dots", corner[0] + 4, corner[1] + 4);
        }
        if (!moreOpen && !MapScreen.noMap()) connectionDot(g, corner[0], corner[1]);
        if (moreOpen) {
            List<String> items = moreItems();
            for (int i = 0; i < items.size(); i++) {
                int x = corner[0] - (i + 1) * (ICON + ICON_GAP);
                boolean hover = inside(mx, my, x, corner[1], ICON, ICON);
                PanelTab tab = tab(items.get(i));
                String item = items.get(i);
                boolean connect = item.equals("share");
                String symbol = tab != null ? tab.symbol() : connect ? "share" : item.equals("stats") ? "stats" : "camera";
                GuiStyle.iconButton(g, x, corner[1], symbol, hover, tab != null && panel.shows(tab));
                if (tab != null) tab.decorate(g, x, corner[1]);
                if (connect) connectionDot(g, x, corner[1]);
                if (hover) {
                    tip = tab != null ? text(tab.titleKey())
                            : text(connect ? "milos_map.share.title" : item.equals("stats") ? StatsFeature.menuKey() : "milos_map.button.gallery");
                    rowTip = x + ICON / 2;
                }
            }
        }
        if (tip == null) return;
        if (rowTip >= 0) GuiStyle.tooltip(g, screen.font(), tip, rowTip - screen.font().width(tip) / 2 - 4, corner[1] - 17, screen.width, screen.height);
        else GuiStyle.tooltip(g, screen.font(), tip, mx - screen.font().width(tip) - 12, my - 6, screen.width, screen.height);
    }

    /** Der Punkt am Symbol: grün, solange gesendet wird, gelb verbunden ohne Gebiet, grau aus. */
    private static void connectionDot(GuiGraphicsExtractor g, int x, int y) {
        int dot = ShareClient.working() ? 0xFF40E060 : ShareConfig.enabled ? 0xFFE0C040 : 0xFF707070;
        g.fill(x + 14, y + 14, x + 18, y + 18, dot);
        g.outline(x + 13, y + 13, 6, 6, 0xFF101010);
    }

    /** Tut, was der Knopf dieser Kennung tut. */
    boolean press(String id) {
        moreOpen = false;
        if (id.equals("share")) {
            Minecraft.getInstance().setScreenAndShow(new ShareScreen(screen));
            return true;
        }
        if (id.equals("gallery")) {
            if (MilosMapClient.store() == null) return false;
            Minecraft.getInstance().setScreenAndShow(new GalleryScreen(screen));
            return true;
        }
        if (id.equals("stats")) {
            if (!available(id)) return false;
            StatsFeature.show();
            return true;
        }
        PanelTab tab = tab(id);
        if (tab == null) return false;
        DrawingFeature.closeTools();
        panel.show(panel.shows(tab) ? "" : id);
        return true;
    }

    /** Ein Linksklick auf Spalte oder Ecke. */
    boolean click(double x, double y) {
        // Zeichnen aus einem breiten Fenster heraus: erst das Fenster schließen, die Werkzeuge kommen danach.
        int[] draw = position("draw");
        if (draw != null && screen.wideWindow() && inside(x, y, draw[0], draw[1], ICON, ICON)) panel.close();
        for (String id : RAIL) {
            int[] at = position(id);
            if (at == null || id.equals("draw") || !inside(x, y, at[0], at[1], ICON, ICON)) continue;
            GuiStyle.clickSound();
            press(id);
            return true;
        }
        int[] corner = corner();
        if (inside(x, y, corner[0], corner[1], ICON, ICON)) {
            GuiStyle.clickSound();
            moreOpen = !moreOpen;
            return true;
        }
        if (moreOpen) {
            List<String> items = moreItems();
            for (int i = 0; i < items.size(); i++) {
                if (!inside(x, y, corner[0] - (i + 1) * (ICON + ICON_GAP), corner[1], ICON, ICON)) continue;
                GuiStyle.clickSound();
                press(items.get(i));
                return true;
            }
            moreOpen = false;
        }
        return false;
    }
}
