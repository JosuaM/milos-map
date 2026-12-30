package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.core.Room;
import io.github.josuam.milosmap.share.CaveWatcher;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Auf welcher Höhe die Karte um dich aufgeschnitten wird: in einem Raum knapp unter seiner Decke, sonst auf deiner Höhe. */
public final class HeightFollow {
    private static ClientLevel level;
    private static BlockPos at;
    private static long looked;
    private static Room.Found room;

    private HeightFollow() {}

    public static boolean inOverworld(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.level.dimension().identifier().toString().equals("minecraft:overworld");
    }

    /** Der Raum um dich; {@code null}: Du stehst in keinem. */
    public static Room.Found found(Minecraft mc) {
        if (!inOverworld(mc)) return null;
        BlockPos feet = mc.player.blockPosition();
        long now = System.currentTimeMillis();
        // Neu gesucht wird nach einem Schritt, sonst ab und zu (eine Tür geht auf, gebaut wird).
        if (mc.level == level && now - looked < (feet.equals(at) ? 1000 : 100)) return room;
        level = mc.level;
        at = feet;
        looked = now;
        ClientLevel world = mc.level;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return room = Room.find(new Room.Walls() {
            @Override
            public boolean solid(int x, int y, int z) {
                BlockState state = world.getBlockState(pos.set(x, y, z));
                return !state.is(BlockTags.LEAVES) && !state.getCollisionShape(world, pos).isEmpty();
            }

            @Override
            public boolean roof(int x, int y, int z) {
                BlockState state = world.getBlockState(pos.set(x, y, z));
                if (state.is(BlockTags.LEAVES)) return false;
                VoxelShape shape = state.getCollisionShape(world, pos);
                if (shape.isEmpty()) return false;
                var box = shape.bounds();
                return box.getXsize() > 0.8 && box.getZsize() > 0.8;
            }
        }, feet.getX(), feet.getY(), feet.getZ(), CaveWatcher.underground(mc));
    }
}
