package io.github.josuam.milosmap.mapimage;

import static io.github.josuam.milosmap.mapimage.MapTextures.*;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.ImageCache;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Overview;
import io.github.josuam.milosmap.core.Region;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Die Bilder ganzer Kartenkacheln: holen, vorwärmen, auf den Rechenfäden zeichnen. */
final class TileImages {
    private TileImages() {}

    /** The texture of a map tile, or one of the same tile in another resolution while this one is still being computed. Call on the game thread only. */
    static Tex get(MapStore store, String dimension, int rx, int rz, int lod) { return get(store, dimension, rx, rz, lod, false); }

    /** {@code covered}: Scharfe Stücke liegen darüber, dann genügt es, das Bild seltener aufzufrischen. */
    static Tex get(MapStore store, String dimension, int rx, int rz, int lod, boolean covered) {
        Key key = new Key(dimension, rx, rz, lod, 0);
        seen(key);
        if (lod < 4 && !ENTRIES.containsKey(key)) peekCoarse(store, dimension, rx, rz);
        Entry e = ENTRIES.computeIfAbsent(key, k -> new Entry());
        e.lastUsed = ++clock;
        takeOver(e);
        if (prepare(store, key, e, covered ? COVERED_PAUSE : REDRAW_PAUSE)) {
            int gen = generation;
            Minecraft mc = Minecraft.getInstance();
            long number = ImageThreads.nextNumber();
            if (e.id == null) ImageThreads.queue(ImageThreads.PEEK, number, () -> computeTile(mc, store, key, e, gen, false, number));
            else ImageThreads.queue(e.fresh ? ImageThreads.DRAW : ImageThreads.REFRESH, number, () -> computeTile(mc, store, key, e, gen, false, 0));
        }
        if (e.id != null) return new Tex(e.id, e.size);
        if (lod < 4) {
            // Das Viertelbild gilt als sichtbar, solange es unterwegs ist: sonst würde es bei der Ankunft verworfen und nie mehr geholt.
            Key coarse = new Key(dimension, rx, rz, 4, 0);
            Entry waiting = ENTRIES.get(coarse);
            if (waiting != null && waiting.loading) seen(coarse);
        }
        // Nothing of this resolution yet: the same tile coarser or finer is far better than a gray square while zooming.
        // The nearest resolution first, the finer ones before the coarser ones.
        for (int other = lod >> 1; other >= 1; other >>= 1) {
            Tex tex = loaded(dimension, rx, rz, other);
            if (tex != null) return tex;
        }
        for (int other = lod << 1; other <= 16; other <<= 1) {
            Tex tex = loaded(dimension, rx, rz, other);
            if (tex != null) return tex;
        }
        return null;
    }

    private static Tex loaded(String dimension, int rx, int rz, int lod) {
        Entry f = ENTRIES.get(new Key(dimension, rx, rz, lod, 0));
        if (f == null || f.id == null) return null;
        f.lastUsed = ++clock;
        return new Tex(f.id, f.size);
    }

    /**
     * Holt das abgelegte Viertel-Bild der Kachel (vorab gezeichnet, siehe {@link #prebuild}), ohne zu rechnen: es steht da,
     * bis das scharfe Bild fertig ist. Game thread.
     */
    private static void peekCoarse(MapStore store, String dimension, int rx, int rz) {
        Key key = new Key(dimension, rx, rz, 4, 0);
        if (ENTRIES.containsKey(key)) return;
        Entry e = new Entry();
        ENTRIES.put(key, e);
        seen(key);
        e.lastUsed = ++clock;
        e.loading = true;
        int gen = generation, size = Region.SIZE / 4;
        Minecraft mc = Minecraft.getInstance();
        ImageThreads.queue(ImageThreads.PEEK, () -> {
            ImageCache.Held held = gen == generation ? ImageCache.load(store.imageFile(dimension, rx, rz, 4), size) : null;
            UPLOADS.add(() -> {
                e.loading = false;
                // Stand -1: wird die Kachel in dieser Auflösung gebraucht, wird sie neu gezeichnet.
                if (held != null) upload(mc, key, e, held.argb(), size, -1, gen, false);
            });
        });
    }

    /**
     * Keeps the texture of a map tile ready without anyone looking at it: the map lies open in a moment and everything is
     * already there. Computed on the slow warm-up thread, uploaded spread over many ticks. Game thread.
     */
    static void warm(MapStore store, String dimension, int rx, int rz, int lod) {
        Key key = new Key(dimension, rx, rz, lod, 0);
        Entry e = ENTRIES.computeIfAbsent(key, k -> new Entry());
        e.lastUsed = ++clock;
        // Niemand sieht hin: Öffnet sich die Karte, frischt sie ein älteres Bild sofort selbst auf.
        if (prepare(store, key, e, COVERED_PAUSE)) {
            e.requestedAt = 0; // nobody waits for a warmed tile: it must not count as the time a visible piece takes
            int gen = generation;
            Minecraft mc = Minecraft.getInstance();
            e.queued = true;
            ImageThreads.warmPool().submit(() -> {
                if (!e.queued) return; // inzwischen von den Rechenfäden übernommen
                e.queued = false;
                computeTile(mc, store, key, e, gen, true, 0);
            });
        }
    }

