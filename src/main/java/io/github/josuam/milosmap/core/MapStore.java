package io.github.josuam.milosmap.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The folder of one world (a server or a single-player world): palette, textures and the map tiles of all dimensions.
 * Only a limited number of tiles stay in memory; older ones are written out first if they were modified.
 */
public final class MapStore {
    private static final Pattern TILE_FILE = Pattern.compile("r\\.(-?\\d{1,7})\\.(-?\\d{1,7})\\.hrm");

    private final Path root;
    public final Palette palette;
    private final int maxTiles;
    private final Map<String, Region> cache = new LinkedHashMap<>(32, 0.75f, true);
    /** Die Änderungszähler jeder Kachel, die einmal im Speicher war (je 1 KB); sie überdauern das Verdrängen. */
    private final Map<String, Region.Track> tracks = new ConcurrentHashMap<>();
    /** So viele nur zum Zeichnen gelesene Kacheln (je rund 6 MB) teilen sich die Rechenfäden. */
    private static final int VIEW_TILES = 12;
    /** So lange nicht angesehen, dann geben die Zwischenlager nur zum Zeichnen gelesener Kacheln ihren Platz frei. */
    private static final long IDLE_MS = 60_000;
    private static final class Viewed {
        long used;
        long stamp;
        Region region, merged;
        boolean read;
    }
    private final Map<String, Viewed> viewed = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Viewed> eldest) { return size() > VIEW_TILES; }
    };

    public MapStore(Path root, int maxTiles) throws IOException {
        this.root = root;
        this.maxTiles = Math.max(4, maxTiles);
        Files.createDirectories(root);
        this.palette = new Palette(root.resolve("palette.txt"));
        this.pillars = new PillarStore(this);
    }

    /** Die eben gesehenen Chunks: Dort gilt auch auf der Gemeinschaftskarte der eigene Stand. */
    public final LiveChunks live = new LiveChunks(this);

    /** Ein Chunk kam dazu oder fiel weg: Weicht dort die Gemeinschaftskarte ab, werden die Bilder neu gezeichnet. */
    void liveChanged(String layer, int cx, int cz) {
        int rx = cx >> 5, rz = cz >> 5;
        Region mine = cachedRegion(layer, rx, rz), shared = cachedRegion(sharedLayer(layer), rx, rz);
        if (shared == null) return; // nicht im Speicher: dann zeigt sie auch gerade niemand frisch (und hier läuft der Spieltick)
        boolean differs = mine == null;
        for (int i = 0; !differs && i < 256; i++) {
            int at = Region.index(cx * 16 + (i & 15), cz * 16 + (i >> 4));
            for (int l = 0; l < Region.LAYERS; l++) differs |= mine.paletteId[l][at] != shared.paletteId[l][at] || mine.height[l][at] != shared.height[l][at];
        }
        if (differs) track(key(layer, rx, rz)).touched(cx << 4, cz << 4);
    }

    public Path root() { return root; }

    /** Die echten Blöcke unter der Oberfläche. */
    public final PillarStore pillars;
    /** Womit sie gezeichnet werden; {@code null} ohne Spiel (Tests, Import). */
    public volatile Pillars.Skins skins;

    private volatile int skinRevision;

    /** Neue Bilder sind da: Aufgeschnittenes wird damit neu zusammengesetzt. */
    public void skinsChanged(int revision) {
        skinRevision = revision;
        Region.changedSomewhere();
    }

    /** Auf dieser Höhe ist {@link Names#CUT} aufgeschnitten: der Regler der Karte. */
    private static volatile int cutY = 64;

    public static int cutY() { return cutY; }

    public static void cutY(int y) {
        if (y == cutY) return;
        cutY = y;
        Region.changedSomewhere();
    }

    /** Der Raum um dich und die Höhe, der gefolgt wird: Auf ihr ist jede seiner Säulen unter ihrer eigenen Decke aufgeschnitten. */
    private record Followed(Room.Found room, int y) {}

    private static volatile Followed followed;
    private static volatile long roomRevision;

    public static Room.Found room() {
        Followed now = followed;
        return now == null ? null : now.room;
    }

    public static synchronized void room(Room.Found room, int y) {
        Followed now = followed;
        if (room == null ? now == null : now != null && now.y == y && room.same(now.room)) return;
        followed = room == null ? null : new Followed(room, y);
        roomRevision++;
        Region.changedSomewhere();
    }

    /** Die Höhe, auf der die Ebene {@code y} in dieser Säule aufgeschnitten wird. */
    private static int cutAt(Followed now, int x, int z, int y) {
        return now != null && now.y == y ? now.room.at(x, z, y) : y;
    }

    /** Die ganze Ebene zu einer aufgeschnittenen. */
    static String above(String cut) { return underCut(cut)[0]; }

    /** Unter diesem Namen zählen die Änderungen der Säulen. */
    private static String pillarKey(String dim) { return "saeulen " + dim; }

    void pillarsChanged(String dim, int cx, int cz) {
        track(key(pillarKey(dim), cx >> 5, cz >> 5)).touched(cx << 4, cz << 4);
    }

    /** Unter diesem Namen zählen die Änderungen an den Höhlen, die nur die aufgeschnittene Karte zeigt. */
    private static String caveKey(String dim) { return "hoehlen " + dim; }

    void cavesChanged(String dim, int cx, int cz) {
        track(key(caveKey(dim), cx >> 5, cz >> 5)).touched(cx << 4, cz << 4);
    }

    /** Zählerstand der Säulen unter einer Fläche dieser Ebene, wie {@link #changes}. */
    public long pillarChanges(String layer, int x0, int z0, int x1, int z1) {
        String dim = PillarStore.dimensionOf(layer);
        if (dim == null) return 0;
        long caves = Names.isCut(layer)
                ? changes(caveKey(dim), x0, z0, x1, z1) : 0;
        return changes(pillarKey(dim), x0, z0, x1, z1) + caves;
    }

    /** Die Oberfläche unter dem Schnitt und die gemeinsame Höhlenkarte dazu. */
    private static String[] underCut(String dim) {
        String end = dim.endsWith(SHARED) ? SHARED : "", of = Names.dimensionOf(dim);
        return new String[] {Names.surfaceLayer(of) + end, Names.caveLayer(of) + end};
    }

    private int idOf(Pillars.Kind kind, Map<String, Integer> known) {
        Integer id = known.get(kind.name());
        if (id == null) {
            Pillars.Skin skin = skins == null ? null : skins.of(kind);
            id = skin != null && skin.id() != 0 ? skin.id() : palette.idFor("saeulen/" + kind.name().replace(':', '/'), kind.flags(), kind.color(), "");
            known.put(kind.name(), id);
        }
        return id;
    }

    /**
     * Eine Kachel der aufgeschnittenen Oberwelt. Je Säule das Oberste auf oder unter der Höhe: die Oberfläche, wo sie tiefer liegt, sonst was
     * die Blocksäulen dort kennen (Wand, Zimmerboden, Höhle), sonst der Boden der Höhlenkarte, sonst nichts. Dasselbe rechnet die Webseite
     * ({@code hoehlendatei} in {@code s26map/kacheldaten.js}).
     *
     * <p>Zusammengesetzt wird nur, wonach gefragt wird, in Feldern: Nah herangezoomt ist das ein kleiner Teil der Kachel. Jede Höhe bekommt
     * ihre eigene Kachel: Wer noch auf der alten zeichnet, behält sie, auch wenn der Regler weiterwandert.
     */
    private final class CutTile {
        private static final int SIDE = 64, ACROSS = Region.SIZE / SIDE, WIDE = SIDE + 2;

        /** Woraus sie gerade besteht. */
        private record Source(Region top, long topStamp, Region caves, long cavesStamp, long stamp) {}

        long used;
        final Region out;
        final int y;
        private final String layer;
        private volatile Source source;
        /** Je Feld der Stand, für den es gilt; zugleich seine Sperre. */
        private final long[][] made = new long[ACROSS * ACROSS][1];

        /** {@code before}: dieselbe Kachel auf einer anderen Höhe, oder {@code null}. Die Karte darunter ist dieselbe. */
        CutTile(String layer, int rx, int rz, CutTile before) {
            this.layer = Names.fixed(layer);
            y = Names.cutAt(this.layer);
            source = before == null ? null : before.source;
            out = new Region(rx, rz);
        }

        /** Auf den neuesten Stand; {@code false}: Hier gibt es nichts. */
        synchronized boolean follow() {
            Source old = source;
            long stamp = stamp(layer, out.rx, out.rz, true);
            if (old == null || old.stamp != stamp) {
                String[] under = underCut(layer);
                long topStamp = stamp(under[0], out.rx, out.rz, true), cavesStamp = stamp(under[1], out.rx, out.rz, true);
                // Beim Ziehen des Reglers bleibt sie gleich: nicht jedes Mal neu lesen.
                Region top = old != null && old.top != null && old.topStamp == topStamp ? old.top : viewRegion(under[0], out.rx, out.rz);
                Region caves = !layer.endsWith(SHARED) ? null
                        : old != null && old.caves != null && old.cavesStamp == cavesStamp ? old.caves : viewRegion(under[1], out.rx, out.rz);
                source = old = new Source(top, topStamp, caves, cavesStamp, stamp);
            }
            return old.top != null || old.caves != null;
        }

        /** Sorgt dafür, dass diese Blöcke der Kachel (0 bis 511, einschließlich) dastehen. */
        void need(int x0, int z0, int x1, int z1) {
            PillarStore.View view = null;
            Scratch scratch = null;
            for (int cz = Math.max(0, z0) / SIDE; cz <= Math.min(Region.SIZE - 1, z1) / SIDE; cz++) {
                for (int cx = Math.max(0, x0) / SIDE; cx <= Math.min(Region.SIZE - 1, x1) / SIDE; cx++) {
                    long[] field = made[cz * ACROSS + cx];
                    synchronized (field) {
                        Source from = source; // immer der neueste Stand, nie der eines älteren Auftrags
                        if (field[0] == from.stamp) continue;
                        if (view == null) {
                            view = pillars.view(layer);
                            scratch = new Scratch();
                        }
                        fill(from, cx * SIDE, cz * SIDE, view, scratch);
                        field[0] = from.stamp;
                    }
                }
            }
        }

        /** Ein Feld mit einem Block Rand: Der gehört zu den Ecken der Zimmer. */
        private static final class Scratch {
            final short[][] id = new short[Region.LAYERS][WIDE * WIDE], height = new short[Region.LAYERS][WIDE * WIDE];
            final int[][] tint = new int[Region.LAYERS][WIDE * WIDE];
            /** Fels, in den niemand gesehen hat, und Säulen, deren Oberfläche unter dem Schnitt liegt. */
            final boolean[] unseen = new boolean[WIDE * WIDE], surface = new boolean[WIDE * WIDE];
            final Pillars.Walk walk = new Pillars.Walk();
            final Map<String, Integer> known = new java.util.HashMap<>();
        }

        private void fill(Source from, int x0, int z0, PillarStore.View view, Scratch k) {
            // Auch die Höhe leerer Schichten ist 0: Danach fragt, wer gleichförmige Flächen sucht.
            for (int l = 0; l < Region.LAYERS; l++) {
                java.util.Arrays.fill(k.id[l], (short) 0);
                java.util.Arrays.fill(k.height[l], (short) 0);
                java.util.Arrays.fill(k.tint[l], 0);
            }
            java.util.Arrays.fill(k.unseen, false);
            java.util.Arrays.fill(k.surface, false);
            // Chunk für Chunk: So wechselt die Säulenablage selten.
            for (int bz = Math.max(0, z0 - 1); bz <= Math.min(Region.SIZE - 1, z0 + SIDE); ) {
                int endZ = Math.min(Math.min(Region.SIZE - 1, z0 + SIDE), bz | 15);
                for (int bx = Math.max(0, x0 - 1); bx <= Math.min(Region.SIZE - 1, x0 + SIDE); ) {
                    int endX = Math.min(Math.min(Region.SIZE - 1, x0 + SIDE), bx | 15);
                    for (int z = bz; z <= endZ; z++) for (int x = bx; x <= endX; x++) column(from, x, z, (z - z0 + 1) * WIDE + x - x0 + 1, view, k);
                    bx = endX + 1;
                }
                bz = endZ + 1;
            }
            corners(k, x0, z0, y);
            walls(k, x0, z0);
            for (int l = 0; l < Region.LAYERS; l++) {
                for (int z = 0; z < SIDE; z++) {
                    int at = (z + 1) * WIDE + 1, to = (z0 + z) * Region.SIZE + x0;
                    System.arraycopy(k.height[l], at, out.height[l], to, SIDE);
                    System.arraycopy(k.tint[l], at, out.tint[l], to, SIDE);
                    System.arraycopy(k.id[l], at, out.paletteId[l], to, SIDE);
                }
            }
        }

        private void put(Scratch k, int l, int at, int id, int height, int tint) {
            k.id[l][at] = (short) id;
            k.height[l][at] = (short) height;
            k.tint[l][at] = tint;
        }

        private void column(Source from, int x, int z, int at, PillarStore.View view, Scratch k) {
            Region top = from.top, caves = from.caves;
            int i = z * Region.SIZE + x, floor = Region.LAYERS - 1, ground = floor;
            if (top != null) while (ground >= 0 && top.paletteId[ground][i] == 0) ground--;
            boolean open = top != null && ground >= 0;
            // Unter einer Decke zählen die Säulen auch dort, wo von der Decke selbst nichts bekannt ist.
            if (!open && !layer.startsWith("minecraft_the_nether") && (caves == null || !caves.isKnown(i))) return;
            // Im Raum um dich hat jede Säule ihre eigene Höhe.
            int y = cutAt(followed, x + out.rx * Region.SIZE, z + out.rz * Region.SIZE, this.y);
            if (open && top.height[ground][i] <= y) {
                for (int l = 0; l < Region.LAYERS; l++) {
                    if (top.paletteId[l][i] != 0 && top.height[l][i] <= y) put(k, l, at, top.paletteId[l][i], top.height[l][i], top.tint[l][i]);
                }
                k.surface[at] = true;
                return;
            }
            x += out.rx * Region.SIZE;
            z += out.rz * Region.SIZE;
            Pillars.Walk walk = k.walk;
            Pillars.Cut edge = view.cut(x, z, y, walk);
            if (edge == Pillars.Cut.ROCK) {
                if (view.inside(x, z)) {
                    unknown(k, at);
                    return;
                }
            } else if (edge != null) {
                int through = 0;
                while (walk.next()) {
                    boolean covers = (walk.kind.flags() & 1) != 0;
                    if (!covers && through == floor) continue;
                    put(k, covers ? floor : through++, at, idOf(walk.kind, k.known), walk.top, walk.tint == Pillars.UNTINTED ? 0xFFFFFF : walk.tint);
                    if (covers) return;
                }
            }
            if (caves != null) {
                for (int l = 0; l < Region.LAYERS; l++) {
                    boolean there = caves.paletteId[l][i] != 0 && caves.height[l][i] <= y;
                    put(k, l, at, there ? caves.paletteId[l][i] : 0, there ? caves.height[l][i] : 0, there ? caves.tint[l][i] : 0);
                }
                if (k.id[floor][at] != 0) return;
            }
            if (open) unknown(k, at);
        }

        /** Fels, in den niemand gesehen hat: nichts, wie Unerforschtes. */
        private void unknown(Scratch k, int at) {
            for (int l = 0; l < Region.LAYERS; l++) put(k, l, at, 0, 0, 0);
            k.unseen[at] = true;
        }

        /** Den Eckstein eines Zimmers sieht von innen niemand: Er ist, was die Wände daneben sind. */
        private void corners(Scratch k, int x0, int z0, int y) {
            int l = Region.LAYERS - 1;
            for (int z = 0; z < SIDE; z++) {
                for (int x = 0; x < SIDE; x++) {
                    int i = (z + 1) * WIDE + x + 1;
                    if (!k.unseen[i] || x0 + x == 0 || z0 + z == 0 || x0 + x == Region.SIZE - 1 || z0 + z == Region.SIZE - 1) continue;
                    for (int n = 0; n < 4; n++) {
                        int dx = (n & 1) * 2 - 1, dz = (n >> 1) * WIDE * 2 - WIDE, a = i + dx, b = i + dz, room = i + dx + dz;
                        if (k.unseen[a] || k.unseen[b] || k.unseen[room] || !wall(k, a, y) || !wall(k, b, y) || k.id[l][room] == 0 || k.height[l][room] >= y) continue;
                        k.id[l][i] = k.id[l][a];
                        k.tint[l][i] = k.tint[l][a];
                        k.height[l][i] = (short) y;
                        break;
                    }
                }
            }
        }

        /**
         * Um jeden Höhlenboden steht Fels: eine Reihe davon, so hoch wie ein Raum, als Wand. So liegen die Böden nicht lose im Schwarzen, es
         * entstehen Räume. Gesehen hat diese Wände niemand, darum immer schlichter Stein, in der Tiefe Tiefenschiefer (wie {@code waende} der
         * Webseite in {@code s26map/kacheldaten.js}).
         */
        private void walls(Scratch k, int x0, int z0) {
            int l = Region.LAYERS - 1;
            for (int z = 0; z < SIDE; z++) {
                for (int x = 0; x < SIDE; x++) {
                    int i = (z + 1) * WIDE + x + 1;
                    if (!k.unseen[i] || k.id[l][i] != 0) continue;
                    int y = cutAt(followed, x0 + x + out.rx * Region.SIZE, z0 + z + out.rz * Region.SIZE, this.y), floor = Integer.MIN_VALUE;
                    for (int dz = -WIDE; dz <= WIDE; dz += WIDE) for (int dx = -1; dx <= 1; dx++) floor = Math.max(floor, floor(k, i + dz + dx, y));
                    if (floor == Integer.MIN_VALUE) continue;
                    int top = Math.min(y - 1, floor + WALL);
                    if (top > floor) put(k, l, i, idOf(rock(layer, top), k.known), top, WALL_TINT);
                }
            }
        }

        /** Der höchste Boden unter dem Schnitt, den eine Höhlensäule zeigt; die Oberfläche zählt nicht. */
        private static int floor(Scratch k, int i, int y) {
            int floor = Integer.MIN_VALUE;
            if (!k.unseen[i] && !k.surface[i]) {
                for (int l = 0; l < Region.LAYERS; l++) if (k.id[l][i] != 0 && k.height[l][i] < y) floor = Math.max(floor, k.height[l][i]);
            }
            return floor;
        }

        private static boolean wall(Scratch k, int i, int y) { return k.id[Region.LAYERS - 1][i] != 0 && k.height[Region.LAYERS - 1][i] == y; }
    }

    /** So hoch ist die Wand um einen Höhlenboden; dunkler als die Böden, damit man beides auseinanderhält. */
    private static final int WALL = 4, WALL_TINT = 0x808088;
    private static final Pillars.Kind ROCK = new Pillars.Kind("minecraft:stone", 1, 0x7D7D7D, new byte[0]),
            DEEP_ROCK = new Pillars.Kind("minecraft:deepslate", 1, 0x505053, new byte[0]),
            NETHER_ROCK = new Pillars.Kind("minecraft:netherrack", 1, 0x6F3634, new byte[0]),
            END_ROCK = new Pillars.Kind("minecraft:end_stone", 1, 0xDBDE9E, new byte[0]);

    /** Der schlichte Fels einer Dimension für Wände, die niemand gesehen hat. */
    private static Pillars.Kind rock(String layer, int y) {
        return layer.startsWith("minecraft_the_nether") ? NETHER_ROCK : layer.startsWith("minecraft_the_end") ? END_ROCK : y < 0 ? DEEP_ROCK : ROCK;
    }

    /** So viele aufgeschnittene Kacheln bleiben im Speicher, je mit der Karte darunter bis 18 MB; mit wenig Speicher weniger. */
    private static final int CUT_TILES = Runtime.getRuntime().maxMemory() < 2500L << 20 ? 4 : 6;
    private final Map<String, CutTile> cuts = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CutTile> eldest) { return size() > CUT_TILES; }
    };

    /** A layer with this ending is drawn from the own map with the shared map of the server laid on top. Never written. */
    public static final String SHARED = "+shared";

    /**
     * What stands between {@code shared_} and the layer name: map and world prefix of the shared map that is shown now,
     * with a trailing {@code _}; empty for the map of the own line in its main world (the names it always had).
     * Set by the shared map; another map or world prefix never writes into the same folders.
     */
    public static volatile String sharedTag = "";

    /** The layer in which the shared map of the server is kept, next to your own. */
    public static String sharedLayer(String layer) { return "shared_" + sharedTag + folderName(layer); }

    private static String own(String layer) { return layer.substring(0, layer.length() - SHARED.length()); }

    /** The own tile with the shared map on top ({@link LiveChunks#merge}); the last one kept in {@code view} is refilled. */
    private Region combined(String layer, int rx, int rz, Viewed view) {
        Region mine = readRegion(layer, rx, rz);
        Region shared = readRegion(sharedLayer(layer), rx, rz);
        // Nur die Gemeinschaftskarte hat die Kachel: nichts zusammenzulegen (und nichts zu kopieren). Wie oben: nur lesen.
        if (shared == null) return mine;
        if (mine == null) return shared;
        Region out = LiveChunks.merge(mine, shared, live.tile(layer, rx, rz), view == null ? null : view.merged);
        if (view != null) view.merged = out;
        return out;
    }

    /** Turns a dimension name like {@code minecraft:overworld} into a folder name. Asked many times per frame, so no pattern. */
    public static String folderName(String dimension) {
        StringBuilder out = new StringBuilder(dimension.length());
        for (int i = 0, c; i < dimension.length(); i += Character.charCount(c)) {
            c = dimension.codePointAt(i); // ein Emoji zählt als ein Zeichen
            boolean safe = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '.' || c == '-';
            out.append(safe ? (char) c : '_');
        }
        return out.toString();
    }

    /** All layers that have recorded tiles, on disk or in memory. */
    public List<String> layers() {
        Set<String> result = new java.util.TreeSet<>();
        try (Stream<Path> folders = Files.list(root)) {
            for (Path p : (Iterable<Path>) folders::iterator) {
                String name = p.getFileName().toString();
                if (Files.isDirectory(p) && !name.equals("textures") && !name.equals("images") && !regions(name).isEmpty()) result.add(name);
            }
        } catch (IOException ignored) {
            // Folder not readable: only what is in memory.
        }
        synchronized (this) {
            for (String key : cache.keySet()) result.add(folderName(dimensionOf(key)));
        }
        return new ArrayList<>(result);
    }

    public Path textureFile(String texture) { return root.resolve("textures").resolve(texture + ".png"); }

    private Path tileFile(String dim, int rx, int rz) {
        return root.resolve(folderName(dim)).resolve("r." + rx + "." + rz + ".hrm");
    }

    private static String key(String dim, int rx, int rz) { return dim + "/" + rx + "/" + rz; }

    /**
     * Lädt die Kachel oder erstellt sie bei gesetztem {@code create}; sonst {@code null}, wenn es noch keine gibt.
     * Die Datei selbst wird ohne die Sperre des Zwischenlagers gelesen: Eine langsame Platte darf den Spieltick nie aufhalten,
     * der nur fragt, was schon im Speicher ist. Zwei parallele Lesevorgänge derselben Kachel sind harmlos; wer zuerst im Zwischenlager ist, gewinnt.
     */
    public Region region(String dim, int rx, int rz, boolean create) {
        String k = key(dim, rx, rz);
        synchronized (this) {
            Region r = cache.get(k);
            if (r != null) return r;
        }
        Region r = readForGood(tileFile(dim, rx, rz), rx, rz);
        if (r == null && create) r = new Region(rx, rz);
        if (r == null) return null;
        synchronized (this) {
            Region first = cache.get(k);
            if (first != null) return first;
            r.track = track(k);
            cache.put(k, r);
        }
        evict(k);
        return r;
    }

    private Region.Track track(String key) { return tracks.computeIfAbsent(key, k -> new Region.Track()); }

    /**
     * Liest eine Kachel, in die danach geschrieben wird; {@code null}: Es gibt keine. Nur eine wirklich kaputte Datei wird beiseitegelegt
     * und neu begonnen. Kann sie gerade nur nicht gelesen werden (Virenscanner, Cloud-Abgleich, zu viele offene Dateien), wäre das
     * der Verlust einer guten Karte: dann einige Male neu versuchen und sonst scheitern ({@link UncheckedIOException}).
     */
    private Region readForGood(Path file, int rx, int rz) {
        for (int attempt = 1; ; attempt++) {
            if (!Files.exists(file)) return null;
            try {
                return Waters.add(Region.read(file, rx, rz), palette);
            } catch (Region.Damaged e) {
                setAside(file);
                return null;
            } catch (IOException e) {
                if (attempt >= 4) throw new UncheckedIOException(e);
                try {
                    Thread.sleep(50L * attempt);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                    throw new UncheckedIOException(e);
                }
            }
        }
    }

    /** Eine kaputte Datei bekommt einen freien Namen: Auch eine frühere, vielleicht noch zu rettende bleibt liegen. */
    private static void setAside(Path file) {
        for (int n = 1; n < 100; n++) {
            Path aside = file.resolveSibling(file.getFileName() + ".broken" + (n == 1 ? "" : n));
            if (Files.exists(aside)) continue;
            try {
                Files.move(file, aside);
            } catch (IOException ignored) {
                // Nothing to rescue.
            }
            return;
        }
    }

    /** Die Kachel, falls sie schon im Speicher ist, ohne Dateizugriff. Damit langsame Erstleser aus dem Spielthread herausbleiben. */
    public synchronized Region cachedRegion(String dim, int rx, int rz) {
        return cache.get(key(dim, rx, rz));
    }

    /**
     * Speichert eine von außen gefüllte Kachel und legt sie wieder in den Speicher (sie kann inzwischen verdrängt sein).
     * Das Schreiben dauert eine Zehntelsekunde und geschieht ohne Sperre: der Spiel-Thread fragt in jedem Bild, was im
     * Speicher liegt. Erst schreiben, damit diese Kachel gewinnt, falls inzwischen jemand die alte Datei gelesen hat.
     */
    public void keep(String dim, Region r) throws IOException {
        String k = key(dim, r.rx, r.rz);
        Path file = tileFile(dim, r.rx, r.rz);
        try {
            // Unverändert und noch die Kachel im Speicher: nichts zu schreiben, abgelegte Bilder gelten weiter.
            if (r.dirty() || cachedRegion(dim, r.rx, r.rz) != r || !Files.isRegularFile(file)) r.write(file);
        } finally {
            // Auch wenn das Schreiben scheiterte: die Kachel bleibt als geändert markiert, der nächste Durchgang speichert sie.
            synchronized (this) {
                Region before = cache.put(k, r);
                Region.Track track = track(k);
                r.track = track;
                // War sie verdrängt, kann inzwischen jemand die alte Datei gezeichnet haben.
                if (before != r) track.replaced();
            }
            evict(k);
        }
    }

    /**
     * Reads a tile for drawing only: if it is already in memory, that one is used; otherwise the file is read
     * <b>without the shared lock</b> and not cached. This way a large image never blocks the recording that runs on the game
     * tick. {@code null} if the tile does not exist.
     */
    public Region readRegion(String dim, int rx, int rz) {
        if (Names.isCut(dim)) {
            CutTile tile = new CutTile(dim, rx, rz, null);
            if (!tile.follow()) return null;
            tile.need(0, 0, Region.SIZE - 1, Region.SIZE - 1);
            return tile.out;
        }
        if (dim.endsWith(SHARED)) return combined(own(dim), rx, rz, null);
        Region r;
        synchronized (this) { r = cache.get(key(dim, rx, rz)); }
        if (r != null) return r;
        Path file = tileFile(dim, rx, rz);
        if (!Files.isRegularFile(file)) return null;
        try {
            return Waters.add(Region.read(file, rx, rz), palette);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Wie {@link #readRegion}, aber für die Kartenansicht: gelesene (und für „+shared“ zusammengelegte) Kacheln bleiben in einem
     * kleinen Zwischenlager, das alle Rechenfäden teilen. Sonst liest beim Schieben jeder Faden dieselben Dateien und legt je
     * Kachel 6 MB neu an, was das Spiel in Aufräumpausen treibt. Nur lesen, nie hineinschreiben.
     */
    public Region viewRegion(String dim, int rx, int rz) { return viewRegion(dim, rx, rz, 0, 0, Region.SIZE - 1, Region.SIZE - 1); }

    /** Wie oben, wenn nur diese Blöcke der Kachel gebraucht werden (0 bis 511, einschließlich): Eine aufgeschnittene steht nur dort. */
    public Region viewRegion(String dim, int rx, int rz, int x0, int z0, int x1, int z1) {
        boolean both = dim.endsWith(SHARED);
        if (Names.isCut(dim)) {
            CutTile tile;
            int y = Names.cutAt(dim);
            synchronized (cuts) {
                tile = cuts.compute(viewKey(dim, rx, rz), (k, old) -> old != null && old.y == y ? old : new CutTile(dim, rx, rz, old));
                tile.used = System.currentTimeMillis();
            }
            if (!tile.follow()) return null;
            tile.need(x0, z0, x1, z1);
            return tile.out;
        }
        if (!both) {
            Region held = cachedRegion(dim, rx, rz);
            if (held != null) return held;
        }
        Viewed v;
        synchronized (viewed) {
            v = viewed.computeIfAbsent(viewKey(dim, rx, rz), k -> new Viewed());
            v.used = System.currentTimeMillis();
        }
        synchronized (v) { // zwei Fäden, die dieselbe Kachel wollen, lesen sie nur einmal
            long stamp = stamp(dim, rx, rz, true);
            if (!v.read || v.stamp != stamp) {
                v.region = both ? combined(own(dim), rx, rz, v) : readRegion(dim, rx, rz);
                v.stamp = stamp;
                v.read = v.region != null || !tileFileExists(dim, rx, rz); // ein gescheitertes Lesen nicht behalten
            }
            return v.region;
        }
    }

    /** Eine aufgeschnittene Kachel belegt nur einen Platz, gleich auf welcher Höhe: Der Regler verdrängte sonst alles, woraus sie entsteht. */
    private static String viewKey(String dim, int rx, int rz) {
        String shared = dim.endsWith(SHARED) ? SHARED : "", layer = Names.isCut(dim) ? Names.cutOf(Names.dimensionOf(dim)) + shared : dim;
        return key(shared.isEmpty() ? layer : sharedTag + layer, rx, rz);
    }

    /** Höhen ganzer Kacheln (je 512 KB) für die Beleuchtung über Kachelränder hinweg. */
    private static final int HEIGHT_TILES = 40;
    private final Map<String, Levels> levels = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Levels> eldest) { return size() > HEIGHT_TILES; }
    };
    private static final class Levels {
        long used;
        long stamp;
        short[] heights;
        boolean read;
    }

    /** Die Höhen aller Säulen einer Kachel ({@link Overview#heights}), oder {@code null}, wenn es sie nicht gibt. Nur lesen. */
    public short[] heights(String dim, int rx, int rz) {
        Levels l;
        synchronized (levels) {
            l = levels.computeIfAbsent(viewKey(dim, rx, rz), k -> new Levels());
            l.used = System.currentTimeMillis();
        }
        synchronized (l) {
            long stamp = stamp(dim, rx, rz, true);
            if (!l.read || l.stamp != stamp) {
                Region region = viewRegion(dim, rx, rz);
                l.heights = region == null ? null : Overview.heights(region, palette);
                l.stamp = stamp;
                l.read = true;
            }
            return l.heights;
        }
    }

    /** Wie {@link #fileStamp}, aber zusammen mit den acht Nachbarkacheln: ihre Höhen wirken in die Beleuchtung hinein. */
    public long surroundingStamp(String dim, int rx, int rz) {
        long stamp = fileStamp(dim, rx, rz);
        if (stamp == 0) return 0;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dz != 0) stamp = stamp * 1_000_003 + fileStamp(dim, rx + dx, rz + dz);
            }
        }
        return stamp == 0 ? 1 : stamp;
    }

    /**
     * Kennzeichen des Stands einer Kachel auf der Platte, für abgelegte Bilder; über einen Neustart gleich. {@code 0}: es gibt
     * keine Datei, oder im Speicher liegen Änderungen, die noch nicht geschrieben sind, dann darf kein abgelegtes Bild gelten.
     */
    public long fileStamp(String dim, int rx, int rz) {
        return stamp(dim, rx, rz, false);
    }

    /** {@code memory}: auch Kacheln im Speicher zählen mit (ihr Änderungszähler), sonst nur unveränderte Dateien. */
    private long stamp(String dim, int rx, int rz, boolean memory) {
        if (Names.isCut(dim)) {
            if (!memory) return 0; // hängt an der gewählten Höhe: nichts davon wird abgelegt
            int x = rx * Region.SIZE, z = rz * Region.SIZE;
            long stamp = Names.cutAt(dim) + 100_000 + skinRevision * 1_000_000L + roomRevision * 10_000_000_000L;
            for (String under : underCut(dim)) stamp = stamp * 1_000_003 + stamp(under, rx, rz, true);
            return stamp * 1_000_003 + pillarChanges(dim, x, z, x + Region.SIZE - 1, z + Region.SIZE - 1);
        }
        if (dim.endsWith(SHARED)) {
            long a = stamp(own(dim), rx, rz, memory), b = stamp(sharedLayer(own(dim)), rx, rz, memory);
            if (!memory) {
                if (a == 0 && dirty(own(dim), rx, rz) || b == 0 && dirty(sharedLayer(own(dim)), rx, rz)) return 0;
                if (a == 0 && b == 0) return 0;
            }
            LiveChunks.Tile seen = live.tile(own(dim), rx, rz);
            if (!memory) return seen != null && seen.count > 0 ? 0 : a * 1_000_003 + b + sharedLayer(own(dim)).hashCode();
            return (a * 1_000_003 + b + sharedLayer(own(dim)).hashCode()) * 1_000_003 + (seen == null ? 0 : seen.revision);
        }
        Region held = cachedRegion(dim, rx, rz);
        if (held != null) {
            if (memory) return System.identityHashCode(held) * 1_000_003L + held.version + 1;
            if (held.dirty()) return 0;
        }
        try {
            var file = Files.readAttributes(tileFile(dim, rx, rz), java.nio.file.attribute.BasicFileAttributes.class);
            long stamp = (file.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS) * 31 + file.size()) * 31 + palette.revision() + Hidden.salt() * 7919;
            return stamp == 0 ? 1 : stamp;
        } catch (IOException e) {
            return 0;
        }
    }

    private boolean dirty(String dim, int rx, int rz) {
        Region held = cachedRegion(dim, rx, rz);
        return held != null && held.dirty();
    }

    /** Wo das fertige Bild einer Kachel in einer Vergröberung liegt. */
    public Path imageFile(String dim, int rx, int rz, int lod) {
        return root.resolve("images").resolve(folderName(dim)).resolve("r." + rx + "." + rz + "." + lod + ".img");
    }

    /** Whether there is a file for the tile (it may still be unreadable). Tells a missing tile from a read that failed. */
    public boolean tileFileExists(String dim, int rx, int rz) {
        if (Names.isCut(dim)) return tileFileExists(underCut(dim)[0], rx, rz) || tileFileExists(underCut(dim)[1], rx, rz);
        if (dim.endsWith(SHARED)) return tileFileExists(own(dim), rx, rz) || tileFileExists(sharedLayer(own(dim)), rx, rz);
        return Files.isRegularFile(tileFile(dim, rx, rz));
    }

    /** The change counter of a tile that is already in memory (without loading it); otherwise -1. */
    public synchronized int cachedVersion(String dim, int rx, int rz) {
        if (Names.isCut(dim)) return cachedVersion(underCut(dim)[0], rx, rz);
        if (dim.endsWith(SHARED)) {
            int a = cachedVersion(own(dim), rx, rz), b = cachedVersion(sharedLayer(own(dim)), rx, rz);
            return a < 0 && b < 0 ? -1 : Math.max(a, 0) + Math.max(b, 0);
        }
        Region r = cache.get(key(dim, rx, rz));
        return r == null ? -1 : r.version;
    }

    /**
     * Zählerstand aller Änderungen in einer Fläche (Blöcke, einschließlich), auch über Kachelgrenzen. Er steigt mit jeder Änderung
     * dort und bleibt gleich, wenn Kacheln nur verdrängt und wieder gelesen werden. Nur Speicher, keine Datei.
     */
    public long changes(String dim, int x0, int z0, int x1, int z1) {
        if (Names.isCut(dim)) {
            // Auch neue Blockbilder ändern sie: Bis dahin steht dort ein Platzhalter in der mittleren Farbe ({@link #idOf}).
            return skinRevision + roomRevision + changes(underCut(dim)[0], x0, z0, x1, z1) + changes(underCut(dim)[1], x0, z0, x1, z1) + pillarChanges(dim, x0, z0, x1, z1);
        }
        if (dim.endsWith(SHARED)) return changes(own(dim), x0, z0, x1, z1) + changes(sharedLayer(own(dim)), x0, z0, x1, z1);
        long sum = 0;
        int last = Region.SIZE - 1;
        for (int rz = Math.floorDiv(z0, Region.SIZE); rz <= Math.floorDiv(z1, Region.SIZE); rz++) {
            for (int rx = Math.floorDiv(x0, Region.SIZE); rx <= Math.floorDiv(x1, Region.SIZE); rx++) {
                Region.Track track = tracks.get(key(dim, rx, rz));
                if (track == null) continue;
                int left = rx * Region.SIZE, top = rz * Region.SIZE;
                sum += track.sum(Math.max(0, x0 - left), Math.max(0, z0 - top), Math.min(last, x1 - left), Math.min(last, z1 - top));
            }
        }
        return sum;
    }

    /**
     * Hält das Zwischenlager klein: am längsten unbenutzte Kacheln zuerst, unveränderte vor geänderten. Muss eine geänderte weichen,
     * wird sie ohne die Sperre geschrieben (der Spieltick fragt derweil weiter) und bleibt bis dahin im Speicher. Nie die gerade
     * angeforderte ({@code newest}): Wer sie geholt hat, schreibt gleich hinein, und das wäre sonst verloren.
     */
    private void evict(String newest) {
        for (int round = 0; round < 8; round++) {
            Map.Entry<String, Region> oldest = null;
            synchronized (this) {
                for (var it = cache.entrySet().iterator(); it.hasNext() && cache.size() > maxTiles; ) {
                    var candidate = it.next();
                    if (candidate.getKey().equals(newest) || held.contains(candidate.getValue())) continue;
                    if (!candidate.getValue().dirty()) it.remove();
                    else if (oldest == null) oldest = Map.entry(candidate.getKey(), candidate.getValue());
                }
                if (cache.size() <= maxTiles || oldest == null) return;
            }
            Region r = oldest.getValue();
            try {
                r.save(tileFile(dimensionOf(oldest.getKey()), r.rx, r.rz));
            } catch (IOException e) {
                saveError = e;
                return; // Cannot be saved: keep it in memory (otherwise the data would be lost) and exceed the limit.
            }
        }
    }

    private static String dimensionOf(String key) {
        int b = key.lastIndexOf('/');
        int a = key.lastIndexOf('/', b - 1);
        return key.substring(0, a);
    }

    private volatile IOException saveError;
    /** Kacheln, in die gerade jemand über längere Zeit schreibt (Import): sie werden nicht verdrängt. */
    private final Set<Region> held = new HashSet<>();

    /** Der letzte Speicherfehler seit der letzten Frage, oder {@code null}. */
    public IOException takeSaveError() {
        IOException error = saveError;
        saveError = null;
        return error;
    }

    /** Bis {@link #release} bleibt diese Kachel im Speicher: Sonst läse die Aufnahme eine zweite, und eine ginge verloren. */
    public synchronized void hold(Region region) { held.add(region); }

    public synchronized void release(Region region) { held.remove(region); }

    /** Gibt frei, was seit einer Minute niemand angesehen hat (je Kachel 6 bis 18 MB); beim nächsten Ansehen wird es neu gelesen. */
    public void forgetIdle() { forgetIdle(System.currentTimeMillis() - IDLE_MS); }

    void forgetIdle(long before) {
        synchronized (viewed) { viewed.values().removeIf(v -> v.used < before); }
        synchronized (cuts) { cuts.values().removeIf(c -> c.used < before); }
        synchronized (levels) { levels.values().removeIf(l -> l.used < before); }
    }

    /** Writes all modified tiles. Returns how many were written. */
    public int saveAll() {
        palette.flush();
        pillars.save();
        List<Map.Entry<String, Region>> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(cache.entrySet());
        }
        int written = 0;
        for (var e : snapshot) {
            Region r = e.getValue();
            if (!r.dirty()) continue;
            try {
                r.save(tileFile(dimensionOf(e.getKey()), r.rx, r.rz));
                written++;
            } catch (IOException failed) {
                saveError = failed; // Stays dirty; the next pass tries again.
            }
        }
        return written;
    }

    private static List<int[]> joined(List<int[]> tiles, List<int[]> more) {
        Set<String> have = new HashSet<>();
        for (int[] r : tiles) have.add(r[0] + "/" + r[1]);
        for (int[] r : more) if (have.add(r[0] + "/" + r[1])) tiles.add(r);
        return tiles;
    }

    /** All tiles of a dimension that are on disk or in memory: {rx, rz}. */
    public List<int[]> regions(String dim) {
        if (Names.isCut(dim)) {
            // Auch wo nur die Höhlenkarte etwas weiß.
            List<int[]> both = regions(underCut(dim)[0]);
            return dim.endsWith(SHARED) ? joined(both, regions(sharedLayer(Names.caveLayer(Names.dimensionOf(dim))))) : both;
        }
        if (dim.endsWith(SHARED)) {
            return joined(regions(own(dim)), regions(sharedLayer(own(dim))));
        }
        List<int[]> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Path folder = root.resolve(folderName(dim));
        if (Files.isDirectory(folder)) {
            try (Stream<Path> files = Files.list(folder)) {
                for (Path p : (Iterable<Path>) files::iterator) {
                    Matcher m = TILE_FILE.matcher(p.getFileName().toString());
                    if (m.matches()) {
                        int rx = Integer.parseInt(m.group(1));
                        int rz = Integer.parseInt(m.group(2));
                        if (seen.add(rx + "/" + rz)) result.add(new int[] {rx, rz});
                    }
                }
            } catch (IOException ignored) {
                // Folder not readable: only the tiles in memory.
            }
        }
        synchronized (this) {
            // Nur die Kacheln dieser Ebene: im Speicher liegen die aller Ebenen nebeneinander.
            for (var held : cache.entrySet()) {
                Region r = held.getValue();
                if (folderName(dimensionOf(held.getKey())).equals(folderName(dim)) && seen.add(r.rx + "/" + r.rz)) result.add(new int[] {r.rx, r.rz});
            }
        }
        return result;
    }
}
