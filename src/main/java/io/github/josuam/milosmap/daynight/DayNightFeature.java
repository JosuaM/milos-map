package io.github.josuam.milosmap.daynight;

import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.MapView;
import net.minecraft.client.Minecraft;

/**
 * Tag und Nacht auf der Karte: oben rechts Sonne oder Mond, „Tag“ oder „Nacht“ und die Uhrzeit der Minecraft-Welt. Die Zeit ist die, die der Client vom Server hat; Nether und End haben keine.
 */
public final class DayNightFeature implements Feature {
    private static final String OPTION = "dayNight";
    /** „day“ oder „night“: die Karte bleibt so. Ohne Eintrag folgt sie der Zeit im Spiel. */
    private static final String HELD = "dayNight.held";

    private static boolean shown() {
        return !"off".equals(Settings.option(OPTION, "on"));
    }

    /** Von den Ticks, an denen man schlafen kann, bis zum Morgen. */
    public static boolean night(long ticks) {
        return ticks >= 12542 && ticks < 23460;
    }

    /** Ob die Karte festgehalten ist statt der Spielzeit zu folgen. */
    public static boolean held() {
        String held = Settings.option(HELD, "");
        return "day".equals(held) || "night".equals(held);
    }

    /** Ob die Karte bei dieser Spielzeit als Nacht gezeigt wird. */
    public static boolean shownNight(long ticks) {
        return held() ? "night".equals(Settings.option(HELD, "")) : night(ticks);
    }

    /** Klick auf „Tag“ oder „Nacht“: die Karte zeigt das andere und bleibt dabei. */
    public static void flip(long ticks) {
        Settings.setOption(HELD, shownNight(ticks) ? "day" : "night");
    }

    /** Klick auf die Uhrzeit: der Spielzeit nicht mehr folgen (die Ansicht bleibt), oder ihr wieder folgen. */
    public static void toggleFollow(long ticks) {
        Settings.setOption(HELD, held() ? null : night(ticks) ? "night" : "day");
    }

    /** Wie stark die Karte abgedunkelt wird, 0 bis 1; beim Folgen mit Dämmerung wie im Spiel und auf der Webseite. */
    public static float darkness(long ticks) {
        if (held()) return shownNight(ticks) ? 1 : 0;
        if (ticks < 12000) return 0;
        if (ticks < 13800) return (ticks - 12000) / 1800f;
        return ticks < 22200 ? 1 : (24000 - ticks) / 1800f;
    }

    /** {@code HH:mm}; Tick 0 ist 6 Uhr. */
    public static String clock(long ticks) {
        long minutes = (Math.floorMod(ticks, 24000L) * 60 / 1000 + 6 * 60) % (24 * 60);
        long h = minutes / 60, m = minutes % 60;
        return (h < 10 ? "0" : "") + h + (m < 10 ? ":0" : ":") + m;
    }

    @Override
    public String settingsSection() { return "map"; }

    @Override
    public void settings(SidePanel panel) {
        panel.toggle("day_night", "milosmap_daynight.show", DayNightFeature::shown,
                () -> Settings.setOption(OPTION, shown() ? "off" : null));
    }

    /** Die Tageszeit für die Anzeige, oder {@code null}: abgeschaltet oder keine Zeit (Nether, End). */
    public static Long ticks(MapView view) {
        Minecraft mc = Minecraft.getInstance();
        if (!shown() || mc.level == null || !Names.dimensionOf(view.layer()).endsWith("overworld")) return null;
        return Math.floorMod(mc.level.getOverworldClockTime(), 24000L);
    }
}
