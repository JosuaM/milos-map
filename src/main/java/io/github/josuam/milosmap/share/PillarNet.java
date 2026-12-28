package io.github.josuam.milosmap.share;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PillarStore;
import io.github.josuam.milosmap.share.core.Line;
import io.github.josuam.milosmap.share.core.Web;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holt die echten Blöcke ({@link PillarStore}), die andere gesehen haben, für das, was die Karte gerade nah zeigt. Räume und Höhlen gibt der
 * Kartenserver nur Mitgliedern mit Ausweis.
 */
public final class PillarNet {
    private static final long INDEX_MS = 300_000, SAME_MS = 20_000, PAUSE_MS = 20_000;
    private static final int AT_ONCE = 6;

    private static ExecutorService worker;
    private static HttpClient http;
    private static volatile boolean fetching;
    private static volatile long pauseUntil, indexAt;
    private static volatile String source = "", prefix = "";
    private static final Map<String, Long> fetchedAt = new HashMap<>();
    private static String lastFailure = "";

    private PillarNet() {}

    /** {@code prefix}: die Welt auf dem Kartenserver ({@code ""}: die Hauptwelt); Blöcke von/bis. Spielthread, jedes Bild. */
    public static void look(MapStore store, String dim, String world, double left, double right, double top, double bottom) {
        long now = System.currentTimeMillis();
        if (fetching || now < pauseUntil) return;
        Line line = ShareClient.mapHere();
        if (line == null) return;
        Members.Access access = Members.access();
        String token = access != null && access.map().equals(line.map()) ? access.token() : null;
        URI base = line.worlds().resolve("saeulen");
        String from = base + " " + world + " " + (token != null) + " " + MapStore.sharedTag;
        if (!from.equals(source)) {
            source = from;
            prefix = world.isEmpty() ? "" : world + "_";
            indexAt = 0;
            fetchedAt.clear();
        }
        boolean index = now - indexAt > INDEX_MS;
        int side = PillarStore.BLOCKS;
        double cx = (left + right) / 2 / side - 0.5, cz = (top + bottom) / 2 / side - 0.5;
        List<int[]> near = new ArrayList<>();
        int x0 = (int) Math.floor(Math.max(left / side, cx - 6)), x1 = (int) Math.floor(Math.min(right / side, cx + 7));
        int z0 = (int) Math.floor(Math.max(top / side, cz - 6)), z1 = (int) Math.floor(Math.min(bottom / side, cz + 7));
        if (!index) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) near.add(new int[] {x, z});
        near.sort(java.util.Comparator.comparingDouble(r -> Math.hypot(r[0] - cx, r[1] - cz)));
        fetching = true;
        if (worker == null) worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "milosmap-saeulen-holen");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY + 1);
            return t;
        });
        String tag = MapStore.sharedTag;
        worker.execute(() -> {
            try {
                if (index) {
                    byte[] answer = get(base, token);
                    if (answer != null) note(store, JsonParser.parseString(new String(answer, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("r"), true);
                    indexAt = System.currentTimeMillis();
                } else {
                    int count = 0;
                    for (int[] r : near) {
                        String key = dim + "/" + r[0] + "_" + r[1], version = store.pillars.wanted(dim, r[0], r[1]);
                        if (version == null || !from.equals(source)) continue;
                        // Wo gerade gebaut wird, ändert sich der Stand laufend: nicht jedes Mal sofort die ganze Gegend.
                        synchronized (fetchedAt) {
                            Long last = fetchedAt.get(key);
                            if (last != null && System.currentTimeMillis() - last < SAME_MS) continue;
                            fetchedAt.put(key, System.currentTimeMillis());
                        }
                        store.pillars.fetched(tag, dim, r[0], r[1], version, get(URI.create(base + "/" + prefix + dim + "/" + r[0] + "_" + r[1]), token));
                        if (++count == AT_ONCE) break;
                    }
                    if (count == 0) pauseUntil = System.currentTimeMillis() + 500; // alles da: nicht jedes Bild neu nachsehen
                }
                lastFailure = "";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                if (!e.toString().equals(lastFailure)) MilosMapClient.LOG.warn("Blocks of the map server: {}", e.toString());
                lastFailure = e.toString();
                pauseUntil = System.currentTimeMillis() + PAUSE_MS;
            } finally {
                fetching = false;
            }
        });
    }

    /** {@code null}: Das gibt es dort nicht (ein Kartenserver ohne Säulen, eine leere Gegend). */
    private static byte[] get(URI address, String token) throws IOException, InterruptedException {
        if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        HttpRequest.Builder request = HttpRequest.newBuilder(address);
        if (token != null) request.header("Authorization", "Bearer " + token);
        HttpResponse<byte[]> response = Web.get(http, request.build(), 8 << 20, 30);
        if (response.statusCode() == 404) return null;
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
        io.github.josuam.milosmap.share.core.NetStats.down(response.body().length);
        return response.body();
    }

    /** Neue Stände, aus der Übersicht ({@code all}) oder live gemeldet: {Dimension: {"rx_rz": [außen, innen]}}. */
    public static void note(MapStore store, JsonObject news, boolean all) {
        Map<String, String> versions = new HashMap<>();
        for (var d : news.entrySet()) {
            if (!d.getKey().startsWith(prefix)) continue;
            String dim = d.getKey().substring(prefix.length());
            if (!dim.equals("overworld") && !dim.equals("end")) continue;
            for (var r : d.getValue().getAsJsonObject().entrySet()) {
                JsonArray v = r.getValue().getAsJsonArray();
                versions.put(dim + "/" + r.getKey(), v.get(0).getAsLong() + "." + v.get(1).getAsLong());
            }
        }
        store.pillars.versions(versions, all);
        if (!versions.isEmpty() && !all) pauseUntil = Math.min(pauseUntil, System.currentTimeMillis() + 500);
    }
}
