package io.github.josuam.milosmap.core;

import java.util.Map;

/**
 * Licht von Blöcken bei Nacht (Fackeln, Laternen, Lava …), gerechnet allein aus dem, was die Karte schon kennt: Welche
 * Blöcke leuchten, steht hier nach ihrem Namen; das Spiel wird nicht gefragt und nichts wird dafür gesendet. Das Licht nimmt
 * wie im Spiel je Block Abstand um eine Stufe ab (Raute), auch über den Höhenunterschied. Ergebnis sind Anteile für Rot, Grün
 * und Blau, mit denen die Karte malgenommen wird: nachts dunkel und bläulich, neben einer Fackel die vollen Farben, leicht
 * warm. Die Webkarte rechnet dasselbe ({@code s26map/licht.js} im Webseiten-Repo).
 */
public final class Glow {
    private Glow() {}

    /** Stärkstes Licht eines Blocks und damit die Reichweite in Blöcken. */
    public static final int MOST = 15;
    /**
     * Was nachts von den Farben bleibt, ohne Licht und im vollen Licht. Im Spiel gemessen (Foto von oben um Mitternacht): 0,27,
     * 0,27 und 0,48; auf der Karte etwas heller, damit man noch etwas erkennt.
     */
    public static final float NIGHT_RED = 0.42f, NIGHT_GREEN = 0.44f, NIGHT_BLUE = 0.64f, LIT_RED = 1, LIT_GREEN = 0.95f, LIT_BLUE = 0.78f;

    private static final Map<String, Integer> LEVELS = Map.ofEntries(
            Map.entry("torch", 14), Map.entry("wall_torch", 14), Map.entry("lantern", 15), Map.entry("glowstone", 15),
            Map.entry("sea_lantern", 15), Map.entry("shroomlight", 15), Map.entry("jack_o_lantern", 15), Map.entry("lava", 15),
            Map.entry("fire", 15), Map.entry("campfire", 15), Map.entry("beacon", 15), Map.entry("conduit", 15),
            Map.entry("end_rod", 14), Map.entry("ochre_froglight", 15), Map.entry("verdant_froglight", 15),
            Map.entry("pearlescent_froglight", 15), Map.entry("lava_cauldron", 15), Map.entry("end_gateway", 15),
            Map.entry("end_portal", 15), Map.entry("nether_portal", 11), Map.entry("crying_obsidian", 10),
            Map.entry("soul_torch", 10), Map.entry("soul_wall_torch", 10), Map.entry("soul_lantern", 10), Map.entry("soul_fire", 10),
            Map.entry("soul_campfire", 10), Map.entry("copper_torch", 14), Map.entry("copper_wall_torch", 14),
            Map.entry("copper_lantern", 15), Map.entry("redstone_torch", 7), Map.entry("redstone_wall_torch", 7),
            Map.entry("glow_lichen", 7), Map.entry("magma_block", 3), Map.entry("enchanting_table", 7), Map.entry("ender_chest", 7),
            Map.entry("amethyst_cluster", 5), Map.entry("sea_pickle", 6));

    /**
     * Wie hell ein Block leuchtet (0 bis 15), nach seinem Namen ({@code minecraft:torch}, auch mit Zusatz {@code /v-…}).
     * Kupferlaternen in jeder Verwitterungsstufe zählen wie die Laterne. Was nur in einem Zustand leuchtet (Ofen,
     * Redstone-Lampe, Kerzen), leuchtet hier nicht: der Zustand ist der Karte nicht bekannt.
     */
    public static int emission(String blockName) {
        if (blockName == null) return 0;
        int colon = blockName.indexOf(':'), slash = blockName.indexOf('/');
        String name = blockName.substring(colon + 1, slash < 0 ? blockName.length() : slash);
        Integer level = LEVELS.get(name);
        if (level != null) return level;
        if (name.endsWith("copper_lantern")) return 15;
        if (name.endsWith("copper_torch") || name.endsWith("copper_wall_torch")) return 14;
        return 0;
    }

    /** Eine Säule der Karte: Höhe der Oberfläche und, falls dort etwas leuchtet, wie hell und in welcher Höhe. */
    public interface Columns {
        /** {@code Short.MIN_VALUE}: unbekannt. */
        int height(int x, int z);

        /** Lichtstufe mal 4096 plus (Höhe + 2048), oder 0. */
        int emitter(int x, int z);
    }

    /** Für {@link Columns#emitter}: Lichtstufe und Höhe in einer Zahl. */
    public static int pack(int level, int height) { return level <= 0 ? 0 : level * 4096 + (height + 2048); }

