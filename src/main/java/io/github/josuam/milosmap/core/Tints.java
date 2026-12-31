package io.github.josuam.milosmap.core;


/**
 * Biome colours of grass, leaves and water. The map stores the colour of the biome of every column as it is; blending between
 * biomes happens here, when drawing. So a chunk whose neighbours had not arrived yet never leaves a visible square behind.
 */
public final class Tints {
    /** How many blocks to each side take part in the blending (the game blends over 2 by default). */
    public static final int RADIUS = 3;

    private Tints() {}

    /** Die Kachel zu einer Blockstelle, oder {@code null}. Eigene Schnittstelle: ohne Hilfsobjekte für jede Zahl. */
    public interface Tiles {
        Region at(int x, int z);
    }

    /**
     * Die Farbe dieser Säule und Schicht, gemittelt mit den Nachbarsäulen, die denselben Block zeigen.
     * {@code regions} nennt die Kachel einer Blockstelle. Liegt die ganze Umgebung in der eigenen Kachel, wird sie direkt
     * gelesen: diese Schleife läuft für jeden bunten Block eines Kartenbilds 49-mal.
     */
    public static int blended(Tiles regions, Region home, int x, int z, int layer) {
        int i = Region.index(x, z);
        int id = home.paletteId[layer][i], tint = home.tint[layer][i];
        if (tint == 0xFFFFFF) return tint; // nicht vom Biom gefärbt
        int r = 0, g = 0, b = 0, n = 0;
        int lx = x & (Region.SIZE - 1), lz = z & (Region.SIZE - 1);
        if (lx >= RADIUS && lz >= RADIUS && lx < Region.SIZE - RADIUS && lz < Region.SIZE - RADIUS
                && Math.floorDiv(x, Region.SIZE) == home.rx && Math.floorDiv(z, Region.SIZE) == home.rz) {
            short[] ids = home.paletteId[layer];
            int[] tints = home.tint[layer];
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                for (int j = i + dz * Region.SIZE - RADIUS, end = j + 2 * RADIUS; j <= end; j++) {
                    if (ids[j] != id) continue;
                    int t = tints[j];
                    if (t == 0xFFFFFF) continue; // dort fehlt der Biomton (wie die Webseite)
                    r += (t >> 16) & 255;
                    g += (t >> 8) & 255;
                    b += t & 255;
                    n++;
                }
            }
        } else {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                    Region region = regions.at(x + dx, z + dz);
                    if (region == null) continue;
                    int j = Region.index(x + dx, z + dz);
                    if (region.paletteId[layer][j] != id) continue;
                    int t = region.tint[layer][j];
                    if (t == 0xFFFFFF) continue;
                    r += (t >> 16) & 255;
                    g += (t >> 8) & 255;
                    b += t & 255;
                    n++;
                }
            }
        }
        return n == 0 ? tint : ((r / n) << 16) | ((g / n) << 8) | (b / n);
    }

    /** Kantenlänge der Felder, in denen {@link Fields} die Farben auf einmal bestimmt. */
    static final int FIELD = 16;

    /**
     * Die gemischten Farben einer Kachel, Feld für Feld. Fast überall hat ein Block ringsum nur eine Biomfarbe, dann ist sie
     * schon die gemischte: das zeigt ein Blick auf das Feld samt Rand. Nur an Biomgrenzen wird je Säule gemischt.
     */
    static final class Fields {
        private final Region region;
        private final int[] seen, first;
        private int round;

        Fields(Region region, Palette palette) {
            this.region = region;
            seen = new int[palette.size()];
            first = new int[seen.length];
        }

        /** Füllt {@code out} (FIELD × FIELD) für das Feld ab {@code x0, z0} (Blöcke in der Kachel). */
        void read(int layer, int x0, int z0, int[] out) {
            short[] ids = region.paletteId[layer];
            int[] tints = region.tint[layer];
            int now = ++round; // seen[id]: now = bisher eine Farbe, -now = mehrere, alles andere = in diesem Feld noch nicht gesehen
            int x1 = Math.min(Region.SIZE, x0 + FIELD + RADIUS), z1 = Math.min(Region.SIZE, z0 + FIELD + RADIUS);
            int lastId = 0, lastTint = 0; // meist steht nebenan dasselbe: dann ist nichts zu tun
            for (int z = Math.max(0, z0 - RADIUS); z < z1; z++) {
                for (int j = z * Region.SIZE + Math.max(0, x0 - RADIUS), end = z * Region.SIZE + x1; j < end; j++) {
                    int id = ids[j];
                    if (id == 0) continue;
                    int tint = tints[j];
                    if (id == lastId && tint == lastTint || id >= seen.length) continue;
                    lastId = id;
                    lastTint = tint;
                    if (seen[id] == now) {
                        if (first[id] != tint) seen[id] = -now;
                    } else if (seen[id] != -now) {
                        seen[id] = now;
                        first[id] = tint;
                    }
                }
            }
            for (int z = 0; z < FIELD; z++) {
                for (int x = 0; x < FIELD; x++) {
                    int id = ids[(z0 + z) * Region.SIZE + x0 + x];
                    if (id == 0) continue;
                    out[z * FIELD + x] = id < seen.length && seen[id] == now ? first[id]
                            : blended(this::own, region, region.rx * Region.SIZE + x0 + x, region.rz * Region.SIZE + z0 + z, layer);
                }
            }
        }

        /** Über den Rand der Kachel hinaus wird nicht gemischt. */
        private Region own(int x, int z) {
            return Math.floorDiv(x, Region.SIZE) == region.rx && Math.floorDiv(z, Region.SIZE) == region.rz ? region : null;
        }
    }
}
