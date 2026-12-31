package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Welche Chunks aus welcher von Xaeros Karten übernommen werden. Ein Server hat oft mehrere (neuer Spawn, Abbau-Welt, andere
 * Welt unter derselben Adresse), und einzelne Gegenden einer Karte können eine ganz andere Welt sein als der Rest.
 *
 * <ul>
 * <li>Die <b>Hauptkarte</b> (die mit den meisten Gegenden) zählt ganz.</li>
 * <li>Eine andere Karte zählt dort, wo sie zu Bekanntem passt (Hauptkarte oder selbst Gesehenes) oder nahtlos daran
 * anschließt; wo sie widerspricht, nicht.</li>
 * <li>Wo es nichts zu vergleichen gibt, gilt der nächste verglichene Chunk derselben Karte. Hängt ein Stück mit keinem
 * verglichenen Chunk zusammen, zählt, ob seine Ränder nahtlos an Bekanntes anschließen; sonst, wie oft die Karte anderswo
 * gepasst hat.</li>
 * </ul>
 * Niemand wird gefragt. Wer im Bilder-Menü selbst eine Karte wählt, bekommt genau diese, ganz.
 */
public final class XaeroPick {
    /** Alles nehmen: bei einer selbst gewählten Karte. */
    public static final XaeroPick ALL = new XaeroPick(null, Map.of(), Map.of(), Set.of());

    /** Ab so viel gleichen Spalten passt ein Chunk, darunter {@link #FOREIGN} ist er eine andere Welt. */
    private static final double SAME = 0.7, FOREIGN = 0.3;
    /** Eine Karte, die anderswo so oft gepasst hat, gilt auch dort, wo es nichts zu vergleichen gibt. */
    private static final double TRUSTED = 0.8;
    private static final byte UNKNOWN = 0, MATCH = 1, CONTRA = 2;

    private final String main;
    /** Je Karte (Ordnername) die angenommenen Chunks. */
    private final Map<String, Set<Long>> accepted;
    /** Je Karte, ob sie dort gilt, wo sie selbst keine Oberfläche hat (Höhlen). */
    private final Map<String, Boolean> trusted;

    /** Was angesehen wurde: {@code <Karte>/<rx>_<rz>}. */
    private final Set<String> judged;

    private XaeroPick(String main, Map<String, Set<Long>> accepted, Map<String, Boolean> trusted, Set<String> judged) {
        this.judged = judged;
        this.main = main;
        this.accepted = accepted;
        this.trusted = trusted;
    }

    /** Der Ordner der Hauptkarte, {@code null} bei {@link #ALL}. */
    public String main() { return main; }

    /** Ob es zu dieser Karte in dieser Gegend ({@code rx_rz}) ein Urteil gibt. */
    boolean judged(String map, String region) {
        return main != null && (map.equals(main) || judged.contains(map + "/" + region));
    }

    /** Die Karte, zu der eine Datei gehört: {@code <Karte>/r.zip} oder {@code <Karte>/caves/<y>/r.zip}. */
    static String mapOf(Path file) {
        Path folder = file.getParent(), up = folder.getParent();
        return up != null && up.getFileName() != null && up.getFileName().toString().equals("caves") ? up.getParent().getFileName().toString() : folder.getFileName().toString();
    }

    /** Ob dieser Chunk aus dieser Datei übernommen wird. */
    public boolean takes(Path file, int cx, int cz) {
        return takes(mapOf(file), cx, cz);
    }

    boolean takes(String map, int cx, int cz) {
        if (main == null || map.equals(main)) return true;
        Set<Long> chunks = accepted.get(map);
        if (chunks == null) return false;
        return chunks.contains(ImageRenderer.chunkKey(cx, cz));
    }

    /** Wie {@link #takes}, für Höhlen: Auch wo die Karte keine Oberfläche hat, gilt eine sonst verlässliche. */
    boolean takesCave(Path file, int cx, int cz) {
        String map = mapOf(file);
        return takes(map, cx, cz) || trusted.getOrDefault(map, false);
    }

