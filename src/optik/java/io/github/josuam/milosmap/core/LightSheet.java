package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;

/**
 * Rechnet Licht, Schatten, Blockseiten und Nachtlicht über einem erfundenen Gelände und schreibt alle Zahlen auf. Das Skript
 * {@code tools/karte/licht-abgleich.mjs} rechnet dasselbe mit {@code s26map/licht.js} der Webseite nach und meldet jede Abweichung.
 */
public final class LightSheet {
    private LightSheet() {}

    public static void main(String[] args) throws IOException {
        int side = 64, margin = Light.margin(100);
        short[] grid = new short[side * side];
        Random random = new Random(26);
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                double h = 70 + 7 * Math.sin(x * 0.21) + 6 * Math.cos(z * 0.17);
                if (random.nextInt(14) == 0) h += random.nextInt(9);
                grid[z * side + x] = random.nextInt(90) == 0 ? Short.MIN_VALUE : (short) Math.floor(h);
            }
        }
        StringBuilder out = new StringBuilder("{\"side\":" + side + ",\"margin\":" + margin + ",\"heights\":[");
        for (int i = 0; i < grid.length; i++) out.append(i == 0 ? "" : ",").append(grid[i] == Short.MIN_VALUE ? "null" : String.valueOf(grid[i]));
        out.append("],\"light\":[");
        boolean first = true;
        for (int px : new int[] {1, 2, 4, 8, 16, 32}) {
            Light light = new Light(grid, side, margin, 40, 100, Light.SUN_FIXED).detail(px);
            for (int z = 0; z < side - 2 * margin; z++) {
                for (int x = 0; x < side - 2 * margin; x++) {
                    short h = grid[(z + margin) * side + x + margin];
                    if (h == Short.MIN_VALUE) continue;
                    boolean water = (x * 7 + z * 13) % 11 == 0;
                    light.at(x, z, h, water, px > 1);
                    for (float[] p : new float[][] {{0.5f, 0.5f}, {0.05f, 0.2f}, {0.9f, 0.95f}, {0.3f, 0.02f}}) {
                        out.append(first ? "" : ",").append(String.format(Locale.ROOT, "[%d,%d,%d,%d,%s,%s,%.5f,%.5f]", px, x, z, water ? 1 : 0, p[0], p[1],
                                light.light(p[0], p[1], px > 1 ? Math.max(1f / px, 0.09f) : 0), light.shade(p[0], p[1])));
                        first = false;
                    }
                }
            }
        }
        out.append("],\"sides\":[");
        Sides.Hit hit = new Sides.Hit();
        for (int i = 0; i < 4000; i++) {
            float u = random.nextFloat() * 0.5f, v = random.nextFloat() * 0.6f;
            int north = random.nextInt(5), west = random.nextInt(5), corner = random.nextInt(5);
            boolean seen = Sides.hit(u, v, north, west, corner, hit);
            out.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "[%.6f,%.6f,%d,%d,%d", u, v, north, west, corner));
            if (seen) out.append(String.format(Locale.ROOT, ",%d,%d,%d,%.4f,%.4f", hit.dx, hit.dz, hit.east ? 1 : 0, hit.depth, hit.along));
            out.append("]");
        }
        out.append("],\"veil\":[");
        for (int l = 0; l <= Glow.MOST; l++) out.append(l == 0 ? "" : ",").append(0xFFFFFF - (Glow.veil(l) & 0xFFFFFF));
        out.append("],\"levels\":");
        float[] levels = Glow.levels(new Glow.Columns() {
            @Override
            public int height(int x, int z) { return x < 0 || z < 0 || x >= side || z >= side ? Short.MIN_VALUE : grid[z * side + x]; }

            @Override
            public int emitter(int x, int z) { return height(x, z) != Short.MIN_VALUE && (x * 31 + z * 17) % 97 == 0 ? Glow.pack(10 + (x + z) % 6, height(x, z)) : 0; }
        }, 16, 16, 16, 16, 2);
        out.append(java.util.Arrays.toString(levels)).append("}\n");
        Path file = Path.of(args[0]);
        Files.createDirectories(file.getParent());
        Files.writeString(file, out);
        System.out.println(file);
    }
}