    /**
     * Reads the tile and draws its image, on one of the computing threads; the upload itself waits for the game thread.
     * {@code first} not 0: nothing of it is shown yet, so only the kept image is fetched now; drawing is queued again, at the
     * same place in the line (the number {@code first}), behind the kept images of the others.
     */
    private static void computeTile(Minecraft mc, MapStore store, Key key, Entry e, int gen, boolean warm, long first) {
        try {
            if (gen != generation) {
                mc.execute(() -> e.loading = false);
                return;
            }
            // Read without the lock of the store: the recording on the game tick must not wait for a file.
            if (!warm && !visible(key)) {
                cancelCompute(mc, e);
                return;
            }
            int size = Region.SIZE / key.lod();
            // Zuerst das abgelegte Bild: gleicher Stand der Kacheldateien, dann ist nichts zu rechnen.
            long state = ImageAge.changes(store, key); // vor dem Lesen: was danach kommt, macht das Bild wieder veraltet
            boolean lit = Settings.lightingOn();
            int strength = Settings.shadowStrength, length = Settings.shadowLength;
            long stamp = KeptTileImages.imageStamp(store, key, lit, strength, length);
            Path cached = store.imageFile(key.dimension(), key.rx(), key.rz(), key.lod());
            if (stamp != 0) {
                int[] image = ImageCache.read(cached, stamp, size);
                if (image != null) {
                    (warm ? UPLOADS_WARM : UPLOADS).add(() -> {
                        try {
                            upload(mc, key, e, image, size, state, gen, warm);
                        } finally {
                            e.loading = false; // auch wenn das Hochladen scheitert: sonst würde die Kachel nie mehr gerechnet
                        }
                    });
                    return;
                }
            }
            if (first != 0) {
                // Ein älteres Bild dieser Kachel (vor dem Neustart, vor den letzten Blöcken) ist viel besser als eine graue Fläche.
                ImageCache.Held old = store.cachedVersion(key.dimension(), key.rx(), key.rz()) >= 0
                        || store.tileFileExists(key.dimension(), key.rx(), key.rz()) ? ImageCache.load(cached, size) : null;
                if (old != null) UPLOADS.add(() -> {
                    if (gen != generation || !visible(key)) return;
                    upload(mc, key, e, old.argb(), size, -1, gen, false); // Stand -1: bleibt veraltet, bis neu gezeichnet ist
                });
                ImageThreads.queue(old != null ? ImageThreads.REFRESH : ImageThreads.DRAW, first, () -> computeTile(mc, store, key, e, gen, false, 0));
                return;
            }
            long from = System.nanoTime();
            // Die Rechenfäden teilen sich gelesene Kacheln: jede sind 6 MB, die sonst je Bild neu entstehen.
            String layer = Names.fixed(key.dimension()); // der Regler darf beim Zeichnen weiterwandern
            Region region = store.viewRegion(layer, key.rx(), key.rz());
            if (region == null) {
                // A file that is there but could not be read is not an empty tile: try again on a later frame (a few times).
                boolean there = store.tileFileExists(key.dimension(), key.rx(), key.rz());
                mc.execute(() -> {
                    if (!there && e.id != null) { // die Kachel gibt es nicht mehr: auch kein altes Bild davon zeigen
                        release(mc, e);
                        e.size = 0;
                        resized = true;
                    }
                    if (!there || ++e.failedReads >= 3) e.empty = true;
                    if (!there) e.failedReads = 0;
                    e.state = state;
                    e.loading = false;
                });
                return;
            }
            if (!warm && !visible(key)) {
                cancelCompute(mc, e);
                return;
            }
            // In voller Auflösung reichen Schatten und Gelände über den Kachelrand: dann gehören die Nachbarn dazu.
            Overview.Shading shading = !lit ? null : new Overview.Shading(strength, length,
                    key.lod() > 1 ? null : (dx, dz) -> store.heights(layer, key.rx() + dx, key.rz() + dz));
            int[] image = Overview.colors(region, BlockTextureStore.texturesFor(store), key.lod(), shading);
            e.took = System.nanoTime() - from;
            (warm ? UPLOADS_WARM : UPLOADS).add(() -> {
                try {
                    upload(mc, key, e, image, size, state, gen, warm);
                    e.cut = ImageAge.cut(layer);
                } finally {
                    e.loading = false;
                }
            });
            // Erst nach dem Einreihen ablegen, und nur, wenn sich die Dateien beim Zeichnen nicht geändert haben.
            if (stamp != 0 && stamp == KeptTileImages.imageStamp(store, key, lit, strength, length)) {
                try {
                    ImageCache.write(cached, stamp, size, image);
                } catch (IOException ex) {
                    MilosMapClient.LOG.warn("Could not keep the map image", ex);
                }
            }
        } catch (RuntimeException ex) {
            MilosMapClient.LOG.warn("Could not compute map image", ex);
            mc.execute(() -> e.loading = false);
        }
    }
}
