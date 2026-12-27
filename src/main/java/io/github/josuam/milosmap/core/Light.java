package io.github.josuam.milosmap.core;

/**
 * Die Beleuchtung der Karte, allein aus den Höhen der Säulen. Die Schlagschatten folgen in wenigen Stufen der Tageszeit
 * ({@link #sun}), Relief und Kanten bleiben von Westnordwesten beleuchtet. Alle Zahlen stehen hier,
 * damit die Webkarte dasselbe rechnen kann (Beschreibung: {@code docs/insel-minecraft-karte.md}, „Beleuchtung“).
 * Ein Objekt rechnet immer nur für einen Faden: {@link #at} stellt es auf einen Block, dann liefern {@link #light} und
 * {@link #shade} die Werte für jeden Punkt darin.
 */
public final class Light {
    /** Höhe an einer Blockstelle; {@code Short.MIN_VALUE}: unbekannt. */
    public interface Heights {
        int at(int x, int z);
    }

    /** Abstand der acht Vergleichspunkte für das Gelände ringsum. */
    public static final int RING = 4;
    /** Weitester Schlagschatten in Blöcken. */
    public static final int MAX_REACH = 48;
    /** Sonnenstufen: fest (Nacht, abgeschaltet, ohne Himmel), Morgen, Mittag, Abend. */
    public static final int SUN_FIXED = 0, SUN_MORNING = 1, SUN_NOON = 2, SUN_EVENING = 3;
    /** Richtung, in die das Licht läuft (x, z), und wie steil die Sonne dabei steht. */
    private static final float[][] SUNS = {{0.8f, 0.6f, 1}, {-0.8f, 0.6f, 0.75f}, {0.45f, 0.89f, 1.8f}, {0.95f, 0.31f, 0.75f}};
    private static volatile int currentSun = SUN_FIXED;

    /** Die Stufe, mit der neue {@link Light}-Objekte rechnen. */
    public static int sun() { return currentSun; }

    public static void sun(int step) { currentSun = step >= 0 && step < SUNS.length ? step : SUN_FIXED; }

    /** Die Stufe zur Tageszeit der Welt (Takt 0 ist 6 Uhr). */
    public static int sunStep(long ticks) {
        long t = Math.floorMod(ticks, 24000L);
        if (t >= 23000 || t < 3500) return SUN_MORNING;
        if (t < 8500) return SUN_NOON;
        return t < 13000 ? SUN_EVENING : SUN_FIXED;
    }

    private static final int[][] AROUND = {{-1, -1}, {0, -1}, {1, -1}, {-1, 0}, {1, 0}, {-1, 1}, {0, 1}, {1, 1}};

    private final Heights heights;
    /** Für Kartenbilder liegen die Höhen als Feld vor: direkt gelesen, ohne Umweg (millionenfacher Zugriff je Kachel). */
    private final short[] grid;
    private final int side, margin;
    /** Höchster Wert im Feld: weiter weg kann nichts mehr Schatten werfen, was darunter bleibt. */
    private final int highest;
    /** Versatz der Schattenproben je Schritt, für die Lagen 0,25, 0,5 und 0,75 im Block. */
    private final int[][] stepX, stepZ;
    /** Feldabstände der acht Vergleichspunkte und der acht direkten Nachbarn. */
    private final int[] ring = new int[8], around = new int[8];
    private final int reach;
    private final float rise, darkest;
    private int h0, west, east, north, south;
    private float base = 1, s00, s10, s01, s11;
    /** Grundhelligkeit an den vier Ecken des Blocks: dazwischen verläuft sie weich. */
    private float c00 = 1, c10 = 1, c01 = 1, c11 = 1;
    private boolean water, even = true;
    /** Gemerktes Gelände je Feld ({@code NaN}: noch nicht gerechnet), nur über einem Höhenfeld. */
    private float[] ringKept, tightKept;
    /** Das Gelände der neun Blöcke um den eingestellten: Höhenunterschied, Umgebung, Enge. */
    private final int[] step9 = new int[9];
    private final int[] ringSeen = new int[8];
    private final float[] ring9 = new float[9], tight9 = new float[9];

    /** {@code strength} und {@code length}: die Schatten-Regler (Prozent, wie bei {@link ImageRenderer.Request}). */
    public Light(Heights heights, int strength, int length) {
        this(heights, null, 0, 0, strength, length, currentSun);
    }

