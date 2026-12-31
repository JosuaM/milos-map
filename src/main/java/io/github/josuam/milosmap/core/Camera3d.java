package io.github.josuam.milosmap.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Die Kamera der räumlichen Karte: Sie schaut senkrecht nach unten auf eine waagrechte Ebene. Was auf ihr liegt, bleibt auf seinen
 * Kartenkoordinaten, Höheres rückt von der Bildmitte weg, Tieferes zu ihr hin. Die Ebene gilt für das ganze Bild, nur so bleiben Meer,
 * Dächer und Böden eben. Marker, Linien und die Maus richten sich nach derselben Rechnung. Die Webseite rechnet dasselbe
 * ({@code s26map/raum.js}): Wer hier eine Zahl ändert, ändert sie dort auch.
 */
public final class Camera3d {
    /** So viele Blöcke über der Ebene steht die Kamera, mindestens und je halber Bilddiagonale. */
    private static final double LEAST = 72, PER = 2.4;
    /** Bildschirmpunkte je Block (auf einem Schirm mit {@link #SCREEN} Zeilen): Dazwischen richtet sich die Karte auf. */
    private static final double FLAT_TO = 6, FULL_FROM = 12, SCREEN = 1080;
    /**
     * Nah herangezoomt steht die Kamera dort, wo man beim Fliegen mit demselben Ausschnitt stünde: Dazwischen geht sie dorthin, nie tiefer
     * als {@code REAL} Blöcke.
     */
    private static final double REAL_FROM = 14, REAL_FULL = 28, REAL = 10, HALF_FOV = 0.6;
    /**
     * Ragt im Bild etwas weit auf oder geht es tief hinunter, steigt die Kamera: Hohes nimmt dann höchstens etwa {@code HIGH} ihrer Höhe
     * ein, Tiefes {@code DEEP}. Sonst zerrt eine Klippe oder ein Loch das ganze Bild.
     */
    private static final double HIGH = 0.36, DEEP = 0.8;
    /** Punkte je Block: Dazwischen verschwindet das Bild der Pflanzen von oben. */
    private static final double PLANTS_TO = 12, PLANTS_GONE = 24;
    /** Ein Turm höher als die Kamera läge sonst quer über der Karte: Ab {@code STEEP} läuft es aus, bis {@code NEAREST}. Im Shader dasselbe. */
    static final double STEEP = 0.45, NEAREST = 0.3, REST = 1 - STEEP - NEAREST;
    /** Weiter über das Bild hinaus wird nichts geladen. */
    private static final double REACH_MOST = 2.2;
    /** Die Felder werden über ein Raster aus so vielen Blöcken gefunden; jedes Stück ist ein Vielfaches davon groß. */
    private static final int CELL = 8;

    /** Ein Stück der Karte mit seiner Nordwestecke. */
    public record Field(int x, int z, Relief3d.Mesh mesh) {}

    private List<Field> fields = List.of();
    private final Map<Long, Field> raster = new HashMap<>();
    private double level = 63, share = 1, lowest = 63, tilt, middleX, middleZ, dark;
    private boolean known, quiet, started;
    private long time;

    private static double smooth(double v) {
        double t = Math.max(0, Math.min(1, v));
        return t * t * (3 - 2 * t);
    }

    /** Auf Schirmen mit mehr Zeilen zählen die Punkte wie im Browser gröber. */
    private static double scale(double screen) { return Math.max(1, screen / SCREEN); }

    /** Ab so vielen Bildschirmpunkten je Block ist die Karte räumlich; {@code screen}: Zeilen des Bildschirms. */
    public static boolean shown(double pixels, double screen) { return pixels > FLAT_TO * scale(screen); }

    /** Wie deutlich das Bild der Pflanzen von oben zu sehen ist (1 bis 0). */
    public static float plants(double pixels, double screen) {
        return (float) (1 - smooth((pixels / scale(screen) - PLANTS_TO) / (PLANTS_GONE - PLANTS_TO)));
    }

