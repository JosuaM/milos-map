package io.github.josuam.milosmap;

import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.mapimage.GpuImage;
import io.github.josuam.milosmap.share.core.Web;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Kleine Bilder aus dem Netz für andere Teile der Mod: holen und als Textur bereithalten. */
public final class MapPictures {
    /** Ein Bild auf der Grafikkarte; auf dem Spielthread anlegen und schließen. */
    public static final class Picture implements AutoCloseable {
        private final GpuImage image;
        private final int width, height;

        private Picture(GpuImage image, int width, int height) {
            this.image = image;
            this.width = width;
            this.height = height;
        }

        public Identifier id() { return image.id; }

        public int width() { return width; }

        public int height() { return height; }

        public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
            Compat.blit(g, image.id, x, y, w, h, width, height);
        }

        @Override
        public void close() { image.close(); }
    }

    private MapPictures() {}

    public static Picture picture(String name, int width, int height, int[] argb) {
        Identifier id = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, name);
        return new Picture(new GpuImage(id, id.toString(), width, height, argb), width, height);
    }

    /** {@code null}, wenn es das nicht gibt oder nicht kommt. Nicht auf dem Spielthread. */
    public static byte[] fetch(URI address, int most) throws InterruptedException {
        try (HttpClient http = Edition.client().connectTimeout(Duration.ofSeconds(10)).build()) {
            HttpResponse<byte[]> answer = Web.get(http, HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(15)).build(), most, 20);
            return answer.statusCode() == 200 ? answer.body() : null;
        } catch (java.io.IOException | IllegalArgumentException e) {
            return null;
        }
    }
}
