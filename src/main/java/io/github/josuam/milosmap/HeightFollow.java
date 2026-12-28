package io.github.josuam.milosmap;

import io.github.josuam.milosmap.core.Room;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

/** Auf welcher Höhe die Karte um dich aufgeschnitten wird: in einem Raum knapp unter seiner Decke, sonst auf deiner Höhe. */
final class HeightFollow {
    private static ClientLevel level;
    private static BlockPos at;
    private static long looked;
    private static int height;

    private HeightFollow() {}

    /** Spielthread. {@code null}: Du bist nicht in der Oberwelt. */
    static Integer height(Minecraft mc) {
        if (mc.level == null || mc.player == null || !mc.level.dimension().identifier().toString().equals("minecraft:overworld")) return null;
        BlockPos feet = mc.player.blockPosition();
        long now = System.currentTimeMillis();
        // Neu gesucht wird nach einem Schritt, sonst ab und zu (eine Tür geht auf, gebaut wird).
        if (mc.level == level && now - looked < (feet.equals(at) ? 2000 : 250)) return height;
        level = mc.level;
        at = feet;
        looked = now;
        ClientLevel world = mc.level;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Integer room = Room.cut((x, y, z) -> {
            BlockState state = world.getBlockState(pos.set(x, y, z));
            return !state.is(BlockTags.LEAVES) && !state.getCollisionShape(world, pos).isEmpty();
        }, feet.getX(), feet.getY(), feet.getZ());
        return height = room != null ? room : feet.getY() + SharedMap.ABOVE_FEET;
    }
}
