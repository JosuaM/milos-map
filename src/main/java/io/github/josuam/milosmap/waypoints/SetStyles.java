package io.github.josuam.milosmap.waypoints;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.share.Members;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Die Sets als Kategorien für Wegpunkte, Gebiete und Häuser: Farbe, Linienart und Dicke (für Gebiete) und ob ein Set auf
 * der Karte zu sehen ist.
 */
public final class SetStyles {
    /** Bereits geteilte Einträge ohne eigene Kategorie bleiben geteilt. */
    public static final String SHARED = "shared:default";

    /** Die ausgeschalteten Sets (kommagetrennte Kennungen). */
    private static final String OFF = "waypoints.set.off";

    /** {@code color}: „#rrggbb“ oder leer; {@code line} leer und {@code width} 0: keine Vorgabe. */
    public record Style(String id, String name, String color, String line, int width, boolean shared) {}

    private static final Cached<List<Style>> STYLES = new Cached<>();

    private SetStyles() {}

    /** Alle Sets: das private, die eigenen und die geteilten dieser Welt. */
    public static List<Style> all() {
        OwnPoints own = OwnPointsFeature.points();
        List<Points.Group> groups = Waypoints.groups();
        return STYLES.get(() -> read(own, groups), own, OwnPointsFeature.revision(), own == null ? 0 : own.revision(), groups,
                Members.objects().revision());
    }

    private static List<Style> read(OwnPoints own, List<Points.Group> groups) {
        List<Style> styles = new ArrayList<>();
        if (own != null) {
            styles.add(local(own, OwnPoints.PRIVATE, SidePanel.text("milosmap_waypoints.private_set")));
            for (OwnPoints.LocalSet set : own.sets()) styles.add(local(own, set.id(), set.name()));
        }
        for (Points.Group group : groups) {
            String line = "";
            int width = 0;
            for (JsonObject object : Members.objects().of("waypoint_set")) {
                if (!group.id().equals(string(object, "id")) || !(object.get("daten") instanceof JsonObject data)) continue;
                line = string(data, "linienart");
                JsonElement thick = data.get("staerke");
                if (thick != null && thick.isJsonPrimitive()) width = thick.getAsInt();
            }
            styles.add(new Style(group.id(), group.name(), group.color(), line, width, true));
        }
        return styles;
    }

    private static Style local(OwnPoints own, String id, String name) {
        String[] line = own.line(id).split(":", 2);
        int width = 0;
        try {
            if (line.length > 1) width = Integer.parseInt(line[1]);
        } catch (NumberFormatException e) {
            width = 0;
        }
        return new Style(id, name, own.color(id), line[0], width, false);
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    /** {@code null}: kein oder ein unbekanntes Set. */
    public static Style of(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Style style : all()) if (style.id().equals(id)) return style;
        return null;
    }

    private static Set<String> off() {
        Set<String> ids = new LinkedHashSet<>(List.of(Settings.option(OFF, "").split(",")));
        ids.remove("");
        return ids;
    }

    /** Ändert sich, sobald ein Set an- oder ausgeht (für Zwischenspeicher). */
    public static String offState() {
        return Settings.option(OFF, "");
    }

    public static boolean hidden(String id) {
        return id != null && !id.isEmpty() && !offState().isEmpty() && off().contains(id);
    }

    public static void flip(String id) {
        Set<String> ids = off();
        if (!ids.remove(id)) ids.add(id);
        Settings.setOption(OFF, ids.isEmpty() ? null : String.join(",", ids));
    }

    /** Linienart und Dicke für die Gebiete eines Sets; bei geteilten Sets nur das Team. */
    static void line(Style style, String line, int width, Runnable done) {
        if (!style.shared()) {
            OwnPoints own = OwnPointsFeature.points();
            if (own == null) return;
            try {
                own.line(style.id(), line.isEmpty() && width == 0 ? "" : line + ":" + width);
            } catch (IOException e) {
                MilosMapClient.LOG.warn("Cannot keep the waypoints: {}", e.toString());
            }
            done.run();
            return;
        }
        Points.Group group = Waypoints.group(style.id());
        if (group == null) return;
        JsonObject data = new JsonObject();
        if (!line.isEmpty()) data.addProperty("linienart", line);
        if (width > 0) data.addProperty("staerke", width);
        Waypoints.send(Points.change("waypoint_set", group.id(), group.rev(), data), answer -> done.run());
    }
}
