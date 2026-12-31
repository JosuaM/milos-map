package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.ImageRenderer.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Draws a square of {@code blocks} × {@code blocks}; the tiles come from the store's shared cache. */
public final class MapPiece {
    private final MapStore store;
    private final Textures textures;
    /** Das flache Bild vor dem Zusammensetzen in {@link #raised}, von Stück zu Stück wiederverwendet. */
    private int[] kept = new int[0];

    public MapPiece(MapStore store) {
        this(store, new Textures(store));
    }

    /** Wie oben, aber mit einem gemeinsamen Texturzwischenlager für mehrere Kartenstücke. */
    public MapPiece(MapStore store, Textures textures) {
        this.store = store;
        this.textures = textures;
    }

    /** Die Kacheln unter einem Stück und so weit darüber hinaus nach Nordwesten bzw. Südosten. */
    private Ground ground(String layer, int x0, int z0, int blocks, int before, int past) {
        int rx0 = Math.floorDiv(x0 - before, Region.SIZE), rz0 = Math.floorDiv(z0 - before, Region.SIZE);
        int across = Math.floorDiv(x0 + blocks + past, Region.SIZE) - rx0 + 1, down = Math.floorDiv(z0 + blocks + past, Region.SIZE) - rz0 + 1;
        Region[] near = new Region[across * down];
        for (int n = 0; n < near.length; n++) {
            int rx = rx0 + n % across, rz = rz0 + n / across, left = rx * Region.SIZE, top = rz * Region.SIZE;
            near[n] = store.viewRegion(layer, rx, rz, x0 - before - left, z0 - before - top, x0 + blocks + past - left, z0 + blocks + past - top);
        }
        return new Ground() {
            @Override
            public Region full(int x, int z) {
                int rx = Math.floorDiv(x, Region.SIZE) - rx0, rz = Math.floorDiv(z, Region.SIZE) - rz0;
                return rx < 0 || rz < 0 || rx >= across || rz >= down ? null : near[rz * across + rx];
            }

            @Override
            public int height(int x, int z) {
                Region r = full(x, z);
                return r == null ? Short.MIN_VALUE : r.surfaceHeight(Region.index(x, z), store.palette);
            }
        };
    }

    /**
     * Ein Stück mit Netz ({@link Relief3d}). Das Bild ist {@code blocks * px} breit: oben die flache Karte, darunter die Kacheln für Wände,
     * Böden und Pflanzen, {@code blocks} je Reihe. {@code argb} kann länger sein als das Bild. {@code glow}: wie hell es nachts je Block
     * ist (0 bis 255), mit einem Block Rand; {@code null}: hier leuchtet nichts.
     */
    public record Raised(int[] argb, int width, int height, Relief3d.Mesh mesh, boolean unsure, byte[] glow) {
        /** Das Bild ist hochgeladen oder wird nicht mehr gebraucht: Sein Speicher dient dem nächsten. */
        public void done() {
            synchronized (SPARE) { if (mesh != null && SPARE.size() < SPARE_MOST) SPARE.addLast(argb); }
        }
    }

    /** Bilder räumlicher Stücke zum Wiederverwenden, bis 6 MB groß: Beim Ziehen des Höhenreglers entstehen Hunderte in der Sekunde. */
    private static final ArrayDeque<int[]> SPARE = new ArrayDeque<>();
    private static final int SPARE_MOST = 8;

    /** Mindestens so viele Bildpunkte, vorne mit {@code flat}, dahinter leer. */
    private static int[] sheet(int[] flat, int length) {
        int[] all = null;
        synchronized (SPARE) {
            for (var it = SPARE.iterator(); it.hasNext() && all == null; ) {
                int[] old = it.next();
                if (old.length < length || old.length > length * 2) continue;
                all = old;
                it.remove();
            }
            if (all == null && SPARE.size() == SPARE_MOST) SPARE.removeFirst(); // alle zu klein oder viel zu groß
        }
        if (all == null) all = new int[length + length / 8]; // die Zahl der Kacheln schwankt von Stück zu Stück
        System.arraycopy(flat, 0, all, 0, flat.length);
        Arrays.fill(all, flat.length, all.length, 0);
        return all;
    }

    /** Die Karte ist zu: nichts davon behalten. */
    public static void forgetSpare() { synchronized (SPARE) { SPARE.clear(); } }

