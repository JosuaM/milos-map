package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.capture.PaletteBuilder;
import io.github.josuam.milosmap.core.Hidden;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Palette;
import io.github.josuam.milosmap.core.Textures;
import io.github.josuam.milosmap.core.TopView;
import io.github.josuam.milosmap.core.Turns;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

/**
 * Sucht zu den Blöcken der Palette die Fassungen, die das Spiel nach der Blockposition würfelt (auch die eines Ressourcenpakets), und
 * merkt für die Karte, wie jede gegenüber dem gespeicherten Bild liegt ({@link Turns}). Spielthread, in kleinen Portionen.
 */
public final class TurnLooks {
    /** Je Tick so viel Zeit: Es fällt nicht auf. */
    private static final long BUDGET = 2_000_000;
    /** Mehr Würfelergebnisse hat kein vernünftiges Blockmodell. */
    private static final int MOST = 64;
    private static final Turns.Face[] PLAIN = {Turns.Face.SAME, Turns.Face.SAME, Turns.Face.SAME, Turns.Face.SAME, Turns.Face.SAME};

    private static MapStore store;
    private static PaletteBuilder palette;
    private static final Set<String> done = new HashSet<>();
    private static int next = 1, rest;
    private static boolean changed;

    private TurnLooks() {}

    /** Alles neu ansehen: andere Welt oder anderes Ressourcenpaket. */
    static void forget() {
        store = null;
        palette = null;
        done.clear();
        next = 1;
        rest = 0;
        changed = false;
        Turns.forget();
    }

    static void tick(Minecraft mc, MapStore now) {
        if (now != store) {
            forget();
            store = now;
            palette = new PaletteBuilder(now);
        }
        if (rest > 0) { rest--; return; }
        if (mc.gui.overlay() != null) return;
        long start = System.nanoTime();
        while (next < store.palette.size() && System.nanoTime() - start < BUDGET) look(mc, next++);
        if (next < store.palette.size()) return;
        // Ein Durchgang ist fertig: später noch einmal über alles, für neue Blöcke und Bilder, die erst ankommen mussten.
        next = 1;
        rest = 40;
        if (changed) {
            changed = false;
            MapTextures.discardAll();
        }
    }

    private static void look(Minecraft mc, int id) {
        Palette.Entry entry = store.palette.get(id);
        if (entry == null || done.contains(entry.texture())) return;
        try {
            if (Hidden.instead(entry.blockName()) != null || entry.isWater()) {
                done.add(entry.texture());
                return;
            }
            int[] top = read(entry.texture());
            if (top == null) return; // das Bild kommt noch (Gemeinschaftskarte)
            done.add(entry.texture());
            BlockState state = PackLooks.state(mc, store, entry);
            if (state == null || state.isAir() || state.getBlock() instanceof LiquidBlock) return;
            Turns.Table table = table(mc, state, entry.texture(), top);
            Turns.put(entry.texture(), table);
            if (table != null && table.changes()) changed = true;
        } catch (IOException | RuntimeException e) {
            done.add(entry.texture());
            MilosMapClient.LOG.warn("Could not look at the variants of {}", entry.blockName(), e);
        }
    }

    /** Die Fassungen dieses Zustands gegenüber den gespeicherten Bildern; {@code null}: es gibt nichts zu drehen. */
    private static Turns.Table table(Minecraft mc, BlockState state, String texture, int[] top) throws IOException {
        Dice probe = new Dice(0);
        parts(mc, state, probe);
        int total = Math.max(1, probe.bound);
        if (total > MOST) return null;
        // Seiten zeigt die Karte nur bei ganzen Blöcken; alles andere ist dort ein Modell aus eigenen Flächen.
        boolean cube = state.is(BlockTags.LEAVES) || state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (!cube && total == 1) return null;
        int[] side = cube ? read(Textures.SIDE + texture) : null;
        if (side == null) side = top;
        Map<List<Turns.Face>, Integer> known = new LinkedHashMap<>();
        int[] looks = new int[total];
        for (int r = 0; r < total; r++) {
            List<TopView.Face> faces = palette.faces(mc, state, parts(mc, state, new Dice(r)));
            Turns.Face[] look = PLAIN.clone();
            TopView.View view = TopView.draw(faces);
            if (view != null) look[Turns.TOP] = face(top, view.argb());
            if (cube) for (int d = Turns.NORTH; d <= Turns.WEST; d++) {
                int[] seen = TopView.side(towardsSouth(faces, d));
                if (seen != null) look[d] = face(side, seen);
            }
            looks[r] = known.computeIfAbsent(List.of(look), key -> known.size());
        }
        Turns.Face[][] all = new Turns.Face[known.size()][];
        for (var e : known.entrySet()) all[e.getValue()] = e.getKey().toArray(Turns.Face[]::new);
        return new Turns.Table(probe.twice, known.size() == 1 ? new int[] {0} : looks, all);
    }

