package io.github.josuam.milosmap.core;

import java.util.Arrays;
import java.util.List;

/**
 * Die Karte nah herangezoomt, als Netz: Häuser, Bäume, Klippen und Wasser mit ihren wirklichen Höhen. Gekippt wird erst beim Zeichnen
 * ({@link Camera3d}). Wo Blocksäulen da sind, stehen die echten Blöcke ({@link PillarMesh}); sonst wird hier der oberste Block nach unten
 * verlängert. Die Webseite rechnet dasselbe ({@code s26map/licht.js}, {@code netz()}, {@code saeulen.js} und {@code raum.js});
 * abgleichen mit {@code tools/karte/licht-abgleich.mjs}.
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
    private static final float LIGHT_SOUTH = 0.84f, LIGHT_EAST = 0.72f, UNDER = 0.55f;
    public static final byte SOLID = 0, LEAVES = 1, WATER = 2;

    /**
     * Zur Nummer einer Kachel dazugezählt: {@code FRONT} deckt ab, was bis einen Block darüber liegt (Blüten und Flamme über ihren
     * gekreuzten Flächen), {@code FAR} verschwindet nah herangezoomt (Pflanzen von oben).
     */
    static final int FRONT = 100000, FAR = 200000;
    /** Statt einer Kachel: das flache Bild des Stücks, und der dunkle Hintergrund, vor dem steht, was niemand gesehen hat. */
    static final int FLAT = -1, BEHIND = -2;

    /** Was eine Wand oder ein Boden zeigt. */
    public enum Part { SIDE, FLOOR, TRUNK }

    /** Die Kachel für einen Block des Stücks (auch knapp daneben), {@code depth} Blöcke unter seiner Oberkante; -1: nichts zeichnen. */
    public interface Tiles {
        int tile(int x, int z, Part part, float depth);
    }

    /** Die echten Blöcke ({@link Pillars}), wo jemand sie gesehen hat. Alle Stellen zählen ab der Nordwestecke des Stücks. */
    public interface Blocks {
        /** Die Nordwestecke des Stücks in der Welt. */
        default int originX() { return 0; }

        default int originZ() { return 0; }

        /** Das Modell des Blocks aus dem Spiel, {@code null}: keines (dann seine Quader bzw. gekreuzte Flächen). */
        default Pillars.Model model(Pillars.Kind kind) { return null; }

        /** Die Kachel mit diesem Bild, in der Biomfarbe {@code tint} ({@link Pillars#UNTINTED}: keine); -1: fehlt. */
        default int sprite(String sprite, int tint) { return -1; }

        /** Die Säule an dieser Stelle, auch einen Block rings um das Stück, oder {@code null}: Dort steht der oberste Block bis zum Boden. */
        Pillars.Run[] column(int x, int z);

        /** Die Kachel eines Blocks; {@code face}: 0 oben, 1 Nord und Süd (bei Kleinzeug sein Bild), 2 Ost und West, 3 die Flamme; -1: fehlt. */
        int tile(Pillars.Kind kind, int tint, int face);

        /**
         * Wie das Spiel diesen ganzen Block an der Stelle zeigt ({@link Turns}); {@code y}: seine Höhe, {@code side}: {@link Turns#TOP} bis
         * {@link Turns#WEST}. {@code null}: so wie gespeichert.
         */
        default Turns.Face turned(Pillars.Kind kind, int x, int y, int z, int side) { return null; }

        /** Die Kachel mit dem Bild einer anderen Fassung des Blocks. */
        default int tile(Pillars.Kind kind, int tint, int face, String picture) { return tile(kind, tint, face); }

        /** Ob man durch den Block hindurchsieht (Glas, Eis, Wasser). */
        default boolean clear(Pillars.Kind kind) { return seeThrough(kind); }

        /** Die Höhe der Oberfläche in der flachen Karte. */
        float seen(int x, int z);

        /** Dasselbe ohne Wasser: Es wirft keinen Schatten auf seinen Grund. */
        default float roof(int x, int z) { return seen(x, z); }

        /** Höhe des Wassers, wo das flache Bild nur das Wasser zeigt, sonst NaN. */
        default float pond(int x, int z) { return Float.NaN; }
    }

    static boolean seeThrough(Pillars.Kind kind) {
        String name = kind.name();
        return (kind.flags() & 2) != 0 || name.contains("glass") || name.endsWith(":ice") || name.endsWith("_ice") || name.equals("ice")
                || name.contains("slime_block") || name.contains("honey_block");
    }

    /**
     * Ein fertiges Stück. {@code corners}: je Ecke {@link #NUMBERS} Zahlen: x, z, Höhe (Y), u, v (in Blöcken), Kachel, Helligkeit, Höhe über
     * dem Fuß der Wand, Tiefe unter Wasser; je Viereck vier Ecken: oben links, oben rechts, unten links, unten rechts. Zuerst {@code solid}
     * feste Vierecke, dann {@code deep} durchscheinende unter Wasser, dann {@code clear} darüber (Wasser, Pflanzenbilder), zuletzt
     * {@code glass} (Glas, Eis, Schleim).
     * {@code over}: Höhe jedes Blocks von oben (NaN: unbekannt), {@code terrain}: das Gelände alle vier Blöcke mit beiden Rändern,
     * {@code peaks} und {@code lows}: das Höchste und Tiefste je 4 × 4 Blöcke.
     */
    public record Mesh(int blocks, float[] corners, int solid, int deep, int clear, int glass, float[] over, float[] terrain, float[] peaks, float[] lows) {
        public static final int NUMBERS = PillarMesh.NUMBERS;

        public int quads() { return solid + deep + clear + glass; }
    }

    private Relief3d() {}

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
    public static Mesh mesh(float[] h, byte[] kind, int n, Tiles tiles) { return mesh(h, kind, n, tiles, null, h, Float.MAX_VALUE); }

    /**
     * Dasselbe mit den echten Blöcken ({@code blocks}, darf {@code null} sein). Aufgeschnitten ist {@code terrain} die Oberfläche der Karte, aus
     * der das Gelände entsteht, und {@code cut} die Höhe des Schnitts: Es liegt nie darüber.
     */
    public static Mesh mesh(float[] h, byte[] kind, int n, Tiles tiles, Blocks blocks, float[] terrain, float cut) {
        PillarMesh.Sink solid = new PillarMesh.Sink(), deep = new PillarMesh.Sink(), clear = new PillarMesh.Sink(), glass = new PillarMesh.Sink();
        float[] quads = new Fallback(h, kind, n, tiles, blocks).build();
        for (int i = 0; i < quads.length; i += Fallback.NUMBERS) {
            float x0 = quads[i], z0 = quads[i + 1], x1 = quads[i + 2], z1 = quads[i + 3], top = quads[i + 4], bottom = quads[i + 5], tile = quads[i + 6], light = quads[i + 7];
            boolean flat = quads[i + 8] > 0;
            float u0 = flat ? x0 : 0, v0 = flat ? z0 : -top, u1 = flat ? x1 : 1, v1 = flat ? z1 : -bottom;
            solid.corner(x0, z0, top, u0, v0, tile, light, PillarMesh.FREE);
            solid.corner(x1, flat ? z0 : z1, top, u1, v0, tile, light, PillarMesh.FREE);
            solid.corner(x0, flat ? z1 : z0, bottom, u0, v1, tile, light, PillarMesh.FREE);
            solid.corner(x1, z1, bottom, u1, v1, tile, light, PillarMesh.FREE);
        }
        if (blocks != null) PillarMesh.build(n, blocks, solid, deep, clear, glass);
        // Dahinter ist es dunkel: Durch ein Fenster oder in einen Schacht sähe man sonst auf das flache Kartenbild darunter.
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; ) {
                if (!behind(h, n, x, z)) { x++; continue; }
                int to = x + 1;
                while (to < n && behind(h, n, to, z)) to++;
                for (int c = 0; c < 4; c++) solid.corner((c & 1) == 0 ? x : to, z + (c >> 1), 0, 0, 0, BEHIND, 1, PillarMesh.FREE);
                x = to;
            }
        }
        float[] corners = Arrays.copyOf(solid.at, solid.used + deep.used + clear.used + glass.used);
        System.arraycopy(deep.at, 0, corners, solid.used, deep.used);
        System.arraycopy(clear.at, 0, corners, solid.used + deep.used, clear.used);
        System.arraycopy(glass.at, 0, corners, solid.used + deep.used + clear.used, glass.used);

        float[] over = new float[n * n], ground = ground(terrain, n), field = new float[(n / FIELD + 1) * (n / FIELD + 1)];
        int m = n / FIELD;
        float[] peaks = new float[m * m], lows = new float[m * m];
        Arrays.fill(peaks, Float.NEGATIVE_INFINITY);
        Arrays.fill(lows, Float.POSITIVE_INFINITY);
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; x++) {
                float pond = blocks == null ? Float.NaN : blocks.pond(x, z), v = pond == pond ? pond : h[(z + MARGIN) * (n + 2 * MARGIN) + x + MARGIN];
                int i = z / FIELD * m + x / FIELD;
                over[z * n + x] = v;
                if (v > peaks[i]) peaks[i] = v;
                if (v < lows[i]) lows[i] = v;
            }
        }
        for (int z = 0, i = 0; z <= n; z += FIELD) for (int x = 0; x <= n; x += FIELD) field[i++] = Math.min(cut, ground[z * (n + 1) + x]);
        return new Mesh(n, corners, solid.quads(), deep.quads(), clear.quads(), glass.quads(), over, field, peaks, lows);
    }

    private static boolean behind(float[] h, int n, int x, int z) {
        float here = h[(z + MARGIN) * (n + 2 * MARGIN) + x + MARGIN];
        return here == here;
    }

    private static final int[][] SIDES = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};

    /**
     * Wo niemand die Blöcke gesehen hat: Wände aus dem obersten Block, unter Laub ein Stamm. Je Viereck {@link #NUMBERS} Zahlen: x0, z0, x1,
     * z1 (Kante bzw. Ecken), Höhe oben und unten (Oberseiten: gleich), Kachel, Helligkeit, Blockzahl (nur Oberseiten: so viele nach Osten).
     */
    static final class Fallback {
        static final int NUMBERS = 9;
        private final float[] h, under, solid;
        private final byte[] kind;
        private final int[] source;
        private final int n, w, b;
        private final Tiles tiles;
        private final Blocks blocks;
        private float[] quads;
        private int used;

        Fallback(float[] h, byte[] kind, int n, Tiles tiles, Blocks blocks) {
            this.h = h;
            this.kind = kind;
            this.n = n;
            this.tiles = tiles;
            this.blocks = blocks;
            w = n + 2 * MARGIN;
            b = n + 2;
            under = new float[b * b];
            solid = new float[b * b];
            source = new int[b * b];
            quads = new float[n * n * NUMBERS];
        }

        private int at(int x, int z) { return (z + MARGIN) * w + x + MARGIN; }

        private int near(int x, int z) { return (z + 1) * b + x + 1; }

        private boolean real(int x, int z) { return blocks != null && blocks.column(x, z) != null; }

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

        private void quad(float x0, float z0, float x1, float z1, float top, float bottom, int tile, float light, int count) {
            if (used + NUMBERS > quads.length) quads = Arrays.copyOf(quads, quads.length * 2 + NUMBERS);
            float[] q = quads;
            q[used++] = x0;
            q[used++] = z0;
            q[used++] = x1;
            q[used++] = z1;
            q[used++] = top;
            q[used++] = bottom;
            q[used++] = tile;
            q[used++] = light;
            q[used++] = count;
        }

        private int tile(int cell, Part part, float depth) { return tiles.tile(cell % w - MARGIN, cell / w - MARGIN, part, depth); }

        /** Eine Wand an der Kante in Richtung dx, dz des Blocks, von {@code top} bis {@code bottom}; die Tiefe zählt ab {@code peak}. */
        private void wall(int x, int z, int dx, int dz, float top, float bottom, float peak, int cell, Part part, float dim) {
            // Von außen gesehen von links nach rechts.
            int ax = dx > 0 || dz < 0 ? x + 1 : x, az = dz > 0 || dx > 0 ? z + 1 : z;
            int bx = dz > 0 || dx > 0 ? x + 1 : x, bz = dz > 0 || dx < 0 ? z + 1 : z;
            float light = (dx != 0 ? LIGHT_EAST : LIGHT_SOUTH) * dim;
            for (float o = top; o > bottom; ) {
                float depth = peak - o, u = depth >= DEEPEST ? bottom : Math.max(bottom, o - 1);
                int tile = tile(cell, part, depth);
                if (tile >= 0) quad(ax, az, bx, bz, o, u, tile, light, 0);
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
                if (tile >= 0) quad(x, z, x + 1, z + 1, base, base, tile, UNDER, 1);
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

        private boolean crown(int x, int z) { float v = under[near(x, z)]; return v == v; }

        float[] build() {
            crowns();
            for (int z = 0; z < n; z++) {
                for (int x = 0; x < n; ) {
                    float here = h[at(x, z)];
                    if (here != here || real(x, z)) { x++; continue; }
                    boolean crown = crown(x, z), wet = kind[at(x, z)] == WATER;
                    // Gleich hohe Nachbarn nach Osten teilen sich eine Oberseite.
                    int to = x + 1;
                    if (!crown) while (to < n && h[at(to, z)] == here && (kind[at(to, z)] == WATER) == wet && !crown(to, z) && !real(to, z)) to++;
                    for (int a = x; a < to; a++) {
                        int i = at(a, z), q = near(a, z);
                        float base = solid[q];
                        for (int[] s : SIDES) {
                            float other = solid[near(a + s[0], z + s[1])];
                            if (other < base) wall(a, z, s[0], s[1], base, other, base, source[q], crown ? Part.FLOOR : Part.SIDE, crown ? UNDER : 1);
                        }
                        if (crown) tree(a, z, i, q, here, base);
                    }
                    float top = wet ? here - 0.11f : here; // Wasser steht wie im Spiel nicht ganz bis oben
                    quad(x, z, to, z + 1, top, top, FLAT, 1, to - x);
                    x = to;
                }
            }
            return Arrays.copyOf(quads, used);
        }
    }

    // ----- Woraus eine Wand besteht --------------------------------------------------------------------------------------------

    private static final String[] SHAPES = {"_stairs", "_slab", "_wall", "_fence_gate", "_fence", "_pressure_plate", "_trapdoor", "_door", "_button"};

    /** {@code grass_block} aus {@code minecraft:grass_block/v-…}. */
    static String plain(String name) {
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
