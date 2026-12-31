package io.github.josuam.milosmap.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Die gerade geladenen und gelesenen Chunks je Ebene: Dort zeigt auch die Karte mit Gemeinschaftskarte den eigenen Stand, denn den
 * siehst du eben selbst. So stehen eigene Änderungen sofort da und nicht erst, wenn der Kartenserver sie zurückschickt. Überall sonst
 * gilt, was der Server weiß. Geschrieben vom Spielthread, gelesen von den Rechenfäden.
 */
public final class LiveChunks {
    private static final int ACROSS = Region.SIZE / 16;

    /** Die Chunks einer Kachel, ein Bit je Chunk. */
    static final class Tile {
        private final String layer;
        private final int rx, rz;
        private final long[] bits = new long[ACROSS * ACROSS / 64];
        volatile int count, revision;

        private Tile(String layer, int rx, int rz) {
            this.layer = layer;
            this.rx = rx;
            this.rz = rz;
        }

        private synchronized void copy(long[] to) { System.arraycopy(bits, 0, to, 0, bits.length); }

        private synchronized boolean set(int chunk, boolean on) {
            long bit = 1L << chunk;
            if ((bits[chunk >> 6] & bit) != 0 == on) return false;
            bits[chunk >> 6] ^= bit;
            count += on ? 1 : -1;
            revision++;
            return true;
        }
    }

    private final MapStore store;
    private final Map<String, Tile> tiles = new ConcurrentHashMap<>();

    LiveChunks(MapStore store) { this.store = store; }

    private static String key(String layer, int rx, int rz) { return layer + "/" + rx + "/" + rz; }

    Tile tile(String layer, int rx, int rz) { return tiles.get(key(layer, rx, rz)); }

    /** Der Chunk {@code cx, cz} der eigenen Ebene ist geladen und gelesen ({@code on}) oder nicht mehr. */
    public void set(String layer, int cx, int cz, boolean on) {
        int rx = cx >> 5, rz = cz >> 5;
        String key = key(layer, rx, rz);
        Tile tile = on ? tiles.computeIfAbsent(key, k -> new Tile(layer, rx, rz)) : tiles.get(key);
        if (tile != null && tile.set((cz & (ACROSS - 1)) * ACROSS + (cx & (ACROSS - 1)), on)) store.liveChanged(layer, cx, cz);
    }

    /** Nichts ist mehr sicher gesehen (andere Dimension, die Aufnahme stand): Wieder gilt der Server. */
    public void clear() {
        long[] bits = new long[ACROSS * ACROSS / 64];
        for (Tile tile : tiles.values()) {
            if (tile.count == 0) continue;
            tile.copy(bits);
            for (int chunk = 0; chunk < ACROSS * ACROSS; chunk++) {
                if ((bits[chunk >> 6] >>> chunk & 1) != 0) set(tile.layer, tile.rx * ACROSS + chunk % ACROSS, tile.rz * ACROSS + chunk / ACROSS, false);
            }
        }
    }

    /**
     * Die eigene Kachel mit jeder Säule der Gemeinschaftskarte darauf, außer in den gerade gesehenen Chunks. {@code into}: eine frühere
     * Zusammenlegung derselben Kachel, die wieder gefüllt wird (sonst entstehen beim Bauen je Neuzeichnen 6 MB), oder {@code null}.
     */
    static Region merge(Region mine, Region shared, Tile live, Region into) {
        Region out = into != null ? into : new Region(mine.rx, mine.rz);
        long[] seen = new long[ACROSS * ACROSS / 64];
        if (live != null) live.copy(seen);
        for (int i = 0; i < Region.CELLS; i++) {
            int chunk = (i / Region.SIZE >> 4) * ACROSS + (i % Region.SIZE >> 4);
            boolean own = !shared.isKnown(i) || (seen[chunk >> 6] >>> chunk & 1) != 0 && mine.isKnown(i);
            Region from = own ? mine : shared;
            for (int l = 0; l < Region.LAYERS; l++) {
                out.paletteId[l][i] = from.paletteId[l][i];
                out.height[l][i] = from.height[l][i];
                out.tint[l][i] = from.tint[l][i];
            }
        }
        out.version = mine.version + shared.version;
        return out;
    }
}
