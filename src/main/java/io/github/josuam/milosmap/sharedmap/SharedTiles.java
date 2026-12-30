package io.github.josuam.milosmap.sharedmap;

import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.core.SharedFormat;
import io.github.josuam.milosmap.share.core.Caves;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.IntPredicate;

/**
 * Kachelbau: setzt aus Grundkarte, eingebauten Kacheln und frischen Änderungen die Kacheln im Kartenordner zusammen und merkt
 * sich, aus welchem Stand jede gebaut ist. Gehört dem Arbeitsfaden.
 */
final class SharedTiles {
    private final SharedSession session;
    private final MapStore store;
    private final Properties done = new Properties();
    private boolean doneChanged;

    SharedTiles(SharedSession session) {
        this.session = session;
        this.store = session.store;
        try (InputStream in = Files.newInputStream(store.root().resolve("shared.txt"))) {
            done.load(in);
        } catch (IOException | IllegalArgumentException e) {
            // Nothing fetched for this world yet.
        }
    }

    void save() {
        if (!doneChanged) return;
        doneChanged = false;
        store.saveAll();
        try (var out = Files.newOutputStream(store.root().resolve("shared.txt"))) {
            done.store(out, "Which state of the shared map each tile was built from");
        } catch (IOException e) {
            doneChanged = true;
        }
    }

    /** Die Kachel ist fertig und stammt aus diesem Stand. */
    private void built(String key, String state) {
        SharedMap.builds++;
        done.setProperty(key, state);
        doneChanged = true;
        SharedMap.problem = null;
    }

    /** Whether a server dimension is a nether (the ceiling is all that is wanted there). */
    private static boolean isNether(String dimension) {
        return dimension.equals("nether") || dimension.endsWith("_nether");
    }

