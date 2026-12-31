package io.github.josuam.milosmap.stats;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.core.Areas;
import java.util.ArrayList;
import java.util.List;

/**
 * Die laufenden Events mit Gebiet, wie der Stats-Server sie nennt: Die Mod merkt sich nur, was darin gesetzt oder abgebaut
 * wird, und lädt Zahlen hoch, nie den Ort. Ohne Minecraft, damit der Selbsttest es prüfen kann.
 */
final class AreaEvents {
    private record Event(String id, String dimension, long from, long to, List<List<int[]>> rings) {}

    private volatile List<Event> events = List.of();

    /** Die Antwort von {@code /events}. Unlesbares wird übergangen. */
    void take(JsonObject answer) {
        List<Event> found = new ArrayList<>();
        if (answer.get("events") instanceof JsonArray list) {
            for (JsonElement element : list) {
                try {
                    JsonObject e = element.getAsJsonObject();
                    if (!(e.get("gebiet") instanceof JsonObject area)) continue;
                    List<List<int[]>> rings = new ArrayList<>();
                    for (JsonElement r : area.getAsJsonArray("ringe")) {
                        List<int[]> ring = new ArrayList<>();
                        for (JsonElement p : r.getAsJsonArray()) ring.add(new int[] {p.getAsJsonArray().get(0).getAsInt(), p.getAsJsonArray().get(1).getAsInt()});
                        rings.add(ring);
                    }
                    found.add(new Event(e.get("id").getAsString(), area.get("dimension").getAsString(), e.get("von").getAsLong(), e.get("bis").getAsLong(), rings));
                } catch (RuntimeException unreadable) {
                    // Ein Event, das diese Mod nicht versteht.
                }
            }
        }
        events = List.copyOf(found);
    }

    /** Die Events, in denen dieser Block jetzt zählt. {@code dimension}: overworld, nether oder end. */
    List<String> at(long now, String dimension, int x, int z) {
        List<String> ids = new ArrayList<>();
        for (Event e : events) {
            if (now >= e.from && now < e.to && e.dimension.equals(dimension) && Areas.contains(e.rings, x, z)) ids.add(e.id);
        }
        return ids;
    }
}
