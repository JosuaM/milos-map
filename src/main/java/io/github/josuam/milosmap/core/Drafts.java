package io.github.josuam.milosmap.core;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Eingetipptes und noch nicht Abgeschicktes: eine kleine Datei, die bei jeder Änderung sofort geschrieben wird und so
 * Schließen und Absturz übersteht. Ohne Spielklassen, damit der Selbsttest sie prüfen kann.
 */
public final class Drafts {
    private final Path file;
    private final Map<String, String> values = new LinkedHashMap<>();

    public Drafts(Path file) {
        this.file = file;
        try {
            if (Files.isRegularFile(file)) {
                for (Map.Entry<String, JsonElement> e : JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                        .getAsJsonObject().entrySet()) {
                    if (e.getValue().isJsonPrimitive()) values.put(e.getKey(), e.getValue().getAsString());
                }
            }
        } catch (IOException | RuntimeException e) {
            // Unlesbar: beiseitelegen, damit nichts davon überschrieben wird.
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // bleibt liegen
            }
        }
    }

    public synchronized String get(String key) {
        return values.getOrDefault(key, "");
    }

    /** {@code null} oder leer entfernt den Eintrag. Ohne Änderung wird nichts geschrieben. */
    public synchronized void put(String key, String value) throws IOException {
        boolean empty = value == null || value.isEmpty();
        if (empty ? values.remove(key) == null : value.equals(values.put(key, value))) return;
        JsonObject all = new JsonObject();
        values.forEach(all::addProperty);
        write(file, new Gson().toJson(all));
    }

    /** Erst daneben schreiben, dann umbenennen: ein Absturz mittendrin lässt die alte Datei ganz. */
    public static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, text, StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
