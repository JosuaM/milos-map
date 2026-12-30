package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.ImageRenderer.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * The tiles the renderer currently needs: the whole row (512 blocks high) of the current block row in full, plus the height
 * field of the row before it for relief and shadows to the north-west. Each row is read from disk exactly once.
 */
final class Terrain implements Ground {
    private final MapStore store;
    private final String dimension;
    private final ExecutorService pool;
    private final int rxFrom, rxTo;
    private final boolean south;
    private Map<Long, Region> full = new HashMap<>();
    private final Map<Long, short[]> heights = new HashMap<>();
    private final Set<Integer> heightRowsLoaded = new HashSet<>();
    private int currentRow = Integer.MIN_VALUE;

    Terrain(MapStore store, String dimension, ExecutorService pool, int rxFrom, int rxTo, boolean south) {
        this.store = store; this.dimension = dimension; this.pool = pool; this.rxFrom = rxFrom; this.rxTo = rxTo; this.south = south;
    }

    private static long key(int rx, int rz) { return ((long) rx << 32) ^ (rz & 0xFFFFFFFFL); }

    /** Switches to tile row {@code rz} if needed. Only call from the coordinator, never while the workers run. */
    void useStrip(int rz) throws IOException, InterruptedException {
        if (rz == currentRow) return;
        currentRow = rz;
        full = new HashMap<>();
        heights.keySet().removeIf(k -> (int) (long) k < rz - 1);
        heightRowsLoaded.removeIf(row -> row < rz - 1);
        load(rz, true);
        if (heightRowsLoaded.add(rz - 1)) load(rz - 1, false);
        heightRowsLoaded.add(rz);
        if (south && heightRowsLoaded.add(rz + 1)) load(rz + 1, false); // nur die Höhen, für die Beleuchtung
    }

    private void load(int rz, boolean keepFull) throws IOException, InterruptedException {
        List<Callable<Object[]>> tasks = new ArrayList<>();
        for (int rx = rxFrom; rx <= rxTo; rx++) {
            final int x = rx;
            tasks.add(() -> {
                Region r = store.readRegion(dimension, x, rz);
                return new Object[] {x, r, r == null ? null : heightField(r, store.palette)};
            });
        }
        try {
            for (Future<Object[]> future : pool.invokeAll(tasks)) {
                Object[] e = future.get();
                long k = key((Integer) e[0], rz);
                heights.put(k, (short[]) e[2]);
                if (keepFull && e[1] != null) full.put(k, (Region) e[1]);
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof OutOfMemoryError oom) throw oom;
            throw new IOException("Map tile not readable: " + e.getCause(), e.getCause());
        }
    }

    private static short[] heightField(Region r, Palette palette) {
        short[] out = new short[Region.CELLS];
        for (int i = 0; i < Region.CELLS; i++) out[i] = (short) r.surfaceHeight(i, palette);
        return out;
    }

    @Override
    public Region full(int x, int z) { return full.get(key(Math.floorDiv(x, Region.SIZE), Math.floorDiv(z, Region.SIZE))); }

    @Override
    public int height(int x, int z) {
        short[] field = heights.get(key(Math.floorDiv(x, Region.SIZE), Math.floorDiv(z, Region.SIZE)));
        return field == null ? Short.MIN_VALUE : field[Region.index(x, z)];
    }
}
