package io.github.josuam.milosmap.share.core;

import java.util.List;

/**
 * Draws a block model as seen from straight above, from its faces. Faces that point upwards are projected with their texture.
 * Models made only of upright faces (grass, flowers, crops, saplings) have nothing to project, so they are drawn slightly
 * from the side, leaning to the north.
 */
public final class TopView {
    /**
     * One face of the model. {@code pos}: four corners {x, y, z} in blocks (0 to 1); {@code uv}: their position in the
     * texture (0 to 1); {@code texture}: square ARGB pixels of side length {@code size}.
     */
    public record Face(float[][] pos, float[][] uv, int[] texture, int size, boolean tinted) {}

    /** The finished picture; {@code tinted}: most of its pixels come from faces that are coloured by the biome. */
    public record View(int[] argb, int size, boolean tinted, boolean upright) {}

    private TopView() {}

    /** {@code null} if nothing of the model can be shown. */
    public static View draw(List<Face> faces) {
        int size = 16;
        for (Face f : faces) size = Math.max(size, Math.min(64, f.size()));
        int[] out = new int[size * size];
        float[] depth = new float[size * size];
        boolean[] tinted = new boolean[size * size];
        java.util.Arrays.fill(depth, -Float.MAX_VALUE);
        for (Face f : faces) {
            if (!pointsUp(f.pos())) continue;
            triangle(f, 0, 1, 2, out, depth, tinted, size);
            triangle(f, 0, 2, 3, out, depth, tinted, size);
        }
        int covered = 0, coloured = 0;
        for (int i = 0; i < out.length; i++) {
            if ((out[i] >>> 24) == 0) continue;
            covered++;
            if (tinted[i]) coloured++;
        }
        if (covered > 0) return new View(out, size, coloured * 2 > covered, false);
        return upright(faces, size);
    }

    /** Whether the face can be seen from above (its normal has a part pointing up). */
    static boolean pointsUp(float[][] p) {
        float ax = p[1][0] - p[0][0], az = p[1][2] - p[0][2];
        float bx = p[2][0] - p[0][0], bz = p[2][2] - p[0][2];
        // y component of the normal (cross product of two edges); corners are listed counter-clockwise seen from outside.
        return az * bx - ax * bz > 1e-4f;
    }

