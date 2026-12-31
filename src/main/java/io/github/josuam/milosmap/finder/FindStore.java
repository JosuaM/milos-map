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
 * Der Stand des Finders auf diesem PC: je Position das, was der Spieler dort selbst hingestellt hat, mit Name und Inhalt, und
 * dahinter die Behälter, die wieder weg sind (Verlauf). Eine Zeile je Eintrag im Ordner der Welt. Nur von einem Faden zugleich
 * benutzen.
 */
public final class FindStore {
    private static final Gson GSON = new Gson();
    /** So viele abgebaute Behälter bleiben im Verlauf. */
    private static final int PAST = 2000;

    /** Ein Stapel in einem Behälter; {@code name}: eigener Name oder leer. */
    public record Stack(String id, String name, int count) {}

    /**
     * {@code name}: eigener Name oder leer; {@code items}: Gegenstand (ohne „minecraft:“) → Anzahl, auch aus Shulkern darin,
     * {@code null}: unbekannt; {@code slots}: was in den Fächern liegt; {@code gone}: seit wann weg (0: steht); {@code by}: wer
     * es zuletzt geändert hat, wenn nicht man selbst; {@code mark}: in der Welt markiert; {@code half}: zweite Hälfte einer
     * Doppelkiste (steht in keiner Liste); {@code heard}: die letzte Meldung des Kartenservers, die übernommen ist.
     */
    public record Find(String dimension, int x, int y, int z, String block, String name, Map<String, Integer> items, long time,
            List<Stack> slots, long gone, String by, boolean mark, boolean half, String heard) {
        public Find(String dimension, int x, int y, int z, String block, String name, Map<String, Integer> items, long time) {
            this(dimension, x, y, z, block, name, items, time, null, 0, null, false, false, null);
        }

        public Map<String, Integer> content() {
            return items == null ? Map.of() : items;
        }

        boolean stands() {
            return gone == 0;
        }

        boolean container() {
            return Containers.is(block);
        }

        /** Behälter, mit Namen oder mit Inhalt: das, was ohne Suchwort etwas sagt. */
        boolean interesting() {
            return !half && (name != null && !name.isEmpty() || !content().isEmpty() || container());
        }

        Find filled(Map<String, Integer> all, List<Stack> stacks, String who) {
            return new Find(dimension, x, y, z, block, name, all, time, stacks, gone, who, mark, half, heard);
        }

        Find removed(long when, String who) {
            return new Find(dimension, x, y, z, block, name, items, time, slots, when, who, mark, half, heard);
        }

        Find marked(boolean on) {
            return new Find(dimension, x, y, z, block, name, items, time, slots, gone, by, on, half, heard);
        }

        Find as(String otherBlock, String otherName, boolean second) {
            return new Find(dimension, x, y, z, otherBlock, otherName, items, time, slots, gone, by, mark, second, heard);
        }

        Find told(String message) {
            return new Find(dimension, x, y, z, block, name, items, time, slots, gone, by, mark, half, message);
        }
    }

    private record Key(String dimension, int x, int y, int z) {}

    private final Map<Key, Find> finds = new LinkedHashMap<>();
    private final List<Find> past = new ArrayList<>();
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

    /** Legt den Eintrag an oder ersetzt ihn; Abgebautes kommt in den Verlauf. */
    public void put(Find find) {
        if (find.stands()) finds.put(new Key(find.dimension(), find.x(), find.y(), find.z()), find);
        else {
            past.add(find);
            if (past.size() > PAST) past.remove(0);
        }
        revision++;
    }

    /** Neu hingestellt: Was an dieser Stelle noch gemerkt war, ist offenbar ungesehen verschwunden. */
    public void place(Find find) {
        remove(find.dimension(), find.x(), find.y(), find.z(), find.time(), null);
        put(find);
    }

    public Find at(String dimension, int x, int y, int z) {
        return finds.get(new Key(dimension, x, y, z));
    }

    /** Weg: Behälter wandern in den Verlauf, alles andere wird vergessen. */
    public void remove(String dimension, int x, int y, int z, long when, String who) {
        Find old = finds.remove(new Key(dimension, x, y, z));
        if (old == null) return;
        if (old.container() && !old.half()) put(old.removed(when, who));
        else revision++;
    }

    /** Ob hier früher schon etwas gestanden hat, das weg ist. */
    boolean wasGone(String dimension, int x, int y, int z) {
        for (Find f : past) if (f.x() == x && f.y() == y && f.z() == z && f.dimension().equals(dimension)) return true;
        return false;
    }

