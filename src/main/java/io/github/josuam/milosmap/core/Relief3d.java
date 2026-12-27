package io.github.josuam.milosmap.core;

import java.util.Arrays;
import java.util.List;

/**
 * Das Netz fürs nahe Heranzoomen: Die Kamera steht über der Bildmitte, was hoch ist, kippt von dort nach außen, und zu sehen
 * ist die Seite, die zur Mitte zeigt. Aus den Höhen eines Stücks entstehen Vierecke; gekippt wird erst beim Zeichnen:
 * Ort = Ort + (Ort − Mitte) · Höhe · {@link #tilt}. Die Höhe zählt ab dem Gelände ringsum ({@link #ground}): Boden und Hänge
 * bleiben fast auf ihren Koordinaten, Häuser, Bäume und Wände ragen heraus. Die Webkarte rechnet dasselbe
 * ({@code s26map/licht.js}, {@code netz()}, und {@code raum.js}); abgleichen mit {@code tools/karte/licht-abgleich.mjs}.
 */
public final class Relief3d {
    /** Das Gelände je Feld aus so vielen Blöcken; bis {@code 2·OPEN + 1} Felder breite Gebäude zählen nicht dazu. */
    private static final int FIELD = 4, OPEN = 5, SMOOTH = 4;
    /** So weit über das Stück hinaus werden Höhen gebraucht. */
    public static final int MARGIN = FIELD * (2 * OPEN + 2 * SMOOTH + 1);
    /** So weit wird der Boden unter einer Baumkrone gesucht; Umkreis, dessen niedrigstes Laub ihre Unterseite vorgibt. */
    private static final int FLOOR = 6, CROWN = 2;
    /** Mehr Blöcke tief wird eine Wand nicht einzeln belegt. */
    private static final int DEEPEST = 40;
    private static final float LIGHT_SOUTH = 0.80f, LIGHT_EAST = 0.62f, DEEPER = 0.03f, UNDER = 0.55f;
    public static final byte SOLID = 0, LEAVES = 1, WATER = 2;

    /** Wie hoch die Kamera scheinbar steht: mindestens und je halber Bilddiagonale, in Blöcken. */
    private static final double CAMERA_LEAST = 72, CAMERA_PER = 2.4;
    /** Bildschirmpunkte je Block (auf einem Schirm mit {@link #SCREEN} Zeilen): Dazwischen richtet sich die Karte auf. */
    private static final double FLAT_TO = 8, FULL_FROM = 16, SCREEN = 1080;

    /** Was eine Wand oder ein Boden zeigt. */
    public enum Part { SIDE, FLOOR, TRUNK }

    /** Die Kachel für einen Block des Stücks (auch knapp daneben), {@code depth} Blöcke unter seiner Oberkante; -1: nichts zeichnen. */
    public interface Tiles {
        int tile(int x, int z, Part part, float depth);
    }

    /**
     * Ein fertiges Stück. {@code quads}: je {@link #NUMBERS} Zahlen: Kante bzw. Ecken x0, z0, x1, z1, Höhe über dem Grund an den vier
     * Ecken (oben links, oben rechts, unten links, unten rechts), Kachel (-1: das Bild des Stücks), Helligkeit, bei Oberseiten die
     * Zahl der Blöcke nach Osten (sonst 0). {@code units}: zusammengehörige Vierecke, je vier Zahlen: erstes Viereck, x von, x bis, z;
     * dahinter noch einmal das Ende. {@code over}: Höhe jedes Blocks über dem Grund.
     */
    public record Mesh(int blocks, float[] quads, int[] units, float[] over, float lowest, float highest) {
        public static final int NUMBERS = 11;
        public int unitCount() { return units.length / 4 - 1; }
    }

    private Relief3d() {}

    /** Ab so vielen Bildschirmpunkten je Block ist die Karte räumlich; {@code screen}: Zeilen des Bildschirms. */
    public static boolean shown(double pixels, double screen) { return pixels > FLAT_TO * scale(screen); }

    private static double scale(double screen) { return Math.max(1, screen / SCREEN); }

