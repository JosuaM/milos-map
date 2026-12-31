package io.github.josuam.milosmap.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Der Zauberstab: die zusammenhängende Fläche um einen Block als Ecken. Stufe 0 (genau): derselbe Block, höchstens eine Stufe
 * Höhenunterschied; 1: dieselbe Blockfamilie (Bretter, Treppen, Stufen …), höchstens zwei; 2 (grob): alles Land bis zum Wasser.
 * Dieselben Regeln stehen auf der Webseite (inselrand.js); die Prüfbeispiele sind in beiden Sprachen gleich.
 */
public final class Wand {
    static final int MOST = 250_000, MOST_LAND = 1_000_000, CORNERS = 400;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** Der oberste Block einer Spalte. */
    public record Cell(String block, int height, boolean water) {}

    public interface Cells {
        /** {@code null}: dort ist die Karte noch leer. */
        Cell at(int x, int z);
    }

    private Wand() {}

    static String family(String block) {
        String name = block.substring(block.indexOf(':') + 1);
        int slash = name.indexOf('/');
        if (slash >= 0) name = name.substring(0, slash);
        return name.replaceFirst("_(stairs|slab|planks|wall|fence|block)$", "");
    }

    private static boolean belongs(int level, Cell start, Cell from, Cell next) {
        if (next == null || next.water()) return false;
        if (level >= 2) return true;
        if (Math.abs(next.height() - from.height()) > (level == 0 ? 1 : 2)) return false;
        return level == 0 ? next.block().equals(start.block()) : family(next.block()).equals(family(start.block()));
    }

    private static long key(int x, int z) {
        return (long) x << 32 ^ z & 0xFFFFFFFFL;
    }

    /** Die Ecken des Rands {x, z}; {@code null}: Start ist Wasser oder leer, oder die Fläche ist zu groß. */
    public static List<int[]> find(Cells cells, int x, int z, int level) {
        Cell start = cells.at(x, z);
        if (start == null || start.water()) return null;
        int sides = level >= 2 ? 8 : 4, most = level >= 2 ? MOST_LAND : MOST;
        Set<Long> in = new HashSet<>();
        ArrayDeque<int[]> open = new ArrayDeque<>();
        in.add(key(x, z));
        open.push(new int[] {x, z});
        while (!open.isEmpty()) {
            int[] at = open.pop();
            Cell from = cells.at(at[0], at[1]);
            for (int i = 0; i < sides; i++) {
                int nx = at[0] + SIDES[i][0], nz = at[1] + SIDES[i][1];
                if (in.contains(key(nx, nz)) || !belongs(level, start, from, cells.at(nx, nz))) continue;
                in.add(key(nx, nz));
                if (in.size() > most) return null;
                open.push(new int[] {nx, nz});
            }
        }
        return fewer(outline(in));
    }

    /** Der äußere Rand einer Menge von Blöcken als Ecken (nur wo die Richtung wechselt). */
    static List<int[]> outline(Set<Long> cells) {
        // Kanten so gerichtet, dass das Innere rechts liegt; je Startecke die möglichen Ziele.
        Map<Long, List<int[]>> edges = new HashMap<>();
        for (long cell : cells) {
            int z = (int) cell, x = (int) ((cell ^ z & 0xFFFFFFFFL) >> 32);
            if (!cells.contains(key(x, z - 1))) edge(edges, x, z, x + 1, z);
            if (!cells.contains(key(x + 1, z))) edge(edges, x + 1, z, x + 1, z + 1);
            if (!cells.contains(key(x, z + 1))) edge(edges, x + 1, z + 1, x, z + 1);
            if (!cells.contains(key(x - 1, z))) edge(edges, x, z + 1, x, z);
        }
        List<int[]> best = new ArrayList<>();
        double largest = 0;
        while (!edges.isEmpty()) {
            long first = edges.keySet().iterator().next();
            int x = (int) ((first ^ (int) first & 0xFFFFFFFFL) >> 32), z = (int) first, rx = 0, rz = 0;
            List<int[]> corners = new ArrayList<>();
            double twice = 0;
            while (true) {
                List<int[]> to = edges.get(key(x, z));
                if (to == null) break;
                // Wo sich zwei Blöcke nur an einer Ecke berühren: zuerst nach links, damit beide zum selben Rand gehören.
                int pick = 0;
                if (to.size() > 1 && turn(rx, rz, to.get(1), x, z) < turn(rx, rz, to.get(0), x, z)) pick = 1;
                int[] next = to.remove(pick);
                if (to.isEmpty()) edges.remove(key(x, z));
                int dx = next[0] - x, dz = next[1] - z;
                if (dx != rx || dz != rz) corners.add(new int[] {x, z});
                twice += (double) x * next[1] - (double) next[0] * z;
                x = next[0];
                z = next[1];
                rx = dx;
                rz = dz;
            }
            if (Math.abs(twice) > largest) {
                largest = Math.abs(twice);
                best = corners;
            }
        }
        return canonical(best);
    }

