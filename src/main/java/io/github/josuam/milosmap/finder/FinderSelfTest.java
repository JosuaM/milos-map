package io.github.josuam.milosmap.finder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Prüft den Stand des Finders ohne Minecraft (Teil von {@code ./gradlew selfTest}). */
public final class FinderSelfTest {
    private FinderSelfTest() {}

    public static void run(Path folder) {
        Function<String, String> block = id -> id.equals("minecraft:shulker_box") ? "Shulkerkiste" : "Stein";
        Function<String, String> item = id -> id.equals("diamond") ? "Diamant" : id;
        String world = "minecraft_overworld";
        try {
            Path file = Files.createDirectories(folder).resolve("finder.jsonl");
            FindStore store = FindStore.read(file);
            require(store.save(file) == null, "nothing to write");
            store.put(new FindStore.Find(world, 100, 64, 0, "minecraft:stone", "", null, 1));
            store.put(new FindStore.Find(world, 10, 64, 0, "minecraft:shulker_box", "Erze", Map.of("diamond", 64), 2));
            store.put(new FindStore.Find("minecraft_the_nether", 0, 64, 0, "minecraft:stone", "", null, 3));
            require(found(store, "", block, item).equals(List.of(10)), "without a word only boxes: " + found(store, "", block, item));
            require(found(store, "stein", block, item).equals(List.of(100, 0)), "nearest first, other dimension last");
            require(found(store, "diamant erze", block, item).equals(List.of(10)), "content and name");
            require(!store.contents(world, 1, 1, 1, Map.of()), "unknown box is not added");
            require(store.contents(world, 10, 64, 0, Map.of("dirt", 1)), "known box");
            require(found(store, "diamant", block, item).isEmpty(), "old content is gone");
            store.remove(world, 100, 64, 0);
            store.save(file).run();
            // Eine abgerissene Zeile macht die übrigen nicht unlesbar.
            Files.writeString(file, "{\"dimension\":", StandardOpenOption.APPEND);
            FindStore again = FindStore.read(file);
            require(again.size() == 2 && again.at(world, 10, 64, 0).content().equals(Map.of("dirt", 1)), "read back");
            require(again.at(world, 10, 64, 0).name().equals("Erze"), "name kept");
            again.clear();
            again.save(file).run();
            require(Files.exists(file) && FindStore.read(file).size() == 0, "empty state stays written");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Integer> found(FindStore store, String query, Function<String, String> block, Function<String, String> item) {
        return store.search(query, block, item, "minecraft_overworld", 0, 64, 0).stream().map(FindStore.Find::x).toList();
    }

    private static void require(boolean right, String what) {
        if (!right) throw new AssertionError("Finder: " + what);
    }
}
