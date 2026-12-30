package io.github.josuam.milosmap.optik;

import io.github.josuam.milosmap.core.MapPiece;
import io.github.josuam.milosmap.core.Glow;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Overview;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.core.Textures;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Zeichnet die Karte einer aufgezeichneten Welt ohne Spiel in allen Zoomstufen als PNG: zum Ansehen und Abstimmen der Optik.
 * Die Welt kommt aus {@code ./gradlew runClientGameTest -Pwelt}. Aufruf: {@code ./gradlew optik} (Bilder in build/optik/bilder).
 */
public final class Probe {
    private static final String LAYER = "minecraft_overworld";
    private static final int WIDE = 960, HIGH = 600;

    public static void main(String[] args) throws IOException {
        Path world = Path.of(args[0]), out = Path.of(args[1]);
        String only = args.length > 2 ? args[2] : "";
        Files.createDirectories(out);
        MapStore store = new MapStore(world, 64);
        Textures textures = new Textures(store);
        MapPiece piece = new MapPiece(store, textures);
        for (String line : Files.readAllLines(world.resolve("orte.txt"))) {
            String[] p = line.split(" ");
            int cx = Integer.parseInt(p[1]), cz = Integer.parseInt(p[2]);
            // Ein paar Lichter, falls die Aufzeichnung dort keine hat: Fackeln verstreut, eine Laterne, Lava.
            String[] lamps = {"torch", "torch", "torch", "campfire", "torch", "lava", "torch", "glow_lichen"};
            for (int i = 0; i < lamps.length; i++) lamp(store, cx - 50 + (i * 37) % 100, cz - 30 + (i * 23) % 60, lamps[i]);
            // Nah: Stücke mit Blocktexturen, wie im Spiel aus Teilen zusammengesetzt.
            for (int px : new int[] {64, 32, 16, 8, 4, 2}) {
                if (!only.isEmpty() && !only.equals("p" + px)) continue;
                long t = System.nanoTime();
                int blocks = px >= 64 ? 16 : px >= 8 ? 32 : px >= 4 ? 64 : 128;
                int bw = WIDE / px, bh = HIGH / px, x0 = Math.floorDiv(cx - bw / 2, blocks) * blocks, z0 = Math.floorDiv(cz - bh / 2, blocks) * blocks;
                int nx = (bw + blocks - 1) / blocks + 1, nz = (bh + blocks - 1) / blocks + 1;
                BufferedImage image = new BufferedImage(nx * blocks * px, nz * blocks * px, BufferedImage.TYPE_INT_ARGB);
                for (int j = 0; j < nz; j++) {
                    for (int i = 0; i < nx; i++) {
                        int[] part = piece.draw(LAYER, x0 + i * blocks, z0 + j * blocks, blocks, px, 40, 100, true, () -> false);
                        image.setRGB(i * blocks * px, j * blocks * px, blocks * px, blocks * px, part, 0, blocks * px);
                    }
                }
                write(image, out.resolve(p[0] + "-nah-" + String.format("%02d", px) + ".png"));
                if (px == 32 || px == 8 || px == 2) {
                    night(image, Glow.levels(Glow.of(store, LAYER), x0, z0, nx * blocks, nz * blocks, 1), nx * blocks, px);
                    write(image, out.resolve(p[0] + "-nacht-" + String.format("%02d", px) + ".png"));
                }
                System.out.println(p[0] + " " + px + " px: " + (System.nanoTime() - t) / 1_000_000 + " ms");
            }
            // Weit: Kachelbilder mit 1 bis 16 Blöcken je Bildpunkt.
            for (int lod : new int[] {1, 2, 4, 8, 16}) {
                if (!only.isEmpty() && !only.equals("l" + lod)) continue;
                long t = System.nanoTime();
                int n = Region.SIZE / lod, reach = lod == 1 ? 0 : lod <= 4 ? 1 : 2, count = 2 * reach + 1;
                int rx0 = Math.floorDiv(cx, Region.SIZE) - reach, rz0 = Math.floorDiv(cz, Region.SIZE) - reach;
                BufferedImage image = new BufferedImage(count * n, count * n, BufferedImage.TYPE_INT_ARGB);
                for (int j = 0; j < count; j++) {
                    for (int i = 0; i < count; i++) {
                        int rx = rx0 + i, rz = rz0 + j;
                        Region region = store.viewRegion(LAYER, rx, rz);
                        if (region == null) continue;
                        Overview.Shading shading = new Overview.Shading(40, 100, (dx, dz) -> store.heights(LAYER, rx + dx, rz + dz));
                        image.setRGB(i * n, j * n, n, n, Overview.colors(region, textures, lod, shading), 0, n);
                    }
                }
                write(image, out.resolve(p[0] + "-weit-" + String.format("%02d", lod) + ".png"));
                System.out.println(p[0] + " 1:" + lod + ": " + (System.nanoTime() - t) / 1_000_000 + " ms");
            }
        }
    }

