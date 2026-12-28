package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.share.core.Caves;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;

/**
 * Höhlen: Die Mod sendet nichts, was unter der Erde liegt. Selbst Gesehenes hält {@link PillarWatcher} nur auf diesem Rechner fest;
 * vom Kartenserver werden höchstens die früher gemeinsam erfassten Höhlen noch angezeigt.
 */
public final class CaveWatcher {
    private CaveWatcher() {}

    /** Whether the map server keeps caves for you and the server you play on allows looking below ground. */
    public static boolean available() {
        return Members.caves() && !ServerRules.caveBlocked(false);
    }

    /** Whether you are under rock without sky light, in the overworld and not above the highest band. */
    public static boolean underground(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || !ChangeWatcher.dimension(level).equals("overworld")) return false;
        BlockPos head = mc.player.blockPosition().above();
        return level.getBrightness(LightLayer.SKY, head) == 0 && !Caves.around(mc.player.getBlockY()).isEmpty();
    }
}
