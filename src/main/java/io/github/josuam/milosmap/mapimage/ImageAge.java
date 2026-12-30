package io.github.josuam.milosmap.mapimage;

import static io.github.josuam.milosmap.mapimage.MapTextures.*;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.Light;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;

/** Ob ein gezeichnetes Kartenbild noch dem Stand der Karte entspricht. */
final class ImageAge {
    private ImageAge() {}

    /**
     * Zählerstand von allem, was in dieses Bild hineinwirkt: die eigene Fläche und, wo Schatten und Gelände über den Rand
     * reichen, ein Streifen ringsum (die Sonne steht im Nordwesten). Ändert sich anderswo etwas, bleibt das Bild, wie es ist.
     */
    static long changes(MapStore store, Key key) {
        boolean tile = key.px() == 0, lit = Settings.lightingOn();
        int side = tile ? Region.SIZE : pieceBlocks(key.px()), x = key.rx() * side, z = key.rz() * side;
        int before = 0, after = 0;
        if (!tile || key.lod() == 1 && lit) {
            before = lit ? Light.margin(Settings.shadowLength) : ImageRenderer.MAX_SHADOW_REACH;
            after = lit ? Light.margin(Settings.shadowLength) : 0; // die Morgensonne wirft von Osten
        }
        long sum = store.changes(key.dimension(), x - before, z - before, x + side - 1 + after, z + side - 1 + after);
        if (key.raised()) sum += store.pillarChanges(key.dimension(), x - 1, z - 1, x + side, z + side); // samt den Nachbarn an der Kante
        return sum;
    }

    /** Auf welcher Höhe diese Ebene gerade aufgeschnitten ist; 0: gar nicht. Ändert sie sich, wird sofort neu gezeichnet. */
    static int cut(String layer) { return Names.isCut(layer) ? Names.cutAt(layer) : 0; }

    /** Ob sich seit dem Zeichnen etwas geändert hat, das im Bild zu sehen ist. Steht alles still, kostet die Frage nichts. */
    static boolean outOfDate(MapStore store, Key key, Entry e) {
        long all = Region.changes();
        if (e.state >= 0 && e.checked == all) return false;
        if (changes(store, key) != e.state) return true;
        e.checked = all;
        return false;
    }

    /** Eine Kachel, die es nicht gab, wird erst wieder gefragt, wenn sich dort etwas tut; eine nur unlesbare nach einer Pause. */
    static void wake(MapStore store, Key key, Entry e, long now) {
        if (!e.empty) return;
        boolean unreadable = e.failedReads >= 3;
        if (unreadable ? now - e.computedAt > 10_000_000_000L : outOfDate(store, key, e)) {
            e.empty = false;
            e.failedReads = 0;
        }
    }
}
