package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Fills the map from the files of Xaero's World Map (the surface of every {@link XaeroDimension}). Only chunks the map has never seen are
 * filled, so nothing newer is overwritten. Works without Minecraft: which block gets which picture and colour comes from two
 * tables the mod writes while the game runs ({@code xaero-blocks.tsv}, {@code xaero-tints.tsv} in the folder of the world).
 */
public final class XaeroImport {
    public static final String BLOCKS = "xaero-blocks.tsv";
    public static final String TINTS = "xaero-tints.tsv";
    /** Setting of the mod: the name of the Xaero map to take; empty = the one that fits the map best. */
    public static final String MAP_SETTING = "xaero.map";
    /**
     * „-2“: Bis 0.62.0 kamen auch ähnliche andere Welten mit (Abbau-Welt mit Löchern). Wer früher importiert hat, bekommt das
     * einmal repariert ({@link #repair}).
     */
    static final String DONE = XaeroDimension.OVERWORLD.done(), OLD_DONE = "xaero-done.txt";
    private static final String AGAIN = "xaero-reimport.txt";
    private static final String LAYER = XaeroDimension.OVERWORLD.layer;

    /** What happens: {@code done} of {@code total} steps and a sentence. */
    public interface Listener {
        void report(int done, int total, String text);
        default boolean cancelled() { return false; }
    }

    public record Result(int chunks, int unknownBlocks) {}

    /** Held while a world is open in the game, so that a run from outside never writes the same map at the same time. */
    public static final String LOCK = "in-use.lock";

    /** One column as Xaero saved it. Block names look like {@code minecraft:oak_log[axis=y]}. */
    public record Column(String block, int height, int top, List<String> overlays, String biome) {}

    interface Sink {
        void column(int x, int z, Column column);
    }

    record Look(int id, boolean opaque, boolean water, String tint) {}

    private XaeroImport() {}

    /**
     * {@code open} and {@code openTimes}: the map that is in use right now (in the game), or {@code null} to open the maps of
     * the profile. Returns what was added.
     */
    public static Result run(Path profile, Path profiles, MapStore open, ChunkTimes openTimes, Listener listener) throws IOException {
        Path data = profile.resolve("milos-map");
        List<Path> worlds = new ArrayList<>();
        if (open != null) worlds.add(open.root());
        else if (Files.isDirectory(data)) {
            try (Stream<Path> s = Files.list(data)) {
                s.filter(p -> p.getFileName().toString().startsWith("server_") && Files.isRegularFile(p.resolve(BLOCKS))).forEach(worlds::add);
            }
        }
        if (worlds.isEmpty()) throw new IOException("Start Minecraft once with this version of the mod and join your server, then try again.");

        Properties settings = new Properties();
        Path config = profile.resolve("config").resolve("milos-map.properties");
        if (Files.isRegularFile(config)) {
            try (var in = Files.newInputStream(config)) {
                settings.load(in);
            }
        }
        int chunks = 0;
        Set<String> unknown = new HashSet<>();
        for (Path world : worlds) {
            String key = world.getFileName().toString();
            try (FileChannel lock = open != null ? null : FileChannel.open(world.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                if (lock != null && lock.tryLock() == null) throw new IOException("Minecraft has this map open. Close the game or use the button in the game.");
                MapStore store = open != null ? open : new MapStore(world, 8);
                ChunkTimes times = openTimes != null ? openTimes : new ChunkTimes(store);
                Set<Long> added = importWorld(store, times, XaeroDimension.OVERWORLD, key, profiles, settings.getProperty(MAP_SETTING, ""), listener, unknown);
                chunks += added.size();
            }
        }
        return new Result(chunks, unknown.size());
    }

    /**
     * Nether (die Decke) oder End in die offene Karte, wie die Oberwelt nur, wo noch nichts ist. Gibt Xaero dafür nichts her, ist das
     * kein Fehler. Zurück: wie viele Chunks neu sind.
     */
    public static int surfaces(MapStore store, ChunkTimes times, Path profiles, XaeroDimension dim, String chosen, Listener listener) throws IOException {
        int added = importWorld(store, times, dim, store.root().getFileName().toString(), profiles, chosen, listener, new HashSet<>()).size();
        if (!listener.cancelled()) XaeroDimension.markComplete(store, dim.done());
        return added;
    }

    /** Ob aus dieser Dimension noch nicht alles übernommen ist, obwohl schon einmal aus Xaero importiert wurde. */
    public static boolean missing(MapStore store, XaeroDimension dim) {
        return imported(store) && !XaeroDimension.complete(store, dim.done());
    }

    // ---- for the upload to the shared map ----------------------------------------------------------------------------

    /** Xaero's files of this world, per region ({@code "rx_rz"}), the newest first. */
    public static Map<String, List<Path>> regionFiles(MapStore store, String worldKey, Path profiles, String chosen) throws IOException {
        return regionFiles(store, XaeroDimension.OVERWORLD, worldKey, profiles, chosen);
    }

    public static Map<String, List<Path>> regionFiles(MapStore store, XaeroDimension dim, String worldKey, Path profiles, String chosen) throws IOException {
        TreeMap<String, List<Path>> regions = new TreeMap<>();
        for (Path folder : sources(store, dim, worldKey, profiles, chosen)) {
            try (Stream<Path> files = Files.list(folder)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    String name = file.getFileName().toString();
                    if (name.matches("-?\\d+_-?\\d+\\.zip")) regions.computeIfAbsent(name.substring(0, name.length() - 4), n -> new ArrayList<>()).add(file);
                }
            }
        }
        for (List<Path> files : regions.values()) files.sort((a, b) -> Long.compare(modified(b), modified(a)));
        return regions;
    }

