package io.github.josuam.milosmap.sharedmap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Was jede Kachel der gemeinsamen Karte braucht, von der Webseite: die Liste der Grundkacheln, die Bilderatlanten und die
 * Blockliste. Gehört dem Arbeitsfaden.
 */
public final class SharedAssets {
    private static final long INDEX_MS = 10 * 60_000;

    private final SharedDownloads downloads;
    private final String basis, blockList;
    /** Läuft, wenn eine neue Liste der Grundkacheln da ist. */
    private final Runnable newIndex;

    public JsonObject index;
    private long indexAt;
    BufferedImage baseAtlas, blockAtlas, sideAtlas;
    /** Zusätze der Webseite: Blockseiten und die Blocknamen der Grundkarte. Fehlen sie (fremde Karte), geht es ohne. */
    JsonObject sides, baseNames;
    JsonObject blocks;
    final Map<String, Integer> blockPlaces = new HashMap<>();

    public SharedAssets(SharedDownloads downloads, String basis, String blockList, Runnable newIndex) {
        this.downloads = downloads;
        this.basis = basis;
        this.blockList = blockList;
        this.newIndex = newIndex;
    }

    /** Ob Liste und Blockliste da sind: Ohne sie ist mit Änderungen der Leitung nichts anzufangen. */
    boolean loaded() {
        return index != null && blocks != null;
    }

    /**
     * Fetches what every tile needs: the list of base tiles and the two atlases. {@code false}: something could not be had,
     * ask again only after a pause.
     */
    boolean ready(long now) throws IOException, InterruptedException {
        if (index == null || now - indexAt > INDEX_MS) {
            byte[] text = downloads.get(basis + "/index.js", 8 << 20);
            if (text == null) {
                if (index == null) return false;
                indexAt = now - INDEX_MS + SharedDownloads.FAILED_MS; // the old list stays; asked again in a moment
            } else {
                String s = new String(text, StandardCharsets.UTF_8);
                index = JsonParser.parseString(s.substring(s.indexOf('{'), s.lastIndexOf('}') + 1)).getAsJsonObject();
                newIndex.run();
                indexAt = now;
                baseAtlas = null;
            }
        }
        if (baseAtlas == null) {
            baseAtlas = image(basis + "/atlas.png?v=" + index.get("atlas").getAsString(), "atlas-" + index.get("atlas").getAsString() + ".png");
        }
        if (blocks == null) {
            byte[] text = downloads.get(blockList, 4 << 20);
            if (text == null) return false;
            JsonObject list = JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject();
            String folder = blockList.substring(0, blockList.lastIndexOf('/') + 1);
            blockAtlas = image(folder + "atlas.png?v=" + list.get("v").getAsString(), "blocks-" + list.get("v").getAsString() + ".png");
            if (blockAtlas == null) return false;
            JsonArray names = list.getAsJsonArray("bloecke");
            for (int i = 0; i < names.size(); i++) blockPlaces.put(names.get(i).getAsJsonArray().get(0).getAsString(), i);
            blocks = list;
            extras(folder, list.get("v").getAsString());
        }
        return baseAtlas != null;
    }

    /** Die Seitenbilder haben keine eigene Nummer: Sie entstehen zusammen mit der Blockliste. */
    private void extras(String folder, String version) throws InterruptedException {
        String before = SharedMap.problem;
        try {
            byte[] text = downloads.get(folder + "seiten.json", 4 << 20);
            if (text != null) {
                JsonObject list = JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject();
                sideAtlas = image(folder + "seiten.png?v=" + version, "sides-" + version + ".png");
                if (sideAtlas != null) sides = list;
            }
            text = downloads.get(folder + "grund.json", 4 << 20);
            if (text != null) baseNames = JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            MilosMapClient.LOG.warn("No side pictures from the map's website", e);
        }
        SharedMap.problem = before;
    }

    private BufferedImage image(String address, String name) throws IOException, InterruptedException {
        // Die Fassung im Namen kommt von der Webseite: nie außerhalb des Zwischenspeichers schreiben oder löschen.
        Path file = downloads.cached(MapStore.folderName(name));
        byte[] data = Files.isRegularFile(file) ? Files.readAllBytes(file) : downloads.get(address, 16 << 20);
        if (data == null) return null;
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(data));
        } catch (IOException e) {
            image = null; // cut off: the same as no picture
        }
        if (image == null) Files.deleteIfExists(file); // a damaged copy would be read again for ever
        else if (!Files.isRegularFile(file)) SharedDownloads.write(file, data);
        return image;
    }

    /** Die Fassung der Grundkachel, leer, wenn es keine gibt. */
    String baseVersion(String dimension, int tx, int tz) {
        JsonObject dims = index.getAsJsonObject("dims");
        if (!dims.has(dimension)) return "";
        JsonElement v = dims.getAsJsonObject(dimension).getAsJsonObject("t").get(tx + "_" + tz);
        return v == null ? "" : v.getAsString().replaceAll("[^A-Za-z0-9]", "");
    }

    /** The version of the overview image of a map tile of 512 blocks, or {@code null} if there is none. */
    String overviewHash(String dimension, int rx, int rz) {
        try {
            JsonObject dims = index.getAsJsonObject("dims");
            if (!dims.has(dimension)) return null;
            JsonElement v = dims.getAsJsonObject(dimension).getAsJsonObject("u").get(rx + "_" + rz);
            return v == null ? "" : v.getAsString().replaceAll("[^A-Za-z0-9]", "");
        } catch (RuntimeException e) {
            return null;
        }
    }
}