    /**
     * Wie deutlich die Höhenstufen sind (0 bis 1, {@code relief.vsh}): Sie kommen mit dem ersten Räumlichen; aufgeschnitten und im
     * Nether bleiben sie weg.
     */
    public static float steps(String layer, double pixels, double screen) {
        if (Names.isCut(layer) || Names.dimensionOf(layer).equals("minecraft_the_nether")) return 0;
        return (float) smooth(pixels / scale(screen) - FLAT_TO);
    }

    /**
     * Eins durch die Höhe der Kamera; {@code points}: Punkte je Block, {@code half}: halbe Bilddiagonale und {@code high}: Höhe des Bildes in
     * Blöcken, {@code up}, {@code down}: wie weit es im Bild über die Ebene hinauf und unter sie hinab geht.
     */
    static double tilt(double points, double half, double high, double up, double down) {
        double far = Math.max(LEAST, PER * half), real = Math.max(REAL, high * HALF_FOV);
        double camera = far + (real - far) * smooth((points - REAL_FROM) / (REAL_FULL - REAL_FROM));
        return smooth((points - FLAT_TO) / (FULL_FROM - FLAT_TO)) / Math.pow(Math.pow(camera, 4) + Math.pow(up / HIGH, 4) + Math.pow(down / DEEP, 4), 0.25);
    }

    /** Abstand zur Kamera im Verhältnis zur Ebene: Dadurch geteilt rückt eine Stelle {@code h} Blöcke über der Ebene nach außen. */
    static double distance(double h, double tilt) {
        double t = h * tilt, d = t - STEEP;
        return d <= 0 ? 1 - t : 1 - STEEP - d / (1 + d / REST);
    }

    /** Die Ebene, auf die die Kamera schaut (Y), und eins durch ihre Höhe darüber. */
    public float level() { return (float) level; }

    public float tilt() { return (float) tilt; }

    /** Wie dunkel es ist (0 bis 1); folgt dem Wechsel weich. */
    public float dark() { return (float) dark; }

    /** Tieferes rückt vom Rand herein: So viel mal weiter von der Mitte weg gehört noch dazu. */
    public double reach() { return Math.min(REACH_MOST, distance(Math.min(0, lowest - level), tilt)); }

    /** Was gerade gezeichnet wird. Nur diese Stücke zählen für {@link #height}. */
    public void fields(List<Field> now) {
        if (now.equals(fields)) return;
        fields = new ArrayList<>(now);
        raster.clear();
        for (Field f : fields) {
            for (int z = 0; z < f.mesh.blocks(); z += CELL) for (int x = 0; x < f.mesh.blocks(); x += CELL) raster.put(cell(f.x + x, f.z + z), f);
        }
        quiet = false;
    }

    private static long cell(int x, int z) { return (long) Math.floorDiv(x, CELL) << 32 | Math.floorDiv(z, CELL) & 0xFFFFFFFFL; }

    private Field field(double x, double z) { return raster.get(cell((int) Math.floor(x), (int) Math.floor(z))); }

    /** Höhe, die man an diesem Block von oben sieht; NaN: unbekannt. */
    public float height(int x, int z) {
        Field f = field(x, z);
        return f == null ? Float.NaN : f.mesh.over()[(z - f.z) * f.mesh.blocks() + x - f.x];
    }

    private record Goal(double level, double tilt, double lowest) {}

    private static double window(double d, double half) { return 1 - smooth((Math.abs(d) / half - 0.8) / 0.35); }

