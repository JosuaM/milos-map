package io.github.josuam.milosmap.people;

import com.google.gson.Gson;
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

/**
 * Die Namen je UUID, die dieser PC selbst gesehen hat, samt früheren: die Grundlage für „hieß früher so“. Ohne Spielklassen,
 * damit der Selbsttest sie prüfen kann.
 */
final class NameBook {
    private static final int MOST = 20_000, FORMER = 5;

    private static final class Entry {
        String name;
        final List<String> former = new ArrayList<>();
    }

    private final Map<String, Entry> byUuid = new LinkedHashMap<>();
    private final Path file;
    private boolean dirty;

    NameBook(Path file) {
        this.file = file;
        try {
            if (!Files.isRegularFile(file)) return;
            for (Map.Entry<String, JsonElement> e : JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject().entrySet()) {
                JsonObject value = e.getValue().getAsJsonObject();
                String name = value.get("name").getAsString();
                if (!account(e.getKey(), name)) continue;
                Entry entry = new Entry();
                entry.name = name;
                if (value.has("former")) value.getAsJsonArray("former").forEach(n -> entry.former.add(n.getAsString()));
                byUuid.put(e.getKey(), entry);
            }
        } catch (IOException | RuntimeException e) {
            // Unlesbar: beiseitelegen, damit nichts davon überschrieben wird.
            byUuid.clear();
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // bleibt liegen
            }
        }
    }

    /** Die UUID ohne Striche und klein, oder {@code null}, wenn das keine ist. */
    static String uuid(String text) {
        String id = text.strip().replace("-", "").toLowerCase(java.util.Locale.ROOT);
        return id.matches("[0-9a-f]{32}") ? id : null;
    }

    static String dashed(String uuid) {
        return uuid.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5");
    }

    /** Nur echte Konten (Version 4): Spielfiguren des Servers und Konten ohne Anmeldung zählen nicht. */
    static boolean account(String uuid, String name) {
        return uuid != null && uuid.matches("[0-9a-f]{12}4[0-9a-f]{19}") && name != null && name.matches("[A-Za-z0-9_]{1,16}");
    }

    /**
     * Ein gesehenes Paar. {@code sure}: die Quelle kennt den heutigen Namen (Spielerliste, Mojang); nur dann gilt ein
     * anderer Name als Umbenennung, ältere Listen dürfen nur Unbekannte eintragen.
     */
    synchronized void seen(String uuid, String name, boolean sure) {
        if (!account(uuid, name)) return;
        Entry entry = byUuid.get(uuid);
        if (entry == null) {
            if (byUuid.size() >= MOST) return;
            entry = new Entry();
            entry.name = name;
            byUuid.put(uuid, entry);
            dirty = true;
            return;
        }
        if (!sure || entry.name.equals(name)) return;
        if (!entry.name.equalsIgnoreCase(name)) {
            entry.former.removeIf(n -> n.equalsIgnoreCase(name));
            entry.former.addFirst(entry.name);
            while (entry.former.size() > FORMER) entry.former.removeLast();
        }
        entry.name = name;
        dirty = true;
    }

    /** Wer früher genau so hieß (heute anders). */
    synchronized List<String> formerly(String name) {
        List<String> ids = new ArrayList<>();
        byUuid.forEach((id, entry) -> {
            if (!entry.name.equalsIgnoreCase(name) && entry.former.stream().anyMatch(n -> n.equalsIgnoreCase(name))) ids.add(id);
        });
        return ids;
    }

    /** Der zuletzt gesehene Name, oder {@code null}. */
    synchronized String name(String uuid) {
        Entry entry = byUuid.get(uuid);
        return entry == null ? null : entry.name;
    }

    /** Schreibt, wenn sich etwas geändert hat. Nicht vom Spielfaden rufen (außer beim Beenden). */
    synchronized void save() throws IOException {
        if (!dirty) return;
        JsonObject all = new JsonObject();
        byUuid.forEach((id, entry) -> {
            JsonObject value = new JsonObject();
            value.addProperty("name", entry.name);
            if (!entry.former.isEmpty()) {
                JsonArray former = new JsonArray();
                entry.former.forEach(former::add);
                value.add("former", former);
            }
            all.add(id, value);
        });
        Drafts.write(file, new Gson().toJson(all));
        dirty = false;
    }
}
