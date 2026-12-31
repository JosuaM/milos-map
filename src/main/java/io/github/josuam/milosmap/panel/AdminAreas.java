package io.github.josuam.milosmap.panel;

import static io.github.josuam.milosmap.panel.AdminPanel.list;
import static io.github.josuam.milosmap.panel.AdminPanel.object;
import static io.github.josuam.milosmap.panel.AdminPanel.text;
import static io.github.josuam.milosmap.panel.AdminPanel.T;
import static io.github.josuam.milosmap.panel.AdminPanel.WHITE;
import static io.github.josuam.milosmap.panel.AdminPanel.BAD;
import io.github.josuam.milosmap.waypoints.Points;
import io.github.josuam.milosmap.Settings;
import static io.github.josuam.milosmap.mapscreen.SidePanel.GAP;
import static io.github.josuam.milosmap.mapscreen.SidePanel.INNER;
import static io.github.josuam.milosmap.mapscreen.SidePanel.PAD;
import static io.github.josuam.milosmap.mapscreen.SidePanel.ROW;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.MapView;
import io.github.josuam.milosmap.share.Manage;
import io.github.josuam.milosmap.share.Members;
import net.minecraft.client.gui.components.EditBox;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Die Seite „Gebiete“ der Verwaltung: öffentliche Gebiete, Sperr- und Löschzonen, auch umrandet auf der Karte. */
final class AdminAreas {
    enum Kind { LOCK, PUBLIC, DELETE }

    /** Was das Menü nach dem Aufziehen eines Rechtecks vorgibt. */
    record Prefill(Kind kind, int[] rect) {}

    private final AdminPanel tab;
    Kind kind = AdminPanel.saved(Kind.class, "admin.kind", Kind.LOCK);
    private String x1 = "", z1 = "", x2 = "", z2 = "", area = "", from = "", to = "";
    /** Ob eine Sperr- oder Löschzone auch die Oberfläche trifft. */
    private boolean surface = true;
    /**
     * Das öffentliche Gebiet, das gerade bearbeitet wird, sonst {@code null}. Gemerkt wird das Gebiet selbst und nicht seine Nummer:
     * Nummern rücken beim Entfernen auf, und „Speichern“ träfe sonst ein anderes.
     */
    JsonObject editing;

    AdminAreas(AdminPanel tab) {
        this.tab = tab;
    }

    /** Die getippten Felder, der Reihe nach wie in {@link #restore}. */
    String[] typed() {
        return new String[] {x1, z1, x2, z2, area, from, to};
    }

    void restore(String[] v) {
        x1 = v[0];
        z1 = v[1];
        x2 = v[2];
        z2 = v[3];
        area = v[4];
        from = v[5];
        to = v[6];
    }

    /** Die Vorgabe aus dem Menü der Karte in die Felder übernehmen. */
    void take(Prefill p) {
        kind = p.kind();
        x1 = Integer.toString(Math.min(p.rect()[0], p.rect()[2]));
        z1 = Integer.toString(Math.min(p.rect()[1], p.rect()[3]));
        x2 = Integer.toString(Math.max(p.rect()[0], p.rect()[2]));
        z2 = Integer.toString(Math.max(p.rect()[1], p.rect()[3]));
        area = from = to = "";
        surface = true;
        editing = null;
    }

