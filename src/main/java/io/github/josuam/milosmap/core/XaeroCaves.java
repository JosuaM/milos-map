package io.github.josuam.milosmap.core;

import io.github.josuam.milosmap.core.Pillars.Cell;
import io.github.josuam.milosmap.core.Pillars.Chunk;
import io.github.josuam.milosmap.core.Pillars.Run;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Übernimmt die Höhenschichten aus Xaeros Weltkarte (Höhlen, Keller, Räume, der Nether unter der Decke) in die eigenen Blocksäulen ({@link PillarStore}, Art innen). Xaero kennt je Säule und
 * Schicht nur den ersten Boden unter der Höhe, auf der seine Höhlenansicht stand: keine Wände und keine Decken. Was die Mod oder der
 * Kartenserver dort schon gesehen haben, bleibt. Xaeros Dateien werden nur gelesen.
 */
public final class XaeroCaves {
    /**
     * „-3“: Bis 0.60.1 wählte die Automatik oft eine kleine Nebenkarte ohne Höhlen statt der Hauptkarte; darum wird noch einmal
     * gelesen. („-2“: Bis 0.58.0 fielen fast alle Böden in Häusern weg.)
     */
    /** Ab hier ist es die Netherdecke selbst: Die zeigt schon ihre Karte. */
    static final int NETHER_ROOF = 127;
    /** Boden unter einer Baumkrone ist keine Höhle. */
    private static final int CROWN = 24;
    /** So nah an einem bekannten Block derselben Säule ist es derselbe Boden, nur von einem anderen Tag. */
    private static final int SAME = 4;

    /** Die Blockarten zu Xaeros Namen; im Spiel aus dessen Modellen. */
    public interface Blocks {
        Map<String, Cell> of(Set<String> names);
    }

    private XaeroCaves() {}

    /** Ob hier schon einmal aus Xaero übernommen wurde, die Höhenschichten aber noch nicht vollständig. */
    public static boolean missing(MapStore store) {
        return missing(store, XaeroDimension.OVERWORLD);
    }

    public static boolean missing(MapStore store, XaeroDimension dim) {
        return XaeroImport.imported(store) && !XaeroDimension.complete(store, dim.caves());
    }

    public static int run(MapStore store, Path profiles, String chosen, Blocks blocks, XaeroImport.Listener listener) throws IOException {
        return run(store, XaeroDimension.OVERWORLD, profiles, chosen, blocks, listener);
    }