    /** Um welchen Anteil ihres Abstands zur Mitte eine Stelle je Block Höhe nach außen rückt. */
    public static float tilt(double pixels, double wide, double high) {
        double s = scale(high), t = Math.max(0, Math.min(1, (pixels / s - FLAT_TO) / (FULL_FROM - FLAT_TO)));
        return (float) (t * t * (3 - 2 * t) / Math.max(CAMERA_LEAST, CAMERA_PER * Math.hypot(wide, high) / 2 / pixels));
    }

    /**
     * Auf welchen Block die Stelle {@code x, z} zeigt: Zur Mitte hin kann ein hoher stehen, der sich darüber neigt. Der innerste gewinnt.
     * {@code over}: Höhe eines Blocks über dem Grund.
     */
    public static double[] pointed(double x, double z, double middleX, double middleZ, float tilt, double highest, Over over) {
        double dx = x - middleX, dz = z - middleZ, far = Math.hypot(dx, dz);
        if (tilt <= 0 || far < 1e-6 || highest <= 0) return new double[] {x, z};
        double inner = far / (1 + highest * tilt);
        for (double at = inner; at < far; at += 0.1) {
            double bx = middleX + dx * at / far, bz = middleZ + dz * at / far;
            if (over.at((int) Math.floor(bx), (int) Math.floor(bz)) >= (far / at - 1) / tilt) return new double[] {bx, bz};
        }
        return new double[] {x, z};
    }

    public interface Over {
        float at(int blockX, int blockZ);
    }

    /** Das Gelände ohne Gebäude und Bäume, weich, an den Blockecken ({@code n + 1} je Achse). {@code h}: Breite {@code n + 2·MARGIN}. */
    static float[] ground(float[] h, int n) {
        int w = n + 2 * MARGIN, f = w / FIELD;
        float[] a = new float[f * f], b = new float[f * f];
        for (int z = 0; z < f; z++) {
            for (int x = 0; x < f; x++) {
                float low = Float.POSITIVE_INFINITY;
                for (int dz = 0; dz < FIELD; dz++) {
                    for (int dx = 0; dx < FIELD; dx++) {
                        float v = h[(z * FIELD + dz) * w + x * FIELD + dx];
                        if (v < low) low = v;
                    }
                }
                a[z * f + x] = low == Float.POSITIVE_INFINITY ? Float.NaN : low;
            }
        }
        extreme(a, b, f, true, true);
        extreme(b, a, f, true, false);
        extreme(a, b, f, false, true);
        extreme(b, a, f, false, false);
        for (int i = 0; i < 2; i++) {
            smooth(a, b, f, true);
            smooth(b, a, f, false);
        }
        float[] out = new float[(n + 1) * (n + 1)];
        for (int z = 0; z <= n; z++) {
            for (int x = 0; x <= n; x++) {
                float fx = (x + MARGIN) / (float) FIELD - 0.5f, fz = (z + MARGIN) / (float) FIELD - 0.5f;
                int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
                float u = fx - x0, v = fz - z0, sum = 0, weights = 0;
                for (int d = 0; d < 4; d++) {
                    float g = a[(z0 + (d >> 1)) * f + x0 + (d & 1)], weight = ((d & 1) != 0 ? u : 1 - u) * (d >> 1 != 0 ? v : 1 - v);
                    if (g == g) {
                        sum += g * weight;
                        weights += weight;
                    }
                }
                out[z * (n + 1) + x] = weights > 0 ? sum / weights : 0;
            }
        }
        return out;
    }

    private static void extreme(float[] from, float[] to, int f, boolean smallest, boolean along) {
        int step = along ? 1 : f, line = along ? f : 1;
        for (int l = 0; l < f; l++) {
            for (int k = 0; k < f; k++) {
                int i = l * line + k * step;
                float best = from[i];
                if (best != best) { to[i] = best; continue; }
                for (int d = Math.max(-OPEN, -k); d <= OPEN && k + d < f; d++) {
                    float v = from[i + d * step];
                    if (smallest ? v < best : v > best) best = v;
                }
                to[i] = best;
            }
        }
    }

