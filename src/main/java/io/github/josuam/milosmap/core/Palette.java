package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * The palette of one world: which textures exist and how they are treated. Every map column only refers to this table with a
 * small id. The palette only ever grows (ids stay valid forever) and is stored as a text file.
 */
public final class Palette {
    /** The block covers everything below it (no need to look further down). */
    public static final int OPAQUE = 1;
    /** Water: gets darker and more opaque with depth. */
    public static final int WATER = 2;
    /** Leaves: the texture has holes but is drawn as a closed surface. */
    public static final int LEAVES = 4;

    /** One entry; {@code texture} is the file below {@code textures/} without extension, e.g. {@code minecraft/block/grass_block_top}. */
    public record Entry(String texture, int flags, int average, String blockName) {
        public boolean isOpaque() { return (flags & OPAQUE) != 0; }
        public boolean isWater() { return (flags & WATER) != 0; }
        public boolean isLeaves() { return (flags & LEAVES) != 0; }
    }

    private final Path file;
    /** Read without a lock (several drawing threads); written rarely, under the lock of {@link #idFor}. */
    private final List<Entry> entries = new CopyOnWriteArrayList<>();
    private final Map<String, Integer> ids = new HashMap<>();
    /** Je Nummer, ob sie eine Wasseroberfläche zeigt ({@link #showsWater}): das fragt jede Säule jedes Kartenbilds. */
    private volatile byte[] waters = new byte[256];
    /** A line could not be written: the file no longer matches the ids and is written again as a whole, never appended to. */
    private boolean unsaved;
    /** Steigt, wenn ein vorhandener Eintrag anders aussieht: abgelegte Kartenbilder gelten dann nicht mehr. */
    private volatile int revision;

