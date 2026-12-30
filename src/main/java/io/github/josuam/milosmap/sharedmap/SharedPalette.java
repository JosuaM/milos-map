package io.github.josuam.milosmap.sharedmap;

import com.google.gson.JsonArray;
import io.github.josuam.milosmap.mapimage.MapTextures;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.SharedFormat;
import io.github.josuam.milosmap.core.Textures;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Übersetzt die Blocknummern der gemeinsamen Karte in die Palette des Kartenordners; dabei wird jedes Blockbild einmal aus dem
 * Atlas geschnitten. Gehört dem Arbeitsfaden.
 */
public final class SharedPalette {
    private static final int LAUB = 0x59AE30;

    private final MapStore store;
    private final SharedAssets assets;
    /** Before the block numbers of the website in the palette names: nothing for the map of the own line, else its label. */
    private final String webPrefix;
    private final Map<Integer, SharedFormat.Named> named = new HashMap<>();
    /** Number of the atlas of the website → id of the palette of this map folder. */
    private final Map<Integer, Short> ids = new HashMap<>();
    private final Map<Integer, Boolean> gray = new HashMap<>();

    public SharedPalette(MapStore store, SharedAssets assets, String webPrefix) {
        this.store = store;
        this.assets = assets;
        this.webPrefix = webPrefix;
    }

    /** Was der Server zu seinen Nummern dazusagt; die erste Angabe bleibt. */
    void learn(List<SharedFormat.Named> entries) {
        for (SharedFormat.Named n : entries) named.putIfAbsent(n.number(), n);
    }

    /** One column from the website's numbers into the ids of the map folder. */
    void column(char[] numbers, short[] heights, int[] colours, int at, int layerSize, boolean roof,
                short[] id, short[] height, int[] colour) throws IOException {
        if (roof) {
            // The nether of the map is its ceiling; anything far below it is from another height and is left out.
            int surface = Short.MIN_VALUE;
            for (int l = 2; l >= 0; l--) if (numbers[l * layerSize + at] != 0) { surface = heights[l * layerSize + at]; break; }
            if (surface != Short.MIN_VALUE && surface < 120) {
                for (int l = 0; l < 3; l++) { id[l] = 0; height[l] = 0; colour[l] = 0; }
                return;
            }
        }
        for (int l = 0; l < 3; l++) {
            int number = numbers[l * layerSize + at];
            if (number == 0) { id[l] = 0; height[l] = 0; colour[l] = 0; continue; }
            id[l] = paletteId(number);
            height[l] = heights[l * layerSize + at];
            int tint = colours[l * layerSize + at] & 0xFFFFFF;
            // Leaves without a colour of their own have a gray picture and would look white.
            if (tint == 0xFFFFFF && gray.getOrDefault(number, false)) tint = LAUB;
            colour[l] = tint;
        }
    }

    /** 1 = opaque, 2 = water, 4 = leaves. */
    public int flagsOf(int number) {
        if (number < SharedFormat.BLOCKS_FROM) {
            // Die index.js einer fremden Grundkarte hat vielleicht keine: dann haben ihre Nummern keine Eigenschaften.
            if (!(assets.index.get("flags") instanceof JsonArray f)) return 0;
            return number < f.size() ? f.get(number).getAsInt() : 1;
        }
        int place = listed(number);
        if (place >= 0) return assets.blocks.getAsJsonArray("bloecke").get(place).getAsJsonArray().get(1).getAsInt();
        SharedFormat.Named own = named.get(number);
        return own != null ? own.flags() : 1;
    }

    /** The place of a block number in the block list of the website, {@code -1} if it is not in it. */
    private int listed(int number) {
        SharedFormat.Named own = named.get(number);
        Integer byName = own == null || own.name().isEmpty() ? null : assets.blockPlaces.get(own.name());
        int place = -1;
        if (byName != null) place = byName;
        else if (own == null && number < SharedFormat.BLOCKS_TO) place = number - assets.blocks.get("ab").getAsInt();
        return place >= assets.blocks.getAsJsonArray("bloecke").size() ? -1 : place;
    }