    /** Builds one tile if something about it changed. Returns whether it did any work. */
    boolean build(String layer, String dimension, int rx, int rz) throws IOException, InterruptedException {
        if (dimension.endsWith(SharedMap.CAVES)) return buildCave(layer, dimension, rx, rz);
        SharedLayer open = session.line.open, hidden = session.line.hidden;
        boolean heard = session.line.greeted && open.greeted, members = heard && hidden.greeted;
        String shared = MapStore.sharedLayer(layer), key = shared + "." + rx + "." + rz;
        StringBuilder now = new StringBuilder().append(heard ? open.epoch + "." + open.removed : "?");
        boolean anything = false;
        for (int i = 0; i < 4; i++) {
            int tx = rx * 2 + (i & 1), tz = rz * 2 + (i >> 1);
            String base = session.assets.baseVersion(dimension, tx, tz);
            int version = heard ? open.version(dimension, tx, tz) : 0;
            anything |= !base.isEmpty() || version > 0;
            now.append(',').append(base).append('+').append(version);
        }
        if (members) {
            // What only members see comes after a "|".
            now.append('|').append(hidden.epoch).append('.').append(hidden.removed);
            for (int i = 0; i < 4; i++) {
                int version = hidden.version(dimension, rx * 2 + (i & 1), rz * 2 + (i >> 1));
                anything |= version > 0;
                now.append(',').append(version);
            }
        }
        String before = done.getProperty(key);
        // On the public line, a tile that has the members' part too stays as it is while the public part has not changed.
        if (now.toString().equals(before) || !members && before != null && before.startsWith(now + "|")) return false;
        boolean exists = store.tileFileExists(shared, rx, rz) || store.cachedVersion(shared, rx, rz) >= 0;
        // Without the line it is not known what was built in: what is there stays as it is. A tile that is not there yet
        // shows the base map right away, like the website, and gets the rest once the line has answered.
        if (!heard && exists) return false;
        if (!anything && !exists && changesIn(dimension, rx, rz) == 0) {
            // Nothing there at all: not looked at again until the server says otherwise.
            done.setProperty(key, now.toString());
            return false;
        }
        // All files of the tile are asked for at once; it is built when the last one has arrived.
        Path[] baseAt = new Path[4], builtAt = new Path[4], hiddenAt = new Path[4];
        boolean complete = true;
        SharedDownloads downloads = session.downloads;
        for (int i = 0; i < 4; i++) {
            int tx = rx * 2 + (i & 1), tz = rz * 2 + (i >> 1);
            String base = session.assets.baseVersion(dimension, tx, tz);
            int version = heard ? open.version(dimension, tx, tz) : 0;
            int secret = members ? hidden.version(dimension, tx, tz) : 0;
            if (secret > 0) {
                String name = "hidden/" + dimension + "/" + tx + "_" + tz, mark = hidden.epoch + "-" + secret;
                hiddenAt[i] = downloads.kept(name, mark);
                complete &= downloads.present(name, mark, hiddenAddress(dimension, tx, tz, mark), true, session.line.member().token());
            }
            if (!base.isEmpty()) {
                String name = "base/" + dimension + "/" + tx + "_" + tz;
                baseAt[i] = downloads.kept(name, base);
                complete &= downloads.present(name, base, session.basis + "/" + dimension + "/" + tx + "_" + tz + ".bin?v=" + base, false, null);
            }
            if (version > 0) {
                String name = "built/" + dimension + "/" + tx + "_" + tz, mark = open.epoch + "-" + version;
                builtAt[i] = downloads.kept(name, mark);
                complete &= downloads.present(name, mark,
                        session.map.worlds().resolve("kachel/" + dimension + "/" + tx + "_" + tz + "/" + mark).toString(), true,
                        // Eine Karte nur für Angemeldete gibt ohne Ausweis nichts her. Er geht nur an den eigenen
                        // Kartenserver (map.worlds(), ohne Weiterleitungen), eine offene Karte liest ihn nicht.
                        session.line.member() == null ? null : session.line.member().token());
            }
        }
        if (!complete) return false;
        // Erst jetzt lesen: vorher las jeder Schritt alle schon vorhandenen Dateien erneut, nur um auf die letzte zu warten.
        byte[][] baseFiles = new byte[4][], builtFiles = new byte[4][], hiddenFiles = new byte[4][];
        for (int i = 0; i < 4; i++) {
            if (baseAt[i] != null) baseFiles[i] = Files.readAllBytes(baseAt[i]);
            if (builtAt[i] != null) builtFiles[i] = Files.readAllBytes(builtAt[i]);
            if (hiddenAt[i] != null) hiddenFiles[i] = Files.readAllBytes(hiddenAt[i]);
        }

        SharedFormat.Tile[] tiles = new SharedFormat.Tile[4];
        for (int i = 0; i < 4; i++) {
            SharedFormat.Tile under = null;
            if (baseFiles[i] != null) {
                try {
                    under = SharedFormat.base(baseFiles[i]);
                } catch (IOException e) {
                    under = null;
                }
                if (under == null) return downloads.damaged(baseAt[i]);
            }
            SharedFormat.Tile out = under == null ? SharedFormat.Tile.empty() : under.copy();
            byte[][] over = {hiddenFiles[i], builtFiles[i]}; // the public one last: it wins
            Path[] overAt = {hiddenAt[i], builtAt[i]};
            for (int o = 0; o < over.length; o++) {
                if (over[o] == null) continue;
                try {
                    session.palette.learn(SharedFormat.built(under, out, over[o]));
                } catch (IOException e) {
                    return downloads.damaged(overAt[o]);
                }
            }
            tiles[i] = out;
        }
        Region region = store.region(shared, rx, rz, true);
        short[] id = new short[3], height = new short[3];
        int[] colour = new int[3];
        boolean roof = isNether(dimension);
        for (int i = 0; i < 4; i++) {
            SharedFormat.Tile t = tiles[i];
            for (int z = 0; z < SharedFormat.SIDE; z++) {
                for (int x = 0; x < SharedFormat.SIDE; x++) {
                    int from = z * SharedFormat.SIDE + x;
                    session.palette.column(t.id(), t.height(), t.colour(), from, SharedFormat.CELLS, roof, id, height, colour);
                    region.set(Region.index((i & 1) * SharedFormat.SIDE + x, (i >> 1) * SharedFormat.SIDE + z), id, height, colour);
                }
            }
        }
        for (SharedLayer each : new SharedLayer[] {hidden, open}) {
            for (SharedFormat.Part part : each.parts.values()) lay(part, dimension, rx, rz, region);
        }
        store.keep(shared, region);
        built(key, now.toString());
        return true;
    }

    /** Wo der Kartenserver die Kachel nur für Mitglieder hergibt. */
    private String hiddenAddress(String dimension, int tx, int tz, String mark) {
        return session.map.worlds().resolve("geschuetzt/kachel/" + dimension + "/" + tx + "_" + tz + "/" + mark).toString();
    }

