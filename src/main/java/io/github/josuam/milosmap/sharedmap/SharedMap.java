package io.github.josuam.milosmap.sharedmap;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapimage.MapTextures;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Tracks;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Caves;
import io.github.josuam.milosmap.share.core.Line;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.chat.Component;

/**
 * The shared map of the server in the game: the same data the website of the map shows. It is fetched only while the map is
 * open (the base tiles and the built-in tiles like pages of a website, and one open line for what changes meanwhile), kept on
 * disk, and written into the map folder as layers of their own, which lie on top of what you recorded yourself.
 *
 * <p>Diese Klasse ist, was das Spiel davon sieht. Die Arbeit läuft auf einem eigenen Faden in einer {@link SharedSession} je
 * Karte und Welt: {@link SharedLine} (offene Leitung), {@link SharedDownloads} (Herunterladen und Zwischenspeicher),
 * {@link SharedAssets} (Liste und Atlanten der Webseite), {@link SharedPalette} (Blocknummern), {@link SharedTiles} (Kachelbau).
 */
public final class SharedMap {
    /**
     * Requests one player sends to the map server per day, at most. It runs on a free plan with a daily limit for everyone
     * together, so it is better to show what is already there than to use it up. The files of the website (base map, pictures
     * of the blocks) do not count: they are ordinary web files.
     */
    static final int DAILY_REQUESTS = 1500;
    /** With more map tiles than this in view, nothing new is fetched: only what is there is shown. */
    static final int MOST_TILES_IN_VIEW = 192;
    /** Weiter draußen zeigt die Karte die Übersichtsbilder der Webseite: so viele Kartenstücke davon höchstens. */
    public static final int MOST_OVERVIEWS_IN_VIEW = 700;
    /** How many map tiles were filled so far: the map screen looks for new ones when this grows. */
    public static volatile int builds;

    /** A player of the map, where they are and whether their client reports them as afk. */
    public record Player(String name, String dimension, double x, double z, boolean afk) {}

    static final Tracks TRACKS = new Tracks();
    /** Der Kartenserver hat ein „alter“ mitgeschickt: Er ist neu genug, um Positionen mit Nachkommastellen zu nehmen. */
    static volatile boolean exactPlaces;

    /** Ob die eigene Position mit Nachkommastellen gemeldet werden darf; ältere Kartenserver trennen dafür die Leitung. */
    public static boolean exactPlaces() { return exactPlaces; }

    /** Wo dieser Spieler jetzt zu zeichnen ist: zwischen den Meldungen gerechnet. */
    public static Tracks.Point position(Player player) {
        Tracks.Point point = TRACKS.at(player.name(), System.currentTimeMillis());
        return point != null ? point : new Tracks.Point(player.x(), player.z());
    }

    /** Was zuletzt angesehen wurde. */
    record View(String layer, int fromX, int toX, int fromZ, int toZ, boolean open, long at) {}

    static volatile SharedSession session;
    private static ScheduledExecutorService worker;
    /** What could not be fetched or is missing, for the map screen; {@code null} if all is well. */
    public static volatile String problem;
    /** Die Zeile des laufenden Setups oben links, sonst {@code null}. */
    static volatile Component setup;

    public static Component setupLine() {
        return session == null ? null : setup;
    }

    /** Ob noch nie eine gemeinsame Karte ganz geladen wurde: Dann heißen die ersten Schritte „Setup“. */
    public static boolean neverSetUp() {
        Path cache = MilosMapClient.dataRoot().resolve("shared-cache");
        try (var found = Files.find(cache, 2, (file, a) -> file.getFileName().toString().endsWith(".done"))) {
            return found.findAny().isEmpty();
        } catch (IOException e) {
            return true;
        }
    }

    private SharedMap() {}

    // ----- The heights of the cave map -------------------------------------------------------------------------------------

    /** Not a dimension of the map server: the cave map, put together from its bands. */
    static final String CAVES = "overworld_h";
    /** A floor this far above the feet still counts: steps and slopes around you. */
    public static final int ABOVE_FEET = 3;
    /** The picked height (map screen). */
    private static volatile int caveY = 40;

    public static int caveY() {
        return caveY;
    }

    public static void caveY(int y) {
        caveY = Math.max(Caves.LOWEST, Math.min(Caves.HIGHEST, y));
    }

    // ----- What the game asks ----------------------------------------------------------------------------------------------

    /** The server dimension that belongs on top of a layer, or {@code null} (a height under the nether ceiling has none). */
    static String dimensionFor(String layer) {
        if (Names.isCut(layer)) return Names.dimensionLabel(layer);
        if (layer.equals("minecraft_overworld")) return "overworld";
        if (Names.isCave(layer)) return CAVES;
        if (layer.equals("minecraft_the_nether_roof")) return "nether";
        if (layer.equals("minecraft_the_end")) return "end";
        return null;
    }

    /** The dimension name of a layer of the shown map, with the world prefix during a session; plain as a fallback without one. */
    public static String serverDimension(String layer) {
        SharedSession s = session;
        // Ohne Verbindung gibt es auch keine Spielerliste. Die einfache Dimension trotzdem zu kennen,
        // hält die Anzeigelogik einfach und erlaubt dem Spieltest eine eingespeiste Liste.
        return s == null ? dimensionFor(layer) : s.serverDim(layer);
    }

    /** Die Dimension, in der die Spieler stehen, deren Orte zu dieser Ebene gehören: auch unter der Netherdecke. */
    public static String positionDimension(String layer) {
        String dimension = Names.dimensionOf(layer);
        return serverDimension(dimension.equals("minecraft_the_nether") ? "minecraft_the_nether_roof" : dimension);
    }

