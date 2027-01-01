package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.core.MapPiece;
import io.github.josuam.milosmap.Messung;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.sharedmap.OverviewImages;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.Light;
import io.github.josuam.milosmap.core.MapStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/**
 * The images of the map: one texture per map tile (one pixel per block, or coarser when zoomed out) and, zoomed in, small
 * pieces with the real block textures. Computed in the background on several threads at once, uploaded on the game thread
 * in small portions so neither opening the map nor the game itself ever stutters. Together they hold at most
 * {@link #MAX_PIXELS} pixels.
 *
 * <p>Hier liegt, was gehalten wird (Einträge, Speichergrenze, Sichtbarkeit, Hochladen). Gezeichnet wird in
 * {@link TileImages}, {@link PieceImages} und {@link OverviewImages}, auf den Fäden aus {@link ImageThreads}.
 */
public final class MapTextures {
    private static final long MAX_PIXELS = 32L << 20;
    /** Bei offener Karte mehr: die scharfen Kacheln weit herausgezoomt sollen beim Hin und Her da bleiben. */
    private static final long MAX_PIXELS_OPEN = 48L << 20;
    /** Side of a detailed piece in blocks from 8 pixels per block on; see {@link #pieceBlocks}. */
    static final int PIECE = 32;

    /** Blocks of one detailed piece for this texture resolution (powers of two, so pieces always lie inside one map tile). */
    public static int pieceBlocks(int px) {
        if (px >= 128) return 8;
        if (px >= 64) return 16;
        if (px >= 8) return PIECE;
        // Weit herausgezoomt: größere Stücke. Sonst liegen hunderte winzige Texturen im Bild, jede mit eigenem Zeichenaufruf.
        return px >= 4 ? 2 * PIECE : 4 * PIECE;
    }
    /** Ein Bild, das nur wegen neuer Blöcke veraltet ist, wird höchstens so oft neu gezeichnet (Felder, Wasser, Live-Änderungen). */
    static final long REDRAW_PAUSE = 1_500_000_000L;
    /** Dasselbe für ein Bild, das unter scharfen Stücken liegt oder nur vorgewärmt wird. Es ganz neu zu rechnen ist beim Fliegen der größte Posten der Bildfäden. */
    static final long COVERED_PAUSE = 6_000_000_000L;
    /** Side of an overview image in pixels (the website's picture has 1024; it is shown far out only). */
    public static final int OVERVIEW = 256;

    /** {@code px} 0: a whole map tile; otherwise the piece {@code rx, rz} with {@code px} pixels per block, {@code raised} mit Netz. */
    public record Key(String dimension, int rx, int rz, int lod, int px, boolean raised) {
        public Key(String dimension, int rx, int rz, int lod, int px) { this(dimension, rx, rz, lod, px, false); }
    }

    /** A texture that can be drawn: its id and its real side length in pixels (for the texture coordinates). */
    public record Tex(Identifier id, int size) {}

    public static final class Entry {
        public Identifier id;
        public GpuImage texture;
        /** Zählerstand ({@link #changes}), für den das Bild gezeichnet ist; -1: ein altes Bild, das nur bis zum neuen dasteht. */
        long state = -1;
        /** Bei diesem Stand aller Änderungen war das Bild noch aktuell. */
        long checked = -1;
        public boolean loading;
        /** Liegt noch beim Vorwärm-Faden in der Warteschlange; wird es vorher gebraucht, übernehmen die Rechenfäden. */
        volatile boolean queued;
        /** Stück, das vorab gezeichnet wurde, vielleicht bevor alle Blöcke da waren: beim ersten Ansehen einmal auffrischen. */
        boolean early;
        boolean empty;
        /** Gestrichen oder verworfen: bei der nächsten Anforderung sofort neu zeichnen. */
        boolean stale;
        /** Wann das Zeichnen zuletzt begann. */
        long computedAt;
        /** Wie lange das letzte Zeichnen gerechnet hat, und ob das laufende Neues zeigt, das nicht warten soll ({@link Fresh}). */
        volatile long took;
        boolean fresh;
        public int size;
        /** Statt eines Bildes, bei räumlichen Stücken. */
        ReliefPainter.Piece piece;
        /** Einem Block fehlte noch das Bild: der Stand von {@link PillarLooks#revision}, sonst -1. */
        int unsure = -1;
        /** Womit das Bild gezeichnet ist: {@link Settings#look}. */
        int look;
        /** Und auf welcher Höhe, bei einem aufgeschnittenen; sonst 0. */
        int cut;
        /** Reads that failed although the file is there (a file in the moment of being replaced); after a few the tile counts as empty. */
        public int failedReads;
        /** The file an overview image was made of (the website's version changes give a new path). */
        public Path source;
        /** A failed read is not tried again before this time (a missing picture plugin would spam the log otherwise). */
        public volatile long retryAt;
        public long lastUsed;
        /** When this entry was asked for and the computing started (for the measure of how long a visible piece takes). */
        public long requestedAt;