    /**
     * Xaero's cave layers of this world, per region, the newest first: {@code caves/<layer>/<rx>_<rz>.zip} next to the surface. A layer holds
     * per column the first floor below the height the cave view started at (up to 30 blocks down); the heights are those of the world.
     */
    static Map<String, List<Path>> caveFiles(MapStore store, XaeroDimension dim, String worldKey, Path profiles, String chosen) throws IOException {
        TreeMap<String, List<Path>> regions = new TreeMap<>();
        for (Path folder : sources(store, dim, worldKey, profiles, chosen)) {
            Path caves = folder.resolve("caves");
            if (!Files.isDirectory(caves)) continue;
            try (Stream<Path> layers = Files.list(caves)) {
                for (Path layer : (Iterable<Path>) layers::iterator) {
                    if (!layer.getFileName().toString().matches("-?\\d+") || !Files.isDirectory(layer)) continue;
                    try (Stream<Path> files = Files.list(layer)) {
                        for (Path file : (Iterable<Path>) files::iterator) {
                            String name = file.getFileName().toString();
                            if (name.matches("-?\\d+_-?\\d+\\.zip")) regions.computeIfAbsent(name.substring(0, name.length() - 4), n -> new ArrayList<>()).add(file);
                        }
                    }
                }
            }
        }
        for (List<Path> files : regions.values()) files.sort((a, b) -> Long.compare(modified(b), modified(a)));
        return regions;
    }

    /** When the newest of these files was written (seconds). */
    public static long newest(List<Path> files) {
        return files.stream().mapToLong(XaeroImport::modified).max().orElse(0);
    }

    /**
     * The chunks of one region as Xaero saved them: chunk ({@code cx << 32 | cz}) to its 256 columns ({@code x << 4 | z}),
     * each chunk from the newest file that has it. Unreadable files are left out.
     */
    public static Map<Long, Column[]> chunks(List<Path> files, int rx, int rz, XaeroPick pick) {
        return chunks(XaeroDimension.OVERWORLD, files, rx, rz, pick);
    }

    public static Map<Long, Column[]> chunks(XaeroDimension dim, List<Path> files, int rx, int rz, XaeroPick pick) {
        Map<Long, Column[]> result = new LinkedHashMap<>();
        for (Path file : files) {
            Map<Long, Column[]> here = new LinkedHashMap<>();
            try {
                dim.surface(file, rx, rz, (x, z, c) -> here.computeIfAbsent((long) (x >> 4) << 32 | (z >> 4) & 0xFFFFFFFFL, k -> new Column[256])
                        [(x & 15) << 4 | (z & 15)] = c);
            } catch (IOException | RuntimeException e) {
                System.err.println("Skipped " + file + ": " + e);
                continue;
            }
            here.keySet().removeIf(key -> !pick.takes(file, (int) (key >> 32), key.intValue()));
            here.forEach(result::putIfAbsent);
        }
        return result;
    }

    /** Je Chunk 16 Biome ({@code cx, cz} und Zeile für Zeile z, darin x), wie die Karte sie führt. */
    public interface BiomeSink {
        void chunk(int cx, int cz, String[] names);
    }

    private static final String BIOMES_DONE = XaeroDimension.OVERWORLD.biomes();

    /** Ob in diese Karte schon einmal aus Xaero übernommen wurde. */
    public static boolean imported(MapStore store) {
        return Files.exists(store.root().resolve(DONE));
    }

    /** Ob es zu diesem Import noch keine Biome gibt: er stammt aus einer Fassung, die sie nicht übernommen hat. */
    public static boolean biomesMissing(MapStore store) {
        return imported(store) && !Files.exists(store.root().resolve(BIOMES_DONE));
    }

    /** Wie {@link #biomesMissing(MapStore)} für Nether oder End: erst, wenn deren Oberfläche übernommen ist. */
    public static boolean biomesMissing(MapStore store, XaeroDimension dim) {
        return XaeroDimension.complete(store, dim.done()) && !Files.exists(store.root().resolve(dim.biomes()));
    }

