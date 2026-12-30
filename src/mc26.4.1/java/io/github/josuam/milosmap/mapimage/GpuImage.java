package io.github.josuam.milosmap.mapimage;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/** A registered texture made of ARGB pixels (Minecraft 26.4.1). Game thread only. */
public final class GpuImage implements AutoCloseable {
    public final Identifier id;
    private final int width, height;
    private final TextureResources texture;
    /**
     * Nur zum Hinübertragen, von allen Bildern gemeinsam benutzt (Spielthread, das Hochladen kopiert sofort): Je Bild ein eigener
     * Puffer hielt neben dem Grafikspeicher noch einmal das Doppelte im Hauptspeicher fest.
     */
    private static final Map<Integer, NativeImage> SHARED = new HashMap<>();
    private static final int SHARED_MOST = 1024;
    private static final int[] PART = new int[4096];

    public GpuImage(Identifier id, String label, int width, int height, int[] argb) {
        this(id, label, width, height, argb, FilterMode.NEAREST);
    }

    /** Smoothly scaled picture (the website's overview images), unlike the hard pixels of the map itself. */
    public static GpuImage smooth(Identifier id, String label, int width, int height, int[] argb) {
        return new GpuImage(id, label, width, height, argb, FilterMode.LINEAR);
    }

    private GpuImage(Identifier id, String label, int width, int height, int[] argb, FilterMode filter) {
        this.id = id;
        this.width = width;
        this.height = height;
        NativeImage transfer = filled(argb);
        try {
            // Nie über den Rand hinaus wiederholen. Kartenbilder auch beim Verkleinern nicht glätten: nahe 1:1 würden Hauskanten weich
            // (verglichen am 24.12.2026, weiter draußen war kein Unterschied zu sehen).
            texture = TextureResources.from2dImage(() -> label, transfer, RenderSystem.getSamplerCache().getClampToEdge(filter));
        } finally {
            done(transfer);
        }
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
    }

    public void update(int[] argb) {
        NativeImage transfer = filled(argb);
        try {
            transfer.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture.texture());
        } finally {
            done(transfer);
        }
    }

    /**
     * The ARGB pixels in the transfer buffer: converted outside and copied into the native memory in larger parts, instead of
     * hundreds of thousands of single pixel calls (several milliseconds of game thread per map tile). {@code argb} may be longer than the picture.
     */
    private NativeImage filled(int[] argb) {
        NativeImage transfer = shared() ? SHARED.computeIfAbsent(width, side -> new NativeImage(side, side, false)) : new NativeImage(width, height, false);
        IntBuffer to = transfer.getPixelBytes().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer(); // je Punkt R, G, B, A
        for (int at = 0, all = width * height; at < all; at += PART.length) {
            int n = Math.min(PART.length, all - at);
            for (int i = 0; i < n; i++) {
                int p = argb[at + i];
                PART[i] = p & 0xFF00FF00 | p >> 16 & 0xFF | (p & 0xFF) << 16;
            }
            to.put(PART, 0, n);
        }
        return transfer;
    }

    /** Kartenbilder haben nur wenige feste Größen; Fotos und Vorschauen jede beliebige. */
    private boolean shared() { return width == height && width <= SHARED_MOST && Integer.bitCount(width) == 1; }

    private void done(NativeImage transfer) {
        if (!shared()) transfer.close();
    }

    @Override
    public void close() {
        Minecraft.getInstance().getTextureManager().release(id);
        texture.close(); // the texture manager does not close external textures
    }
}
