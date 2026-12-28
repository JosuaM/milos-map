package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.share.core.Caves;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;

/**
 * Höhlen: Was du unter der Erde und in Räumen siehst, erfasst und sendet {@link PillarWatcher} als echte Blöcke. Die flachen Höhlenböden von
 * früher ({@code overworld_h…}) werden nur noch angezeigt, wo es keine Blöcke gibt; gesendet werden sie nicht mehr.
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
