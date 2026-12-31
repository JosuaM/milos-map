package io.github.josuam.milosmap.areas;

import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Palette;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.core.Wand;
import java.util.HashMap;
import java.util.Map;

/** Die aufgenommene Karte als Feld für den Zauberstab: je Spalte das Oberste. Nur für einen Rechenfaden. */
final class MapCells implements Wand.Cells {
    private final MapStore store;
    private final String layer;
    private final Map<Long, Region> regions = new HashMap<>();

    MapCells(MapStore store, String layer) {
        this.store = store;
        this.layer = layer;
    }

    @Override
    public Wand.Cell at(int x, int z) {
        int rx = Math.floorDiv(x, Region.SIZE), rz = Math.floorDiv(z, Region.SIZE);
        long key = (long) rx << 32 ^ rz & 0xFFFFFFFFL;
        if (!regions.containsKey(key)) regions.put(key, store.viewRegion(layer, rx, rz));
        Region region = regions.get(key);
        if (region == null) return null;
        int i = Region.index(x, z);
        for (int level = 0; level < Region.LAYERS; level++) {
            Palette.Entry entry = store.palette.get(region.paletteId[level][i] & 0xFFFF);
            if (entry != null) return new Wand.Cell(entry.blockName(), region.height[level][i], entry.isWater());
        }
        return null;
    }
}
