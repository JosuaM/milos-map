package io.github.josuam.milosmap.core;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Erkennt den Raum, in dem jemand steht, und sagt, auf welcher Höhe die Karte aufgeschnitten werden muss, damit man ihn ganz sieht:
 * knapp unter seiner Decke. Gesucht wird von der Stelle aus zu den Seiten; wo keine Decke ist, geht es ins Freie und dort nicht weiter.
 */
public final class Room {
    /** Ob dieser Block den Weg und die Sicht versperrt (Wand, Decke); Laub und Pflanzen nicht. */
    public interface Walls {
        boolean solid(int x, int y, int z);
    }

    /** So weit wird gesucht (Blöcke zu jeder Seite) und so hoch darf die Decke sein. */
    private static final int REACH = 20, HIGH = 16;
    /** Weniger überdachte Stellen sind kein Raum (ein Vordach, ein Türsturz). */
    private static final int LEAST = 4;

    private Room() {}

    /** Die Schnitthöhe für den Raum um {@code x, feet, z}, oder {@code null}: Dort ist keiner. */
    public static Integer cut(Walls walls, int x, int feet, int z) {
        int head = feet + 1;
        if (walls.solid(x, head, z) || ceiling(walls, x, head, z) == 0) return null;
        int side = 2 * REACH + 1;
        boolean[] seen = new boolean[side * side];
        int[] heights = new int[side * side];
        int found = 0;
        ArrayDeque<int[]> next = new ArrayDeque<>();
        next.add(new int[] {x, z});
        seen[REACH * side + REACH] = true;
        while (!next.isEmpty()) {
            int[] at = next.poll();
            int up = ceiling(walls, at[0], head, at[1]);
            if (up == 0) continue; // ins Freie: dort endet der Raum
            heights[found++] = up;
            for (int n = 0; n < 4; n++) {
                int nx = at[0] + (n == 0 ? 1 : n == 1 ? -1 : 0), nz = at[1] + (n == 2 ? 1 : n == 3 ? -1 : 0);
                int i = (nz - z + REACH) * side + nx - x + REACH;
                if (Math.abs(nx - x) > REACH || Math.abs(nz - z) > REACH || seen[i]) continue;
                seen[i] = true;
                if (!walls.solid(nx, head, nz)) next.add(new int[] {nx, nz});
            }
        }
        if (found < LEAST) return null;
        // Die mittlere Decke: Ein Balken oder ein einzelner hoher Schacht verstellen nichts.
        Arrays.sort(heights, 0, found);
        return head + heights[found / 2] - 1;
    }

    /** Wie viele Blöcke über dem Kopf die Decke beginnt; 0: keine. */
    private static int ceiling(Walls walls, int x, int head, int z) {
        for (int up = 1; up <= HIGH; up++) if (walls.solid(x, head + up, z)) return up;
        return 0;
    }
}
