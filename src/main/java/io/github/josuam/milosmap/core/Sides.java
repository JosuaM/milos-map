package io.github.josuam.milosmap.core;

/**
 * Die Blockseiten beim nahen Heranzoomen: Die Karte blickt dann ganz leicht von Südosten, höhere Blöcke zeigen ihre Süd- und
 * Ostseite. Die Oberseiten bleiben, wo sie sind (jeder Block liegt weiter genau auf seinen Koordinaten); die Seite verdeckt
 * einen schmalen Streifen des tieferen Bodens daneben. Die Webkarte rechnet dasselbe ({@code s26map/licht.js}).
 */
public final class Sides {
    /** So breit erscheint ein Block Höhe: nach Süden und nach Osten, in Blöcken. */
    public static final float SOUTH = 0.15f, EAST = 0.10f;
    /** Mehr Blöcke Höhe werden nicht gezeigt: sonst verschwänden Wege und Truhen neben hohen Wänden. */
    public static final int MOST = 3;
    /** Helligkeit der Seiten wie im Spiel, und je Block Tiefe etwas dunkler. */
    public static final float LIGHT_SOUTH = 0.80f, LIGHT_EAST = 0.62f, DEEPER = 0.07f;
    /** Ab so vielen Bildpunkten je Block. */
    public static final int FROM = 8;

    private Sides() {}

    static boolean shown(float near) { return near >= 0.7f; }

    static float reachSouth(float over) { return over <= 0 ? 0 : Math.min(MOST, over) * SOUTH; }

    static float reachEast(float over) { return over <= 0 ? 0 : Math.min(MOST, over) * EAST; }

    /** Die getroffene Seite: welcher Nachbar (dx, dz), ob Ostseite, Tiefe unter dessen Oberkante und Stelle längs der Kante. */
    static final class Hit {
        int dx, dz;
        boolean east;
        float depth, along;
    }

    /**
     * Welche Seite am Punkt {@code u, v} des Blocks zu sehen ist. {@code north}, {@code west}, {@code corner}: um wie viel die
     * Nachbarn im Norden, Westen und Nordwesten höher sind (höchstens 0: nicht höher).
     */
    static boolean hit(float u, float v, float north, float west, float corner, Hit out) {
        float southDepth = v / SOUTH, eastDepth = u / EAST;
        // Vom Betrachter aus kommt zuerst die Kante mit der kleineren Tiefe.
        for (int turn = 0; turn < 2; turn++) {
            boolean east = turn == 0 == eastDepth < southDepth;
            float depth = east ? eastDepth : southDepth;
            if (depth >= MOST) return false;
            float along = east ? v - SOUTH * depth : u - EAST * depth;
            float over = along < 0 ? corner : east ? west : north;
            if (over <= depth) continue;
            out.east = east;
            out.depth = depth;
            out.along = along < 0 ? along + 1 : along;
            out.dx = east || along < 0 ? -1 : 0;
            out.dz = !east || along < 0 ? -1 : 0;
            return true;
        }
        return false;
    }
}
