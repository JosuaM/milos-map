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
            require(!store.contents(world, 1, 1, 1, Map.of(), null), "unknown box is not added");
            require(store.contents(world, 10, 64, 0, Map.of("dirt", 1), null), "known box");
            require(found(store, "diamant", block, item).isEmpty(), "old content is gone");
            store.remove(world, 100, 64, 0, 4, null);
            store.save(file).run();
            // Eine abgerissene Zeile macht die übrigen nicht unlesbar.
            Files.writeString(file, "{\"dimension\":", StandardOpenOption.APPEND);
            FindStore again = FindStore.read(file);
            require(again.size() == 2 && again.at(world, 10, 64, 0).content().equals(Map.of("dirt", 1)), "read back");
            require(again.at(world, 10, 64, 0).name().equals("Erze"), "name kept");
            history(store(), block, item);
            sharing();
            again.clear();
            again.save(file).run();
            require(Files.exists(file) && FindStore.read(file).size() == 0, "empty state stays written");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static FindStore store() {
        FindStore store = new FindStore();
        String world = "minecraft_overworld";
        store.place(new FindStore.Find(world, 1, 64, 0, "minecraft:chest", "", null, 10));
        store.place(new FindStore.Find(world, 2, 64, 0, "minecraft:stone", "", null, 20));
        store.place(new FindStore.Find(world, 3, 64, 0, "minecraft:red_shulker_box", "Erze", null, 30));
        return store;
    }

    private static void history(FindStore store, Function<String, String> block, Function<String, String> item) {
        String world = "minecraft_overworld";
        require(xs(store.recent(false)).equals(List.of(3, 1)), "only containers, newest first");
        store.remove(world, 1, 64, 0, 40, "Bob");
        store.remove(world, 2, 64, 0, 40, null);
        require(xs(store.recent(false)).equals(List.of(3)), "gone box leaves the list");
        require(xs(store.recent(true)).equals(List.of(3, 1)), "but stays in the history, a stone does not");
        require(store.at(world, 1, 64, 0) == null && store.wasGone(world, 1, 64, 0), "gone");
        store.place(new FindStore.Find(world, 3, 64, 0, "minecraft:barrel", "", null, 50));
        require(xs(store.recent(true)).equals(List.of(3, 3, 1)), "placing over a box keeps the old one in the history");
        require(store.boxes("erze", false, block, item, world, 0, 64, 0).isEmpty()
                && store.boxes("erze", true, block, item, world, 0, 64, 0).size() == 1, "the history is searched too");
        require(Containers.is("minecraft:waxed_oxidized_copper_chest") && Containers.is("minecraft:ender_chest")
                && Containers.is("minecraft:blast_furnace") && !Containers.is("minecraft:stone"), "what a container is");
        require(Containers.family("minecraft:waxed_exposed_copper_chest").equals(Containers.family("minecraft:copper_chest")),
                "copper ages, the box stays");
    }

    private static void sharing() {
        ShareRules.Queue queue = new ShareRules.Queue();
        var placed = ShareRules.box(null, "overworld", 1, 2, 3, "minecraft:chest", "", null, false, true);
        var opened = ShareRules.box(null, "overworld", 1, 2, 3, "minecraft:chest", "",
                List.of(new FindStore.Stack("diamond", "", 5)), false, false);
        require(!opened.getAsJsonObject("daten").has("name"), "an unknown name is not sent");
        queue.add("a", placed);
        queue.add("a", opened);
        var due = queue.due(1000);
        require(due != null && due.getValue().get("aktion").getAsString().equals(ShareRules.CREATE)
                && due.getValue().getAsJsonObject("daten").getAsJsonArray("inhalt").size() == 1, "newest state, still newly placed");
        queue.sent("a", 1000);
        queue.add("a", ShareRules.box(null, "overworld", 1, 2, 3, "minecraft:chest", "",
                List.of(new FindStore.Stack("diamond", "", 5)), false, false));
        require(queue.size() == 0, "an unchanged state is not sent again");
        queue.add("b", placed);
        require(queue.due(1500) == null && queue.due(1000 + ShareRules.Queue.GAP_MS) != null, "one message per gap");

        var answer = com.google.gson.JsonParser.parseString("{\"welt\":2,\"daten\":{\"dim\":\"nether\",\"x\":1,\"y\":2,"
                + "\"z\":3,\"block\":\"minecraft:barrel\",\"inhalt\":[{\"id\":\"minecraft:dirt\",\"anzahl\":7}],"
                + "\"besitzer\":{\"id\":\"AB-CD\",\"name\":\"Ich\"},\"zuletzt\":{\"id\":\"ef\",\"name\":\"Bob\","
                + "\"zeit\":\"1970-01-01T00:00:05Z\"},\"weg\":false}}").getAsJsonObject();
        ShareRules.Remote remote = ShareRules.remote(answer);
        require(remote != null && remote.world() == 2 && remote.owner().equals("abcd") && remote.lastName().equals("Bob")
                && remote.time() == 5000 && remote.inside().equals(List.of(new FindStore.Stack("dirt", "", 7))), "read: " + remote);
        require(ShareRules.remote(new com.google.gson.JsonObject()) == null, "unreadable is ignored");
    }

    private static List<Integer> xs(List<FindStore.Find> finds) {
        return finds.stream().map(FindStore.Find::x).toList();
    }

    private static List<Integer> found(FindStore store, String query, Function<String, String> block, Function<String, String> item) {
        return store.search(query, block, item, "minecraft_overworld", 0, 64, 0).stream().map(FindStore.Find::x).toList();
    }

    private static void require(boolean right, String what) {
        if (!right) throw new AssertionError("Finder: " + what);
    }
}
