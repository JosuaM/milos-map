package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.SelfTest.require;

import java.util.List;
import java.util.stream.Collectors;

/** Prüft den Zauberstab mit denselben Beispielen wie die Webseite (server-karte/test/zauberstab.test.mjs). */
final class WandSelfTest {
    private static final String[] MAP = {"ccccc", "caabc", "caacc", "ccccc", "~~~~~"};

    private WandSelfTest() {}

    static void run() {
        Wand.Cells cells = (x, z) -> {
            if (z < 0 || z >= MAP.length || x < 0 || x >= MAP[z].length()) return null;
            return switch (MAP[z].charAt(x)) {
                case 'a' -> new Wand.Cell("minecraft:oak_planks", 64, false);
                case 'b' -> new Wand.Cell("minecraft:oak_stairs", 65, false);
                case 'c' -> new Wand.Cell("minecraft:stone", 64, false);
                default -> new Wand.Cell("minecraft:water", 62, true);
            };
        };
        require(corners(cells, 1, 1, 0).equals("1,1 3,1 3,3 1,3"), "wand exact");
        require(corners(cells, 1, 1, 1).equals("1,1 4,1 4,2 3,2 3,3 1,3"), "wand family");
        require(corners(cells, 1, 1, 2).equals("0,0 5,0 5,4 0,4"), "wand land");
        require(Wand.find(cells, 0, 4, 2) == null && Wand.find(cells, 9, 9, 0) == null, "wand nothing");
        require(Wand.family("minecraft:oak_stairs").equals("oak") && Wand.family("minecraft:wheat/7").equals("wheat"), "wand names");
    }

    private static String corners(Wand.Cells cells, int x, int z, int level) {
        List<int[]> found = Wand.find(cells, x, z, level);
        return found == null ? "" : found.stream().map(p -> p[0] + "," + p[1]).collect(Collectors.joining(" "));
    }
}
