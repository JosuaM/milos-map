package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.Hud;
import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.capture.XaeroStatus;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.core.XaeroDimension;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.core.XaeroPick;
import io.github.josuam.milosmap.core.XaeroSteps;
import io.github.josuam.milosmap.share.core.Column;
import io.github.josuam.milosmap.share.core.Outbox;
import io.github.josuam.milosmap.share.core.Part;
import io.github.josuam.milosmap.share.core.Reconciler;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.core.SharedFormat;
import io.github.josuam.milosmap.share.core.Tex;
import io.github.josuam.milosmap.share.core.Web;
import io.github.josuam.milosmap.share.core.Worlds;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingDeque;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

/**
 * „Mit Xaero synchronisieren“: was in Xaeros Weltkarte steht und auf der gemeinsamen Karte noch fehlt, geht dorthin. Was die
 * Grundkarte der Webseite schon hat, bleibt hier; was seither irgendwer mit der Mod gesehen hat, lässt der Kartenserver weg
 * (gemessene Daten gehen vor). Gesendet wird nur, wenn nichts Aktuelles wartet. Oberwelt, Netherdecke und End.
 */
public final class XaeroUpload implements Sender.Bulk {
    private static final String DONE = "xaero-upload-4.txt";
    /** Liegt, solange ein Import noch nicht ganz auf der gemeinsamen Karte ist: dann holt die Mod das beim Verbinden nach. */
    private static final String WANTED = "xaero-upload.offen";
    /** Vom Spieler abgebrochen: nichts holt von selbst nach, bis er ihn wieder startet. Fertige Gegenden bleiben gemerkt. */
    private static final String PAUSED = "xaero-upload.pause";
    /** So viele fertige Chunks liest der Leser höchstens voraus. */
    private static final int AHEAD = 192;

    private static volatile XaeroUpload running;

    private final Sender sender;
    private final MapStore store;
    /** Fertige Chunks, die auf den Sender warten; höchstens {@link #AHEAD}. */
    private final LinkedBlockingDeque<List<Outbox.Item>> chunks = new LinkedBlockingDeque<>();
    /** Je Gegend, wie viele Chunks noch nicht bestätigt sind; bei null wird sie gemerkt. */
    private final Map<String, Integer> open = new ConcurrentHashMap<>();
    private final Map<String, String> marks = new ConcurrentHashMap<>();
    private final Map<String, BlockLooks.Look> looks = new HashMap<>();
    private final BlockLooks blockLooks = new BlockLooks();
    private volatile int sent;
    /** Der Lauf, dessen letzter Schritt das Hochladen ist. */
    private final XaeroSteps steps;
    /** Der Kartenserver hat etwas nicht genommen: Der Auftrag bleibt offen und wird in einer späteren Verbindung wiederholt. */
    private volatile boolean incomplete;

    private XaeroUpload(Sender sender, MapStore store, XaeroSteps steps) {
        this.sender = sender;
        this.store = store;
        this.steps = steps;
    }

    /** Ob der Knopf auch hochlädt. */
    public static boolean possible() {
        return ShareClient.oldMapSender() != null;
    }

    /** Der Sender, mit dem in dieser Verbindung schon nachgeholt wurde: Ein Fehlschlag läuft nicht in Schleife. */
    private static Sender resumed;

    /** Nach dem Import auf dem Spielthread: hochladen, und wenn gerade keine gemeinsame Karte verbunden ist, später. */
    public static void afterImport(MapStore store, Path profiles, XaeroSteps steps) {
        try {
            Files.writeString(store.root().resolve(WANTED), "");
            Files.deleteIfExists(store.root().resolve(PAUSED));
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not note the Xaero upload for later", e);
        }
        if (possible()) start(store, profiles, steps);
        else if (ShareConfig.enabled) Hud.notice(Component.translatable("milos_map.xaero.upload_later"));
    }

    /** Holt nach, was ein Import noch schuldet; vom Spielthread, je Verbindung einmal. */
    public static void resume(MapStore store, Path profiles) {
        Sender sender = ShareClient.oldMapSender();
        if (sender == null || sender == resumed || running != null || ShareClient.currentMapWorld() == null
                || SharedMap.webSources() == null || !Files.exists(store.root().resolve(WANTED)) || paused(store)) return;
        resumed = sender;
        start(store, profiles);
    }