    void build() {
        kindChoice(Kind.LOCK, false);
        kindChoice(Kind.PUBLIC, true);
        tab.panel.gap(ROW + GAP);
        kindChoice(Kind.DELETE, false);
        tab.panel.gap(ROW + GAP);
        tab.panel.note(SidePanel.text(T + "kind." + kind.name().toLowerCase(Locale.ROOT) + ".note"));
        pair("x1", x1, t -> x1 = t, "z1", z1, t -> z1 = t);
        pair("x2", x2, t -> x2 = t, "z2", z2, t -> z2 = t);
        tab.panel.textBox(T + "area_name", area, 60, t -> area = t);
        if (kind != Kind.PUBLIC) {
            tab.panel.toggle("admin_surface", T + "surface", () -> surface, () -> {
                surface = !surface;
                tab.panel.rebuild();
            });
            tab.panel.note(SidePanel.text(T + "height_note"));
        }
        pair("from", from, t -> from = t, "to", to, t -> to = t);
        switch (kind) {
            case LOCK -> tab.panel.button("admin_create", "lock", T + "create_lock", this::createLock, null);
            case PUBLIC -> tab.panel.button("admin_create", "add", editing == null ? T + "create_public" : T + "save_public", this::createPublic, null);
            case DELETE -> {
                // Ohne „loeschmodus“ kennt der Kartenserver nur das Löschen: „Pausieren“ würde dort löschen.
                boolean modes = Members.has("loeschmodus");
                if (modes) tab.panel.button("admin_pause", "pause", "milosmap_drawing.zone.pause", () -> createDelete("pausieren"), null);
                tab.panel.confirmed("admin_create", "delete", "milosmap_drawing.zone.map", () -> createDelete("karte"));
                if (modes) tab.panel.confirmed("admin_create_all", "age", "milosmap_drawing.zone.all", () -> createDelete("alles"));
            }
        }
        tab.secondColumn();
        tab.panel.heading(T + "existing");
        switch (kind) {
            case LOCK -> locks();
            case PUBLIC -> publicAreas();
            case DELETE -> deletions();
        }
        tab.endColumns();
    }

    private void kindChoice(Kind k, boolean right) {
        String id = k.name().toLowerCase(Locale.ROOT);
        tab.panel.choice("admin_kind_" + id, T + "kind." + id, k == kind, () -> {
            kind = k;
            Settings.setOption("admin.kind", k.name());
            editing = null;
            tab.panel.unask();
            tab.panel.rebuild();
        }, right);
    }

    private void pair(String leftKey, String left, Consumer<String> leftChanged, String rightKey, String right, Consumer<String> rightChanged) {
        Consumer<String> first = t -> leftChanged.accept(t.trim()), second = t -> rightChanged.accept(t.trim());
        EditBox x = tab.panel.box(T + leftKey, left, 9, tab.panel.x(PAD), INNER / 2 - 2, first);
        EditBox z = tab.panel.box(T + rightKey, right, 9, tab.panel.x(PAD + INNER / 2 + 2), INNER / 2 - 2, second);
        CoordinateBoxes.link(x, first, z, second);
        tab.panel.field(x);
        tab.panel.field(z);
        tab.panel.gap(ROW + GAP);
    }

    /** Die gezeigte Dimension; Sperrzonen und Gebiete nennen die Welt daneben. */
    private String dimension() {
        String shown = Points.dimensionOf(tab.panel.screen().layer());
        return shown == null ? Points.OVERWORLD : shown;
    }

    /** Löschzonen kennen keine Welt: der Name der Dimension trägt sie als Vorsatz („event_nether“). */
    private static String plain(String dimension) {
        return dimension.substring(dimension.lastIndexOf('_') + 1);
    }

    /** Die vier Ecken aus den Feldern, oder {@code null} mit Hinweis. */
    private int[] rect() {
        try {
            return new int[] {Integer.parseInt(x1), Integer.parseInt(z1), Integer.parseInt(x2), Integer.parseInt(z2)};
        } catch (NumberFormatException e) {
            tab.say(SidePanel.text(T + "need_corners"), BAD);
            return null;
        }
    }

    private static void corners(JsonObject into, int[] r) {
        into.addProperty("x1", r[0]);
        into.addProperty("z1", r[1]);
        into.addProperty("x2", r[2]);
        into.addProperty("z2", r[3]);
    }

    private void createLock() {
        int[] r = rect();
        if (r == null) return;
        JsonObject data = new JsonObject();
        if (Members.world() != null) data.addProperty("welt", Members.world());
        data.addProperty("dimension", dimension());
        if (!area.isBlank()) data.addProperty("name", area.strip());
        corners(data, r);
        if (!limits(data)) return;
        JsonObject request = new JsonObject();
        request.addProperty("aktion", "anlegen");
        request.addProperty("typ", "zone");
        request.add("daten", data);
        tab.object(request);
    }

