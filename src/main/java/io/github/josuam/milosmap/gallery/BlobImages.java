package io.github.josuam.milosmap.gallery;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.share.core.Line;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Bilder vom Kartenserver ({@code /<karte>/blobs/<id>}): mit der Anmeldung der Karte holen und gefahrlos entpacken. */
public final class BlobImages {
    static final int MOST_BYTES = 1 << 20;
    /** Mehr Bildpunkte wird nicht entpackt: ein kleines PNG kann riesig sein und den Speicher des Spiels sprengen. */
    private static final long MOST_PIXELS = 4096L * 4096;

    private BlobImages() {}

    /** Die Anfrage nach diesem Bild; {@code null} ohne Verbindung oder bei einer Kennung, die keine ist. */
    static HttpRequest.Builder request(String id) {
        Members.Access access = Members.access();
        Line line = Line.parse(ShareConfig.line);
        if (access == null || line == null || !id.matches("[a-z0-9_-]{1,60}")) return null;
        return HttpRequest.newBuilder(line.forMap(access.map()).action("blobs/" + id)).header("Authorization", "Bearer " + access.token());
    }

    /** Das Bild, höchstens {@code mostSide} Punkte je Seite; {@code null}, wenn es nicht kommt. Nichts davon auf dem Spielfaden. */
    public static CompletableFuture<BufferedImage> load(String id, int mostSide) {
        HttpRequest.Builder request = request(id);
        if (request == null) return CompletableFuture.completedFuture(null);
        HttpClient client = Edition.client().connectTimeout(Duration.ofSeconds(10)).build();
        return client.sendAsync(request.timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofByteArray())
                .thenApplyAsync(response -> response.statusCode() == 200 && response.body().length <= MOST_BYTES
                        ? decode(response.body(), mostSide) : null)
                .whenComplete((picture, error) -> client.close());
    }

    /** Höchstens {@code mostSide} Punkte je Seite; {@code null}: kein Bild. */
    static BufferedImage decode(byte[] data, int mostSide) {
        try {
            BufferedImage source;
            try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
                if (!readers.hasNext()) return null;
                ImageReader reader = readers.next();
                try {
                    reader.setInput(in, true, true);
                    if ((long) reader.getWidth(0) * reader.getHeight(0) > MOST_PIXELS) return null;
                    source = reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            double scale = Math.min(1, mostSide / (double) Math.max(source.getWidth(), source.getHeight()));
            int w = Math.max(1, (int) (source.getWidth() * scale)), h = Math.max(1, (int) (source.getHeight() * scale));
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, w, h, null);
            g.dispose();
            return out;
        } catch (IOException | RuntimeException e) {
            MilosMapClient.LOG.warn("Could not read a picture", e);
            return null;
        }
    }
}