    /** Die Höhe und der Block je Spalte eines Chunks ({@code x << 4 | z}); Höhe {@link Short#MIN_VALUE}: nichts bekannt. */
    private record Sight(String[] blocks, int[] heights) {
        Sight() { this(new String[256], new int[256]); java.util.Arrays.fill(heights, Short.MIN_VALUE); }
    }

    private static String plain(String state) {
        int bracket = state.indexOf('[');
        return bracket < 0 ? state : state.substring(0, bracket);
    }

    /** Was eine Karte in einer Gegend zeigt, je Chunk; die neuesten Dateien zuerst. */
    private static Map<Long, Sight> sights(XaeroDimension dim, List<Path> files, int rx, int rz) {
        Map<Long, Sight> result = new HashMap<>();
        for (Path file : files) {
            Map<Long, Sight> here = new HashMap<>();
            try {
                dim.surface(file, rx, rz, (x, z, c) -> {
                    if (c.block() == null || c.block().equals("minecraft:air")) return;
                    Sight s = here.computeIfAbsent(ImageRenderer.chunkKey(x >> 4, z >> 4), k -> new Sight());
                    int i = (x & 15) << 4 | z & 15;
                    s.blocks()[i] = plain(c.block());
                    s.heights()[i] = c.height();
                });
            } catch (IOException | RuntimeException e) {
                continue;
            }
            here.forEach(result::putIfAbsent);
        }
        return result;
    }

    /** Selbst Gesehenes der eigenen Karte in dieser Gegend: nur Chunks, deren Alter nicht das einer Xaero-Datei ist. */
    private static Map<Long, Sight> own(MapStore store, String layer, ChunkTimes times, Set<Integer> imported, int rx, int rz) {
        Map<Long, Sight> result = new HashMap<>();
        Region region = store.readRegion(layer, rx, rz);
        if (region == null) return result;
        for (int cz = rz * 32; cz < rz * 32 + 32; cz++) {
            for (int cx = rx * 32; cx < rx * 32 + 32; cx++) {
                int seen = times.seconds(layer, cx, cz);
                if (seen == 0 || imported.contains(seen)) continue;
                Sight s = new Sight();
                for (int i = 0; i < 256; i++) {
                    int at = Region.index((cx << 4) + (i >> 4), (cz << 4) + (i & 15));
                    Palette.Entry entry = store.palette.get(region.paletteId[Region.LAYERS - 1][at]);
                    if (entry == null) continue;
                    s.blocks()[i] = entry.blockName();
                    s.heights()[i] = region.height[Region.LAYERS - 1][at];
                }
                result.put(ImageRenderer.chunkKey(cx, cz), s);
            }
        }
        return result;
    }

    /** Anteil der Spalten, die beide kennen und die denselben Block auf gleicher Höhe zeigen; -1, wenn das zu wenige sind. */
    private static double same(Sight a, Sight b) {
        int both = 0, equal = 0;
        for (int i = 0; i < 256; i++) {
            if (a.blocks()[i] == null || b.blocks()[i] == null) continue;
            both++;
            if (a.blocks()[i].equals(b.blocks()[i]) && Math.abs(a.heights()[i] - b.heights()[i]) <= 1) equal++;
        }
        return both < 32 ? -1 : equal / (double) both;
    }

    /** Wie gut die Ränder zum bekannten Nachbarn passen (Anteil Höhen mit höchstens 2 Blöcken Unterschied); -1 ohne Nachbarn. */
    private static double seam(Sight sight, int cx, int cz, Map<Long, Sight> known) {
        int both = 0, close = 0;
        for (int side = 0; side < 4; side++) {
            int dx = side == 0 ? -1 : side == 1 ? 1 : 0, dz = side == 2 ? -1 : side == 3 ? 1 : 0;
            Sight beside = known.get(ImageRenderer.chunkKey(cx + dx, cz + dz));
            if (beside == null) continue;
            for (int k = 0; k < 16; k++) {
                int mine = dx != 0 ? (dx < 0 ? 0 : 15) << 4 | k : k << 4 | (dz < 0 ? 0 : 15);
                int theirs = dx != 0 ? (dx < 0 ? 15 : 0) << 4 | k : k << 4 | (dz < 0 ? 15 : 0);
                if (sight.heights()[mine] == Short.MIN_VALUE || beside.heights()[theirs] == Short.MIN_VALUE) continue;
                both++;
                if (Math.abs(sight.heights()[mine] - beside.heights()[theirs]) <= 2) close++;
            }
        }
        return both < 8 ? -1 : close / (double) both;
    }

