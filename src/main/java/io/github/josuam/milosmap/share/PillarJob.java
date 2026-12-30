package io.github.josuam.milosmap.share;

import static io.github.josuam.milosmap.share.PillarWatcher.*;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.PillarStore;
import io.github.josuam.milosmap.core.Pillars;
import io.github.josuam.milosmap.core.Pillars.Cell;
import io.github.josuam.milosmap.core.Pillars.Chunk;
import io.github.josuam.milosmap.core.Pillars.Eye;
import io.github.josuam.milosmap.core.Pillars.Volume;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;

/** Ein Auftrag der Aufzeichnung: ein Ausschnitt wird in Abzügen geholt (Spielthread) und auf dem Arbeitsfaden gerechnet. */
final class PillarJob {
    /** Tiefer als so viele Blöcke unter dem niedrigsten Boden sieht von oben niemand. */
    private static final int DEEP = 24;
    /** So lange zieht der Spielthread je Tick höchstens Chunks ab. */
    private static final long SNAP_NANOS = 400_000;
    /** Der Ausschnitt eines Auftrags, mehrere Megabyte: Der eine Arbeitsfaden nimmt ihn immer wieder. */
    private static char[] cells = new char[0];

    final String dim;
    final int cx, cz, wide;
    final Set<Long> targets;
    final Eye eye;
    final boolean inside = insideAllowed();
    /** Statt dessen, was man sieht: alle Hohlräume der Ziele, nur für die eigene Karte. */
    final boolean whole;
    final ClientLevel world = level;
    final MapStore map = store;
    final int bottom = level.getMinY();
    final List<PalettedContainer<BlockState>[]> chunks = new ArrayList<>();
    int highest = Integer.MIN_VALUE, lowest = Integer.MAX_VALUE;
    /** Die Höhen sind bekannt: Abgezogen wird erst ab {@link #floor}, denn der meiste Boden liegt tiefer. */
    private boolean[] measured;
    /** Es fehlen noch Blockarten: Der Spielthread sieht sie an und schickt den Auftrag dann weiter. */
    volatile boolean waits;

    PillarJob(String dim, int cx, int cz, int wide, Set<Long> targets, Eye eye, boolean whole) {
        this.whole = whole;
        this.dim = dim;
        this.cx = cx;
        this.cz = cz;
        this.wide = wide;
        this.targets = targets;
        this.eye = eye;
    }

    boolean snapping() { return chunks.size() < wide * wide; }

    /** Spielthread: Abzüge der nächsten Chunks. */
    @SuppressWarnings("unchecked")
    void snap() {
        long start = System.nanoTime();
        if (measured == null) measure();
        int from = highest == Integer.MIN_VALUE ? 0 : floor() - bottom >> 4;
        do {
            int n = chunks.size();
            // Erst nach dem Messen geladen: Seine Höhen fehlen, er zählt noch als nicht da.
            LevelChunk chunk = measured[n] ? loaded(cx + n % wide, cz + n / wide) : null;
            if (chunk == null) {
                chunks.add(null);
                without(cx + n % wide, cz + n / wide);
                continue;
            }
            LevelChunkSection[] sections = chunk.getSections();
            PalettedContainer<BlockState>[] copy = new PalettedContainer[sections.length];
            for (int s = from; s < sections.length; s++) if (!sections[s].hasOnlyAir()) copy[s] = sections[s].getStates().copy();
            chunks.add(copy);
        } while (snapping() && System.nanoTime() - start < SNAP_NANOS);
        if (!snapping()) work();
    }

