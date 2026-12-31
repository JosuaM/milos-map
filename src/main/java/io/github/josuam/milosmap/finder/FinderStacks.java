package io.github.josuam.milosmap.finder;

import io.github.josuam.milosmap.feature.Text;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/** Liest aus den Stapeln eines Behälters, was der Finder sich merkt: Anzahlen, Fächer und eigene Namen. */
final class FinderStacks {
    private FinderStacks() {}

    /** Der eigene Name des Stapels, sonst leer. */
    static String name(ItemStack stack) {
        Component custom = stack.getCustomName();
        return custom == null ? "" : Text.plain(custom.getString(), 64);
    }

    static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static String shortId(ItemStack stack) {
        String id = id(stack);
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }

    /** Gegenstand → Anzahl, auch was in Shulkern darin liegt. */
    static Map<String, Integer> count(List<ItemStack> contents) {
        Map<String, Integer> items = new HashMap<>();
        contents.forEach(stack -> add(items, stack, 0));
        return items;
    }

    private static void add(Map<String, Integer> items, ItemStack stack, int depth) {
        if (stack.isEmpty()) return;
        items.merge(shortId(stack), stack.getCount(), Integer::sum);
        ItemContainerContents inside = stack.get(DataComponents.CONTAINER);
        if (inside != null && depth < 2) inside.nonEmptyItemCopyStream().forEach(next -> add(items, next, depth + 1));
    }

    /** Die Stapel für die Fächeransicht, gleiche zusammengezählt. */
    static List<FindStore.Stack> slots(List<ItemStack> contents) {
        Map<String, FindStore.Stack> stacks = new LinkedHashMap<>();
        for (ItemStack stack : contents) {
            if (stack.isEmpty()) continue;
            String id = shortId(stack), name = name(stack);
            stacks.merge(id + "|" + name, new FindStore.Stack(id, name, stack.getCount()),
                    (a, b) -> new FindStore.Stack(a.id(), a.name(), a.count() + b.count()));
        }
        return stacks.values().stream().limit(ShareRules.MOST_STACKS).toList();
    }

    /** Meldet die benannten Dinge darin als an dieser Stelle liegend. */
    static void shareNamed(List<ItemStack> contents, String folder, BlockPos pos, boolean mayCreate) {
        for (ItemStack stack : contents) {
            String name = name(stack);
            if (!name.isEmpty()) FinderShare.put(id(stack), name, folder, pos, mayCreate);
        }
    }
}