    /** Wie {@link #draw}, dazu das Netz; {@code null}: abgebrochen. */
    public Raised raised(String layer, int x0, int z0, int blocks, int px, int shadow, int shadowLength, boolean lit, BooleanSupplier cancelled) {
        int pixels = blocks * px * blocks * px;
        if (kept.length == pixels) Arrays.fill(kept, 0);
        else kept = new int[pixels];
        int margin = Relief3d.MARGIN, wide = blocks + 2 * margin;
        Ground ground = ground(layer, x0, z0, blocks, margin, margin);
        float[] heights = new float[wide * wide];
        byte[] kind = new byte[wide * wide];
        for (int z = 0; z < wide; z++) {
            for (int x = 0; x < wide; x++) {
                int bx = x0 - margin + x, bz = z0 - margin + z, i = z * wide + x, j = Region.index(bx, bz);
                Region region = ground.full(bx, bz);
                // Höhe und Art mit einem Blick auf die Säule: wie Region#surfaceHeight, das Wasser nur einmal gesucht.
                int water = region == null ? -1 : region.waterLayer(j, store.palette);
                int h = region == null ? Short.MIN_VALUE : water >= 0 ? region.height[water][j] : region.surfaceHeight(j, store.palette);
                heights[i] = h == Short.MIN_VALUE ? Float.NaN : h;
                if (h == Short.MIN_VALUE) continue;
                if (water >= 0) {
                    kind[i] = Relief3d.WATER;
                    continue;
                }
                Palette.Entry lowest = store.palette.get(region.paletteId[Region.LAYERS - 1][j]);
                kind[i] = lowest != null && lowest.isLeaves() ? Relief3d.LEAVES : Relief3d.SOLID;
            }
        }
        if (cancelled.getAsBoolean()) return null;
        // Aufgeschnitten: Der weiche Grund kommt von der Oberfläche der Karte, sonst spränge das Bild bei jeder Stufe des Reglers.
        boolean cut = Names.isCut(layer);
        int cutY = cut ? Names.cutAt(layer) : 0;
        float[] terrain = heights;
        // Unter der Netherdecke nicht: Sie läge als ebener Grund auf 127.
        if (cut && !Names.isRoof(MapStore.above(layer))) {
            Ground whole = ground(MapStore.above(layer), x0, z0, blocks, margin, margin);
            terrain = new float[wide * wide];
            for (int i = 0; i < terrain.length; i++) {
                int h = whole.height(x0 - margin + i % wide, z0 - margin + i / wide);
                terrain[i] = h == Short.MIN_VALUE ? heights[i] : h;
            }
        }
        if (cut) for (int i = 0; i < heights.length; i++) if (heights[i] < cutY - PillarStore.CUT_DEPTH) heights[i] = cutY - PillarStore.CUT_DEPTH;
        PillarStore.View view = store.pillars.view(layer);
        // Mit den Nachbarn ringsum: Was an der Kante des Stücks liegt, richtet sich nach ihnen (Ackerboden, Wasser).
        int around = blocks + 2;
        Pillars.Run[][] stand = new Pillars.Run[around * around][];
        float[] ponds = new float[around * around], roofs = heights.clone();
        Arrays.fill(ponds, Float.NaN);
        for (int i = 0; i < roofs.length; i++) {
            if (kind[i] != Relief3d.WATER) continue; // Wasser wirft keinen Schatten auf seinen Grund
            int bx = x0 - margin + i % wide, bz = z0 - margin + i / wide, j = Region.index(bx, bz);
            Region region = ground.full(bx, bz);
            int last = Region.LAYERS - 1;
            roofs[i] = region.paletteId[last][j] == 0 || region.waterLayer(j, store.palette) == last ? Float.NEGATIVE_INFINITY : region.height[last][j];
        }
        if (view != null) {
            for (int i = 0; i < stand.length; i++) {
                int x = i % around - 1, z = i / around - 1;
                float here = heights[(z + margin) * wide + x + margin];
                if (here != here) continue;
                stand[i] = Hidden.shown(view.standing(x0 + x, z0 + z, (int) here, cut ? cutY : null));
                if (stand[i] != null) ponds[i] = pond(ground.full(x0 + x, z0 + z), Region.index(x0 + x, z0 + z), stand[i]);
            }
        }
        if (cancelled.getAsBoolean()) return null;
        int[] flat = draw(kept, layer, x0, z0, blocks, px, shadow, shadowLength, lit, stand, ponds, cancelled);
        if (flat == null) return null;
        Sheet sheet = new Sheet(ground, x0, z0, px, stand, ponds, heights, roofs, blocks);
        Relief3d.Mesh mesh = Relief3d.mesh(heights, kind, blocks, sheet, view == null ? null : sheet, terrain, cut ? cutY : Float.MAX_VALUE);
        float[] levels = lit ? Glow.levels(Glow.of(store, layer), x0 - 1, z0 - 1, around, around, 1) : null;
        byte[] glow = levels == null ? null : new byte[levels.length];
        if (glow != null) for (int i = 0; i < glow.length; i++) glow[i] = (byte) Math.round(255 * Glow.brightness(levels[i]));
        int side = blocks * px, rows = (sheet.tiles.size() + blocks - 1) / blocks;
        int[] all = sheet(flat, side * (side + rows * px));
        for (int t = 0; t < sheet.tiles.size(); t++) {
            int[] tile = sheet.tiles.get(t);
            int at = (side + t / blocks * px) * side + t % blocks * px;
            for (int row = 0; row < px; row++) System.arraycopy(tile, row * px, all, at + row * side, px);
        }
        return new Raised(all, side, side + rows * px, mesh, sheet.unsure, glow);
    }

