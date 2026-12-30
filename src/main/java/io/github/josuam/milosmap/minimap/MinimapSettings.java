package io.github.josuam.milosmap.minimap;

import java.util.Locale;
import io.github.josuam.milosmap.Settings;

/** Alles, was man an der Minimap einstellt. Gespeichert wie die übrigen Wahlen der Mod, je Wert einzeln. */
public final class MinimapSettings {
    /** Wer außerhalb des Ausschnitts liegt: gar nicht, nur wenn sichtbar, oder auch als Randmarke. */
    public enum Marks { OFF, INSIDE, EDGE }

    /**
     * Welche Höhe die Minimap zeigt, unabhängig vom Höhenregler der großen Karte: AUTO schneidet drinnen auf und zeigt sonst die
     * Oberfläche, SURFACE immer die Oberfläche, MAP dasselbe wie die große Karte.
     */
    public enum Height { AUTO, SURFACE, MAP }

    /** Wie nah die Minimap drinnen mindestens ist; 0: wie draußen. */
    public static final int[] ROOM_ZOOMS = {0, 3, 4, 6, 8, 12, 16};

    /** Bildpunkte der Oberfläche je Block: die Rasten der Tasten; Regler und Mausrad stellen stufenlos dazwischen. */
    public static final double[] ZOOMS = {0.25, 0.375, 0.5, 0.75, 1, 1.5, 2, 3, 4, 6, 8, 12, 16};
    public static final double ZOOM_LEAST = ZOOMS[0], ZOOM_MOST = ZOOMS[ZOOMS.length - 1];
    public static final int SIZE_LEAST = 48, SIZE_MOST = 256, THICK_MOST = 10;
    /** Schriftgröße der Zeilen darunter in Prozent. */
    public static final int TEXT_LEAST = 50, TEXT_MOST = 200;

    private static boolean loaded;

    /** Nach dem Zurücksetzen der Einstellungen: beim nächsten Blick neu lesen. */
    public static void forget() { loaded = false; }
    private static boolean on = true, border, coords = true, box = true, rotate, grid, slime, biome, light, clock;
    private static boolean realTime;
    private static Height height = Height.AUTO;
    private static int roomZoom = 4;
    /** {@code null}: nicht gewählt, dann gibt es die Himmelsrichtungen nur beim Drehen. */
    private static Boolean compass;
    private static int size = 76, roundness = 20, thickness = 3, text = 100;
    private static double zoom = 2;
    private static double x = 0, y = 0;
    private static Marks players = Marks.EDGE, points = Marks.EDGE, creatures = Marks.INSIDE;

    private MinimapSettings() {}

    private static void load() {
        if (loaded) return;
        loaded = true;
        on = !"off".equals(Settings.option("minimap.on", "on"));
        border = "on".equals(Settings.option("minimap.border", "off"));
        coords = !"off".equals(Settings.option("minimap.coords", "on"));
        rotate = "on".equals(Settings.option("minimap.rotate", "off"));
        grid = "on".equals(Settings.option("minimap.grid", "off"));
        slime = "on".equals(Settings.option("minimap.slime", "off"));
        biome = "on".equals(Settings.option("minimap.biome", "off"));
        light = "on".equals(Settings.option("minimap.light", "off"));
        clock = "on".equals(Settings.option("minimap.clock", "off"));
        // Bis 0.63.1 gab es nur „Innenräume an/aus“ (minimap.caves).
        String chosen = Settings.option("minimap.height", "off".equals(Settings.option("minimap.caves", "on")) ? "surface" : "auto");
        height = Height.AUTO;
        for (Height h : Height.values()) if (h.name().equalsIgnoreCase(chosen)) height = h;
        roomZoom = number("minimap.room_zoom", 4, 0, ROOM_ZOOMS[ROOM_ZOOMS.length - 1]);
        realTime = "on".equals(Settings.option("minimap.time", "off"));
        String marked = Settings.option("minimap.compass", "");
        compass = marked.isEmpty() ? null : "on".equals(marked);
        size = number("minimap.size", size, SIZE_LEAST, SIZE_MOST);
        roundness = number("minimap.round", roundness, 0, 100);
        thickness = number("minimap.thickness", thickness, 1, THICK_MOST);
        // Bis 0.58.0 war eine der Rasten gespeichert.
        zoom = within(decimal("minimap.magnification", ZOOMS[number("minimap.zoom", 6, 0, ZOOMS.length - 1)]));
        text = number("minimap.text", text, TEXT_LEAST, TEXT_MOST);
        box = !"off".equals(Settings.option("minimap.box", "on"));
        x = share("minimap.x", x);
        y = share("minimap.y", y);
        players = marks("minimap.players", players);
        points = marks("minimap.points", points);
        // Bis 0.63.0 gab es für Kreaturen nur an/aus (radar.minimap).
        creatures = marks("minimap.creatures", "off".equals(Settings.option("radar.minimap", "on")) ? Marks.OFF : Marks.INSIDE);
    }