    public Palette(Path file) throws IOException {
        this.file = file;
        Path changed = revisionFile();
        if (Files.isRegularFile(changed)) {
            try {
                revision = Integer.parseInt(Files.readString(changed).trim());
            } catch (NumberFormatException damaged) {
                revision = (int) Files.getLastModifiedTime(changed).toMillis(); // irgendein neuer Wert genügt
            }
        }
        entries.add(null); // id 0 = empty
        if (Files.isRegularFile(file)) {
            // Brach das Schreiben mitten in einer Zeile ab, hinge die nächste an ihr fest und alle folgenden Nummern verrutschten:
            // dann wird die Datei beim nächsten Schreiben ganz neu geschrieben.
            unsaved = !endsWithLineBreak(file);
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 4) { entries.add(null); continue; } // still occupy the id
                try {
                    Entry e = new Entry(parts[0], Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), parts[3]);
                    entries.add(e);
                    noteWater(entries.size() - 1, e);
                    ids.put(key(e.texture, e.flags), entries.size() - 1);
                } catch (NumberFormatException ignored) {
                    // Skip a damaged line, but keep its id occupied so that all following ids stay correct.
                    entries.add(null);
                }
            }
        }
    }

    /** Wasser zählt in jeder Schicht; Seegras und Tang nur ganz oben (früher ohne Wasserschicht aufgenommen). */
    private static final byte WATER_ALWAYS = 1, WATER_ON_TOP = 2;

    /** Nach jedem Eintrag, nur unter der Sperre (oder im Konstruktor). */
    private void noteWater(int id, Entry entry) {
        byte[] known = waters;
        if (id >= known.length) known = java.util.Arrays.copyOf(known, Math.max(id + 1, known.length * 2));
        String block = entry.blockName;
        known[id] = entry.isWater() ? WATER_ALWAYS
                : block.endsWith("seagrass") || block.endsWith(":kelp") || block.endsWith(":kelp_plant") ? WATER_ON_TOP : 0;
        waters = known; // erst damit sehen es die zeichnenden Fäden
    }

    private volatile int water;

    /** Die Nummer von Wasser, 0: noch nie gesehen. */
    synchronized int waterId() {
        for (int id = 1; water == 0 && id < entries.size(); id++) {
            Entry e = entries.get(id);
            if (e != null && e.isWater() && e.blockName().equals("minecraft:water")) water = id;
        }
        return water;
    }

    /** Ob der Block mit dieser Nummer Eis ist: Als Decke liegt es obenauf, seine Höhe zählt statt der des Grunds darunter. */
    boolean showsIce(int id) {
        if (id <= 0 || id >= entries.size()) return false;
        String name = get(id).blockName();
        return name != null && (name.endsWith(":ice") || name.endsWith("_ice"));
    }

    /** Ob ein Block mit dieser Nummer in dieser Schicht eine Wasseroberfläche ist. */
    boolean showsWater(int id, int layer) {
        byte[] known = waters;
        if (id <= 0 || id >= known.length) return false;
        return known[id] == WATER_ALWAYS || layer == 0 && known[id] == WATER_ON_TOP;
    }

    private static boolean endsWithLineBreak(Path file) throws IOException {
        try (var channel = java.nio.channels.FileChannel.open(file, StandardOpenOption.READ)) {
            if (channel.size() == 0) return true;
            var last = java.nio.ByteBuffer.allocate(1);
            channel.read(last, channel.size() - 1);
            return last.get(0) == '\n';
        }
    }

    private static final Pattern BREAKS = Pattern.compile("[\\t\\r\\n\\p{Cs}]");

    /**
     * Blocknamen kommen auch vom Kartenserver, als Name und (bei den Säulen) als Teil der Textur. Ein Zeilenumbruch oder Tabulator
     * verschöbe alle folgenden Nummern, ein halbes Ersatzzeichen ließe sich gar nicht speichern.
     */
    private static String clean(String text) { return BREAKS.matcher(text).replaceAll(" "); }

    private static String key(String texture, int flags) { return texture + "|" + flags; }

    /** Returns the id of the entry and creates it if needed. The id fits into 15 bits; 0 means the palette is full. */
    public synchronized int idFor(String texture, int flags, int average, String blockName) {
        texture = clean(texture);
        Integer existing = ids.get(key(texture, flags));
        if (existing != null) { flush(); return existing; }
        if (entries.size() >= Short.MAX_VALUE) return 0;
        blockName = clean(blockName);
        entries.add(new Entry(texture, flags, average, blockName));
        int id = entries.size() - 1;
        noteWater(id, entries.get(id));
        ids.put(key(texture, flags), id);
        if (unsaved) {
            flush();
            return id;
        }
        try {
            Files.createDirectories(file.getParent());
            String line = texture + "\t" + flags + "\t" + average + "\t" + blockName + "\n";
            Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            unsaved = true;
        }
        return id;
    }

    /** Writes the palette if an earlier write failed; otherwise it does nothing. */
    public synchronized void flush() {
        if (!unsaved) return;
        try {
            writeAll();
        } catch (IOException e) {
            // Still not possible: the next call tries again.
        }
    }

    private void writeAll() throws IOException {
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e != null) lines.append(e.texture).append('\t').append(e.flags).append('\t').append(e.average).append('\t').append(e.blockName);
            lines.append('\n');
        }
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, lines.toString(), StandardCharsets.UTF_8);
        SafeFile.replaceDurably(temp, file);
        unsaved = false;
    }

    /**
     * Gives an existing id another picture (maps recorded by an older version of the mod showed plants from the side).
     * Rewrites the palette file.
     */
    public synchronized void replace(int id, String texture, int flags, int average) throws IOException {
        Entry old = get(id);
        if (old == null) return;
        ids.remove(key(old.texture, old.flags));
        entries.set(id, new Entry(texture, flags, average, old.blockName));
        noteWater(id, entries.get(id));
        ids.putIfAbsent(key(texture, flags), id);
        unsaved = true; // if this write fails, a later one repeats it
        writeAll();
        if (!old.texture.equals(texture) || old.flags != flags || old.average != average) {
            revision++;
            Files.writeString(revisionFile(), Integer.toString(revision));
        }
    }

    /** Der richtige Blockname für einen Eintrag, der ihn noch nicht hatte. Das Aussehen von oben bleibt, wie es ist. */
    public synchronized void rename(int id, String blockName) {
        Entry old = id <= 0 || id >= entries.size() ? null : get(id);
        blockName = clean(blockName);
        if (old == null || old.blockName.equals(blockName)) return;
        entries.set(id, new Entry(old.texture, old.flags, old.average, blockName));
        noteWater(id, entries.get(id));
        unsaved = true;
        flush();
    }

    public int revision() { return revision; }

    private Path revisionFile() { return file.resolveSibling("palette.revision"); }

    public Entry get(int id) {
        return id > 0 && id < entries.size() ? entries.get(id) : null;
    }

    public int size() { return entries.size(); }
}
