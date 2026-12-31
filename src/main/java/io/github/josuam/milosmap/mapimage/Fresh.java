package io.github.josuam.milosmap.mapimage;

import static io.github.josuam.milosmap.mapimage.MapTextures.*;
import io.github.josuam.milosmap.core.Region;

/**
 * Wo sich gerade etwas getan hat, das man sofort sehen will: was du selbst setzt oder abbaust und neu geladene Chunks. Bilder dort
 * werden gleich neu gezeichnet; alle anderen weiter höchstens alle {@link MapTextures#REDRAW_PAUSE}. Nur im Spielthread.
 */
public final class Fresh {
    /** Zwischen zwei Zeichnungen desselben Bilds mindestens so lange. */
    private static final long LEAST = 80_000_000L;
    /** Und so viel länger als das Zeichnen selbst: Ein teures Bild füllt so nie mehr als einen Teil eines Rechenfadens. */
    private static final int BREATH = 3;
    /** So weit über den Rand wirken Schatten und Gelände in ein Bild hinein. */
    private static final int MARGIN = 32;
    private static final int KEPT = 256;

    private static final int[] xs = new int[KEPT], zs = new int[KEPT];
    private static final long[] at = new long[KEPT];
    private static int next, used;

    private Fresh() {}

    /** Bei den Blöcken {@code x, z} ist eben Neues zu sehen. */
    public static void mark(int x, int z) {
        xs[next] = x;
        zs[next] = z;
        at[next] = System.nanoTime();
        next = (next + 1) % KEPT;
        if (used < KEPT) used++;
    }

    /** Ob seit {@code since} etwas in der Fläche dieses Bilds markiert wurde. */
    static boolean since(Key key, long since) {
        int side = key.px() == 0 ? Region.SIZE : pieceBlocks(key.px());
        int x0 = key.rx() * side - MARGIN, z0 = key.rz() * side - MARGIN, x1 = x0 + side + 2 * MARGIN, z1 = z0 + side + 2 * MARGIN;
        for (int n = 0, i = next; n < used; n++) {
            i = (i + KEPT - 1) % KEPT; // das Jüngste zuerst
            if (at[i] - since < 0) return false;
            if (xs[i] >= x0 && xs[i] < x1 && zs[i] >= z0 && zs[i] < z1) return true;
        }
        return false;
    }

    /** Wie lange ein veraltetes Bild noch warten muss; {@code took}: was sein letztes Zeichnen gekostet hat. */
    static long pause(boolean fresh, long took, long otherwise) {
        return fresh ? Math.min(otherwise, Math.max(LEAST, BREATH * took)) : otherwise;
    }
}