    /**
     * {@code maps}: je Karte (Ordnername) ihre Ordner der Dimension {@code dim} aus allen Profilen; {@code main}: die Hauptkarte; {@code imported}:
     * die Alter, die früher aus Xaero-Dateien in die eigene Karte kamen (kein selbst Gesehenes).
     */
    static XaeroPick of(MapStore store, XaeroDimension dim, Map<String, List<Path>> maps, String main, Set<Integer> imported, XaeroImport.Listener listener)
            throws IOException {
        // Je Karte und Gegend ihre Dateien, die neueste zuerst.
        Map<String, Map<String, List<Path>>> files = new LinkedHashMap<>();
        for (var map : maps.entrySet()) {
            Map<String, List<Path>> regions = files.computeIfAbsent(map.getKey(), k -> new HashMap<>());
            for (Path folder : map.getValue()) {
                try (Stream<Path> list = Files.list(folder)) {
                    for (Path file : (Iterable<Path>) list::iterator) {
                        String name = file.getFileName().toString();
                        if (name.matches("-?\\d+_-?\\d+\\.zip")) regions.computeIfAbsent(name.substring(0, name.length() - 4), n -> new ArrayList<>()).add(file);
                    }
                }
            }
            for (List<Path> list : regions.values()) list.sort((a, b) -> Long.compare(XaeroImport.modified(b), XaeroImport.modified(a)));
        }
        Set<String> wanted = new java.util.TreeSet<>();
        files.forEach((map, regions) -> { if (!map.equals(main)) wanted.addAll(regions.keySet()); });

        Map<String, Map<Long, Byte>> verdicts = new LinkedHashMap<>();
        /* Wie die Ränder an Bekanntes anschließen: schwächer als ein Vergleich, zählt nur für Stücke ohne jeden. */
        Map<String, Map<Long, Byte>> edges = new HashMap<>();
        /* Chunks, die die Hauptkarte selbst hat: Dort kommt aus anderen Karten nur, was sicher dasselbe zeigt. */
        Set<Long> covered = new HashSet<>();
        Set<String> judged = new HashSet<>();
        ChunkTimes times = store == null ? null : new ChunkTimes(store);
        int number = 0;
        for (String name : wanted) {
            if (listener != null) {
                if (listener.cancelled()) break;
                listener.report(number++, wanted.size(), "Comparing Xaero maps");
            }
            int split = name.indexOf('_');
            int rx = Integer.parseInt(name.substring(0, split)), rz = Integer.parseInt(name.substring(split + 1));
            Map<Long, Sight> known = store == null ? new HashMap<>() : own(store, dim.layer, times, imported, rx, rz);
            Map<Long, Sight> head = sights(dim, files.getOrDefault(main, Map.of()).getOrDefault(name, List.of()), rx, rz);
            covered.addAll(head.keySet());
            known.putAll(head);
            for (var map : files.entrySet()) {
                if (map.getKey().equals(main) || !map.getValue().containsKey(name)) continue;
                Map<Long, Byte> out = verdicts.computeIfAbsent(map.getKey(), k -> new HashMap<>());
                judged.add(map.getKey() + "/" + name);
                for (var chunk : sights(dim, map.getValue().get(name), rx, rz).entrySet()) {
                    Sight there = known.get(chunk.getKey());
                    double share = there == null ? -1 : same(chunk.getValue(), there);
                    out.put(chunk.getKey(), share < 0 ? UNKNOWN : share >= SAME ? MATCH : share < FOREIGN ? CONTRA : UNKNOWN);
                    if (there != null) continue;
                    double edge = seam(chunk.getValue(), (int) (chunk.getKey() >> 32), chunk.getKey().intValue(), known);
                    if (edge >= 0.75 || edge >= 0 && edge < 0.4) edges.computeIfAbsent(map.getKey(), k -> new HashMap<>()).put(chunk.getKey(), edge < 0.4 ? CONTRA : MATCH);
                }
            }
        }

        Map<String, Set<Long>> accepted = new HashMap<>();
        Map<String, Boolean> trusted = new HashMap<>();
        for (var map : verdicts.entrySet()) {
            Map<Long, Byte> chunks = map.getValue();
            long match = chunks.values().stream().filter(v -> v == MATCH).count(), contra = chunks.values().stream().filter(v -> v == CONTRA).count();
            boolean reliable = match + contra > 0 && match >= TRUSTED * (match + contra);
            trusted.put(map.getKey(), reliable);
            // Nicht Vergleichbares bekommt das Urteil des nächsten verglichenen Chunks: Welle von allen zugleich, Widerspruch zuerst.
            Map<Long, Byte> spread = new HashMap<>();
            ArrayDeque<Long> wave = new ArrayDeque<>();
            for (byte first : new byte[] {CONTRA, MATCH}) {
                for (var c : chunks.entrySet()) {
                    if (c.getValue() != first) continue;
                    spread.put(c.getKey(), first);
                    wave.add(c.getKey());
                }
            }
            while (!wave.isEmpty()) {
                long key = wave.poll();
                for (long next : beside(key)) {
                    if (chunks.containsKey(next) && !spread.containsKey(next)) {
                        spread.put(next, spread.get(key));
                        wave.add(next);
                    }
                }
            }
            // Stücke ohne jeden Vergleich: gemeinsam nach ihren Rändern.
            Map<Long, Byte> edge = edges.getOrDefault(map.getKey(), Map.of());
            for (long start : chunks.keySet()) {
                if (spread.containsKey(start)) continue;
                List<Long> piece = new ArrayList<>(List.of(start));
                Set<Long> seen = new HashSet<>(piece);
                int fits = 0, breaks = 0;
                for (int i = 0; i < piece.size(); i++) {
                    byte side = edge.getOrDefault(piece.get(i), UNKNOWN);
                    if (side == MATCH) fits++;
                    else if (side == CONTRA) breaks++;
                    for (long next : beside(piece.get(i))) if (chunks.containsKey(next) && !spread.containsKey(next) && seen.add(next)) piece.add(next);
                }
                byte verdict = fits > breaks ? MATCH : breaks > fits ? CONTRA : reliable ? MATCH : CONTRA;
                for (long key : piece) spread.put(key, verdict);
            }
            Set<Long> take = new HashSet<>();
            for (var c : chunks.entrySet()) {
                // Wo die Hauptkarte selbst etwas hat, zählt nur der eigene Vergleich.
                if ((covered.contains(c.getKey()) ? c.getValue() : spread.get(c.getKey())) == MATCH) take.add(c.getKey());
            }
            accepted.put(map.getKey(), take);
        }
        return new XaeroPick(main, accepted, trusted, judged);
    }

    private static long[] beside(long key) {
        int cx = (int) (key >> 32), cz = (int) key;
        return new long[] {ImageRenderer.chunkKey(cx - 1, cz), ImageRenderer.chunkKey(cx + 1, cz), ImageRenderer.chunkKey(cx, cz - 1), ImageRenderer.chunkKey(cx, cz + 1)};
    }

    /** Die Alter, die frühere Übernahmen aus Xaero-Dateien hinterlassen haben (aus den Erledigt-Listen). */
    static Set<Integer> importedStamps(MapStore store, List<String> lists) throws IOException {
        Set<Integer> stamps = new HashSet<>();
        for (String list : lists) {
            Path file = store.root().resolve(list);
            if (!Files.isRegularFile(file)) continue;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int tab = line.lastIndexOf('\t');
                if (tab > 0) stamps.add((int) Math.max(60, Long.parseLong(line.substring(tab + 1).trim())));
            }
        }
        return stamps;
    }
}