    /**
     * Die Biome aus Xaeros Karte einer Dimension, Region für Region; was schon gelesen ist, bleibt liegen. Zurück: wie viele Chunks
     * welche hatten.
     */
    public static int biomes(MapStore store, XaeroDimension dim, Path profiles, String chosen, BiomeSink sink, Listener listener) throws IOException {
        String worldKey = store.root().getFileName().toString();
        Map<String, List<Path>> regions = regionFiles(store, dim, worldKey, profiles, chosen);
        XaeroPick pick = regions.isEmpty() ? XaeroPick.ALL : pick(store, dim, worldKey, profiles, chosen, listener);
        Path doneFile = store.root().resolve(dim.biomes());
        Set<String> done = new HashSet<>(Files.isRegularFile(doneFile) ? Files.readAllLines(doneFile, StandardCharsets.UTF_8) : List.of());
        if (!Files.exists(doneFile)) Files.writeString(doneFile, "");
        int number = 0, taken = 0;
        for (var region : regions.entrySet()) {
            if (listener.cancelled()) break;
            listener.report(number++, regions.size(), taken + " chunks");
            String mark = region.getKey() + "\t" + newest(region.getValue());
            if (done.contains(mark)) continue;
            String[] at = region.getKey().split("_");
            for (var chunk : chunks(dim, region.getValue(), Integer.parseInt(at[0]), Integer.parseInt(at[1]), pick).entrySet()) {
                String[] names = biomesOf(chunk.getValue());
                if (names == null) continue;
                sink.chunk((int) (chunk.getKey() >> 32), chunk.getKey().intValue(), names);
                taken++;
            }
            Files.writeString(doneFile, mark + "\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        }
        return taken;
    }

    /** Die 16 Biome eines Chunks aus seinen 256 Spalten; {@code null}: keines gespeichert. */
    public static String[] biomesOf(Column[] columns) {
        String[] names = new String[16];
        boolean any = false;
        for (int i = 0; i < 16; i++) {
            Column saved = columns[((i & 3) * 4 + 2) << 4 | (i >> 2) * 4 + 2];
            // „#12“ ist eine Nummer aus dem Verzeichnis des Spiels damals: nicht sicher zuzuordnen.
            if (saved == null || saved.biome() == null || saved.biome().startsWith("minecraft:#")) continue;
            names[i] = saved.biome();
            any = true;
        }
        return any ? names : null;
    }

    /** The colour of a tinted block per biome, key {@code "block biome"}. */
    public static Map<String, Integer> tintColors(MapStore store) throws IOException {
        return tints(store.root().resolve(TINTS));
    }

    // ---- import ------------------------------------------------------------------------------------------------------

    /** One of Xaero's maps of this server: its name there and how many files it has. */
    public record XaeroMap(String name, int files) {}

    /** Ob Xaero für diesen Server in dieser Dimension überhaupt eine Karte hat. */
    public static boolean has(Path profiles, String worldKey, XaeroDimension dim) {
        try {
            for (var maps : candidates(dim, worldKey, profiles)) {
                for (Path map : maps.keySet()) {
                    try (Stream<Path> files = Files.list(map)) {
                        if (files.anyMatch(p -> p.getFileName().toString().matches("-?[0-9]+_-?[0-9]+[.]zip") && Files.isRegularFile(p))) return true;
                    }
                    Path caves = map.resolve("caves");
                    if (Files.isDirectory(caves)) try (Stream<Path> files = Files.walk(caves, 2)) {
                        if (files.anyMatch(p -> p.getFileName().toString().matches("-?[0-9]+_-?[0-9]+[.]zip") && Files.isRegularFile(p))) return true;
                    }
                }
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    /** The maps Xaero has for this server, over all profiles, the biggest first (for the choice in the game). */
    public static List<XaeroMap> maps(Path profiles, String worldKey) {
        Map<String, Integer> found = new HashMap<>();
        try {
            for (var candidates : candidates(XaeroDimension.OVERWORLD, worldKey, profiles)) {
                for (var map : candidates.entrySet()) {
                    try (Stream<Path> files = Files.list(map.getKey())) {
                        int count = (int) files.filter(f -> f.getFileName().toString().endsWith(".zip")).count();
                        if (count > 0) found.merge(map.getValue(), count, Math::max);
                    }
                }
            }
        } catch (IOException e) {
            return List.of();
        }
        return found.entrySet().stream().map(e -> new XaeroMap(e.getKey(), e.getValue()))
                .sorted((a, b) -> a.files() != b.files() ? b.files() - a.files() : a.name().compareTo(b.name())).toList();
    }

    /** Per profile the folders of this server and dimension with the name Xaero shows for each. */
    private static List<Map<Path, String>> candidates(XaeroDimension dim, String worldKey, Path profiles) throws IOException {
        List<Map<Path, String>> result = new ArrayList<>();
        if (!worldKey.startsWith("server_")) return result;
        String server = worldKey.substring("server_".length());
        List<Path> all = new ArrayList<>();
        all.add(profiles);
        try (Stream<Path> s = Files.list(profiles)) {
            s.sorted().forEach(all::add);
        }
        for (Path profile : all) {
            Path map = profile.resolve("xaero").resolve("world-map");
            if (!Files.isDirectory(map)) map = profile.resolve("XaeroWorldMap");
            if (!Files.isDirectory(map)) continue;
            Map<Path, String> here = new TreeMap<>();
            try (Stream<Path> servers = Files.list(map)) {
                for (Path folder : (Iterable<Path>) servers::iterator) {
                    String name = folder.getFileName().toString();
                    if (!name.startsWith("Multiplayer_") || !name.substring(12).replaceAll("[^A-Za-z0-9_.-]", "_").equalsIgnoreCase(server)) continue;
                    Path dimension = folder.resolve(dim.folder);
                    if (!Files.isDirectory(dimension)) continue;
                    Map<String, String> names = names(folder.resolve("dimension_config.txt"));
                    names.putAll(names(dimension.resolve("dimension_config.txt")));
                    try (Stream<Path> subs = Files.list(dimension)) {
                        for (Path sub : (Iterable<Path>) subs::iterator) {
                            if (!Files.isDirectory(sub)) continue;
                            String folderName = sub.getFileName().toString();
                            here.put(sub, names.getOrDefault(folderName, folderName));
                        }
                    }
                }
            }
            result.add(here);
        }
        return result;
    }

    /** Lines like {@code MWName:mw$793488921:Main}. */
    private static Map<String, String> names(Path config) {
        Map<String, String> result = new HashMap<>();
        if (!Files.isRegularFile(config)) return result;
        try {
            for (String line : Files.readAllLines(config, StandardCharsets.UTF_8)) {
                String[] p = line.split(":", 3);
                if (p.length == 3 && p[0].equals("MWName")) result.put(p[1], p[2].strip());
            }
        } catch (IOException e) {
            // without names the folders are listed
        }
        return result;
    }

    /**
     * The overworld folders to take: in each profile the chosen map, or without a choice every map of this server, as soon as one
     * of them shows this world. Which of their chunks count, says {@link #pick}: Xaero starts a new map whenever the server moves
     * the spawn point, so one world is often spread over several.
     */
    static List<Path> sources(MapStore store, String worldKey, Path profiles, String chosen) throws IOException {
        return sources(store, XaeroDimension.OVERWORLD, worldKey, profiles, chosen);
    }

    /**
     * Nether und End kennen die gewählte Karte nicht (Xaero benennt sie je Dimension anders): dort immer alle. Hat die eigene Karte dort
     * noch gar nichts zum Vergleichen, zählt der Name des Servers.
     */
    private static List<Path> sources(MapStore store, XaeroDimension dim, String worldKey, Path profiles, String chosen) throws IOException {
        String named = dim == XaeroDimension.OVERWORLD ? chosen : "";
        List<Path> result = new ArrayList<>(), all = new ArrayList<>();
        boolean fits = false, compared = false;
        for (var candidates : candidates(dim, worldKey, profiles)) {
            for (var candidate : candidates.entrySet()) {
                if (!named.isEmpty()) {
                    if (candidate.getValue().equals(named)) result.add(candidate.getKey());
                    continue;
                }
                all.add(candidate.getKey());
                if (fits) continue;
                double fit = fit(store, dim, candidate.getKey());
                fits = fit > SAME_WORLD;
                compared |= fit >= 0;
            }
        }
        if (!named.isEmpty()) return result;
        return fits || dim != XaeroDimension.OVERWORLD && !compared ? all : List.of();
    }

    /** So lange gilt eine einmal bestimmte Auswahl: Übernehmen, Höhlen, Biome und Hochladen folgen dicht aufeinander. */
    private static final long PICK_MS = 30 * 60_000;
    private record Picked(XaeroPick pick, long at) {}
    private static final Map<String, Picked> PICKS = new HashMap<>();

    public static XaeroPick pick(MapStore store, String worldKey, Path profiles, String chosen, Listener listener) throws IOException {
        return pick(store, XaeroDimension.OVERWORLD, worldKey, profiles, chosen, listener);
    }

    /**
     * Welche Chunks aus welcher Karte zählen ({@link XaeroPick}); bei selbst gewählter Karte alles. Die Hauptkarte ist die mit den
     * meisten Gegenden unter denen, die zur eigenen Karte passen. Liest viele Dateien: nie auf dem Spielthread.
     */
    public static synchronized XaeroPick pick(MapStore store, XaeroDimension dim, String worldKey, Path profiles, String chosen, Listener listener)
            throws IOException {
        if (!chosen.isEmpty() && dim == XaeroDimension.OVERWORLD) return XaeroPick.ALL;
        String asked = store.root().toAbsolutePath() + "|" + worldKey + "|" + profiles.toAbsolutePath() + "|" + dim;
        Picked before = PICKS.get(asked);
        if (before != null && System.currentTimeMillis() - before.at() < PICK_MS) return before.pick();
        Map<String, List<Path>> maps = new LinkedHashMap<>();
        Map<String, Set<String>> regions = new HashMap<>();
        Set<String> fitting = new LinkedHashSet<>();
        boolean compared = false;
        Set<Integer> imported = XaeroPick.importedStamps(store, List.of(dim.done(), OLD_DONE));
        for (var candidates : candidates(dim, worldKey, profiles)) {
            for (Path folder : candidates.keySet()) {
                String id = folder.getFileName().toString();
                maps.computeIfAbsent(id, k -> new ArrayList<>()).add(folder);
                try (Stream<Path> files = Files.list(folder)) {
                    for (Path file : (Iterable<Path>) files::iterator) {
                        String name = file.getFileName().toString();
                        if (!name.matches("-?\\d+_-?\\d+\\.zip")) continue;
                        regions.computeIfAbsent(id, k -> new HashSet<>()).add(name);
                        // Auch was eine unveränderte Datei hinterlassen hat, ist nicht selbst gesehen.
                        imported.add((int) Math.max(60, modified(file)));
                    }
                }
                double fit = fit(store, dim, folder);
                if (fit > SAME_WORLD) fitting.add(id);
                compared |= fit >= 0;
            }
        }
        // Nichts zum Vergleichen (noch nie im End gewesen): die größte Karte führt.
        if (fitting.isEmpty() && !compared && dim != XaeroDimension.OVERWORLD) fitting.addAll(regions.keySet());
        String main = null;
        for (String id : fitting) if (main == null || regions.getOrDefault(id, Set.of()).size() > regions.getOrDefault(main, Set.of()).size()) main = id;
        XaeroPick result = main == null ? XaeroPick.ALL : XaeroPick.of(store, dim, maps, main, imported, listener);
        if (listener == null || !listener.cancelled()) PICKS.put(asked, new Picked(result, System.currentTimeMillis()));
        return result;
    }

    /** Für den Selbsttest und nach dem Aufräumen: neu bestimmen. */
    static synchronized void forgetPick() {
        PICKS.clear();
    }

    /**
     * The same world (even long ago) shows the same block in more than 9 of 10 columns; another one of the same server, for example
     * a mining world copied from it, in 6 to 8 of 10.
     */
    private static final double SAME_WORLD = 0.85;
    /** So viele Gegenden mit selbst Gesehenem werden verglichen, über alle gemeinsamen verteilt. */
    private static final int SAMPLES = 8;

    /**
     * How well a Xaero folder fits the map: the share of columns, out of those both know, that show the same block. A server
     * with several worlds has one folder per world. Verglichen werden nur deckende Blöcke: Bei Weizen, Seegras oder Laub am Boden
     * nennt Xaero die Pflanze, die Karte den Boden darunter. {@code -1}: zu wenig, um es zu sagen.
     */
    private static double fit(MapStore store, XaeroDimension dim, Path folder) throws IOException {
        int[] same = {0}, both = {0};
        List<int[]> common = new ArrayList<>();
        for (int[] r : store.regions(dim.layer)) if (Files.isRegularFile(folder.resolve(r[0] + "_" + r[1] + ".zip"))) common.add(r);
        common.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        Map<String, Look> looks = Files.isRegularFile(store.root().resolve(BLOCKS)) ? looks(store.root().resolve(BLOCKS)) : Map.of();
        // Über alle verteilt: erst jede so-und-so-vielte, dann die dazwischen, bis genug davon etwas hergeben.
        int step = Math.max(1, common.size() / SAMPLES), used = 0;
        for (int start = 0; start < step && used < SAMPLES; start++) {
            for (int n = start; n < common.size() && used < SAMPLES; n += step) {
                int[] r = common.get(n);
                Region region = store.readRegion(dim.layer, r[0], r[1]);
                if (region == null || !anyKnown(region)) continue;
                int before = both[0];
                try {
                    dim.surface(folder.resolve(r[0] + "_" + r[1] + ".zip"), r[0], r[1], (x, z, c) -> {
                        int i = Region.index(x, z);
                        Palette.Entry ours = store.palette.get(region.paletteId[Region.LAYERS - 1][i]);
                        if (ours == null || c.block() == null) return;
                        Look look = looks.get(c.block());
                        if (look != null && !look.opaque()) return;
                        both[0]++;
                        if (ours.blockName().equals(plain(c.block()))) same[0]++;
                    });
                } catch (IOException e) {
                    continue;
                }
                if (both[0] - before >= 500) used++;
            }
        }
        return both[0] < 2000 ? -1 : same[0] / (double) both[0];
    }

    private static boolean anyKnown(Region region) {
        for (int i = 0; i < Region.SIZE * Region.SIZE; i += 7) if (region.isKnown(i)) return true;
        return false;
    }

    private static String plain(String state) {
        int bracket = state.indexOf('[');
        return bracket < 0 ? state : state.substring(0, bracket);
    }

    private static Set<Long> importWorld(MapStore store, ChunkTimes times, XaeroDimension dim, String worldKey, Path profiles, String chosen,
            Listener listener, Set<String> unknown) throws IOException {
        Tables tables = new Tables(store, unknown);
        listener.report(0, 1, "Looking for Xaero maps");
        List<Path> folders = sources(store, dim, worldKey, profiles, chosen);
        if (folders.isEmpty() && dim != XaeroDimension.OVERWORLD) return new LinkedHashSet<>();
        if (folders.isEmpty() && !chosen.isEmpty()) throw new IOException("There is no Xaero map called " + chosen + " for " + worldKey + ".");
        if (folders.isEmpty()) throw new IOException("No Xaero map fits " + worldKey + ". Fly around once on this server with the mod, then try again.");
        XaeroPick pick = pick(store, dim, worldKey, profiles, chosen, listener);

        // Per region the files of all folders, oldest first: a newer file overwrites an older one.
        TreeMap<String, List<Path>> regions = new TreeMap<>();
        for (Path folder : folders) {
            try (Stream<Path> files = Files.list(folder)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    String name = file.getFileName().toString();
                    if (name.matches("-?\\d+_-?\\d+\\.zip")) regions.computeIfAbsent(name, n -> new ArrayList<>()).add(file);
                }
            }
        }
        Path doneFile = store.root().resolve(dim.done());
        Set<String> done = new HashSet<>(Files.isRegularFile(doneFile) ? Files.readAllLines(doneFile, StandardCharsets.UTF_8) : List.of());

        Set<Long> added = new LinkedHashSet<>();
        int number = 0;
        for (var entry : regions.entrySet()) {
            if (listener.cancelled()) break;
            number++;
            List<Path> files = entry.getValue();
            files.sort((a, b) -> Long.compare(modified(b), modified(a)));
            String[] at = entry.getKey().substring(0, entry.getKey().length() - 4).split("_");
            int rx = Integer.parseInt(at[0]), rz = Integer.parseInt(at[1]);
            Set<Long> here = new HashSet<>();
            for (Path file : files) { // newest first: it claims its chunks, older files only add the rest
                String mark = file + "\t" + modified(file);
                if (done.contains(mark)) continue;
                try {
                    fill(store, times, tables, dim.layer, dim.ground, rx, rz, modified(file), sink -> dim.surface(file, rx, rz, sink),
                            (cx, cz) -> pick.takes(file, cx, cz), here);
                } catch (IOException | RuntimeException e) {
                    System.err.println("Skipped " + file + ": " + e);
                    continue;
                }
                done.add(mark);
                times.save();
                Files.writeString(doneFile, mark + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            added.addAll(here);
            listener.report(number, regions.size(), added.size() + " new chunks");
        }
        return added;
    }

    static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis() / 1000;
        } catch (IOException e) {
            return 0;
        }
    }

    /** Die Tabellen eines Laufs; {@code unknown}: Blöcke, für die keine Zeile da war. */
    static final class Tables {
        final Map<String, Look> looks;
        final Map<String, Integer> tints;
        final Set<String> unknown;

        Tables(MapStore store, Set<String> unknown) throws IOException {
            looks = looks(store.root().resolve(BLOCKS));
            tints = tints(store.root().resolve(TINTS));
            this.unknown = unknown;
        }
    }

    /** Woher die Spalten einer Gegend kommen. */
    interface Columns {
        void read(Sink sink) throws IOException;
    }

    /** Ob dieser Chunk aus dieser Quelle übernommen wird. */
    interface Takes {
        boolean chunk(int cx, int cz);
    }

    /**
     * Trägt die Spalten einer Gegend in die Ebene {@code layer} ein, nur in Chunks, die dort noch niemand gesehen hat; sie bekommen das
     * Alter {@code time}. {@code fallback}: was unter Blumen und dergleichen liegt, wo sonst nichts bekannt ist.
     */
    static void fill(MapStore store, ChunkTimes times, Tables tables, String layer, String fallback, int rx, int rz, long time, Columns columns,
            Takes takes, Set<Long> claimed) throws IOException {
        Region region = store.region(layer, rx, rz, true);
        store.hold(region);
        try {
            fill(store, times, tables, layer, fallback, time, columns, takes, claimed, region);
        } finally {
            store.release(region);
        }
    }

    private static void fill(MapStore store, ChunkTimes times, Tables tables, String layerId, String fallback, long time, Columns columns,
            Takes takes, Set<Long> claimed, Region region) throws IOException {
        Map<String, Look> looks = tables.looks;
        Map<String, Integer> tints = tables.tints;
        Set<String> unknown = tables.unknown;
        int before = region.version;
        Map<Long, Boolean> free = new HashMap<>();
        short[] ids = new short[Region.LAYERS];
        short[] heights = new short[Region.LAYERS];
        int[] colors = new int[Region.LAYERS];
        Set<Long> filled = new HashSet<>();
        // Chests, banners and the like have no picture from above, and Xaero saved nothing below them: the ground next to them.
        Look[] ground = {null};
        columns.read((x, z, c) -> {
            int cx = x >> 4, cz = z >> 4;
            long key = ImageRenderer.chunkKey(cx, cz);
            if (!free.computeIfAbsent(key, k -> !claimed.contains(k) && takes.chunk(cx, cz) && (times.seconds(layerId, cx, cz) == 0 || empty(region, cx, cz)))) return;
            Arrays.fill(ids, (short) 0);
            Arrays.fill(heights, (short) 0);
            Arrays.fill(colors, 0);
            int layer = 0;
            int surface = c.top();
            for (String overlay : c.overlays()) {
                Look look = looks.get(overlay);
                if (look == null) { unknown.add(overlay); continue; }
                if (layer >= Region.LAYERS - 1 || (layer > 0 && ids[layer - 1] == look.id())) continue;
                ids[layer] = (short) look.id();
                heights[layer] = (short) (surface - layer);
                colors[layer] = color(look, tints, c.biome());
                layer++;
            }
            if (c.block() != null && !c.block().equals("minecraft:air")) {
                Look look = looks.get(c.block());
                if (look == null) {
                    unknown.add(c.block());
                    look = ground[0];
                } else if (look.opaque()) {
                    ground[0] = look;
                }
                if (look != null) {
                    int at = look.opaque() ? Region.LAYERS - 1 : Math.min(layer, Region.LAYERS - 2);
                    // Flowers, grass, glass and the like: Xaero saved nothing below them, so the ground of this place goes there.
                    Look below = ground[0] != null ? ground[0] : looks.get(fallback);
                    if (!look.opaque() && below != null) {
                        ids[Region.LAYERS - 1] = (short) below.id();
                        heights[Region.LAYERS - 1] = (short) (c.height() - 1);
                        colors[Region.LAYERS - 1] = color(below, tints, c.biome());
                    }
                    ids[at] = (short) look.id();
                    heights[at] = (short) c.height();
                    colors[at] = color(look, tints, c.biome());
                }
            }
            if (ids[0] == 0 && ids[1] == 0 && ids[2] == 0) return;
            // Nie eine Spalte ohne Boden (nur Wasser oder Glas, der Block darunter unbekannt): Man sähe durch die Karte hindurch.
            if (ids[Region.LAYERS - 1] == 0) {
                Look below = ground[0] != null ? ground[0] : looks.get(fallback);
                if (below != null) {
                    ids[Region.LAYERS - 1] = (short) below.id();
                    heights[Region.LAYERS - 1] = (short) (c.height() - 1);
                    colors[Region.LAYERS - 1] = color(below, tints, c.biome());
                }
            }
            region.set(Region.index(x, z), ids, heights, colors);
            filled.add(key);
        });
        for (long key : filled) {
            times.mark(layerId, region, (int) (key >> 32), (int) key, Math.max(60, time));
            claimed.add(key);
        }
        if (region.version != before) store.keep(layerId, region);
    }

    private static boolean empty(Region region, int cx, int cz) {
        for (int i = 0; i < 256; i++) if (region.isKnown(Region.index((cx << 4) + (i & 15), (cz << 4) + (i >> 4)))) return false;
        return true;
    }

    private static int color(Look look, Map<String, Integer> tints, String biome) {
        if (look.tint().equals("-")) return 0xFFFFFF;
        Integer c = tints.get(look.tint() + " " + biome);
        if (c == null) c = tints.get(look.tint() + " minecraft:plains");
        return c == null ? 0xFFFFFF : c;
    }

    private static Map<String, Look> looks(Path file) throws IOException {
        Map<String, Look> result = new HashMap<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] p = line.split("\t");
            if (p.length >= 5) result.put(p[0], new Look(Integer.parseInt(p[1]), p[2].equals("1"), p[3].equals("1"), p[4]));
        }
        return result;
    }

    private static Map<String, Integer> tints(Path file) throws IOException {
        Map<String, Integer> result = new HashMap<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] p = line.split("\t");
            if (p.length >= 3) result.put(p[0] + " " + p[1], Integer.parseInt(p[2]));
        }
        return result;
    }

