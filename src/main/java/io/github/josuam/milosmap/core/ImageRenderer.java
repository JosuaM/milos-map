package io.github.josuam.milosmap.core;

import io.github.josuam.milosmap.share.core.Tex;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * Draws a rectangular area of the recorded map as a top-down PNG, using the real block textures, height relief, shadows and
 * translucent water. Every block becomes {@code px × px} pixels.
 */
public final class ImageRenderer {
    /** The PNG format limits the length of one side (the counter is 31 bit). Below that only memory decides. */
    public static final long MAX_SIDE = Integer.MAX_VALUE - 16L;
    /** How far (in blocks) to the north-west the renderer looks for shadow casters, at most. */
    public static final int MAX_SHADOW_REACH = 48;
    /** Space (bytes) for the two row buffers together; large images are drawn in narrow bands. */
    static volatile long bufferBytes = 48L << 20;
    /** Memory of one full tile in the renderer (palette ids, heights, tints) plus the height field. */
    static final long REGION_BYTES = 7L << 20;
    /** Width of one work packet in blocks. */
    static final int PACKET = 32;

    /**
     * The area in block coordinates (both corners included) and the render settings.
     * {@code shadow}: strength of the shadows in percent (0 = none). {@code shadowLength}: how far they reach, in percent
     * (100 = sun at 45 degrees, 200 = twice as long, 50 = half as long).
     */
    public record Request(int x1, int z1, int x2, int z2, int px, int shadow, int shadowLength, boolean light) {
        public Request(int x1, int z1, int x2, int z2, int px, int shadow) { this(x1, z1, x2, z2, px, shadow, 100, false); }

        public Request(int x1, int z1, int x2, int z2, int px, int shadow, int shadowLength) { this(x1, z1, x2, z2, px, shadow, shadowLength, false); }

        public Request {
            if (x1 > x2) { int t = x1; x1 = x2; x2 = t; }
            if (z1 > z2) { int t = z1; z1 = z2; z2 = t; }
            shadow = Math.max(0, Math.min(100, shadow));
            shadowLength = Math.max(10, Math.min(400, shadowLength));
        }
        public int blocksWide() { return x2 - x1 + 1; }
        public int blocksHigh() { return z2 - z1 + 1; }
        public long pixelWidth() { return ((long) x2 - x1 + 1) * px; }
        public long pixelHeight() { return ((long) z2 - z1 + 1) * px; }
    }

    /** Wie stark Wasser deckt: flach und was bis 16 Blöcke Tiefe dazukommt (im Spiel ist auch flaches Wasser kräftig blau). */
    static final float WATER_SHALLOW = 0.85f, WATER_DEEPER = 0.10f;

    /** Progress callback; also lets the caller cancel. */
    public interface Progress {
        void report(double fraction);
        boolean cancelled();
    }

    public record Result(Path image, Path info, int pixelWidth, int pixelHeight, long bytes, long knownBlocks) {}

    /** A request that cannot be rendered: a translation key plus its arguments, so the UI can show it in the player's language. */
    public record Problem(String key, Object... args) {}

    /** Thrown when the caller cancelled the render. */
    public static final class CancelledException extends IOException {
        public CancelledException() { super("Cancelled"); }
    }

    private ImageRenderer() {}

    /**
     * Checks the request and returns the problem, or {@code null} if it is fine. There is no fixed size limit: drawing happens
     * in strips, so only a row of tiles and two image rows have to fit into memory.
     */
    public static Problem check(Request r) {
        if (r.px() < 1 || r.px() > 128) return new Problem("milos_map.problem.resolution");
        // The loops over block coordinates would run past the largest number and never end (the world itself ends at 30 000 000).
        long edge = Integer.MAX_VALUE - 1024L;
        if (r.x1() < -edge || r.z1() < -edge || r.x2() > edge || r.z2() > edge) {
            return new Problem("milos_map.problem.too_large", r.pixelWidth(), r.pixelHeight());
        }
        if (r.pixelWidth() > MAX_SIDE / 4 || r.pixelHeight() > MAX_SIDE) {
            return new Problem("milos_map.problem.too_large", r.pixelWidth(), r.pixelHeight());
        }
        long available = Runtime.getRuntime().maxMemory();
        long needed = memoryNeeded(r);
        if (needed > available * 7 / 10) {
            return new Problem("milos_map.problem.memory", r.pixelWidth(), r.pixelHeight(), needed >> 20, available >> 20);
        }
        return null;
    }

