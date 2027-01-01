package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import java.util.Locale;
import net.minecraft.client.Minecraft;

/** Gemeinsames Ziel beider Karten. Nur freigegebene, aktuell sichtbare Positionen verwenden. */
public final class Follow {
    public record Target(String layer, double x, double z) {}
    private static String name;
    private static String world;
    private Follow() {}

    public static void lock(String player) {
        world = MilosMapClient.worldKey();
        name = player;
    }

    public static void clear() { name = null; }
    public static String name() {
        if (name != null && !MilosMapClient.worldKey().equals(world)) clear();
        return name;
    }

    public static Target target() {
        if (name() == null) return null;
        var mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        if (name.equalsIgnoreCase(mc.getUser().getName()))
            return new Target(MilosMapClient.currentLayer(), mc.player.getX(), mc.player.getZ());
        if (ServerRules.blocked(ServerRules.Block.PLAYERS)) return null;
        for (var player : SharedMap.players()) {
            if (!player.name().equalsIgnoreCase(name)) continue;
            for (String layer : new String[]{"minecraft_overworld", "minecraft_the_nether_roof", "minecraft_the_end"}) {
                if (!player.dimension().equals(SharedMap.positionDimension(layer))) continue;
                var seen = MapBridge.inSight(player.dimension()).get(name.toLowerCase(Locale.ROOT));
                if (seen != null) return new Target(layer, seen.x, seen.z);
                var pos = SharedMap.position(player);
                return new Target(layer, pos.x(), pos.z());
            }
        }
        return null;
    }
}
