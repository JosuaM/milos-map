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
        /** Die Nordwestecke des Stücks in der Welt. */
        default int originX() { return 0; }

        default int originZ() { return 0; }

        /** Das Modell des Blocks aus dem Spiel, {@code null}: keines (dann seine Quader bzw. gekreuzte Flächen). */
        default Pillars.Model model(Pillars.Kind kind) { return null; }

        /** Die Kachel mit diesem Bild, in der Biomfarbe {@code tint} ({@link Pillars#UNTINTED}: keine); -1: fehlt. */
        default int sprite(String sprite, int tint) { return -1; }

        /** Die Säule an dieser Stelle des Stücks, oder {@code null}: Dort steht der oberste Block bis zum Boden. */
        Pillars.Run[] column(int x, int z);

        /** Die Kachel eines Blocks; {@code face}: 0 oben, 1 Nord und Süd, 2 Ost und West. */
        int tile(Pillars.Kind kind, int tint, int face);
    }

    /**
     * Ein fertiges Stück. {@code quads}: je {@link #NUMBERS} Zahlen: Kante bzw. Ecken x0, z0, x1, z1, Höhe über dem Grund an den vier
     * Ecken (oben links, oben rechts, unten links, unten rechts), Kachel (-1: das Bild des Stücks), Helligkeit oben, bei Oberseiten
     * 1 (sonst 0), Ausschnitt der Kachel in Sechzehnteln (u0, v0, u1, v1, je fünf Bit), Helligkeit unten, Versatz nach Süden in Blöcken an der oberen
     * und an der unteren Kante (was steht, ist nach Norden geneigt, {@link #LEAN}), 1: erst nach allen Stücken zeichnen. Flächen aus Blockmodellen (dritte Art, q[10] = 2) haben vier freie Ecken: x in
     * q[0..3], Höhe in q[4..7], z in q[16..19], u in q[20..23], v in q[24..27] (in Anteilen der Kachel). {@code units}: zusammengehörige Vierecke, je vier Zahlen: erstes Viereck, x von, x bis, z;
     * dahinter noch einmal das Ende. {@code over}: Höhe jedes Blocks über dem Grund.
     */
    public record Mesh(int blocks, float[] quads, int[] units, float[] over, float lowest, float highest) {
        public static final int NUMBERS = 28;
        public int unitCount() { return units.length / 4 - 1; }
    }

    private Relief3d() {}

    /**
     * {@code LEAN} ist 0: Nah schaut die Karte wie beim Fliegen, jede Neigung wich vom Spiel ab. Die Rechnung bleibt, falls sie zurückkommt.
     * Was steht (Pflanzen, Fackeln, Zäune, Laternen), lehnt sich je Block Höhe so weit nach Norden: Senkrecht von oben sähe man sonst nur seine
     * Kante, also einen Punkt auf dem Boden. Höchstens {@link #LEANS} Block hoch: Sonst wirkt Hohes (Gras, Farn, Bambus) länger als im Spiel. Die Webkarte
     * rechnet dasselbe ({@code saeulen.js}).
     */
    public static final float LEAN = 0;
    private static final int LEANS = 1;

    /** Liegt flach oder klebt an einer Fläche: Darunter gehört der Boden dazu, und geneigt wird es nicht. */
    static boolean lies(String name) {
        return name.endsWith("_petals") || name.endsWith("wildflowers") || name.endsWith("leaf_litter") || name.endsWith("sculk_vein")
                || name.endsWith("glow_lichen") || name.endsWith("vine") || name.endsWith("resin_clump") || name.endsWith("redstone_wire");
    }

    /** Ob der Block frei steht und geneigt gezeichnet wird; was an einer Wand hängt, nicht (es verschwände in ihr). */
    static boolean upright(Pillars.Kind kind) {
        String name = plain(kind.name()).split("#", 2)[0];
        // Unter Wasser bleibt alles gerade: Geneigt ragte es aus seinem Wasser und läge darüber.
        if (lies(name) || (kind.flags() & Pillars.WET) != 0) return false;
        if (name.endsWith("wall_torch") || name.endsWith("wall_sign") || name.endsWith("wall_banner") || name.endsWith("wall_hanging_sign")
                || name.endsWith("_pane") || name.endsWith("banner")) return false;
        if ((kind.flags() & Pillars.CROSS) != 0) return true;
        byte[] q = kind.boxes();
        if (q.length == 0) return false;
        if (name.endsWith("_fence") || name.endsWith("_wall") || name.endsWith("_sign")) return true;
        for (int i = 0; i < q.length; i += 6) if (q[i + 3] - q[i] > 8 || q[i + 5] - q[i + 2] > 8) return false;
        return true;
    }

    /** Ab/bis so vielen Punkten je Block geht die Kamera auf die Höhe beim Fliegen; dort nie tiefer als so viele Blöcke. */
    private static final double REAL_FROM = 14, REAL_FULL = 28, CAMERA_REAL = 10, HALF_FOV = 0.6;

    /** Ab so vielen Bildschirmpunkten je Block ist die Karte räumlich; {@code screen}: Zeilen des Bildschirms. */
    public static boolean shown(double pixels, double screen) { return pixels > FLAT_TO * scale(screen); }

    private static double scale(double screen) { return Math.max(1, screen / SCREEN); }

    /** Um welchen Anteil ihres Abstands zur Mitte eine Stelle je Block Höhe nach außen rückt. */
    public static float tilt(double pixels, double wide, double high) {
        double s = scale(high), t = Math.max(0, Math.min(1, (pixels / s - FLAT_TO) / (FULL_FROM - FLAT_TO)));
        // Nah herangezoomt steht die Kamera dort, wo man beim Fliegen mit demselben Ausschnitt stünde.
        double far = Math.max(CAMERA_LEAST, CAMERA_PER * Math.hypot(wide, high) / 2 / pixels), real = Math.max(CAMERA_REAL, high / pixels * HALF_FOV);
        double near = Math.max(0, Math.min(1, (pixels / s - REAL_FROM) / (REAL_FULL - REAL_FROM)));
        return (float) (t * t * (3 - 2 * t) / (far + (real - far) * near * near * (3 - 2 * near)));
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
    public static float lift(float over, float tilt) {
        float k = over * tilt;
        if (over < 0) return 1 / (1 - k) - 1;
        // Ein Turm höher als die Kamera läge sonst quer über der Karte: Ab der Hälfte läuft die Neigung aus.
        return k <= STEEP ? k : STEEP + (k - STEEP) / (1 + (k - STEEP) / STEEP);
    }

    private static final float STEEP = 0.45f;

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
        /** Für den Block, der gerade gebaut wird: ob er steht, worauf, und ob er über allem liegt. */
        private boolean leaning, onTop;
        private float footing, leanTop, leanBottom;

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
            if (used + Mesh.NUMBERS > quads.length) quads = Arrays.copyOf(quads, quads.length * 2 + Mesh.NUMBERS);
            float[] q = quads;
            Arrays.fill(q, used, used + Mesh.NUMBERS, 0);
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
            q[used++] = leanTop;
            q[used++] = leanBottom;
            q[used++] = leaning && onTop ? 1 : 0;
            used += Mesh.NUMBERS - 16; // nur Modellflächen nutzen den Rest
            lowest = Math.min(lowest, Math.min(bottomLeft, bottomRight));
            highest = Math.max(highest, Math.max(topLeft, topRight));
        }

        /** Die Neigung für die nächste Fläche, deren obere Kante bei {@code top} und untere bei {@code bottom} liegt. */
        private void lean(float top, float bottom) {
            leanTop = leaning ? -LEAN * Math.max(0, Math.min(LEANS, top - footing)) : 0;
            leanBottom = leaning ? -LEAN * Math.max(0, Math.min(LEANS, bottom - footing)) : 0;
        }

        private int tile(int cell, Part part, float depth) { return tiles.tile(cell % w - MARGIN, cell / w - MARGIN, part, depth); }

        /** Eine Wand an der Kante in Richtung dx, dz des Blocks, von {@code top} bis {@code bottom}; die Tiefe zählt ab {@code peak}. */
        private void wall(int x, int z, int dx, int dz, float top, float bottom, float peak, int cell, Part part, float dim) {
            leaning = false;
            lean(0, 0);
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
                lean(o, u);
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
            lean(height, height);
            quad(x0, z0, x1, z1, height - under(x0, z0), height - under(x1, z0), height - under(x0, z1), height - under(x1, z1), tile, light, 1, part, light);
        }

        private static int sixteenth(float share) { return Math.round(share * 16); }

        /** Eine Säule von unten nach oben: So deckt das Höhere das Tiefere zu. */
        private void column(int x, int z, Pillars.Run[] s, float here) {
            float low = line(x, z);
            float[] foot = {FREE, FREE, FREE, FREE};
            boolean flat = false;
            // Steht obenauf eine Form, die den Boden nicht deckt, zeigt das flache Bild sie noch einmal als Fleck darunter: Dann kommt
            // der deckende Block darunter mit seiner Oberseite (Gras unter der Blume, Ackerboden unter dem Weizen).
            int stack = 0;
            while (stack < s.length && !covers(s[stack].kind()) && (stack == 0 || s[stack - 1].bottom() == s[stack].top() + 1)) stack++;
            // Die Oberfläche der Karte liegt beim Kleinzeug oder schon beim Boden darunter: In beiden Fällen malt ihr Bild es flach dazu.
            int ground = stack < s.length && s[0].top() >= (int) here && s[stack].top() <= (int) here
                    && (stack == 0 ? blocks.model(s[0].kind()) != null : (s[stack].faces() & Pillars.UP) != 0)
                    ? s[stack].top() : Integer.MIN_VALUE;
            flat = ground != Integer.MIN_VALUE;
            boolean high = here >= highestAround(x, z) - 1;
            for (int i = s.length - 1; i >= 0; i--) {
                Pillars.Run r = s[i];
                // Bei einem Block voll Wasser ist der Ton die Farbe seines Wassers: Er selbst bleibt ungefärbt.
                if ((r.kind().flags() & Pillars.WET) != 0) r = new Pillars.Run(r.top(), r.size(), r.kind(), r.faces(), Pillars.UNTINTED);
                int top = r.top(), bottom = top - r.size();
                leaning = false;
                if (top < low || Hidden.hides(r.kind().name())) continue;
                boolean stands = upright(r.kind());
                if (stands) {
                    footing = bottom;
                    for (int j = i + 1; j < s.length && s[j].top() == (int) footing && upright(s[j].kind()); j++) footing = s[j].top() - s[j].size();
                }
                onTop = i < stack && high;
                if (!flat && top > here) {
                    top(x, z, x + 1, z + 1, here, -1, 1);
                    flat = true;
                }
                boolean joined = i + 1 < s.length && s[i + 1].top() == bottom;
                byte[] boxes = r.kind().boxes();
                if (fluid(r, s, i)) {
                    pour(x, z, s, i);
                    flat = true;
                    continue;
                }
                Pillars.Model model = boxes.length > 0 ? blocks.model(r.kind()) : null;
                if (model != null) {
                    leaning = stands;
                    if ((r.kind().flags() & Pillars.WET) == 0) model(x, z, r, model, ground, 0);
                    else { // Gemalt wird der Reihe nach: erst, was unter Wasser liegt, dann das Wasser, dann was herausschaut.
                        model(x, z, r, model, ground, -1);
                        water(x, z, s, i);
                        leaning = stands;
                        model(x, z, r, model, ground, 1);
                    }
                    continue;
                }
                for (int d = 0; d < 4; d++) {
                    if ((r.faces() & FACES[d]) == 0) { foot[d] = Float.NaN; continue; }
                    if (!joined || foot[d] != foot[d]) foot[d] = bottom;
                    if (boxes.length > 0) continue;
                    int tile = blocks.tile(r.kind(), r.tint(), 1 + (d & 1));
                    if (tile >= 0) side(d, x, z, x + 1, z + 1, top, Math.max(bottom, low - 1), tile,
                            ((d & 1) == 1 ? LIGHT_EAST : LIGHT_SOUTH) * beforeRoof(x, z, SIDES[d][0], SIDES[d][1], top), foot[d], 0, 16);
                }
                leaning = stands;
                if ((r.kind().flags() & Pillars.CROSS) != 0) cross(x, z, r);
                else if (boxes.length > 0) {
                    flat |= boxes(x, z, r, r.top() == ground ? Float.NaN : here);
                    if ((r.kind().flags() & Pillars.FLAME) != 0) {
                        // Die Flamme steht auch über liegenden Scheiten auf.
                        if (!stands) footing = r.top() - 0.75f;
                        leaning = true;
                        planes(x + 0.5f, z + 0.5f, r.top() - 0.75f, blocks.tile(r.kind(), r.tint(), 3), 1);
                    }
                } else if ((r.faces() & Pillars.UP) != 0 && (top != here || top == ground)) {
                    int tile = blocks.tile(r.kind(), r.tint(), 0);
                    if (tile >= 0) top(x, z, x + 1, z + 1, top, tile, top == ground ? 1 : underRoof(x, z, top));
                } else if (top == here && !flat) {
                    top(x, z, x + 1, z + 1, here, -1, 1);
                    flat = true;
                }
                if ((r.kind().flags() & Pillars.WET) != 0) water(x, z, s, i);
            }
            leaning = false;
            if (!flat) top(x, z, x + 1, z + 1, here, -1, 1);
        }

        private static final Pillars.Kind WATER_AROUND = new Pillars.Kind("minecraft:water", 2, 0x3F76E4, new byte[0]);
        /** So hoch steht Wasser im Spiel unter Luft. */
        private static final float SURFACE = 0.89f;
        /** Um Blöcke voll Wasser steht es etwas tiefer: Sonst verschwände eine Truhe ganz darunter. */
        private static final float SUNK = 0.85f;

        private static boolean watery(Pillars.Run r) {
            return (r.kind().flags() & Pillars.WET) != 0 || plain(r.kind().name()).equals("water");
        }

        /** Das Wasser um einen Block, der voll davon steht: seine Oberfläche und die Seiten, neben denen keines ist. */
        private void water(int x, int z, Pillars.Run[] s, int i) {
            Pillars.Run r = s[i];
            int tint = r.tint() == Pillars.UNTINTED ? WATER_AROUND.color() : r.tint();
            boolean under = i > 0 && s[i - 1].bottom() == r.top() && watery(s[i - 1]);
            leaning = false;
            for (int y = r.top(); y > r.top() - r.size(); y--) {
                boolean open = y == r.top() && !under;
                float height = open ? y - 1 + SUNK : y;
                for (int d = 0; d < 4; d++) {
                    if ((r.faces() & FACES[d]) == 0 || wet(x + SIDES[d][0], z + SIDES[d][1], y)) continue;
                    int tile = blocks.tile(WATER_AROUND, tint, 1 + (d & 1));
                    if (tile >= 0) side(d, x, z, x + 1, z + 1, height, y - 1, tile, (d & 1) == 1 ? LIGHT_EAST : LIGHT_SOUTH, y - 2, 0, 16);
                }
                if (open) {
                    int tile = blocks.tile(WATER_AROUND, tint, 0);
                    if (tile >= 0) top(x, z, x + 1, z + 1, height, tile, underRoof(x, z, r.top()));
                }
            }
        }

        /** Ob dort auf der Höhe {@code y} Wasser ist; jenseits des Stücks gilt das als ja. */
        private boolean wet(int x, int z, int y) {
            if (x < 0 || z < 0 || x >= n || z >= n) return true;
            Pillars.Run[] s = blocks.column(x, z);
            if (s != null) for (Pillars.Run r : s) if (r.top() >= y && r.bottom() <= y) return watery(r);
            return false;
        }

        /** Lava an der Oberfläche und fließendes Wasser; stehendes Wasser bleibt eben im flachen Bild. */
        private static boolean fluid(Pillars.Run r, Pillars.Run[] s, int i) {
            String name = plain(r.kind().name());
            byte[] q = r.kind().boxes();
            boolean flowing = q.length == 6 && q[0] == 0 && q[2] == 0 && q[3] == 16 && q[5] == 16;
            if (name.equals("lava")) return q.length == 0 ? !(i > 0 && s[i - 1].bottom() == r.top() && plain(s[i - 1].kind().name()).equals(name)) : flowing;
            return name.equals("water") && flowing;
        }

        /** So hoch steht die Flüssigkeit dieser Säule auf der Höhe {@code y} (0 bis 1); -1: dort ist etwas Festes. */
        private float level(int x, int z, int y, String name, boolean open) {
            Pillars.Run[] s = x < 0 || z < 0 || x >= n || z >= n ? null : blocks.column(x, z);
            if (s != null) {
                for (int i = 0; i < s.length; i++) {
                    Pillars.Run r = s[i];
                    if (r.top() < y || r.bottom() > y) continue;
                    if (!plain(r.kind().name()).equals(name)) return r.kind().boxes().length == 0 ? -1 : 0;
                    if (r.top() > y || i > 0 && s[i - 1].bottom() == y + 1 && plain(s[i - 1].kind().name()).equals(name)) return 1;
                    byte[] q = r.kind().boxes();
                    return q.length == 6 ? q[4] / 16f : SURFACE;
                }
            }
            return open ? 0 : -1;
        }

        /** Die Höhe einer Ecke: aus dem Block selbst und den drei an ihr, wie das Spiel sie mittelt. */
        private static float cornerLevel(float own, float a, float b, float diagonal) {
            if (a >= 1 || b >= 1) return 1;
            float sum = 0, weight = 0;
            if (a > 0 || b > 0) {
                if (diagonal >= 1) return 1;
                if (diagonal >= 0) { sum += diagonal * (diagonal >= 0.8f ? 10 : 1); weight += diagonal >= 0.8f ? 10 : 1; }
            }
            for (float v : new float[] {own, a, b}) if (v >= 0) { sum += v * (v >= 0.8f ? 10 : 1); weight += v >= 0.8f ? 10 : 1; }
            return sum / weight;
        }

        private void pour(int x, int z, Pillars.Run[] s, int i) {
            Pillars.Run r = s[i];
            String name = plain(r.kind().name());
            byte[] q = r.kind().boxes();
            int top = r.top();
            boolean under = i > 0 && s[i - 1].bottom() == top && plain(s[i - 1].kind().name()).equals(name);
            float own = under ? 1 : q.length == 6 ? q[4] / 16f : SURFACE;
            float north = level(x, z - 1, top, name, (r.faces() & Pillars.NORTH) != 0), south = level(x, z + 1, top, name, (r.faces() & Pillars.SOUTH) != 0);
            float west = level(x - 1, z, top, name, (r.faces() & Pillars.WEST) != 0), east = level(x + 1, z, top, name, (r.faces() & Pillars.EAST) != 0);
            float nw = under ? 1 : cornerLevel(own, north, west, level(x - 1, z - 1, top, name, true));
            float ne = under ? 1 : cornerLevel(own, north, east, level(x + 1, z - 1, top, name, true));
            float sw = under ? 1 : cornerLevel(own, south, west, level(x - 1, z + 1, top, name, true));
            float se = under ? 1 : cornerLevel(own, south, east, level(x + 1, z + 1, top, name, true));
            leaning = false;
            lean(0, 0);
            float base = top - 1;
            for (int d = 0; d < 4; d++) {
                if ((r.faces() & FACES[d]) == 0) continue;
                int tile = blocks.tile(r.kind(), r.tint(), 1 + (d & 1));
                if (tile < 0) continue;
                float light = (d & 1) == 1 ? LIGHT_EAST : LIGHT_SOUTH;
                float ax = d == 0 || d == 3 ? x : x + 1, az = d == 0 || d == 1 ? z + 1 : z, bx = d == 0 || d == 1 ? x + 1 : x, bz = d == 0 || d == 3 ? z + 1 : z;
                // Süd: sw nach se, Ost: se nach ne, Nord: ne nach nw, West: nw nach sw.
                float first = base + (d == 0 ? sw : d == 1 ? se : d == 2 ? ne : nw), second = base + (d == 0 ? se : d == 1 ? ne : d == 2 ? nw : sw);
                float g0 = under(ax, az), g1 = under(bx, bz);
                quad(ax, az, bx, bz, first - g0, second - g1, base - g0, base - g1, tile, light, 0);
                for (float o = base; o > top - r.size(); o--) quad(ax, az, bx, bz, o - g0, o - g1, o - 1 - g0, o - 1 - g1, tile, light, 0);
            }
            if (!under) {
                int tile = blocks.tile(r.kind(), r.tint(), 0);
                if (tile >= 0) quad(x, z, x + 1, z + 1, base + nw - under(x, z), base + ne - under(x + 1, z), base + sw - under(x, z + 1),
                        base + se - under(x + 1, z + 1), tile, underRoof(x, z, top), 1);
            }
        }

        /** Das Höchste im Feld und ringsum: Neben Höherem bleibt Stehendes in der gewohnten Reihenfolge. */
        private float highestAround(int x, int z) {
            float best = -Float.MAX_VALUE;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) if (h[at(x + dx, z + dz)] > best) best = h[at(x + dx, z + dz)];
            return best;
        }

        /**
         * Die Flächen des Blockmodells, je Block der Säule; was am Rand liegt und verdeckt ist, fällt weg.
         * Für Blöcke voll Wasser in zwei Durchgängen: {@code part} -1 malt, was unter {@link #SUNK} liegt (das Wasser kommt darüber), 1 den Rest.
         * Was außen am Block liegt, zeigt das Spiel ungetrübt (sein Wasser steht eine Spur weiter innen); es gehört ganz zum Rest. 0: alle.
         */
        private void model(int x, int z, Pillars.Run r, Pillars.Model model, int ground, int part) {
            float offX = 0, offY = 0, offZ = 0;
            if (model.offset()) { // wie im Spiel aus der Stelle
                long seed = (long) (blocks.originX() + x) * 3129871L ^ (long) (blocks.originZ() + z) * 116129781L;
                seed = (seed * seed * 42317861L + seed * 11L) >> 16;
                offX = ((seed & 15) / 15f - 0.5f) * 0.5f;
                offZ = ((seed >> 8 & 15) / 15f - 0.5f) * 0.5f;
                if (model.sink()) offY = ((seed >> 4 & 15) / 15f - 1) * 0.2f;
            }
            float[] xs = new float[4], ys = new float[4], zs = new float[4];
            boolean turned = plain(r.kind().name()).equals("lily_pad");
            for (int y = r.top() - r.size() + 1; y <= r.top(); y++) {
                int turns = turned ? turns(blocks.originX() + x, y, blocks.originZ() + z) : 0;
                float roof = y - 1 >= ground - 1 && ground != Integer.MIN_VALUE ? 1 : underRoof(x, z, r.top());
                float farm = plain(r.kind().name()).equals("farmland") ? fieldLight(x, z, r) : 1;
                for (Pillars.Face f : ordered(r, model)) {
                    float[] p = f.at(), uv = f.uv();
                    for (int i = 0; i < 4; i++) { xs[i] = p[3 * i]; ys[i] = p[3 * i + 1]; zs[i] = p[3 * i + 2]; }
                    for (int t = 0; t < turns; t++) for (int i = 0; i < 4; i++) { float old = xs[i]; xs[i] = 1 - zs[i]; zs[i] = old; }
                    // Nach außen zeigende Richtung: aus zwei Kanten.
                    float ax = xs[1] - xs[0], ay = ys[1] - ys[0], az = zs[1] - zs[0], bx = xs[2] - xs[0], by = ys[2] - ys[0], bz = zs[2] - zs[0];
                    float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                    float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (len < 1e-6f || ny / len < -0.7f) continue; // Unterseiten sieht von oben niemand
                    if (part != 0) {
                        boolean outside = all(xs, 0) && nx < 0 || all(xs, 1) && nx > 0 || all(zs, 0) && nz < 0 || all(zs, 1) && nz > 0;
                        if (outside && part < 0) continue;
                        if (!outside) {
                            uv = uv.clone();
                            if (!clip(xs, ys, zs, uv, part > 0)) continue;
                        }
                    }
                    if (all(ys, 1) && ny > 0 && !(y == r.top() && (r.faces() & Pillars.UP) != 0)) continue;
                    if (all(xs, 0) && nx < 0 && (r.faces() & Pillars.WEST) == 0 || all(xs, 1) && nx > 0 && (r.faces() & Pillars.EAST) == 0
                            || all(zs, 0) && nz < 0 && (r.faces() & Pillars.NORTH) == 0 || all(zs, 1) && nz > 0 && (r.faces() & Pillars.SOUTH) == 0) continue;
                    int tile = blocks.sprite(f.sprite(), f.tinted() ? r.tint() : Pillars.UNTINTED);
                    if (tile < 0) continue;
                    // Im Boden eingelassener Ackerboden bekommt im Spiel nur wenig Licht.
                    float dim = ny > 0 && all(ys, 15 / 16f) ? farm : 1;
                    face(x, z, xs, ys, zs, offX, y - 1 + offY, offZ, uv, tile, f.light() * roof * dim);
                }
            }
        }

        /**
         * Wie hell das Spiel die Oberseite von Ackerboden zeigt: frei stehend ganz, im Feld etwas dunkler, einzeln im Boden kaum beleuchtet.
         */
        private float fieldLight(int x, int z, Pillars.Run r) {
            boolean field = false;
            for (int d = 0; d < 4; d++) {
                if ((r.faces() & FACES[d]) == 0) continue;
                int nx = x + SIDES[d][0], nz = z + SIDES[d][1];
                Pillars.Run[] s = nx < 0 || nz < 0 || nx >= n || nz >= n ? null : blocks.column(nx, nz);
                boolean soil = false;
                if (s != null) for (Pillars.Run other : s)
                    if (other.top() >= r.top() && other.bottom() <= r.top()) soil = plain(other.kind().name()).equals("farmland") || plain(other.kind().name()).equals("dirt_path");
                if (!soil) return 1;
                field = true;
            }
            return field ? 0.75f : 0.45f;
        }

        /**
         * Der Hebel an Wand oder Decke steckt mit dem Stab im Sockel: Der Stab wird zuerst gemalt, sonst läge sein verdecktes Ende obenauf.
         */
        private static Pillars.Face[] ordered(Pillars.Run r, Pillars.Model model) {
            if (!plain(r.kind().name()).equals("lever")) return model.faces();
            boolean floor = true;
            for (Pillars.Face f : model.faces())
                if (!f.sprite().endsWith("block/lever")) for (int i = 0; i < 4; i++) floor &= f.at()[3 * i + 1] <= 0.25f;
            if (floor) return model.faces();
            Pillars.Face[] out = model.faces().clone();
            Arrays.sort(out, java.util.Comparator.comparing((Pillars.Face f) -> !f.sprite().endsWith("block/lever")));
            return out;
        }

        /**
         * Schneidet ein Viereck bei {@link #SUNK} ab und behält, was darüber ({@code above}) bzw. darunter liegt; {@code false}: nichts davon.
         * Was sich nicht sauber teilen lässt, zählt ganz nach seiner Mitte.
         */
        private static boolean clip(float[] xs, float[] ys, float[] zs, float[] uv, boolean above) {
            boolean[] keep = new boolean[4];
            int kept = 0;
            for (int i = 0; i < 4; i++) if (keep[i] = ys[i] > SUNK == above) kept++;
            if (kept == 4 || kept == 0) return kept == 4;
            if (kept != 2 || keep[0] == keep[2]) return (ys[0] + ys[1] + ys[2] + ys[3]) / 4 > SUNK == above;
            for (int i = 0; i < 4; i++) {
                if (keep[i]) continue;
                int j = keep[(i + 1) % 4] ? (i + 1) % 4 : (i + 3) % 4;
                float t = (SUNK - ys[i]) / (ys[j] - ys[i]);
                xs[i] += (xs[j] - xs[i]) * t;
                zs[i] += (zs[j] - zs[i]) * t;
                ys[i] = SUNK;
                uv[2 * i] += (uv[2 * j] - uv[2 * i]) * t;
                uv[2 * i + 1] += (uv[2 * j + 1] - uv[2 * i + 1]) * t;
            }
            return true;
        }

        /** Vierteldrehungen gegenüber dem gespeicherten Modell (Zufall 42): wie das Spiel aus der Stelle. */
        private static int turns(int x, int y, int z) {
            long seed = (long) x * 3129871L ^ (long) z * 116129781L ^ y;
            seed = (seed * seed * 42317861L + seed * 11L) >> 16;
            return new java.util.Random(seed).nextInt(4) - new java.util.Random(42).nextInt(4) & 3;
        }

        private static boolean all(float[] v, float at) {
            for (float f : v) if (Math.abs(f - at) > 0.001f) return false;
            return true;
        }

        private void face(int x, int z, float[] xs, float[] ys, float[] zs, float offX, float base, float offZ, float[] uv, int tile, float light) {
            if (used + Mesh.NUMBERS > quads.length) quads = Arrays.copyOf(quads, quads.length * 2 + Mesh.NUMBERS);
            float[] q = quads;
            int at = used;
            for (int i = 0; i < 4; i++) {
                float wx = x + xs[i] + offX, wz = z + zs[i] + offZ, height = base + ys[i];
                float g = under(Math.max(0, Math.min(n, wx)), Math.max(0, Math.min(n, wz)));
                lean(height, height);
                q[at + i] = wx;
                q[at + 4 + i] = height - g;
                q[at + 16 + i] = wz + leanTop;
                q[at + 20 + i] = uv[2 * i];
                q[at + 24 + i] = uv[2 * i + 1];
                lowest = Math.min(lowest, height - g);
                highest = Math.max(highest, height - g);
            }
            q[at + 8] = tile;
            q[at + 9] = light;
            q[at + 10] = 2;
            q[at + 11] = 0;
            q[at + 12] = light;
            q[at + 13] = 0;
            q[at + 14] = 0;
            q[at + 15] = leaning && onTop ? 1 : 0;
            used = at + Mesh.NUMBERS;
            leanTop = leanBottom = 0;
        }

        /** Ob die Form den ganzen Boden ihres Blocks deckt. */
        private static boolean covers(Pillars.Kind kind) {
            byte[] q = kind.boxes();
            if ((kind.flags() & Pillars.CROSS) != 0 || lies(plain(kind.name()).split("#", 2)[0])) return false;
            if (q.length == 0) return true;
            for (int i = 0; i < q.length; i += 6) if (q[i] <= 1 && q[i + 2] <= 1 && q[i + 3] >= 15 && q[i + 5] >= 15) return true;
            return false;
        }

        /** So weit reichen die gekreuzten Flächen vom Mittelpunkt, wie im Spiel nicht ganz bis in die Ecken. */
        private static final float ARM = 0.45f, TORCH = 2.5f;

        /** Das ganze Bild eines Blocks, um die Mitte größer als der Block. */
        private void over(float cx, float cz, float half, float height, int tile, float light) {
            float x0 = cx - half, x1 = cx + half, z0 = cz - half, z1 = cz + half;
            lean(height, height);
            quad(x0, z0, x1, z1, height - under(x0, z0), height - under(x1, z0), height - under(x0, z1), height - under(x1, z1), tile, light, 1);
        }

        /** Kleinzeug: je Block zwei gekreuzte Flächen mit seinem Bild. Hängt es an einer Wand (ungeneigt), dazu eines von oben auf halber Höhe. */
        private void cross(int x, int z, Pillars.Run r) {
            byte[] q = r.kind().boxes();
            float cx = x + (q[0] + q[3]) / 32f, cz = z + (q[2] + q[5]) / 32f, roof = underRoof(x, z, r.top());
            int side = blocks.tile(r.kind(), r.tint(), 1), over = leaning ? -1 : blocks.tile(r.kind(), r.tint(), 0);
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
            lean(foot + 1, foot);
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
                    leaning = false;
                    lean(0, 0);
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