    private static void smooth(float[] from, float[] to, int f, boolean along) {
        int step = along ? 1 : f, line = along ? f : 1;
        for (int l = 0; l < f; l++) {
            for (int k = 0; k < f; k++) {
                int i = l * line + k * step;
                if (from[i] != from[i]) { to[i] = Float.NaN; continue; }
                float sum = 0, weights = 0;
                for (int d = Math.max(-SMOOTH, -k); d <= SMOOTH && k + d < f; d++) {
                    float v = from[i + d * step];
                    if (v != v) continue;
                    int weight = SMOOTH + 1 - Math.abs(d);
                    sum += v * weight;
                    weights += weight;
                }
                to[i] = sum / weights;
            }
        }
    }

    /** {@code h}: Höhe der Oberfläche (NaN: unbekannt), {@code kind}: {@link #SOLID}, {@link #LEAVES} oder {@link #WATER}, je Feld der Breite {@code n + 2·MARGIN}. */
    public static Mesh mesh(float[] h, byte[] kind, int n, Tiles tiles) { return new Builder(h, kind, n, tiles).build(); }

    private static final int[][] SIDES = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};

    private static final class Builder {
        private final float[] h, corners, under, solid;
        private final byte[] kind;
        private final int[] source;
        private final int n, w, b;
        private final Tiles tiles;
        private float[] quads;
        private int used;
        private int[] units;
        private int unitsUsed;
        private float lowest, highest;

        Builder(float[] h, byte[] kind, int n, Tiles tiles) {
            this.h = h;
            this.kind = kind;
            this.n = n;
            this.tiles = tiles;
            w = n + 2 * MARGIN;
            b = n + 2;
            corners = ground(h, n);
            under = new float[b * b];
            solid = new float[b * b];
            source = new int[b * b];
            quads = new float[n * n * Mesh.NUMBERS * 2];
            units = new int[n * n * 4 + 4];
        }

        private int at(int x, int z) { return (z + MARGIN) * w + x + MARGIN; }

        private int near(int x, int z) { return (z + 1) * b + x + 1; }

        private float corner(int x, int z) { return corners[z * (n + 1) + x]; }

        /** Unter einer Krone: Unterkante des Laubs, der Boden darunter und wo dessen Block liegt. Reicht das Laub bis auf den Boden, ist es ein Busch. */
        private void crowns() {
            Arrays.fill(under, Float.NaN);
            for (int z = -1; z <= n; z++) {
                for (int x = -1; x <= n; x++) {
                    int i = at(x, z), q = near(x, z);
                    solid[q] = h[i];
                    source[q] = i;
                    if (kind[i] != LEAVES || h[i] != h[i]) continue;
                    float low = h[i];
                    for (int dz = -CROWN; dz <= CROWN; dz++) {
                        for (int dx = -CROWN; dx <= CROWN; dx++) {
                            int j = i + dz * w + dx;
                            if (kind[j] == LEAVES && h[j] < low && h[j] > h[i] - 5) low = h[j];
                        }
                    }
                    float edge = low - 1;
                    int best = Integer.MAX_VALUE, where = -1;
                    for (int dz = -FLOOR; dz <= FLOOR; dz++) {
                        for (int dx = -FLOOR; dx <= FLOOR; dx++) {
                            int j = i + dz * w + dx, far = dx * dx + dz * dz;
                            if (far < best && kind[j] != LEAVES && h[j] < edge) {
                                best = far;
                                where = j;
                            }
                        }
                    }
                    if (where < 0 || edge - h[where] < 1) continue;
                    under[q] = edge;
                    solid[q] = h[where];
                    source[q] = where;
                }
            }
        }

        private void quad(int x0, int z0, int x1, int z1, float topLeft, float topRight, float bottomLeft, float bottomRight, int tile, float light, int wide) {
            if (used + Mesh.NUMBERS > quads.length) quads = Arrays.copyOf(quads, quads.length * 2);
            float[] q = quads;
            q[used++] = x0;
            q[used++] = z0;
            q[used++] = x1;
            q[used++] = z1;
            q[used++] = topLeft;
            q[used++] = topRight;
            q[used++] = bottomLeft;
            q[used++] = bottomRight;
            q[used++] = tile;
            q[used++] = light;
            q[used++] = wide;
            lowest = Math.min(lowest, Math.min(bottomLeft, bottomRight));
            highest = Math.max(highest, Math.max(topLeft, topRight));
        }

        private int tile(int cell, Part part, float depth) { return tiles.tile(cell % w - MARGIN, cell / w - MARGIN, part, depth); }

        /** Eine Wand an der Kante in Richtung dx, dz des Blocks, von {@code top} bis {@code bottom}; die Tiefe zählt ab {@code peak}. */
        private void wall(int x, int z, int dx, int dz, float top, float bottom, float peak, int cell, Part part, float dim) {
            // Von außen gesehen von links nach rechts.
            int ax = dx > 0 || dz < 0 ? x + 1 : x, az = dz > 0 || dx > 0 ? z + 1 : z;
            int bx = dz > 0 || dx > 0 ? x + 1 : x, bz = dz > 0 || dx < 0 ? z + 1 : z;
            float g0 = corner(ax, az), g1 = corner(bx, bz), light = (dx != 0 ? LIGHT_EAST : LIGHT_SOUTH) * dim;
            for (float o = top; o > bottom; ) {
                float depth = peak - o, u = depth >= DEEPEST ? bottom : Math.max(bottom, o - 1);
                int tile = tile(cell, part, depth);
                if (tile >= 0) quad(ax, az, bx, bz, o - g0, o - g1, u - g0, u - g1, tile, light * (1 - DEEPER * Math.min(10, depth)), 0);
                o = u;
            }
        }

        /** Alles unter dem Laub: Boden im Schatten, Stamm, Seiten der Krone. */
        private void tree(int x, int z, int i, int q, float here, float base) {
            // Der Boden ist nur nahe am Rand der Krone zu sehen.
            boolean rim = false;
            for (int d = 1; d <= 4 && !rim; d++) {
                for (int[] s : SIDES) {
                    int j = at(x + s[0] * d, z + s[1] * d);
                    if (kind[j] != LEAVES || h[j] < under[q]) { rim = true; break; }
                }
            }
            if (rim) {
                int tile = tile(source[q], Part.FLOOR, 0);
                if (tile >= 0) quad(x, z, x + 1, z + 1, base - corner(x, z), base - corner(x + 1, z), base - corner(x, z + 1), base - corner(x + 1, z + 1), tile, UNDER, 1);
                // Ein Stamm unter dem höchsten Laub.
                boolean top = true;
                for (int dz = -CROWN; dz <= CROWN && top; dz++) {
                    for (int dx = -CROWN; dx <= CROWN; dx++) {
                        int j = i + dz * w + dx;
                        if (kind[j] == LEAVES && (h[j] > here || h[j] == here && j < i)) { top = false; break; }
                    }
                }
                if (top) for (int[] s : SIDES) wall(x, z, s[0], s[1], under[q], base, under[q], i, Part.TRUNK, 0.8f);
            }
            for (int[] s : SIDES) {
                int other = near(x + s[0], z + s[1]);
                float height = h[at(x + s[0], z + s[1])];
                if (height != height) continue;
                if (height < here) wall(x, z, s[0], s[1], here, Math.max(under[q], height), here, i, Part.SIDE, 1);
                if (under[other] > under[q]) wall(x, z, s[0], s[1], Math.min(here, under[other]), under[q], here, i, Part.SIDE, 1);
            }
        }

        private boolean even(int x, int a, int z) {
            return Math.abs(corner(a, z) - corner(x, z)) < 0.02f && Math.abs(corner(a, z + 1) - corner(x, z + 1)) < 0.02f;
        }

        Mesh build() {
            crowns();
            float[] over = new float[n * n];
            for (int z = 0; z < n; z++) {
                for (int x = 0; x < n; ) {
                    float here = h[at(x, z)];
                    if (here != here) { over[z * n + x] = 0; x++; continue; }
                    boolean crown = under[near(x, z)] == under[near(x, z)];
                    // Gleich hohe Nachbarn nach Osten teilen sich eine Oberseite, wenn der Grund darunter eben ist.
                    int to = x + 1;
                    if (!crown && even(x, to, z)) while (to < n && h[at(to, z)] == here && under[near(to, z)] != under[near(to, z)] && even(x, to + 1, z)) to++;
                    unit(x, to, z);
                    for (int a = x; a < to; a++) {
                        int i = at(a, z), q = near(a, z);
                        float base = solid[q];
                        for (int[] s : SIDES) {
                            float other = solid[near(a + s[0], z + s[1])];
                            if (other < base) wall(a, z, s[0], s[1], base, other, base, source[q], crown ? Part.FLOOR : Part.SIDE, crown ? UNDER : 1);
                        }
                        if (crown) tree(a, z, i, q, here, base);
                        over[z * n + a] = here - corner(a, z);
                    }
                    quad(x, z, to, z + 1, here - corner(x, z), here - corner(to, z), here - corner(x, z + 1), here - corner(to, z + 1), -1, 1, to - x);
                    x = to;
                }
            }
            unit(0, 0, 0); // das Ende
            return new Mesh(n, Arrays.copyOf(quads, used), Arrays.copyOf(units, unitsUsed), over, lowest, highest);
        }

        private void unit(int from, int to, int z) {
            units[unitsUsed++] = used / Mesh.NUMBERS;
            units[unitsUsed++] = from;
            units[unitsUsed++] = to;
            units[unitsUsed++] = z;
        }
    }

    // ----- Woraus eine Wand besteht --------------------------------------------------------------------------------------------

    private static final String[] SHAPES = {"_stairs", "_slab", "_wall", "_fence_gate", "_fence", "_pressure_plate", "_trapdoor", "_door", "_button"};

    /** {@code grass_block} aus {@code minecraft:grass_block/v-…}. */
    private static String plain(String name) {
        int slash = name.indexOf('/');
        return name.substring(name.indexOf(':') + 1, slash < 0 ? name.length() : slash);
    }

    /**
     * Was {@code depth} Blöcke unter dem obersten liegt. In den Daten steht je Säule nur der oberste: Unter Gras liegt Erde, dann Stein;
     * unter Treppen, Stufen und Teppichen der volle Block dazu. Namen zum Durchprobieren, der erste vorhandene gilt; leer: derselbe Block weiter.
     */
    static List<String> below(String name, float depth) {
        if (name == null || name.isEmpty() || depth < 1) return List.of();
        String plain = plain(name), space = name.substring(0, name.indexOf(':') + 1);
        if (plain.endsWith("_nylium")) return List.of("minecraft:netherrack");
        if (Textures.soil(name) || plain.equals("dirt") || plain.equals("coarse_dirt") || plain.equals("snow_block") || plain.equals("snow")) {
            return List.of(depth < 4 ? "minecraft:dirt" : "minecraft:stone");
        }
        if (plain.equals("sand")) return depth < 4 ? List.of() : List.of("minecraft:sandstone");
        if (plain.equals("red_sand")) return depth < 4 ? List.of() : List.of("minecraft:red_sandstone");
        if (plain.endsWith("_carpet")) {
            String stem = space + plain.substring(0, plain.length() - 7);
            return List.of(stem + "_wool", stem + "_block");
        }
        for (String shape : SHAPES) {
            if (!plain.endsWith(shape)) continue;
            String stem = space + plain.substring(0, plain.length() - shape.length());
            return List.of(stem + "_planks", stem + "s", stem + "_block", stem);
        }
        return List.of();
    }

    /** Der Stamm unter diesem Laub. */
    static String trunk(String name) {
        String plain = name == null ? "" : plain(name);
        if (plain.endsWith("azalea_leaves")) return "minecraft:oak_log";
        if (plain.endsWith("poplar_leaves")) return "minecraft:poplar_log";
        return plain.endsWith("_leaves") ? "minecraft:" + plain.substring(0, plain.length() - 7) + "_log" : "minecraft:oak_log";
    }
}
