package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.Names;
import java.util.Objects;

/**
 * Was die Karte wie ein Desktop behält, über Schließen und Neustart: das offene Seitenfeld, die ausgeklappte Reihe der Ecke,
 * den ausgefahrenen Höhenregler und die angesehene Dimension samt Höhe. Die Mitte ist immer der Spieler, den Zoom merkt
 * {@link MapViewport}.
 */
final class MapMemory {
    private static final String PANEL = "map.panel", MORE = "map.more", HEIGHT = "map.height.open", VIEW = "map.view";

    private MapMemory() {}

    /** Die Kennung des zuletzt offenen Reiters, {@code ""}: keiner. */
    static String panel() { return Settings.option(PANEL, ""); }

    static void panel(String id) { keep(PANEL, id.isEmpty() ? null : id); }

    static boolean moreOpen() { return "on".equals(Settings.option(MORE, "off")); }

    static void moreOpen(boolean open) { keep(MORE, open ? "on" : null); }

    static boolean heightOpen() { return "on".equals(Settings.option(HEIGHT, "off")); }

    static void heightOpen(boolean open) { keep(HEIGHT, open ? "on" : null); }

    /** Beim Schließen der Karte: die von Hand gewählte Ebene samt der Dimension, in der du dabei stehst. */
    static void keepView() {
        if (MilosMapClient.store() == null) return;
        String picked = MilosMapClient.pickedLayer;
        keep(VIEW, picked == null ? null : Names.dimensionOf(MilosMapClient.currentLayer()) + "|" + Names.fixed(picked));
    }

    /**
     * Die gemerkte Ebene, solange du noch in derselben Dimension stehst wie damals; nach einem Wechsel folgt die Karte wieder dir.
     * {@code null}: nichts gemerkt. Eine aufgeschnittene trägt ihre Höhe im Namen.
     */
    static String view() {
        String saved = Settings.option(VIEW, "");
        int at = saved.indexOf('|');
        if (at < 0 || MilosMapClient.store() == null || !saved.substring(0, at).equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        return saved.substring(at + 1);
    }

    /** Geschrieben wird nur, was sich ändert: Jede Wahl speichert die Einstellungen. */
    private static void keep(String key, String value) {
        if (!Objects.equals(value, Settings.option(key, null))) Settings.setOption(key, value);
    }
}
