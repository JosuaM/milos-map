package io.github.josuam.milosmap.core;

import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/** Loads the stored block textures and returns them in the requested size (pixels per block). */
public final class Textures {
    private record Image(int size, int[] argb) {}

    private static final Image MISSING = new Image(0, new int[0]);

    private final MapStore store;

    /** Several drawing threads read at the same time; entries that get computed twice are harmless. */
    private final Map<String, Image> raw = new ConcurrentHashMap<>();
    private final Map<Long, int[]> scaled = new ConcurrentHashMap<>();
    private final Map<Long, int[]> grainy = new ConcurrentHashMap<>();

    public Textures(MapStore store) { this.store = store; }

    Palette palette() { return store.palette; }

    /** Side length of the largest texture used so far (16 without a high-resolution resource pack). */
    public int largestSize() {
        int largest = 16;
        for (Image i : raw.values()) largest = Math.max(largest, i.size);
        return largest;
    }

    /** Reads a texture; for animated strips only the first (square) frame counts. {@code null} if the file is not an image. */
    public static int[] readSquare(Path file, int[] sizeOut) throws IOException {
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null) return null;
        int w = image.getWidth();
        int h = Math.min(image.getHeight(), w);
        int[] pixels = new int[w * h];
        if (isGray(image)) grayPixels(image, w, h, pixels);
        else image.getRGB(0, 0, w, h, pixels, 0, w);
        // Square crops only: for (rare) images wider than tall, take the left square.
        if (h < w) {
            int[] square = new int[h * h];
            for (int y = 0; y < h; y++) System.arraycopy(pixels, y * w, square, y * h, h);
            pixels = square;
            w = h;
        }
        sizeOut[0] = w;
        return pixels;
    }

    /** Stone, grass, leaves and water are stored as gray images. */
    public static boolean isGray(BufferedImage image) {
        return image.getColorModel().getColorSpace().getType() == ColorSpace.TYPE_GRAY && !(image.getColorModel() instanceof IndexColorModel);
    }

    /**
     * The values exactly as they are in the file. {@code getRGB} would treat gray as linear light and make it much brighter
     * than in the game (stone 185 instead of 125).
     */
    private static void grayPixels(BufferedImage image, int w, int h, int[] out) {
        var raster = image.getRaster();
        int bands = raster.getNumBands();
        int max = (1 << raster.getSampleModel().getSampleSize(0)) - 1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int v = raster.getSample(x, y, 0) * 255 / max;
                int a = bands > 1 ? raster.getSample(x, y, 1) * 255 / max : 255;
                if (bands == 1 && image.getColorModel().hasAlpha()) a = 255;
                out[y * w + x] = (a << 24) | (v << 16) | (v << 8) | v;
            }
        }
    }

    /** So oft scheiterte das Lesen; danach gilt die Textur als fehlend. */
    private final Map<String, Integer> failures = new ConcurrentHashMap<>();
    private static final int TRIES = 3;

    /** Das Bild aus deinem Ressourcenpaket geht vor. Eine Seite gilt nur, wenn sie zum selben Paket gehört wie die Oberseite. */
    private Path picture(String texture) {
        Path pack = store.textureFile("pack/" + texture);
        if (Files.isRegularFile(pack)) return pack;
        if (texture.startsWith(SIDE) && Files.isRegularFile(store.textureFile("pack/" + texture.substring(SIDE.length())))) return pack;
        return store.textureFile(texture);
    }

    /** {@code null}: es gibt sie nicht. Lässt sie sich nur gerade nicht lesen, scheitert der Aufruf: das darf niemand behalten. */
    private Image raw(String texture) throws IOException {
        Image image = raw.get(texture);
        if (image != null) return image == MISSING ? null : image;
        try {
            Path file = picture(texture);
            if (Files.isRegularFile(file)) {
                int[] size = new int[1];
                int[] pixels = readSquare(file, size);
                if (pixels != null) image = new Image(size[0], pixels);
            }
        } catch (IOException e) {
            if (failures.merge(texture, 1, Integer::sum) < TRIES) throw e;
            image = null;
        }
        raw.putIfAbsent(texture, image == null ? MISSING : image);
        return image;
    }

    /** The texture of a palette entry as s × s pixels (ARGB), ready for layering. Never {@code null}. */
    public int[] scaled(int paletteId, int s) {
        long key = ((long) paletteId << 17) | ((long) s << 1) | (LeafGraphics.cutout() ? 1 : 0);
        int[] existing = scaled.get(key);
        if (existing != null) return existing;
        int[] fresh;
        try {
            fresh = computeScaled(paletteId, s, false);
        } catch (IOException e) {
            // Gerade nicht lesbar: dieses eine Mal die Durchschnittsfarbe, beim nächsten Bild wird sie wieder gelesen.
            try {
                return computeScaled(paletteId, s, true);
            } catch (IOException never) {
                throw new java.io.UncheckedIOException(never);
            }
        }
        int[] previous = scaled.putIfAbsent(key, fresh);
        return previous != null ? previous : fresh;
    }

    /**
     * Wie {@link #scaled}, aber für die herausgezoomte Karte: gemittelt und zum Teil ein einzelner Bildpunkt des Originals. Nur gemittelt
     * wird jede Textur zur glatten Fläche; so behält sie ihre Körnung. Gilt nur für deckende Punkte, Durchsichtiges bleibt das Mittel.
     */
    int[] grainy(int paletteId, int s) {
        if (s >= 16) return scaled(paletteId, s);
        long key = ((long) paletteId << 17) | ((long) s << 1) | (LeafGraphics.cutout() ? 1 : 0);
        int[] existing = grainy.get(key);
        if (existing != null) return existing;
        int[] mean = scaled(paletteId, s), full = scaled(paletteId, 16), out = mean.clone();
        int step = 16 / s, share = s >= 4 ? 128 : 64; // von 256; bei zwei Punkten je Block halb so viel, sonst rauscht es
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                int i = y * s + x, a = mean[i], b = full[(y * step + step / 2) * 16 + x * step + step / 2];
                if ((a >>> 24) < 255 || (b >>> 24) < 255) continue;
                int even = (a & 0xFF00FF) * (256 - share) + (b & 0xFF00FF) * share >>> 8 & 0xFF00FF;
                int green = (a & 0x00FF00) * (256 - share) + (b & 0x00FF00) * share >>> 8 & 0x00FF00;
                out[i] = 0xFF000000 | even | green;
            }
        }
        // Eine gerade nicht lesbare Textur (nur ihre Durchschnittsfarbe) wird nicht festgehalten.
        if (scaled.containsKey(key)) grainy.put(key, out);
        return out;
    }

    private final Map<String, int[]> others = new ConcurrentHashMap<>();

    /** Wie {@link #scaled}, aber mit dem Bild, das eine andere Fassung des Blocks trägt ({@link Turns.Face#picture}). */
    int[] other(String picture, int paletteId, int s) {
        String key = picture + ' ' + paletteId + ' ' + s + ' ' + LeafGraphics.cutout();
        int[] existing = others.get(key);
        if (existing != null) return existing;
        try {
            if (raw(picture) == null) return scaled(paletteId, s);
            int[] fresh = computeScaled(picture, paletteId, s, false);
            others.put(key, fresh);
            return fresh;
        } catch (IOException e) {
            return scaled(paletteId, s); // gerade nicht lesbar
        }
    }

    private int[] computeScaled(int paletteId, int s, boolean plain) throws IOException {
        return computeScaled(null, paletteId, s, plain);
    }

    private int[] computeScaled(String picture, int paletteId, int s, boolean plain) throws IOException {
        Palette.Entry entry = store.palette.get(paletteId);
        int[] result = new int[s * s];
        if (entry == null || Hidden.hides(entry.blockName())) return result;
        String instead = Hidden.instead(entry.blockName());
        Image image = plain ? null : raw(picture != null ? picture : instead != null ? instead : entry.texture());
        int average = 0xFF000000 | (instead != null && image == null ? HOST : entry.average());
        if (image == null) {
            Arrays.fill(result, average);
        } else if (image.size == s) {
            System.arraycopy(image.argb, 0, result, 0, s * s);
        } else if (image.size < s) {
            // Enlarge without smoothing: hard pixels like in the game.
            for (int y = 0; y < s; y++) {
                int sy = y * image.size / s;
                for (int x = 0; x < s; x++) result[y * s + x] = image.argb[sy * image.size + x * image.size / s];
            }
        } else {
            shrink(image, s, result);
        }
        // Mit ausgeschnittenem Laub lassen die Löcher die tieferen Schichten der Säule sichtbar.
        if (entry.isLeaves() ? !LeafGraphics.cutout() : entry.isOpaque()) {
            int dark = darken(average, entry.isLeaves() ? 0.62 : 1.0);
            for (int i = 0; i < result.length; i++) {
                int a = result[i] >>> 24;
                if (a < 255) result[i] = a < 40 ? dark : (result[i] | 0xFF000000);
            }
        }
        return result;
    }

    /** Gestein, wenn das Bild dafür fehlt. */
    private static final int HOST = 0x7D7D7D;

    /** Ordner der Seitenansichten unter {@code textures/}, danach der Name der Textur von oben. */
    public static final String SIDE = "side/";

    /** Eine Blockseite: Farben und wie viel davon die Biomfarbe bekommt (0 bis 1); {@code soil}: unter der ersten Lage ist Erde. */
    record Side(int[] argb, float[] tinted, boolean soil) {}

    private final Map<Long, Side> sides = new ConcurrentHashMap<>();

    /** Die Seite eines Blocks mit {@code s × s} Bildpunkten; ohne eigenes Bild sieht sie aus wie die Oberseite (Stein, Laub, Bretter). */
    Side side(int paletteId, int s) {
        long key = ((long) paletteId << 16) | s;
        Side known = sides.get(key);
        if (known != null) return known;
        Palette.Entry entry = store.palette.get(paletteId);
        Image image = null;
        try {
            // Versteckte Erze und Fässer sehen ringsum aus wie oben.
            if (entry != null && Hidden.instead(entry.blockName()) == null) image = raw(SIDE + entry.texture());
        } catch (IOException e) {
            // Gerade nicht lesbar: dieses Mal wie die Oberseite.
            return top(paletteId, s, entry);
        }
        Side side;
        if (image == null) {
            side = top(paletteId, s, entry);
        } else {
            int[] argb = new int[s * s];
            if (image.size > s) shrink(image, s, argb);
            else for (int i = 0; i < argb.length; i++) argb[i] = image.argb[i / s * image.size / s * image.size + i % s * image.size / s];
            float[] tinted = new float[argb.length];
            for (int i = 0; i < argb.length; i++) tinted[i] = Math.max(0, Math.min(1, (255 - (argb[i] >>> 24)) / (float) (255 - TopView.TINTED)));
            side = new Side(argb, tinted, soil(entry.blockName()));
        }
        sides.put(key, side);
        return side;
    }

    /** Eine Kachel für Wand, Stamm oder ({@code top}) Boden: {@code s × s} deckende Bildpunkte, schon in der Biomfarbe. */
    int[] wall(int paletteId, int s, int tint, boolean top) {
        Side side = top ? top(paletteId, s, null) : side(paletteId, s);
        int[] out = new int[s * s];
        int r = 255 - ((tint >> 16) & 255), g = 255 - ((tint >> 8) & 255), b = 255 - (tint & 255);
        for (int i = 0; i < out.length; i++) {
            int c = side.argb[i];
            float share = side.tinted[i] / 255f;
            out[i] = 0xFF000000 | (int) (((c >> 16) & 255) * (1 - share * r) + 0.5f) << 16 | (int) (((c >> 8) & 255) * (1 - share * g) + 0.5f) << 8
                    | (int) ((c & 255) * (1 - share * b) + 0.5f);
        }
        return out;
    }

    /**
     * Eine Kachel für einen echten Block ({@link Pillars}) in seiner Biomfarbe. Glas und Wasser bleiben durchsichtig. Ohne {@code skin} die
     * mittlere Farbe. {@code face}: 0 oben, 1 und 2 die Seiten, 3 die Flamme ({@link Pillars#FLAME}). Bei {@link Pillars#CROSS} ist 0 das Bild
     * von oben und 1 das der gekreuzten Flächen.
     */
    int[] block(Pillars.Kind kind, Pillars.Skin skin, int s, int tint, int face, String picture) {
        boolean top = face == 0, crossed = (kind.flags() & Pillars.CROSS) != 0, flame = face == 3;
        int[] argb = null;
        float[] tinted = null;
        boolean parts = kind.boxes().length > 0, covers = (kind.flags() & 5) != 0;
        String own = skin == null || !parts || crossed && top ? null : flame ? skin.flame() : skin.face();
        if (flame) tint = 0xFFFFFF;
        if (own != null) {
            try {
                Image image = raw(own);
                if (image != null) {
                    argb = new int[s * s];
                    if (image.size > s) shrink(image, s, argb);
                    else for (int i = 0; i < argb.length; i++) argb[i] = image.argb[i / s * image.size / s * image.size + i % s * image.size / s];
                }
            } catch (IOException e) {
                // Gerade nicht lesbar: dieses Mal die mittlere Farbe.
            }
        } else if (skin != null && skin.id() != 0 && !flame) {
            Side side = picture != null ? shown(picture, skin.id(), s, top) : top ? top(skin.id(), s, null) : side(skin.id(), s);
            argb = side.argb;
            tinted = side.tinted;
        }
        // Dünnes (Kerzen, Stäbe): Sein Bild ist fast nur durchsichtig, und der Ausschnitt an der Seite träfe oft nichts. Dann die mittlere Farbe.
        if (parts && !crossed && !flame && !covers && argb != null && (kind.flags() & 2) == 0 && !kind.name().contains("glass") && !kind.name().contains("ice")) {
            int full = 0;
            for (int c : argb) if (c >>> 24 >= 128) full++;
            if (full < 0.4 * argb.length) { argb = null; tinted = null; }
        }
        int[] out = new int[s * s];
        // Ohne Bild bleibt Kleinzeug unsichtbar statt ein bunter Klotz; Scheiben bekommen einen Hauch Glas, sonst sind sie nur Striche.
        if ((crossed || flame) && argb == null) return out;
        boolean pane = parts && kind.name().contains("glass_pane");
        int r = 255 - ((tint >> 16) & 255), g = 255 - ((tint >> 8) & 255), b = 255 - (tint & 255);
        for (int i = 0; i < out.length; i++) {
            int c = argb == null ? 0xFF000000 | kind.color() : argb[i], alpha = c >>> 24;
            if (pane && argb != null && alpha < PANE) {
                alpha = PANE;
                c = kind.color();
            }
            float share = (tinted == null ? 1 : tinted[i]) / 255f;
            if (argb == null && (kind.flags() & 2) != 0) alpha = WATER;
            else if (argb == null) alpha = covers || parts ? 255 : GLASS;
            else if (covers && !(LeafGraphics.cutout() && (kind.flags() & Pillars.LEAF) != 0)) {
                if (tinted == null && alpha < 40) c = kind.color();
                alpha = 255;
            }
            out[i] = alpha << 24 | (int) (((c >> 16) & 255) * (1 - share * r) + 0.5f) << 16 | (int) (((c >> 8) & 255) * (1 - share * g) + 0.5f) << 8
                    | (int) ((c & 255) * (1 - share * b) + 0.5f);
        }
        return out;
    }

    /** Ein Bild eines Blockmodells als Kachel, mit seinen Löchern, in der Biomfarbe {@code tint}; {@code null}: nicht lesbar. */
    int[] sprite(String own, int s, int tint) {
        Image image;
        try {
            image = raw(own);
        } catch (IOException e) {
            return null;
        }
        if (image == null) return null;
        int[] out = new int[s * s];
        if (image.size > s) shrink(image, s, out);
        else for (int i = 0; i < out.length; i++) out[i] = image.argb[i / s * image.size / s * image.size + i % s * image.size / s];
        if (tint != 0xFFFFFF) {
            int r = tint >> 16 & 255, g = tint >> 8 & 255, b = tint & 255;
            for (int i = 0; i < out.length; i++) {
                int c = out[i];
                out[i] = c & 0xFF000000 | (c >> 16 & 255) * r / 255 << 16 | (c >> 8 & 255) * g / 255 << 8 | (c & 255) * b / 255;
            }
        }
        return out;
    }

    /** Deckkraft von Wasser ohne Bild, eines unbekannten durchsichtigen Blocks und einer Glasscheibe. */
    private static final int WATER = 0xC8, GLASS = 0x60, PANE = 0x50;

    /** Welcher Palettenblock unter diesem liegt ({@link Relief3d#below}), je Block und Tiefe gemerkt, solange die Palette nicht wächst. */
    private record Under(int paletteSize, Map<String, Integer> names, Map<Integer, Integer> known) {}

    private volatile Under under = new Under(-1, Map.of(), Map.of());

    private Under under() {
        Under u = under;
        int size = store.palette.size();
        if (u.paletteSize == size) return u;
        Map<String, Integer> names = new ConcurrentHashMap<>();
        for (int id = 1; id < size; id++) {
            Palette.Entry entry = store.palette.get(id);
            if (entry != null && entry.blockName() != null) names.putIfAbsent(entry.blockName(), id);
        }
        return under = new Under(size, names, new ConcurrentHashMap<>());
    }

    int below(int paletteId, float depth) {
        if (depth < 1) return paletteId;
        Under u = under();
        return u.known.computeIfAbsent(paletteId * 8 + (int) Math.min(depth, 4), key -> {
            Palette.Entry entry = store.palette.get(paletteId);
            if (entry != null) for (String name : Relief3d.below(entry.blockName(), depth)) if (u.names.containsKey(name)) return u.names.get(name);
            return paletteId;
        });
    }

    /** Der Stamm unter diesem Laub, 0: Die Palette kennt keinen. */
    int trunk(int paletteId) {
        Palette.Entry entry = store.palette.get(paletteId);
        return entry == null ? 0 : under().names.getOrDefault(Relief3d.trunk(entry.blockName()), 0);
    }

    private Side top(int paletteId, int s, Palette.Entry entry) {
        float[] tinted = new float[s * s];
        Arrays.fill(tinted, 1);
        return new Side(scaled(paletteId, s), tinted, false);
    }

    /** Eine Seite mit dem Bild einer anderen Fassung; bei Seiten steht in der Deckkraft, was das Biom färbt ({@link TopView#TINTED}). */
    private Side shown(String picture, int paletteId, int s, boolean top) {
        int[] argb = other(picture, paletteId, s);
        float[] tinted = new float[argb.length];
        // Ohne eigenes Seitenbild ist die Seite wie oben ganz gefärbt (Laub): Das Bild trägt dann keine Markierung und bliebe grau.
        boolean whole = top || !sided(paletteId);
        for (int i = 0; i < argb.length; i++) tinted[i] = whole ? 1 : Math.max(0, Math.min(1, (255 - (argb[i] >>> 24)) / (float) (255 - TopView.TINTED)));
        return new Side(argb, tinted, false);
    }

    private boolean sided(int paletteId) {
        Palette.Entry entry = store.palette.get(paletteId);
        try { return entry != null && Hidden.instead(entry.blockName()) == null && raw(SIDE + entry.texture()) != null; }
        catch (IOException e) { return false; }
    }

    /** Nach einer neu gespeicherten Seitenansicht: beim nächsten Bild wird sie gelesen. */
    public void sideStored(String texture) {
        if (raw.remove(SIDE + texture) != null) sides.clear();
    }

    /** Blöcke mit Bewuchs nur auf der Oberseite: Darunter liegt Erde, nicht noch einmal derselbe Block. */
    static boolean soil(String blockName) {
        String name = blockName == null ? "" : blockName.substring(blockName.indexOf(':') + 1);
        int slash = name.indexOf('/');
        if (slash >= 0) name = name.substring(0, slash);
        return switch (name) {
            case "grass_block", "podzol", "mycelium", "dirt_path", "farmland", "crimson_nylium", "warped_nylium" -> true;
            default -> false;
        };
    }

    /** Die Flächen aller Einträge zum Stand {@code revision} der Palette; 0: noch nicht gemessen. */
    private record Flats(int revision, int[] argb) {}

    private volatile Flats flats = new Flats(0, new int[0]);

    /**
     * Ein ganzer Block als eine Farbe (ARGB): der Durchschnitt genau der Bildpunkte, die nah herangezoomt dort stehen. Die
     * Deckkraft sagt, wie viel vom Darunter zu sehen bleibt: eine Blume bedeckt wenig, Glas mehr, Laub alles. Damit hat die
     * Karte weit draußen dieselben Farben wie nah.
     */
    public int flat(int paletteId) {
        Flats f = flats;
        if (f.revision == store.palette.revision() && paletteId < f.argb.length && f.argb[paletteId] != 0) return f.argb[paletteId];
        int revision = store.palette.revision();
        int[] pixels = null;
        while (pixels == null) {
            try {
                pixels = computeScaled(paletteId, 16, false);
            } catch (IOException e) {
                // Gerade nicht lesbar: noch einmal, nach TRIES Versuchen gilt das Bild als fehlend. Geraten wird nicht, die Bilder bleiben liegen.
            }
        }
        long alpha = 0;
        for (int c : pixels) alpha += c >>> 24;
        int cover = (int) ((alpha + pixels.length / 2) / pixels.length);
        int argb = cover == 0 ? 0xFFFFFF : cover << 24 | averageColor(pixels);
        synchronized (this) {
            f = flats;
            if (f.revision != revision || paletteId >= f.argb.length) {
                int size = Math.max(paletteId + 1, store.palette.size() + 64);
                f = new Flats(revision, f.revision == revision ? Arrays.copyOf(f.argb, size) : new int[size]);
            }
            f.argb[paletteId] = argb;
            flats = f;
        }
        return argb;
    }

    private static int darken(int argb, double factor) {
        int r = (int) (((argb >> 16) & 255) * factor), g = (int) (((argb >> 8) & 255) * factor), b = (int) ((argb & 255) * factor);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Shrinks by averaging over the covered area (weighted by alpha). */
    private static void shrink(Image image, int s, int[] out) {
        int size = image.size;
        for (int y = 0; y < s; y++) {
            int y0 = y * size / s, y1 = Math.max(y0 + 1, (y + 1) * size / s);
            for (int x = 0; x < s; x++) {
                int x0 = x * size / s, x1 = Math.max(x0 + 1, (x + 1) * size / s);
                long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
                int count = 0;
                for (int yy = y0; yy < y1; yy++) {
                    for (int xx = x0; xx < x1; xx++) {
                        int c = image.argb[yy * size + xx];
                        int a = c >>> 24;
                        sumA += a;
                        sumR += (long) ((c >> 16) & 255) * a;
                        sumG += (long) ((c >> 8) & 255) * a;
                        sumB += (long) (c & 255) * a;
                        count++;
                    }
                }
                if (sumA == 0) { out[y * s + x] = 0; continue; }
                int a = (int) (sumA / count);
                out[y * s + x] = (a << 24) | ((int) (sumR / sumA) << 16) | ((int) (sumG / sumA) << 8) | (int) (sumB / sumA);
            }
        }
    }

    /** Average colour of a texture (RGB, weighted by alpha). */
    public static int averageColor(int[] argb) {
        long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
        for (int c : argb) {
            int a = c >>> 24;
            sumA += a;
            sumR += (long) ((c >> 16) & 255) * a;
            sumG += (long) ((c >> 8) & 255) * a;
            sumB += (long) (c & 255) * a;
        }
        if (sumA == 0) return 0x808080;
        return ((int) (sumR / sumA) << 16) | ((int) (sumG / sumA) << 8) | (int) (sumB / sumA);
    }
}
