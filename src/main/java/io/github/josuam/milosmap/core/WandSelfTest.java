package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.SelfTest.require;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Prüft den Zauberstab mit denselben Beispielen wie die Webseite (server-karte/test/zauberstab.test.mjs) und die Ecken der Gebiete. */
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
        outlines();
    }

    private static void outlines() {
        require(text(Outlines.box(3, 4, 1, 2)).equals("1,2 4,2 4,5 1,5"), "box");
        List<int[]> square = Outlines.box(0, 0, 9, 9);
        require(text(Outlines.stairs(square)).equals(text(square)), "stairs keep straight edges");
        // Ein Dreieck: die schräge Kante wird zu vier Stufen, außen herum, in beiden Umlaufrichtungen.
        List<int[]> triangle = List.of(new int[] {0, 0}, new int[] {16, 0}, new int[] {16, 16});
        for (List<int[]> ring : List.of(triangle, triangle.reversed())) {
            List<int[]> stairs = Outlines.stairs(ring);
            require(rectilinear(stairs) && Areas.size(stairs) == 160, "stairs triangle " + text(stairs));
        }
        require(Outlines.stairPath(triangle.subList(1, 3), triangle).size() == 2, "straight path stays");
        // Ein großer Kreis mit vielen Ecken bleibt unter der Grenze des Servers.
        List<int[]> circle = new ArrayList<>();
        for (int i = 0; i < 1400; i++) {
            double a = i * Math.PI * 2 / 1400;
            circle.add(new int[] {(int) Math.round(3000 * Math.cos(a)), (int) Math.round(3000 * Math.sin(a))});
        }
        List<int[]> round = Outlines.stairs(circle);
        require(round.size() <= Outlines.MOST && rectilinear(round), "stairs limit " + round.size());
        require(Math.abs(Areas.size(round) / (Math.PI * 9_000_000) - 1) < 0.02, "stairs area");
        // Von Hand: Zittern geht, die Ecken bleiben; ein Strich ohne Fläche ist kein Gebiet.
        List<int[]> drawn = new ArrayList<>();
        for (int i = 0; i <= 20; i++) drawn.add(new int[] {i, i % 2});
        for (int i = 1; i <= 20; i++) drawn.add(new int[] {20, i});
        for (int i = 19; i >= 0; i--) drawn.add(new int[] {i, 20});
        require(Outlines.freehand(drawn).size() <= 6, "freehand " + text(Outlines.freehand(drawn)));
        require(Outlines.freehand(List.of(new int[] {0, 0}, new int[] {5, 0}, new int[] {9, 0})).isEmpty(), "freehand line");
    }

    private static boolean rectilinear(List<int[]> ring) {
        for (int i = 0; i < ring.size(); i++) {
            int[] a = ring.get(i), b = ring.get((i + 1) % ring.size());
            if (a[0] != b[0] && a[1] != b[1]) return false;
        }
        return true;
    }

    private static String text(List<int[]> points) {
        return points.stream().map(p -> p[0] + "," + p[1]).collect(Collectors.joining(" "));
    }

    private static String corners(Wand.Cells cells, int x, int z, int level) {
        List<int[]> found = Wand.find(cells, x, z, level);
        return found == null ? "" : text(found);
    }
}