    /** Ob gerade hochgeladen wird. */
    public static boolean running() {
        return running != null;
    }

    /** Ob der Spieler den Upload abgebrochen und noch nicht wieder gestartet hat. */
    public static boolean paused(MapStore store) {
        return store != null && Files.exists(store.root().resolve(PAUSED));
    }

    /** Der Knopf „Abbrechen“, vom Spielthread. */
    public static void cancel(MapStore store) {
        try {
            Files.writeString(store.root().resolve(PAUSED), "");
            Files.writeString(store.root().resolve(WANTED), "");
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not note the cancelled Xaero upload", e);
        }
        XaeroUpload upload = running;
        if (upload != null) upload.finish(Component.translatable("milos_map.xaero.upload_cancelled"));
    }

    /** Hochladen, falls verbunden. */
    public static void start(MapStore store, Path profiles) {
        start(store, profiles, new XaeroSteps(List.of(XaeroSteps.Step.UPLOAD)));
    }

    private static void start(MapStore store, Path profiles, XaeroSteps steps) {
        Sender sender = ShareClient.oldMapSender();
        Worlds.World world = ShareClient.currentMapWorld();
        String[] web = SharedMap.webSources();
        if (sender == null || world == null || web == null || running != null && running.sender == sender) return;
        try {
            Files.deleteIfExists(store.root().resolve(PAUSED));
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not lift the pause of the Xaero upload", e);
        }
        XaeroUpload upload = new XaeroUpload(sender, store, steps);
        running = upload;
        sender.bulk(upload);
        String key = store.root().getFileName().toString(), chosen = Settings.xaeroMap;
        String mapName = ShareClient.mapHere() == null ? "" : ShareClient.mapHere().map();
        Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("milosmap-xaero-up").start(() -> {
            try {
                upload.read(world, web[0], web[2], mapName, key, profiles, chosen);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception | OutOfMemoryError e) {
                MilosMapClient.LOG.warn("Xaero upload failed", e);
                upload.finish(Component.translatable("milos_map.xaero.failed", String.valueOf(e.getMessage())));
            }
        });
    }

    /** Was von einer Dimension noch zu lesen ist. */
    private record Todo(XaeroDimension dim, Map<String, List<Path>> regions, XaeroPick pick) {}