    /** Mit fester Sonnenstufe, etwa für ein großes Bild, das sich nicht mittendrin ändern darf. */
    public Light(Heights heights, int strength, int length, int sun) {
        this(heights, null, 0, 0, strength, length, sun);
    }

    /**
     * Über einem Höhenfeld der Breite {@code side}; die Blockstelle 0/0 liegt {@code margin} Felder innen. Außerhalb ist
     * alles unbekannt.
     */
    public Light(short[] grid, int side, int margin, int strength, int length) {
        this(null, grid, side, margin, strength, length, currentSun);
    }

    private Light(Heights heights, short[] grid, int side, int margin, int strength, int length, int sun) {
        this.heights = heights;
        this.grid = grid;
        this.side = side;
        this.margin = margin;
        int top = grid == null ? Integer.MAX_VALUE / 2 : Short.MIN_VALUE;
        if (grid != null) for (short h : grid) if (h > top) top = h;
        this.highest = top;
        this.reach = reach(length);
        float[] from = SUNS[sun >= 0 && sun < SUNS.length ? sun : SUN_FIXED];
        this.rise = 70f / Math.max(10, length) * from[2]; // Höhengewinn je Block Abstand; 100 % entspricht etwa 45 Grad
        this.darkest = 0.65f * Math.max(0, Math.min(100, strength)) / 100f;
        for (int k = 0; k < 8; k++) {
            around[k] = AROUND[k][1] * side + AROUND[k][0];
            ring[k] = around[k] * RING;
        }
        stepX = new int[3][reach + 1];
        stepZ = new int[3][reach + 1];
        for (int at = 0; at < 3; at++) {
            for (int t = 1; t <= reach; t++) {
                stepX[at][t] = (int) Math.floor(0.25f * (at + 1) - from[0] * t);
                stepZ[at][t] = (int) Math.floor(0.25f * (at + 1) - from[1] * t);
            }
        }
    }

    public static int reach(int length) {
        return Math.max(3, Math.min(MAX_REACH, Math.round(20f * length / 100f)));
    }

    /** Wie viele Blöcke über den eigenen Rand hinaus die Höhen gebraucht werden. */
    public static int margin(int length) {
        return Math.max(RING, reach(length)) + 1;
    }

    /**
     * Stellt auf den Block ein. {@code top}: Höhe der Säule; {@code water}: oben liegt Wasser (eben, nur Schlagschatten).
     * {@code soft}: vier Schattenproben für weiche Ränder, sonst eine (bei einem Bildpunkt je Block).
     */
    public void at(int x, int z, int top, boolean water, boolean soft) {
        this.h0 = top;
        this.water = water;
        west = known(x - 1, z);
        east = known(x + 1, z);
        north = known(x, z - 1);
        south = known(x, z + 1);
        base = 1;
        if (!water) {
            // Stufe nach Nordwesten: höher als die Nachbarn = heller.
            base += clamp((h0 - west + h0 - north) * 0.045f, -0.2f, 0.2f);
            if (soft) {
                keep(x, z, h0, 4);
                base = (base + ring9[4]) * tight9[4];
                corners(x, z);
            } else {
                base = (base + surround(x, z, h0)) * tight(x, z, h0);
            }
        }
        if (darkest <= 0) {
            s00 = s10 = s01 = s11 = 0;
        } else if (soft) {
            s00 = cast(x, z, 0, 0);
            s10 = cast(x, z, 2, 0);
            s01 = cast(x, z, 0, 2);
            s11 = cast(x, z, 2, 2);
        } else {
            s00 = s10 = s01 = s11 = cast(x, z, 1, 1);
        }
    }

