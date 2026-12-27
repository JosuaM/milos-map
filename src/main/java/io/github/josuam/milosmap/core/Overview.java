package io.github.josuam.milosmap.core;

/** The overview map shown in the game: one pixel per block (or coarser), colours only, with simple relief. */
public final class Overview {
    /** Steigt, wenn sich die Farben der Übersicht ändern: abgelegte Bilder werden dann neu gezeichnet (und bis dahin noch gezeigt). */
    public static final int LOOK = 4;

    private Overview() {}

    /** Höhen der Nachbarkacheln für die Beleuchtung; {@code dx, dz} von -1 bis 1. {@code null}: keine Kachel. */
    public interface Neighbours {
        short[] heights(int dx, int dz);
    }

    /** Beleuchtung an: die Schatten-Regler und, für die volle Auflösung, die Höhen ringsum. */
    public record Shading(int strength, int length, Neighbours around) {}

    /** ARGB per block of the tile; unknown blocks are 0 (transparent). */
    public static int[] colors(Region region, Textures textures) {
        return colors(region, textures, 1, null);
    }

    public static int[] colors(Region region, Textures textures, int factor) {
        return colors(region, textures, factor, null);
    }

    /**
     * ARGB of the tile with {@code factor × factor} blocks per pixel, computed directly in the small resolution: a few
     * columns of every cell stand for the whole cell, and the biome colours are not blended (invisible at this scale).
     * That is many times faster than drawing every block and merging afterwards; zoomed far out it looks the same.
     * {@code shading}: mit {@link Light} beleuchtet; {@code null}: nur das einfache Relief.
     */
    public static int[] colors(Region region, Textures textures, int factor, Shading shading) {
        Palette palette = textures.palette();
        int f = Math.max(1, factor), n = Region.SIZE / f;
        int[] out = new int[n * n];
        boolean full = f == 1;
        float[] levels = shading == null || full ? null : new float[n * n];
        // Vier Säulen je Bildpunkt genügen bei 4 × 4 (und kosten nur ein Viertel); bei 16 × 16 sind es sechzehn.
        int stride = f == 4 ? 2 : Math.max(1, f / 4);
        if (full) blocks(region, palette, textures, shading == null, out);
        else for (int oz = 0; oz < n; oz++) {
            for (int ox = 0; ox < n; ox++) {
                int sumR = 0, sumG = 0, sumB = 0, count = 0, level = 0;
                for (int sz = 0; sz < f; sz += stride) {
                    for (int sx = 0; sx < f; sx += stride) {
                        int c = column(region, palette, textures, ox * f + sx, oz * f + sz, region.tint, (oz * f + sz) * Region.SIZE + ox * f + sx, shading == null);
                        if (c == 0) continue;
                        sumR += (c >> 16) & 255;
                        sumG += (c >> 8) & 255;
                        sumB += c & 255;
                        if (levels != null) level += region.surfaceHeight((oz * f + sz) * Region.SIZE + ox * f + sx, palette);
                        count++;
                    }
                }
                if (count > 0) out[oz * n + ox] = 0xFF000000 | ((sumR / count) << 16) | ((sumG / count) << 8) | (sumB / count);
                // Im Kleinen zählen Höhen gedämpft, sonst wird aus jedem Hügel ein Gebirge.
                if (levels != null) levels[oz * n + ox] = count > 0 ? (float) (level / (double) count / Math.sqrt(f)) : Float.NaN;
            }
        }
        if (shading != null) light(region, palette, out, levels, n, shading);
        return out;
    }

    /** Jeder Block ein Bildpunkt, die Biomfarben mit den Nachbarn gemischt. */
    private static void blocks(Region region, Palette palette, Textures textures, boolean relief, int[] out) {
        Tints.Fields fields = new Tints.Fields(region, palette);
        int side = Tints.FIELD;
        int[][] tints = new int[Region.LAYERS][side * side];
        for (int z0 = 0; z0 < Region.SIZE; z0 += side) {
            for (int x0 = 0; x0 < Region.SIZE; x0 += side) {
                for (int layer = 0; layer < Region.LAYERS; layer++) fields.read(layer, x0, z0, tints[layer]);
                for (int z = 0; z < side; z++) {
                    for (int x = 0; x < side; x++) {
                        out[(z0 + z) * Region.SIZE + x0 + x] = column(region, palette, textures, x0 + x, z0 + z, tints, z * side + x, relief);
                    }
                }
            }
        }
    }

