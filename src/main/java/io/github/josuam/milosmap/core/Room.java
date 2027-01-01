package io.github.josuam.milosmap.core;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Erkennt den Raum, in dem jemand steht, und sagt je Säule, auf welcher Höhe die Karte dort aufgeschnitten wird: knapp unter ihrer
 * eigenen Decke. So sieht man nirgends im Raum die Decke, auch wenn sie verschieden hoch ist. Gesucht wird von der Stelle aus zu den
 * Seiten, auch über Stufen; wo keine Decke ist, geht es ins Freie und dort nicht weiter (in der Höhle ohne Himmel doch). Die Wände
 * ringsum werden auf der Höhe des Raums daneben abgeschnitten.
 */
public final class Room {
    public interface Walls {
        /** Ob dieser Block den Weg und die Sicht versperrt (Wand, Decke); Laub und Pflanzen nicht. */
        boolean solid(int x, int y, int z);

        /** Ob er eine Säule nach oben abschließt: Laterne, Kette oder Leiter sind keine Decke. */
        default boolean roof(int x, int y, int z) { return solid(x, y, z); }
    }

    /** So weit wird gesucht (Blöcke zu jeder Seite) und so hoch darf die Decke sein. */
    public static final int REACH = 20, HIGH = 16;
    /** Weniger überdachte Stellen sind kein Raum (ein Vordach, ein Türsturz). */
    private static final int LEAST = 4;
    /** So viele Stufen geht es vom Standort aus hinauf oder hinab mit; ohne Himmel (Höhle) weiter, damit man sie ganz sieht. */
    private static final int STEPS = 2, DARK_STEPS = 12;
    private static final int SIDE = 2 * REACH + 3;
    private static final short NONE = Short.MIN_VALUE;

    /**
     * {@code cut}: die übliche Höhe im Raum (für alles, was nicht dazugehört); {@code cuts}: je Säule des Ausschnitts ab
     * {@code x0, z0} ihre Höhe, {@link Short#MIN_VALUE}: gehört nicht dazu.
     */
    public record Found(int cut, int x0, int z0, short[] cuts) {
        /** Die Höhe für diese Säule; außerhalb des Raums {@code other}. */
        public int at(int x, int z, int other) {
            int dx = x - x0, dz = z - z0;
            if (dx < 0 || dz < 0 || dx >= SIDE || dz >= SIDE) return other;
            short own = cuts[dz * SIDE + dx];
            return own == NONE ? other : own;
        }

        /** Derselbe Raum mit einem jeweils um den Spieler verschobenen Ausschnitt. */
        public boolean sameColumns(Found other) {
            for (int z = 0; z < SIDE; z++) for (int x = 0; x < SIDE; x++) {
                if (cuts[z * SIDE + x] != other.at(x0 + x, z0 + z, NONE)
                        || other.cuts[z * SIDE + x] != at(other.x0 + x, other.z0 + z, NONE)) return false;
            }
            return true;
        }

        public boolean same(Found o) {
            return o != null && x0 == o.x0 && z0 == o.z0 && cut == o.cut && Arrays.equals(cuts, o.cuts);
        }
    }

    private Room() {}

    /** Die Schnitthöhe für den Raum um {@code x, feet, z}, oder {@code null}: Dort ist keiner. */
    public static Integer cut(Walls walls, int x, int feet, int z) {
        Found found = find(walls, x, feet, z, false);
        return found == null ? null : found.cut;
    }

    /** {@code dark}: ohne Himmelslicht; dann gehören auch Stellen ohne erreichbare Decke dazu (große Höhlen). */
    public static Found find(Walls walls, int x, int feet, int z, boolean dark) {
        // Gesucht wird auf Kopfhöhe (über Tischen und Truhen), in 1 Block hohen Gängen auf Fußhöhe.
        int head = walls.solid(x, feet + 1, z) ? feet : feet + 1;
        if (!dark && ceiling(walls, x, head, z) == 0) return null;
        int x0 = x - REACH - 1, z0 = z - REACH - 1;
        short[] cuts = new short[SIDE * SIDE];
        Arrays.fill(cuts, NONE);
        boolean[] seen = new boolean[SIDE * SIDE];
        int[] heights = new int[SIDE * SIDE];
        int found = 0, included = 0, steps = dark ? DARK_STEPS : STEPS;
        ArrayDeque<int[]> next = new ArrayDeque<>();
        next.add(new int[] {x, z, head});
        seen[(REACH + 1) * SIDE + REACH + 1] = true;
        while (!next.isEmpty()) {
            int[] at = next.poll();
            int level = at[2], up = ceiling(walls, at[0], level, at[1]);
            if (up == 0 && !dark) continue; // ins Freie: dort endet der Raum
            int cut = level + (up == 0 ? HIGH : up) - 1;
            cuts[(at[1] - z0) * SIDE + at[0] - x0] = (short) cut;
            included++;
            if (up != 0) heights[found++] = cut;
            for (int n = 0; n < 4; n++) {
                int nx = at[0] + (n == 0 ? 1 : n == 1 ? -1 : 0), nz = at[1] + (n == 2 ? 1 : n == 3 ? -1 : 0);
                if (Math.abs(nx - x) > REACH || Math.abs(nz - z) > REACH || seen[(nz - z0) * SIDE + nx - x0]) continue;
                int to;
                if (!walls.solid(nx, level, nz)) to = level;
                else if (level - head < steps && !walls.solid(at[0], level + 1, at[1]) && !walls.solid(nx, level + 1, nz)) to = level + 1;
                else if (head - level < steps && !walls.solid(at[0], level - 1, at[1]) && !walls.solid(nx, level - 1, nz)) to = level - 1;
                else continue;
                seen[(nz - z0) * SIDE + nx - x0] = true;
                next.add(new int[] {nx, nz, to});
            }
        }
        if (included < LEAST) return null;
        // Die mittlere Decke: Danach richten sich die Säulen, die nicht zum Raum gehören.
        Arrays.sort(heights, 0, found);
        return new Found(found == 0 ? head + HIGH - 1 : heights[found / 2], x0, z0, withWalls(cuts));
    }

    /** Die Wände ringsum, auch die Ecken: auf der höchsten Höhe des Raums daneben. */
    private static short[] withWalls(short[] room) {
        short[] all = room.clone();
        for (int z = 1; z < SIDE - 1; z++) {
            for (int x = 1; x < SIDE - 1; x++) {
                int i = z * SIDE + x;
                if (room[i] != NONE) continue;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) all[i] = (short) Math.max(all[i], room[i + dz * SIDE + dx]);
                }
            }
        }
        return all;
    }

    /** Wie viele Blöcke über {@code level} die Decke beginnt; 0: keine. */
    private static int ceiling(Walls walls, int x, int level, int z) {
        for (int up = 1; up <= HIGH; up++) if (walls.roof(x, level + up, z)) return up;
        return 0;
    }
}