    /** Die Höhe aus den beiden Feldern, leer für alle Höhen. {@code false} mit Hinweis, wenn nur eine Zahl stimmt. */
    private boolean height(JsonObject into) {
        if (from.isEmpty() && to.isEmpty()) return true;
        try {
            int low = Integer.parseInt(from), high = Integer.parseInt(to);
            JsonObject height = new JsonObject();
            height.addProperty("von", Math.min(low, high));
            height.addProperty("bis", Math.max(low, high));
            into.add("hoehe", height);
            return true;
        } catch (NumberFormatException e) {
            tab.say(SidePanel.text(T + "need_height"), BAD);
            return false;
        }
    }

    /** Was eine Sperr- oder Löschzone trifft: Höhe, und ob die Oberfläche stehen bleibt. */
    private boolean limits(JsonObject into) {
        if (!surface) into.addProperty("oberflaeche", false);
        return height(into);
    }

    /** Für die Liste der Zonen: was von der ganzen Höhe abweicht. */
    private static String limitWords(JsonObject zone) {
        JsonObject height = object(zone, "hoehe");
        String words = height == null ? "" : " Y " + text(height, "von") + ".." + text(height, "bis");
        return zone.has("oberflaeche") && !zone.get("oberflaeche").getAsBoolean() ? words + " " + SidePanel.text(T + "below_only") : words;
    }

    private void locks() {
        List<JsonObject> zones = Members.objects().of("zone");
        for (int i = 0; i < zones.size(); i++) {
            JsonObject zone = zones.get(i);
            JsonObject d = object(zone, "daten");
            if (d == null) continue;
            row("lock" + i, text(d, "name") + limitWords(d), text(zone, "dimension"), d, () -> {
                JsonObject request = new JsonObject();
                request.addProperty("aktion", "loeschen");
                request.addProperty("typ", "zone");
                request.add("objektId", zone.get("id"));
                request.add("rev", zone.get("rev"));
                tab.object(request);
            });
        }
        if (zones.isEmpty()) tab.panel.note(SidePanel.text(T + "nothing"));
    }

    /** {@code mode}: nur pausieren, die jetzigen Kacheln löschen oder auch alle früheren Stände. */
    private void createDelete(String mode) {
        int[] r = rect();
        if (r == null) return;
        JsonObject c = Manage.cmd("ausblenden");
        String shown = tab.panel.screen().serverDimension();
        c.addProperty("dim", shown == null ? dimension() : shown);
        if (!area.isBlank()) c.addProperty("name", area.strip());
        corners(c, r);
        if (!limits(c)) return;
        c.addProperty("modus", mode);
        tab.run(c);
    }

    private void deletions() {
        List<JsonObject> zones = list(tab.stand, "gebiete");
        for (int i = 0; i < zones.size(); i++) {
            JsonObject zone = zones.get(i);
            String paused = text(zone, "modus").equals("pausieren") ? " (" + SidePanel.text("milosmap_drawing.zone.pause") + ")" : "";
            row("delete" + i, text(zone, "name") + limitWords(zone) + paused, text(zone, "dim"), zone, () -> {
                JsonObject c = Manage.cmd("einblenden");
                c.add("id", zone.get("id"));
                c.add("gebiet", zone.get("id"));
                tab.run(c);
            });
        }
        if (zones.isEmpty()) tab.panel.note(SidePanel.text(T + "nothing"));
    }

    private void createPublic() {
        int[] r = rect();
        if (r == null) return;
        JsonArray worlds = tab.allWorlds().deepCopy();
        JsonObject world = tab.currentWorld(worlds);
        if (world == null) {
            tab.say(SidePanel.text(T + "no_world"), BAD);
            return;
        }
        JsonArray areas = world.getAsJsonArray("gebiete");
        JsonObject a = new JsonObject();
        a.addProperty("name", area.isBlank() ? SidePanel.text(T + "area_default", areas.size() + 1) : area.strip());
        int old = editing == null ? -1 : areas.asList().indexOf(editing);
        a.addProperty("dim", old >= 0 ? text(editing, "dim") : dimension());
        corners(a, r);
        if (!height(a)) return;
        if (old >= 0) areas.set(old, a);
        else areas.add(a);
        editing = null;
        tab.setWorlds(worlds);
    }

