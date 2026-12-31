package io.github.josuam.milosmap.finder;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Die Gegenstandsbilder des Finders (Block in seiner Farbe und Alterung) und das Inventarfeld darunter. */
final class FinderIcons {
    private static final Map<String, ItemStack> BLOCKS = new HashMap<>(), ITEMS = new HashMap<>();
    private static ItemStack shulker;

    private FinderIcons() {}

    static ItemStack shulker() {
        if (shulker == null) shulker = new ItemStack(Items.SHULKER_BOX);
        return shulker;
    }

    /** Der Gegenstand zum Block; leer, wenn es keinen gibt. */
    static ItemStack block(String id) {
        return BLOCKS.computeIfAbsent(id, key -> {
            Identifier block = Identifier.tryParse(key);
            if (block == null || !BuiltInRegistries.BLOCK.containsKey(block)) return ItemStack.EMPTY;
            return new ItemStack(BuiltInRegistries.BLOCK.getValue(block).asItem());
        });
    }

    static ItemStack item(String id) {
        return ITEMS.computeIfAbsent(id, key -> {
            Identifier item = Identifier.tryParse(key);
            if (item == null || !BuiltInRegistries.ITEM.containsKey(item)) return ItemStack.EMPTY;
            return new ItemStack(BuiltInRegistries.ITEM.getValue(item));
        });
    }

    /** Ein Feld wie im Inventar, 18 × 18. */
    static void slot(GuiGraphicsExtractor g, int x, int y) {
        g.fill(x, y, x + 18, y + 18, 0xFF8B8B8B);
        g.fill(x, y, x + 17, y + 1, 0xFF373737);
        g.fill(x, y + 1, x + 1, y + 17, 0xFF373737);
        g.fill(x + 1, y + 17, x + 18, y + 18, 0xFFFFFFFF);
        g.fill(x + 17, y + 1, x + 18, y + 17, 0xFFFFFFFF);
    }
}