    /** The server dimensions of the bands of the cave map, the topmost first. */
    private List<String> bands() {
        String prefix = session.prefix;
        List<String> all = new ArrayList<>(Caves.BANDS);
        for (int band = 0; band < Caves.BANDS; band++) all.add(prefix.isEmpty() ? Caves.dimension(band) : prefix + "_" + Caves.dimension(band));
        return all;
    }

    /** One tile of the cave map: only from the members' layer, every column seen from the chosen height. */
    private boolean buildCave(String layer, String dimension, int rx, int rz) throws IOException, InterruptedException {
        SharedLayer hidden = session.line.hidden;
        if (!session.line.greeted || !hidden.greeted) return false;
        int y = SharedMap.caveY();
        String shared = MapStore.sharedLayer(layer), key = shared + "." + rx + "." + rz;
        List<String> bands = bands();
        StringBuilder now = new StringBuilder("h").append(y).append('|').append(hidden.epoch).append('.').append(hidden.removed);
        boolean anything = false;
        for (String band : bands) {
            for (int i = 0; i < 4; i++) {
                int version = hidden.version(band, rx * 2 + (i & 1), rz * 2 + (i >> 1));
                anything |= version > 0;
                now.append(',').append(version);
            }
            anything |= changesIn(band, rx, rz) > 0;
        }
        if (now.toString().equals(done.getProperty(key))) return false;
        boolean exists = store.tileFileExists(shared, rx, rz) || store.cachedVersion(shared, rx, rz) >= 0;
        if (!anything && !exists) {
            done.setProperty(key, now.toString());
            return false;
        }
        Path[][] at = new Path[Caves.BANDS][4];
        boolean complete = true;
        SharedDownloads downloads = session.downloads;
        for (int b = 0; b < Caves.BANDS; b++) {
            for (int i = 0; i < 4; i++) {
                int tx = rx * 2 + (i & 1), tz = rz * 2 + (i >> 1);
                int version = hidden.version(bands.get(b), tx, tz);
                if (version == 0) continue;
                String name = "hidden/" + bands.get(b) + "/" + tx + "_" + tz, mark = hidden.epoch + "-" + version;
                at[b][i] = downloads.kept(name, mark);
                complete &= downloads.present(name, mark, hiddenAddress(bands.get(b), tx, tz, mark), true, session.line.member().token());
            }
        }
        if (!complete) return false;
        SharedFormat.Tile[][] tiles = new SharedFormat.Tile[4][Caves.BANDS];
        for (int b = 0; b < Caves.BANDS; b++) {
            for (int i = 0; i < 4; i++) {
                if (at[b][i] == null) continue;
                tiles[i][b] = SharedFormat.Tile.empty();
                try {
                    session.palette.learn(SharedFormat.built(null, tiles[i][b], Files.readAllBytes(at[b][i])));
                } catch (IOException e) {
                    return downloads.damaged(at[b][i]);
                }
            }
        }
        layBands(bands, tiles, rx, rz);
        Region region = store.region(shared, rx, rz, true);
        short[] id = new short[3], height = new short[3], tall = new short[3];
        int[] colour = new int[3], tint = new int[3];
        char[] number = new char[3];
        IntPredicate opaque = n -> (session.palette.flagsOf(n) & 1) != 0;
        for (int i = 0; i < 4; i++) {
            char[][] ids = new char[Caves.BANDS][];
            short[][] heights = new short[Caves.BANDS][];
            int[][] colours = new int[Caves.BANDS][];
            for (int b = 0; b < Caves.BANDS; b++) {
                if (tiles[i][b] == null) continue;
                ids[b] = tiles[i][b].id();
                heights[b] = tiles[i][b].height();
                colours[b] = tiles[i][b].colour();
            }
            for (int z = 0; z < SharedFormat.SIDE; z++) {
                for (int x = 0; x < SharedFormat.SIDE; x++) {
                    Caves.compose(ids, heights, colours, SharedFormat.CELLS, z * SharedFormat.SIDE + x, y, opaque, number, tall, tint);
                    session.palette.column(number, tall, tint, 0, 1, false, id, height, colour);
                    region.set(Region.index((i & 1) * SharedFormat.SIDE + x, (i >> 1) * SharedFormat.SIDE + z), id, height, colour);
                }
            }
        }
        store.keep(shared, region);
        built(key, now.toString());
        return true;
    }

