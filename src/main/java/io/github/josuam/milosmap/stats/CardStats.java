package io.github.josuam.milosmap.stats;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Ein paar Zahlen eines Spielers für die Mitgliedskarte; nur, wo es die Clan-Stats ohnehin gibt. */
public final class CardStats {
    private static final List<String> KEYS = List.of("spielzeit", "abgebaut", "erlegt", "tode");
    private static final long KEEP_MS = 5 * 60_000;

    private static JsonObject overview;
    private static long overviewUntil;

    private CardStats() {}

    /** Liefert die Zeilen auf dem Spielfaden; ohne Zahlen (oder ohne Clan) passiert nichts. */
    public static void card(String uuid, Consumer<List<String>> done) {
        StatsFeature stats = StatsFeature.get();
        if (stats == null || !StatsFeature.offered()) return;
        if (overview != null && System.currentTimeMillis() < overviewUntil) {
            done.accept(lines(overview, uuid));
            return;
        }
        stats.fetch("/uebersicht", answer -> {
            overview = answer;
            overviewUntil = System.currentTimeMillis() + KEEP_MS;
            done.accept(lines(answer, uuid));
        }, failure -> {});
    }

    private static List<String> lines(JsonObject answer, String uuid) {
        List<String> lines = new ArrayList<>();
        for (JsonElement e : answer.getAsJsonArray("spieler")) {
            JsonObject player = e.getAsJsonObject();
            if (!player.get("uuid").getAsString().replace("-", "").equals(uuid)) continue;
            JsonObject sums = player.getAsJsonObject("w");
            for (String key : KEYS) {
                JsonElement value = sums == null ? null : sums.get(key);
                if (value != null && value.getAsLong() > 0) {
                    lines.add(Labels.of("sum:" + key).getString() + ": " + Labels.value("sum:" + key, value.getAsLong()));
                }
            }
            break;
        }
        return lines;
    }
}
