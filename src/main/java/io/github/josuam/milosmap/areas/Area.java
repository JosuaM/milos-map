package io.github.josuam.milosmap.areas;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.core.AreaRules;
import io.github.josuam.milosmap.core.Areas;
import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.feature.Text;
import io.github.josuam.milosmap.waypoints.SetStyles;
import io.github.josuam.milosmap.waypoints.OwnPoints;
import java.util.ArrayList;
import java.util.List;

/**
 * Ein Gebiet, wie es auf der Karte liegt: aus einem Objekt des Kartenservers oder der Ablage auf diesem PC. {@code color}:
 * die eigene Farbe als 0xRRGGBB, -1 ohne (dann die des Sets). Haus, Feld und Grundstück des Dorfplans haben ein
 * {@code plan}.
 */
public record Area(String id, String name, int color, List<List<int[]>> rings, String board, String visibility,
        String assignedId, String assignedName, String creator, JsonObject object, String art, String plan, String status,
        String set, String furnishing, String owner, List<MemberList.Member> members) {
    static final String LOCAL_PREFIX = "local-";

    public boolean local() {
        return id.startsWith(LOCAL_PREFIX);
    }

    /** Altbestand: Ein lokales Gebiet mit einem Server-Set wurde nie hochgeladen. */
    String displaySet() {
        if (local()) return set.startsWith(OwnPoints.PRIVATE) && SetStyles.of(set) != null ? set : OwnPoints.PRIVATE;
        return SetStyles.of(set) != null ? set : SetStyles.SHARED;
    }

    /** Alte Text-Besitzer und Zuweisungen bleiben sichtbar. Nur gespeicherte UUIDs verleihen Rechte. */
    List<MemberList.Member> players() {
        List<MemberList.Member> list = new ArrayList<>(members);
        if (!assignedId.isEmpty()) list = MemberList.add(list, new MemberList.Member(assignedId, assignedName));
        for (MemberList.Member old : MemberList.read(new com.google.gson.JsonPrimitive(owner))) {
            int at = -1;
            for (int i = 0; i < list.size(); i++) if (old.name().equalsIgnoreCase(list.get(i).name())) at = i;
            if (at < 0) list = MemberList.add(list, new MemberList.Member("", old.name(), true));
            else list.set(at, new MemberList.Member(list.get(at).id(), list.get(at).name(), true));
        }
        return list;
    }

    public boolean contains(int blockX, int blockZ) {
        return Areas.contains(rings, blockX, blockZ);
    }

    AreaRules.Group group() {
        return AreaRules.group(art, plan);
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

    /** Ein Gebiet, das aus der Webseite übernommen wurde (Vorzeigebereich, Redstone Ozean …). */
    static boolean fromWeb(JsonObject object) {
        return object.get("daten") instanceof JsonObject data && string(data, "herkunft").startsWith("areas:");
    }

    /** {@code null}, wenn diese Mod das Objekt nicht lesen kann (Straßen und Wegpunkte des Plans haben keine Ringe). */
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
            String colour = string(data, "farbe");
            int rgb = colour.matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(colour.substring(1), 16) : -1;
            JsonObject assigned = data.get("zugewiesen") instanceof JsonObject a ? a : null;
            String art = string(data, "art");
            return new Area(object.get("id").getAsString(), Text.plain(string(data, "name"), 60), rgb, rings,
                    string(data, "board"), string(object, "sichtbarkeit"),
                    assigned == null ? "" : string(assigned, "id"), assigned == null ? "" : Text.plain(string(assigned, "name"), 32),
                    object.get("erstelltVon") instanceof JsonObject by ? string(by, "id") : "", object,
                    art.isEmpty() ? AreaRules.FREE_ART : art, string(data, "plan"), string(data, "zustand"), string(data, "set"),
                    string(data, "einrichtung"), Text.plain(string(data, "besitzer"), 80), MemberList.read(data.get("mitglieder")));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