    /** Legt die frischen Änderungen der Höhlenschichten über ihre Kacheln, vor dem Zusammensetzen. */
    private void layBands(List<String> bands, SharedFormat.Tile[][] tiles, int rx, int rz) {
        for (SharedFormat.Part part : session.line.hidden.parts.values()) {
            for (SharedFormat.Changes c : part.changes()) {
                int b = bands.indexOf(c.dimension()), k = c.x().length;
                if (b < 0) continue;
                for (int j = 0; j < k; j++) {
                    int x = c.x()[j], z = c.z()[j];
                    if (x >> 9 != rx || z >> 9 != rz) continue;
                    int i = (x >> 8 & 1) + 2 * (z >> 8 & 1), to = (z & 255) * SharedFormat.SIDE + (x & 255);
                    if (tiles[i][b] == null) tiles[i][b] = SharedFormat.Tile.empty();
                    for (int l = 0; l < 3; l++) {
                        tiles[i][b].id()[l * SharedFormat.CELLS + to] = c.id()[l * k + j];
                        tiles[i][b].height()[l * SharedFormat.CELLS + to] = c.height()[l * k + j];
                        tiles[i][b].colour()[l * SharedFormat.CELLS + to] = c.colour()[l * k + j];
                    }
                }
            }
        }
    }

    private int changesIn(String dimension, int rx, int rz) {
        int n = 0;
        List<SharedFormat.Part> waiting = new ArrayList<>(session.line.open.parts.values());
        waiting.addAll(session.line.hidden.parts.values());
        for (SharedFormat.Part part : waiting) {
            for (SharedFormat.Changes c : part.changes()) {
                if (!c.dimension().equals(dimension)) continue;
                for (int j = 0; j < c.x().length; j++) if (c.x()[j] >> 9 == rx && c.z()[j] >> 9 == rz) n++;
            }
        }
        return n;
    }

    /** Writes the changed columns of a part into a tile. */
    private void lay(SharedFormat.Part part, String dimension, int rx, int rz, Region region) throws IOException {
        short[] id = new short[3], height = new short[3];
        int[] colour = new int[3];
        for (SharedFormat.Changes c : part.changes()) {
            if (!c.dimension().equals(dimension)) continue;
            int k = c.x().length;
            for (int j = 0; j < k; j++) {
                if (c.x()[j] >> 9 != rx || c.z()[j] >> 9 != rz) continue;
                session.palette.column(c.id(), c.height(), c.colour(), j, k, isNether(dimension), id, height, colour);
                region.set(Region.index(c.x()[j], c.z()[j]), id, height, colour);
            }
        }
    }

    private record Touched(String layer, String dimension, int rx, int rz) {}

    /** A change that just came in: into the tiles that are built already; the others take it with them when they are built. */
    void apply(SharedFormat.Part part) throws IOException {
        Map<String, Touched> touched = new HashMap<>();
        for (SharedFormat.Changes c : part.changes()) {
            for (String layer : new String[] {"minecraft_overworld", "minecraft_the_nether_roof", "minecraft_the_end"}) {
                if (!c.dimension().equals(session.serverDim(layer))) continue;
                String shared = MapStore.sharedLayer(layer);
                for (int j = 0; j < c.x().length; j++) {
                    int rx = c.x()[j] >> 9, rz = c.z()[j] >> 9;
                    if (done.containsKey(shared + "." + rx + "." + rz)) touched.put(shared + "." + rx + "." + rz, new Touched(shared, c.dimension(), rx, rz));
                }
            }
        }
        // The cave map is put together from several bands: its tiles are built again, with the change in it.
        for (SharedFormat.Changes c : part.changes()) {
            if (!bands().contains(c.dimension())) continue;
            for (int j = 0; j < c.x().length; j++) done.remove(MapStore.sharedLayer(Names.CAVE) + "." + (c.x()[j] >> 9) + "." + (c.z()[j] >> 9));
        }
        for (Touched t : touched.values()) {
            Region region = store.region(t.layer(), t.rx(), t.rz(), false);
            if (region != null) lay(part, t.dimension(), t.rx(), t.rz(), region);
            else done.remove(t.layer() + "." + t.rx() + "." + t.rz()); // there was nothing there yet: build it now
        }
    }
}
