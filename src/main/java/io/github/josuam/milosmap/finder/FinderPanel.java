package io.github.josuam.milosmap.finder;

import io.github.josuam.milosmap.MilosMapClient;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.feature.PanelTab;
import io.github.josuam.milosmap.inbox.InboxPanel;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.Points;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * Der Reiter „Finder“: ein Suchfeld und darunter die Treffer nach Entfernung. Ein Klick springt hin, der Brief rechts bereitet
 * eine Nachricht mit dem Fund vor.
 */
public final class FinderPanel extends PanelTab {
    private static final String T = "milosmap_finder.";
    private static final int LINE = 24, SEND = 18, MAIL = 500;

    private static String query = "";
    private int page, perPage = 5;

    public FinderPanel() {
        super("finder", T + "title", "search");
    }

    @Override
    public boolean available() {
        return MilosMapClient.worldKey() != null && !MilosMapClient.worldKey().isEmpty();
    }

    static void ask(String word) {
        query = word;
    }

    @Override
    public void leave(SidePanel panel) {
        FinderFeature.marking = null;
        FinderFeature.chosen = null;
    }

    @Override
    public void build(SidePanel panel) {
        FinderFeature.marking = query;
        panel.textBox(T + "hint", query, 40, typed -> {
            if (typed.equals(query)) return;
            query = typed;
            page = 0;
            FinderFeature.marking = typed;
            FinderFeature.chosen = null;
        });
        perPage = Math.max(3, (panel.viewHeight() - panel.y() - ROW - GAP) / (LINE + 2));
        // Die Zeilen lesen beim Zeichnen: beim Tippen wird nichts neu aufgebaut, das Feld behält die Eingabe.
        for (int i = 0; i < perPage; i++) {
            int row = i;
            panel.row("finder_hit" + i, PAD, INNER, LINE, (g, left, top, w, hovered) -> {
                List<FindStore.Find> hits = FinderFeature.results(query);
                page = Math.max(0, Math.min(page, (hits.size() - 1) / perPage));
                FindStore.Find f = hit(row);
                if (f == null) {
                    if (row == 0) g.text(panel.font(), SidePanel.text(T + "nothing"), left + 2, top + 3, GuiStyle.MUTED);
                    return;
                }
                GuiStyle.inset(g, left, top, w, LINE, hovered, f.equals(FinderFeature.chosen));
                String far = far(f);
                int wide = panel.font().width(far), room = Members.member() ? w - SEND - 6 : w - 8;
                g.text(panel.font(), panel.font().plainSubstrByWidth(FinderFeature.title(f), w - wide - 12), left + 4, top + 3, GuiStyle.WHITE);
                g.text(panel.font(), far, left + w - 4 - wide, top + 3, GuiStyle.ACCENT);
                String content = FinderFeature.content(f, query);
                String below = content.isEmpty() ? f.x() + " " + f.y() + " " + f.z() : content;
                g.text(panel.font(), panel.font().plainSubstrByWidth(below, room), left + 4, top + 13, GuiStyle.MUTED);
                if (Members.member()) Icons.draw(g, "send", left + w - SEND + 2, top + 10);
            }, at -> {
                FindStore.Find f = hit(row);
                if (f == null) return;
                // Unten rechts liegt der Brief.
                if (Members.member() && at > 1 - (double) SEND / INNER) send(panel, f);
                else show(panel, f);
            }, null);
            panel.gap(LINE + 2);
        }
        panel.halfButton("finder_back", "less", T + "back", () -> page--, () -> page > 0, false);
        panel.halfButton("finder_next", "more", T + "next", () -> page++,
                () -> (page + 1) * perPage < FinderFeature.results(query).size(), true);
        panel.gap(ROW + GAP);
    }

    private FindStore.Find hit(int row) {
        List<FindStore.Find> hits = FinderFeature.results(query);
        int index = page * perPage + row;
        return index < hits.size() ? hits.get(index) : null;
    }

    /** Die Entfernung, in einer anderen Dimension deren Name. */
    private static String far(FindStore.Find f) {
        var player = Minecraft.getInstance().player;
        if (player == null) return "";
        String here = MapStore.folderName(player.level().dimension().identifier().toString());
        if (!f.dimension().equals(here)) return dimension(f);
        return Math.round(Math.hypot(f.x() + 0.5 - player.getX(), f.z() + 0.5 - player.getZ())) + " m";
    }

    private static String dimension(FindStore.Find f) {
        String server = Points.dimensionOf(f.dimension());
        return server == null ? f.dimension() : SidePanel.text(T + server);
    }

    private static void show(SidePanel panel, FindStore.Find f) {
        FinderFeature.chosen = f;
        String server = Points.dimensionOf(f.dimension());
        if (server != null) panel.screen().jumpTo(server, f.x(), f.z());
        else if (f.dimension().equals(Names.dimensionOf(panel.screen().layer()))) panel.screen().centerBeside(f.x(), f.z());
    }

    /** Öffnet das Schreiben mit dem Fund als Text; an wen, wählt man dort. */
    private static void send(SidePanel panel, FindStore.Find f) {
        String content = FinderFeature.content(f, query);
        String text = SidePanel.text(T + "message", FinderFeature.title(f), String.valueOf(f.x()), String.valueOf(f.y()),
                String.valueOf(f.z()), dimension(f)) + (content.isEmpty() ? "" : ": " + content);
        InboxPanel.compose(text.length() > MAIL ? text.substring(0, MAIL - 1) + "…" : text);
        panel.show("inbox");
    }
}
