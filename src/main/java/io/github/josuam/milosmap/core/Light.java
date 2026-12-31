package io.github.josuam.milosmap.core;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Die Beleuchtung der Karte, allein aus den Höhen der Säulen. Drei Dinge, die sich nicht überlagern sollen:
 * <ol>
 * <li><b>Gelände</b> ({@link Field}): das Relief aus einem geglätteten Gelände ohne Bäume und Kleinkram, beleuchtet von
 * Nordwesten wie auf einer Landkarte. Hänge bekommen so eine ruhige Fläche statt eines Strichs je Stufe.</li>
 * <li><b>Umgebung</b>: was tiefer liegt als ringsum, wird etwas dunkler, was herausragt, etwas heller.</li>
 * <li><b>Schlagschatten</b> der Sonne, in wenigen Stufen nach der Tageszeit ({@link #sun}).</li>
 * </ol>
 * Weit herausgezoomt ist das eine Landkarte mit Relief. Nah herangezoomt ({@link #detail}) sind wie im Spiel alle Oberseiten
 * gleich hell; die Tiefe kommt dort aus den Ecken neben höheren Blöcken und den sichtbaren Blockseiten ({@link Relief3d}).
 * Alle Zahlen stehen hier, damit die Webkarte dasselbe rechnen kann ({@code s26map/licht.js} im Webseiten-Repo;
 * Beschreibung: {@code docs/insel-minecraft-karte.md}, „Beleuchtung“).
 * Ein Objekt rechnet immer nur für einen Faden: {@link #at} stellt es auf einen Block, dann liefern {@link #light} und
 * {@link #shade} die Werte für jeden Punkt darin.
 */
public final class Light {
    /** Höhe an einer Blockstelle; {@code Short.MIN_VALUE}: unbekannt. */
    public interface Heights {
        int at(int x, int z);
    }

    /** Steigt, wenn sich die Rechnung ändert: abgelegte Bilder werden dann neu gezeichnet. */
    public static final int LOOK = 3;
    /** So weit schaut das Gelände um einen Block (Glätten, Öffnen, Umgebung). */
    public static final int FIELD = 11;
    /** Weitester Schlagschatten in Blöcken. */
    public static final int MAX_REACH = 48;
    /** Sonnenstufen: fest (Nacht, abgeschaltet, ohne Himmel), Morgen, Mittag, Abend. */
    public static final int SUN_FIXED = 0, SUN_MORNING = 1, SUN_NOON = 2, SUN_EVENING = 3;
    /** Richtung, in die das Licht läuft (x, z), und wie steil die Sonne dabei steht. */
    private static final float[][] SUNS = {{0.8f, 0.6f, 1}, {-0.8f, 0.6f, 0.75f}, {0.45f, 0.89f, 1.8f}, {0.95f, 0.31f, 0.75f}};
    private static volatile int currentSun = SUN_FIXED;

    // ----- Die Zahlen der Optik -----
    /** Bäume und Schmaleres zählen nicht zum Gelände: so viele Blöcke breit darf etwas sein, um herauszufallen (2·r+1). */
    static final int OPEN = 3;
    /** Mehr Höhenunterschied zwischen zwei Nachbarn zählt für das Relief nicht: das ist eine Wand, kein Hang. */
    static final float STEP = 2;
    /** Licht des Reliefs: Anteil von Westen und Norden, und wie hoch es steht. */
    static final float SUN_SIDE = 0.5f, SUN_UP = 0.70711f;
    /** Wie stark Hänge zum Licht heller und abgewandte dunkler werden, und die Grenzen. */
    static final float HILL_UP = 0.42f, HILL_DOWN = 0.85f, HILL_MIN = 0.60f, HILL_MAX = 1.16f;
    /** Umgebung: je Block unter bzw. über dem Mittel ringsum. */
    static final float PIT = 0.035f, PIT_MOST = 0.14f, KNOLL = 0.018f, KNOLL_MOST = 0.07f;
    /** Am Fuß höherer Nachbarn (ab zwei Blöcken), zur Sonne und abgewandt. */
    static final float FOOT_SUN = 0.16f, FOOT_AWAY = 0.08f;
    /** Kanten erhöhter Blöcke: zur Sonne hell, abgewandt dunkel. */
    static final float RIM_SUN = 1.10f, RIM_AWAY = 0.86f;
    /** Ab 3 Bildpunkten je Block: Kante an jeder Stufe (oben zur Sonne hell, abgewandt dunkel) und ein Strich am Fuß. */
    static final float LEDGE_SUN = 1.22f, LEDGE_AWAY = 0.78f, LEDGE_FOOT = 0.84f;
    /** Schlagschatten wirft erst, was so viele Blöcke über die Sonnenlinie ragt: einzelne Stufen am Hang werfen keinen. */
    static final float CAST_FROM = 0.75f;
    /** Ganz nah: so viel vom Relief entfällt, so viel vom Schlagschatten, und wie stark die Ecken wie im Spiel abdunkeln. */
    static final float NEAR_RELIEF = 0.85f, NEAR_SHADE = 0.35f, NEAR_CORNER = 0.8f;
    /** Ein Block neben einer Ecke lässt so viel Licht durch (wie die weiche Beleuchtung des Spiels). */
    static final float COVERED = 0.2f;

    /** Wie nah die Ansicht ist (0 Landkarte bis 1 wie im Spiel), nach Bildpunkten je Block. */
    public static float near(int px) { return px >= 16 ? 1 : px >= 8 ? 0.7f : px >= 4 ? 0.3f : 0; }

    /** Die Stufe, mit der neue Beleuchtungen rechnen. */
    public static int sun() { return currentSun; }

    public static void sun(int step) { currentSun = step >= 0 && step < SUNS.length ? step : SUN_FIXED; }

    /** Die Stufe zur Tageszeit der Welt (Takt 0 ist 6 Uhr). */
    public static int sunStep(long ticks) {
        long t = Math.floorMod(ticks, 24000L);
        if (t >= 23000 || t < 3500) return SUN_MORNING;
        if (t < 8500) return SUN_NOON;
        return t < 13000 ? SUN_EVENING : SUN_FIXED;
    }

    /**
     * Das Gelände über einem Höhenfeld: je Feld die Grundhelligkeit (Relief mal Umgebung). {@code NaN}: unbekannt.
     * Unbekannte Stellen werden in jedem Schritt einfach ausgelassen, darum hängt ein Wert nur von seiner Nachbarschaft ab
     * und nicht davon, wie groß das Feld ist: Nachbarstücke passen aneinander.
     */
    static final class Field {
        final float[] heights, base;
        final int wide, high;

        /** {@code cell}: Blöcke je Feld (1 in voller Auflösung); die Höhen sind dann schon gedämpft. */
        Field(float[] heights, int wide, int high, int cell) {
            this.heights = heights;
            this.wide = wide;
            this.high = high;
            int open = cell <= 1 ? OPEN : cell == 2 ? 1 : 0;
            Work work = Work.of(wide, high);
            Filter filter = work.filter;
            float[] spare = work.spare, ground = heights;
            if (open > 0) {
                ground = work.ground;
                filter.extreme(heights, spare, open, true, true);
                filter.extreme(spare, ground, open, false, true);
                filter.extreme(ground, spare, open, true, false);
                filter.extreme(spare, ground, open, false, false);
            }
            // Neigung nach Osten und Süden, je Schritt begrenzt (eine Wand ist kein Hang), dann geglättet.
            float[] east = work.east, south = work.south;
            for (int z = 0; z < high; z++) {
                for (int x = 0; x < wide; x++) {
                    int i = z * wide + x;
                    if (Float.isNaN(ground[i])) { east[i] = south[i] = Float.NaN; continue; }
                    east[i] = (rise(ground, i, x > 0 ? i - 1 : -1) - rise(ground, i, x < wide - 1 ? i + 1 : -1)) / 2;
                    south[i] = (rise(ground, i, z > 0 ? i - wide : -1) - rise(ground, i, z < high - 1 ? i + wide : -1)) / 2;
                }
            }
            for (float[] slope : new float[][] {east, south}) {
                filter.blur(slope, spare, 1, true);
                filter.blur(spare, slope, 1, false);
            }
            float[] around = work.around;
            filter.blur(heights, spare, 2, true);
            filter.blur(spare, around, 2, false);
            filter.blur(around, spare, 2, true);
            filter.blur(spare, around, 2, false);
            base = new float[heights.length];
            for (int z = 0; z < high; z++) {
                for (int x = 0; x < wide; x++) {
                    int i = z * wide + x;
                    float h = heights[i];
                    if (Float.isNaN(h)) { base[i] = 1; continue; }
                    float gx = east[i], gz = south[i];
                    float hill = (SUN_SIDE * (gx + gz) + SUN_UP) / (float) Math.sqrt(gx * gx + gz * gz + 1) / SUN_UP - 1;
                    float relief = clamp(1 + hill * (hill > 0 ? HILL_UP : HILL_DOWN), HILL_MIN, HILL_MAX);
                    float over = h - around[i];
                    float nearby = over >= 0 ? Math.min(KNOLL_MOST, over * KNOLL) : Math.max(-PIT_MOST, over * PIT);
                    base[i] = relief * (1 + nearby);
                }
            }
        }

        /** Wie viel tiefer als {@code i} die Nachbarstelle liegt, höchstens {@link #STEP}; unbekannt zählt eben. */
        private static float rise(float[] ground, int i, int other) {
            if (other < 0 || Float.isNaN(ground[other])) return 0;
            return clamp(ground[i] - ground[other], -STEP, STEP);
        }
    }

    /** Arbeitsfelder für ein {@link Field}: jedes wird ganz überschrieben, bevor es gelesen wird. Je Rechenfaden bleiben die letzten liegen. */
    private static final class Work {
        /** Größere Felder (ganze Kacheln) sind selten und würden je Faden mehrere MB festhalten. */
        private static final int KEPT_MOST = 1 << 16;
        private static final ThreadLocal<Work> KEPT = new ThreadLocal<>();

        final Filter filter;
        final float[] spare, ground, east, south, around;

        private Work(int wide, int high) {
            filter = new Filter(wide, high);
            int n = wide * high;
            spare = new float[n];
            ground = new float[n];
            east = new float[n];
            south = new float[n];
            around = new float[n];
        }

        static Work of(int wide, int high) {
            Work work = KEPT.get();
            if (work != null && work.filter.wide == wide && work.filter.high == high) return work;
            work = new Work(wide, high);
            if (wide * high <= KEPT_MOST) KEPT.set(work);
            return work;
        }
    }

    /**
     * Glätten und kleinster/größter Wert über einem Höhenfeld. Beide gehen je Abstand einmal durch ganze Zeilen statt je Feld
     * durch seine Nachbarn: So liest der Prozessor der Reihe nach und rechnet mehrere Felder auf einmal. Die Reihenfolge der
     * Summanden bleibt, damit jede Rundung dieselbe ist. Unbekanntes ({@code NaN}) bleibt unbekannt und zählt nirgends mit.
     */
    private static final class Filter {
        private final int wide, high;
        /** Arbeitsfelder: die Werte ohne Lücken, wo überhaupt einer steht, und das Gewicht der Summe. */
        private final float[] known, counts, weights;

        Filter(int wide, int high) {
            this.wide = wide;
            this.high = high;
            known = new float[wide * high];
            counts = new float[known.length];
            weights = new float[known.length];
        }

        /** Kleinster oder größter Wert im Umkreis {@code r} längs einer Achse. */
        void extreme(float[] from, float[] to, int r, boolean least, boolean along) {
            float none = least ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY;
            for (int i = 0; i < known.length; i++) known[i] = Float.isNaN(from[i]) ? none : from[i];
            System.arraycopy(known, 0, to, 0, to.length);
            for (int d = -r; d <= r; d++) {
                if (d == 0) continue;
                int offset = along ? d : d * wide;
                for (int z = firstRow(d, along), end = endRow(d, along); z < end; z++) {
                    int first = z * wide + first(d, along), last = z * wide + end(d, along);
                    if (least) lower(to, known, first, last, offset);
                    else raise(to, known, first, last, offset);
                }
            }
            keepGaps(from, to);
        }

        /** Mittel im Umkreis {@code r} längs einer Achse, zur Mitte hin stärker gewichtet. */
        void blur(float[] from, float[] to, int r, boolean along) {
            for (int i = 0; i < known.length; i++) {
                boolean gap = Float.isNaN(from[i]);
                known[i] = gap ? 0 : from[i];
                counts[i] = gap ? 0 : 1;
            }
            Arrays.fill(to, 0);
            Arrays.fill(weights, 0);
            for (int d = -r; d <= r; d++) {
                int weight = r + 1 - Math.abs(d), offset = along ? d : d * wide;
                for (int z = firstRow(d, along), end = endRow(d, along); z < end; z++) {
                    int first = z * wide + first(d, along), last = z * wide + end(d, along);
                    add(to, known, first, last, offset, weight);
                    add(weights, counts, first, last, offset, weight);
                }
            }
            for (int i = 0; i < to.length; i++) to[i] /= weights[i];
            keepGaps(from, to);
        }

        // Der Bereich, in dem der Nachbar im Abstand d noch im Feld liegt.
        private int first(int d, boolean along) { return along ? Math.max(0, -d) : 0; }
        private int end(int d, boolean along) { return along ? Math.min(wide, wide - d) : wide; }
        private int firstRow(int d, boolean along) { return along ? 0 : Math.max(0, -d); }
        private int endRow(int d, boolean along) { return along ? high : Math.min(high, high - d); }

        // Die innersten Schleifen einzeln: so kurz übersetzt Java sie in Befehle für mehrere Werte zugleich.
        private static void lower(float[] to, float[] from, int first, int last, int offset) {
            for (int i = first; i < last; i++) to[i] = Math.min(to[i], from[i + offset]);
        }

        private static void raise(float[] to, float[] from, int first, int last, int offset) {
            for (int i = first; i < last; i++) to[i] = Math.max(to[i], from[i + offset]);
        }

        private static void add(float[] to, float[] from, int first, int last, int offset, float weight) {
            for (int i = first; i < last; i++) to[i] += from[i + offset] * weight;
        }

        private static void keepGaps(float[] from, float[] to) {
            for (int i = 0; i < to.length; i++) if (Float.isNaN(from[i])) to[i] = Float.NaN;
        }
    }

    private static final int[][] AROUND = {{-1, -1}, {0, -1}, {1, -1}, {-1, 0}, {1, 0}, {-1, 1}, {0, 1}, {1, 1}};
    /** Seitenlänge der Fenster, in denen ohne Höhenfeld gerechnet wird (großes Bild). */
    private static final int WINDOW = 32;

    private final Heights source;
    private final int strength, length, sunStep;
    /** Ohne Höhenfeld: je Fenster eine eigene Beleuchtung über dessen Höhen, die zuletzt genutzten bleiben. */
    private final Map<Long, Light> windows;
    private Light window;

    private final Field field;
    private final int side, margin;
    /** Je Kästchen von TOPS Feldern der höchste Wert, den eine Schattenprobe von dort erreicht: was darüber liegt, bleibt hell. */
    private final float[] highest;
    private static final int TOPS = 16;
    /** Der Wert aus {@link #highest} für den eingestellten Block. */
    private float top;
    /** Versatz der Schattenproben je Schritt, für die Lagen 0,25, 0,5 und 0,75 im Block. */
    private final int[][] stepX, stepZ;
    private final int reach;
    private final float rise, darkest;
    private float h0, west, east, north, south;
    private float base = 1, s00, s10, s01, s11;
    /** Grundhelligkeit an den vier Ecken des Blocks: dazwischen verläuft sie weich. */
    private float c00 = 1, c10 = 1, c01 = 1, c11 = 1;
    private boolean water, even = true;
    private final float[] base9 = new float[9];
    private float near;
    /** Licht an den vier Ecken neben höheren Blöcken, und die Breite der Seiten, die im Norden und Westen in den Block ragen. */
    private float a00 = 1, a10 = 1, a01 = 1, a11 = 1;
    private boolean corner;
    /** Bis 2 Bildpunkte je Block ohne weiche Übergänge: herausgezoomt sah das Relief sonst milchig aus. */
    private boolean hard;
    /** Ab 3 Bildpunkten je Block zeigt jede Stufe eine Kante; {@code ledged}: Der eingestellte Block grenzt an eine. */
    private boolean ledges, ledged;

    public Light pixels(int px) {
        hard = px <= 2;
        ledges = px > 2;
        return this;
    }

    /** Stellt die Ansicht auf so viele Bildpunkte je Block ein ({@link #near}). Ohne Aufruf gilt die Landkarte. */
    public Light detail(int px) {
        near = near(px);
        return pixels(px);
    }

    /** {@code strength} und {@code length}: die Schatten-Regler (Prozent, wie bei {@link ImageRenderer.Request}). */
    public Light(Heights heights, int strength, int length) {
        this(heights, strength, length, currentSun);
    }

    /** Mit fester Sonnenstufe, etwa für ein großes Bild, das sich nicht mittendrin ändern darf. */
    public Light(Heights heights, int strength, int length, int sun) {
        this(heights, null, 0, 0, 1, strength, length, sun);
    }

    /**
     * Über einem Höhenfeld der Breite {@code side}; die Blockstelle 0/0 liegt {@code margin} Felder innen. Außerhalb ist
     * alles unbekannt.
     */
    public Light(short[] grid, int side, int margin, int strength, int length) {
        this(null, floats(grid), side, margin, 1, strength, length, currentSun);
    }

    /** Wie oben mit fester Sonnenstufe (für den Abgleich mit der Webseite). */
    Light(short[] grid, int side, int margin, int strength, int length, int sun) {
        this(null, floats(grid), side, margin, 1, strength, length, sun);
    }

    /** Über einem vergröberten Feld ({@code cell} Blöcke je Feld, Höhen schon gedämpft; {@code NaN}: unbekannt). */
    public Light(float[] grid, int side, int margin, int cell, int strength, int length) {
        this(null, grid, side, margin, cell, strength, length, currentSun);
    }

    private Light(Heights heights, float[] grid, int side, int margin, int cell, int strength, int length, int sun) {
        this.source = heights;
        this.strength = strength;
        this.length = length;
        this.sunStep = sun;
        this.side = side;
        this.margin = margin;
        this.reach = reach(length);
        float[] from = SUNS[sun >= 0 && sun < SUNS.length ? sun : SUN_FIXED];
        this.rise = 70f / Math.max(10, length) * from[2]; // Höhengewinn je Block Abstand; 100 % entspricht etwa 45 Grad
        this.darkest = 0.65f * Math.max(0, Math.min(100, strength)) / 100f;
        if (grid == null) {
            field = null;
            highest = null;
            stepX = stepZ = null;
            windows = new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, Light> eldest) { return size() > 96; }
            };
            return;
        }
        windows = null;
        field = new Field(grid, side, grid.length / side, cell);
        this.highest = tops(from);
        stepX = new int[3][reach + 1];
        stepZ = new int[3][reach + 1];
        for (int at = 0; at < 3; at++) {
            for (int t = 1; t <= reach; t++) {
                stepX[at][t] = (int) Math.floor(0.25f * (at + 1) - from[0] * t);
                stepZ[at][t] = (int) Math.floor(0.25f * (at + 1) - from[1] * t);
            }
        }
    }

    /** Die Proben laufen dem Licht {@code from} entgegen, darum zählen nur die Kästchen auf dieser Seite. */
    private float[] tops(float[] from) {
        int across = (side + TOPS - 1) / TOPS, down = (field.high + TOPS - 1) / TOPS, far = (reach + TOPS) / TOPS;
        float[] own = new float[across * down], out = new float[own.length];
        Arrays.fill(own, Float.NEGATIVE_INFINITY);
        for (int z = 0; z < field.high; z++) {
            for (int x = 0; x < side; x++) {
                float h = field.heights[z * side + x];
                int cell = z / TOPS * across + x / TOPS;
                if (h > own[cell]) own[cell] = h;
            }
        }
        for (int z = 0; z < down; z++) {
            for (int x = 0; x < across; x++) {
                float most = Float.NEGATIVE_INFINITY;
                for (int cz = from[1] > 0 ? Math.max(0, z - far) : z; cz <= (from[1] > 0 ? z : Math.min(down - 1, z + far)); cz++) {
                    for (int cx = from[0] > 0 ? Math.max(0, x - far) : x; cx <= (from[0] > 0 ? x : Math.min(across - 1, x + far)); cx++) {
                        most = Math.max(most, own[cz * across + cx]);
                    }
                }
                out[z * across + x] = most;
            }
        }
        return out;
    }

    private static float[] floats(short[] grid) {
        float[] out = new float[grid.length];
        for (int i = 0; i < grid.length; i++) out[i] = grid[i] == Short.MIN_VALUE ? Float.NaN : grid[i];
        return out;
    }

    public static int reach(int length) {
        return Math.max(3, Math.min(MAX_REACH, Math.round(20f * length / 100f)));
    }

    /** Wie viele Blöcke über den eigenen Rand hinaus die Höhen gebraucht werden. */
    public static int margin(int length) {
        return Math.max(FIELD, reach(length)) + 1;
    }

    /**
     * Stellt auf den Block ein. {@code top}: Höhe der Säule; {@code water}: oben liegt Wasser (eben, nur Schlagschatten).
     * {@code soft}: vier Schattenproben für weiche Ränder, sonst eine (bei einem Bildpunkt je Block).
     */
    public void at(int x, int z, float top, boolean water, boolean soft) {
        if (field == null) {
            window = windowFor(x, z);
            window.at(x - Math.floorDiv(x, WINDOW) * WINDOW, z - Math.floorDiv(z, WINDOW) * WINDOW, top, water, soft);
            return;
        }
        this.h0 = top;
        this.water = water;
        this.top = highest[(z + margin) / TOPS * ((side + TOPS - 1) / TOPS) + (x + margin) / TOPS];
        west = known(x - 1, z);
        east = known(x + 1, z);
        north = known(x, z - 1);
        south = known(x, z + 1);
        ledged = ledges && (west != h0 || east != h0 || north != h0 || south != h0);
        base = 1;
        even = true;
        corner = false;
        if (!water) {
            base = baseAt(x, z, 1);
            if (soft && !hard) corners(x, z);
            if (soft && near > 0) covered(x, z);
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

    private Light windowFor(int x, int z) {
        int wx = Math.floorDiv(x, WINDOW), wz = Math.floorDiv(z, WINDOW);
        long key = ((long) wx << 32) ^ (wz & 0xFFFFFFFFL);
        Light found = windows.get(key);
        if (found != null) return found;
        int m = margin(length), wide = WINDOW + 2 * m;
        float[] grid = new float[wide * wide];
        for (int gz = 0; gz < wide; gz++) {
            for (int gx = 0; gx < wide; gx++) {
                int h = source.at(wx * WINDOW - m + gx, wz * WINDOW - m + gz);
                grid[gz * wide + gx] = h == Short.MIN_VALUE ? Float.NaN : h;
            }
        }
        found = new Light(null, grid, wide, m, 1, strength, length, sunStep);
        found.near = near;
        found.hard = hard;
        found.ledges = ledges;
        windows.put(key, found);
        return found;
    }

    private float baseAt(int x, int z, float missing) {
        int gx = x + margin, gz = z + margin;
        return gx < 0 || gz < 0 || gx >= side || gz >= field.high ? missing : 1 + (field.base[gz * side + gx] - 1) * (1 - NEAR_RELIEF * near);
    }

    /** Weiche Ecken wie im Spiel: Neben höheren Blöcken fällt weniger Licht auf die Ecke, gleich wie hoch sie sind. */
    private void covered(int x, int z) {
        boolean n = north > h0, s = south > h0, w = west > h0, e = east > h0;
        boolean nw = above(x - 1, z - 1), ne = above(x + 1, z - 1), sw = above(x - 1, z + 1), se = above(x + 1, z + 1);
        corner = n || s || w || e || nw || ne || sw || se;
        if (!corner) return;
        a00 = open(n, w, nw);
        a10 = open(n, e, ne);
        a01 = open(s, w, sw);
        a11 = open(s, e, se);
    }

    private boolean above(int x, int z) { return height(x, z) > h0; }

    private static float open(boolean one, boolean two, boolean between) {
        return (1 + (one ? COVERED : 1) + (two ? COVERED : 1) + (between || one && two ? COVERED : 1)) / 4;
    }

    /**
     * Grundhelligkeit an den Blockecken aus den jeweils vier angrenzenden Säulen: Nachbarblöcke teilen sich ihre Ecken,
     * an Hängen gibt es darum keine harten Kästchen. Säulen, die mehr als zwei Blöcke höher oder tiefer liegen, sind eine
     * Wand oder ein Abgrund und zählen wie der Block selbst.
     */
    private void corners(int x, int z) {
        boolean any = false;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int n = (dz + 1) * 3 + dx + 1;
                float h = dx == 0 && dz == 0 ? h0 : height(x + dx, z + dz);
                boolean other = Float.isNaN(h) || Math.abs(h - h0) > 2;
                base9[n] = other ? base : baseAt(x + dx, z + dz, base);
                if (base9[n] != base) any = true;
            }
        }
        even = !any;
        if (even) {
            c00 = c10 = c01 = c11 = base;
            return;
        }
        c00 = (base9[0] + base9[1] + base9[3] + base9[4]) / 4;
        c10 = (base9[1] + base9[2] + base9[4] + base9[5]) / 4;
        c01 = (base9[3] + base9[4] + base9[6] + base9[7]) / 4;
        c11 = (base9[4] + base9[5] + base9[7] + base9[8]) / 4;
    }

    /**
     * Helligkeit am Punkt {@code u, v} (0 bis 1) des Blocks, ohne Schlagschatten. {@code rim}: Breite der Kantenstriche in
     * Blöcken, {@code 0}: keine Kanten (bei einem Bildpunkt je Block).
     */
    public float light(float u, float v, float rim) {
        if (window != null) return window.light(u, v, rim);
        if (water || rim <= 0) return base;
        float f = base;
        if (!even) {
            float top = c00 + (c10 - c00) * u, bottom = c01 + (c11 - c01) * u;
            f = top + (bottom - top) * v;
        }
        // Weicher Kontaktschatten am Fuß höherer Nachbarn, im Westen und Norden stärker (Sonnenseite).
        // Erst ab zwei Blöcken: einzelne Stufen am Hang verlaufen weich. Ganz nah gelten stattdessen die Ecken des Spiels.
        float far = 1 - near;
        if (far > 0) {
            if (west > h0 + 1) f *= 1 - far * FOOT_SUN * step(west) * square(1 - u / 0.6f);
            if (north > h0 + 1) f *= 1 - far * FOOT_SUN * step(north) * square(1 - v / 0.6f);
            if (east > h0 + 1) f *= 1 - far * FOOT_AWAY * step(east) * square(1 - (1 - u) / 0.45f);
            if (south > h0 + 1) f *= 1 - far * FOOT_AWAY * step(south) * square(1 - (1 - v) / 0.45f);
        }
        // Kanten an Stufen: Ab 3 Bildpunkten je Block an jeder, auch ganz nah, sonst sind Stein und andere gleichfarbige Hänge von
        // oben eine einzige Fläche. Weiter draußen nur ab zwei Blöcken (wie die vorgerenderten Bilder der Webseite).
        if (ledges) {
            if (h0 > west && u < rim || h0 > north && v < rim) f *= LEDGE_SUN;
            if (h0 > east && u > 1 - rim || h0 > south && v > 1 - rim) f *= LEDGE_AWAY;
            if (west > h0 && u < rim || north > h0 && v < rim || east > h0 && u > 1 - rim || south > h0 && v > 1 - rim) f *= LEDGE_FOOT;
        } else if (far > 0) {
            if (h0 > west + 1 && u < rim || h0 > north + 1 && v < rim) f *= 1 + far * (RIM_SUN - 1);
            if (h0 > east + 1 && u > 1 - rim || h0 > south + 1 && v > 1 - rim) f *= 1 + far * (RIM_AWAY - 1);
        }
        if (corner) {
            float top = a00 + (a10 - a00) * u, bottom = a01 + (a11 - a01) * u;
            f *= 1 - near * NEAR_CORNER * (1 - (top + (bottom - top) * v));
        }
        return f;
    }

    /** Wie stark der Schlagschatten am Punkt {@code u, v} abdunkelt (0 = gar nicht). */
    public float shade(float u, float v) {
        if (window != null) return window.shade(u, v);
        float a = clamp((u - 0.25f) * 2, 0, 1), b = clamp((v - 0.25f) * 2, 0, 1);
        float top = s00 + (s10 - s00) * a, bottom = s01 + (s11 - s01) * a;
        return (top + (bottom - top) * b) * darkest * (1 - NEAR_SHADE * near) * (water ? 0.6f : 1);
    }

    /** Je Spalte eines Blocks: Grundhelligkeit, Ecken und Schatten am oberen Rand und der Unterschied zum unteren ({@link #columns}). */
    private float[] columns = new float[0];

    /** Rechnet einmal je Block vor, was in {@link #light} und {@link #shade} nur von der Spalte abhängt, für {@code s} Bildpunkte je Zeile. */
    void columns(int s) {
        if (window != null) return;
        if (columns.length < 6 * s) columns = new float[6 * s];
        float[] c = columns;
        for (int q = 0; q < s; q++) {
            float u = (q + 0.5f) / s, a = clamp((u - 0.25f) * 2, 0, 1);
            float top = c00 + (c10 - c00) * u, bottom = c01 + (c11 - c01) * u;
            c[q] = top;
            c[s + q] = bottom - top;
            top = a00 + (a10 - a00) * u;
            bottom = a01 + (a11 - a01) * u;
            c[2 * s + q] = top;
            c[3 * s + q] = bottom - top;
            top = s00 + (s10 - s00) * a;
            bottom = s01 + (s11 - s01) * a;
            c[4 * s + q] = top;
            c[5 * s + q] = bottom - top;
        }
    }

    /**
     * {@link #light} und {@link #shade} für die Zeile {@code py} von {@code s} Bildpunkten, Bit für Bit dieselben Zahlen: nah herangezoomt
     * ohne Fragen je Punkt. Vorher {@link #columns}.
     */
    void row(int py, int s, float rim, float[] light, float[] shade) {
        float v = (py + 0.5f) / s;
        if (window != null || !water && rim > 0 && (near < 1 || ledged)) { // Kanten und Fuß hängen an jedem Punkt
            for (int q = 0; q < s; q++) {
                float u = (q + 0.5f) / s;
                light[q] = light(u, v, rim);
                shade[q] = shade(u, v);
            }
            return;
        }
        float[] c = columns;
        if (water || rim <= 0 || even) Arrays.fill(light, 0, s, base);
        else for (int q = 0; q < s; q++) light[q] = c[q] + c[s + q] * v;
        if (!water && rim > 0 && corner) {
            float strength = near * NEAR_CORNER;
            for (int q = 0; q < s; q++) light[q] *= 1 - strength * (1 - (c[2 * s + q] + c[3 * s + q] * v));
        }
        float b = clamp((v - 0.25f) * 2, 0, 1), close = 1 - NEAR_SHADE * near, wet = water ? 0.6f : 1;
        for (int q = 0; q < s; q++) shade[q] = (c[4 * s + q] + c[5 * s + q] * b) * darkest * close * wet;
    }

    /** Die Anteile für Rot, Grün und Blau: Licht leicht warm, Schatten leicht bläulich. */
    public static float red(float light, float shade) { return (light + Math.max(0, light - 1) * 0.15f) * (1 - shade * 1.12f); }

    public static float green(float light, float shade) { return light * (1 - shade); }

    public static float blue(float light, float shade) { return (light - Math.max(0, light - 1) * 0.25f) * (1 - shade * 0.72f); }

    /**
     * Ein Farbwert (0 bis {@code white}) mit seinem Anteil: Abdunkeln multipliziert, Aufhellen nähert sich Weiß nur an.
     * So brennt Schnee nicht aus, und ebene Flächen behalten genau ihre Farbe.
     */
    public static float lit(float value, float share, float white) {
        return share <= 1 ? value * share : value + (white - value) * (1 - 1 / share);
    }

    /** {@code u, v}: Lage der Probe im Block als Nummer (0, 1, 2 für 0,25, 0,5, 0,75). */
    private float cast(int x, int z, int u, int v) {
        float most = 0;
        for (int t = 1; t <= reach; t++) {
            float fade = 1 - 0.45f * t / reach, floor = h0 + t * rise;
            // Weiter draußen ist nichts Stärkeres mehr möglich.
            if (most >= fade || floor + CAST_FROM >= top) break;
            float h = height(x + stepX[u][t], z + stepZ[v][t]);
            if (Float.isNaN(h)) continue;
            float over = h - floor - CAST_FROM;
            if (over > 0) most = Math.max(most, Math.min(1, over + 0.25f) * fade);
        }
        return most;
    }

    private float height(int x, int z) {
        int gx = x + margin, gz = z + margin;
        return gx < 0 || gz < 0 || gx >= side || gz >= field.high ? Float.NaN : field.heights[gz * side + gx];
    }

    private float known(int x, int z) {
        float h = height(x, z);
        return Float.isNaN(h) ? h0 : h;
    }

    private float step(float neighbour) { return Math.min(3, neighbour - h0) / 3f; }

    private static float square(float v) { return v <= 0 ? 0 : v * v; }

    private static float clamp(float v, float low, float high) { return v < low ? low : Math.min(high, v); }
}
