package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.search.MapSearch;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import static io.github.josuam.milosmap.mapscreen.GuiStyle.clamp;
import static io.github.josuam.milosmap.mapscreen.GuiStyle.inside;

/** Das ausgewählte Rechteck: Aufziehen mit der rechten Taste, Zeichnen und der Knopf zum Abwählen. */
final class MapSelection {
    private static final int CLOSE = 9;

    private final MapScreen screen;
    private final MapViewport view;
    private boolean dragging;
    /** Where the right button went down, and the selection it may replace; a short press opens the menu instead. */
    private double startX, startY;
    private int[] before;
    private boolean moved;

    MapSelection(MapScreen screen, MapViewport view) {
        this.screen = screen;
        this.view = view;
    }

    static void clear() {
        Settings.selection = null;
        Settings.save();
    }

    /** Ob diese Stelle des Schirms in der Auswahl liegt. */
    boolean contains(double x, double y) {
        int[] sel = Settings.selection;
        if (sel == null) return false;
        int[] at = view.pointedBlock(x, y);
        return at[0] >= Math.min(sel[0], sel[2]) && at[0] <= Math.max(sel[0], sel[2])
                && at[1] >= Math.min(sel[1], sel[3]) && at[1] <= Math.max(sel[1], sel[3]);
    }

    // ----- Aufziehen -----------------------------------------------------------------------------------------------------

    /** Die rechte Taste ging auf der Karte nach unten. */
    void start(double x, double y) {
        dragging = true;
        moved = false;
        startX = x;
        startY = y;
        before = Settings.selection;
    }

    boolean dragging() { return dragging; }

    /** Zieht das Rechteck auf; bis {@code from} Bildpunkte Bewegung zählt noch als Klick. */
    void dragTo(double x, double y, int from) {
        // A shaking hand is still a click; only from here on it is a rectangle.
        if (!moved && Math.abs(x - startX) < from && Math.abs(y - startY) < from) return;
        moved = true;
        int[] a = view.pointedBlock(startX, startY), b = view.pointedBlock(x, y);
        Settings.selection = new int[] {a[0], a[1], b[0], b[1]};
    }

    /** Die rechte Taste ist los: Ein Rechteck bekommt sein Menü, ein kurzer Druck das Menü der Stelle. */
    void finish(double x, double y, MapContextMenu menu) {
        dragging = false;
        // Ist das Rausrender-Fenster offen, zieht man nur die Auswahl: kein Mausmenü darüber.
        boolean rendering = "picture".equals(screen.section());
        if (rendering && !moved) {
            Settings.selection = before;
        } else if (moved) {
            Settings.save();
            // Mit Esc oder dem × während des Ziehens ist das Rechteck schon weg: dann auch kein Menü dazu.
            if (!rendering && Settings.selection != null) menu.open(x, y, true);
        } else {
            Settings.selection = before;
            menu.open(startX, startY, false);
        }
    }

    // ----- Zeichnen und abwählen -----------------------------------------------------------------------------------------

    void draw(GuiGraphicsExtractor g) {
        int[] sel = Settings.selection;
        if (sel != null) screen.frame(g, sel[0], sel[1], sel[2], sel[3], 0xFF40A0FF, 0x3340A0FF);
    }

    /** Der Knopf zum Abwählen an der rechten oberen Ecke der Auswahl, immer im Bild; {@code null} ohne sichtbare Auswahl. */
    private int[] closeButton() {
        int[] sel = Settings.selection;
        if (sel == null) return null;
        int x1 = Math.min(sel[0], sel[2]), x2 = Math.max(sel[0], sel[2]) + 1, z1 = Math.min(sel[1], sel[3]), z2 = Math.max(sel[1], sel[3]) + 1;
        double[] corner = screen.place(x2, z1);
        double left = screen.place(x1, z1)[0], right = corner[0], top = corner[1], bottom = screen.place(x2, z2)[1];
        if (right < 0 || left > screen.width || bottom < 0 || top > screen.height) return null;
        return new int[] {clamp((int) Math.round(right) + 3, 2, screen.width - SidePanel.RAIL - CLOSE - 4),
                clamp((int) Math.round(top) - CLOSE - 3, LayerBar.TOP + LayerBar.BUTTON + 2, screen.height - CLOSE - 2 - MapSearch.BOX - 8)};
    }

    void drawClose(GuiGraphicsExtractor g, int mx, int my) {
        int[] at = closeButton();
        if (at == null) return;
        boolean over = inside(mx, my, at[0], at[1], CLOSE, CLOSE);
        g.fill(at[0], at[1], at[0] + CLOSE, at[1] + CLOSE, over ? 0xF4101010 : 0xC0101010);
        g.outline(at[0], at[1], CLOSE, CLOSE, over ? 0xFFFFFFFF : 0xFF40A0FF);
        g.text(screen.font(), "×", at[0] + (CLOSE - screen.font().width("×")) / 2 + 1, at[1] + 1, GuiStyle.WHITE);
    }

    boolean overClose(double x, double y) {
        int[] close = closeButton();
        return close != null && inside(x, y, close[0], close[1], CLOSE, CLOSE);
    }
}