    /**
     * Höhe des Wassers, wenn Säule und Kachel dasselbe Wasser kennen und die Säule auch den Grund: Dann zeigt das flache Bild dort nur das
     * Wasser, durchscheinend über den echten Blöcken. Sonst NaN.
     */
    private float pond(Region region, int i, Pillars.Run[] s) {
        PillarMesh.Water[] waters = PillarMesh.waters(s);
        if (waters.length == 0) return Float.NaN;
        boolean bed = false;
        for (int n = waters[0].at() + 1; n < s.length; n++) bed |= (s[n].kind().flags() & 1) != 0 && (s[n].faces() & Pillars.UP) != 0;
        if (!bed) return Float.NaN;
        int top = s[waters[0].at()].top();
        for (int layer = 0; layer < Region.LAYERS - 1; layer++) {
            Palette.Entry entry = region.paletteId[layer][i] == 0 ? null : store.palette.get(region.paletteId[layer][i]);
            if (entry != null && entry.isWater()) return region.height[layer][i] == top ? top : Float.NaN;
        }
        return Float.NaN;
    }

    /** Sammelt die Kacheln eines Stücks, jede nur einmal. */
    private final class Sheet implements Relief3d.Tiles, Relief3d.Blocks {
        final List<int[]> tiles = new ArrayList<>();
        private final Map<Long, Integer> places = new HashMap<>();
        private final Ground ground;
        private final int x0, z0, px, blocks;
        private final Pillars.Run[][] stand;
        private final float[] ponds, heights, roofs;
        private record Real(Pillars.Kind kind, int tint, int face) {}
        private final Map<Real, Integer> real = new HashMap<>();
        /** Das Aussehen eines Blocks war noch nicht bekannt: Das Stück wird neu gezeichnet, sobald es da ist. */
        boolean unsure;

        Sheet(Ground ground, int x0, int z0, int px, Pillars.Run[][] stand, float[] ponds, float[] heights, float[] roofs, int blocks) {
            this.stand = stand;
            this.ponds = ponds;
            this.heights = heights;
            this.roofs = roofs;
            this.blocks = blocks;
            this.ground = ground;
            this.x0 = x0;
            this.z0 = z0;
            this.px = px;
        }

        @Override
        public Pillars.Run[] column(int x, int z) { return stand[(z + 1) * (blocks + 2) + x + 1]; }

        @Override
        public float pond(int x, int z) { return ponds[(z + 1) * (blocks + 2) + x + 1]; }

        private int at(int x, int z) { return (z + Relief3d.MARGIN) * (blocks + 2 * Relief3d.MARGIN) + x + Relief3d.MARGIN; }

        @Override
        public float seen(int x, int z) { return heights[at(x, z)]; }