    /**
     * Gelände ringsum: Gruben und Höhlenböden dunkler, Kuppen und Baumkronen heller. Abgedunkelt wird nur, was von mehreren
     * Seiten umschlossen ist: die drei höchsten Vergleichspunkte zählen nicht, sonst liegt um jede Plattform ein breiter Saum.
     */
    private float surround(int x, int z, int h) {
        int gx = x + margin, gz = z + margin;
        boolean inside = grid != null && gx >= RING && gz >= RING && gx < side - RING && gz < side - RING;
        int sum = 0;
        if (inside) { // der Regelfall im Kartenbild: alle Stellen liegen im Feld
            int i = gz * side + gx;
            for (int k = 0; k < 8; k++) {
                int far = grid[i + ring[k]];
                if (far == Short.MIN_VALUE) far = h;
                ringSeen[k] = far;
                sum += far;
            }
        } else {
            for (int k = 0; k < 8; k++) {
                int far = height(x + AROUND[k][0] * RING, z + AROUND[k][1] * RING);
                if (far == Short.MIN_VALUE) far = h;
                ringSeen[k] = far;
                sum += far;
            }
        }
        float above = h - sum / 8f;
        if (above >= 0) return Math.min(0.12f, above * 0.035f);
        int first = 0, second = 0, third = 0;
        for (int far : ringSeen) {
            int over = far - h;
            if (over > first) { third = second; second = first; first = over; }
            else if (over > second) { third = second; second = over; }
            else if (over > third) third = over;
        }
        float enclosed = h - (sum - first - second - third) / 8f;
        return clamp(enclosed * 0.05f, -0.22f, 0);
    }

    /** Enge: höhere direkte Nachbarn nehmen Himmelslicht (Faktor 0,65 bis 1). */
    private float tight(int x, int z, int h) {
        int gx = x + margin, gz = z + margin;
        boolean inside = grid != null && gx >= 1 && gz >= 1 && gx < side - 1 && gz < side - 1;
        int tight = 0;
        if (inside) {
            int i = gz * side + gx;
            for (int k = 0; k < 8; k++) {
                int near = grid[i + around[k]];
                if (near > h) tight += Math.min(4, near - h);
            }
        } else {
            for (int k = 0; k < 8; k++) {
                int near = height(x + AROUND[k][0], z + AROUND[k][1]);
                if (near > h) tight += Math.min(4, near - h);
            }
        }
        return 1 - 0.35f * tight / 32f;
    }