    /**
     * Wo die Kamera steht, wenn die Bildmitte über {@code mx, mz} liegt. Alles hängt nur an der Stelle und verläuft weich mit ihr: Die Ebene
     * ist das Gelände um die Mitte, die Kamera richtet sich nach dem Höchsten und Tiefsten im Bild. {@code null}: noch nichts bekannt.
     */
    private Goal goal(double mx, double mz, double points, double halfX, double halfZ, double diagonal, double high) {
        // Immer dieselben Stellen um die Mitte, gleich wie weit hinein gezoomt: Sonst verschöben sich die Höhen mit dem Zoom.
        double step = 4, sum = 0, weights = 0;
        for (int j = -3; j <= 3; j++) {
            for (int i = -3; i <= 3; i++) {
                double x = mx + i * step, z = mz + j * step;
                Field f = field(x, z);
                if (f == null) continue;
                double u = (x - f.x) / 4, v = (z - f.z) / 4;
                int x0 = (int) u, z0 = (int) v, wide = f.mesh.blocks() / 4 + 1, q = z0 * wide + x0;
                double a = u - x0, b = v - z0;
                float[] g = f.mesh.terrain();
                double here = (g[q] * (1 - a) + g[q + 1] * a) * (1 - b) + (g[q + wide] * (1 - a) + g[q + wide + 1] * a) * b, weight = Math.exp(-(i * i + j * j) / 4.5);
                if (here != here) continue;
                sum += here * weight;
                weights += weight;
            }
        }
        if (weights == 0) return null;
        double plane = sum / weights, up = 0, down = 0, all = 0, low = plane;
        for (Field f : fields) {
            int n = f.mesh.blocks();
            double half = n / 2.0;
            if (Math.abs(f.x + half - mx) > 1.15 * halfX + half || Math.abs(f.z + half - mz) > 1.15 * halfZ + half) continue;
            float[] peaks = f.mesh.peaks(), lows = f.mesh.lows();
            for (int q = 0, z = 2; z < n; z += 4) {
                double wz = window(f.z + z - mz, halfZ);
                for (int x = 2; x < n; x += 4, q++) {
                    double w = wz == 0 ? 0 : wz * window(f.x + x - mx, halfX);
                    if (w == 0 || peaks[q] == Float.NEGATIVE_INFINITY) continue;
                    all += w;
                    up += w * Math.pow(Math.max(0, peaks[q] - plane), 6);
                    down += w * Math.pow(Math.max(0, plane - lows[q]), 6);
                    if (lows[q] < low) low = lows[q];
                }
            }
        }
        up = all == 0 ? 0 : Math.pow(up / all, 1 / 6.0);
        down = all == 0 ? 0 : Math.pow(down / all, 1 / 6.0);
        return new Goal(plane, tilt(points, diagonal, high, up, down), low);
    }

    /**
     * Vor jedem Bild: Neu geladene Stücke und Sprünge des Geländes zieht die Kamera weich nach; an einer neuen Stelle steht sie gleich
     * richtig. {@code wide}, {@code high}: das Bild in Bildschirmpunkten; {@code frameWide}, {@code frameHigh}: das Bild, nach dem sich die
     * Höhe der Kamera richtet (bei der Minimap das ganze Fenster), {@code night}: wie dunkel es sein soll, {@code now} in Millisekunden.
     */
    public void follow(double mx, double mz, double pixels, double wide, double high, double frameWide, double frameHigh, double night, long now) {
        double points = pixels / scale(frameHigh), diagonal = Math.hypot(frameWide, frameHigh) / 2 / pixels, tall = frameHigh / pixels;
        double lag = 1 - Math.exp(-Math.min(100, Math.max(0, now - time)) / 110.0);
        dark = !started || Math.abs(night - dark) < 0.01 ? night : dark + (night - dark) * lag * 0.6;
        started = true;
        time = now;
        double free = tilt(points, diagonal, tall, 0, 0);
        // Beim Zoomen steht die Kamera sofort richtig; nachgezogen wird nur beim Schieben und wenn Neues geladen ist.
        double t = pixels != lastPixels ? 1 : lag;
        lastPixels = pixels;
        boolean moved = mx != middleX || mz != middleZ || free != lastFree;
        // Steht alles still, bleibt die Kamera, wo sie ist.
        if (quiet && !moved) return;
        boolean jumps = !known || Math.hypot(mx - middleX, mz - middleZ) > high / pixels;
        Goal goal = goal(mx, mz, points, wide / 2 / pixels, high / 2 / pixels, diagonal, tall);
        middleX = mx;
        middleZ = mz;
        lastFree = free;
        quiet = true;
        if (goal == null) {
            if (jumps) known = false;
        } else {
            // Die Kippung hängt am Zoom: Nachgezogen wird nur, was die Kamera wegen der Höhen im Bild davon abweicht.
            double part = free > 0 ? goal.tilt / free : 1;
            double newLevel = level + (goal.level - level) * t, newShare = share + (part - share) * t;
            quiet = jumps || Math.abs(goal.level - newLevel) < 0.02 && Math.abs(part - newShare) < 0.002;
            level = quiet ? goal.level : newLevel;
            share = quiet ? part : newShare;
            lowest = goal.lowest;
            known = true;
        }
        tilt = free * share;
    }

