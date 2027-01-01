package io.github.josuam.milosmap.radar;

import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.minimap.MinimapSettings;

/** Was man an den Kreaturen auf Karte und Minimap einstellt, je Wert einzeln gespeichert. */
public final class RadarSettings {
    public enum Kind {
        MONSTERS(true, 0xFFE05050, ServerRules.Block.MONSTERS),
        ANIMALS(true, 0xFFE8E8E8, ServerRules.Block.ANIMALS),
        VILLAGERS(true, 0xFF50C8E0, ServerRules.Block.VILLAGERS),
        ITEMS(false, 0xFFFFD040, ServerRules.Block.ITEMS);

        private final boolean standard;
        public final int color;
        private final ServerRules.Block block;
        private boolean shown;

        Kind(boolean standard, int color, ServerRules.Block block) {
            this.standard = standard;
            this.color = color;
            this.block = block;
        }

        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Kopfgröße in Oberflächen-Punkten; ein Spielerkopf hat 6, Kreaturen sind immer kleiner. */
    public static final int SIZE_LEAST = 3, SIZE_MOST = 5;
    /** Höchster Höhenunterschied in Blöcken; 0: jeder. */
    public static final int[] HEIGHTS = {10, 20, 40, 0};

    private RadarSettings() {}

    private static int read = -1, size, height;
    private static boolean on, onMap, heads, levels;

    private static void refresh() {
        int now = Settings.optionsRevision();
        if (read == now) return;
        read = now;
        on = flag("on", true);
        onMap = flag("map", true);
        heads = flag("heads", true);
        levels = flag("levels", false);
        size = Math.max(SIZE_LEAST, Math.min(SIZE_MOST, number("size", SIZE_MOST)));
        height = Math.max(0, number("height", 20));
        for (Kind kind : Kind.values()) kind.shown = flag(kind.key(), kind.standard);
    }

    private static boolean flag(String key, boolean fallback) {
        return !"off".equals(Settings.option("radar." + key, fallback ? "on" : "off"));
    }

    private static void set(String key, boolean value) {
        Settings.setOption("radar." + key, value ? "on" : "off");
    }

    private static int number(String key, int fallback) {
        try {
            return Integer.parseInt(Settings.option("radar." + key, Integer.toString(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static boolean on() { refresh(); return on; }
    public static void on(boolean value) { set("on", value); }
    public static boolean onMap() { refresh(); return onMap; }
    public static void onMap(boolean value) { set("map", value); }
    public static boolean onMinimap() { return MinimapSettings.creatures() != MinimapSettings.Marks.OFF; }
    public static void onMinimap(boolean value) { MinimapSettings.creatures(value ? MinimapSettings.Marks.INSIDE : MinimapSettings.Marks.OFF); }
    public static boolean heads() { refresh(); return heads; }
    public static void heads(boolean value) { set("heads", value); }
    /** Ein Pfeil an Kreaturen, die höher oder tiefer sind als du. */
    public static boolean levels() { refresh(); return levels; }
    public static void levels(boolean value) { set("levels", value); }
    public static boolean shows(Kind kind) { refresh(); return kind.shown; }
    public static void shows(Kind kind, boolean value) { set(kind.key(), value); }
    public static int size() { refresh(); return size; }
    public static void size(int value) { Settings.setOption("radar.size", Integer.toString(value)); }
    public static int height() { refresh(); return height; }
    public static void height(int value) { Settings.setOption("radar.height", Integer.toString(value)); }

    /** Ob der Server diese Art verbietet. */
    public static boolean forbidden(Kind kind) {
        return ServerRules.blocked(ServerRules.Block.RADAR) || ServerRules.blocked(kind.block);
    }
}