    private void read(Worlds.World world, String basis, String prefix, String mapName, String worldKey, Path profiles, String chosen)
            throws IOException, InterruptedException {
        steps.begin(XaeroSteps.Step.UPLOAD, System.currentTimeMillis());
        progress();
        Map<String, Integer> tints = XaeroImport.tintColors(store);
        List<Todo> todo = new ArrayList<>();
        int number = 0;
        Path doneFile = store.root().resolve(DONE);
        Set<String> done = new HashSet<>(Files.isRegularFile(doneFile) ? Files.readAllLines(doneFile, StandardCharsets.UTF_8) : List.of());
        for (XaeroDimension dim : XaeroDimension.values()) {
            if (!alive()) return;
            Map<String, List<Path>> regions = XaeroImport.regionFiles(store, dim, worldKey, profiles, chosen);
            String dimension = prefix.isEmpty() ? dim.server : prefix + "_" + dim.server;
            regions.entrySet().removeIf(region -> done.contains(mark(mapName, dimension, region)));
            if (regions.isEmpty()) continue;
            todo.add(new Todo(dim, regions, XaeroImport.pick(store, dim, worldKey, profiles, chosen, null)));
            total += regions.size();
        }
        try (HttpClient http = Edition.client().connectTimeout(Duration.ofSeconds(15)).build()) {
            byte[] list = get(http, basis + "/index.js");
            if (list == null) throw new IOException("Die Grundkarte ist nicht erreichbar.");
            String text = new String(list, StandardCharsets.UTF_8);
            JsonObject dims = JsonParser.parseString(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)).getAsJsonObject().getAsJsonObject("dims");
            for (Todo part : todo) {
                XaeroDimension dim = part.dim;
                String dimension = prefix.isEmpty() ? dim.server : prefix + "_" + dim.server;
                JsonObject base = dims.has(dimension) ? dims.getAsJsonObject(dimension).getAsJsonObject("t") : new JsonObject();
                for (var region : part.regions.entrySet()) {
                    if (!alive()) return;
                    read = number++;
                    progress();
                    // Eine Region gibt es in jeder Dimension einmal: Gemerkt und gezählt wird sie mit ihrer.
                    String id = dim.server + "/" + region.getKey(), mark = mark(mapName, dimension, region);
                    int split = region.getKey().indexOf('_');
                    int rx = Integer.parseInt(region.getKey().substring(0, split)), rz = Integer.parseInt(region.getKey().substring(split + 1));
                    // Was die Grundkarte schon hat, ist gemessen und bleibt.
                    SharedFormat.Tile[] under = new SharedFormat.Tile[4];
                    for (int i = 0; i < 4; i++) {
                        int tx = rx * 2 + (i & 1), tz = rz * 2 + (i >> 1);
                        JsonElement version = base.get(tx + "_" + tz);
                        if (version == null) continue;
                        byte[] file = get(http, basis + "/" + dimension + "/" + tx + "_" + tz + ".bin?v=" + version.getAsString().replaceAll("[^A-Za-z0-9]", ""));
                        if (file == null || (under[i] = SharedFormat.base(file)) == null) throw new IOException("Die Grundkarte ist nicht erreichbar.");
                    }
                    Map<Long, XaeroImport.Column[]> found = XaeroImport.chunks(dim, region.getValue(), rx, rz, part.pick);
                    // Auch weg, was die gemeinsame Karte längst hat: die Mod lädt ihre Kacheln dauernd herunter, sie liegen
                    // schon hier. Nur was wirklich fehlt, wird noch einmal gesendet.
                    Region shared = store.readRegion(MapStore.sharedLayer(dim.layer), rx, rz);
                    found.keySet().removeIf(key -> covered(under, rx, rz, (int) (key >> 32), key.intValue())
                            || shared != null && sharedChunk(shared, (int) (key >> 32), key.intValue()));
                    learn(found, dim.ground);
                    List<List<Outbox.Item>> ready = items(world, dim, found, tints);
                    if (ready.isEmpty()) {
                        remember(mark);
                        continue;
                    }
                    open.put(id, ready.size());
                    marks.put(id, mark);
                    for (List<Outbox.Item> items : ready) {
                        while (chunks.size() > AHEAD) {
                            if (!alive()) return;
                            Thread.sleep(200);
                        }
                        chunks.add(items);
                    }
                }
            }
        }
        read = number;
        progress();
        while (!open.isEmpty()) {
            if (!alive()) return;
            Thread.sleep(500);
        }
        if (!alive()) return;
        try {
            if (!incomplete) Files.deleteIfExists(store.root().resolve(WANTED));
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not clear the pending Xaero upload", e);
        }
        finish(Component.translatable("milos_map.xaero.uploaded", sent));
    }

    private int total;
    private volatile int read;

    /** Schon früher hochgeladene Gegenden kosten beim Fortsetzen keine Zeit mehr. */
    private static String mark(String map, String dimension, Map.Entry<String, List<Path>> region) {
        return map + "\t" + dimension + "\t" + region.getKey() + "\t" + XaeroImport.newest(region.getValue());
    }

    /** Erst bestätigte Gegenden zählen, auch solange der Sender nach dem Einlesen noch beschäftigt ist. */
    private synchronized void progress() {
        if (running != this) return;
        steps.progress(Math.max(0, read - open.size()), total);
        MilosMapClient.renderProgress = steps.done();
        show(XaeroStatus.line(steps));
    }

    /** Aus den Spalten einer Gegend, was zum Kartenserver geht, Chunk für Chunk. */
    private List<List<Outbox.Item>> items(Worlds.World world, XaeroDimension dim, Map<Long, XaeroImport.Column[]> found, Map<String, Integer> tints) {
        List<List<Outbox.Item>> ready = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (var chunk : found.entrySet()) {
            int cx = (int) (chunk.getKey() >> 32), cz = chunk.getKey().intValue();
            String[] biomes = XaeroImport.biomesOf(chunk.getValue());
            if (biomes != null) Biomes.recordMissing(dim.server, cx, cz, biomes);
            List<Outbox.Item> items = new ArrayList<>(256);
            for (int i = 0; i < 256; i++) {
                XaeroImport.Column saved = chunk.getValue()[i];
                if (saved == null) continue;
                int x = cx << 4 | i >> 4, z = cz << 4 | i & 15;
                Worlds.Area area = world.areaAt(dim.server, x, z);
                // In einem Höhlen-Ausschnitt zeigt die Karte nicht die Oberfläche, die Xaero kennt.
                if (area != null && area.sliced()) continue;
                Column column = column(saved, dim.ground, tints);
                Tex[] textures = column.textures();
                if (textures[0] != null || textures[1] != null || textures[2] != null) items.add(new Outbox.Item(dim.server, x, z, column, now, true));
            }
            if (!items.isEmpty()) ready.add(items);
        }
        return ready;
    }

    /** Die Blocknamen, die Xaero nennt und noch niemand nachgesehen hat: das geht nur auf dem Spielthread. */
    private void learn(Map<Long, XaeroImport.Column[]> found, String ground) {
        Set<String> unknown = new HashSet<>();
        unknown.add(ground);
        for (XaeroImport.Column[] columns : found.values()) {
            for (XaeroImport.Column c : columns) {
                if (c == null) continue;
                if (c.block() != null) unknown.add(c.block());
                unknown.addAll(c.overlays());
            }
        }
        unknown.removeAll(looks.keySet());
        if (unknown.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        Map<String, BlockLooks.Look> learned = mc.submit(() -> {
            Map<String, BlockLooks.Look> result = new HashMap<>();
            for (String name : unknown) {
                try {
                    BlockState state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, name, false).blockState();
                    result.put(name, blockLooks.of(mc, state));
                } catch (Exception e) {
                    result.put(name, null); // ein Block, den dieses Spiel nicht (mehr) kennt
                }
            }
            return result;
        }).join();
        looks.putAll(learned);
    }

    /** Wie {@link ChangeWatcher#read}: oben das Durchsichtige (höchstens zwei), darunter der erste Block, der alles verdeckt. */
    private Column column(XaeroImport.Column saved, String grass, Map<String, Integer> tints) {
        Column column = Column.empty();
        int see = 0;
        for (String overlay : saved.overlays()) {
            BlockLooks.Look look = looks.get(overlay);
            if (look == null || look.opaque() || see >= Column.LAYERS - 1 || see > 0 && column.textures()[see - 1] == look.texture()) continue;
            put(column, see, look, overlay, saved.top() - see, saved.biome(), tints);
            see++;
        }
        BlockLooks.Look look = saved.block() == null ? null : looks.get(saved.block());
        if (look == null) return column;
        if (look.opaque()) {
            put(column, Column.LAYERS - 1, look, saved.block(), saved.height(), saved.biome(), tints);
            return column;
        }
        if (see < Column.LAYERS - 1) put(column, see, look, saved.block(), saved.height(), saved.biome(), tints);
        // Unter Blume, Glas und dergleichen hat Xaero nichts gespeichert: dort liegt der Boden der Dimension (Wiese, Netherrack, Endstein).
        BlockLooks.Look ground = looks.get(grass);
        if (ground != null) put(column, Column.LAYERS - 1, ground, grass, saved.height() - 1, saved.biome(), tints);
        return column;
    }

    private static void put(Column column, int layer, BlockLooks.Look look, String state, int height, String biome, Map<String, Integer> tints) {
        column.textures()[layer] = look.texture();
        column.heights()[layer] = (short) height;
        int colour = 0xFFFFFF;
        if (look.tint() != null) {
            int bracket = state.indexOf('[');
            String block = bracket < 0 ? state : state.substring(0, bracket);
            colour = tints.getOrDefault(block + " " + biome, tints.getOrDefault(block + " minecraft:plains", 0xFFFFFF));
        }
        column.colors()[layer] = colour;
    }

    private static boolean covered(SharedFormat.Tile[] under, int rx, int rz, int cx, int cz) {
        int x = (cx << 4) - rx * 512, z = (cz << 4) - rz * 512;
        SharedFormat.Tile tile = under[(x >= SharedFormat.SIDE ? 1 : 0) + (z >= SharedFormat.SIDE ? 2 : 0)];
        if (tile == null) return false;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int at = (z % SharedFormat.SIDE + dz) * SharedFormat.SIDE + x % SharedFormat.SIDE + dx;
                for (int layer = 0; layer < Column.LAYERS; layer++) if (tile.id()[layer * SharedFormat.CELLS + at] != 0) return true;
            }
        }
        return false;
    }

    /** Ob in der schon geladenen gemeinsamen Karte in diesem Chunk irgendeine Spalte bekannt ist. */
    private static boolean sharedChunk(Region shared, int cx, int cz) {
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                if (shared.isKnown(Region.index(cx * 16 + dx, cz * 16 + dz))) return true;
            }
        }
        return false;
    }

    private static byte[] get(HttpClient http, String address) throws IOException, InterruptedException {
        HttpResponse<byte[]> response = Web.get(http, HttpRequest.newBuilder(URI.create(address)).build(), 16 << 20, 60);
        return response.statusCode() == 200 ? response.body() : null;
    }

    /**
     * Endet, wenn die Verbindung eine andere ist (Server verlassen, Welt gewechselt): dann gehört nichts mehr dorthin. Reißt sie nur
     * kurz ab, wartet der Upload, bis der Sender wieder da ist.
     */
    private boolean alive() {
        if (running != this) return false;
        if (ShareClient.current(sender)) return true;
        // Nur eine Unterbrechung steht auch im Chat; alles andere oben links.
        Component stopped = Component.translatable("milos_map.xaero.upload_stopped");
        MilosMapClient.chat(Component.translatable("milos_map.msg.prefixed", stopped));
        finish(stopped);
        return false;
    }

    private void finish(Component line) {
        if (running != this) return;
        running = null;
        sender.bulk(null);
        chunks.clear();
        show(line);
    }

    private static void show(Component line) {
        MilosMapClient.renderStatus = line;
    }

    private synchronized void remember(String mark) {
        try {
            Files.writeString(store.root().resolve(DONE), mark + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            MilosMapClient.LOG.warn("Could not note the uploaded Xaero region", e);
        }
    }

    // ----- Der Sender holt sich die Teile (sein Thread) ------------------------------------------------------------------

    @Override
    public List<Outbox.Item> next(Map<String, Integer> known) {
        List<Outbox.Item> part = new ArrayList<>(4000);
        for (List<Outbox.Item> chunk; (chunk = chunks.peek()) != null;) {
            int before = part.size();
            part.addAll(chunk);
            if (Part.fits(part, known) < part.size()) {
                // Nur ganze Chunks: der Rest käme beim Kartenserver zu spät.
                if (before == 0) part.subList(Part.fits(part, known), part.size()).clear();
                else {
                    part.subList(before, part.size()).clear();
                    break;
                }
            }
            chunks.poll();
        }
        return part;
    }

    @Override
    public void done(List<Outbox.Item> items) {
        chunksPerRegion(items).forEach((region, confirmed) -> {
            sent += confirmed.size();
            settle(region, confirmed.size());
        });
    }

    @Override
    public void refused(List<Outbox.Item> items) {
        incomplete = true;
        chunksPerRegion(items).forEach((region, lost) -> {
            marks.remove(region); // nicht als hochgeladen merken
            settle(region, lost.size());
        });
    }

    private static Map<String, Set<Long>> chunksPerRegion(List<Outbox.Item> items) {
        Map<String, Set<Long>> perRegion = new HashMap<>();
        for (Outbox.Item item : items) {
            perRegion.computeIfAbsent(item.dimension() + "/" + (item.x() >> 9) + "_" + (item.z() >> 9), k -> new HashSet<>())
                    .add((long) (item.x() >> 4) << 32 | (item.z() >> 4) & 0xFFFFFFFFL);
        }
        return perRegion;
    }

    private void settle(String region, int answered) {
        if (open.computeIfPresent(region, (k, left) -> left - answered > 0 ? left - answered : null) == null) {
            String mark = marks.remove(region);
            if (mark != null) remember(mark);
            progress();
        }
    }

    @Override
    public void back(List<Outbox.Item> items) {
        // Chunk für Chunk: Nach einem Abriss passt womöglich weniger in einen Teil als vorher.
        Map<Long, List<Outbox.Item>> perChunk = new LinkedHashMap<>();
        for (Outbox.Item item : items) perChunk.computeIfAbsent(Reconciler.key(item.x() >> 4, item.z() >> 4), k -> new ArrayList<>()).add(item);
        perChunk.values().forEach(chunks::addFirst);
    }
}
