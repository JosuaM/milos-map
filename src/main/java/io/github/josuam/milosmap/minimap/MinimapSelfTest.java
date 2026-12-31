package io.github.josuam.milosmap.minimap;

import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.core.HudLayout;
import io.github.josuam.milosmap.core.HudLayout.Box;
import io.github.josuam.milosmap.core.Notices;
import java.util.List;

/** Prüft die Form der Minimap ohne Spiel. */
public final class MinimapSelfTest {
    private MinimapSelfTest() {}

    public static void run() {
        check(Shape.inside(1, 1, 0, 0, 100, 0, 0), "a square has its corners");
        check(!Shape.inside(1, 1, 0, 0, 100, 50, 0), "a circle has no corners");
        check(Shape.inside(50, 1, 0, 0, 100, 50, 0), "the top of the circle");
        check(!Shape.inside(50, 1, 0, 0, 100, 50, 3), "but not behind the border");
        double[] edge = Shape.edge(1000, 50, 0, 0, 100, 50, 0);
        check(Math.abs(edge[0] - 100) < 0.01 && Math.abs(edge[1] - 50) < 0.01, "the edge to the right");
        float[] circle = Shape.outline(0, 0, 100, 50, 0, 8);
        check(circle.length == 72 && Shape.outline(0, 0, 100, 50, 3, 8).length == 72, "as many points at every inset");
        check(Shape.clip(circle, 200, 0, 300, 100).length == 0, "nothing outside");
        float[] quarter = Shape.clip(circle, 50, 50, 500, 500);
        check(Math.abs(Math.abs(area(quarter)) - Math.PI * 2500 / 4) < 25, "a quarter of the circle: " + area(quarter));
        float[] square = Shape.clip(Shape.outline(0, 0, 100, 0, 0, 1), 10, 20, 30, 40);
        check(Math.abs(Math.abs(area(square)) - 400) < 0.01, "a rectangle inside stays itself");
        System.out.println("  ok     minimap shape");
        rules();
        layout();
        notices();
    }

    /** Das Ausweichen: neben die Köpfe, unter die Meldung, die Aufgabenliste bleibt frei, und ohne all das zurück an den Platz. */
    private static void layout() {
        int width = 480, height = 270;
        Box map = new Box(4, 4, 76, 88);
        check(HudLayout.minimap(map, null, null, null, width, height).equals(map), "nothing there, nothing moves");
        check(HudLayout.heads(4, 4, 2, true, 0, width, height) == null, "no group, no heads");

        // Wie Simple Voice Chat von Haus aus: 4/4, zweifach, untereinander. Rand–Kopf wie Kopf–Minimap.
        HudLayout.Heads heads = HudLayout.heads(4, 4, 2, true, 3, width, height);
        check(heads.box().equals(new Box(4, 4, 20, 64)), "three heads: " + heads.box());
        check(HudLayout.minimap(map, heads, null, null, width, height).equals(new Box(28, 4, 76, 88)), "right of the heads");
        Box below = new Box(4, 150, 76, 88);
        check(HudLayout.minimap(below, heads, null, null, width, height).equals(below), "heads that are elsewhere do not matter");

        Box text = HudLayout.notices(120, 13, null, null, width);
        check(text.x() == HudLayout.LEFT && text.y() == HudLayout.TOP, "messages at the top left");
        Box down = HudLayout.minimap(map, null, text, null, width, height);
        check(down.x() == 4 && down.y() == text.bottom() + 3, "under the message: " + down);
        Box beside = HudLayout.notices(120, 13, heads, null, width);
        check(beside.x() == 28 && beside.y() == HudLayout.TOP, "the message right of the heads: " + beside);
        Box both = HudLayout.minimap(map, heads, beside, null, width, height);
        check(both.x() == 28 && both.y() == beside.bottom() + 3, "right and down: " + both);

        HudLayout.Heads rightSide = HudLayout.heads(-4, 4, 2, true, 3, width, height);
        check(rightSide.box().equals(new Box(456, 4, 20, 64)), "heads at the right edge: " + rightSide.box());
        check(HudLayout.minimap(new Box(400, 4, 76, 88), rightSide, null, null, width, height).x() == 456 - 4 - 76, "left of them");
        HudLayout.Heads row = HudLayout.heads(4, 4, 1, false, 3, width, height);
        check(row.box().equals(new Box(4, 4, 32, 10)) && HudLayout.minimap(map, row, null, null, width, height).y() == 18, "under a row");
        HudLayout.Heads bottom = HudLayout.heads(4, -4, 1, true, 2, width, height);
        check(bottom.box().equals(new Box(4, 245, 10, 21)), "heads from the bottom: " + bottom.box());

        Box list = new Box(2, 60, 112, 59);
        Box clear = HudLayout.minimap(map, null, text, list, width, height);
        check(!clear.touches(list, 0) && !clear.touches(text, 0), "neither list nor message are covered: " + clear);
        Box high = new Box(2, 3, 112, 37);
        check(!HudLayout.notices(120, 13, null, high, width).touches(high, 0), "the message does not cover the list");
        Box low = new Box(4, 178, 76, 88);
        check(HudLayout.minimap(low, null, null, new Box(2, 200, 112, 59), width, height).y() == 200 - 3 - 88, "above a low list");
        System.out.println("  ok     hud layout");
    }

    /** Wie lange eine Meldung oben links steht. */
    private static void notices() {
        Notices<String> notices = new Notices<>(2);
        notices.add("a", 100);
        check(notices.visible(1000).equals(List.of("a")) && notices.visible(1099).size() == 1, "stays its time");
        check(notices.visible(1100).isEmpty(), "and then goes");
        notices.add("b", 100);
        notices.add("c", 100);
        notices.add("b", 100);
        notices.add("d", 100);
        check(notices.visible(5000).equals(List.of("b", "d")), "no doubles, the oldest makes room");
        System.out.println("  ok     notices");
    }

    /** Die Codes, mit denen ein Server Teile der Mod sperrt. */
    private static void rules() {
        ServerRules.State state = new ServerRules.State();
        check(!ServerRules.apply(state, "Willkommen \u00a7aauf dem Server"), "ordinary colors change nothing");
        check(ServerRules.apply(state, ServerRules.code("fairxaero")) && state.blocked.equals(java.util.Set.of(ServerRules.Block.RADAR,
                ServerRules.Block.CAVE, ServerRules.Block.SLIME)), "Xaero's fair play");
        check(ServerRules.code("nominimap").equals("\u00a7n\u00a7o\u00a7m\u00a7i\u00a7n\u00a7i\u00a7m\u00a7a\u00a7p"), "the code of a word");
        check(ServerRules.apply(state, "x" + ServerRules.code("miloreset") + ServerRules.code("milonowaypoints"))
                && state.blocked.equals(java.util.Set.of(ServerRules.Block.WAYPOINTS)), "reset, then block");
        check(ServerRules.apply(state, ServerRules.code("milonetherfair")) && state.netherFair, "nether is fair");
        System.out.println("  ok     server rules");
    }

    private static double area(float[] p) {
        double sum = 0;
        for (int i = 0; i < p.length / 2; i++) {
            int j = (i + 1) % (p.length / 2);
            sum += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1];
        }
        return sum / 2;
    }

    private static void check(boolean right, String what) {
        if (!right) throw new IllegalStateException("Minimap: " + what);
    }
}
