package io.github.josuam.milosmap.waypoints;

import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Persönliche Sichtbarkeit eines Wegpunkts auf der Karte, im Spiel und im Höhenschnitt. */
final class PointVisibility {
    private PointVisibility() {}

    static boolean visible(Waypoints.Spot spot, boolean world) {
        return spot.death() || !off(key(spot, world ? "world" : "map"));
    }

    static boolean outsideCut(String set) {
        return "on".equals(Settings.option("waypoint.cut." + set, "off"));
    }

    static void height(SidePanel panel, String set) {
        panel.toggle("wp_cut_" + set, "milosmap_waypoints.visibility.cut", () -> outsideCut(set),
                () -> Settings.setOption("waypoint.cut." + set, outsideCut(set) ? null : "on"));
    }

    static void buttons(SidePanel panel, Waypoints.Spot spot, int buttons) {
        int right = SidePanel.PAD + SidePanel.INNER - 23 * buttons - 20;
        button(panel, spot, false, right - 25);
        button(panel, spot, true, right);
    }

    private static void button(SidePanel panel, Waypoints.Spot spot, boolean world, int offset) {
        String mode = world ? "world" : "map";
        String key = key(spot, mode);
        panel.icon(key, offset, off(key) ? "hide" : world ? "target" : "view",
                "milosmap_waypoints.visibility." + mode, () -> Settings.setOption(key, off(key) ? null : "off"));
    }

    private static boolean off(String key) { return "off".equals(Settings.option(key, "on")); }

    private static String key(Waypoints.Spot spot, String mode) {
        var local = spot.own();
        String id = spot.server() != null ? "server:" + spot.server().id()
                : local != null ? "local:" + local.dimension() + ":" + local.x() + ":" + local.y() + ":" + local.z() + ":" + local.name()
                : spot.name();
        return "waypoint." + mode + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8));
    }
}