        @Override
        public float roof(int x, int z) { return roofs[at(x, z)]; }

        @Override public int originX() { return x0; }

        @Override public int originZ() { return z0; }

        private final Map<String, Integer> sprites = new HashMap<>();

        @Override
        public Pillars.Model model(Pillars.Kind kind) {
            Pillars.Skin skin = store.skins == null ? null : store.skins.of(kind);
            if (skin == null && store.skins != null) unsure = true;
            return skin == null ? null : skin.model();
        }

        @Override
        public int sprite(String sprite, int tint) {
            return sprites.computeIfAbsent(sprite + " " + tint, key -> {
                int[] tile = textures.sprite(sprite, px, tint == Pillars.UNTINTED ? 0xFFFFFF : tint);
                if (tile == null) return -1;
                tiles.add(tile);
                return tiles.size() - 1;
            });
        }

        @Override
        public Turns.Face turned(Pillars.Kind kind, int x, int y, int z, int side) {
            Pillars.Skin skin = store.skins == null || kind.boxes().length > 0 ? null : store.skins.of(kind);
            Palette.Entry entry = skin == null || skin.id() == 0 ? null : store.palette.get(skin.id());
            Turns.Table table = entry == null || Hidden.instead(entry.blockName()) != null ? null : Turns.of(entry.texture());
            return table == null ? null : table.at(x0 + x, y, z0 + z, side);
        }

        @Override
        public int tile(Pillars.Kind kind, int tint, int face, String picture) {
            return others.computeIfAbsent(picture + ' ' + kind.name() + ' ' + tint + ' ' + Math.min(face, 1), key -> {
                tiles.add(textures.block(kind, store.skins.of(kind), px, tint == Pillars.UNTINTED ? 0xFFFFFF : tint, face, picture));
                return tiles.size() - 1;
            });
        }

        private final Map<String, Integer> others = new HashMap<>();

        @Override
        public int tile(Pillars.Kind kind, int tint, int face) {
            boolean parts = kind.boxes().length > 0, both = (kind.flags() & Pillars.CROSS) != 0;
            return real.computeIfAbsent(new Real(kind, tint, face == 3 || both ? Math.min(face, face == 3 ? 3 : 1) : parts ? 1 : Math.min(face, 1)), key -> {
                Pillars.Skin skin = store.skins == null ? null : store.skins.of(kind);
                if (skin == null && store.skins != null) unsure = true;
                tiles.add(textures.block(kind, skin, px, tint == Pillars.UNTINTED ? 0xFFFFFF : tint, key.face(), null));
                return tiles.size() - 1;
            });
        }

        @Override
        public int tile(int dx, int dz, Relief3d.Part part, float depth) {
            int x = x0 + dx, z = z0 + dz, j = Region.index(x, z);
            Region region = ground.full(x, z);
            int layer = region.waterLayer(j, store.palette);
            if (layer < 0) for (layer = store.palette.showsIce(region.paletteId[0][j]) ? 0 : Region.LAYERS - 1; layer > 0 && region.paletteId[layer][j] == 0; ) layer--;
            int own = region.paletteId[layer][j], id = own, tint = 0xFFFFFF;
            if (own == 0) return -1;
            if (part == Relief3d.Part.TRUNK) {
                id = textures.trunk(own);
                if (id == 0) return -1;
            } else {
                id = textures.below(own, depth);
                if (id == own) tint = Tints.blended(ground, region, x, z, layer);
            }
            boolean top = part == Relief3d.Part.FLOOR && depth == 0;
            long key = ((long) id << 25) | (long) (tint & 0xFFFFFF) << 1 | (top ? 1 : 0);
            Integer place = places.get(key);
            if (place == null) {
                place = tiles.size();
                places.put(key, place);
                tiles.add(textures.wall(id, px, tint, top));
            }
            return place;
        }
    }

    /** ARGB pixels, {@code blocks * px} wide and high, looking the same as an exported picture. */
    public int[] draw(String layer, int x0, int z0, int blocks, int px, int shadow, int shadowLength) {
        return draw(layer, x0, z0, blocks, px, shadow, shadowLength, false, () -> false);
    }

