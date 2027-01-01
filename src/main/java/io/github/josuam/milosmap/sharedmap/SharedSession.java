package io.github.josuam.milosmap.sharedmap;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Line;
import io.github.josuam.milosmap.share.core.Worlds;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Everything about one map in one world: verbindet die Teile und bestimmt, was der Arbeitsfaden als Nächstes tut. Fields that
 * are not volatile belong to the worker thread.
 */
final class SharedSession {
    private static final long IDLE_MS = 10_000;
    /** So lange baut ein Schritt höchstens weitere Kacheln. */
    private static final long STEP_NANOS = 200_000_000L;
    /** So oft werden die Kacheln im Blick auch ohne Neuigkeit durchgesehen (Wartezeiten nach Fehlern laufen ab). */
    private static final long LOOK_AGAIN_MS = 2_000;
    /** Pause zwischen zwei Übersichtsbildern, die bei geschlossener Karte vorab kommen. */
    private static final long AHEAD_MS = 1_000;

    interface Task {
        void run() throws IOException, InterruptedException;
    }

    /** Was die Arbeit an den Kacheln bestimmt. {@code news}: Zählerstand von {@link #news}. */
    private record Looked(String layer, int fromX, int toX, int fromZ, int toZ, int caveY, long news) {}

    final MapStore store;
    final Line map;
    final String basis, blockList;
    /** The world prefix of the map server ({@code ""} for the main map): its dimensions are {@code <prefix>_overworld} and so on. */
    final String prefix;
    volatile SharedMap.View view;

    final SharedDownloads downloads;
    final SharedAssets assets;
    final SharedPalette palette;
    final SharedLine line;
    final SharedTiles tiles;
    private final SharedSetup setup;

    private long triedAt;
    /** Steigt mit allem, was einer Kachel neue Arbeit bringt: Meldung vom Kartenserver, Datei angekommen, neue Liste, Verbindung weg. */
    private long news;
    /** Dafür war zuletzt nichts zu tun, seit {@code settledAt}: Bis zur nächsten Neuigkeit werden nicht alle Kacheln neu durchgesehen. */
    private Looked settled;
    private long settledAt;
    /** Wann zuletzt bei geschlossener Karte ein Übersichtsbild vorab geholt wurde. */
    private long aheadAt;

    SharedSession(MapStore store, Line map, String basis, String blockList, String prefix) {
        this.store = store;
        this.map = map;
        this.basis = basis;
        this.blockList = blockList;
        this.prefix = prefix;
        Line own = Line.parse(ShareConfig.line);
        String webPrefix = own != null && own.map().equals(map.map()) ? "" : MapStore.folderName(map.label()) + "/";
        this.downloads = new SharedDownloads(MilosMapClient.dataRoot().resolve("shared-cache").resolve(MapStore.folderName(map.label())));
        this.assets = new SharedAssets(downloads, basis, blockList, this::news);
        this.palette = new SharedPalette(store, assets, webPrefix);
        this.line = new SharedLine(this);
        this.tiles = new SharedTiles(this);
        this.setup = new SharedSetup(this);
    }

    /** Es gibt Neues für die Kacheln. */
    void news() {
        news++;
    }

    /** Ob dies noch die gezeigte Karte ist. */
    boolean current() {
        return SharedMap.session == this;
    }

    /** The dimension name the map server uses for a layer: with the world prefix, if the world has one. */
    String serverDim(String layer) {
        String base = SharedMap.dimensionFor(layer);
        return base == null ? null : prefix.isEmpty() ? base : prefix + "_" + base;
    }

    void safely(Task task) {
        try {
            task.run();
        } catch (IOException e) {
            SharedMap.problem = "milos_map.shared.unreachable";
            MilosMapClient.LOG.warn("Shared map: {}", e.toString());
            triedAt = System.currentTimeMillis();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.io.UncheckedIOException e) {
            MilosMapClient.LOG.warn("Shared map: could not read a tile: {}", e.getMessage()); // gleich noch einmal
            triedAt = System.currentTimeMillis();
        } catch (RuntimeException e) {
            MilosMapClient.LOG.error("Shared map stopped", e);
            SharedMap.problem = "milos_map.shared.unreachable";
            triedAt = System.currentTimeMillis();
        }
    }