    /** The layer the map screen draws and exports: with the shared map on top, if there is one for this world. */
    public static String shown(String layer) {
        return session != null && dimensionFor(layer) != null ? layer + MapStore.SHARED : layer;
    }

    /** Ob gerade eine Verbindung zum gemeinsamen Kartenserver besteht. */
    public static boolean active() {
        return session != null;
    }

    public static int builds() {
        return builds;
    }

    /**
     * The overview image of the website for a map tile of 512 blocks of the shared map ({@code layer} may end in
     * {@link MapStore#SHARED}), or {@code null} while it is not there yet. For the map screen; may be called from any thread.
     */
    public static Path overview(String layer, int rx, int rz) {
        SharedSession s = session;
        if (s == null) return overviewForTest;
        String own = layer.endsWith(MapStore.SHARED) ? layer.substring(0, layer.length() - MapStore.SHARED.length()) : layer;
        String dimension = s.serverDim(own);
        // Die Übersichtsbilder zeigen die ganze Oberfläche, nicht den Schnitt.
        return dimension == null || Names.isCut(own) ? null : s.downloads.overview(dimension + "/" + rx + "_" + rz);
    }

    /** Nur für den Spieltest: ein Übersichtsbild ohne Verbindung zum Kartenserver. */
    private static volatile Path overviewForTest;

    public static List<Player> players() {
        SharedSession s = session;
        if (s != null) return s.line.players;
        List<Player> test = playersForTest;
        return test == null ? List.of() : test;
    }

    private static volatile List<Player> playersForTest;

    /** Nur für den Spieltest: eine fremde Leitung kann so nicht verändert werden. */
    public static void playersForTest(List<Player> players) {
        if ("true".equals(System.getProperty("milosmap.test"))) playersForTest = List.copyOf(players);
    }

    /** A translation key, or {@code null}. */
    public static String problem() {
        return session == null ? null : problem;
    }

    public static boolean live() {
        SharedSession s = session;
        return s != null && s.line.greeted;
    }

    /**
     * What is looked at, in tiles of 512 blocks. Only this is fetched. {@code open}: von der offenen Karte, sonst nur rund um dich.
     */
    public static void look(String layer, int fromX, int toX, int fromZ, int toZ, boolean open) {
        SharedSession s = session;
        if (s != null) s.view = new View(layer, fromX, toX, fromZ, toZ, open, System.currentTimeMillis());
    }

    /**
     * Once per tick on the game thread. {@code line}: the line of the map, {@code null} if the shared map does not belong
     * here (no line, another server, the map switched off); {@code about}: what the server said about itself.
     */
    public static void tick(MapStore store, Line line, String about) {
        String[] sources = line == null || store == null ? null : SharedSources.of(about);
        SharedSession s = session;
        if (sources == null) {
            if (s != null) { session = null; showTag(""); submit(s::end); }
            return;
        }
        if (s == null || s.store != store || !s.map.equals(line) || !s.basis.equals(sources[0]) || !s.blockList.equals(sources[1]) || !s.prefix.equals(sources[2])) {
            if (s != null) submit(s::end);
            problem = null;
            setup = null;
            session = new SharedSession(store, line, sources[0], sources[1], sources[2]);
            showTag(tag(line, sources[2]));
            worker();
        }
    }

    /** Eine andere Karte oder Welt liegt in anderen Ordnern: Die Bilder der vorigen dürfen nicht stehen bleiben. */
    private static void showTag(String tag) {
        if (tag.equals(MapStore.sharedTag)) return;
        MapStore.sharedTag = tag;
        MapTextures.discardAll();
    }

    /**
     * What stands before the layer names of the shared map in the map folder: nothing for the map of the own line in its
     * main world (the names it always had), otherwise map and world prefix, so two maps or two worlds never share a tile.
     */
    private static String tag(Line line, String prefix) {
        Line own = Line.parse(ShareConfig.line);
        boolean standard = own != null && own.map().equals(line.map()) && prefix.isEmpty();
        return standard ? "" : MapStore.folderName(line.map()) + "_" + MapStore.folderName(prefix) + "_";
    }

    /** The base map of the website and the world prefix of the map shown here: {@code {basis, blocks, prefix}} or {@code null}. */
    public static String[] webSources() {
        return SharedSources.of(ShareClient.mapAbout());
    }

    /** Ohne Spiel prüfbar (Teil von {@code ./gradlew selfTest}). */
    public static void selfTest() {
        if (!SharedSources.plainName("") || !SharedSources.plainName("wabcdef") || !SharedSources.plainName("event-2.0_x")
                || SharedSources.plainName("../x") || SharedSources.plainName("a\\b")
                || Path.of("cache").resolve("atlas-" + MapStore.folderName("/../../x") + ".png").normalize().getNameCount() != 2) {
            throw new IllegalStateException("Shared map: names of the map server");
        }
    }

    // ----- The worker ------------------------------------------------------------------------------------------------------

    private static synchronized ScheduledExecutorService worker() {
        if (worker == null) {
            worker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "milosmap-shared");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY + 1);
                return t;
            });
            worker.scheduleWithFixedDelay(() -> {
                SharedSession s = session;
                if (s != null) s.safely(s::step);
            }, 100, 50, TimeUnit.MILLISECONDS);
        }
        return worker;
    }

    /** Auf dem Arbeitsfaden ausführen. */
    static void submit(Runnable task) {
        worker().execute(task);
    }
}