    // ---- repair of an older import -----------------------------------------------------------------------------------

    /** Ob ein Import einer Fassung bis 0.62.0 noch nicht bereinigt ist. */
    public static boolean repairNeeded(MapStore store) {
        return Files.exists(store.root().resolve(OLD_DONE));
    }

    /**
     * Ob nach einer Reparatur noch neu eingelesen werden muss (der Import wurde unterbrochen, etwa durch einen Serverwechsel).
     * Bis 0.63.1 blieb dafür kein Merker: Spuren eines früheren Imports ohne neue Erledigt-Liste.
     */
    public static boolean reimportNeeded(MapStore store) {
        Path root = store.root();
        return Files.exists(root.resolve(AGAIN)) || !Files.exists(root.resolve(DONE))
                && (Files.exists(root.resolve("xaero-caves-2.txt")) || Files.exists(root.resolve("xaero-upload.txt")));
    }

    /** Der Import ist ganz durchgelaufen. */
    public static void finished(MapStore store) throws IOException {
        Files.deleteIfExists(store.root().resolve(AGAIN));
        // Auch wenn es nichts zu lesen gab: Sonst gälte er beim nächsten Beitritt wieder als offen.
        Files.writeString(store.root().resolve(DONE), "", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        XaeroCleanup.checked(store);
    }

    /** Alles noch einmal lesen, auch wenn dazwischen unterbrochen wird. */
    static void again(MapStore store) throws IOException {
        for (String old : new String[] {"xaero-caves-3.txt", BIOMES_DONE}) Files.deleteIfExists(store.root().resolve(old));
        Files.writeString(store.root().resolve(AGAIN), "");
        Files.deleteIfExists(store.root().resolve(DONE));
    }

    /**
     * Nimmt alles wieder heraus, was ein früherer Import eingetragen hat (erkennbar am Alter: dem der Xaero-Datei), und vergisst,
     * was schon gelesen war. Selbst Gesehenes hat ein neueres Alter und bleibt. Danach wird neu importiert.
     * Zurück: wie viele Chunks herausgenommen wurden.
     */
    public static int repair(MapStore store, ChunkTimes times) throws IOException {
        Set<Integer> stamps = new HashSet<>();
        for (String line : Files.readAllLines(store.root().resolve(OLD_DONE), StandardCharsets.UTF_8)) {
            int tab = line.lastIndexOf('\t');
            if (tab > 0) stamps.add((int) Math.max(60, Long.parseLong(line.substring(tab + 1).trim())));
        }
        int removed = 0;
        short[] none = new short[Region.LAYERS];
        int[] black = new int[Region.LAYERS];
        for (int[] at : store.regions(LAYER)) {
            Region region = store.region(LAYER, at[0], at[1], false);
            if (region == null) continue;
            store.hold(region);
            try {
                int before = region.version;
                for (int cz = at[1] * ChunkTimes.SIDE, ez = cz + ChunkTimes.SIDE; cz < ez; cz++) {
                    for (int cx = at[0] * ChunkTimes.SIDE, ex = cx + ChunkTimes.SIDE; cx < ex; cx++) {
                        if (!stamps.contains(times.seconds(LAYER, cx, cz))) continue;
                        for (int i = 0; i < 256; i++) region.set(Region.index((cx << 4) + (i & 15), (cz << 4) + (i >> 4)), none, none, black);
                        times.forget(LAYER, cx, cz);
                        removed++;
                    }
                }
                if (region.version != before) store.keep(LAYER, region);
            } finally {
                store.release(region);
            }
        }
        times.save();
        store.pillars.dropImported();
        for (String old : new String[] {"xaero-caves-3.txt", "xaero-biome.txt", "xaero-upload-2.txt"}) Files.deleteIfExists(store.root().resolve(old));
        Files.writeString(store.root().resolve(AGAIN), "");
        Files.delete(store.root().resolve(OLD_DONE));
        return removed;
    }

    // ---- the files of Xaero's World Map ------------------------------------------------------------------------------

    /**
     * Wie {@link #read} für die Oberfläche: Ein Chunk mit Spalten aus lauter Luft ist in der Oberwelt nicht möglich (unten liegt
     * immer Grundgestein) – Xaero hatte ihn unvollständig oder es ist eine Welt voller Löcher. Er wird ganz ausgelassen.
     */
    static void surface(Path file, int rx, int rz, Sink sink) throws IOException {
        Column[] chunk = new Column[256];
        int[] xs = new int[256], zs = new int[256];
        int[] n = {0};
        boolean[] holes = {false};
        read(file, rx, rz, (x, z, c) -> {
            holes[0] |= c.overlays().isEmpty() && "minecraft:air".equals(c.block());
            xs[n[0]] = x;
            zs[n[0]] = z;
            chunk[n[0]++] = c;
            if (n[0] < 256) return;
            if (!holes[0]) for (int i = 0; i < 256; i++) sink.column(xs[i], zs[i], chunk[i]);
            n[0] = 0;
            holes[0] = false;
        });
    }

    /** Liest eine Gegend mit allen gespeicherten Spalten ({@link XaeroFile}). */
    static void read(Path file, int rx, int rz, Sink sink) throws IOException {
        XaeroFile.read(file, rx, rz, sink);
    }
}
