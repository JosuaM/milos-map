package io.github.josuam.milosmap.finder;

import com.google.gson.Gson;
import io.github.josuam.milosmap.core.SafeFile;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Der Stand des Finders auf diesem PC: je Position das, was der Spieler dort selbst hingestellt hat (abgebaut = weg), mit Name
 * und Inhalt. Eine Zeile je Eintrag im Ordner der Welt; die Datei verlässt den Rechner nie. Nur von einem Faden zugleich benutzen.
 */
public final class FindStore {
    private static final Gson GSON = new Gson();

    /** {@code name}: eigener Name oder leer; {@code items}: Gegenstand (ohne „minecraft:“) → Anzahl, {@code null}: unbekannt. */
    public record Find(String dimension, int x, int y, int z, String block, String name, Map<String, Integer> items, long time) {
        public Map<String, Integer> content() {
            return items == null ? Map.of() : items;
        }

        /** Kiste, Fass oder Shulker, mit Namen oder mit Inhalt. */
        boolean interesting() {
            return name != null && !name.isEmpty() || !content().isEmpty() || block.endsWith("chest") || block.endsWith("shulker_box")
                    || block.endsWith(":barrel");
        }
    }

    private record Key(String dimension, int x, int y, int z) {}

    private final Map<Key, Find> finds = new LinkedHashMap<>();
    private int revision, saved;

    /** Liest die Datei; unlesbare Zeilen (eine abgerissene letzte) fallen weg. Fehlt sie, ist der Stand leer. */
    public static FindStore read(Path file) {
        FindStore store = new FindStore();
        try {
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    try {
                        Find f = GSON.fromJson(line, Find.class);
                        if (f != null && f.dimension() != null && f.block() != null) store.put(f);
                    } catch (RuntimeException ignored) {
                        // Der Rest bleibt lesbar.
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        store.saved = store.revision;
        return store;
    }

    public void put(Find find) {
        finds.put(new Key(find.dimension(), find.x(), find.y(), find.z()), find);
        revision++;
    }

    public Find at(String dimension, int x, int y, int z) {
        return finds.get(new Key(dimension, x, y, z));
    }

    public void remove(String dimension, int x, int y, int z) {
        if (finds.remove(new Key(dimension, x, y, z)) != null) revision++;
    }

    /** Der Inhalt einer bekannten Kiste; Unbekanntes wird nicht angelegt. */
    public boolean contents(String dimension, int x, int y, int z, Map<String, Integer> items) {
        Find old = at(dimension, x, y, z);
        if (old == null) return false;
        if (!old.content().equals(items)) put(new Find(dimension, x, y, z, old.block(), old.name(), items, old.time()));
        return true;
    }

    public void clear() {
        finds.clear();
        revision++;
    }

    public int size() {
        return finds.size();
    }

    /** Wächst mit jeder Änderung. */
    public int revision() {
        return revision;
    }

    /** Sorgt dafür, dass auch ein leerer Stand geschrieben wird (dann wird die Spur nicht noch einmal übernommen). */
    public void changed() {
        revision++;
    }

    /**
     * Die Treffer, die nächsten zuerst, andere Dimensionen dahinter. Jedes Wort muss im Blocknamen, eigenen Namen oder Inhalt
     * vorkommen; ohne Suchwort kommen nur Kisten, Shulker und Benanntes. Die Namen liefert das Spiel.
     */
    public List<Find> search(String query, Function<String, String> blockName, Function<String, String> itemName, String dimension,
            int x, int y, int z) {
        String[] words = query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        boolean everything = words[0].isEmpty();
        Map<String, String> blocks = new HashMap<>(), things = new HashMap<>();
        List<Find> hits = new ArrayList<>();
        for (Find f : finds.values()) {
            if (everything) {
                if (f.interesting()) hits.add(f);
                continue;
            }
            StringBuilder all = new StringBuilder(blocks.computeIfAbsent(f.block(), id -> id + " " + blockName.apply(id)));
            if (f.name() != null) all.append(' ').append(f.name());
            for (String item : f.content().keySet()) all.append(' ').append(things.computeIfAbsent(item, id -> id + " " + itemName.apply(id)));
            String text = all.toString().toLowerCase(Locale.ROOT);
            boolean fits = true;
            for (String word : words) fits &= text.contains(word);
            if (fits) hits.add(f);
        }
        hits.sort(Comparator.comparing((Find f) -> !f.dimension().equals(dimension))
                .thenComparingDouble(f -> square(f.x() - x) + square(f.y() - y) + square(f.z() - z)));
        return hits;
    }

    private static double square(double d) {
        return d * d;
    }

    /** Was sich seit dem letzten Mal geändert hat, zum Schreiben auf einem anderen Thread; {@code null}, wenn nichts ansteht. */
    public Runnable save(Path file) {
        if (saved == revision) return null;
        saved = revision;
        List<Find> out = new ArrayList<>(finds.values());
        return () -> write(file, out);
    }

    private static void write(Path file, List<Find> out) {
        try {
            Files.createDirectories(file.getParent());
            Path part = file.resolveSibling(file.getFileName() + ".part");
            try (BufferedWriter writer = Files.newBufferedWriter(part, StandardCharsets.UTF_8)) {
                for (Find f : out) writer.write(GSON.toJson(f) + "\n");
            }
            SafeFile.replace(part, file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