        /** Ob es etwas zu zeigen gibt. */
        boolean there() { return id != null || piece != null; }

        long pixels() { return piece != null ? piece.pixels : (long) size * size; }
    }

    /** Ein fertiges räumliches Stück auf dem Weg zur Grafikkarte; sein Speicher muss auch frei werden, wenn es verworfen wird. */
    record Delivery(ReliefPainter.Packed packed, Runnable work) implements Runnable {
        @Override
        public void run() {
            try {
                work.run();
            } finally {
                packed.close();
            }
        }
    }

    private static void drop(ConcurrentLinkedQueue<Runnable> uploads) {
        for (Runnable waiting; (waiting = uploads.poll()) != null; ) if (waiting instanceof Delivery d) d.packed.close();
    }

    public static final Map<Key, Entry> ENTRIES = new HashMap<>();
    /** Uploads waiting for the game thread: what is looked at right now first, the warmed tiles behind it. */
    public static final ConcurrentLinkedQueue<Runnable> UPLOADS = new ConcurrentLinkedQueue<>(), UPLOADS_WARM = new ConcurrentLinkedQueue<>();
    public static long clock;
    /** Value of {@link #clock} at the start of the frame being drawn and of the one before; what was used since is never thrown out. */
    private static long thisFrame, previousFrame;
    /** Ob gerade Kartenbilder gezeichnet werden; ohne sie sind nur die zuletzt genutzten wenigen geschützt. */
    private static boolean viewOpen;
    /** Zählerstand, ab dem Genutztes zur Minimap gehört; ohne Minimap ohne Wirkung. */
    private static long miniShown = Long.MAX_VALUE;
    /** Bei geschlossener Karte werden so viele zuletzt genutzte Texturen nie verworfen (die Kacheln ringsum und ein paar). */
    private static final int KEPT_CLOSED = 16;
    public static volatile int generation;
    /** In welchem Kartenbild ein Schlüssel zuletzt angefordert wurde; Helferthreads lesen das nur. */
    private static final Map<Key, Integer> VISIBLE = new ConcurrentHashMap<>();
    private static volatile int viewFrame;

    private MapTextures() {}

    // ----- Zugang: die Arbeit selbst liegt in den Klassen dahinter ---------------------------------------------------------

    public static void sideStored(MapStore store, String texture) { BlockTextureStore.sideStored(store, texture); }

    public static void warmTextures(MapStore store) { BlockTextureStore.warmTextures(store); }

    public static void registerImageReaders() { OverviewImages.registerImageReaders(); }

    /** The texture of a map tile, or one of the same tile in another resolution while this one is still being computed. Call on the game thread only. */
    public static Tex get(MapStore store, String dimension, int rx, int rz, int lod) { return get(store, dimension, rx, rz, lod, false); }

    /** {@code covered}: Scharfe Stücke liegen darüber, dann genügt es, das Bild seltener aufzufrischen. */
    public static Tex get(MapStore store, String dimension, int rx, int rz, int lod, boolean covered) {
        return TileImages.get(store, dimension, rx, rz, lod, covered);
    }

    /** Siehe {@link TileImages#warm}. Game thread. */
    public static void warm(MapStore store, String dimension, int rx, int rz, int lod) { TileImages.warm(store, dimension, rx, rz, lod); }

    /** Siehe {@link KeptTileImages#prebuild}. Game thread. */
    public static void prebuild(MapStore store, String layer) { KeptTileImages.prebuild(store, layer); }

    /** Siehe {@link OverviewImages#overview}. */
    public static Identifier overview(String layer, int rx, int rz, boolean needed) { return OverviewImages.overview(layer, rx, rz, needed); }

    /** The piece {@code bx, bz} (in pieces of {@link #PIECE} blocks) with real block textures; {@code null} until it is drawn. */
    public static Identifier detail(MapStore store, String dimension, int bx, int bz, int px) {
        return PieceImages.detail(store, dimension, bx, bz, px);
    }

    /** Siehe {@link PieceImages#raised}. */
    public static ReliefPainter.Piece raised(MapStore store, String dimension, int bx, int bz, int px) {
        return PieceImages.raised(store, dimension, bx, bz, px);
    }