    private void publicAreas() {
        JsonObject world = tab.currentWorld(tab.allWorlds());
        if (world == null) {
            tab.panel.note(SidePanel.text(T + "no_world"));
            return;
        }
        tab.panel.note(text(world, "name"), WHITE);
        JsonArray areas = world.getAsJsonArray("gebiete");
        for (int i = 0; i < areas.size(); i++) {
            int at = i;
            JsonObject a = areas.get(i).getAsJsonObject();
            row("public" + i, text(a, "name"), text(a, "dim"), a, () -> {
                JsonArray worlds = tab.allWorlds().deepCopy();
                tab.currentWorld(worlds).getAsJsonArray("gebiete").remove(at);
                if (a.equals(editing)) editing = null;
                tab.setWorlds(worlds);
            });
            tab.panel.button("admin_edit" + i, "edit", T + "edit", () -> {
                editing = a;
                area = text(a, "name");
                x1 = a.get("x1").getAsString();
                z1 = a.get("z1").getAsString();
                x2 = a.get("x2").getAsString();
                z2 = a.get("z2").getAsString();
                JsonObject height = object(a, "hoehe");
                from = height == null ? "" : height.get("von").getAsString();
                to = height == null ? "" : height.get("bis").getAsString();
                tab.panel.rebuild();
            }, null);
        }
        if (areas.isEmpty()) tab.panel.note(SidePanel.text(T + "nothing"));
    }

    /** Eine Zeile der vorhandenen Gebiete: hinspringen, darunter entfernen (mit Rückfrage). */
    private void row(String id, String label, String dimension, JsonObject corners, Runnable remove) {
        int ax = corners.get("x1").getAsInt(), az = corners.get("z1").getAsInt(), bx = corners.get("x2").getAsInt(), bz = corners.get("z2").getAsInt();
        String words = (label.isBlank() ? ax + " " + az + label : label) + (plain(dimension).equals(dimension()) ? "" : " (" + dimension + ")");
        tab.panel.button("admin_go_" + id, "rect", words, () -> tab.panel.screen().jumpTo(plain(dimension), (ax + bx) / 2, (az + bz) / 2), null);
        tab.panel.confirmed("admin_remove_" + id, "clear", T + "remove", remove);
    }

    /** Umrandet die Gebiete auf der Karte: öffentliche grün, Sperrzonen orange, Löschzonen rot. */
    void outlines(GuiGraphicsExtractor g, MapView view) {
        String shown = Points.dimensionOf(view.layer());
        JsonObject world = tab.currentWorld(tab.allWorlds());
        if (world != null) for (JsonElement e : world.getAsJsonArray("gebiete")) outline(g, view, shown, e.getAsJsonObject(), "dim", e.getAsJsonObject(), 0xFF40E060);
        for (JsonObject zone : Members.objects().of("zone")) {
            JsonObject d = object(zone, "daten");
            JsonElement own = zone.get("welt");
            boolean elsewhere = Members.world() != null && own != null && !own.isJsonNull() && own.getAsInt() != Members.world();
            if (d != null && !elsewhere) outline(g, view, shown, zone, "dimension", d, 0xFFFFA030);
        }
        for (JsonObject zone : list(tab.stand, "gebiete")) outline(g, view, view.serverDimension(), zone, "dim", zone, 0xFFFF4040);
    }

    private static void outline(GuiGraphicsExtractor g, MapView view, String shown, JsonObject of, String key, JsonObject c, int color) {
        if (shown != null && !shown.equals(text(of, key))) return;
        view.frame(g, c.get("x1").getAsInt(), c.get("z1").getAsInt(), c.get("x2").getAsInt(), c.get("z2").getAsInt(), color);
    }
}
