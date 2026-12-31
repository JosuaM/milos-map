package io.github.josuam.milosmap.areas;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.feature.Text;
import java.util.ArrayList;
import java.util.List;

/** Ein Gebiet, wie es auf der Karte liegt: aus einem Objekt des Kartenservers oder der Ablage auf diesem PC. */
public record Area(String id, String name, int color, List<List<int[]>> rings, String board, String visibility,
        String assignedId, String assignedName, String creator, JsonObject object) {
    static final String LOCAL_PREFIX = "local-";

    public boolean local() {
        return id.startsWith(LOCAL_PREFIX);
    }

    public boolean contains(int blockX, int blockZ) {
        return Areas.contains(rings, blockX, blockZ);
    }

    static JsonArray json(List<List<int[]>> rings) {
        JsonArray all = new JsonArray();
        for (List<int[]> ring : rings) {
            JsonArray points = new JsonArray();
            for (int[] p : ring) {
                JsonArray pair = new JsonArray();
                pair.add(p[0]);
                pair.add(p[1]);
                points.add(pair);
            }
            all.add(points);
        }
        return all;
    }

    /** {@code null}, wenn diese Mod das Objekt nicht lesen kann. */
    static Area read(JsonObject object) {
        try {
            JsonObject data = object.getAsJsonObject("daten");
            List<List<int[]>> rings = new ArrayList<>();
            for (JsonElement r : data.getAsJsonArray("ringe")) {
                List<int[]> ring = new ArrayList<>();
                for (JsonElement p : r.getAsJsonArray()) {
                    ring.add(new int[] {p.getAsJsonArray().get(0).getAsInt(), p.getAsJsonArray().get(1).getAsInt()});
                }
                if (ring.size() >= 3) rings.add(ring);
            }
            if (rings.isEmpty()) return null;
            String colour = data.get("farbe").getAsString();
            int rgb = colour.matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(colour.substring(1), 16) : 0xFFFFFF;
            JsonObject assigned = data.get("zugewiesen") instanceof JsonObject a ? a : null;
            return new Area(object.get("id").getAsString(), Text.plain(data.get("name").getAsString(), 60), rgb, rings,
                    string(data, "board"), string(object, "sichtbarkeit"),
                    assigned == null ? "" : string(assigned, "id"), assigned == null ? "" : Text.plain(string(assigned, "name"), 32),
                    object.get("erstelltVon") instanceof JsonObject by ? string(by, "id") : "", object);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
