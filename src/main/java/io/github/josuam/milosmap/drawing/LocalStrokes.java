package io.github.josuam.milosmap.drawing;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.core.Drafts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Die Zeichnungen auf diesem Rechner ({@code drawings.json}): alles ohne Verbindung Gezeichnete und jeder Strich, den der
 * Kartenserver noch nicht bestätigt hat. Aufgebaut wie die Objekte des Servers. Ohne Spielklassen, für den Selbsttest.
 */
public final class LocalStrokes {
    public static final String FILE = "drawings.json", PREFIX = "local-";
    private static final int MOST = 2000;

    private final Path file;
    private final Map<String, JsonObject> strokes = new LinkedHashMap<>();
    private int revision;
    private boolean unread;

    private final String type;

    public LocalStrokes(Path file) {
        this(file, "drawing");
    }

    /** Dieselbe Ablage für andere Kartenobjekte (Gebiete). */
    public LocalStrokes(Path file, String type) {
        this.file = file;
        this.type = type;
        load();
    }

    /** Lässt sich die Datei nur gerade nicht lesen, bleibt sie, wie sie ist: nichts wird darüber geschrieben. */
    private void load() {
        unread = false;
        byte[] bytes;
        try {
            if (!Files.isRegularFile(file)) return;
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            unread = true;
            return;
        }
        try {
            for (JsonElement e : JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonArray()) {
                JsonObject stroke = e.getAsJsonObject();
                strokes.put(stroke.get("id").getAsString(), stroke);
            }
        } catch (RuntimeException e) {
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException stays) {
                unread = true;
                strokes.clear();
            }
        }
    }

    public static String newId() {
        return PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public int revision() {
        return revision;
    }

    public List<JsonObject> all() {
        return new ArrayList<>(strokes.values());
    }

    /** Legt einen Strich an oder ersetzt ihn, sofort auf die Platte. */
    public void put(String id, JsonObject object) throws IOException {
        if (unread) load();
        if (unread) throw new IOException(FILE + " cannot be read");
        JsonObject copy = object.deepCopy();
        copy.addProperty("id", id);
        copy.addProperty("typ", type);
        strokes.put(id, copy);
        while (strokes.size() > MOST) strokes.remove(strokes.keySet().iterator().next());
        save();
    }

    public void remove(String id) throws IOException {
        if (strokes.remove(id) != null) save();
    }

    private void save() throws IOException {
        revision++;
        JsonArray list = new JsonArray();
        strokes.values().forEach(list::add);
        Drafts.write(file, list.toString());
    }
}
