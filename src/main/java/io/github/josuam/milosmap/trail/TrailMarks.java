package io.github.josuam.milosmap.trail;

import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.feature.MapView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Die Blöcke, Kisten und Tode der Spur als Felder auf dem Boden: nah dran genau ein Block je Feld, weit weg mehrere in einem
 * gemeinsamen Raster. So überlappt nichts, und auch tausende Einträge kosten je Bild nur die sichtbaren Felder.
 */
final class TrailMarks {
    /** So viele Bildpunkte soll ein Feld mindestens breit sein. */
    private static final double LEAST = 4;

    private final Map<Long, History.Entry> cells = new HashMap<>();
    private Object of;
    private int changes, block = 1;

    /** Baut das Raster neu, wenn sich die Einträge, die Ebene oder die Stufe des Zooms geändert haben. Der neueste Eintrag gewinnt. */
    void update(List<History.Entry> entries, Object source, int changed, double pixelsPerBlock, Predicate<History.Entry> here) {
        int size = 1;
        while (size * pixelsPerBlock < LEAST && size < 1 << 12) size *= 2;
        Object key = List.of(System.identityHashCode(source), changed, size);
        if (key.equals(of)) return;
        of = key;
        block = size;
        cells.clear();
        for (History.Entry e : entries) {
            if (!e.type().equals(History.MOVE) && here.test(e)) cells.put(key(Math.floorDiv(e.x(), size), Math.floorDiv(e.z(), size)), e);
        }
    }

    void clear() {
        of = null;
        cells.clear();
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    void draw(GuiGraphicsExtractor g, MapView view) {
        Quads quads = new Quads(g);
        cells.forEach((key, e) -> {
            double x = (int) (key >> 32) * (double) block, z = (int) (long) key * (double) block;
            double[] a = view.place(x, z), c = view.place(x + block, z + block);
            if (c[0] < 0 || c[1] < 0 || a[0] > view.width() || a[1] > view.height()) return;
            double[] b = view.place(x, z + block), d = view.place(x + block, z);
            int color = TrailFeature.color(e);
            // Unsicheres blasser; nah dran trennt ein dunkler Rand die Blöcke.
            if (e.unsure()) color = color & 0x00FFFFFF | 0x80000000;
            if (c[0] - a[0] >= 6) {
                quads.area(a, b, c, d, 0xFF000000);
                double[] in = {0.75, 0.75};
                quads.area(new double[] {a[0] + in[0], a[1] + in[1]}, new double[] {b[0] + in[0], b[1] - in[1]},
                        new double[] {c[0] - in[0], c[1] - in[1]}, new double[] {d[0] - in[0], d[1] + in[1]}, color);
            } else {
                quads.area(a, b, c, d, color);
            }
        });
        quads.draw(g);
    }

    /** Der Eintrag des Felds an dieser Stelle der Karte, oder {@code null}. */
    History.Entry at(double blockX, double blockZ) {
        return cells.get(key(Math.floorDiv((int) Math.floor(blockX), block), Math.floorDiv((int) Math.floor(blockZ), block)));
    }
}