    /** Siehe {@link PieceImages#warmPiece}. Game thread. */
    public static void warmPiece(MapStore store, String dimension, int bx, int bz, int px, boolean raised) {
        PieceImages.warmPiece(store, dimension, bx, bz, px, raised);
    }

    /** Releases everything (on world change). Runs on the game thread, or is moved there. */
    public static void discardAll() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            generation++;
            for (Entry e : ENTRIES.values()) release(mc, e);
            ENTRIES.clear();
            resized = true;
            drop(UPLOADS);
            drop(UPLOADS_WARM);
            NightVeil.clear();
            BlockTextureStore.forget();
            ImageThreads.releaseThreads();
        });
    }

    static void release(Minecraft mc, Entry e) {
        if (e.texture != null) e.texture.close();
        if (e.piece != null) e.piece.close();
        e.id = null;
        e.texture = null;
        e.piece = null;
    }

    /**
     * Called by the map screen before it draws a frame. Without it, a view with more than {@link #MAX_PIXELS} pixels of tiles
     * (a large map zoomed out) would throw out the tiles it has just drawn, and every frame would compute them again.
     */
    public static void newFrame() {
        nextFrame();
        viewOpen = true;
    }

    /**
     * Ein Bild der Minimap: die Karte selbst ist zu, es gilt also das kleine Budget; nur was die Minimap gerade zeigt,
     * wird nie verworfen.
     */
    public static void miniFrame() {
        nextFrame();
        viewOpen = false;
        miniShown = previousFrame;
    }

    private static void nextFrame() {
        previousFrame = thisFrame;
        thisFrame = clock;
        viewFrame++;
        if ((viewFrame & 255) == 0) VISIBLE.values().removeIf(frame -> frame < viewFrame - 2);
    }

    public static void seen(Key key) {
        VISIBLE.put(key, viewFrame);
    }

    /** Die Karte ist zu: nichts davon ist noch sichtbar, auch wenn keine neue Bildnummer mehr kommt. */
    public static void closeView() {
        viewOpen = false;
        miniShown = Long.MAX_VALUE;
        VISIBLE.clear();
        MapPiece.forgetSpare();
    }

    /** Das laufende oder gerade erst vergangene Bild zählt noch als sichtbar; so kostet ein Bildwechsel keine gültigen Aufträge. */
    public static boolean visible(Key key) {
        Integer frame = VISIBLE.get(key);
        return frame != null && frame >= viewFrame - 1;
    }

    /** Ein Rechenauftrag, der nie begonnen oder vor dem teuren Teil abgebrochen wurde. */
    public static void cancelCompute(Minecraft mc, Entry e) {
        mc.execute(() -> {
            e.loading = false;
            e.stale = true; // wieder angefordert, wird neu gerechnet: sonst bliebe ein altes Bild für immer
            e.requestedAt = 0;
            Messung.gestrichen();
        });
    }

    /**
     * Führt wartende Uploads im Spielthread innerhalb eines kleinen Zeitbudgets aus: wenig während des Spielens (die Karte
     * wird ohne Ruckler bereitgehalten), mehr pro Bild bei geöffneter Karte. Kleine Stücke warten deshalb nicht mehr hinter
     * einer künstlichen festen Uploadzahl. Räumt außerdem bei jedem Aufruf den Zwischenlager auf.
     */
    public static void pump(long nanos) {
        long start = System.nanoTime();
        boolean first = true;
        while (first || System.nanoTime() - start < nanos) {
            first = false;
            Runnable r = UPLOADS.poll();
            if (r == null) r = UPLOADS_WARM.poll();
            if (r == null) break;
            try {
                r.run();
            } catch (RuntimeException e) {
                MilosMapClient.LOG.warn("Could not upload map image", e);
            }
        }
        followSun(Minecraft.getInstance());
        trim(Minecraft.getInstance());
    }

    /**
     * Die Schlagschatten folgen der Tageszeit der Oberwelt. Wechselt die Stufe, ändert sich {@link Settings#look} und die
     * Bilder werden nach und nach neu gezeichnet. Game thread.
     */
    private static void followSun(Minecraft mc) {
        boolean follow = Settings.sunShadows() && mc.level != null && mc.level.dimension() == Level.OVERWORLD;
        Light.sun(follow ? Light.sunStep(mc.level.getOverworldClockTime()) : Light.SUN_FIXED);
    }

    /** Die Karte braucht es jetzt, es wartet aber noch beim langsamen Vorwärmen: gleich selbst rechnen. */
    static void takeOver(Entry e) {
        if (!e.queued || e.there()) return;
        e.queued = false;
        e.loading = false;
    }

    /**
     * Whether the entry has to be (re)computed; if so {@link Entry#loading} is set and the caller submits the task.
     * Game thread.
     */
    static boolean prepare(MapStore store, Key key, Entry e, long pause) {
        long now = System.nanoTime();
        ImageAge.wake(store, key, e, now);
        int look = Settings.look();
        boolean fresh = pause == REDRAW_PAUSE && !e.loading && !e.empty && Fresh.since(key, e.computedAt);
        boolean outdated = !e.loading && !e.empty && now - e.computedAt > Fresh.pause(fresh, e.took, pause) && ImageAge.outOfDate(store, key, e)
                || e.id != null && (e.look != look || e.cut != ImageAge.cut(key.dimension()));
        if (e.loading || !(e.stale || !e.empty && (e.id == null || outdated))) return false;
        e.fresh = fresh;
        e.loading = true;
        e.stale = false;
        e.look = look;
        e.cut = ImageAge.cut(key.dimension());
        e.computedAt = e.requestedAt = now;
        return true;
    }

    /** {@code false}: Das Bild wird nicht mehr gebraucht. */
    private static boolean wanted(Key key, Entry e, int gen, boolean warm) {
        if (gen != generation || !warm && !visible(key)) {
            e.stale = true; // verworfen: die nächste Anforderung rechnet es neu
            e.requestedAt = 0;
            Messung.verworfen();
            return false;
        }
        Messung.upload();
        if (e.requestedAt != 0) {
            Messung.stueck(key.px() == 0 ? Messung.KACHEL : Messung.DETAIL, System.nanoTime() - e.requestedAt);
            e.requestedAt = 0;
        }
        return true;
    }

    static void upload(Minecraft mc, Key key, Entry e, int[] argb, int size, long state, int gen, boolean warm) {
        if (!wanted(key, e, gen, warm)) return;
        if (e.texture != null && e.size != size) release(mc, e);
        if (e.texture != null) {
            e.texture.update(argb);
        } else {
            String name = (key.px() == 0 ? "region/" : "piece" + key.px() + "/")
                    + MapStore.folderName(key.dimension()).toLowerCase(Locale.ROOT) + "_" + key.rx() + "_" + key.rz() + "_" + key.lod();
            Identifier id = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, name);
            e.texture = new GpuImage(id, MilosMapClient.MOD_ID + " " + name, size, size, argb);
            e.id = id;
            e.size = size;
            resized = true;
        }
        uploaded(key, e, state, warm);
    }

    static void upload(Minecraft mc, Key key, Entry e, ReliefPainter.Packed packed, long state, int gen, boolean warm) {
        if (!wanted(key, e, gen, warm)) return;
        ReliefPainter.Piece fresh = new ReliefPainter.Piece(packed);
        release(mc, e);
        e.piece = fresh;
        resized = true;
        uploaded(key, e, state, warm);
    }

    private static void uploaded(Key key, Entry e, long state, boolean warm) {
        e.state = state;
        e.failedReads = 0;
        e.early = warm && key.px() != 0;
    }

    /** Bildpunkte aller Einträge, und ob sich seit dem Zählen eine Größe geändert hat. */
    private static long pixelsHeld;
    public static boolean resized;

    private static void trim(Minecraft mc) {
        if (resized) { // läuft mehrmals je Bild, Größen ändern sich nur beim Hochladen
            resized = false;
            pixelsHeld = 0;
            for (Entry e : ENTRIES.values()) pixelsHeld += e.pixels();
        }
        long pixels = pixelsHeld;
        Messung.texturen(pixels, ENTRIES.size());
        long most = viewOpen ? MAX_PIXELS_OPEN : MAX_PIXELS;
        if (pixels <= most && ENTRIES.size() <= 2048) return;
        // Solange die Karte gezeichnet wird, bleibt, was die letzten Bilder nutzten. Geschlossen rückt kein Bild diese Marke
        // weiter: sie schützte dann jede unterwegs vorbereitete Kachel und die Texturen wüchsen endlos.
        long kept = viewOpen ? previousFrame : Math.min(clock - KEPT_CLOSED, miniShown);
        List<Map.Entry<Key, Entry>> list = new ArrayList<>(ENTRIES.entrySet());
        list.sort((a, b) -> Long.compare(a.getValue().lastUsed, b.getValue().lastUsed));
        for (var entry : list) {
            if (pixels <= most * 3 / 4 && ENTRIES.size() <= 2048) break;
            if (entry.getValue().loading || entry.getValue().lastUsed > kept) continue;
            pixels -= entry.getValue().pixels();
            release(mc, entry.getValue());
            ENTRIES.remove(entry.getKey());
            resized = true;
        }
    }
}
