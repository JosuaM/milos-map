package io.github.josuam.milosmap.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Ecken für Gebiete aus dem, was man auf der Karte zieht (Blockecken {x, z}): Rechteck, Freihand-Zug geglättet und Kanten als
 * Stufen aus waagerechten und senkrechten Stücken.
 */
public final class Outlines {
    /** Mehr Ecken nimmt der Kartenserver je Gebiet nicht. */
    public static final int MOST = 1500;
    /** So lang ist eine Stufe mindestens: kleiner sähe man sie auf der Karte nicht. */
    static final int STEP = 4;

    private Outlines() {}

    /** Das Rechteck um die Blöcke von der einen bis zur anderen Ecke (beide eingeschlossen). */
    public static List<int[]> box(int x1, int z1, int x2, int z2) {
        int left = Math.min(x1, x2), top = Math.min(z1, z2), right = Math.max(x1, x2) + 1, bottom = Math.max(z1, z2) + 1;
        return new ArrayList<>(List.of(new int[] {left, top}, new int[] {right, top}, new int[] {right, bottom}, new int[] {left, bottom}));
    }

    /** Ein von Hand gezogener Zug als Ring: ohne Zittern und nie mehr Ecken als erlaubt; leer, wenn er keine Fläche umschließt. */
    public static List<int[]> freehand(List<int[]> drawn) {
        List<int[]> points = distinct(drawn);
        for (double off = 1; points.size() >= 3; off *= 2) {
            List<int[]> thinned = thin(points, off);
            if (thinned.size() <= MOST) return thinned.size() >= 3 && Areas.size(thinned) >= 1 ? thinned : List.of();
        }
        return List.of();
    }

    /** Jede schräge Kante wird zur Treppe; die Stufen liegen außen, die Fläche wird also nie kleiner als gezeichnet. */
    public static List<int[]> stairs(List<int[]> ring) {
        if (ring.size() < 3) return ring;
        List<int[]> corners = distinct(ring);
        int side = outside(corners);
        for (double off = 1;; off *= 2) {
            for (int step = STEP; step <= 1 << 20; step *= 2) {
                List<int[]> out = new ArrayList<>();
                for (int i = 0; i < corners.size(); i++) edge(out, corners.get(i), corners.get((i + 1) % corners.size()), step, side);
                out = straightened(out, true);
                if (out.size() <= MOST) return out;
            }
            corners = thin(corners, off);
        }
    }

    /** Derselbe Weg für eine offene Linie (Vorschau beim Klicken), ohne Grenze. */
    public static List<int[]> stairPath(List<int[]> line, List<int[]> ring) {
        List<int[]> out = new ArrayList<>();
        int side = ring.size() < 3 ? 1 : outside(ring);
        for (int i = 0; i + 1 < line.size(); i++) edge(out, line.get(i), line.get(i + 1), STEP, side);
        if (!line.isEmpty()) out.add(line.getLast());
        return straightened(out, false);
    }

    /** Das Vorzeichen der Umlaufrichtung. */
    private static int outside(List<int[]> ring) {
        double twice = 0;
        for (int i = 0; i < ring.size(); i++) {
            int[] a = ring.get(i), b = ring.get((i + 1) % ring.size());
            twice += (double) a[0] * b[1] - (double) b[0] * a[1];
        }
        return twice < 0 ? -1 : 1;
    }

    /** Die Kante von {@code a} bis vor {@code b}. */
    private static void edge(List<int[]> out, int[] a, int[] b, int step, int side) {
        out.add(a);
        int dx = b[0] - a[0], dz = b[1] - a[1];
        if (dx == 0 || dz == 0) return;
        int count = Math.max(1, (Math.min(Math.abs(dx), Math.abs(dz)) + step - 1) / step);
        int[] last = a;
        for (int i = 1; i <= count; i++) {
            int[] next = i == count ? b : new int[] {a[0] + (int) Math.round((double) dx * i / count), a[1] + (int) Math.round((double) dz * i / count)};
            if (next[0] != last[0] && next[1] != last[1]) {
                boolean alongFirst = (long) (next[0] - last[0]) * (next[1] - last[1]) * side > 0;
                out.add(alongFirst ? new int[] {next[0], last[1]} : new int[] {last[0], next[1]});
            }
            if (i < count) out.add(next);
            last = next;
        }
    }

    private static List<int[]> distinct(List<int[]> points) {
        List<int[]> out = new ArrayList<>();
        for (int[] p : points) if (out.isEmpty() || !same(out.getLast(), p)) out.add(p);
        if (out.size() > 1 && same(out.getFirst(), out.getLast())) out.removeLast();
        return out;
    }

    private static boolean same(int[] a, int[] b) {
        return a[0] == b[0] && a[1] == b[1];
    }

    /** Ohne doppelte Ecken und ohne Ecken mitten auf einer Geraden. */
    private static List<int[]> straightened(List<int[]> points, boolean closed) {
        List<int[]> out = new ArrayList<>(points.size());
        for (int[] p : points) {
            if (!out.isEmpty() && same(out.getLast(), p)) continue;
            while (out.size() > 1 && inLine(out.get(out.size() - 2), out.getLast(), p)) out.removeLast();
            out.add(p);
        }
        while (closed && out.size() > 3 && (same(out.getFirst(), out.getLast()) || inLine(out.get(out.size() - 2), out.getLast(), out.getFirst()))) {
            out.removeLast();
        }
        while (closed && out.size() > 3 && inLine(out.getLast(), out.getFirst(), out.get(1))) out.removeFirst();
        return out;
    }

    private static boolean inLine(int[] a, int[] b, int[] c) {
        return a[0] == b[0] && b[0] == c[0] || a[1] == b[1] && b[1] == c[1];
    }

    /** Ein geschlossener Ring, Zacken bis {@code off} Blöcke geglättet. */
    private static List<int[]> thin(List<int[]> ring, double off) {
        if (ring.size() < 4) return ring;
        int[] first = ring.getFirst();
        int far = 1;
        for (int i = 2; i < ring.size(); i++) if (length(first, ring.get(i)) > length(first, ring.get(far))) far = i;
        List<int[]> out = new ArrayList<>(Wand.thin(ring.subList(0, far + 1), off));
        List<int[]> back = new ArrayList<>(ring.subList(far, ring.size()));
        back.add(first);
        List<int[]> thinned = Wand.thin(back, off);
        out.addAll(thinned.subList(1, thinned.size() - 1));
        return out;
    }

    private static double length(int[] a, int[] b) {
        return Math.hypot((double) a[0] - b[0], (double) a[1] - b[1]);
    }
}