    /** Die Säulen einer Ebene der Karte; die Kacheln kommen aus dem Zwischenspeicher der Karte. */
    public static Columns of(MapStore store, String layer) {
        return new Columns() {
            private Region last;
            private int lastX = Integer.MIN_VALUE, lastZ;
            private byte[] known = new byte[0];

            private Region region(int x, int z) {
                int rx = Math.floorDiv(x, Region.SIZE), rz = Math.floorDiv(z, Region.SIZE);
                if (rx != lastX || rz != lastZ) {
                    last = store.viewRegion(layer, rx, rz);
                    lastX = rx;
                    lastZ = rz;
                }
                return last;
            }

            @Override
            public int height(int x, int z) {
                Region r = region(x, z);
                return r == null ? Short.MIN_VALUE : r.surfaceHeight(Region.index(x, z), store.palette);
            }

            @Override
            public int emitter(int x, int z) {
                Region r = region(x, z);
                if (r == null) return 0;
                int i = Region.index(x, z), best = 0;
                for (int l = 0; l < Region.LAYERS; l++) {
                    int id = r.paletteId[l][i] & 0xFFFF;
                    if (id == 0) continue;
                    if (id >= known.length) known = java.util.Arrays.copyOf(known, Math.max(id + 1, store.palette.size() + 16));
                    if (known[id] == 0) {
                        Palette.Entry entry = store.palette.get(id);
                        known[id] = (byte) (1 + (entry == null ? 0 : emission(entry.blockName())));
                    }
                    int level = known[id] - 1;
                    if (level * 4096 > (best & ~4095)) best = pack(level, r.height[l][i]);
                }
                return best;
            }
        };
    }

    /**
     * Lichtstufe (0 bis 15) je Feld einer Fläche von {@code wide × high} Feldern ab {@code x0, z0}; jedes Feld steht für
     * {@code cell × cell} Blöcke und zeigt seine Mitte. {@code null}: dort leuchtet nichts.
     */
    public static float[] levels(Columns columns, int x0, int z0, int wide, int high, int cell) {
        float[] out = null;
        int reach = MOST - 1;
        for (int z = z0 - reach; z < z0 + high * cell + reach; z++) {
            for (int x = x0 - reach; x < x0 + wide * cell + reach; x++) {
                int e = columns.emitter(x, z);
                if (e == 0) continue;
                if (out == null) out = new float[wide * high];
                int level = e / 4096, y = e % 4096 - 2048;
                int fromX = Math.max(0, Math.floorDiv(x - reach - x0, cell)), toX = Math.min(wide - 1, Math.floorDiv(x + reach - x0, cell));
                int fromZ = Math.max(0, Math.floorDiv(z - reach - z0, cell)), toZ = Math.min(high - 1, Math.floorDiv(z + reach - z0, cell));
                for (int cz = fromZ; cz <= toZ; cz++) {
                    for (int cx = fromX; cx <= toX; cx++) {
                        int bx = x0 + cx * cell + cell / 2, bz = z0 + cz * cell + cell / 2;
                        int flat = Math.abs(bx - x) + Math.abs(bz - z);
                        if (flat >= level) continue;
                        int ground = columns.height(bx, bz);
                        if (ground == Short.MIN_VALUE) continue;
                        // Das Licht fällt auf die Luft über dem Boden; die Säule der Quelle selbst leuchtet voll.
                        int left = flat == 0 ? level : level - flat - Math.abs(ground + 1 - y);
                        if (left > out[cz * wide + cx]) out[cz * wide + cx] = left;
                    }
                }
            }
        }
        return out;
    }

    /** Farbe der Stellen, an denen ein Monster erscheinen kann. */
    private static final int SPAWN = 0x78FF2828;

    /**
     * Wo auf einer Kachel nachts (und unter Dächern immer) ein Monster erscheinen kann, ein Bildpunkt je Block: rot auf tragfähigem Boden
     * ohne jedes Blocklicht (seit 1.18 reicht Stufe 1 zum Verhindern), sonst durchsichtig. {@code null}: nirgends.
     */
    public static int[] spawn(MapStore store, String layer, int rx, int rz) {
        Region region = store.viewRegion(layer, rx, rz);
        if (region == null) return null;
        float[] levels = levels(of(store, layer), rx * Region.SIZE, rz * Region.SIZE, Region.SIZE, Region.SIZE, 1);
        int[] out = null;
        PillarStore.View shapes = store.pillars.view(layer);
        for (int i = 0; i < Region.CELLS; i++) {
            if (levels != null && levels[i] > 0) continue;
            if (!standable(region, i, store.palette, shapes, rx * Region.SIZE + i % Region.SIZE, rz * Region.SIZE + i / Region.SIZE)) continue;
            if (out == null) out = new int[Region.CELLS];
            out[i] = SPAWN;
        }
        return out;
    }

