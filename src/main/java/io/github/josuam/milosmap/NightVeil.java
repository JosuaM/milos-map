package io.github.josuam.milosmap;

import io.github.josuam.milosmap.core.Glow;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Region;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.resources.Identifier;

/**
 * Der Schleier der Nacht je Kartenkachel ({@link Glow}): dunkel, und klar, wo Fackeln, Laternen oder Lava leuchten.
 * Je Kachel ein kleines, weich vergrößertes Bild; Kacheln ohne Licht brauchen keins. Gerechnet wird nebenher auf einem
 * eigenen Faden, hochgeladen im Spielthread. Nur für den Spielthread.
 */
final class NightVeil {
    /** Seitenlänge des Bilds einer Kachel: zwei Blöcke je Bildpunkt genügen, das Licht verläuft ohnehin weich. */
    static final int SIDE = 256;
    private static final int MOST = 96;

    private static final class Entry {
        GpuImage image;
        long state = -1, checked = -1, used;
        boolean loading;
    }

    private static final Map<String, Entry> ENTRIES = new HashMap<>();
    private static final ConcurrentLinkedQueue<Runnable> UPLOADS = new ConcurrentLinkedQueue<>();
    private static ExecutorService pool;
    private static MapStore lastStore;
    private static long clock;

    private NightVeil() {}

    private static GpuImage plain;

    /** Der Schleier ohne Licht, für Kacheln, auf denen nichts leuchtet. */
    static Identifier plain() {
        if (plain == null) plain = new GpuImage(Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "night/plain"), MilosMapClient.MOD_ID + " night", 1, 1, new int[] {Glow.veil(0)});
        return plain.id;
    }

    /** Das Bild des Schleiers dieser Kachel, oder {@code null}: dort leuchtet nichts (oder es wird noch gerechnet). */
    static Identifier get(MapStore store, String dimension, int rx, int rz) {
        if (store != lastStore) {
            clear();
            lastStore = store;
        }
        for (Runnable upload; (upload = UPLOADS.poll()) != null; ) upload.run();
        String key = dimension + "/" + rx + "/" + rz;
        Entry e = ENTRIES.computeIfAbsent(key, k -> new Entry());
        e.used = ++clock;
        long all = Region.changes();
        if (!e.loading && e.checked != all) {
            int x = rx * Region.SIZE, z = rz * Region.SIZE, reach = Glow.MOST;
            long state = store.changes(dimension, x - reach, z - reach, x + Region.SIZE - 1 + reach, z + Region.SIZE - 1 + reach);
            if (state == e.state) {
                e.checked = all;
            } else {
                e.loading = true;
                if (pool == null) {
                    pool = Executors.newSingleThreadExecutor(r -> {
                        Thread t = new Thread(r, "milosmap-night");
                        t.setDaemon(true);
                        t.setPriority(Thread.MIN_PRIORITY);
                        return t;
                    });
                }
                pool.execute(() -> {
                    int[] veil = null;
                    try {
                        veil = Glow.veil(Glow.of(store, dimension), x, z, SIDE, Region.SIZE / SIDE);
                    } catch (RuntimeException ex) {
                        MilosMapClient.LOG.warn("Could not compute the night lights", ex);
                    }
                    int[] image = veil;
                    UPLOADS.add(() -> {
                        e.loading = false;
                        e.state = state;
                        e.checked = all;
                        if (store != lastStore || ENTRIES.get(key) != e) return;
                        if (image == null) {
                            if (e.image != null) e.image.close();
                            e.image = null;
                        } else if (e.image != null) {
                            e.image.update(image);
                        } else {
                            String name = "night/" + MapStore.folderName(dimension).toLowerCase(Locale.ROOT) + "_" + rx + "_" + rz;
                            e.image = GpuImage.smooth(Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, name), MilosMapClient.MOD_ID + " " + name, SIDE, SIDE, image);
                        }
                    });
                });
            }
        }
        if (ENTRIES.size() > MOST) trim();
        return e.image == null ? null : e.image.id;
    }

    private static void trim() {
        long oldest = clock - MOST / 2;
        for (Iterator<Entry> it = ENTRIES.values().iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (e.loading || e.used > oldest) continue;
            if (e.image != null) e.image.close();
            it.remove();
        }
    }

    static void clear() {
        for (Entry e : ENTRIES.values()) if (e.image != null) e.image.close();
        ENTRIES.clear();
        UPLOADS.clear();
    }
}