    private static void triangle(Face f, int a, int b, int c, int[] out, float[] depth, boolean[] tinted, int size) {
        float[][] p = f.pos(), uv = f.uv();
        float ax = p[a][0] * size, az = p[a][2] * size, bx = p[b][0] * size, bz = p[b][2] * size, cx = p[c][0] * size, cz = p[c][2] * size;
        float area = (bx - ax) * (cz - az) - (cx - ax) * (bz - az);
        if (Math.abs(area) < 1e-6f) return;
        int x0 = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx)))), x1 = Math.min(size - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx))));
        int z0 = Math.max(0, (int) Math.floor(Math.min(az, Math.min(bz, cz)))), z1 = Math.min(size - 1, (int) Math.ceil(Math.max(az, Math.max(bz, cz))));
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                float px = x + 0.5f, pz = z + 0.5f;
                float wb = ((px - ax) * (cz - az) - (cx - ax) * (pz - az)) / area;
                float wc = ((bx - ax) * (pz - az) - (px - ax) * (bz - az)) / area;
                float wa = 1f - wb - wc;
                if (wa < -1e-4f || wb < -1e-4f || wc < -1e-4f) continue;
                float y = wa * p[a][1] + wb * p[b][1] + wc * p[c][1];
                int i = z * size + x;
                if (y < depth[i]) continue;
                float u = wa * uv[a][0] + wb * uv[b][0] + wc * uv[c][0];
                float v = wa * uv[a][1] + wb * uv[b][1] + wc * uv[c][1];
                int tx = Math.max(0, Math.min(f.size() - 1, (int) (u * f.size())));
                int ty = Math.max(0, Math.min(f.size() - 1, (int) (v * f.size())));
                int colour = f.texture()[ty * f.size() + tx];
                if ((colour >>> 24) < 16) continue; // a hole in the texture: what lies below stays visible
                out[i] = colour;
                depth[i] = y;
                tinted[i] = f.tinted();
            }
        }
    }

    /**
     * A plant has nothing that faces up. It is drawn as if looked at slightly from the south: what stands higher lies further
     * to the north. So blades and blossoms show exactly as in the texture, with the gaps between them.
     */
    private static View upright(List<Face> faces, int size) {
        int[] out = new int[size * size];
        float[] depth = new float[size * size];
        boolean[] tinted = new boolean[size * size];
        java.util.Arrays.fill(depth, -Float.MAX_VALUE);
        for (Face f : faces) {
            float[][] leaning = new float[4][];
            for (int i = 0; i < 4; i++) {
                float[] p = f.pos()[i];
                float y = Math.max(0f, Math.min(1f, p[1]));
                leaning[i] = new float[] {p[0], p[1], p[2] * 0.45f + (1f - y) * 0.55f};
            }
            Face lean = new Face(leaning, f.uv(), f.texture(), f.size(), f.tinted());
            triangle(lean, 0, 1, 2, out, depth, tinted, size);
            triangle(lean, 0, 2, 3, out, depth, tinted, size);
        }
        int covered = 0, coloured = 0;
        for (int i = 0; i < out.length; i++) {
            if ((out[i] >>> 24) == 0) continue;
            covered++;
            if (tinted[i]) coloured++;
        }
        if (covered == 0) return null;
        return new View(crop(faces) ? closeCrop(out, size) : out, size, coloured * 2 > covered, true);
    }

    /** Ob das Modell ein Feldgewächs ist: mehrere gleichlaufende Flächen quer durch den ganzen Block. */
    private static boolean crop(List<Face> faces) {
        float first = Float.NaN;
        for (Face f : faces) {
            float[][] p = f.pos();
            float z = p[0][2], low = p[0][0], high = p[0][0];
            boolean flat = true;
            for (float[] corner : p) {
                flat &= Math.abs(corner[2] - z) < 1e-3f;
                low = Math.min(low, corner[0]);
                high = Math.max(high, corner[0]);
            }
            if (!flat || high - low < 0.9f) continue;
            if (Float.isNaN(first)) first = z;
            else if (Math.abs(first - z) > 0.2f) return true;
        }
        return false;
    }

    /**
     * Schließt die Lücken eines hochgewachsenen Feldgewächses: Von oben gesehen stünde sonst zwischen den Blöcken ein Streifen
     * Ackerboden (rotbraune Striche im Feld). Junge Saat bleibt, wie sie ist.
     */
    public static int[] closeCrop(int[] argb, int size) {
        int top = -1, bottom = -1;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if ((argb[y * size + x] >>> 24) < 16) continue;
                if (top < 0) top = y;
                bottom = y;
                break;
            }
        }
        if (top < 0 || (bottom - top + 1) * 16 < size * 7) return argb;
        int rows = bottom - top + 1;
        int[] out = new int[size * size];
        for (int y = 0; y < size; y++) System.arraycopy(argb, (top + y * rows / size) * size, out, y * size, size);
        long r = 0, g = 0, b = 0;
        int covered = 0;
        for (int c : out) {
            if ((c >>> 24) < 16) continue;
            r += (c >> 16) & 255;
            g += (c >> 8) & 255;
            b += c & 255;
            covered++;
        }
        // Nie ganz deckend: sonst gälte der Block als fest, der Acker darunter fehlte und das Feld läge einen Block höher.
        for (int i = 0; i < out.length; i++) if ((out[i] >>> 24) == 255) out[i] = out[i] & 0xFFFFFF | 0xFE000000;
        if (covered * 2 < out.length) return out;
        // In den Lücken der dunklere Schatten der Halme, nicht ganz deckend: der Block gilt so weiter als durchsichtig.
        int gap = 0xE0000000 | (int) (r / covered * 3 / 4) << 16 | (int) (g / covered * 3 / 4) << 8 | (int) (b / covered * 3 / 4);
        for (int i = 0; i < out.length; i++) if ((out[i] >>> 24) < 16) out[i] = gap;
        return out;
    }
}
