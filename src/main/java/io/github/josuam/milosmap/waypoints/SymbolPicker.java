package io.github.josuam.milosmap.waypoints;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Die Symbolwahl der Formulare: eine Zeile, die aufklappt. Darin die festen Symbole und eine Suche über alle Blöcke und
 * Gegenstände; jedes davon kann ein Symbol sein.
 */
public final class SymbolPicker {
    private static final int CELL = 20, COLUMNS = INNER / CELL, FOUND_ROWS = 2;
    private boolean open;
    private String query = "", foundFor;
    private List<String> found = List.of();

    public void build(SidePanel panel, String id, String chosen, Consumer<String> set) {
        String value = chosen == null ? "" : chosen;
        String name = value.isEmpty() ? SidePanel.text("milosmap_waypoints.category.none") : Symbols.name(value);
        String label = SidePanel.text("milosmap_waypoints.symbol", name);
        panel.row(id, PAD, INNER, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered, true);
            if (Symbols.has(value)) Symbols.draw(g, value, x + 3, y + 2, 16);
            g.text(panel.font(), panel.font().plainSubstrByWidth(label, w - 26), x + 22, y + 6, GuiStyle.WHITE);
        }, at -> {
            open = !open;
            panel.rebuild();
        }, null);
        panel.gap(ROW + GAP);
        if (!open) return;
        List<String> fixed = new ArrayList<>();
        fixed.add("");
        fixed.addAll(Symbols.keys());
        for (int i = 0; i < fixed.size(); i++) {
            String key = fixed.get(i);
            cell(panel, id + "_fixed" + i, i % COLUMNS, () -> key, value, set);
            if (i % COLUMNS == COLUMNS - 1 || i == fixed.size() - 1) panel.gap(CELL);
        }
        panel.gap(GAP);
        // Nicht neu aufbauen beim Tippen: die Felder darunter lesen die Treffer beim Zeichnen.
        panel.textBox("milosmap_waypoints.symbol_search", query, 40, typed -> query = typed);
        for (int i = 0; i < FOUND_ROWS * COLUMNS; i++) {
            int index = i;
            cell(panel, id + "_found" + i, i % COLUMNS, () -> {
                if (!query.equals(foundFor)) {
                    foundFor = query;
                    found = Symbols.search(query, FOUND_ROWS * COLUMNS);
                }
                return index < found.size() ? found.get(index) : null;
            }, value, set);
            if (i % COLUMNS == COLUMNS - 1) panel.gap(CELL);
        }
        panel.gap(GAP);
    }

    private void cell(SidePanel panel, String id, int column, java.util.function.Supplier<String> key, String chosen, Consumer<String> set) {
        panel.row(id, PAD + column * CELL, CELL, CELL, (g, x, y, w, hovered) -> {
            String symbol = key.get();
            if (symbol == null) return;
            GuiStyle.inset(g, x, y, CELL, CELL, hovered, symbol.equals(chosen));
            if (symbol.isEmpty()) g.text(panel.font(), "–", x + 7, y + 6, GuiStyle.MUTED);
            else Symbols.draw(g, symbol, x + 2, y + 2, 16);
        }, at -> {
            String symbol = key.get();
            if (symbol == null) return;
            set.accept(symbol);
            open = false;
            query = "";
            panel.rebuild();
        }, null);
    }
}