    /**
     * Beleuchtet das fertige Bild. In voller Auflösung mit den Nachbarkacheln; vergröbert wird das Gelände über den Rand
     * hinaus gerade fortgesetzt (gespiegelt um den Randwert), damit Hänge an der Kachelgrenze ihre Neigung behalten.
     */
    private static void light(Region region, Palette palette, int[] out, float[] levels, int n, Shading shading) {
        int margin = Light.margin(shading.length()), side = n + 2 * margin;
        float[] grid = new float[side * side];
        if (levels == null) {
            short[][] tiles = new short[9][];
            tiles[4] = heights(region, palette);
            for (int i = 0; i < 9; i++) if (i != 4 && shading.around() != null) tiles[i] = shading.around().heights(i % 3 - 1, i / 3 - 1);
            for (int z = -margin; z < n + margin; z++) {
                int row = (Math.floorDiv(z, n) + 1) * 3, line = Math.floorMod(z, n) * n, to = (z + margin) * side;
                for (int x = -margin; x < n + margin; ) {
                    int tileX = Math.floorDiv(x, n), end = Math.min(n + margin, (tileX + 1) * n), from = line - tileX * n;
                    short[] tile = tiles[row + tileX + 1];
                    for (; x < end; x++) {
                        short h = tile == null ? Short.MIN_VALUE : tile[from + x];
                        grid[to + x + margin] = h == Short.MIN_VALUE ? Float.NaN : h;
                    }
                }
            }
        } else {
            for (int z = -margin; z < n + margin; z++) {
                int ez = Math.max(0, Math.min(n - 1, z)), mz = Math.max(0, Math.min(n - 1, 2 * ez - z));
                for (int x = -margin; x < n + margin; x++) {
                    int ex = Math.max(0, Math.min(n - 1, x)), mx = Math.max(0, Math.min(n - 1, 2 * ex - x));
                    float edge = levels[ez * n + ex], mirror = levels[mz * n + mx];
                    grid[(z + margin) * side + x + margin] = ex == x && ez == z || Float.isNaN(mirror) ? edge : 2 * edge - mirror;
                }
            }
        }
        int scale = Region.SIZE / n;
        Light light = new Light(grid, side, margin, scale, shading.strength(), shading.length());
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; x++) {
                int c = out[z * n + x];
                float h = grid[(z + margin) * side + x + margin];
                if (c == 0 || Float.isNaN(h)) continue;
                boolean water = region.waterLayer((z * scale + scale / 2) * Region.SIZE + x * scale + scale / 2, palette) >= 0;
                light.at(x, z, h, water, false);
                float l = light.light(0.5f, 0.5f, 0), s = light.shade(0.5f, 0.5f);
                out[z * n + x] = 0xFF000000 | (clamp(Light.lit((c >> 16) & 255, Light.red(l, s), 255)) << 16)
                        | (clamp(Light.lit((c >> 8) & 255, Light.green(l, s), 255)) << 8) | clamp(Light.lit(c & 255, Light.blue(l, s), 255));
            }
        }
    }

    /** Die Höhen aller Säulen einer Kachel, wie die Beleuchtung sie braucht. */
    public static short[] heights(Region region, Palette palette) {
        short[] out = new short[Region.CELLS];
        for (int i = 0; i < Region.CELLS; i++) out[i] = (short) region.surfaceHeight(i, palette);
        return out;
    }

    /** Wie dunkel das unter dem Wasser wird, je Tiefe; ab 15 Blöcken bleibt es gleich. */
    private static final float[] DARKNESS = new float[16];

    static {
        for (int depth = 0; depth < DARKNESS.length; depth++) DARKNESS[depth] = (float) Math.max(0.40, Math.pow(0.94, depth));
    }

    /**
     * The composited colour of one column; 0 where nothing is known. {@code tints[layer][at]}: die Biomfarben dieser Säule.
     * {@code relief}: das einfache Relief gleich mitrechnen (ohne Beleuchtung).
     */
    private static int column(Region region, Palette palette, Textures textures, int x, int z, int[][] tints, int at, boolean relief) {
        int i = z * Region.SIZE + x;
        if (!region.isKnown(i)) return 0;
        float cr = 0, cg = 0, cb = 0, ca = 0;
        for (int layer = Region.LAYERS - 1; layer >= 0; layer--) {
            int id = region.paletteId[layer][i];
            if (id == 0) continue;
            Palette.Entry entry = palette.get(id);
            if (entry == null) continue;
            int avg = textures.flat(id);
            int tint = tints[layer][at];
            float qr = ((avg >> 16) & 255) * ((tint >> 16) & 255) / 255f;
            float qg = ((avg >> 8) & 255) * ((tint >> 8) & 255) / 255f;
            float qb = (avg & 255) * (tint & 255) / 255f;
            float alpha = (avg >>> 24) / 255f, darkness = 1f;
            if (entry.isWater()) {
                int depth = 6;
                for (int below = Region.LAYERS - 1; below > layer; below--) {
                    if (region.paletteId[below][i] != 0) { depth = Math.max(1, region.height[layer][i] - region.height[below][i]); break; }
                }
                alpha *= ImageRenderer.WATER_SHALLOW + ImageRenderer.WATER_DEEPER * Math.min(depth, 16) / 16f;
                darkness = DARKNESS[Math.min(depth, DARKNESS.length - 1)];
            }
            float rest = (1f - alpha) * darkness;
            cr = qr * alpha + cr * rest;
            cg = qg * alpha + cg * rest;
            cb = qb * alpha + cb * rest;
            ca = alpha + ca * (1f - alpha);
        }
        if (ca <= 0f) return 0;
        cr /= ca; cg /= ca; cb /= ca;
        float light = 1f;
        int h0 = relief && region.waterLayer(i, palette) < 0 ? region.surfaceHeight(i, palette) : Short.MIN_VALUE;
        if (h0 != Short.MIN_VALUE) {
            int hNorth = z > 0 ? region.surfaceHeight(i - Region.SIZE, palette) : h0;
            int hWest = x > 0 ? region.surfaceHeight(i - 1, palette) : h0;
            if (hNorth == Short.MIN_VALUE) hNorth = h0;
            if (hWest == Short.MIN_VALUE) hWest = h0;
            light += Math.max(-0.30f, Math.min(0.20f, ((h0 - hNorth) + (h0 - hWest)) * 0.055f));
        }
        return 0xFF000000 | (clamp(cr * light) << 16) | (clamp(cg * light) << 8) | clamp(cb * light);
    }

    private static int clamp(float v) { return v < 0 ? 0 : Math.min(255, (int) (v + 0.5f)); }
}
