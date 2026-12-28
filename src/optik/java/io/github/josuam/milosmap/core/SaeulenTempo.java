package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

/**
 * Was die echten Blöcke in einer dicht bebauten Gegend kosten, ohne Spiel: eine erfundene Stadt aus 1024 × 1024 Blöcken (Hochhäuser mit
 * Fenstern, Zimmern und Kellern, darunter Gänge, dazwischen Straßen). Erfassen, Ablegen, Aufschneiden, Zeichnen; mit Prüfsummen, damit ein
 * Umbau dasselbe Bild ergibt. Aufruf: {@code ./gradlew saeulentempo}.
 */
public final class SaeulenTempo {
    private static final String LAYER = "minecraft_overworld";
    private static final int LOW = 20, HIGH = 140, SIDE = 1024;
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();

    private static Pillars.Kind kind(String name, int flags, int color, int... boxes) {
        byte[] b = new byte[boxes.length];
        for (int i = 0; i < b.length; i++) b[i] = (byte) boxes[i];
        return new Pillars.Kind("minecraft:" + name, flags, color, b);
    }

    private static final List<Pillars.Cell> CELLS = List.of(Pillars.Cell.AIR,
            solid("stone", 0x7D7D7D), solid("dirt", 0x866043), new Pillars.Cell(kind("grass_block", 1, 0x7CBD6B), Pillars.Cell.ALL, true), solid("bricks", 0x966153),
            solid("oak_planks", 0xA2834F), new Pillars.Cell(kind("glass", 0, 0xB0D6DB), 0, false), solid("white_concrete", 0xCFD5D6), solid("stone_bricks", 0x7A797A),
            new Pillars.Cell(kind("oak_stairs", 1, 0xA2834F, 0, 0, 0, 16, 8, 16, 0, 8, 8, 16, 16, 16), Pillars.DOWN | Pillars.SOUTH, false),
            new Pillars.Cell(kind("oak_fence", 0, 0xA2834F, 6, 0, 6, 10, 16, 10), 0, false), solid("smooth_stone", 0x9E9E9E), solid("oak_log", 0x6D5532),
            new Pillars.Cell(kind("oak_leaves", 5, 0x59AE30), 0, true));

    private static Pillars.Cell solid(String name, int color) { return new Pillars.Cell(kind(name, 1, color), Pillars.Cell.ALL, false); }

