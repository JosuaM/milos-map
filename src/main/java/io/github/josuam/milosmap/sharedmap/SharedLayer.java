package io.github.josuam.milosmap.sharedmap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.core.SharedFormat;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What was said about one layer of the map: die, die alle sehen, oder die nur für Mitglieder. Gehört dem Arbeitsfaden.
 */
final class SharedLayer {
    /** The map server numbers its map with an unsigned 32-bit number: it does not fit into an int. */
    long epoch;
    int removed, number;
    boolean greeted;
    /** dimension → "x_z" → version of the built-in tile. */
    private final Map<String, Map<String, Integer>> built = new HashMap<>();
    /** Steigt mit jeder Meldung über eingebaute Kacheln: Dann gleicht das Setup wieder ab. */
    int stamp;
    /** Was noch nicht in den Kacheln des Servers steckt, nach Nummer. */
    final LinkedHashMap<Integer, SharedFormat.Part> parts = new LinkedHashMap<>();

    int version(String dimension, int tx, int tz) {
        return built.getOrDefault(dimension, Map.of()).getOrDefault(tx + "_" + tz, 0);
    }

    /** "x_z" → Fassung der eingebauten Kacheln einer Dimension. */
    Map<String, Integer> tiles(String dimension) {
        return built.getOrDefault(dimension, Map.of());
    }

    /** A greeting or a note about what is built in now. */
    void apply(JsonObject m) {
        long e = m.get("e").getAsLong();
        int r = m.has("r") ? m.get("r").getAsInt() : 0;
        if (e != epoch || r != removed) {
            // Something was taken back by the owner of the map: what was passed on before is gone.
            epoch = e;
            removed = r;
            number = 0;
            parts.clear();
            built.clear();
        }
        if (m.has("k")) {
            for (Map.Entry<String, JsonElement> dim : m.getAsJsonObject("k").entrySet()) {
                Map<String, Integer> tiles = built.computeIfAbsent(dim.getKey(), x -> new HashMap<>());
                for (Map.Entry<String, JsonElement> t : dim.getValue().getAsJsonObject().entrySet()) tiles.put(t.getKey(), t.getValue().getAsInt());
            }
        }
        stamp++;
        int inside = m.has("b") ? m.get("b").getAsInt() : 0;
        parts.keySet().removeIf(nr -> nr <= inside);
        number = Math.max(number, inside);
        greeted = true;
    }

    /** "epoch.number.removed", to be told only what came since. */
    String state() {
        return epoch + "." + number + "." + removed;
    }
}
