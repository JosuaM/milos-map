package io.github.josuam.milosmap.mapimage;

import static io.github.josuam.milosmap.mapimage.MapTextures.*;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.ImageCache;
import io.github.josuam.milosmap.core.Light;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Overview;
import io.github.josuam.milosmap.core.Region;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;

/** Die auf der Platte abgelegten Kachelbilder: ihr Stand und das Vorbauen der herausgezoomten. */
final class KeptTileImages {
    private static volatile boolean prebuilding;
    /** Nur für den Vorwärm-Faden: die Kacheln, deren Übersichtsbilder noch zu prüfen sind. */
    private static final ArrayDeque<int[]> TO_BUILD = new ArrayDeque<>();
    private static MapStore builtStore;
    private static String builtLayer;
    private static long builtListed;

    private KeptTileImages() {}

    /**
     * Legt nebenbei für jede Kachel das herausgezoomte Bild auf die Platte (je Aufruf höchstens eines): beim ersten Öffnen
     * weit herausgezoomt ist dann alles sofort da. Game thread.
     */
    static void prebuild(MapStore store, String layer) {
        if (prebuilding) return;
        prebuilding = true;
        int gen = generation;
        ImageThreads.warmPool().submit(() -> {
            try {
                boolean other = builtStore != store || !layer.equals(builtLayer);
                if (other || TO_BUILD.isEmpty() && System.nanoTime() - builtListed > 60_000_000_000L) {
                    builtStore = store;
                    builtLayer = layer;
                    builtListed = System.nanoTime();
                    TO_BUILD.clear();
                    TO_BUILD.addAll(store.regions(layer));
                }
                for (int[] r = TO_BUILD.poll(); r != null && gen == generation; r = TO_BUILD.poll()) {
                    if (keepImages(store, layer, r[0], r[1])) break;
                }
            } catch (RuntimeException ex) {
                MilosMapClient.LOG.warn("Could not prepare map images", ex);
            } finally {
                prebuilding = false;
            }
        });
    }

    /** Die herausgezoomten Bilder einer Kachel, falls sie fehlen; {@code false}: nichts zu tun. */
    private static boolean keepImages(MapStore store, String layer, int rx, int rz) {
        boolean all = true;
        for (int lod = 2; lod <= 16; lod <<= 1) all &= Files.exists(store.imageFile(layer, rx, rz, lod));
        if (all) return false;
        boolean lit = Settings.lightingOn();
        int strength = Settings.shadowStrength, length = Settings.shadowLength;
        Key key = new Key(layer, rx, rz, 4, 0);
        long stamp = imageStamp(store, key, lit, strength, length);
        Region region = stamp == 0 ? null : store.readRegion(layer, rx, rz);
        if (region == null) return false;
        for (int lod = 2; lod <= 16; lod <<= 1) {
            int[] image = Overview.colors(region, BlockTextureStore.texturesFor(store), lod, lit ? new Overview.Shading(strength, length, null) : null);
            if (stamp != imageStamp(store, key, lit, strength, length)) break; // währenddessen neu geschrieben
            try {
                ImageCache.write(store.imageFile(layer, rx, rz, lod), stamp, Region.SIZE / lod, image);
            } catch (IOException ex) {
                MilosMapClient.LOG.warn("Could not keep the map image", ex);
            }
        }
        return true;
    }

    /** Stand, für den ein abgelegtes Kachelbild gilt; {@code 0}: nichts ablegen und nichts Abgelegtes nehmen. */
    static long imageStamp(MapStore store, Key key, boolean lit, int strength, int length) {
        long stamp = key.lod() > 1 || !lit ? store.fileStamp(key.dimension(), key.rx(), key.rz()) : store.surroundingStamp(key.dimension(), key.rx(), key.rz());
        if (stamp == 0) return 0;
        if (lit) stamp = stamp * 1_000_003 + Light.LOOK * 100_000_000L + Light.sun() * 1_000_000L + strength * 1000L + length;
        return stamp * 31 + Overview.LOOK + (io.github.josuam.milosmap.core.LeafGraphics.cutout() ? 157 : 158);
    }
}
