package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;

/**
 * Rechnet Licht, Schatten, das Netz der räumlichen Ansicht und Nachtlicht über einem erfundenen Gelände und schreibt alle Zahlen auf. Das Skript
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
        // Alle Bildgrößen mit fester Sonne, dazu jede Sonnenstufe in zwei Größen.
        for (int[] view : new int[][] {{1, 0}, {2, 0}, {4, 0}, {8, 0}, {16, 0}, {32, 0}, {1, 1}, {16, 1}, {1, 2}, {16, 2}, {1, 3}, {16, 3}}) {
            int px = view[0];
            Light light = new Light(grid, side, margin, 40, 100, view[1]).detail(px);
            for (int z = 0; z < side - 2 * margin; z++) {
                for (int x = 0; x < side - 2 * margin; x++) {
                    short h = grid[(z + margin) * side + x + margin];
                    if (h == Short.MIN_VALUE) continue;
                    boolean water = (x * 7 + z * 13) % 11 == 0;
                    light.at(x, z, h, water, px > 1);
                    for (float[] p : new float[][] {{0.5f, 0.5f}, {0.05f, 0.2f}, {0.9f, 0.95f}, {0.3f, 0.02f}}) {
                        out.append(first ? "" : ",").append(String.format(Locale.ROOT, "[%d,%d,%d,%d,%s,%s,%.5f,%.5f,%d]", px, x, z, water ? 1 : 0, p[0], p[1],
                                light.light(p[0], p[1], px > 1 ? Math.max(1f / px, 0.09f) : 0), light.shade(p[0], p[1]), view[1]));
                        first = false;
                    }
                }
            }
        }
        out.append("],\"suns\":[");
        for (int t = 0; t < 24; t++) out.append(t == 0 ? "" : ",").append(Light.sunStep(t * 1000 + 500));
        out.append("],\"mesh\":");
        mesh(out, random);
        out.append(",\"veil\":[");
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

    /** Das Netz eines erfundenen Stücks: Hügel, ein Haus, ein paar Bäume, Wasser und unbekannte Säulen. */
    private static void mesh(StringBuilder out, Random random) {
        int blocks = 16, wide = blocks + 2 * Relief3d.MARGIN;
        float[] heights = new float[wide * wide];
        byte[] kind = new byte[wide * wide];
        for (int z = 0; z < wide; z++) {
            for (int x = 0; x < wide; x++) {
                int i = z * wide + x, dx = x - Relief3d.MARGIN, dz = z - Relief3d.MARGIN;
                heights[i] = (float) Math.floor(66 + 5 * Math.sin(x * 0.09) + 4 * Math.cos(z * 0.07));
                if (heights[i] < 60) { heights[i] = 59; kind[i] = Relief3d.WATER; }
                if (dx >= 1 && dx < 7 && dz >= 2 && dz < 8) heights[i] = 76 - Math.abs(dx - 4);
                for (int[] tree : new int[][] {{11, 11}, {14, 4}, {4, 15}}) {
                    int far = Math.abs(dx - tree[0]) + Math.abs(dz - tree[1]);
                    if (far < 4) { heights[i] = 75 - far / 2; kind[i] = Relief3d.LEAVES; }
                }
                if (random.nextInt(200) == 0) heights[i] = Float.NaN;
            }
        }
        Relief3d.Mesh mesh = Relief3d.mesh(heights, kind, blocks, (x, z, part, depth) -> part == Relief3d.Part.TRUNK ? 1 : part == Relief3d.Part.FLOOR ? 2 : 3 + (int) depth);
        out.append("{\"blocks\":").append(blocks).append(",\"margin\":").append(Relief3d.MARGIN).append(",\"heights\":[");
        for (int i = 0; i < heights.length; i++) out.append(i == 0 ? "" : ",").append(Float.isNaN(heights[i]) ? "null" : String.valueOf((int) heights[i]));
        out.append("],\"kind\":").append(java.util.Arrays.toString(kind)).append(",\"quads\":").append(java.util.Arrays.toString(mesh.quads()));
        out.append(",\"tilt\":[");
        double[][] views = {{8, 1920, 1080}, {10, 1920, 1080}, {16, 1920, 1080}, {40, 1280, 720}, {24, 3840, 2160}};
        for (int i = 0; i < views.length; i++) {
            double[] v = views[i];
            out.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "[%s,%s,%s,%.8f]", v[0], v[1], v[2], Relief3d.tilt(v[0], v[1], v[2])));
        }
        out.append("]}");
    }
}