    /** Zurück: wie viele Chunks etwas dazubekamen. Nie zweimal gleichzeitig (Knopf und Nachholen). */
    public static synchronized int run(MapStore store, XaeroDimension dim, Path profiles, String chosen, Blocks blocks, XaeroImport.Listener listener)
            throws IOException {
        Map<String, List<Path>> regions = XaeroImport.caveFiles(store, dim, store.root().getFileName().toString(), profiles, chosen);
        Path doneFile = store.root().resolve(dim.caves());
        Set<String> done = new HashSet<>(Files.isRegularFile(doneFile) ? Files.readAllLines(doneFile, StandardCharsets.UTF_8) : List.of());
        Map<String, Integer> tints = regions.isEmpty() ? Map.of() : XaeroImport.tintColors(store);
        XaeroPick pick = regions.isEmpty() ? XaeroPick.ALL : XaeroImport.pick(store, dim, store.root().getFileName().toString(), profiles, chosen, listener);
        Map<String, Cell> cells = new HashMap<>();
        int number = 0, added = 0;
        for (var region : regions.entrySet()) {
            if (listener.cancelled()) break;
            listener.report(number++, regions.size(), added + " chunks");
            List<String> marks = new ArrayList<>();
            for (Path file : region.getValue()) marks.add(file + "\t" + XaeroImport.modified(file));
            if (done.containsAll(marks)) continue;
            String[] at = region.getKey().split("_");
            added += region(store, dim, region.getValue(), Integer.parseInt(at[0]), Integer.parseInt(at[1]), pick, blocks, cells, tints);
            store.pillars.save();
            marks.removeIf(done::contains);
            Files.write(doneFile, marks, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        if (!listener.cancelled()) XaeroDimension.markComplete(store, dim.caves());
        return added;
    }

    private static int region(MapStore store, XaeroDimension dim, List<Path> files, int rx, int rz, XaeroPick pick, Blocks blocks, Map<String, Cell> cells,
            Map<String, Integer> tints) {
        Region own = store.readRegion(dim.layer, rx, rz), shared = store.readRegion(MapStore.sharedLayer(dim.layer), rx, rz);
        Map<Long, List<TreeMap<Integer, XaeroImport.Column>>> chunks = new HashMap<>();
        // Nether und End: Was die Hauptkarte dort kennt, wird nicht mit anderen Karten gemischt (von oben sehen sie alle gleich aus).
        Set<Long> fromMain = new HashSet<>();
        List<Path> ordered = new ArrayList<>(files);
        if (dim != XaeroDimension.OVERWORLD) ordered.sort(java.util.Comparator.comparingInt(f -> XaeroPick.mapOf(f).equals(pick.main()) ? 0 : 1));
        int roof = dim == XaeroDimension.NETHER ? NETHER_ROOF : Integer.MAX_VALUE;
        for (Path file : ordered) { // das Neueste zuerst: Es gilt, wo zwei Schichten denselben Boden kennen
            boolean main = XaeroPick.mapOf(file).equals(pick.main());
            Map<Long, List<TreeMap<Integer, XaeroImport.Column>>> here = new HashMap<>();
            try {
                XaeroImport.read(file, rx, rz, (x, z, c) -> {
                    if (c.block() == null || c.block().equals("minecraft:air") || c.height() >= roof || !pick.takesCave(file, x >> 4, z >> 4)
                            || !below(store, own, shared, x, z, c.height())) return;
                    column(here, x, z).put(c.height(), c);
                });
            } catch (IOException | RuntimeException e) {
                System.err.println("Skipped " + file + ": " + e);
                continue;
            }
            here.forEach((key, columns) -> {
                if (main) fromMain.add(key);
                else if (dim != XaeroDimension.OVERWORLD && fromMain.contains(key)) return;
                List<TreeMap<Integer, XaeroImport.Column>> all = chunks.computeIfAbsent(key, k -> empty());
                for (int i = 0; i < 256; i++) if (columns.get(i) != null) {
                    if (all.get(i) == null) all.set(i, new TreeMap<>());
                    columns.get(i).forEach(all.get(i)::putIfAbsent);
                }
            });
        }
        Set<String> names = new HashSet<>();
        for (var columns : chunks.values()) for (var column : columns) if (column != null) for (var c : column.values()) {
            names.add(c.block());
            names.addAll(c.overlays());
        }
        names.removeAll(cells.keySet());
        if (!names.isEmpty()) cells.putAll(blocks.of(names));
        int added = 0;
        for (var e : chunks.entrySet()) {
            int cx = (int) (e.getKey() >> 32), cz = e.getKey().intValue();
            Chunk floors = floors(chunks, cx, cz, cells, tints);
            // Lesen, zusammenführen und schreiben in einem: Sonst ginge verloren, was die Aufzeichnung dazwischen schreibt.
            synchronized (store.pillars) {
                Chunk before = Pillars.merge(known(store, dim, true, cx, cz, true), known(store, dim, false, cx, cz, true));
                Chunk outside = Pillars.merge(known(store, dim, true, cx, cz, false), known(store, dim, false, cx, cz, false));
                between.run();
                Chunk now = add(before, outside, floors);
                if (now == before || now.empty()) continue;
                byte[] packed = Pillars.encode(now);
                if (packed == null) continue;
                store.pillars.putImported(dim.server, cx, cz, packed);
                added++;
            }
        }
        return added;
    }

    /** Nur für den Selbsttest: läuft zwischen Lesen und Schreiben eines Chunks. */
    static Runnable between = () -> {};

    private static List<TreeMap<Integer, XaeroImport.Column>> empty() { return new ArrayList<>(java.util.Collections.nCopies(256, null)); }

    private static TreeMap<Integer, XaeroImport.Column> column(Map<Long, List<TreeMap<Integer, XaeroImport.Column>>> chunks, int x, int z) {
        var columns = chunks.computeIfAbsent(ImageRenderer.chunkKey(x >> 4, z >> 4), k -> empty());
        int i = (x & 15) << 4 | z & 15;
        if (columns.get(i) == null) columns.set(i, new TreeMap<>());
        return columns.get(i);
    }

    private static Chunk known(MapStore store, XaeroDimension dim, boolean own, int cx, int cz, boolean inside) {
        byte[] packed = store.pillars.packed(own, dim.server, cx, cz, inside);
        try {
            return packed == null ? null : Pillars.decode(packed);
        } catch (IOException e) {
            return null;
        }
    }

    /** Ob diese Höhe unter der Oberfläche liegt: Auch im Freien hält Xaeros Höhlenansicht den Boden fest, den zeigt schon die Karte. */
    private static boolean below(MapStore store, Region own, Region shared, int x, int z, int height) {
        int i = Region.index(x, z), l = Region.LAYERS - 1;
        Region top = own != null && own.isKnown(i) ? own : shared != null && shared.isKnown(i) ? shared : null;
        if (top == null) return true;
        while (l > 0 && top.paletteId[l][i] == 0) l--;
        int surface = top.height[l][i];
        if (height >= surface) return false;
        Palette.Entry entry = store.palette.get(top.paletteId[l][i]);
        return entry == null || !entry.isLeaves() || surface - height > CROWN;
    }

    /** Xaeros Böden eines Chunks als Säulen. Frei ist nur, was sicher ist: die Oberseite, und die Seite zu einem Boden, der einen Block tiefer liegt. */
    private static Chunk floors(Map<Long, List<TreeMap<Integer, XaeroImport.Column>>> chunks, int cx, int cz, Map<String, Cell> cells, Map<String, Integer> tints) {
        int[][] sides = {{Pillars.NORTH, 0, -1}, {Pillars.EAST, 1, 0}, {Pillars.SOUTH, 0, 1}, {Pillars.WEST, -1, 0}};
        var columns = chunks.get(ImageRenderer.chunkKey(cx, cz));
        Run[][] out = new Run[256][];
        XaeroImport.Column ground = null;
        for (int i = 0; i < 256; i++) {
            out[i] = Pillars.NONE;
            if (columns.get(i) == null) continue;
            List<Run> runs = new ArrayList<>();
            int last = Integer.MAX_VALUE;
            for (var c : columns.get(i).descendingMap().values()) {
                Cell cell = cells.getOrDefault(c.block(), Cell.AIR);
                int top = Math.min(c.top(), last - 1);
                // Wasser und Lava über dem Boden: Nur ihre Oberfläche ist zu sehen.
                for (String overlay : c.overlays()) {
                    Cell over = cells.getOrDefault(overlay, Cell.AIR);
                    if (over.kind() == null || (over.kind().flags() & 2) == 0 || top <= c.height()) continue;
                    runs.add(new Run(top, 1, over.kind(), Pillars.UP, tint(overlay, c.biome(), over, tints)));
                    break;
                }
                if (c.height() >= last) continue;
                boolean covers = cell.kind() != null && (cell.kind().flags() & 1) != 0;
                if (cell.kind() != null) {
                    int faces = Pillars.UP;
                    for (int[] s : sides) {
                        if ((cell.closed() & s[0]) == 0 && cell.kind().boxes().length > 0) { faces |= s[0]; continue; }
                        int x = (cx << 4 | i >> 4) + s[1], z = (cz << 4 | i & 15) + s[2];
                        var beside = chunks.get(ImageRenderer.chunkKey(x >> 4, z >> 4));
                        var floor = beside == null ? null : beside.get((x & 15) << 4 | z & 15);
                        if (covers && floor != null && floor.containsKey(c.height() - 1) && !floor.containsKey(c.height())) faces |= s[0];
                    }
                    runs.add(new Run(c.height(), 1, cell.kind(), faces, tint(c.block(), c.biome(), cell, tints)));
                    last = c.height();
                }
                if (covers) { ground = c; continue; }
                // Unter Fackel, Schiene und dergleichen hat Xaero nichts gespeichert: dort liegt, was daneben liegt.
                if (ground != null && Math.abs(ground.height() - c.height() + 1) <= 2) {
                    Cell under = cells.get(ground.block());
                    runs.add(new Run(last = c.height() - 1, 1, under.kind(), Pillars.UP, tint(ground.block(), ground.biome(), under, tints)));
                }
            }
            // Zwei Böden dicht übereinander können sich um einen Block überschneiden: Der obere zählt.
            for (int k = runs.size() - 1; k > 0; k--) if (runs.get(k).top() >= runs.get(k - 1).bottom()) runs.remove(k);
            out[i] = runs.toArray(Run[]::new);
        }
        return new Chunk(out);
    }

    private static int tint(String state, String biome, Cell cell, Map<String, Integer> tints) {
        if (!cell.tinted()) return Pillars.UNTINTED;
        int bracket = state.indexOf('[');
        String block = bracket < 0 ? state : state.substring(0, bracket);
        return tints.getOrDefault(block + " " + biome, tints.getOrDefault(block + " minecraft:plains", 0xFFFFFF)) & 0xFCFCFC;
    }

    /**
     * {@code before} und dazu die Böden aus {@code floors}, wo niemand hingesehen hat. Gesehenes geht Säule für Säule vor: Wo dort ein Block
     * auf dieser Höhe bekannt ist oder unter einer gesehenen Decke Luft war, kommt nichts dazu. Selbst Gesehenes in {@code floors} bleibt.
     * Gibt es nichts Neues, kommt {@code before} selbst zurück.
     */
    static Chunk add(Chunk before, Chunk outside, Chunk floors) {
        Run[][] fresh = new Run[256][];
        boolean any = false;
        for (int i = 0; i < 256; i++) {
            List<Run> keep = new ArrayList<>();
            Run[] column = floors.columns()[i];
            for (Run r : column) {
                boolean measured = (r.faces() & Pillars.DOWN) != 0 || inRoom(column, r.top() + 1);
                if (!measured && (before != null && inRoom(before.columns()[i], r.top()) || near(before, i, r) || near(outside, i, r))) continue;
                keep.add(r);
            }
            any |= !keep.isEmpty();
            fresh[i] = keep.toArray(Run[]::new);
        }
        return any ? Pillars.merge(before, new Chunk(fresh)) : before == null ? new Chunk(fresh) : before;
    }

    /** Ob auf der Höhe {@code y} dieser Säule gesehene Luft ist: unter einer Decke bis zum nächsten Block darunter. */
    private static boolean inRoom(Run[] column, int y) {
        for (int k = 0; k < column.length; k++) {
            if ((column[k].faces() & Pillars.DOWN) == 0) continue;
            int high = column[k].bottom() - 1;
            int low = k + 1 < column.length ? Math.max(column[k + 1].top() + 1, column[k].bottom() - 32) : high;
            if (y >= low && y <= high) return true;
        }
        return false;
    }

    /** Derselbe Boden ist schon da. Ein Dach darüber zählt nicht: Zwischen ihm und dem Boden ist Luft. */
    private static boolean near(Chunk chunk, int i, Run floor) {
        if (chunk != null) for (Run r : chunk.columns()[i]) if (r.top() >= floor.top() - SAME && r.bottom() <= floor.top() + 1) return true;
        return false;
    }
}
