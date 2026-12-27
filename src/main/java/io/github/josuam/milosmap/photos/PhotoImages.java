package io.github.josuam.milosmap.photos;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/** Macht aus einem Screenshot ein Bild, das der Kartenserver nimmt: JPEG ohne Zusatzangaben, höchstens 700 KB. */
public final class PhotoImages {
    public static final int MOST_BYTES = 700 * 1024, MOST_WIDTH = 1920;

    private PhotoImages() {}

    public static byte[] jpeg(BufferedImage source) throws IOException {
        double scale = Math.min(1, MOST_WIDTH / (double) source.getWidth());
        while (true) {
            int w = Math.max(1, (int) (source.getWidth() * scale)), h = Math.max(1, (int) (source.getHeight() * scale));
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, w, h, null);
            g.dispose();
            for (float quality : new float[] {0.85f, 0.7f, 0.55f}) {
                byte[] bytes = encode(out, quality);
                if (bytes.length <= MOST_BYTES) return bytes;
            }
            scale *= 0.75;
        }
    }

    private static byte[] encode(BufferedImage image, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