    /** The palette entry for a number of the website: its picture is cut out of the atlas once. */
    private short paletteId(int number) throws IOException {
        Short known = ids.get(number);
        if (known != null) return known;
        SharedFormat.Named own = named.get(number);
        int cell, cols, place = -1, flags = flagsOf(number);
        BufferedImage atlas = assets.blockAtlas;
        cell = assets.blocks.get("cell").getAsInt();
        cols = assets.blocks.get("cols").getAsInt();
        if (number < SharedFormat.BLOCKS_FROM) {
            atlas = assets.baseAtlas;
            cell = assets.index.get("cell").getAsInt();
            cols = assets.index.get("cols").getAsInt();
            place = number;
        } else {
            place = listed(number);
        }
        int[] pixels;
        String texture;
        if (place >= 0 && (place / cols + 1) * cell <= atlas.getHeight()) {
            pixels = atlas.getRGB(place % cols * cell, place / cols * cell, cell, cell, null, 0, cell);
            texture = "web/" + webPrefix + number;
        } else {
            // Not in any picture list: a plain surface in the colour the server named.
            int rgb = 0x808080;
            if (own != null && own.colour().matches("#[0-9a-fA-F]{6}")) rgb = Integer.parseInt(own.colour().substring(1), 16);
            cell = 16;
            pixels = new int[cell * cell];
            java.util.Arrays.fill(pixels, 0xFF000000 | rgb);
            texture = "web/c" + Integer.toHexString(rgb);
        }
        // Nur, wenn sich das Bild geändert hat: die Rechenfäden lesen diese Dateien gleichzeitig.
        store(store.textureFile(texture), cell, pixels);
        int average = Textures.averageColor(pixels);
        if ((flags & 4) != 0) {
            int r = average >> 16 & 255, g = average >> 8 & 255, b = average & 255;
            gray.put(number, Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 20);
        }
        String name = own != null && !own.name().isEmpty() ? own.name() : nameOf(number, place);
        if (name == null) name = texture;
        side(name, texture);
        short id = (short) store.palette.idFor(texture, flags, average, name);
        store.palette.rename(id, name); // vor 0.50.0 stand hier nur die Nummer
        ids.put(number, id);
        return id;
    }

    /** Schreibt ein quadratisches Blockbild als PNG. {@code false}: Es lag schon genau so da. */
    private static boolean store(Path file, int cell, int[] pixels) throws IOException {
        BufferedImage tile = new BufferedImage(cell, cell, BufferedImage.TYPE_INT_ARGB);
        tile.setRGB(0, 0, cell, cell, pixels, 0, cell);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(tile, "png", png);
        byte[] picture = png.toByteArray();
        if (Files.isRegularFile(file) && java.util.Arrays.equals(Files.readAllBytes(file), picture)) return false;
        SharedDownloads.write(file, picture);
        return true;
    }

    /** Der Blockname zu einer Nummer der Webseite, oder {@code null}. */
    private String nameOf(int number, int place) {
        if (number >= SharedFormat.BLOCKS_FROM) return place < 0 ? null : assets.blocks.getAsJsonArray("bloecke").get(place).getAsJsonArray().get(0).getAsString();
        if (assets.baseNames == null || !assets.baseNames.get("atlas").getAsString().equals(assets.index.get("atlas").getAsString())) return null;
        JsonArray names = assets.baseNames.getAsJsonArray("namen");
        return number < names.size() && !names.get(number).isJsonNull() ? names.get(number).getAsString() : null;
    }

    /** Legt die Seitenansicht dieses Blocks neben seine Textur, wenn die Webseite eine hat ({@link io.github.josuam.milosmap.core.Relief3d}). */
    private void side(String name, String texture) throws IOException {
        if (assets.sides == null || !assets.sides.getAsJsonObject("seiten").has(name)) return;
        int place = assets.sides.getAsJsonObject("seiten").get(name).getAsInt(), cell = assets.sides.get("cell").getAsInt(), cols = assets.sides.get("cols").getAsInt();
        if ((place / cols + 1) * cell > assets.sideAtlas.getHeight()) return;
        int[] pixels = assets.sideAtlas.getRGB(place % cols * cell, place / cols * cell, cell, cell, null, 0, cell);
        if (store(store.textureFile(Textures.SIDE + texture), cell, pixels)) MapTextures.sideStored(store, texture);
    }
}