    /** Wie oben; {@code cancelled} wird zwischen den Blöcken gefragt und beendet das Stück dann ohne Bild ({@code null}). */
    public int[] draw(String layer, int x0, int z0, int blocks, int px, int shadow, int shadowLength, boolean lit, BooleanSupplier cancelled) {
        return draw(new int[blocks * px * blocks * px], layer, x0, z0, blocks, px, shadow, shadowLength, lit, null, null, cancelled);
    }

    /**
     * Welche Schichten nicht ins flache Bild gehören, weil sie als echte Blöcke dastehen (Glasdach, Zaun): Auf den Boden gemalt stünden
     * sie zweimal da. Über einem Grund, der zu sehen ist, bleibt nur das Wasser.
     */
    private int standing(Region region, int i, Pillars.Run[] s, float pond, int here) {
        int skip = 0;
        for (int layer = 0; layer < Region.LAYERS; layer++) {
            Palette.Entry entry = region.paletteId[layer][i] == 0 ? null : store.palette.get(region.paletteId[layer][i]);
            if (entry == null) continue;
            if (pond == pond) {
                if (!entry.isWater()) skip |= 1 << layer;
                continue;
            }
            int y = region.height[layer][i];
            if (layer == Region.LAYERS - 1 || y == here) continue;
            for (Pillars.Run r : s) if (r.top() >= y && r.bottom() <= y && (r.kind().flags() & 2) == 0) { skip |= 1 << layer; break; }
        }
        return skip;
    }

    /** In ein leeres Bild. {@code stand}: die echten Blöcke je Stelle mit einem Block Rand, dazu die Höhe des Wassers ({@link #pond}), oder {@code null}. */
    private int[] draw(int[] out, String layer, int x0, int z0, int blocks, int px, int shadow, int shadowLength, boolean lit, Pillars.Run[][] stand,
                       float[] ponds, BooleanSupplier cancelled) {
        int past = lit ? Light.margin(shadowLength) : 0; // die Beleuchtung schaut auch nach Osten und Süden
        Ground ground = ground(layer, x0, z0, blocks, MAX_SHADOW_REACH, past);
        int side = blocks * px;
        Scratch k = new Scratch(px);
        k.map = true;
        Light light = null;
        if (lit) {
            // Die Höhen einmal vorab: die Beleuchtung fragt jede Stelle viele Male.
            int margin = Light.margin(shadowLength), wide = blocks + 2 * margin;
            short[] grid = new short[wide * wide];
            for (int z = 0; z < wide; z++) {
                for (int x = 0; x < wide; x++) grid[z * wide + x] = (short) ground.height(x0 - margin + x, z0 - margin + z);
            }
            if (ponds != null) {
                for (int i = 0; i < ponds.length; i++) {
                    int x = i % (blocks + 2) - 1 + margin, z = i / (blocks + 2) - 1 + margin;
                    if (ponds[i] == ponds[i] && x >= 0 && z >= 0 && x < wide && z < wide) grid[z * wide + x] = (short) ponds[i];
                }
            }
            // Der Block 0/0 des Stücks liegt bei margin: die Stellen werden ab der linken oberen Ecke gezählt.
            light = new Light(grid, wide, margin, shadow, shadowLength).detail(px);
        }
        for (int bz = 0; bz < blocks; bz++) {
            for (int bx = 0; bx < blocks; bx++) {
                if ((bx & 3) == 0 && cancelled.getAsBoolean()) return null;
                Region region = ground.full(x0 + bx, z0 + bz);
                int beside = (bz + 1) * (blocks + 2) + bx + 1;
                Pillars.Run[] s = stand == null ? null : stand[beside];
                int skip = s == null || region == null ? 0 : standing(region, Region.index(x0 + bx, z0 + bz), s, ponds[beside], ground.height(x0 + bx, z0 + bz));
                if (drawPlain(store.palette, textures, ground, region, x0 + bx, z0 + bz, px, light, x0, z0, skip, k, out, (bz * side + bx) * px, side)) continue;
                if (!drawBlock(store.palette, textures, ground, region, x0 + bx, z0 + bz, px, 0, px, shadow, shadowLength, light, x0, z0, skip, k)) continue;
                for (int py = 0; py < px; py++) {
                    for (int q = 0; q < px; q++) out[(bz * px + py) * side + bx * px + q] = argb(k, py * px + q);
                }
            }
        }
        return out;
    }
}
