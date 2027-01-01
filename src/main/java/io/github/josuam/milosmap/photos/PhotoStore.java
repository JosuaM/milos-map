package io.github.josuam.milosmap.photos;

import com.google.gson.Gson;
import io.github.josuam.milosmap.core.Drafts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Die eigenen Fotos auf der Karte ({@code photos.json}): welcher Screenshot, wo und in welche Richtung er entstand. Die
 * Bilder selbst bleiben im Screenshot-Ordner. Ohne Spielklassen, für den Selbsttest.
 */
public final class PhotoStore {
    public static final String FILE = "photos.json";

    /**
     * {@code yaw}: Blickrichtung wie im Spiel (0 = Süden, 90 = Westen). {@code marker}: an welchem Marker es hängt, leer: ein
     * eigener Fotomarker. {@code remote}: die Kennung beim Kartenserver, wenn es geteilt ist.
     */
    public record Photo(String file, String dimension, int x, int y, int z, int yaw, int pitch, long at, String marker, String remote, String set) {
        public Photo(String file, String dimension, int x, int y, int z, int yaw, int pitch, long at, String marker, String remote) {
            this(file, dimension, x, y, z, yaw, pitch, at, marker, remote, null);
        }

        public String setId() {
            return set == null || set.isEmpty() ? io.github.josuam.milosmap.waypoints.OwnPoints.PRIVATE : set;
        }

        public Photo withSet(String id) { return new Photo(file, dimension, x, y, z, yaw, pitch, at, marker, remote, id); }

        public Photo withMarker(String key) {
            return new Photo(file, dimension, x, y, z, yaw, pitch, at, key, remote, set);
        }

        public Photo shared(String id) {
            return new Photo(file, dimension, x, y, z, yaw, pitch, at, marker, id, set);
        }

        public boolean local() {
            return remote == null || remote.isEmpty();
        }
    }

    private final Path file;
    private final List<Photo> photos = new ArrayList<>();
    private int revision;

    public PhotoStore(Path file) {
        this.file = file;
        try {
            if (Files.isRegularFile(file)) {
                Photo[] saved = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8), Photo[].class);
                if (saved != null) {
                    for (Photo p : saved) if (p != null && p.file() != null && p.dimension() != null) photos.add(p);
                }
            }
        } catch (IOException | RuntimeException e) {
            try {
                Files.move(file, file.resolveSibling(FILE + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // bleibt liegen
            }
        }
    }

    public List<Photo> all() {
        return List.copyOf(photos);
    }

    public int revision() {
        return revision;
    }

    /** Ein Screenshot steht nur einmal je Marker da: ein zweites Mal ersetzt den Eintrag. */
    public void put(Photo photo) throws IOException {
        photos.removeIf(p -> p.file().equals(photo.file()) && key(p).equals(key(photo)));
        photos.add(photo);
        save();
    }

    private static String key(Photo p) {
        return p.marker() == null ? "" : p.marker();
    }

    public void remove(Photo photo) throws IOException {
        if (photos.remove(photo)) save();
    }

    private void save() throws IOException {
        revision++;
        Drafts.write(file, new Gson().toJson(photos));
    }
}
