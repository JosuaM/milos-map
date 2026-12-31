package io.github.josuam.milosmap.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Rechnen mit Gebieten: Ringe aus Blockecken {x, z}. Ein Block gehört dazu, wenn seine Mitte darin liegt (gerade/ungerade, ein
 * Ring im Ring ist ein Loch). Dieselbe Regel gilt auf Webseite, Kartenserver und Stats-Server.
 */
public final class Areas {
    private Areas() {}

    public static boolean contains(List<List<int[]>> rings, int blockX, int blockZ) {
        double x = blockX + 0.5, z = blockZ + 0.5;
        boolean inside = false;
        for (List<int[]> ring : rings) {
            for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
                int[] a = ring.get(i), b = ring.get(j);
                if ((a[1] > z) != (b[1] > z) && x < a[0] + (z - a[1]) * (b[0] - a[0]) / (double) (b[1] - a[1])) inside = !inside;
            }
        }
        return inside;
    }

    /** Das umschließende Rechteck {x1, z1, x2, z2} der Ecken; {@code null} ohne Ecken. */
    public static int[] bounds(List<List<int[]>> rings) {
        int[] box = null;
        for (List<int[]> ring : rings) {
            for (int[] p : ring) {
                if (box == null) box = new int[] {p[0], p[1], p[0], p[1]};
                box[0] = Math.min(box[0], p[0]);
                box[1] = Math.min(box[1], p[1]);
                box[2] = Math.max(box[2], p[0]);
                box[3] = Math.max(box[3], p[1]);
            }
        }
        return box;
    }

    /** Die Fläche eines Rings in Blöcken (ohne Vorzeichen). */
    public static double size(List<int[]> ring) {
        double twice = 0;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
            twice += (double) ring.get(j)[0] * ring.get(i)[1] - (double) ring.get(i)[0] * ring.get(j)[1];
        }
        return Math.abs(twice) / 2;
    }

    /** Wo die Beschriftung steht: der Schwerpunkt des größten Rings. */
    public static double[] labelPoint(List<List<int[]>> rings) {
        List<int[]> most = rings.getFirst();
        for (List<int[]> ring : rings) if (size(ring) > size(most)) most = ring;
        double twice = 0, x = 0, z = 0;
        int[] origin = most.getFirst();
        for (int i = 0, j = most.size() - 1; i < most.size(); j = i++) {
            double ax = most.get(j)[0] - origin[0], az = most.get(j)[1] - origin[1];
            double bx = most.get(i)[0] - origin[0], bz = most.get(i)[1] - origin[1];
            double cross = ax * bz - bx * az;
            twice += cross;
            x += (ax + bx) * cross;
            z += (az + bz) * cross;
        }
        if (twice == 0) return new double[] {origin[0], origin[1]};
        return new double[] {origin[0] + x / (3 * twice), origin[1] + z / (3 * twice)};
    }

    /** Eine Kopie, deren Ecken man ändern darf. */
    public static List<List<int[]>> copy(List<List<int[]>> rings) {
        List<List<int[]>> out = new ArrayList<>();
        for (List<int[]> ring : rings) {
            List<int[]> points = new ArrayList<>();
            for (int[] p : ring) points.add(p.clone());
            out.add(points);
        }
        return out;
    }
}
