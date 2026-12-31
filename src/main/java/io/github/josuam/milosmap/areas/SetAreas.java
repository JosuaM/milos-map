package io.github.josuam.milosmap.areas;

import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;

import com.google.gson.JsonObject;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.mapscreen.Icons;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.waypoints.Points;
import io.github.josuam.milosmap.waypoints.SetStyles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Alle Gebiete im Reiter „Wegpunkte“: die eines Sets in dessen Karte, der Rest (und Angefangenes) unter „Ohne Set“. Ein Klick
 * holt eines in die Mitte, daneben Auge, Bearbeiten (Name) und Löschen.
 */
public final class SetAreas {
    private record Entry(Area area, String dimension) {}

    private static final int TALL = 22, BUTTONS = 3 * 23;
    /** Steht in den aufgeklappten Sets, wenn „Ohne Set“ zugeklappt ist: Von selbst ist es offen. */
    private static final String CLOSED = "areas.closed";
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private SetAreas() {}

    private static List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();
        for (String dimension : List.of(Points.OVERWORLD, Points.NETHER, Points.END)) {
            for (Area area : AreaBook.all(dimension)) entries.add(new Entry(area, dimension));
        }
        return entries;
    }

    private static List<Entry> in(String set) {
        return entries().stream().filter(e -> e.area().set().equals(set)).sorted(order()).toList();
    }

    /** Ohne Set oder in einem, das es hier nicht (mehr) gibt. */
    private static List<Entry> loose() {
        return entries().stream().filter(e -> SetStyles.of(e.area().set()) == null).sorted(order()).toList();
    }

    /** Eigene zuerst, dann nach Name; „Gebiet 9“ vor „Gebiet 10“. */
    private static Comparator<Entry> order() {
        return Comparator.<Entry, Boolean>comparing(e -> !(e.area().local() || e.area().creator().equals(AreaBook.me())))
                .thenComparing(e -> NUMBER.matcher(name(e.area())).replaceAll(m -> "0".repeat(Math.max(0, 8 - m.group().length())) + m.group()),
                        String.CASE_INSENSITIVE_ORDER);
    }

    public static int count(String set) {
        return in(set).size();
    }

    /** Ändert sich mit allem, was die Liste zeigt und nicht vom Kartenserver kommt. */
    public static String state() {
        return AreaBook.state();
    }

    public static void rows(SidePanel panel, String set) {
        for (Entry entry : in(set)) row(panel, entry);
    }

    /** Der Kasten „Ohne Set“: oben Angefangenes, darunter die Gebiete; fehlt, wenn es beides nicht gibt. */
    public static void loose(SidePanel panel, Set<String> open) {
        List<Entry> entries = loose();
        List<AreaBook.Draft> drafts = AreaBook.drafts();
        if (entries.isEmpty() && drafts.isEmpty()) return;
        boolean expanded = !open.contains(CLOSED);
        String words = SidePanel.text("milosmap_areas.loose", entries.size() + drafts.size());
        int mark = panel.mark(), top = panel.y();
        panel.row("wp_loose", PAD, INNER, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, ROW, hovered || expanded, true);
            Icons.draw(g, expanded ? "down" : "more", x + 3, y + 4);
            Icons.draw(g, "area", x + 16, y + 4);
            g.text(panel.font(), words, x + 32, y + 6, GuiStyle.WHITE);
        }, at -> {
            if (!open.remove(CLOSED)) open.add(CLOSED);
        }, null);
        panel.gap(ROW + GAP);
        if (expanded) {
            for (AreaBook.Draft draft : drafts) draft(panel, draft);
            for (Entry entry : entries) row(panel, entry);
        }
        panel.card(mark, top, expanded);
    }

    private static void row(SidePanel panel, Entry entry) {
        Area area = entry.area();
        boolean here = entry.dimension().equals(shown(panel)), off = AreaBook.off(area.id()) || SetStyles.hidden(area.set());
        int status = AreaRules.statusColor(area.status());
        int color = 0xFF000000 | (status >= 0 ? status : area.color() >= 0 ? area.color() : 0xFFFFFF);
        int[] box = Areas.bounds(area.rings());
        line(panel, "wp_area_" + area.id(), INNER - 8 - BUTTONS, name(area),
                where(panel, box, entry.dimension(), AreaBook.thisWorld(area.object())), color, here && !off, () -> show(panel, entry, box));
        panel.icon("wp_area_eye_" + area.id(), PAD + INNER - 66, off ? "hide" : "view", off ? "milosmap_areas.show" : "milosmap_areas.hide", () -> {
            if (SetStyles.hidden(area.set())) SetStyles.flip(area.set());
            else AreaBook.flip(area.id());
        });
        panel.icon("wp_area_edit_" + area.id(), PAD + INNER - 43, "edit", "milosmap_areas.edit",
                () -> AreaWindow.show((MapView) panel.screen(), area.id()));
        if (AreaBook.mayDelete(area)) {
            delete(panel, "wp_area_delete_" + area.id(), () -> AreaBook.delete(area, () -> {
                if (AreaFeature.selected().equals(area.id())) AreaFeature.select("");
                panel.rebuild();
            }, AreaFeature::say));
        }
        panel.gap(TALL + GAP);
    }

    /**
     * Ein angefangenes Gebiet: weiterzeichnen (wenn das Werkzeug das kann) oder ab drei Ecken gleich anlegen. Mit „Stufen“
     * nur, wenn das Werkzeug die Form dazu liefert, sonst bekäme es gerade Kanten.
     */
    private static void draft(SidePanel panel, AreaBook.Draft draft) {
        int[] box = Areas.bounds(List.of(draft.corners()));
        boolean own = draft.color() != null && draft.color().matches("#[0-9a-fA-F]{6}");
        line(panel, "wp_" + draft.id(), INNER - 8 - BUTTONS, SidePanel.text("milosmap_areas.draft", draft.corners().size()),
                where(panel, box, draft.dimension(), true), own ? 0xFF000000 | Integer.parseInt(draft.color().substring(1), 16) : 0xFFFFD93D,
                draft.dimension().equals(shown(panel)), () -> jump(panel, draft.dimension(), box));
        if (AreaBook.resume != null) {
            panel.icon("wp_resume_" + draft.id(), PAD + INNER - 66, "edit", "milosmap_areas.draft_resume", () -> {
                jump(panel, draft.dimension(), box);
                AreaBook.resume.accept((MapView) panel.screen(), draft.id());
            });
        }
        if (draft.corners().size() >= 3 && (!draft.steps() || AreaBook.stairs != null)) {
            panel.icon("wp_finish_" + draft.id(), PAD + INNER - 43, "check", "milosmap_areas.draft_finish", () -> AreaBook.create(draft.dimension(),
                    AreaPanel.lastVisibility(), SidePanel.text("milosmap_areas.new", AreaBook.all(draft.dimension()).size() + 1),
                    own ? draft.color() : DrawingFeature.chosenColor(), List.of(draft.steps() ? AreaBook.stairs.apply(draft.corners()) : draft.corners()),
                    null, id -> {
                        AreaBook.deleteDraft(draft.id());
                        panel.rebuild();
                    }, AreaFeature::say));
        }
        delete(panel, "wp_delete_" + draft.id(), () -> AreaBook.deleteDraft(draft.id()));
        panel.gap(TALL + GAP);
    }

    private static void line(SidePanel panel, String id, int width, String name, String where, int color, boolean bright, Runnable press) {
        panel.row(id, PAD + 8, width, TALL, (g, x, y, w, hovered) -> {
            GuiStyle.button(g, x, y, w, TALL, hovered, true);
            Icons.draw(g, "area", x + 4, y + 5, color);
            g.text(panel.font(), panel.font().plainSubstrByWidth(name, w - 24), x + 20, y + 3, bright ? GuiStyle.WHITE : 0xFF909090);
            g.text(panel.font(), panel.font().plainSubstrByWidth(where, w - 24), x + 20, y + 12, GuiStyle.MUTED);
        }, at -> press.run(), null);
    }

    /** Löschen fragt nach: Der erste Klick rahmt den Knopf rot, der zweite löscht. */
    private static void delete(SidePanel panel, String id, Runnable action) {
        panel.row(id, PAD + INNER - 20, 20, ROW, (g, x, y, w, hovered) -> {
            GuiStyle.iconButton(g, x, y, "delete", hovered || panel.asked(id), false);
            if (panel.asked(id)) g.outline(x, y, w, ROW, 0xFFFF6060);
        }, at -> {
            if (panel.secondClick(id)) action.run();
        }, panel.asked(id) ? "milos_map.panel.sure" : "milosmap_areas.delete");
    }

    private static String name(Area area) {
        if (!area.name().isEmpty()) return area.name();
        return !area.owner().isEmpty() ? area.owner() : SidePanel.text("milosmap_areas.art." + area.art());
    }

    /** Größe und Ort, dazu die andere Dimension oder Welt. */
    private static String where(SidePanel panel, int[] box, String dimension, boolean thisWorld) {
        String words = (box[2] - box[0]) + "×" + (box[3] - box[1]) + " · " + (box[0] + box[2]) / 2 + " " + (box[1] + box[3]) / 2;
        if (!dimension.equals(shown(panel))) words = SidePanel.text("milosmap_waypoints.dim." + dimension) + " · " + words;
        return thisWorld ? words : SidePanel.text("milosmap_areas.other_world") + " · " + words;
    }

    private static String shown(SidePanel panel) {
        return Points.dimensionOf(((MapView) panel.screen()).layer());
    }

    private static void jump(SidePanel panel, String dimension, int[] box) {
        int x = (box[0] + box[2]) / 2, z = (box[1] + box[3]) / 2;
        if (dimension.equals(shown(panel))) panel.screen().centerBeside(x + 0.5, z + 0.5);
        else panel.screen().jumpTo(dimension, x, z);
    }

    /** Hinspringen und alles einschalten, was das Gebiet verstecken würde; es blinkt kurz. */
    private static void show(SidePanel panel, Entry entry, int[] box) {
        Area area = entry.area();
        if (AreaBook.off(area.id())) AreaBook.flip(area.id());
        if (SetStyles.hidden(area.set())) SetStyles.flip(area.set());
        Settings.setOption(AreaFeature.SHOWN, null);
        if (area.group() == AreaRules.Group.PLAN) Settings.setOption(AreaFeature.PLAN, null);
        if (Area.fromWeb(area.object()) && !AreaBook.webShown()) AreaBook.toggleWeb();
        jump(panel, entry.dimension(), box);
        AreaPainter.flash(area.id());
    }

    /**
     * Eine neue Set-Farbe wird auch die seiner Gebiete, soweit sie die alte trugen (ohne alte: alle). Gespeichert wird sie am
     * Gebiet, weil ältere Mods nur Gebiete mit eigener Farbe zeigen.
     */
    public static void recolor(String set, String before, String after) {
        if (!after.matches("#[0-9a-fA-F]{6}") || after.equalsIgnoreCase(before)) return;
        for (Entry entry : in(set)) {
            Area area = entry.area();
            boolean followed = before.isEmpty() || area.color() < 0 || AreaBook.color(area).equalsIgnoreCase(before);
            if (!followed || !area.local() && !(Members.has(AreaBook.SETS) && AreaBook.mayEdit(area))) continue;
            JsonObject changes = new JsonObject();
            changes.addProperty("farbe", after);
            AreaBook.change(area, changes, () -> {}, AreaFeature::say);
        }
    }
}
