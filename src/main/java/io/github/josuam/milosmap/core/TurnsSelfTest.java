package io.github.josuam.milosmap.core;

import java.util.Random;

/** Die Fassungen eines Blocks je Stelle ({@link Turns}): derselbe Würfel wie im Spiel und die acht Lagen eines Bildes. */
final class TurnsSelfTest {
    private TurnsSelfTest() {}

    static void run() {
        dice();
        pictures();
        table();
    }

    private static void dice() {
        // Aus Minecraft 26.4.1 (Mth.getSeed, SingleThreadedRandomSource).
        int[][] at = {{0, 0, 0}, {100, 64, -200}, {-31872, 127, 4051}, {29999999, -64, -29999999}};
        long[] seeds = {0L, 33831745463433L, 102392052333174L, -93899920562857L};
        int[][] drawn = {{2, 11, 0, 3}, {3, 15, 0, 4}, {3, 12, 4, 1}, {0, 3, 1, 2}};
        for (int i = 0; i < at.length; i++) {
            int x = at[i][0], y = at[i][1], z = at[i][2];
            check(Turns.seed(x, y, z) == seeds[i], "Zufall der Stelle " + x + " " + y + " " + z);
            check(Turns.pick(x, y, z, 4, false) == drawn[i][0] && Turns.pick(x, y, z, 16, false) == drawn[i][1], "Wurf aus 4 und 16");
            check(Turns.pick(x, y, z, 5, false) == drawn[i][2] && Turns.pick(x, y, z, 5, true) == drawn[i][3], "Wurf aus 5, auch zusammengesetzt");
        }
        // Java würfelt genauso: viele Stellen und Weiten gegenprüfen.
        for (int i = 0; i < 5000; i++) {
            long seed = Turns.seed(i * 7 - 9000, i % 384 - 64, 13000 - i * 11);
            int bound = 1 + i % 31;
            check(Turns.draw(seed, bound) == new Random(seed).nextInt(bound), "Wurf wie java.util.Random");
            check(Turns.longDraw(seed) == new Random(seed).nextLong(), "Startwert wie java.util.Random");
        }
    }

    private static void pictures() {
        int s = 4;
        int[] base = new int[s * s];
        for (int i = 0; i < base.length; i++) base[i] = 0xFF000000 | i;
        for (int code = 0; code < 8; code++) {
            int[] look = new int[s * s];
            for (int i = 0; i < look.length; i++) look[i] = base[Turns.source(code, i % s, i / s, s)];
            check(Turns.find(base, look) == code, "Lage " + code + " wiedererkannt");
            // Kachelkoordinaten und Bildpunkte meinen dieselbe Lage.
            for (int i = 0; i < look.length; i++) {
                float u = (i % s + 0.5f) / s, v = (i / s + 0.5f) / s;
                int col = (int) (Turns.u(code, u, v) * s), row = (int) (Turns.v(code, u, v) * s);
                check(row * s + col == Turns.source(code, i % s, i / s, s), "Kachel wie Bildpunkt in Lage " + code);
            }
        }
        int[] other = base.clone();
        other[0] = 0xFF123456;
        check(Turns.find(base, other) < 0, "anderes Bild ist keine Lage");
        // Ein 8er-Bild gegen dasselbe mit 4 Punkten: die Punktmitten.
        int[] large = new int[64];
        for (int i = 0; i < large.length; i++) large[i] = base[i / 8 / 2 * s + i % 8 / 2];
        check(Turns.find(large, base) == 0, "verschieden große Bilder");
    }

    private static void table() {
        Turns.Face[][] faces = new Turns.Face[2][5];
        for (Turns.Face[] look : faces) java.util.Arrays.fill(look, Turns.Face.SAME);
        faces[1][Turns.TOP] = new Turns.Face(Turns.FLIP_U, null);
        Turns.Table table = new Turns.Table(false, new int[] {0, 1, 0, 1}, faces);
        check(table.at(100, 64, -200, Turns.TOP).code() == Turns.FLIP_U && table.at(0, 0, 0, Turns.TOP).code() == 0, "Fassung nach der Stelle");
        Turns.put("probe", table);
        check(Turns.of("probe") == table, "gemerkt");
        Turns.put("probe", new Turns.Table(false, new int[] {0}, new Turns.Face[][] {faces[0]}));
        check(Turns.of("probe") == null, "ohne Unterschied nichts zu merken");
        Turns.forget();
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("Drehungen: " + what);
    }
}