    /** One small step: connect, or fetch and build one tile. */
    void step() throws IOException, InterruptedException {
        if (!current()) return;
        long now = System.currentTimeMillis();
        SharedMap.View v = view;
        boolean looking = v != null && now - v.at() <= IDLE_MS;
        if (!looking && !setup.pending()) {
            line.close();
            tiles.save();
            return;
        }
        if (now - triedAt < SharedDownloads.FAILED_MS) return;
        if (!assets.ready(now)) {
            // Something every tile needs could not be had: ask again only after a pause, not on the next step.
            triedAt = now;
            return;
        }
        line.maintain(now);
        downloads.collect(this::news);
        line.heartbeat(now);
        setup.step(now);
        if (!looking) return;
        String dimension = serverDim(v.layer());
        if (dimension == null) return;
        Looked at = new Looked(v.layer(), v.fromX(), v.toX(), v.fromZ(), v.toZ(), SharedMap.caveY(), news);
        if (at.equals(settled) && now - settledAt < LOOK_AGAIN_MS) return;
        List<int[]> wanted = wanted(v);
        for (int[] r : wanted) ensureOverview(dimension, r[0], r[1]);
        // Mehrere je Schritt, aber nur kurz: was inzwischen ankommt, wartet nicht lange.
        boolean built = false;
        long begin = System.nanoTime();
        for (int[] r : wanted.subList(0, Math.min(wanted.size(), SharedMap.MOST_TILES_IN_VIEW))) {
            if (Names.isCut(v.layer())) {
                // Zusammengesetzt aus beiden: die Oberfläche und, wo niemand die Blöcke kennt, die Höhlenkarte (nur Oberwelt).
                String top = Names.surfaceLayer(Names.dimensionOf(v.layer()));
                if (!(tiles.build(top, dimension, r[0], r[1])
                        | (top.equals("minecraft_overworld") && tiles.build(Names.CAVE, serverDim(Names.CAVE), r[0], r[1])))) continue;
            } else if (!tiles.build(v.layer(), dimension, r[0], r[1])) continue;
            built = true;
            if (!current() || System.nanoTime() - begin > STEP_NANOS) return;
        }
        if (!built) {
            tiles.save();
            ahead(dimension, wanted, v.open());
            settled = at;
            settledAt = now;
        }
    }

    /**
     * Die Kacheln im Blick, die mittlere zuerst. Weit herausgezoomt (ein ganzes Gebiet) sind es mehr Kacheln, als gebaut
     * werden sollen: dann werden die nächsten gebaut und der Rest zeigt das Übersichtsbild der Webseite. Früher wurde dann
     * gar nichts geholt.
     */
    private static List<int[]> wanted(SharedMap.View v) {
        double cx = (v.fromX() + v.toX()) / 2.0, cz = (v.fromZ() + v.toZ()) / 2.0;
        List<int[]> wanted = new ArrayList<>();
        int reach = 32;
        for (int rz = (int) Math.max(v.fromZ(), cz - reach); rz <= Math.min(v.toZ(), cz + reach); rz++) {
            for (int rx = (int) Math.max(v.fromX(), cx - reach); rx <= Math.min(v.toX(), cx + reach); rx++) wanted.add(new int[] {rx, rz});
        }
        wanted.sort(Comparator.comparingDouble(r -> Math.hypot(r[0] - cx, r[1] - cz)));
        return wanted.size() > SharedMap.MOST_OVERVIEWS_IN_VIEW ? wanted.subList(0, SharedMap.MOST_OVERVIEWS_IN_VIEW) : wanted;
    }

    private void ensureOverview(String dimension, int rx, int rz) {
        downloads.ensureOverview(basis, dimension, rx, rz, assets.overviewHash(dimension, rx, rz));
    }

    /**
     * Vorab von der Webseite, sobald das Sichtbare da ist: die eingebauten Kacheln im Blick und die Übersichtsbilder der
     * Gebiete dieser Welt. Das zählt nicht zu den Anfragen an den Kartenserver und liegt danach auf der Platte.
     * Bei geschlossener Karte kommen die Gebiete einzeln und langsam: Es sind Dutzende MB, und so lange wird gespielt.
     */
    private void ahead(String dimension, List<int[]> wanted, boolean open) throws IOException {
        for (int[] r : wanted) {
            for (int i = 0; i < 4; i++) {
                if (downloads.busy() >= SharedDownloads.MOST_AT_ONCE) return;
                int tx = r[0] * 2 + (i & 1), tz = r[1] * 2 + (i >> 1);
                String base = assets.baseVersion(dimension, tx, tz);
                if (!base.isEmpty()) downloads.present("base/" + dimension + "/" + tx + "_" + tz, base, basis + "/" + dimension + "/" + tx + "_" + tz + ".bin?v=" + base, false, null);
            }
        }
        Worlds.World world = ShareClient.currentMapWorld();
        long now = System.currentTimeMillis();
        if (world == null || !open && (downloads.busy() > 0 || now - aheadAt < AHEAD_MS)) return;
        for (var area : world.areas()) {
            if (!dimension.endsWith(area.dimension())) continue;
            int fromX = Math.floorDiv(Math.min(area.x1(), area.x2()), Region.SIZE), toX = Math.floorDiv(Math.max(area.x1(), area.x2()), Region.SIZE);
            int fromZ = Math.floorDiv(Math.min(area.z1(), area.z2()), Region.SIZE), toZ = Math.floorDiv(Math.max(area.z1(), area.z2()), Region.SIZE);
            if ((long) (toX - fromX + 1) * (toZ - fromZ + 1) > SharedMap.MOST_OVERVIEWS_IN_VIEW) continue;
            for (int rz = fromZ; rz <= toZ; rz++) {
                for (int rx = fromX; rx <= toX; rx++) {
                    int before = downloads.busy();
                    if (before >= SharedDownloads.MOST_AT_ONCE) return;
                    ensureOverview(dimension, rx, rz);
                    if (!open && downloads.busy() > before) {
                        aheadAt = now;
                        return;
                    }
                }
            }
        }
    }

    void end() {
        line.close();
        tiles.save();
        downloads.shutdown();
    }
}