    /** Der selbst gesehene Inhalt einer bekannten Kiste; Unbekanntes wird nicht angelegt. */
    public boolean contents(String dimension, int x, int y, int z, Map<String, Integer> items, List<Stack> slots) {
        Find old = at(dimension, x, y, z);
        if (old == null) return false;
        if (!old.content().equals(items) || old.by() != null || !java.util.Objects.equals(old.slots(), slots)) {
            put(old.filled(items, slots, null));
        }
        return true;
    }

    /** Ersetzt den Eintrag (auch einen im Verlauf) durch den geänderten. */
    void replace(Find old, Find next) {
        if (old.stands()) {
            put(next);
            return;
        }
        int at = past.indexOf(old);
        if (at >= 0) {
            past.set(at, next);
            revision++;
        }
    }

    public void clear() {
        finds.clear();
        past.clear();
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

    /** Was in der Welt steht und Behälter ist, auch zweite Hälften. */
    List<Find> standing(String dimension) {
        return finds.values().stream().filter(f -> f.dimension().equals(dimension) && f.container()).toList();
    }

    /** Alles, was in der Welt markiert ist. */
    List<Find> marked() {
        List<Find> out = new ArrayList<>();
        for (Find f : finds.values()) if (f.mark()) out.add(f);
        for (Find f : past) if (f.mark()) out.add(f);
        return out;
    }

    /** Die Behälter, die zuletzt hingestellten zuerst; {@code history}: auch die, die weg sind. */
    List<Find> recent(boolean history) {
        List<Find> out = new ArrayList<>();
        for (Find f : finds.values()) if (f.container() && !f.half()) out.add(f);
        if (history) out.addAll(past);
        out.sort(Comparator.comparingLong(Find::time).reversed());
        return out;
    }

    /**
     * Die Treffer, die nächsten zuerst, andere Dimensionen dahinter. Jedes Wort muss im Blocknamen, eigenen Namen oder Inhalt
     * vorkommen; ohne Suchwort kommen nur Kisten, Shulker und Benanntes. Die Namen liefert das Spiel.
     */
    public List<Find> search(String query, Function<String, String> blockName, Function<String, String> itemName, String dimension,
            int x, int y, int z) {
        String[] words = words(query);
        Map<String, String> blocks = new HashMap<>(), things = new HashMap<>();
        List<Find> hits = new ArrayList<>();
        for (Find f : finds.values()) {
            if (words.length == 0 ? f.interesting() : !f.half() && fits(f, words, blockName, itemName, blocks, things)) hits.add(f);
        }
        near(hits, dimension, x, y, z);
        return hits;
    }

    /** Wie {@link #search}, aber nur Behälter und wahlweise auch die aus dem Verlauf; ohne Suchwort: {@link #recent}. */
    List<Find> boxes(String query, boolean history, Function<String, String> blockName, Function<String, String> itemName,
            String dimension, int x, int y, int z) {
        String[] words = words(query);
        List<Find> all = recent(history);
        if (words.length == 0) return all;
        Map<String, String> blocks = new HashMap<>(), things = new HashMap<>();
        List<Find> hits = new ArrayList<>(all.stream().filter(f -> fits(f, words, blockName, itemName, blocks, things)).toList());
        near(hits, dimension, x, y, z);
        return hits;
    }

    static String[] words(String query) {
        String stripped = query.strip().toLowerCase(Locale.ROOT);
        return stripped.isEmpty() ? new String[0] : stripped.split("\\s+");
    }

    private static boolean fits(Find f, String[] words, Function<String, String> blockName, Function<String, String> itemName,
            Map<String, String> blocks, Map<String, String> things) {
        StringBuilder all = new StringBuilder(blocks.computeIfAbsent(f.block(), id -> id + " " + blockName.apply(id)));
        if (f.name() != null) all.append(' ').append(f.name());
        for (String item : f.content().keySet()) all.append(' ').append(things.computeIfAbsent(item, id -> id + " " + itemName.apply(id)));
        if (f.slots() != null) for (Stack stack : f.slots()) all.append(' ').append(stack.name());
        String text = all.toString().toLowerCase(Locale.ROOT);
        for (String word : words) if (!text.contains(word)) return false;
        return true;
    }

    private static void near(List<Find> hits, String dimension, int x, int y, int z) {
        hits.sort(Comparator.comparing((Find f) -> !f.dimension().equals(dimension))
                .thenComparingDouble(f -> square(f.x() - x) + square(f.y() - y) + square(f.z() - z)));
    }

    private static double square(double d) {
        return d * d;
    }

    /** Was sich seit dem letzten Mal geändert hat, zum Schreiben auf einem anderen Thread; {@code null}, wenn nichts ansteht. */
    public Runnable save(Path file) {
        if (saved == revision) return null;
        saved = revision;
        List<Find> out = new ArrayList<>(past);
        out.addAll(finds.values());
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