    private void measure() {
        measured = new boolean[wide * wide];
        for (int n = 0; n < wide * wide; n++) {
            LevelChunk chunk = loaded(cx + n % wide, cz + n / wide);
            measured[n] = chunk != null;
            for (int i = 0; chunk != null && i < 256; i++) {
                int h = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4);
                if (h <= bottom) continue;
                highest = Math.max(highest, h);
                lowest = Math.min(lowest, h);
            }
        }
    }

    /** Die unterste Höhe, die dieser Auftrag ansieht. */
    private int floor() {
        // Von innen geschaut: auch so tief, wie der Blick nach unten reicht (ein Kraterboden unter einem Dach).
        if (whole) return bottom;
        return Math.max(bottom, eye == null ? lowest - DEEP : Math.min(eye.y() - Pillars.VIEW, lowest - DEEP));
    }

    /** Dieser Chunk ist inzwischen weg: Er und seine Nachbarn kommen dran, wenn er wieder da ist. */
    private void without(int x, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long k = key(x + dx, z + dz);
                if (targets.remove(k)) (whole ? fullDone : done).remove(k);
            }
        }
    }

    void work() {
        if (highest == Integer.MIN_VALUE || targets.isEmpty()) { finish(); return; }
        if (worker == null) worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "milosmap-saeulen");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        worker.execute(() -> {
            try {
                if (job != this) return; // inzwischen in einer anderen Welt
                // Neue Blockarten lernt der Spielthread in kleinen Portionen kennen; so lange wartet der Auftrag.
                PillarCells.Known now = PillarCells.known;
                Set<BlockState> missing = new HashSet<>();
                for (var chunk : chunks) if (chunk != null) for (var section : chunk) if (section != null) PillarCells.kinds(section, s -> { if (!now.cells.containsKey(s)) missing.add(s); });
                if (!missing.isEmpty()) {
                    PillarCells.unknown.addAll(missing);
                    waits = true;
                    return;
                }
                compute(now);
            } catch (RuntimeException e) {
                MilosMapClient.LOG.warn("Could not record the blocks of an area", e);
            }
            finish();
        });
    }

    private void finish() {
        Minecraft.getInstance().execute(() -> { if (job == this) job = null; });
    }

    private void compute(PillarCells.Known known) {
        int y0 = floor();
        int high = highest + 2 - y0, side = wide * 16;
        int size = side * side * high;
        if (cells.length < size) cells = new char[size];
        else Arrays.fill(cells, 0, size, (char) 0);
        char[] all = cells;
        boolean[] missing = new boolean[side * side];
        List<Cell> palette = new ArrayList<>(List.of(Cell.AIR));
        Map<BlockState, Character> numbers = new IdentityHashMap<>();
        Map<Cell, Character> same = new HashMap<>(Map.of(Cell.AIR, (char) 0));
        for (int n = 0; n < chunks.size(); n++) {
            int ox = n % wide * 16, oz = n / wide * 16;
            PalettedContainer<BlockState>[] chunk = chunks.get(n);
            if (chunk == null) {
                for (int z = 0; z < 16; z++) Arrays.fill(missing, (oz + z) * side + ox, (oz + z) * side + ox + 16, true);
                continue;
            }
            for (int s = 0; s < chunk.length; s++) {
                if (chunk[s] == null) continue;
                BlockState last = null;
                char number = 0;
                for (int dy = 0; dy < 16; dy++) {
                    int y = bottom + s * 16 + dy - y0;
                    if (y < 0 || y >= high) continue;
                    for (int z = 0; z < 16; z++) {
                        int at = (y * side + oz + z) * side + ox;
                        for (int x = 0; x < 16; x++) {
                            BlockState state = chunk[s].get(x, dy, z);
                            if (state != last) {
                                last = state;
                                number = numbers.computeIfAbsent(state, k -> {
                                    Cell cell = known.cells.get(k);
                                    return same.computeIfAbsent(cell, c -> { palette.add(c); return (char) (palette.size() - 1); });
                                });
                            }
                            all[at + x] = number;
                        }
                    }
                }
            }
        }
        Volume v = new Volume(cx * 16, y0, cz * 16, side, high, all, palette, missing);
        byte[] seen = Pillars.seen(v, inside, inside ? eye : null);
        if (whole) Pillars.everywhere(v, seen);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Pillars.Tints tints = (x, y, z, kind) -> {
            PillarCells.Tinter t = known.tinters.get(kind);
            // Etwas gröber: So bleiben gleiche Blöcke übereinander ein Stück.
            return t == null ? Pillars.UNTINTED : t.source().colorInWorld(t.state(), world, pos.set(x, y, z)) & 0xFCFCFC;
        };
        PillarStore pillars = map.pillars;
        for (long k : targets) {
            int x = (int) (k >> 32), z = (int) k;
            if (whole) {
                // Der Minecraft-Server kann die Höhlenansicht inzwischen verboten haben.
                byte[] packed = inside ? Pillars.encode(Pillars.chunk(v, seen, x, z, true, null, tints)) : null;
                if (packed != null) pillars.putAll(dim, x, z, packed);
                continue;
            }
            if (eye == null) put(pillars, x, z, false, Pillars.chunk(v, seen, x, z, false, null, tints));
            if (!inside) continue;
            // In einem, wie die Übernahme aus Xaero: Keiner überschreibt, was der andere gerade dazugelegt hat.
            synchronized (pillars) {
                Chunk before = Pillars.merge(decode(pillars.packed(true, dim, x, z, true)), decode(pillars.packed(false, dim, x, z, true)));
                Chunk now = Pillars.chunk(v, seen, x, z, true, before, tints);
                // Tiefer als dieser Ausschnitt weiß er nichts: Was dort bekannt ist, bleibt.
                now = Pillars.keepBelow(now, before, y0);
                if (before != null || !now.empty()) put(pillars, x, z, true, now);
            }
        }
    }

    private void put(PillarStore pillars, int x, int z, boolean kind, Chunk chunk) {
        byte[] packed = Pillars.encode(chunk);
        if (packed == null || !pillars.put(dim, x, z, kind, packed)) return;
        PillarUpload.queue(dim, x, z);
    }

    private static Chunk decode(byte[] packed) {
        try {
            return packed == null ? null : Pillars.decode(packed);
        } catch (IOException e) {
            return null;
        }
    }
}
