package io.github.josuam.milosmap.trail;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Wer mitschauen will, was der Spieler selbst hinstellt, abbaut und in Kisten sieht. Nur zuschauen, auf dem Spielthread. */
public interface BlockWatcher {
    /** Ob gerade überhaupt zugeschaut werden soll, auch wenn die Spur aus ist. */
    boolean wants();

    /** {@code held}: der Gegenstand, wie er vor dem Setzen in der Hand lag. */
    void placed(Level level, BlockPos pos, BlockState state, ItemStack held);

    /** {@code state}: was dort stand. */
    void broken(Level level, BlockPos pos, BlockState state);

    /** Der Inhalt einer selbst geöffneten Kiste beim Schließen. */
    void box(Level level, BlockPos pos, List<ItemStack> contents);
}
