package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.MilosMapClient;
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
public final class NightVeil {
    /** Seitenlänge des Bilds einer Kachel: zwei Blöcke je Bildpunkt genügen, das Licht verläuft ohnehin weich. */
    public static final int SIDE = 256;
    private static final int MOST = 96;

    private static final class Entry {
        GpuImage image;
        long state = -1, checked = -1, used;
        public boolean loading;
    }

    private static final Map<String, Entry> ENTRIES = new HashMap<>();
    private static final ConcurrentLinkedQueue<Runnable> UPLOADS = new ConcurrentLinkedQueue<>();
    private static ExecutorService pool;
    private static MapStore lastStore;
    private static long clock;
    /** Der Zählerstand am Anfang des letzten Kartenbilds. */
    private static long frameStart;
    /** Zählt jedes Leeren: was für die Welt davor noch wartet, wird dann gar nicht mehr gerechnet. */
    private static volatile int generation;

    private NightVeil() {}

    private static GpuImage plain;

    /** Der Schleier ohne Licht, für Kacheln, auf denen nichts leuchtet. */
    public static Identifier plain() {
        if (plain == null) plain = new GpuImage(Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "night/plain"), MilosMapClient.MOD_ID + " night", 1, 1, new int[] {Glow.veil(0)});
        return plain.id;
    }

    /** Das Bild des Schleiers dieser Kachel, oder {@code null}: dort leuchtet nichts (oder es wird noch gerechnet). */
    public static Identifier get(MapStore store, String dimension, int rx, int rz) { return get(store, dimension, rx, rz, false); }

    /** Die Markierung, wo Monster erscheinen können ({@link Glow#spawn}); {@code null}: nirgends oder noch nicht gerechnet. */
    public static Identifier spawn(MapStore store, String dimension, int rx, int rz) { return get(store, dimension, rx, rz, true); }

    private static Identifier get(MapStore store, String dimension, int rx, int rz, boolean spawn) {
        if (store != lastStore) {
            clear();
            lastStore = store;
        }
        for (Runnable upload; (upload = UPLOADS.poll()) != null; ) upload.run();
        String key = dimension + "/" + rx + "/" + rz + (spawn ? "/spawn" : "");
        Entry e = ENTRIES.computeIfAbsent(key, k -> new Entry());
        e.used = ++clock;
        long all = Region.changes();
        if (!e.loading && e.checked != all) {
            int x = rx * Region.SIZE, z = rz * Region.SIZE, reach = Glow.MOST;
            long state = store.changes(dimension, x - reach, z - reach, x + Region.SIZE - 1 + reach, z + Region.SIZE - 1 + reach)
                    // Ob eine Stufe oben oder unten sitzt, steht nur in den Blocksäulen.
                    + (spawn ? store.pillarChanges(dimension, x, z, x + Region.SIZE - 1, z + Region.SIZE - 1) : 0);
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
                int asked = generation;
                pool.execute(() -> {
                    if (asked != generation) return;
                    int[] veil = null;
                    try {
                        veil = spawn ? Glow.spawn(store, dimension, rx, rz) : Glow.veil(Glow.of(store, dimension), x, z, SIDE, Region.SIZE / SIDE);
                    } catch (RuntimeException ex) {
                        MilosMapClient.LOG.warn("Could not compute the night lights", ex);
                    }
                    if (asked != generation) return;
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
                            String name = (spawn ? "spawn/" : "night/") + MapStore.folderName(dimension).toLowerCase(Locale.ROOT) + "_" + rx + "_" + rz;
                            Identifier id = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, name);
                            e.image = spawn ? new GpuImage(id, MilosMapClient.MOD_ID + " " + name, Region.SIZE, Region.SIZE, image)
                                    : GpuImage.smooth(id, MilosMapClient.MOD_ID + " " + name, SIDE, SIDE, image);
                        }
                    });
                });
            }
        }
        return e.image == null ? null : e.image.id;
    }

    /**
     * Vor jedem Kartenbild mit Lichtern. Aufgeräumt wird nur hier und nur, was das letzte Bild nicht brauchte: weit herausgezoomt
     * sind mehr als {@link #MOST} Kacheln zu sehen, und mitten im Bild verworfen würden sie ständig neu gerechnet.
     */
    public static void newFrame() {
        if (ENTRIES.size() > MOST) trim(frameStart);
        frameStart = clock;
    }

    private static void trim(long oldest) {
        for (Iterator<Entry> it = ENTRIES.values().iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (e.loading || e.used > oldest) continue;
            if (e.image != null) e.image.close();
            it.remove();
        }
    }

    /** Die Anzeige der Spawn-Stellen ist aus: ihre Bilder (1 MB je Kachel) werden frei. */
    public static void dropSpawn() {
        ENTRIES.entrySet().removeIf(entry -> {
            Entry e = entry.getValue();
            if (!entry.getKey().endsWith("/spawn")) return false;
            if (e.image != null) e.image.close();
            return true;
        });
    }

    static void clear() {
        generation++;
        for (Entry e : ENTRIES.values()) if (e.image != null) e.image.close();
        ENTRIES.clear();
        UPLOADS.clear();
        // Sonst hielte der Schleier die Karte einer verlassenen Welt im Speicher.
        lastStore = null;
    }
}