    private static void lamp(MapStore store, int x, int z, String name) throws IOException {
        int rx = Math.floorDiv(x, Region.SIZE), rz = Math.floorDiv(z, Region.SIZE);
        Region region = store.readRegion(LAYER, rx, rz);
        int id = 0;
        for (int k = 1; k < store.palette.size(); k++) {
            var entry = store.palette.get(k);
            if (entry != null && entry.blockName().equals("minecraft:" + name)) { id = k; break; }
        }
        if (region == null || id == 0) return;
        int i = Region.index(x, z);
        if (region.paletteId[2][i] == 0 || region.paletteId[0][i] == id) return;
        region.paletteId[0][i] = (short) id;
        region.height[0][i] = (short) (region.height[2][i] + 1);
        region.tint[0][i] = 0xFFFFFF;
        region.write(store.root().resolve(LAYER).resolve("r." + rx + "." + rz + ".hrm"));
    }

    /** Legt den Schleier der Nacht über das Bild, zwischen den Blockmitten weich verlaufend (wie die Grafikkarte es tut). */
    private static void night(BufferedImage image, float[] levels, int wide, int px) {
        int high = image.getHeight() / px;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                float level = 0;
                if (levels != null) {
                    float fx = (x + 0.5f) / px - 0.5f, fz = (y + 0.5f) / px - 0.5f;
                    int ix = Math.max(0, Math.min(wide - 2, (int) Math.floor(fx))), iz = Math.max(0, Math.min(high - 2, (int) Math.floor(fz)));
                    float u = Math.max(0, Math.min(1, fx - ix)), v = Math.max(0, Math.min(1, fz - iz));
                    float top = levels[iz * wide + ix] * (1 - u) + levels[iz * wide + ix + 1] * u;
                    float bottom = levels[(iz + 1) * wide + ix] * (1 - u) + levels[(iz + 1) * wide + ix + 1] * u;
                    level = top * (1 - v) + bottom * v;
                }
                int veil = Glow.veil(level), c = image.getRGB(x, y);
                if (c >>> 24 == 0) continue;
                int r = ((c >> 16) & 255) * (255 - ((veil >> 16) & 255)) / 255;
                int g = ((c >> 8) & 255) * (255 - ((veil >> 8) & 255)) / 255;
                int b = (c & 255) * (255 - (veil & 255)) / 255;
                image.setRGB(x, y, 0xFF000000 | r << 16 | g << 8 | b);
            }
        }
    }

    private static void write(BufferedImage image, Path file) throws IOException {
        BufferedImage dark = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = dark.createGraphics();
        g.setColor(new java.awt.Color(0x0E1116));
        g.fillRect(0, 0, dark.getWidth(), dark.getHeight());
        g.drawImage(image, 0, 0, null);
        g.dispose();
        ImageIO.write(dark, "png", file.toFile());
    }
}
