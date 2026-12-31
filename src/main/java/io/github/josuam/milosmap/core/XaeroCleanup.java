package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Räumt aus der eigenen Karte, was frühere Importe aus Gegenden fremder Xaero-Karten übernommen haben, und lässt danach neu
 * importieren. Erkennbar an der Erledigt-Liste: Ein übernommener Chunk hat als Alter genau die Zeit seiner Datei. Selbst
 * Gesehenes hat ein neueres Alter und bleibt. Was sich nicht prüfen lässt (Datei weg, Karte nicht gelesen), bleibt auch.
 */
public final class XaeroCleanup {
    private XaeroCleanup() {}

    private static final String LAYER = "minecraft_overworld", CHECKED = "xaero-auswahl.txt";

    /** Ob hier schon importiert wurde, bevor je Chunk ausgewählt wurde. Bei selbst gewählter Karte nie. */
    public static boolean needed(MapStore store, String chosen) {
        return chosen.isEmpty() && Files.exists(store.root().resolve(XaeroImport.DONE)) && !Files.exists(store.root().resolve(CHECKED));
    }

    /** Die eigene Karte ist geprüft (oder neu) und braucht kein Aufräumen mehr. */
    static void checked(MapStore store) throws IOException {
        Files.writeString(store.root().resolve(CHECKED), "");
    }

    /**
     * Zurück: die entfernten Chunks ({@link ImageRenderer#chunkKey}); im Trockenlauf die, die entfernt würden, ohne etwas zu
     * ändern. Nicht auf dem Spielthread.
     */
    public static List<Long> run(MapStore store, ChunkTimes times, Path profiles, boolean dryRun, XaeroImport.Listener listener) throws IOException {
        XaeroPick pick = XaeroImport.pick(store, store.root().getFileName().toString(), profiles, "", listener);
        List<Long> removed = new ArrayList<>();
        if (listener != null && listener.cancelled()) return removed;
        // Ohne passende Karte lässt sich nichts beurteilen.
        if (pick.main() == null) {
            if (!dryRun) checked(store);
            return removed;
        }
        // Je Gegend und Alter: aus welchen Karten die Chunks mit diesem Alter gekommen sein können.
        Map<String, Map<Integer, Set<String>>> stamps = new HashMap<>();
        for (String list : new String[] {XaeroImport.DONE, XaeroImport.OLD_DONE}) {
            Path done = store.root().resolve(list);
            if (!Files.isRegularFile(done)) continue;
            for (String line : Files.readAllLines(done, StandardCharsets.UTF_8)) {
                int tab = line.lastIndexOf('\t');
                if (tab <= 0) continue;
                Path file = Path.of(line.substring(0, tab));
                String name = file.getFileName().toString();
                if (!name.endsWith(".zip") || file.getParent() == null) continue;
                stamps.computeIfAbsent(name.substring(0, name.length() - 4), n -> new HashMap<>())
                        .computeIfAbsent((int) Math.max(60, Long.parseLong(line.substring(tab + 1).trim())), t -> new HashSet<>()).add(XaeroPick.mapOf(file));
            }
        }
        short[] none = new short[Region.LAYERS];
        int[] black = new int[Region.LAYERS];
        for (int[] at : store.regions(LAYER)) {
            String name = at[0] + "_" + at[1];
            Map<Integer, Set<String>> byTime = stamps.get(name);
            if (byTime == null) continue;
            Region region = store.region(LAYER, at[0], at[1], false);
            if (region == null) continue;
            store.hold(region);
            try {
                int before = region.version;
                for (int cz = at[1] * ChunkTimes.SIDE, ez = cz + ChunkTimes.SIDE; cz < ez; cz++) {
                    for (int cx = at[0] * ChunkTimes.SIDE, ex = cx + ChunkTimes.SIDE; cx < ex; cx++) {
                        Set<String> maps = byTime.get(times.seconds(LAYER, cx, cz));
                        if (maps == null) continue;
                        int x = cx, z = cz;
                        if (maps.stream().anyMatch(map -> !pick.judged(map, name) || pick.takes(map, x, z))) continue;
                        removed.add(ImageRenderer.chunkKey(cx, cz));
                        if (dryRun) continue;
                        for (int i = 0; i < 256; i++) region.set(Region.index((cx << 4) + (i & 15), (cz << 4) + (i >> 4)), none, none, black);
                        times.forget(LAYER, cx, cz);
                    }
                }
                if (region.version != before) store.keep(LAYER, region);
            } finally {
                store.release(region);
            }
        }
        if (dryRun) return removed;
        times.save();
        // Die Räume aus Xaero tragen keine Karte: alle heraus, der neue Import holt die richtigen wieder.
        store.pillars.dropImported();
        XaeroImport.again(store);
        checked(store);
        return removed;
    }
}
