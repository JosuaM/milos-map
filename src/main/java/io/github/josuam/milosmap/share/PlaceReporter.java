package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Worlds;
import net.minecraft.client.Minecraft;

/** Sagt dem Kartenserver, wo du bist, wenn sich das geändert hat. Nur Spielfaden. */
final class PlaceReporter {
    private static final int PLACE_TICKS = 40;
    /** Where the map server was last told you are: for which connection, and what (empty: not shown). */
    private static int placedOn;
    private static String placed = "";
    private static int placeTicks;

    private PlaceReporter() {}

    /** Say it on the next tick, not only when the pause is over. */
    static void soon() {
        placeTicks = PLACE_TICKS;
    }

    /** Every two seconds: tells the map server where you are, if it changed. Only inside the areas, and only if you allow it. */
    static void tick(Minecraft mc, Sender sender, Worlds.World here) {
        int connection = sender.placing();
        if (connection == 0) return;
        if (connection != placedOn) {
            placedOn = connection;
            placed = "";
            placeTicks = PLACE_TICKS;
        }
        // Im Takt, den der Kartenserver nennt (ohne Angabe alle zwei Sekunden).
        if (++placeTicks < Math.max(10, sender.placeMs() / 50)) return;
        placeTicks = 0;
        String dimension = ChangeWatcher.dimension(mc.level);
        int bx = mc.player.getBlockX(), bz = mc.player.getBlockZ();
        // With protocol 4 members see the position everywhere; otherwise only inside the areas.
        boolean shown = ShareConfig.position && (Members.extended() ? !here.locked(dimension, bx, bz) : here.areaAt(dimension, bx, bz) != null);
        boolean afk = Activity.afk();
        // Auf ein Zehntel genau, sobald der Server das nimmt: dann gleiten die Köpfe bei den anderen ruhig.
        boolean exact = Members.extended() || SharedMap.exactPlaces();
        Number x = exact ? (Number) (Math.round(mc.player.getX() * 10) / 10.0) : (Number) bx;
        Number z = exact ? (Number) (Math.round(mc.player.getZ() * 10) / 10.0) : (Number) bz;
        String now = shown ? dimension + " " + x + " " + z + " " + afk : "";
        if (now.equals(placed)) return;
        placed = now;
        if (shown) sender.place(dimension, x, z, afk);
        else sender.place(null, null, null, afk);
    }
}