    private static void edge(Map<Long, List<int[]>> edges, int x1, int z1, int x2, int z2) {
        edges.computeIfAbsent(key(x1, z1), k -> new ArrayList<>()).add(new int[] {x2, z2});
    }

    private static int turn(int rx, int rz, int[] to, int x, int z) {
        int cross = rx * (to[1] - z) - rz * (to[0] - x);
        return cross < 0 ? 0 : cross == 0 ? 1 : 2;
    }

    /** Ohne überflüssige Ecke auf einer Geraden, beginnend bei der nördlichsten, dann westlichsten. */
    private static List<int[]> canonical(List<int[]> corners) {
        List<int[]> out = new ArrayList<>(corners);
        for (int i = out.size() - 1; i >= 0 && out.size() > 3; i--) {
            int[] a = out.get((i + out.size() - 1) % out.size()), b = out.get(i), c = out.get((i + 1) % out.size());
            if (a[0] == b[0] && b[0] == c[0] || a[1] == b[1] && b[1] == c[1]) out.remove(i);
        }
        if (out.isEmpty()) return out;
        Comparator<int[]> order = Comparator.<int[]>comparingInt(p -> p[1]).thenComparingInt(p -> p[0]);
        int first = 0;
        for (int i = 1; i < out.size(); i++) if (order.compare(out.get(i), out.get(first)) < 0) first = i;
        java.util.Collections.rotate(out, -first);
        return out;
    }

    /** Zu viele Ecken: Zacken bis zu 1, 2, 4 … Blöcken glätten. */
    static List<int[]> fewer(List<int[]> corners) {
        List<int[]> out = corners;
        for (double off = 1; out.size() > CORNERS; off *= 2) {
            int far = 0;
            for (int i = 1; i < corners.size(); i++) if (distance(corners.get(i), corners.getFirst(), corners.getFirst()) > distance(corners.get(far), corners.getFirst(), corners.getFirst())) far = i;
            out = new ArrayList<>(thin(corners.subList(0, far + 1), off));
            List<int[]> back = new ArrayList<>(corners.subList(far, corners.size()));
            back.add(corners.getFirst());
            List<int[]> thinned = thin(back, off);
            out.addAll(thinned.subList(1, thinned.size() - 1));
        }
        return out;
    }

    private static List<int[]> thin(List<int[]> line, double off) {
        if (line.size() < 3) return line;
        int far = 0;
        double most = 0;
        for (int i = 1; i < line.size() - 1; i++) {
            double d = distance(line.get(i), line.getFirst(), line.getLast());
            if (d > most) {
                most = d;
                far = i;
            }
        }
        if (most <= off) return List.of(line.getFirst(), line.getLast());
        List<int[]> out = new ArrayList<>(thin(line.subList(0, far + 1), off));
        List<int[]> rest = thin(line.subList(far, line.size()), off);
        out.addAll(rest.subList(1, rest.size()));
        return out;
    }

    private static double distance(int[] p, int[] a, int[] b) {
        double dx = b[0] - a[0], dz = b[1] - a[1], length = dx * dx + dz * dz;
        double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dz) / length));
        return Math.hypot(p[0] - a[0] - t * dx, p[1] - a[1] - t * dz);
    }
}