    private static int number(String key, int fallback, int least, int most) {
        try {
            return Math.max(least, Math.min(most, Integer.parseInt(Settings.option(key, Integer.toString(fallback)))));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double share(String key, double fallback) {
        return Math.max(0, Math.min(1, decimal(key, fallback)));
    }

    private static double decimal(String key, double fallback) {
        try {
            double value = Double.parseDouble(Settings.option(key, Double.toString(fallback)));
            return Double.isFinite(value) ? value : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double within(double zoom) {
        return Math.max(ZOOM_LEAST, Math.min(ZOOM_MOST, zoom));
    }

    private static Marks marks(String key, Marks fallback) {
        String value = Settings.option(key, "");
        for (Marks m : Marks.values()) if (m.name().equalsIgnoreCase(value)) return m;
        return fallback;
    }

    public static boolean on() { load(); return on; }
    public static boolean border() { load(); return border; }
    public static boolean coords() { load(); return coords; }
    public static int size() { load(); return size; }
    public static int roundness() { load(); return roundness; }
    public static int thickness() { load(); return thickness; }
    public static double zoom() { load(); return zoom; }
    public static int text() { load(); return text; }
    public static boolean box() { load(); return box; }
    public static double x() { load(); return x; }
    public static double y() { load(); return y; }
    public static Marks players() { load(); return players; }
    public static Marks points() { load(); return points; }
    public static Marks creatures() { load(); return creatures; }
    public static void creatures(Marks value) { load(); creatures = value; keep("minimap.creatures", value.name().toLowerCase(Locale.ROOT)); }

    private static void keep(String key, String value) {
        if (!value.equals(Settings.option(key, null))) Settings.setOption(key, value);
    }

    public static boolean rotate() { load(); return rotate; }
    public static boolean grid() { load(); return grid; }
    public static boolean slime() { load(); return slime; }
    public static boolean biome() { load(); return biome; }
    public static boolean light() { load(); return light; }
    public static boolean clock() { load(); return clock; }
    /** Unter der Erde die Höhlenstufe der gemeinsamen Karte zeigen. */
    public static boolean caves() { load(); return height == Height.AUTO; }
    public static void caves(boolean value) { height(value ? Height.AUTO : Height.SURFACE); }
    public static Height height() { load(); return height; }
    public static void height(Height value) { load(); height = value; keep("minimap.height", value.name().toLowerCase(Locale.ROOT)); }
    public static int roomZoom() { load(); return roomZoom; }
    public static void roomZoom(int value) { load(); roomZoom = value; keep("minimap.room_zoom", Integer.toString(value)); }
    /** Die echte Uhrzeit des Rechners unter der Minimap. */
    public static boolean realTime() { load(); return realTime; }
    public static void realTime(boolean value) { load(); realTime = value; keep("minimap.time", value ? "on" : "off"); }
    /** N, O, S und W am Rand. */
    public static boolean compass() { load(); return compass == null ? rotate : compass; }
    public static void compass(boolean value) { load(); compass = value; keep("minimap.compass", value ? "on" : "off"); }
    public static void rotate(boolean value) { load(); rotate = value; keep("minimap.rotate", value ? "on" : "off"); }
    public static void grid(boolean value) { load(); grid = value; keep("minimap.grid", value ? "on" : "off"); }
    public static void slime(boolean value) { load(); slime = value; keep("minimap.slime", value ? "on" : "off"); }
    public static void biome(boolean value) { load(); biome = value; keep("minimap.biome", value ? "on" : "off"); }
    public static void light(boolean value) { load(); light = value; keep("minimap.light", value ? "on" : "off"); }
    public static void clock(boolean value) { load(); clock = value; keep("minimap.clock", value ? "on" : "off"); }

    public static void on(boolean value) { load(); on = value; keep("minimap.on", value ? "on" : "off"); }
    public static void border(boolean value) { load(); border = value; keep("minimap.border", value ? "on" : "off"); }
    public static void coords(boolean value) { load(); coords = value; keep("minimap.coords", value ? "on" : "off"); }
    public static void size(int value) { load(); size = Math.max(SIZE_LEAST, Math.min(SIZE_MOST, value)); keep("minimap.size", Integer.toString(size)); }
    public static void roundness(int value) { load(); roundness = Math.max(0, Math.min(100, value)); keep("minimap.round", Integer.toString(roundness)); }
    public static void thickness(int value) { load(); thickness = Math.max(1, Math.min(THICK_MOST, value)); keep("minimap.thickness", Integer.toString(thickness)); }
    public static void zoom(double value) { load(); zoom = within(value); keep("minimap.magnification", Double.toString(zoom)); }
    /** Eine der Rasten. */
    public static void zoomStep(int value) { zoom(ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, value))]); }
    /** Zur nächsten Raste näher ({@code direction > 0}) oder weiter, auch von einem Wert dazwischen. */
    public static void zoomKey(int direction) {
        double now = zoom();
        int step = direction > 0 ? 0 : ZOOMS.length - 1;
        while (step >= 0 && step < ZOOMS.length && (direction > 0 ? ZOOMS[step] <= now * 1.001 : ZOOMS[step] >= now / 1.001)) step += direction > 0 ? 1 : -1;
        zoomStep(step);
    }
    public static void text(int value) { load(); text = Math.max(TEXT_LEAST, Math.min(TEXT_MOST, value)); keep("minimap.text", Integer.toString(text)); }
    public static void box(boolean value) { load(); box = value; keep("minimap.box", value ? "on" : "off"); }
    public static void players(Marks value) { load(); players = value; keep("minimap.players", value.name().toLowerCase(Locale.ROOT)); }
    public static void points(Marks value) { load(); points = value; keep("minimap.points", value.name().toLowerCase(Locale.ROOT)); }

    /** Die Lage, als Anteil des freien Platzes; beim Ziehen nur gemerkt, {@link #savePlace} schreibt sie. */
    public static void place(double newX, double newY) {
        load();
        x = Math.max(0, Math.min(1, newX));
        y = Math.max(0, Math.min(1, newY));
    }

    public static void savePlace() {
        load();
        keep("minimap.x", Double.toString(x));
        keep("minimap.y", Double.toString(y));
    }

    public static void reset() {
        load();
        on(true);
        border(false);
        coords(true);
        box(true);
        text(100);
        rotate(false);
        grid(false);
        slime(false);
        biome(false);
        light(false);
        clock(false);
        height(Height.AUTO);
        roomZoom(4);
        realTime(false);
        compass = null;
        Settings.setOption("minimap.compass", null);
        size(76);
        roundness(20);
        thickness(3);
        zoom(2);
        players(Marks.EDGE);
        points(Marks.EDGE);
        creatures(Marks.INSIDE);
        place(0, 0);
        savePlace();
    }
}
