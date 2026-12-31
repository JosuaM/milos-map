package io.github.josuam.milosmap.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Ein Eintrag des Dorfplans, wie ihn der Kartenserver nennt (Gebiet mit {@code art}): Haus, Grundstück, Feld und Platz haben
 * Ringe aus Blockecken, Straße und Wegpunkt eine Linie aus Blöcken. Farben wie auf der Webseite, nach dem Zustand; eine beim
 * Planen gelegte Straße darf ihre eigene haben.
 */
public record PlanShape(String art, String name, String owner, int color, List<List<int[]>> rings, List<int[]> line, int width) {
    private static final Set<String> AREAS = Set.of("haus", "grundstueck", "feld", "platz"), LINES = Set.of("strasse", "waypoint");

    /** {@code null}, wenn das Objekt kein Eintrag eines Plans ist oder sich nicht lesen lässt. */
    public static PlanShape read(JsonObject object) {
        try {
            JsonObject data = object.getAsJsonObject("daten");
            String art = text(data, "art");
            List<List<int[]>> rings = new ArrayList<>();
            List<int[]> line = new ArrayList<>();
            if (AREAS.contains(art)) {
                for (JsonElement ring : data.getAsJsonArray("ringe")) {
                    List<int[]> points = points(ring);
                    if (points.size() >= 3) rings.add(points);
                }
                if (rings.isEmpty()) return null;
            } else if (LINES.contains(art)) {
                line = points(data.get("linie"));
                if (line.isEmpty()) return null;
            } else return null;
            int width = data.has("breite") ? data.get("breite").getAsInt() : 3;
            String own = text(data, "farbe");
            int color = art.equals("strasse") && own.matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(own.substring(1), 16) : color(art, text(data, "zustand"));
            return new PlanShape(art, text(data, "name"), text(data, "besitzer"), color, rings, line, width);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static int color(String art, String state) {
        if (art.equals("platz")) return 0xD6C7A6;
        if (art.equals("strasse")) return 0x9AA0A8;
        if (art.equals("waypoint")) return 0x6FB1FF;
        return switch (state) {
            case "umbau" -> 0xFFD93D;
            case "abriss" -> 0xE5484D;
            case "anfrage" -> 0x6A9BD8;
            case "imbau" -> 0xFF8A1F;
            default -> 0x3FBF5F;
        };
    }

    private static List<int[]> points(JsonElement list) {
        List<int[]> out = new ArrayList<>();
        for (JsonElement p : list.getAsJsonArray()) out.add(new int[] {p.getAsJsonArray().get(0).getAsInt(), p.getAsJsonArray().get(1).getAsInt()});
        return out;
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