    private static int hash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return (h ^ h >>> 16) & 0xFFFF;
    }

    private static int ground(int x, int z) { return 64 + (int) (4 * Math.sin(x / 90.0) + 4 * Math.cos(z / 70.0)); }

    /** Der Block an einer Stelle: Häuserblocks 24 × 24, Straße 5 breit. */
    private static int block(int x, int y, int z) {
        int bx = Math.floorDiv(x, 24), bz = Math.floorDiv(z, 24), dx = Math.floorMod(x, 24), dz = Math.floorMod(z, 24), g = ground(bx * 24, bz * 24), h = hash(bx, bz);
        boolean street = dx < 5 || dz < 5;
        if (h % 9 == 0 && !street) { // Park
            boolean trunk = dx % 7 == 6 && dz % 7 == 6;
            if (y > g) return y <= g + 5 && trunk ? 12 : y > g + 3 && y < g + 7 && dx % 7 > 3 && dz % 7 > 3 ? 13 : y == g + 1 && (dx == 5 || dz == 5) ? 10 : 0;
            return y == g ? 3 : y > g - 3 ? 2 : 1;
        }
        if (street) {
            if (y > g) return y == g + 1 && dx == 4 && dz % 6 == 5 ? 10 : 0;
            boolean tunnel = y > g - 16 && y < g - 11 && (dx > 0 && dx < 4 || dz > 0 && dz < 4);
            return tunnel ? 0 : y == g ? 11 : y > g - 3 ? 2 : 1;
        }
        int top = g + 8 + h % 7 * 5, floor = Math.floorMod(y - g, 5);
        boolean wall = dx == 5 || dz == 5 || dx == 23 || dz == 23;
        if (y > top) return y == top + 1 && wall ? 9 : 0;
        if (y < g - 10) return 1;
        if (y == top || floor == 0) return dx == 8 && dz > 7 && dz < 11 && y != top ? 0 : y == top ? 8 : 5;
        if (wall) return y < g ? 8 : floor > 1 && floor < 4 && (dx + dz) % 4 > 1 ? 6 : h % 2 == 0 ? 4 : 7;
        boolean inner = (dx == 14 || dz == 14) && !(floor < 3 && (dx == 10 || dz == 10 || dx == 19 || dz == 19));
        if (inner) return 7;
        return floor == 1 && hash(x, z) % 11 == 0 ? 9 : 0;
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("saeulentempo");
        try {
            run(root);
        } finally {
            try (Stream<Path> all = Files.walk(root)) { for (Path p : all.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p); }
        }
    }

    private static void run(Path root) throws Exception {
        MapStore store = new MapStore(root, 64);
        surface(store);
        long cpu = 0, longest = 0, bytes = 0, jobs = 0, looking = 0, columns = 0;
        int[] all = new int[SIDE / 16 * (SIDE / 16) * 2];
        // Wie PillarWatcher: Aufträge zu 4 × 4 Chunks mit einem Chunk Rand.
        for (int fz = 0; fz < SIDE / 16; fz += 4) {
            for (int fx = 0; fx < SIDE / 16; fx += 4) {
                Pillars.Volume v = volume(fx * 16 - 16, fz * 16 - 16);
                long before = THREADS.getCurrentThreadAllocatedBytes(), start = THREADS.getCurrentThreadCpuTime();
                byte[] seen = Pillars.seen(v, true, null);
                looking += THREADS.getCurrentThreadCpuTime() - start;
                for (int i = 0; i < 16; i++) {
                    int cx = fx + i % 4, cz = fz + i / 4;
                    for (int kind = 0; kind < 2; kind++) {
                        long from = THREADS.getCurrentThreadCpuTime();
                        Pillars.Chunk chunk = Pillars.chunk(v, seen, cx, cz, kind == 1, null, (x, y, z, k) -> 0x78B45C);
                        columns += THREADS.getCurrentThreadCpuTime() - from;
                        byte[] packed = Pillars.encode(chunk);
                        all[(cz * (SIDE / 16) + cx) * 2 + kind] = Arrays.hashCode(packed);
                        if (packed == null) throw new IllegalStateException("zu groß");
                        store.pillars.put("overworld", cx, cz, kind == 1, packed);
                    }
                }
                long took = THREADS.getCurrentThreadCpuTime() - start;
                cpu += took;
                longest = Math.max(longest, took);
                bytes += THREADS.getCurrentThreadAllocatedBytes() - before;
                jobs++;
            }
        }
        long start = System.nanoTime();
        store.saveAll();
        System.out.printf("[Säulen] Erfassen: %.1f ms je Auftrag (16 Chunks), längstens %.0f ms (davon Sicht %.1f, Säulen %.1f), %.1f MB angelegt; Ablegen des Rests %d ms, Summe %08x%n", cpu / 1e6 / jobs, longest / 1e6,
                looking / 1e6 / jobs, columns / 1e6 / jobs, bytes / 1048576.0 / jobs, (System.nanoTime() - start) / 1_000_000, Arrays.hashCode(all));
        long disk = size(root.resolve("saeulen")), map = size(root.resolve(LAYER));
        System.out.printf("[Säulen] Platte: %.2f KB je Chunk Säulen, %.2f KB je Chunk Karte%n", disk / 1024.0 / 4096, map / 1024.0 / 4096);
        String cut = Names.CUT;
        for (int y : new int[] {95, 80, 66, 50}) {
            time("Schnitt Y " + y + ", eine Kachel", 1, () -> {
                MapStore.cutY(y - 1); // sonst gälte die Kachel noch
                MapStore.cutY(y);
                return sum(store, store.readRegion(cut, 0, 0));
            });
        }
        time("Schnitt, vier Kacheln im Wechsel", 4, () -> {
            int sum = 1;
            for (int i = 0; i < 4; i++) sum = sum * 31 + sum(store, store.readRegion(cut, i % 2, i / 2));
            return sum;
        });
        ImageRenderer.Piece piece = new ImageRenderer.Piece(store, new Textures(store));
        for (int px : new int[] {8, 16, 32}) {
            for (boolean whole : new boolean[] {true, false}) {
                MapStore.cutY(80);
                time("Räumlich " + px + " px/Block, " + (whole ? "ganz" : "aufgeschnitten"), 16, () -> {
                    int sum = 1;
                    for (int i = 0; i < 16; i++) {
                        var image = piece.raised(whole ? LAYER : cut, 128 + i % 4 * 32, 128 + i / 4 * 32, 32, px, 40, 100, true, () -> false);
                        var mesh = image.mesh();
                        sum = sum * 31 + Arrays.hashCode(Arrays.copyOf(image.argb(), image.width() * image.height()));
                        sum = sum * 31 + Arrays.hashCode(Arrays.copyOf(mesh.quads(), mesh.units()[mesh.unitCount() * 4] * Relief3d.Mesh.NUMBERS));
                        image.done();
                    }
                    return sum;
                });
            }
        }
        int[] step = {0};
        time("Eine Stufe des Reglers, 15 Stücke im Blick", 1, () -> {
            MapStore.cutY(70 + step[0]++ % 24);
            for (int i = 0; i < 15; i++) piece.raised(cut, 448 + i % 5 * 32, 480 + i / 5 * 32, 32, 16, 40, 100, true, () -> false).done();
            return 0;
        });
        System.gc();
        Runtime r = Runtime.getRuntime();
        System.out.printf("[Säulen] Speicher danach: %d MB%n", r.totalMemory() - r.freeMemory() >> 20);
        java.lang.ref.Reference.reachabilityFence(store);
    }

    private static long size(Path folder) throws IOException {
        try (Stream<Path> all = Files.walk(folder)) { return all.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum(); }
    }

    /** Höhe und Farbton zählen nur, wo auch ein Block steht. */
    private static int sum(MapStore store, Region r) {
        int sum = 1;
        int[] names = new int[store.palette.size() + 1]; // nicht die Nummern: Die hängen daran, wer zuerst fragte
        for (int id = 1; id <= store.palette.size(); id++) if (store.palette.get(id) != null) names[id] = store.palette.get(id).texture().hashCode();
        for (int l = 0; l < Region.LAYERS; l++) {
            for (int i = 0; i < Region.CELLS; i++) if (r.paletteId[l][i] != 0) sum = ((sum * 31 + i) * 31 + names[r.paletteId[l][i]]) * 31 + (r.height[l][i] * 31 + r.tint[l][i]);
        }
        return sum;
    }

    private static Pillars.Volume volume(int x0, int z0) {
        int wide = 96, high = HIGH - LOW;
        char[] cells = new char[wide * wide * high];
        for (int y = 0; y < high; y++) for (int z = 0; z < wide; z++) for (int x = 0; x < wide; x++) cells[(y * wide + z) * wide + x] = (char) block(x0 + x, y + LOW, z0 + z);
        return new Pillars.Volume(x0, LOW, z0, wide, high, cells, CELLS, new boolean[wide * wide]);
    }

    /** Die Karte dazu, wie ChunkScanner sie aufnimmt: bis zum ersten deckenden Block. */
    private static void surface(MapStore store) throws IOException {
        Map<Integer, Short> ids = new HashMap<>();
        for (int i = 1; i < CELLS.size(); i++) {
            Pillars.Kind k = CELLS.get(i).kind();
            ids.put(i, (short) store.palette.idFor("probe/" + k.name().replace(':', '/'), k.flags(), k.color(), k.name()));
        }
        for (int t = 0; t < 4; t++) {
            Region r = new Region(t % 2, t / 2);
            for (int i = 0; i < Region.CELLS; i++) {
                int x = r.rx * 512 + (i & 511), z = r.rz * 512 + i / 512, through = 0, last = 0;
                short[] id = new short[Region.LAYERS], height = new short[Region.LAYERS];
                int[] tint = {0xFFFFFF, 0xFFFFFF, 0xFFFFFF};
                for (int y = HIGH; y >= LOW; y--) {
                    int b = block(x, y, z);
                    if (b == 0 || b == last) continue;
                    last = b;
                    boolean covers = (CELLS.get(b).kind().flags() & 1) != 0;
                    if (!covers && through == Region.LAYERS - 1) continue;
                    int l = covers ? Region.LAYERS - 1 : through++;
                    id[l] = ids.get(b);
                    height[l] = (short) y;
                    if (CELLS.get(b).tinted()) tint[l] = 0x78B45C;
                    if (covers) break;
                }
                r.set(i, id, height, tint);
            }
            store.keep(LAYER, r);
        }
    }

    private static void time(String name, int count, Callable<Integer> work) throws Exception {
        long first = System.nanoTime();
        int sum = work.call();
        first = System.nanoTime() - first;
        long end = System.nanoTime() + 600_000_000L, bytes = 0;
        List<Long> took = new ArrayList<>();
        while (took.size() < 5 || System.nanoTime() < end) {
            long allocated = THREADS.getCurrentThreadAllocatedBytes(), start = System.nanoTime();
            if (work.call() != sum) throw new IllegalStateException(name + ": jedes Mal ein anderes Bild");
            took.add(System.nanoTime() - start);
            bytes = THREADS.getCurrentThreadAllocatedBytes() - allocated;
        }
        took.sort(null);
        System.out.printf("[Säulen] %-42s Mitte %7.2f ms, beim ersten Mal %7.1f ms, %6.1f MB, Summe %08x%n", name, took.get(took.size() / 2) / 1e6 / count, first / 1e6 / count,
                bytes / 1048576.0 / count, sum);
    }
}
