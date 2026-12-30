package io.github.josuam.milosmap.sharedmap;

import static io.github.josuam.milosmap.mapimage.MapTextures.*;
import io.github.josuam.milosmap.mapimage.GpuImage;
import io.github.josuam.milosmap.mapimage.ImageThreads;
import io.github.josuam.milosmap.Messung;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.ImageCache;
import io.github.josuam.milosmap.core.MapStore;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Die Übersichtsbilder der Webseite für geteilte Kacheln: lesen, verkleinern, als Textur bereitstellen. */
public final class OverviewImages {
    private OverviewImages() {}

    /**
     * Die Mod bringt den WebP-Leser für die Übersichtsbilder der Webseite mit, aber Java sucht von selbst nur in seinen eigenen
     * Bibliotheken: ohne diese Anmeldung bliebe jedes Übersichtsbild unlesbar.
     */
    public static void registerImageReaders() {
        try {
            var reader = Class.forName("com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi").getDeclaredConstructor().newInstance();
            javax.imageio.spi.IIORegistry.getDefaultInstance().registerServiceProvider(reader);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            MilosMapClient.LOG.warn("Could not register the WebP reader", e);
        }
    }

    /**
     * The website's overview image of a shared map tile (512 blocks), drawn smoothly. Shown while the tile itself is still
     * being built, so zooming in never shows a bare gray square. {@code needed}: whether it is worth decoding now (far out,
     * or the tile is not ready); a cached image is returned either way.
     */
    public static Identifier overview(String layer, int rx, int rz, boolean needed) {
        Key key = new Key(layer, rx, rz, -1, 0);
        seen(key);
        Entry e = ENTRIES.computeIfAbsent(key, k -> new Entry());
        e.lastUsed = ++clock;
        Path file = SharedMap.overview(layer, rx, rz);
        if (file == null) return e.id;
        if (needed && !e.loading && e.retryAt <= System.currentTimeMillis() && (e.id == null || !file.equals(e.source))) {
            e.loading = true;
            e.requestedAt = System.nanoTime();
            int gen = generation;
            Minecraft mc = Minecraft.getInstance();
            ImageThreads.queue(ImageThreads.DRAW, () -> {
                try {
                    if (gen != generation) return;
                    if (!visible(key)) {
                        cancelCompute(mc, e);
                        return;
                    }
                    // Das Entpacken der 1024er-WebP dauert spürbar: die verkleinerte Fassung liegt daneben. Der Dateiname nennt den
                    // Stand, und beim nächsten Stand räumt die Gemeinschaftskarte beide weg.
                    Path small = file.resolveSibling(file.getFileName() + ".small");
                    int[] held = ImageCache.read(small, 2, OVERVIEW);
                    int[] image = held != null ? held : overviewImage(file);
                    UPLOADS.add(() -> {
                        try {
                            uploadOverview(mc, key, e, image, file, gen);
                        } finally {
                            e.loading = false;
                        }
                    });
                    if (held == null) {
                        try {
                            ImageCache.write(small, 2, OVERVIEW, image);
                        } catch (IOException ex) {
                            MilosMapClient.LOG.warn("Could not keep the map overview", ex);
                        }
                    }
                } catch (RuntimeException ex) {
                    MilosMapClient.LOG.warn("Could not read map overview", ex);
                    e.retryAt = System.currentTimeMillis() + 10_000;
                    mc.execute(() -> e.loading = false);
                }
            });
        }
        return e.id;
    }

    /** The overview file as {@link #OVERVIEW} × {@link #OVERVIEW} ARGB pixels, smoothly scaled down like a browser does. */
    private static int[] overviewImage(Path file) {
        BufferedImage src;
        try {
            src = ImageIO.read(file.toFile());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        if (src == null) throw new IllegalArgumentException("Not an image: " + file);
        // Schrittweise halbieren: in einem Zug sieht die Glättung nur jeden vierten Bildpunkt, und das Bild rauscht.
        BufferedImage small = src;
        for (int side = src.getWidth(); small == src || side > OVERVIEW; ) {
            side = Math.max(OVERVIEW, side / 2);
            BufferedImage half = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = half.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(small, 0, 0, side, side, null);
            g.dispose();
            small = half;
        }
        return small.getRGB(0, 0, OVERVIEW, OVERVIEW, null, 0, OVERVIEW);
    }

    private static void uploadOverview(Minecraft mc, Key key, Entry e, int[] argb, Path file, int gen) {
        if (gen != generation || !visible(key)) {
            e.requestedAt = 0;
            Messung.verworfen();
            return;
        }
        Messung.upload();
        if (e.requestedAt != 0) {
            Messung.stueck(Messung.UEBERSICHT, System.nanoTime() - e.requestedAt);
            e.requestedAt = 0;
        }
        if (e.texture != null) {
            e.texture.update(argb);
        } else {
            String name = "overview/" + MapStore.folderName(key.dimension()).toLowerCase(Locale.ROOT) + "_" + key.rx() + "_" + key.rz();
            Identifier id = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, name);
            e.texture = GpuImage.smooth(id, MilosMapClient.MOD_ID + " " + name, OVERVIEW, OVERVIEW, argb);
            e.id = id;
            e.size = OVERVIEW;
            resized = true;
        }
        e.source = file;
        e.failedReads = 0;
    }
}