    /**
     * Grundhelligkeit an den Blockecken aus den jeweils vier angrenzenden Säulen: Nachbarblöcke teilen sich ihre Ecken,
     * an Hängen gibt es darum keine harten Kästchen. Säulen, die mehr als zwei Blöcke höher oder tiefer liegen, sind eine
     * Wand oder ein Abgrund und zählen wie der Block selbst.
     */
    private void corners(int x, int z) {
        float surround = ring9[4], tight = tight9[4];
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) {
                    step9[4] = 0;
                    continue;
                }
                int n = (dz + 1) * 3 + dx + 1;
                int h = height(x + dx, z + dz);
                int d = h == Short.MIN_VALUE ? 0 : h - h0;
                if (d == 0 && h != h0 || Math.abs(d) > 2) {
                    step9[n] = 0;
                    ring9[n] = surround;
                    tight9[n] = tight;
                } else {
                    step9[n] = d;
                    keep(x + dx, z + dz, h, n);
                }
            }
        }
        c00 = corner(0, 1, 3, 4);
        c10 = corner(1, 2, 4, 5);
        c01 = corner(3, 4, 6, 7);
        c11 = corner(4, 5, 7, 8);
        even = c00 == c10 && c00 == c01 && c00 == c11; // ebener Boden: nichts zu verlaufen
    }

    /** Vier Säulen um eine Ecke: Nordwest, Nordost, Südwest, Südost. */
    private float corner(int nw, int ne, int sw, int se) {
        float slope = clamp((step9[se] - step9[nw]) * 0.045f, -0.2f, 0.2f);
        float surround = (ring9[nw] + ring9[ne] + ring9[sw] + ring9[se]) / 4;
        float tight = (tight9[nw] + tight9[ne] + tight9[sw] + tight9[se]) / 4;
        return (1 + slope + surround) * tight;
    }

    /** Umgebung und Enge eines Nachbarblocks; über einem Höhenfeld nur einmal gerechnet. */
    private void keep(int x, int z, int h, int n) {
        int gx = x + margin, gz = z + margin;
        if (grid == null || gx < 0 || gz < 0 || gx >= side || gz >= side || grid[gz * side + gx] != h) {
            ring9[n] = surround(x, z, h);
            tight9[n] = tight(x, z, h);
            return;
        }
        if (ringKept == null) {
            ringKept = new float[side * side];
            tightKept = new float[side * side];
            java.util.Arrays.fill(ringKept, Float.NaN);
        }
        int i = gz * side + gx;
        if (Float.isNaN(ringKept[i])) {
            ringKept[i] = surround(x, z, h);
            tightKept[i] = tight(x, z, h);
        }
        ring9[n] = ringKept[i];
        tight9[n] = tightKept[i];
    }

    /**
     * Helligkeit am Punkt {@code u, v} (0 bis 1) des Blocks, ohne Schlagschatten. {@code rim}: Breite der Kantenstriche in
     * Blöcken, {@code 0}: keine Kanten (bei einem Bildpunkt je Block).
     */
    public float light(float u, float v, float rim) {
        if (water || rim <= 0) return base;
        float f = c00;
        if (!even) {
            float top = c00 + (c10 - c00) * u, bottom = c01 + (c11 - c01) * u;
            f = top + (bottom - top) * v;
        }
        // Weicher Kontaktschatten am Fuß höherer Nachbarn, im Westen und Norden stärker (Sonnenseite).
        // Erst ab zwei Blöcken: einzelne Stufen am Hang verlaufen weich.
        if (west > h0 + 1) f *= 1 - 0.30f * step(west) * square(1 - u / 0.6f);
        if (north > h0 + 1) f *= 1 - 0.30f * step(north) * square(1 - v / 0.6f);
        if (east > h0 + 1) f *= 1 - 0.18f * step(east) * square(1 - (1 - u) / 0.45f);
        if (south > h0 + 1) f *= 1 - 0.18f * step(south) * square(1 - (1 - v) / 0.45f);
        // Kanten erhöhter Blöcke: zur Sonne hell, abgewandt dunkel. So setzen sich Dächer und Baumkronen ab.
        if (h0 > west + 1 && u < rim || h0 > north + 1 && v < rim) f *= 1.14f;
        if (h0 > east + 1 && u > 1 - rim || h0 > south + 1 && v > 1 - rim) f *= 0.82f;
        return f;
    }

    /** Wie stark der Schlagschatten am Punkt {@code u, v} abdunkelt (0 = gar nicht). */
    public float shade(float u, float v) {
        float a = clamp((u - 0.25f) * 2, 0, 1), b = clamp((v - 0.25f) * 2, 0, 1);
        float top = s00 + (s10 - s00) * a, bottom = s01 + (s11 - s01) * a;
        return (top + (bottom - top) * b) * darkest * (water ? 0.6f : 1);
    }

    /** Die Anteile für Rot, Grün und Blau: Licht leicht warm, Schatten leicht bläulich. */
    public static float red(float light, float shade) { return (light + Math.max(0, light - 1) * 0.15f) * (1 - shade * 1.12f); }

    public static float green(float light, float shade) { return light * (1 - shade); }

    public static float blue(float light, float shade) { return (light - Math.max(0, light - 1) * 0.25f) * (1 - shade * 0.72f); }

    /** {@code u, v}: Lage der Probe im Block als Nummer (0, 1, 2 für 0,25, 0,5, 0,75). */
    private float cast(int x, int z, int u, int v) {
        float most = 0;
        for (int t = 1; t <= reach; t++) {
            float fade = 1 - 0.45f * t / reach, floor = h0 + t * rise;
            // Weiter draußen ist nichts Stärkeres mehr möglich.
            if (most >= fade || floor - 0.25f >= highest) break;
            int h = height(x + stepX[u][t], z + stepZ[v][t]);
            if (h == Short.MIN_VALUE) continue;
            float over = h - floor;
            if (over > 0) most = Math.max(most, Math.min(1, over + 0.25f) * fade);
        }
        return most;
    }

    private int height(int x, int z) {
        if (grid == null) return heights.at(x, z);
        int gx = x + margin, gz = z + margin;
        return gx < 0 || gz < 0 || gx >= side || gz >= side ? Short.MIN_VALUE : grid[gz * side + gx];
    }

    private int known(int x, int z) {
        int h = height(x, z);
        return h == Short.MIN_VALUE ? h0 : h;
    }

    private float step(int neighbour) { return Math.min(3, neighbour - h0) / 3f; }

    private static float square(float v) { return v <= 0 ? 0 : v * v; }

    private static float clamp(float v, float low, float high) { return v < low ? low : Math.min(high, v); }
}