    /** Ein voller, deckender Boden, auf dem nichts liegt, das das Erscheinen verhindert. */
    private static boolean standable(Region region, int i, Palette palette, PillarStore.View shapes, int x, int z) {
        if (!region.isKnown(i) || region.waterLayer(i, palette) >= 0) return false;
        int ground = Region.LAYERS - 1;
        Palette.Entry floor = palette.get(region.paletteId[ground][i] & 0xFFFF);
        if (floor == null || floor.isLeaves()) return false;
        // Bei Stufen und Treppen entscheidet die Form: Von oben sehen untere und obere Stufe gleich aus.
        Boolean full = shaped(floor.blockName()) && shapes != null ? fullTop(shapes, x, z, region.height[ground][i]) : null;
        if (full == null ? bare(floor.blockName()) : !full) return false;
        for (int l = 0; l < ground; l++) {
            // Nur was unmittelbar darauf liegt: ein Glasdach weiter oben stört nicht.
            if (region.paletteId[l][i] == 0 || region.height[l][i] != region.height[ground][i] + 1) continue;
            Palette.Entry on = palette.get(region.paletteId[l][i] & 0xFFFF);
            if (on != null && bare(on.blockName())) return false;
        }
        return true;
    }

    private static boolean shaped(String blockName) {
        String name = plainName(blockName);
        return name.endsWith("_slab") || name.endsWith("_stairs");
    }

    /**
     * Ob der Block auf dieser Höhe oben ganz eben ist (obere und doppelte Stufe, umgedrehte Treppe), nach seiner Form in den
     * Blocksäulen; {@code null}: dort ist keine bekannt.
     */
    private static Boolean fullTop(PillarStore.View shapes, int x, int z, int height) {
        Pillars.Run[] column = shapes.standing(x, z, height, null);
        if (column == null) return null;
        for (Pillars.Run run : column) {
            if (run.top() != height) continue;
            byte[] boxes = run.kind().boxes();
            if (boxes.length == 0) return true;
            // Das Spiel darf die Oberseite auf mehrere Quader verteilen (umgedrehte Treppe): zusammen müssen sie alles decken.
            var top = new java.util.BitSet(256);
            for (int b = 0; b + 5 < boxes.length; b += 6) {
                if (boxes[b + 4] != 16) continue;
                for (int z0 = boxes[b + 2]; z0 < boxes[b + 5]; z0++) top.set(z0 * 16 + boxes[b], z0 * 16 + boxes[b + 3]);
            }
            if (top.cardinality() == 256) return true;
            return false;
        }
        return null;
    }

    private static String plainName(String blockName) {
        if (blockName == null) return "";
        int colon = blockName.indexOf(':'), slash = blockName.indexOf('/');
        return blockName.substring(colon + 1, slash < 0 ? blockName.length() : slash);
    }

    /** Blöcke, auf oder in denen kein Monster erscheint; Stufen und Treppen nur, solange ihre Form nicht bekannt ist. */
    private static boolean bare(String blockName) {
        String name = plainName(blockName);
        return name.contains("glass") || name.contains("leaves") || name.endsWith("_slab") || name.endsWith("_stairs") || name.endsWith("carpet")
                || name.endsWith("rail") || name.endsWith("_button") || name.endsWith("_pressure_plate") || name.equals("ice")
                || name.equals("frosted_ice") || name.equals("farmland") || name.equals("dirt_path") || name.equals("bedrock")
                || name.equals("barrier") || name.equals("lava") || name.equals("magma_block") || name.equals("cactus");
    }

    /** Helligkeit (0 bis 1) einer Lichtstufe, mit der Kurve des Spiels, etwas kräftiger: von oben sieht man den hellen Kern sonst kaum. */
    public static float brightness(float level) {
        float l = Math.max(0, Math.min(1, level / MOST));
        return Math.min(1, 2f * l / (4 - 3 * l));
    }

    /**
     * Was an einer Stelle mit dieser Lichtstufe von den Farben der Karte abgeht, als deckendes RGB ({@code 255 - Anteil}):
     * So nimmt es die Grafikkarte (Vignette des Spiels: Ziel mal eins minus Quelle).
     */
    public static int veil(float level) {
        float g = brightness(level);
        return 0xFF000000 | lost(NIGHT_RED, LIT_RED, g) << 16 | lost(NIGHT_GREEN, LIT_GREEN, g) << 8 | lost(NIGHT_BLUE, LIT_BLUE, g);
    }

    private static int lost(float night, float lit, float g) { return Math.round((1 - night - (lit - night) * g) * 255); }

    /** Der Schleier einer Kachel mit {@code cell} Blöcken je Bildpunkt; {@code null}: nirgends Licht (überall {@code veil(0)}). */
    public static int[] veil(Columns columns, int x0, int z0, int side, int cell) {
        float[] levels = levels(columns, x0, z0, side, side, cell);
        if (levels == null) return null;
        int[] out = new int[levels.length];
        int dark = veil(0);
        for (int i = 0; i < out.length; i++) out[i] = levels[i] <= 0 ? dark : veil(levels[i]);
        return out;
    }
}
