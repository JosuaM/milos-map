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
        out.append(",\"pillars\":");
        pillars(out, random);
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
        float[] quads = new Relief3d.Fallback(heights, kind, blocks, (x, z, part, depth) -> part == Relief3d.Part.TRUNK ? 1 : part == Relief3d.Part.FLOOR ? 2 : 3 + (int) depth, null).build();
        float[] ground = Relief3d.ground(heights, blocks);
        out.append("{\"blocks\":").append(blocks).append(",\"margin\":").append(Relief3d.MARGIN).append(",\"heights\":[");
        for (int i = 0; i < heights.length; i++) out.append(i == 0 ? "" : ",").append(Float.isNaN(heights[i]) ? "null" : String.valueOf((int) heights[i]));
        out.append("],\"kind\":").append(java.util.Arrays.toString(kind)).append(",\"quads\":").append(java.util.Arrays.toString(quads)).append(",\"ground\":").append(java.util.Arrays.toString(ground));
        out.append(",\"tilt\":[");
        // Punkte je Block, halbe Bilddiagonale und Bildhöhe in Blöcken, wie weit es hinauf und hinab geht.
        double[][] views = {{8, 140, 135, 0, 0}, {10, 110, 108, 12, 3}, {16, 69, 67, 30, 40}, {22, 50, 49, 5, 0}, {40, 18, 18, 0, 25}, {96, 11, 11, 20, 2}};
        for (int i = 0; i < views.length; i++) {
            double[] v = views[i];
            double tilt = Camera3d.tilt(v[0], v[1], v[2], v[3], v[4]);
            out.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "[%s,%s,%s,%s,%s,%.10f", v[0], v[1], v[2], v[3], v[4], tilt));
            for (int h : new int[] {-60, -5, 0, 7, 30, 120}) out.append(String.format(Locale.ROOT, ",%.8f", Camera3d.distance(h, tilt)));
            out.append(']');
        }
        out.append("]}");
    }

    /** Das Netz erfundener Blocksäulen: Mauern, Stufen, Pflanzen, Acker, Fackeln, Wasser mit Grund, Lava, Glas und unbekannte Säulen. */
    private static void pillars(StringBuilder out, Random random) {
        int n = 16, wide = n + 2;
        Object[][] made = {{"minecraft:stone", 1}, {"minecraft:grass_block", 1}, {"minecraft:oak_slab", 1, 0, 0, 0, 16, 8, 16}, {"minecraft:glass", 0}, {"minecraft:oak_fence", 0, 6, 0, 6, 10, 16, 10},
                {"minecraft:poppy", Pillars.CROSS, 5, 0, 5, 11, 10, 11}, {"minecraft:wheat/age=7", Pillars.CROSS, 0, 0, 0, 16, 16, 16}, {"minecraft:torch", Pillars.CROSS, 7, 0, 7, 9, 10, 9},
                {"minecraft:wall_torch", Pillars.CROSS, 0, 3, 5, 5, 13, 11}, {"minecraft:campfire", Pillars.FLAME, 0, 0, 0, 16, 7, 16}, {"minecraft:farmland", 1, 0, 0, 0, 16, 15, 16},
                {"minecraft:lily_pad", 0, 1, 0, 1, 15, 1, 15}, {"minecraft:oak_leaves", 0}, {"minecraft:oak_stairs", 1, 0, 0, 0, 16, 8, 16, 0, 8, 0, 16, 16, 8},
                {"minecraft:water", 2}, {"minecraft:water/level=3", 2, 0, 0, 0, 16, 9, 16}, {"minecraft:lava", 0}, {"minecraft:seagrass", Pillars.CROSS | Pillars.WET, 2, 0, 2, 14, 12, 14}};
        Pillars.Kind[] kinds = new Pillars.Kind[made.length];
        for (int i = 0; i < made.length; i++) {
            byte[] boxes = new byte[made[i].length - 2];
            for (int b = 0; b < boxes.length; b++) boxes[b] = (byte) (int) (Integer) made[i][b + 2];
            kinds[i] = new Pillars.Kind((String) made[i][0], (Integer) made[i][1], 0x808080, boxes);
        }
        Pillars.Run[][] columns = new Pillars.Run[wide * wide][];
        for (int i = 0; i < columns.length; i++) {
            if (random.nextInt(25) == 0) continue;
            java.util.List<Pillars.Run> runs = new java.util.ArrayList<>();
            int x = i % wide, z = i / wide, top = 66 + (int) (4 * Math.sin(x * 0.4) + 3 * Math.cos(z * 0.5)), sides = random.nextInt(64);
            boolean lake = x > 9 && z > 7;
            if (lake) {
                int deep = 1 + random.nextInt(5), ground = 62 - deep;
                if (random.nextInt(9) == 0) runs.add(new Pillars.Run(63, 1, kinds[11], 61, Pillars.UNTINTED));
                runs.add(new Pillars.Run(62, random.nextBoolean() ? 1 : deep, kinds[14], 1 | sides & 60, 0x3F76E4));
                if (deep > 2 && random.nextBoolean()) runs.add(new Pillars.Run(ground + 1, 1, kinds[17], 61, 0x3F76E4));
                runs.add(new Pillars.Run(ground, 3, kinds[0], 1 | sides & 62, Pillars.UNTINTED));
            } else {
                int roof = random.nextInt(5);
                if (roof == 0) runs.add(new Pillars.Run(top + 5 + random.nextInt(2), 1 + random.nextInt(2), kinds[new int[] {0, 3, 12, 13, 2}[random.nextInt(5)]], sides | 3, 0x48B518));
                int[] small = {4, 5, 6, 7, 8, 9, 2, 13, 15, 16};
                int what = random.nextInt(small.length * 2);
                if (what < small.length) runs.add(new Pillars.Run(top + 1, 1, kinds[small[what]], sides | 1, random.nextBoolean() ? 0x91BD59 : Pillars.UNTINTED));
                boolean field = what < small.length && small[what] == 6 || random.nextInt(6) == 0;
                runs.add(new Pillars.Run(top, 1, kinds[field ? 10 : 1], (sides & 60) | 1, field ? Pillars.UNTINTED : 0x91BD59));
                runs.add(new Pillars.Run(top - 1, 1 + random.nextInt(4), kinds[0], sides & 62, Pillars.UNTINTED));
            }
            columns[i] = runs.toArray(new Pillars.Run[0]);
        }
        // Zwei Modelle wie aus dem Spiel: eine gekreuzte, versetzte Blume und Ackerboden.
        float[] uv = {0, 0, 0, 1, 1, 1, 1, 0};
        float[][] flower = {{0.05f, 1, 0.05f, 0.05f, 0, 0.05f, 0.95f, 0, 0.95f, 0.95f, 1, 0.95f}, {0.95f, 1, 0.95f, 0.95f, 0, 0.95f, 0.05f, 0, 0.05f, 0.05f, 1, 0.05f}};
        float[][] soil = {{0, 0.9375f, 0, 0, 0.9375f, 1, 1, 0.9375f, 1, 1, 0.9375f, 0}, {0, 0.9375f, 1, 0, 0, 1, 1, 0, 1, 1, 0.9375f, 1}, {1, 0.9375f, 1, 1, 0, 1, 1, 0, 0, 1, 0.9375f, 0}};
        Pillars.Model[] models = new Pillars.Model[kinds.length];
        float[][][] shapes = new float[kinds.length][][];
        shapes[5] = flower;
        shapes[10] = soil;
        for (int k : new int[] {5, 10}) {
            Pillars.Face[] faces = new Pillars.Face[shapes[k].length];
            for (int f = 0; f < faces.length; f++) faces[f] = new Pillars.Face(shapes[k][f], uv, "bild" + k + "x".repeat(f), f == 0, 1 - f * 0.2f);
            models[k] = new Pillars.Model(faces, k == 5, k == 5);
        }
        PillarMesh.Sink[] sinks = {new PillarMesh.Sink(), new PillarMesh.Sink(), new PillarMesh.Sink(), new PillarMesh.Sink()};
        PillarMesh.build(n, new Relief3d.Blocks() {
            @Override public int originX() { return -1234; }
            @Override public int originZ() { return 567; }
            private int index(Pillars.Kind kind) { return java.util.Arrays.asList(kinds).indexOf(kind); }
            @Override public Pillars.Model model(Pillars.Kind kind) { int i = index(kind); return i < 0 ? null : models[i]; }
            @Override public int sprite(String sprite, int tint) { return 500 + sprite.length() * 10 + (tint == Pillars.UNTINTED ? 0 : 1); }
            @Override public Pillars.Run[] column(int x, int z) { return columns[(z + 1) * wide + x + 1]; }
            @Override public int tile(Pillars.Kind kind, int tint, int face) { return kind.name().length() * 100 + (tint == Pillars.UNTINTED ? 0 : tint & 7) * 10 + face; }
            private float top(int x, int z, boolean dry) {
                if (x < -1 || z < -1 || x > n || z > n || column(x, z) == null) return Float.NaN;
                for (Pillars.Run r : column(x, z)) if (!dry || !r.kind().name().startsWith("minecraft:water") && (r.kind().flags() & Pillars.WET) == 0) return r.top();
                return Float.NaN;
            }
            @Override public float seen(int x, int z) { return top(x, z, false); }
            @Override public float roof(int x, int z) { return top(x, z, true); }
            @Override public float pond(int x, int z) { return x > 8 && z > 6 && x % 5 != 0 && column(x, z) != null ? 62 : Float.NaN; }
        }, sinks[0], sinks[1], sinks[2], sinks[3]);
        out.append("{\"n\":").append(n).append(",\"kinds\":[");
        for (int i = 0; i < kinds.length; i++) {
            out.append(i == 0 ? "" : ",").append("[\"").append(kinds[i].name()).append("\",").append(kinds[i].flags()).append(',').append(java.util.Arrays.toString(kinds[i].boxes()))
                    .append(',').append(Relief3d.seeThrough(kinds[i])).append(',').append(java.util.Arrays.deepToString(shapes[i])).append(']');
        }
        out.append("],\"columns\":[");
        for (int i = 0; i < columns.length; i++) {
            out.append(i == 0 ? "" : ",");
            if (columns[i] == null) { out.append("null"); continue; }
            out.append('[');
            for (int k = 0; k < columns[i].length; k++) {
                Pillars.Run r = columns[i][k];
                out.append(k == 0 ? "" : ",").append(java.util.Arrays.toString(new int[] {r.top(), r.size(), java.util.Arrays.asList(kinds).indexOf(r.kind()), r.faces(), r.tint()}));
            }
            out.append(']');
        }
        out.append("],\"sinks\":[");
        for (int i = 0; i < 4; i++) out.append(i == 0 ? "" : ",").append(java.util.Arrays.toString(java.util.Arrays.copyOf(sinks[i].at, sinks[i].used)));
        out.append("]}");
    }
}
