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
    private static final float LIGHT_SOUTH = 0.80f, LIGHT_EAST = 0.62f, UNDER = 0.55f;
    /** Unter einem Dach: je Block weiter hinein dunkler, höchstens so viele. Und so viel weniger Licht, wo eine Wand aufsteht. */
    private static final int ROOF = 4;
    private static final float PER_ROOF = 0.09f, FOOT = 0.24f;
    /** Boden unter einem Dach liegt im Schatten: so hell am Rand und je Block weiter hinein so viel weniger. */
    private static final float SHADE = 0.74f, PER_SHADE = 0.05f;
    /** Kein Fuß in der Nähe. */
    private static final float FREE = 9;
    public static final byte SOLID = 0, LEAVES = 1, WATER = 2;

    /** Wie hoch die Kamera scheinbar steht: mindestens und je halber Bilddiagonale, in Blöcken. */
    private static final double CAMERA_LEAST = 72, CAMERA_PER = 2.4;
    /** Bildschirmpunkte je Block (auf einem Schirm mit {@link #SCREEN} Zeilen): Dazwischen richtet sich die Karte auf. */
    private static final double FLAT_TO = 6, FULL_FROM = 12, SCREEN = 1080;

    /** Was eine Wand oder ein Boden zeigt. */
    public enum Part { SIDE, FLOOR, TRUNK }

    /** Die Kachel für einen Block des Stücks (auch knapp daneben), {@code depth} Blöcke unter seiner Oberkante; -1: nichts zeichnen. */
    public interface Tiles {
        int tile(int x, int z, Part part, float depth);
    }

    /** Die echten Blöcke ({@link Pillars}), wo jemand sie gesehen hat. */
    public interface Blocks {
        /** Die Säule an dieser Stelle des Stücks, oder {@code null}: Dort steht der oberste Block bis zum Boden. */
        Pillars.Run[] column(int x, int z);

        /** Die Kachel eines Blocks; {@code face}: 0 oben, 1 Nord und Süd, 2 Ost und West. */
        int tile(Pillars.Kind kind, int tint, int face);
    }

    /**
     * Ein fertiges Stück. {@code quads}: je {@link #NUMBERS} Zahlen: Kante bzw. Ecken x0, z0, x1, z1, Höhe über dem Grund an den vier
     * Ecken (oben links, oben rechts, unten links, unten rechts), Kachel (-1: das Bild des Stücks), Helligkeit oben, bei Oberseiten
     * 1 (sonst 0), Ausschnitt der Kachel in Sechzehnteln (u0, v0, u1, v1, je fünf Bit), Helligkeit unten. {@code units}: zusammengehörige Vierecke, je vier Zahlen: erstes Viereck, x von, x bis, z;
     * dahinter noch einmal das Ende. {@code over}: Höhe jedes Blocks über dem Grund.
     */
    public record Mesh(int blocks, float[] quads, int[] units, float[] over, float lowest, float highest) {
        public static final int NUMBERS = 13;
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
    public static double[] pointed(double x, double z, double middleX, double middleZ, float tilt, double lowest, double highest, Over over) {
        double dx = x - middleX, dz = z - middleZ, far = Math.hypot(dx, dz);
        if (tilt <= 0 || far < 1e-6 || highest <= 0 && lowest >= 0) return new double[] {x, z};
        double inner = far / (1 + lift((float) Math.max(0, highest), tilt)), outer = far / (1 + lift((float) Math.min(0, lowest), tilt));
        for (double at = inner; at < outer; at += 0.1) {
            double bx = middleX + dx * at / far, bz = middleZ + dz * at / far;
            if (at * (1 + lift(over.at((int) Math.floor(bx), (int) Math.floor(bz)), tilt)) >= far) return new double[] {bx, bz};
        }
        return lowest < 0 ? new double[] {middleX + dx * outer / far, middleZ + dz * outer / far} : new double[] {x, z};
    }

    /**
     * Um welchen Anteil ihres Abstands zur Mitte eine Stelle nach außen rückt, die {@code over} Blöcke über dem Grund liegt. Was darunter liegt,
     * rückt zur Mitte, aber nie über sie hinaus.
     */
    public static float lift(float over, float tilt) { return over < 0 ? 1 / (1 - over * tilt) - 1 : over * tilt; }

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
    public static Mesh mesh(float[] h, byte[] kind, int n, Tiles tiles) { return mesh(h, kind, n, tiles, null, h, Float.MAX_VALUE); }

    /**
     * Dasselbe mit den echten Blöcken ({@code blocks}, darf {@code null} sein). Aufgeschnitten ist {@code terrain} die Oberfläche der Karte, aus
     * der der Grund entsteht, und {@code cut} die Höhe des Schnitts: Der Grund liegt nie darüber.
     */
    public static Mesh mesh(float[] h, byte[] kind, int n, Tiles tiles, Blocks blocks, float[] terrain, float cut) {
        return new Builder(h, kind, n, tiles, blocks, terrain, cut).build();
    }

    private static final int[][] SIDES = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};

    private static final class Builder {
        private final float[] h, corners, under, solid;
        private final byte[] kind;
        private final int[] source;
        private final int n, w, b;
        private final Tiles tiles;
        private final Blocks blocks;
        /** Die Säulen des Stücks, {@code null}: keine oder nur der oberste Block. */
        private final Pillars.Run[][] stand;
        /** Ob dort eine Säule gilt, und die niedrigste Höhe ringsum je Feld: Tiefer sieht hier niemand. */
        private final boolean[] real;
        private final float[] line;
        private float[] quads;
        private int used;
        private int[] units;
        private int unitsUsed;
        private float lowest, highest;

        Builder(float[] h, byte[] kind, int n, Tiles tiles, Blocks blocks, float[] terrain, float cut) {
            this.h = h;
            this.kind = kind;
            this.n = n;
            this.tiles = tiles;
            this.blocks = blocks;
            w = n + 2 * MARGIN;
            b = n + 2;
            corners = ground(terrain, n);
            if (cut < Float.MAX_VALUE) for (int i = 0; i < corners.length; i++) corners[i] = Math.min(corners[i], cut);
            stand = new Pillars.Run[n * n][];
            real = new boolean[n * n];
            line = blocks == null ? null : lines();
            if (blocks != null) {
                for (int z = 0; z < n; z++) {
                    for (int x = 0; x < n; x++) {
                        float here = h[at(x, z)];
                        Pillars.Run[] s = here == here ? blocks.column(x, z) : null;
                        if (s == null) continue;
                        real[z * n + x] = true;
                        if (!bare(s, here, line(x, z))) stand[z * n + x] = s;
                    }
                }
            }
            under = new float[b * b];
            solid = new float[b * b];
            source = new int[b * b];
            quads = new float[n * n * Mesh.NUMBERS * 2];
            units = new int[n * n * 4 + 4];
        }

        private static final int LINE = 8;

        /** Das Niedrigste je {@link #LINE} Blöcken und rings um dieses Feld. */
        private float[] lines() {
            int f = (n + LINE - 1) / LINE;
            float[] low = new float[f * f];
            for (int z = 0; z < f; z++) {
                for (int x = 0; x < f; x++) {
                    float best = Float.MAX_VALUE;
                    for (int dz = -LINE; dz < 2 * LINE; dz++) {
                        for (int dx = -LINE; dx < 2 * LINE; dx++) {
                            float v = h[at(x * LINE + dx, z * LINE + dz)];
                            if (v < best) best = v;
                        }
                    }
                    low[z * f + x] = best;
                }
            }
            return low;
        }

        private float line(int x, int z) { return line[z / LINE * ((n + LINE - 1) / LINE) + x / LINE]; }

        /** Ob von der Säule nur die Oberseite zu sehen ist, die schon im Bild steht. */
        private static boolean bare(Pillars.Run[] s, float here, float low) {
            for (Pillars.Run r : s) {
                if (r.top() < low) break;
                if (r.top() > here || (r.faces() & Pillars.SIDES) != 0 || r.kind().boxes().length > 0) return false;
                if (r.top() < here && (r.faces() & Pillars.UP) != 0) return false;
            }
            return true;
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

        private static final int WHOLE = part(0, 0, 16, 16);

        private static int part(int u0, int v0, int u1, int v1) { return u0 | v0 << 5 | u1 << 10 | v1 << 15; }

        private void quad(float x0, float z0, float x1, float z1, float topLeft, float topRight, float bottomLeft, float bottomRight, int tile, float light, int flat) {
            quad(x0, z0, x1, z1, topLeft, topRight, bottomLeft, bottomRight, tile, light, flat, WHOLE, light);
        }

        private void quad(float x0, float z0, float x1, float z1, float topLeft, float topRight, float bottomLeft, float bottomRight, int tile, float light, int flat,
                          int part, float lightBelow) {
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
            q[used++] = flat;
            q[used++] = part;
            q[used++] = lightBelow;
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
                if (tile >= 0) quad(ax, az, bx, bz, o - g0, o - g1, u - g0, u - g1, tile, light, 0);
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

        // ----- Echte Blöcke --------------------------------------------------------------------------------------------------------

        private static final int[] FACES = {Pillars.SOUTH, Pillars.EAST, Pillars.NORTH, Pillars.WEST};   // wie SIDES

        private float seen(int x, int z) { return h[at(x, z)]; }

        /** Der Grund an einer Stelle auch mitten im Block. */
        private float under(float x, float z) {
            int x0 = Math.min(n - 1, (int) x), z0 = Math.min(n - 1, (int) z);
            float u = x - x0, v = z - z0;
            return (corner(x0, z0) * (1 - u) + corner(x0 + 1, z0) * u) * (1 - v) + (corner(x0, z0 + 1) * (1 - u) + corner(x0 + 1, z0 + 1) * u) * v;
        }

        /** Wie hell es an einer Wand ist, vor der {@code d} Blöcke weit ein Dach steht. */
        private float beforeRoof(int x, int z, int dx, int dz, float y) {
            int d = 0;
            while (d < ROOF && seen(x + dx * (d + 1), z + dz * (d + 1)) > y) d++;
            return 1 - PER_ROOF * d;
        }

        private float underRoof(int x, int z, float y) {
            if (!(seen(x, z) > y)) return 1;
            int far = ROOF;
            for (int[] s : SIDES) {
                for (int d = 1; d < far; d++) if (!(seen(x + s[0] * d, z + s[1] * d) > y)) { far = d; break; }
            }
            return SHADE - PER_SHADE * far;
        }

        /** Eine Seite eines Quaders, Block für Block; {@code foot}: wo die Wand aufsteht. */
        private void side(int s, float x0, float z0, float x1, float z1, float top, float bottom, int tile, float light, float foot, int u0, int u1) {
            float ax = s == 0 || s == 3 ? x0 : x1, az = s == 0 || s == 1 ? z1 : z0, bx = s == 0 || s == 1 ? x1 : x0, bz = s == 0 || s == 3 ? z1 : z0;
            float g0 = under(ax, az), g1 = under(bx, bz);
            for (float o = top; o > bottom + 1e-4f; ) {
                // Hoch oben und tief unten geht es in größeren Schritten: Dort ist ein Block kaum noch zu sehen.
                float u = Math.max(bottom, (float) Math.ceil(o) - (top - o >= DEEPEST ? 4 : 1));
                int v0 = Math.round((float) (Math.ceil(o) - o) * 16), v1 = Math.min(16, Math.round((float) (Math.ceil(o) - u) * 16));
                quad(ax, az, bx, bz, o - g0, o - g1, u - g0, u - g1, tile, light * foot(o - foot), 0, part(u0, v0, u1, v1), light * foot(u - foot));
                o = u;
            }
        }

        private static float foot(float over) {
            float t = Math.max(0, Math.min(1, over));
            return 1 - FOOT * (1 - t * t * (3 - 2 * t));
        }

        private void top(float x0, float z0, float x1, float z1, float height, int tile, float light) {
            int part = tile < 0 ? WHOLE : part(sixteenth(x0 - (float) Math.floor(x0)), sixteenth(z0 - (float) Math.floor(z0)), sixteenth(x1 - (float) Math.ceil(x1) + 1), sixteenth(z1 - (float) Math.ceil(z1) + 1));
            quad(x0, z0, x1, z1, height - under(x0, z0), height - under(x1, z0), height - under(x0, z1), height - under(x1, z1), tile, light, 1, part, light);
        }

        private static int sixteenth(float share) { return Math.round(share * 16); }

        /** Eine Säule von unten nach oben: So deckt das Höhere das Tiefere zu. */
        private void column(int x, int z, Pillars.Run[] s, float here) {
            float low = line(x, z);
            float[] foot = {FREE, FREE, FREE, FREE};
            boolean flat = false;
            for (int i = s.length - 1; i >= 0; i--) {
                Pillars.Run r = s[i];
                int top = r.top(), bottom = top - r.size();
                if (top < low || Hidden.hides(r.kind().name())) continue;
                if (!flat && top > here) {
                    top(x, z, x + 1, z + 1, here, -1, 1);
                    flat = true;
                }
                boolean joined = i + 1 < s.length && s[i + 1].top() == bottom;
                byte[] boxes = r.kind().boxes();
                for (int d = 0; d < 4; d++) {
                    if ((r.faces() & FACES[d]) == 0) { foot[d] = Float.NaN; continue; }
                    if (!joined || foot[d] != foot[d]) foot[d] = bottom;
                    if (boxes.length > 0) continue;
                    int tile = blocks.tile(r.kind(), r.tint(), 1 + (d & 1));
                    if (tile >= 0) side(d, x, z, x + 1, z + 1, top, Math.max(bottom, low - 1), tile,
                            ((d & 1) == 1 ? LIGHT_EAST : LIGHT_SOUTH) * beforeRoof(x, z, SIDES[d][0], SIDES[d][1], top), foot[d], 0, 16);
                }
                if ((r.kind().flags() & Pillars.CROSS) != 0) cross(x, z, r);
                else if (boxes.length > 0) {
                    flat |= boxes(x, z, r, here);
                    if ((r.kind().flags() & Pillars.FLAME) != 0) {
                        int flame = blocks.tile(r.kind(), r.tint(), 3);
                        planes(x + 0.5f, z + 0.5f, r.top() - 0.75f, flame, 1);
                        if (flame >= 0) over(x + 0.5f, z + 0.5f, 0.32f, r.top() - 0.3f, flame, 1); // auch in der Bildmitte zu sehen
                    }
                } else if ((r.faces() & Pillars.UP) != 0 && top != here) {
                    int tile = blocks.tile(r.kind(), r.tint(), 0);
                    if (tile >= 0) top(x, z, x + 1, z + 1, top, tile, underRoof(x, z, top));
                } else if (top == here && !flat) {
                    top(x, z, x + 1, z + 1, here, -1, 1);
                    flat = true;
                }
            }
            if (!flat) top(x, z, x + 1, z + 1, here, -1, 1);
        }

        /** So weit reichen die gekreuzten Flächen vom Mittelpunkt, wie im Spiel nicht ganz bis in die Ecken. */
        private static final float ARM = 0.45f, TORCH = 2.5f;

        /** Das ganze Bild eines Blocks, um die Mitte größer als der Block. */
        private void over(float cx, float cz, float half, float height, int tile, float light) {
            float x0 = cx - half, x1 = cx + half, z0 = cz - half, z1 = cz + half;
            quad(x0, z0, x1, z1, height - under(x0, z0), height - under(x1, z0), height - under(x0, z1), height - under(x1, z1), tile, light, 1);
        }

        /** Kleinzeug: je Block zwei gekreuzte Flächen mit seinem Bild und eines von oben auf halber Höhe, das man auch in der Bildmitte sieht. */
        private void cross(int x, int z, Pillars.Run r) {
            byte[] q = r.kind().boxes();
            float cx = x + (q[0] + q[3]) / 32f, cz = z + (q[2] + q[5]) / 32f, roof = underRoof(x, z, r.top());
            int side = blocks.tile(r.kind(), r.tint(), 1), over = blocks.tile(r.kind(), r.tint(), 0);
            // Eine stehende Fackel (4 breit, 10 hoch) ist von oben nur ein Punkt: Ihr Bild von oben wird größer gezeichnet.
            float grow = q[3] - q[0] == 4 && q[4] - q[1] == 10 ? TORCH : 1;
            // Was den ganzen Block füllt (Getreide, Feuer), steht wie im Spiel in Reihen längs und quer.
            boolean rows = q[0] == 0 && q[3] == 16 && q[2] == 0 && q[5] == 16;
            for (int y = r.top() - r.size() + 1; y <= r.top(); y++) {
                // Das Bild ist einen Block hoch; wo die Form höher ansetzt (Fackel an der Wand), rückt es mit.
                if (rows) rows(x, z, y - 1 + q[1] / 16f, side, roof);
                else planes(cx, cz, y - 1 + q[1] / 16f, side, roof);
                if (over >= 0) over(cx, cz, grow / 2, y - 1 + (q[1] + q[4]) / 32f, over, roof);
            }
        }

        private void rows(int x, int z, float foot, int tile, float light) {
            if (tile < 0) return;
            for (float at : new float[] {0.25f, 0.75f}) {
                plane(x, z + at, x + 1, z + at, foot, tile, light);
                plane(x + 1, z + at, x, z + at, foot, tile, light);
                plane(x + at, z + 1, x + at, z, foot, tile, light);
                plane(x + at, z, x + at, z + 1, foot, tile, light);
            }
        }

        private void planes(float cx, float cz, float foot, int tile, float light) {
            if (tile < 0) return;
            float x0 = cx - ARM, x1 = cx + ARM, z0 = cz - ARM, z1 = cz + ARM;
            plane(x0, z0, x1, z1, foot, tile, light);
            plane(x1, z1, x0, z0, foot, tile, light);
            plane(x0, z1, x1, z0, foot, tile, light);
            plane(x1, z0, x0, z1, foot, tile, light);
        }

        /** Eine Fläche von a nach b, von einer Seite zu sehen. */
        private void plane(float ax, float az, float bx, float bz, float foot, int tile, float light) {
            float g0 = under(ax, az), g1 = under(bx, bz);
            quad(ax, az, bx, bz, foot + 1 - g0, foot + 1 - g1, foot - g0, foot - g1, tile, light, 0);
        }

        /** Zäune, Stufen, Treppen, Türen; {@code true}: Ihre Oberseite ist die Oberfläche der Karte. */
        private boolean boxes(int x, int z, Pillars.Run r, float here) {
            byte[] q = r.kind().boxes();
            float roof = underRoof(x, z, r.top());
            boolean flat = false;
            for (int y = r.top() - r.size() + 1; y <= r.top(); y++) {
                for (int b = 0; b < q.length; b += 6) {
                    float x0 = x + q[b] / 16f, z0 = z + q[b + 2] / 16f, x1 = x + q[b + 3] / 16f, z1 = z + q[b + 5] / 16f;
                    float from = y - 1 + q[b + 4] / 16f, to = y - 1 + q[b + 1] / 16f;
                    for (int d = 0; d < 4; d++) {
                        boolean edge = d == 0 ? q[b + 5] == 16 : d == 1 ? q[b + 3] == 16 : d == 2 ? q[b + 2] == 0 : q[b] == 0;
                        if (edge && (r.faces() & FACES[d]) == 0) continue;
                        int tile = blocks.tile(r.kind(), r.tint(), 1 + (d & 1));
                        if (tile < 0) continue;
                        int u0 = d == 0 ? q[b] : d == 1 ? 16 - q[b + 5] : d == 2 ? 16 - q[b + 3] : q[b + 2];
                        int u1 = d == 0 ? q[b + 3] : d == 1 ? 16 - q[b + 2] : d == 2 ? 16 - q[b] : q[b + 5];
                        side(d, x0, z0, x1, z1, from, to, tile, ((d & 1) == 1 ? LIGHT_EAST : LIGHT_SOUTH) * (edge ? beforeRoof(x, z, SIDES[d][0], SIDES[d][1], r.top()) : roof),
                                q[b + 1] == 0 && y == r.top() - r.size() + 1 ? to : to - FREE, u0, u1);
                    }
                    if (q[b + 4] == 16 && !(y == r.top() && (r.faces() & Pillars.UP) != 0)) continue;
                    if (y == here) {
                        flat = true;
                        top(x0, z0, x1, z1, from, -1, 1);
                    } else {
                        int tile = blocks.tile(r.kind(), r.tint(), 0);
                        if (tile >= 0) top(x0, z0, x1, z1, from, tile, roof);
                    }
                }
            }
            return flat;
        }

        private Pillars.Run[] stands(int x, int z) { return stand[z * n + x]; }

        Mesh build() {
            crowns();
            float[] over = new float[n * n];
            for (int z = 0; z < n; z++) {
                for (int x = 0; x < n; ) {
                    float here = h[at(x, z)];
                    if (here != here) { over[z * n + x] = 0; x++; continue; }
                    if (stands(x, z) != null) {
                        unit(x, x + 1, z);
                        column(x, z, stands(x, z), here);
                        over[z * n + x] = here - corner(x, z);
                        x++;
                        continue;
                    }
                    boolean crown = under[near(x, z)] == under[near(x, z)] && !real[z * n + x];
                    // Gleich hohe Nachbarn nach Osten teilen sich eine Oberseite, wenn der Grund darunter eben ist.
                    int to = x + 1;
                    if (!crown && even(x, to, z)) while (to < n && h[at(to, z)] == here && stands(to, z) == null && (real[z * n + to] || under[near(to, z)] != under[near(to, z)]) && even(x, to + 1, z)) to++;
                    unit(x, to, z);
                    for (int a = x; a < to; a++) {
                        over[z * n + a] = here - corner(a, z);
                        if (real[z * n + a]) continue;
                        int i = at(a, z), q = near(a, z);
                        float base = solid[q];
                        for (int[] s : SIDES) {
                            float other = solid[near(a + s[0], z + s[1])];
                            if (other < base) wall(a, z, s[0], s[1], base, other, base, source[q], crown ? Part.FLOOR : Part.SIDE, crown ? UNDER : 1);
                        }
                        if (crown) tree(a, z, i, q, here, base);
                    }
                    quad(x, z, to, z + 1, here - corner(x, z), here - corner(to, z), here - corner(x, z + 1), here - corner(to, z + 1), -1, 1, 1);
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
