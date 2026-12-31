package io.github.josuam.milosmap.drawing;

import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Wo die Knöpfe beim Malen und Planen stehen und wie sie aussehen: an der Stelle des Malen-Knopfs steht „Zurück“, darüber die
 * Werkzeuge, links daneben Farbe, Stufe und Schalter. Ist rechts ein Fenster offen, rückt alles links neben dieses.
 */
final class ToolRail {
    static final int BUTTON = 20, STEP = 22;
    /** So weit bleibt oben Platz (Koordinaten und Tageszeit). */
    private static final int TOP = 24;

    /** Ein Knopf an seiner Stelle. */
    record Button(String id, int x, int y) {
        boolean covers(double px, double py) {
            return px >= x && px < x + BUTTON && py >= y && py < y + BUTTON;
        }
    }

    /** Wie ein Knopf aussieht: Symbol, oder Farbfeld, oder Zahl; dazu der Hinweis. */
    record Face(String symbol, String color, String number, boolean chosen, boolean team, boolean enabled, String words) {}

    private ToolRail() {}

    /** Die Knöpfe dieses Modus; {@code team}: auch die orangen Werkzeuge. */
    static List<Button> layout(MapView view, Toolbar.Mode mode, boolean team) {
        List<Button> buttons = new ArrayList<>();
        int[] rail = view.rail("draw");
        if (rail == null) return buttons;
        if (mode == Toolbar.Mode.OFF) {
            buttons.add(new Button("draw", rail[0], rail[1]));
            return buttons;
        }
        int x = column(view, rail[0]);
        // Ein breites Fenster lässt nur die Spalte rechts frei: dann bleibt nur „Zurück“.
        if (x < 0) {
            buttons.add(new Button("back", rail[0], rail[1]));
            return buttons;
        }
        int y = rail[1];
        add(buttons, x, y, "back", 0, 0);
        add(buttons, x, y, "undo", 2, 0);
        if (mode == Toolbar.Mode.PAINT) {
            add(buttons, x, y, "planner", 1, 0);
            add(buttons, x, y, "boards", 0, 1);
            add(buttons, x, y, "hide", 1, 1);
            add(buttons, x, y, "eraser", 0, 2);
            add(buttons, x, y, "pen", 0, 3);
            add(buttons, x, y, "pen.color", 1, 3);
            add(buttons, x, y, "line", 0, 4);
            add(buttons, x, y, "line.color", 1, 4);
            return buttons;
        }
        add(buttons, x, y, "web", 1, 0);
        int row = 1;
        for (PlanTool tool : PlanTool.values()) {
            if (tool == PlanTool.NONE || tool.team()) continue;
            String id = tool.name().toLowerCase(java.util.Locale.ROOT);
            add(buttons, x, y, id, 0, row);
            if (tool.colored()) add(buttons, x, y, id + ".color", 1, row);
            if (tool == PlanTool.AREA) add(buttons, x, y, "corners", 2, row);
            if (tool == PlanTool.WAND) add(buttons, x, y, "level", 1, row);
            row++;
        }
        if (!team) return buttons;
        // Reicht die Höhe nicht, stehen die Team-Werkzeuge links daneben.
        boolean beside = y - (row + 2) * STEP < TOP;
        int up = beside ? 1 : row;
        for (PlanTool tool : PlanTool.values()) {
            if (tool.team()) add(buttons, x, y, tool.name().toLowerCase(java.util.Locale.ROOT), beside ? 3 : 0, up++);
        }
        return buttons;
    }

    private static void add(List<Button> buttons, int x, int y, String id, int left, int up) {
        buttons.add(new Button(id, x - left * STEP, y - up * STEP));
    }

    /** Die rechte Spalte der Werkzeuge; {@code -1}: kein Platz neben dem offenen Fenster. */
    private static int column(MapView view, int rail) {
        if (!(view instanceof MapScreen screen) || screen.section().equals("none")) return rail;
        int y = view.height() / 2, x = rail - 1;
        while (x > 0 && !screen.covered(x, y)) x--;
        if (x <= 0) return rail;
        while (x > 0 && screen.covered(x - 1, y)) x--;
        int beside = x - BUTTON - 4;
        return beside - 3 * STEP < 0 ? -1 : beside;
    }

    static void draw(GuiGraphicsExtractor g, MapView view, Button button, Face face, boolean over) {
        int x = button.x(), y = button.y();
        if (face.color() != null) {
            GuiStyle.button(g, x, y, BUTTON, BUTTON, over || face.chosen(), true);
            g.fill(x + 4, y + 4, x + 16, y + 16, 0xFF000000);
            g.fill(x + 5, y + 5, x + 15, y + 15, Colors.argb(face.color()));
        } else if (face.number() != null) {
            GuiStyle.button(g, x, y, BUTTON, BUTTON, over, true);
            g.text(view.font(), face.number(), x + (BUTTON - view.font().width(face.number())) / 2, y + 6, GuiStyle.WHITE, true);
        } else if (!face.enabled()) {
            GuiStyle.button(g, x, y, BUTTON, BUTTON, false, false);
            Icons.draw(g, face.symbol(), x + 4, y + 4, 0xFF707070);
        } else if (face.team()) {
            GuiStyle.teamButton(g, x, y, face.symbol(), over, face.chosen());
            if (face.chosen()) GuiStyle.teamMark(g, x, y, BUTTON, BUTTON);
        } else GuiStyle.iconButton(g, x, y, face.symbol(), over, face.chosen());
    }

    /** Der Hinweis links neben dem Knopf, damit die Knöpfe darüber frei bleiben. */
    static void tooltip(GuiGraphicsExtractor g, MapView view, Button button, String words) {
        GuiStyle.tooltip(g, view.font(), words, button.x() - view.font().width(words) - 12, button.y() + 3, view.width(), view.height());
    }

    /** Name eines Werkzeugs oder Schalters. */
    static String words(String key) {
        return SidePanel.text("milosmap_drawing." + key);
    }
}