    private double lastFree = Double.NaN, lastPixels = Double.NaN;

    /** Ob sich beim nächsten Bild noch etwas bewegt. */
    public boolean settled(double night) { return quiet && dark == night; }

    /** Wo im Bild die Stelle {@code x, z} liegt, wenn dort {@code y} die Höhe ist, in Blöcken der flachen Karte. */
    public double[] shift(double x, double z, double y) {
        if (tilt <= 0 || y != y) return new double[] {x, z};
        double w = distance(y - level, tilt);
        return new double[] {middleX + (x - middleX) / w, middleZ + (z - middleZ) / w};
    }

    /**
     * Dasselbe für etwas, das in der Welt auf der Höhe {@code y} steht (NaN: auf dem, was man dort von oben sieht). Der Boden darunter hat hier
     * die Nummer seines Blocks, eins weniger. Wo noch kein Stück da ist, bleibt es an seinem Platz auf der flachen Karte.
     */
    public double[] placed(double x, double z, double y) {
        float seen = height((int) Math.floor(x), (int) Math.floor(z));
        return shift(x, z, seen == seen && y == y ? y - 1 : seen);
    }

    /** Dasselbe für das, was man dort von oben sieht. */
    public double[] shift(double x, double z) { return shift(x, z, height((int) Math.floor(x), (int) Math.floor(z))); }

    /** Die Stelle der Karte, die im Bild bei {@code x, z} zu sehen ist: Was näher an der Bildmitte liegt und hoch genug ist, verdeckt sie. */
    public double[] pointed(double x, double z) {
        double farX = x - middleX, farZ = z - middleZ;
        if (tilt <= 0) return new double[] {x, z};
        double end = distance(Math.min(0, lowest - level), tilt) + 0.05;
        // Der Sehstrahl geht Spalte für Spalte: In festen Schritten fiele er am fernen Rand einer hohen Oberseite daneben.
        double t = NEAREST;
        int bx = (int) Math.floor(middleX + farX * t), bz = (int) Math.floor(middleZ + farZ * t);
        int stepX = farX < 0 ? -1 : 1, stepZ = farZ < 0 ? -1 : 1;
        while (t < end) {
            double nextX = farX == 0 ? Double.MAX_VALUE : (bx + (stepX > 0 ? 1 : 0) - middleX) / farX;
            double nextZ = farZ == 0 ? Double.MAX_VALUE : (bz + (stepZ > 0 ? 1 : 0) - middleZ) / farZ;
            double leave = Math.min(nextX, nextZ);
            double top = distance(height(bx, bz) - level, tilt); // unbekannte Höhe: NaN, der Strahl geht weiter
            if (top <= leave) {
                // Auf einer Oberseite die genaue Stelle, an einer Wand der Block, zu dem sie gehört.
                if (top >= t) return new double[] {middleX + farX * top, middleZ + farZ * top};
                return new double[] {bx + Math.max(0.001, Math.min(0.999, middleX + farX * t - bx)), bz + Math.max(0.001, Math.min(0.999, middleZ + farZ * t - bz))};
            }
            t = leave;
            if (nextX <= nextZ) bx += stepX;
            else bz += stepZ;
        }
        return new double[] {x, z};
    }

    /** Alles vergessen: Beim nächsten Mal steht die Kamera gleich richtig. */
    public void reset() {
        fields = List.of();
        raster.clear();
        known = quiet = started = false;
        tilt = 0;
        lastFree = Double.NaN;
    }
}
