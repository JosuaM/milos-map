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
    private static Integer room;

    private HeightFollow() {}

    /** Spielthread. {@code null}: Du bist nicht in der Oberwelt. */
    static Integer height(Minecraft mc) {
        Integer found = room(mc);
        if (found != null) return found;
        return inOverworld(mc) ? mc.player.blockPosition().getY() + SharedMap.ABOVE_FEET : null;
    }

    static boolean inOverworld(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.level.dimension().identifier().toString().equals("minecraft:overworld");
    }

    /** Die Schnitthöhe des Raums um dich; {@code null}: Du stehst in keinem. */
    static Integer room(Minecraft mc) {
        if (!inOverworld(mc)) return null;
        BlockPos feet = mc.player.blockPosition();
        long now = System.currentTimeMillis();
        // Neu gesucht wird nach einem Schritt, sonst ab und zu (eine Tür geht auf, gebaut wird).
        if (mc.level == level && now - looked < (feet.equals(at) ? 2000 : 250)) return room;
        level = mc.level;
        at = feet;
        looked = now;
        ClientLevel world = mc.level;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return room = Room.cut((x, y, z) -> {
            BlockState state = world.getBlockState(pos.set(x, y, z));
            return !state.is(BlockTags.LEAVES) && !state.getCollisionShape(world, pos).isEmpty();
        }, feet.getX(), feet.getY(), feet.getZ());
    }
}