    /** Rough memory need in bytes: one row of tiles side by side, three image rows and the buffers. */
    static long memoryNeeded(Request r) {
        long tiles = (r.blocksWide() + 2L * MAX_SHADOW_REACH) / Region.SIZE + 3;
        return tiles * REGION_BYTES + r.pixelWidth() * 12L + Math.min(bufferBytes, r.pixelWidth() * 4L * r.px() * 2) + (24L << 20);
    }

    public static Result render(MapStore store, String dimension, Request r, Path target, Progress progress) throws IOException {
        return render(store, dimension, r, target, progress, "", "");
    }

    /** Like above; {@code name} (typed by the player, may be empty) and {@code world} are noted in the file next to the image. */
    public static Result render(MapStore store, String dimension, Request r, Path target, Progress progress, String name, String world) throws IOException {
        Problem problem = check(r);
        if (problem != null) throw new IOException("Request cannot be rendered: " + problem.key());
        final int s = r.px();
        final int blocksWide = r.blocksWide();
        final int blocksHigh = r.blocksHigh();
        final int pw = (int) r.pixelWidth();
        final int ph = (int) r.pixelHeight();
        final Textures textures = new Textures(store);
        // A band is as high as two buffers fit into bufferBytes (at least one pixel row).
        final int band = (int) Math.max(1, Math.min(s, bufferBytes / 2 / (4L * pw)));
        final int workers = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 3));
        final ExecutorService pool = Executors.newFixedThreadPool(workers, daemonThreads("milosmap-draw"));
        final ExecutorService writer = Executors.newSingleThreadExecutor(daemonThreads("milosmap-write"));
        final ThreadLocal<Scratch> scratch = ThreadLocal.withInitial(() -> new Scratch(s));
        final LongAdder known = new LongAdder();
        final Terrain terrain = new Terrain(store, dimension, pool, Math.floorDiv(r.x1() - MAX_SHADOW_REACH, Region.SIZE),
                Math.floorDiv(r.x2() + Light.margin(r.shadowLength()), Region.SIZE), r.light()); // die Morgensonne wirft von Osten
        final int sun = Light.sun(); // einmal je Bild
        final ThreadLocal<Light> lights = ThreadLocal.withInitial(() -> r.light() ? new Light(terrain::height, r.shadow(), r.shadowLength(), sun).detail(s) : null);
        Files.createDirectories(target.getParent());
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try (OutputStream fileOut = Files.newOutputStream(temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
             PngWriter png = new PngWriter(new BufferedOutputStream(fileOut, 1 << 16), pw, ph)) {
            int[][][] buffers = {new int[band][pw], new int[band][pw]};
            @SuppressWarnings("unchecked")
            Future<Void>[] pending = new Future[2];
            int flip = 0;
            try {
                for (int bz = r.z1(); bz <= r.z2(); bz++) {
                    if (progress != null && progress.cancelled()) throw new CancelledException();
                    terrain.useStrip(Math.floorDiv(bz, Region.SIZE));
                    for (int py0 = 0; py0 < s; py0 += band) {
                        final int py1 = Math.min(s, py0 + band);
                        final int blockZ = bz, bandStart = py0;
                        int b = flip++ & 1;
                        await(pending[b]);
                        pending[b] = null;
                        final int[][] rows = buffers[b];
                        List<Callable<Void>> packets = new ArrayList<>();
                        for (int packetStart = r.x1(); packetStart <= r.x2(); packetStart += PACKET) {
                            final int from = packetStart, to = (int) Math.min((long) r.x2(), (long) packetStart + PACKET - 1);
                            packets.add(() -> {
                                if (progress != null && progress.cancelled()) return null;
                                Scratch k = scratch.get();
                                Light light = lights.get();
                                for (int bx = from; bx <= to; bx++) {
                                    Region region = terrain.full(bx, blockZ);
                                    if (drawBlock(store.palette, textures, terrain, region, bx, blockZ, s, bandStart, py1, r.shadow(), r.shadowLength(), light, 0, 0, 0, k) && bandStart == 0) known.increment();
                                    int ox = (bx - r.x1()) * s;
                                    for (int py = bandStart; py < py1; py++) {
                                        int[] row = rows[py - bandStart];
                                        int q0 = py * s;
                                        for (int px = 0; px < s; px++) {
                                            row[ox + px] = argb(k, q0 + px);
                                        }
                                    }
                                }
                                return null;
                            });
                        }
                        for (Future<Void> future : pool.invokeAll(packets)) await(future);
                        if (progress != null && progress.cancelled()) throw new CancelledException();
                        final int rowCount = py1 - py0;
                        // While the writer compresses this band, the workers already draw the next one.
                        pending[b] = writer.submit(() -> {
                            for (int row = 0; row < rowCount; row++) png.writeRow(rows[row], 0);
                            return null;
                        });
                        if (progress != null) progress.report((bz - r.z1() + py1 / (double) s) / blocksHigh);
                    }
                }
                for (int i = 0; i < 2; i++) await(pending[i]);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancelledException();
            } finally {
                pool.shutdownNow();
                writer.shutdown();
                try { writer.awaitTermination(30, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            // Also when memory ran out: otherwise a half-written file of many gigabytes stays in the export folder.
            try { Files.deleteIfExists(temp); } catch (IOException ignored) { /* nothing to do */ }
            throw e;
        }
        SafeFile.replace(temp, target);
        Path info = target.resolveSibling(target.getFileName().toString().replaceAll("\\.png$", "") + ".json");
        long total = (long) blocksWide * blocksHigh;
        Integer below = Names.belowY(dimension);
        String json = "{\n"
                + "  \"format\": 2,\n"
                + "  \"name\": " + Names.json(Names.sanitize(name)) + ",\n"
                + "  \"world\": " + Names.json(world) + ",\n"
                + "  \"dimension\": " + Names.json(Names.dimensionLabel(dimension)) + ",\n"
                + "  \"layer\": " + Names.json(Names.label(dimension)) + ",\n"
                + "  \"netherRoof\": " + Names.isRoof(dimension) + ",\n"
                + (below == null ? "" : "  \"belowY\": " + below + ",\n")
                + "  \"x1\": " + r.x1() + ", \"z1\": " + r.z1() + ", \"x2\": " + r.x2() + ", \"z2\": " + r.z2() + ",\n"
                + "  \"pixelsPerBlock\": " + s + ",\n"
                + "  \"texturePixels\": " + textures.largestSize() + ",\n"
                + "  \"widthPixels\": " + pw + ", \"heightPixels\": " + ph + ",\n"
                + "  \"unknownBlocks\": " + (total - known.sum()) + ",\n"
                + "  \"created\": \"" + OffsetDateTime.now() + "\"\n}\n";
        // Written last and in one step: who finds this file knows that the image next to it is complete.
        Path infoTemp = info.resolveSibling(info.getFileName() + ".tmp");
        Files.writeString(infoTemp, json, StandardCharsets.UTF_8);
        SafeFile.replace(infoTemp, info);
        return new Result(target, info, pw, ph, Files.size(target), known.sum());
    }

    // ----- A piece of the map in memory (the zoomed-in map in the game) ----------------------------------------------------

    /** What a block is drawn from: the tile it lies in and the surface height at a position. */
    interface Ground extends Tints.Tiles {
        Region full(int x, int z);
        int height(int x, int z);
        @Override default Region at(int x, int z) { return full(x, z); }
    }

    // ----- Tiles for a website ---------------------------------------------------------------------------------------------

    /** The chunk position as one number (used for the lists of changed chunks). */
    public static long chunkKey(int cx, int cz) { return ((long) cx << 32) | (cz & 0xFFFFFFFFL); }

    /** One pixel of a drawn block: from premultiplied colour back to ARGB. */
    static int argb(Scratch k, int p) {
        float alpha = k.pa[p];
        if (alpha <= 0.003f) return 0;
        if (alpha == 1f) return 0xFF000000 | (clamp(k.pr[p]) << 16) | (clamp(k.pg[p]) << 8) | clamp(k.pb[p]); // der Regelfall, ohne Teilen
        return (Math.min(255, (int) (alpha * 255f + 0.5f)) << 24) | (clamp(k.pr[p] / alpha) << 16) | (clamp(k.pg[p] / alpha) << 8) | clamp(k.pb[p] / alpha);
    }

    /** Waits for a task and passes its failure on as an {@link IOException}. */
    static void await(Future<Void> future) throws IOException, InterruptedException {
        if (future == null) return;
        try {
            future.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof OutOfMemoryError oom) throw oom;
            if (cause instanceof RuntimeException re) throw re;
            throw new IOException(String.valueOf(cause), cause);
        }
    }

    /** Workers run at the lowest priority so the game and the server connection never starve. */
    static ThreadFactory daemonThreads(String name) {
        AtomicInteger counter = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, name + "-" + counter.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        };
    }

    /**
     * Blöcke, deren Oberseite das Spiel zufällig dreht. Ohne das ergäbe dasselbe Bild über große Flächen ein Raster; mit ihm darf die
     * Textur auch weit herausgezoomt bleiben.
     */
    static final Set<String> TURNED = Set.of("grass_block", "dirt", "coarse_dirt", "rooted_dirt", "podzol", "mycelium", "dirt_path",
            "sand", "red_sand", "stone", "deepslate", "netherrack", "bedrock");

    /** Je Name einmal gerechnet: gefragt wird für jeden Block jeder gezeichneten Kachel. */
    static final Map<String, Boolean> TURNS = new ConcurrentHashMap<>();

    static boolean turns(String blockName) {
        return blockName != null && TURNS.computeIfAbsent(blockName, ImageRenderer::turnable);
    }

    static boolean turnable(String blockName) {
        String plain = Tex.plain(blockName).split("#", 2)[0];
        return TURNED.contains(plain.substring(plain.indexOf(':') + 1));
    }

    /** 0 bis 3, für dieselbe Stelle immer gleich. */
    static int turn(int x, int z) {
        int h = x * 73428767 ^ z * 9122719;
        return (h ^ h >>> 13) * 0x5bd1e995 >>> 30;
    }

    /** Der Bildpunkt, der nach {@code turn} Vierteldrehungen bei {@code p} liegt, in einem Bild mit {@code s × s} Punkten. */
    static int turned(int p, int s, int turn) {
        int x = p % s, y = p / s;
        return turn == 1 ? (s - 1 - x) * s + y : turn == 2 ? (s - 1 - y) * s + s - 1 - x : x * s + s - 1 - y;
    }

    /** Work buffers of one worker for one block (s × s, premultiplied). */
    static final class Scratch {
        final float[] pr, pg, pb, pa;
        /** Ein Stück der Karte am Bildschirm, kein gespeichertes Bild: mit Körnung und gedrehten Böden. */
        boolean map;
        /** Licht und Schatten einer Zeile ({@link Light#row}). */
        final float[] light, shade;
        Scratch(int s) {
            pr = new float[s * s]; pg = new float[s * s]; pb = new float[s * s]; pa = new float[s * s];
            light = new float[s]; shade = new float[s];
        }
    }

    static int clamp(float v) { return v < 0 ? 0 : Math.min(255, (int) (v + 0.5f)); }

    /** Breite der Kantenstriche in Blöcken bei {@code s} Bildpunkten je Block ({@link Light#light}). */
    static float rim(int s) { return s > 1 ? Math.max(1f / s, 0.09f) : 0; }

    /**
     * Der häufigste Fall eines Kartenstücks: ein einziger, ganz deckender Block ohne Wasser. Dann ist nichts zu mischen, und die
     * Bildpunkte gehen in einem Durchgang ins Bild ({@code out} ab {@code at}, {@code stride} je Zeile), mit denselben Zahlen wie bei
     * {@link #drawBlock}. {@code false}: nicht dieser Fall; was dann schon im Bild steht, wird dort ganz überschrieben.
     */
    static boolean drawPlain(Palette palette, Textures textures, Ground terrain, Region region, int bx, int bz, int s, Light light,
                                     int fromX, int fromZ, int skip, Scratch k, int[] out, int at, int stride) {
        if (light == null || region == null) return false;
        int i = Region.index(bx, bz), only = -1;
        Palette.Entry entry = null;
        for (int layer = 0; layer < Region.LAYERS; layer++) {
            int id = region.paletteId[layer][i];
            if (id == 0 || (skip >> layer & 1) != 0) continue;
            Palette.Entry here = palette.get(id);
            if (here == null || Hidden.hides(here.blockName())) continue;
            if (only >= 0) return false;
            only = layer;
            entry = here;
        }
        if (only < 0 || entry.isWater()) return false;
        int h0 = terrain.height(bx, bz);
        if (h0 == Short.MIN_VALUE) return false;
        int id = region.paletteId[only][i];
        int[] tex = k.map ? textures.grainy(id, s) : textures.scaled(id, s);
        int turn = k.map && turns(entry.blockName()) ? turn(bx, bz) : 0;
        int tint = Tints.blended(terrain, region, bx, bz, only);
        float tr = ((tint >> 16) & 255) / 255f, tg = ((tint >> 8) & 255) / 255f, tb = (tint & 255) / 255f;
        light.at(bx - fromX, bz - fromZ, h0, region.waterLayer(i, palette) >= 0, s > 1);
        float rim = rim(s);
        light.columns(s);
        int step = turn == 0 ? 1 : turn == 1 ? -s : turn == 2 ? -1 : s;
        for (int py = 0; py < s; py++) {
            light.row(py, s, rim, k.light, k.shade);
            int n = turn == 0 ? py * s : turn == 1 ? (s - 1) * s + py : turn == 2 ? (s - 1 - py) * s + s - 1 : s - 1 - py;
            for (int q = 0, to = at + py * stride; q < s; q++, n += step) {
                int c = tex[n];
                if (c >>> 24 != 255) return false; // mit Löchern: der allgemeine Weg
                float l = k.light[q], d = k.shade[q];
                out[to + q] = 0xFF000000 | clamp(Light.lit(((c >> 16) & 255) * tr, Light.red(l, d), 255f)) << 16
                        | clamp(Light.lit(((c >> 8) & 255) * tg, Light.green(l, d), 255f)) << 8
                        | clamp(Light.lit((c & 255) * tb, Light.blue(l, d), 255f));
            }
        }
        return true;
    }

    /**
     * Computes the pixel rows {@code py0} to {@code py1 - 1} of one block (s pixels wide, premultiplied, into {@code k})
     * and returns whether anything was known there.
     */
    static boolean drawBlock(Palette palette, Textures textures, Ground terrain, Region region, int bx, int bz, int s, int py0, int py1, int shadow, int shadowLength, Light light, int fromX, int fromZ, int skip, Scratch k) {
        final float[] pr = k.pr, pg = k.pg, pb = k.pb, pa = k.pa;
        final int from = py0 * s, to = py1 * s;
        Arrays.fill(pr, from, to, 0f);
        Arrays.fill(pg, from, to, 0f);
        Arrays.fill(pb, from, to, 0f);
        Arrays.fill(pa, from, to, 0f);
        if (region == null) return false;
        int i = Region.index(bx, bz);
        if (!region.isKnown(i)) return false;

        for (int layer = Region.LAYERS - 1; layer >= 0; layer--) {
            int id = region.paletteId[layer][i];
            if (id == 0 || (skip >> layer & 1) != 0) continue;
            Palette.Entry entry = palette.get(id);
            if (entry == null || Hidden.hides(entry.blockName())) continue;
            int[] tex = k.map ? textures.grainy(id, s) : textures.scaled(id, s);
            int turn = k.map && turns(entry.blockName()) ? turn(bx, bz) : 0;
            int tint = Tints.blended(terrain, region, bx, bz, layer);
            float tr = ((tint >> 16) & 255) / 255f, tg = ((tint >> 8) & 255) / 255f, tb = (tint & 255) / 255f;
            float alphaFactor = 1f;
            float darkness = 1f;
            if (entry.isWater()) {
                int depth = 6;
                // Bis zum Grund, nicht nur bis zur Pflanze im Wasser: sonst wäre das Wasser dort heller als ringsum.
                for (int below = Region.LAYERS - 1; below > layer; below--) {
                    if (region.paletteId[below][i] != 0) { depth = Math.max(1, region.height[layer][i] - region.height[below][i]); break; }
                }
                alphaFactor = WATER_SHALLOW + WATER_DEEPER * Math.min(depth, 16) / 16f;
                darkness = (float) Math.max(0.40, Math.pow(0.94, depth));
            }
            for (int p = from; p < to; p++) {
                int c = tex[turn == 0 ? p : turned(p, s, turn)];
                float alpha = (c >>> 24) / 255f * alphaFactor;
                if (alpha <= 0f) continue;
                float r = ((c >> 16) & 255) * tr, g = ((c >> 8) & 255) * tg, b = (c & 255) * tb;
                float rest = 1f - alpha;
                if (darkness != 1f) rest *= darkness; // what lies below shines through darker
                pr[p] = r * alpha + pr[p] * rest;
                pg[p] = g * alpha + pg[p] * rest;
                pb[p] = b * alpha + pb[p] * rest;
                pa[p] = alpha + pa[p] * (1f - alpha);
            }
        }

        int h0 = terrain.height(bx, bz);
        if (light != null && h0 != Short.MIN_VALUE) {
            light.at(bx - fromX, bz - fromZ, h0, region.waterLayer(i, palette) >= 0, s > 1);
            float rim = rim(s);
            light.columns(s);
            for (int py = py0; py < py1; py++) {
                light.row(py, s, rim, k.light, k.shade);
                for (int q = 0; q < s; q++) {
                    int p = py * s + q;
                    float l = k.light[q], d = k.shade[q];
                    float white = 255f * pa[p];
                    pr[p] = Light.lit(pr[p], Light.red(l, d), white);
                    pg[p] = Light.lit(pg[p], Light.green(l, d), white);
                    pb[p] = Light.lit(pb[p], Light.blue(l, d), white);
                }
            }
            return true;
        }
        // Light from the north-west: higher edges get brighter, hollows and shadows darker.
        if (h0 != Short.MIN_VALUE) {
            boolean flat = region.waterLayer(i, palette) >= 0;
            float factor = 1f;
            if (!flat) {
                int hNorth = terrain.height(bx, bz - 1), hWest = terrain.height(bx - 1, bz);
                if (hNorth == Short.MIN_VALUE) hNorth = h0;
                if (hWest == Short.MIN_VALUE) hWest = h0;
                float d = (h0 - hNorth) + (h0 - hWest);
                factor += Math.max(-0.30f, Math.min(0.20f, d * 0.055f));
            }
            if (shadow > 0) {
                float darkening = 0.28f * shadow / 100f;
                // A higher neighbour to the north-west casts a shadow as long as (height difference × length) exceeds its distance.
                int reach = Math.max(2, Math.min(MAX_SHADOW_REACH, Math.round(16f * shadowLength / 100f)));
                float slope = shadowLength / 100f;
                for (int q = 1; q <= reach; q++) {
                    int nh = terrain.height(bx - q, bz - q);
                    if (nh != Short.MIN_VALUE && (nh - h0) * slope > q) { factor *= 1f - darkening; break; }
                }
            }
            if (factor != 1f) {
                for (int p = from; p < to; p++) { pr[p] *= factor; pg[p] *= factor; pb[p] *= factor; }
            }
        }
        return true;
    }
}