    /** Als Lage des gespeicherten Bildes, sonst (ein anderes Bild im Ressourcenpaket, die Stirnseite) als eigenes Bild. */
    private static Turns.Face face(int[] base, int[] seen) {
        int code = Turns.find(base, seen);
        if (code >= 0) return code == 0 ? Turns.Face.SAME : new Turns.Face(code, null);
        String picture = palette.saveGenerated(seen, (int) Math.round(Math.sqrt(seen.length)));
        return picture == null ? Turns.Face.SAME : new Turns.Face(0, picture);
    }

    /** Die Flächen so um die Hochachse gedreht, dass die Seite {@code d} nach Süden zeigt. */
    private static List<TopView.Face> towardsSouth(List<TopView.Face> faces, int d) {
        if (d == Turns.SOUTH) return faces;
        List<TopView.Face> out = new ArrayList<>(faces.size());
        for (TopView.Face f : faces) {
            float[][] pos = new float[4][];
            for (int i = 0; i < 4; i++) {
                float x = f.pos()[i][0], y = f.pos()[i][1], z = f.pos()[i][2];
                pos[i] = d == Turns.NORTH ? new float[] {1 - x, y, 1 - z} : d == Turns.EAST ? new float[] {1 - z, y, x} : new float[] {z, y, 1 - x};
            }
            out.add(new TopView.Face(pos, f.uv(), f.texture(), f.size(), f.tinted()));
        }
        return out;
    }

    /** Ein gespeichertes Bild, das des Ressourcenpakets zuerst, wie die Karte es liest; {@code null}: es gibt keines. */
    private static int[] read(String texture) throws IOException {
        Path file = store.textureFile("pack/" + texture);
        if (!Files.isRegularFile(file) && !(texture.startsWith(Textures.SIDE)
                && Files.isRegularFile(store.textureFile("pack/" + texture.substring(Textures.SIDE.length()))))) file = store.textureFile(texture);
        return Files.isRegularFile(file) ? Textures.readSquare(file, new int[1]) : null;
    }

    /** Die Teile des Blockmodells beim Würfelergebnis {@code draw}; 0 ist die erste, ungedrehte Fassung. */
    public static List<BlockStateModelPart> parts(Minecraft mc, BlockState state, int draw) {
        return parts(mc, state, new Dice(draw));
    }

    private static List<BlockStateModelPart> parts(Minecraft mc, BlockState state, RandomSource random) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        mc.getModelManager().getBlockStateModelSet().get(state).collectParts(random, parts);
        return parts;
    }

    /** Ein gezinkter Würfel: Er sagt immer dasselbe und merkt sich, wonach das Modell fragt. */
    private static final class Dice implements RandomSource {
        private final int value;
        int bound;
        /** Zusammengesetzte Modelle würfeln erst einen Startwert, dann je Teil damit. */
        boolean twice;

        Dice(int value) { this.value = value; }

        @Override public int nextInt(int limit) { bound = Math.max(bound, limit); return Math.min(value, limit - 1); }
        @Override public long nextLong() { twice = true; return 0; }
        @Override public void setSeed(long seed) {}
        @Override public int nextInt() { return value; }
        @Override public boolean nextBoolean() { return false; }
        @Override public float nextFloat() { return 0; }
        @Override public double nextDouble() { return 0; }
        @Override public double nextGaussian() { return 0; }
        @Override public RandomSource fork() { return this; }
        @Override public PositionalRandomFactory forkPositional() { throw new UnsupportedOperationException(); }
    }
}
