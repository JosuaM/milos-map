package io.github.josuam.milosmap.core;

/**
 * Trägt Wasser nach, wo es fehlen muss: Aus Xaero übernommene Spalten kennen keines unter Seerosen (sie lägen auf Sand oder Erde)
 * und keines um Seegras und Tang in Ufernähe, denn die gibt es nur im Wasser. Dieselbe Regel wie auf der Webseite
 * ({@code s26map/kacheldaten.js}). Nur im Speicher beim Laden, so gilt sie auch für längst Aufgezeichnetes.
 */
final class Waters {
    private static final int WATER_COLOR = 0x3F76E4;

    private Waters() {}

    static Region add(Region region, Palette palette) {
        if (region == null) return null;
        int water = palette.waterId();
        if (water == 0) return region;
        byte[] kinds = new byte[1 << 16];
        int color = WATER_COLOR;
        int bottom = Region.LAYERS - 1;
        for (int i = 0; i < Region.CELLS; i++) {
            int top = region.paletteId[0][i] & 0xFFFF;
            if (top == 0) continue;
            byte kind = kind(palette, kinds, top);
            int second = region.paletteId[1][i] & 0xFFFF;
            if (kind == WET) {
                if (palette.showsWater(top, 1)) color = region.tint[0][i];
                continue;
            }
            if (kind == OTHER || second != 0 && kind(palette, kinds, second) == WET || kind == LILY && second != 0) continue;
            int height = region.height[0][i];
            if (kind == PLANT) {
                region.paletteId[1][i] = (short) top;
                region.height[1][i] = (short) height;
                region.tint[1][i] = region.tint[0][i];
                region.paletteId[0][i] = (short) water;
                region.tint[0][i] = color;
            } else {
                region.paletteId[1][i] = (short) water;
                region.height[1][i] = (short) (height - 1);
                region.tint[1][i] = color;
                region.height[bottom][i] = (short) Math.min(region.height[bottom][i], height - 6);
            }
        }
        return region;
    }

    private static final byte OTHER = 1, PLANT = 2, LILY = 3, WET = 4;

    private static byte kind(Palette palette, byte[] kinds, int id) {
        if (kinds[id] != 0) return kinds[id];
        Palette.Entry entry = palette.get(id);
        String name = entry == null ? "" : entry.blockName();
        return kinds[id] = entry != null && (entry.isWater() || name.endsWith(":ice") || name.endsWith("_ice")) ? WET
                : name.endsWith("seagrass") || name.endsWith(":kelp") || name.endsWith(":kelp_plant") ? PLANT
                : name.equals("minecraft:lily_pad") ? LILY : OTHER;
    }
}
