package io.github.josuam.milosmap.sharedmap;

import io.github.josuam.milosmap.Hud;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.core.Caves;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * Das „Setup“ für Mitglieder: holt einmal je Verbindung alles, was die gemeinsame Karte hat (Grundkarte, eingebaute Kacheln,
 * Mitgliederkacheln samt Höhlen), auf den PC und baut daraus die Kacheln, damit sie auch weit herausgezoomt da sind. Danach kommt
 * nur noch, was sich geändert hat. Gehört dem Arbeitsfaden.
 */
final class SharedSetup {
    /** So lange baut ein Schritt höchstens; der Faden hat auch die Kacheln im Blick zu versorgen. */
    private static final long BUILD_NANOS = 100_000_000L;
    /** Nach so vielen gebauten Kacheln wird gespeichert. */
    private static final int SAVE_EVERY = 32;
    private static final String[] SURFACES = {"minecraft_overworld", "minecraft_the_nether_roof", "minecraft_the_end"};

    private record Region(String layer, String dimension, int rx, int rz) {}

    private final SharedSession session;
    private final Path done;

    /** Was fehlt: Dateien der Webseite (Grundkarte) und des Kartenservers (gebündelt). */
    private final ArrayDeque<SharedDownloads.Wanted> base = new ArrayDeque<>(), tiles = new ArrayDeque<>();
    private final ArrayDeque<Region> regions = new ArrayDeque<>();
    /** Oberflächen-Gegenden (256 × 256 = 256 Chunks), denen noch eine Datei fehlt: "dimension/x_z" je fehlender Datei. */
    private final Map<String, Integer> open = new java.util.HashMap<>();
    private int places, files, regionsAll, built;
    private boolean running, synced, off;
    private long planned = -1, notBefore, shownAt;

    SharedSetup(SharedSession session) {
        this.session = session;
        this.done = session.downloads.cached("setup-" + MapStore.folderName(session.prefix.isEmpty() ? "main" : session.prefix) + ".done");
    }

    /** Ob die Leitung auch bei geschlossener Karte stehen bleiben soll: Der Abgleich dieser Verbindung ist noch nicht fertig. */
    boolean pending() {
        return !off && (running || !synced) && Members.access() != null;
    }

    /** Ob auf dieser Karte noch nie alles geladen wurde: Nur dann steht „Setup“ auf dem Schirm. */
    private boolean first() {
        return !Files.isRegularFile(done);
    }

    private long stamp() {
        return session.line.open.stamp + session.line.hidden.stamp * 1_000_003L;
    }

    /** Ein Schritt. */
    void step(long now) throws IOException, InterruptedException {
        if (off || !session.line.greeted || !session.line.hidden.greeted || session.line.member() == null) {
            SharedMap.setup = null;
            return;
        }
        if (now < notBefore) return;
        if (!running) {
            if (planned == stamp()) return;
            plan();
        }
        if (!base.isEmpty()) {
            for (var it = base.iterator(); it.hasNext() && session.downloads.busy() < SharedDownloads.MOST_AT_ONCE; ) {
                SharedDownloads.Wanted w = it.next();
                if (session.downloads.present(w.name(), w.version(), w.address(), false, null)) {
                    it.remove();
                    arrived(w);
                } else if (session.downloads.failedFor(w.name(), w.version())) {
                    it.remove(); // nicht ewig warten: Die Kachel wird beim Ansehen noch einmal verlangt
                }
            }
        }
        if (!tiles.isEmpty()) {
            SharedDownloads.Bundle answer = session.downloads.bundle(session.map.worlds().resolve("geschuetzt/paket"),
                    session.line.member().token(), tiles);
            if (answer == SharedDownloads.Bundle.UNKNOWN) off = true; // ein Kartenserver ohne diesen Weg
            else if (answer == SharedDownloads.Bundle.FAILED) notBefore = now + SharedDownloads.FAILED_MS;
            else if (answer != null) answer.files().forEach(this::arrived);
        }
        boolean loading = !base.isEmpty() || !tiles.isEmpty();
        if (!loading) build();
        show(now, loading);
        if (!loading && regions.isEmpty()) finish();
    }

    private void arrived(SharedDownloads.Wanted w) {
        if (w.place() != null) open.computeIfPresent(w.place(), (place, left) -> left > 1 ? left - 1 : null);
    }

    /** Vergleicht, was der Server nennt, mit dem, was auf der Platte liegt. */
    private void plan() {
        planned = stamp();
        running = true;
        base.clear();
        tiles.clear();
        regions.clear();
        open.clear();
        built = 0;
        SharedDownloads downloads = session.downloads;
        Set<String> all = new HashSet<>();
        Set<Region> covered = new LinkedHashSet<>();
        for (String layer : SURFACES) {
            String dimension = session.serverDim(layer);
            if (dimension == null) continue;
            var dims = session.assets.index.getAsJsonObject("dims");
            if (dims.has(dimension)) {
                for (String name : dims.getAsJsonObject(dimension).getAsJsonObject("t").keySet()) {
                    String version = session.assets.baseVersion(dimension, x(name), z(name));
                    add(all, covered, layer, dimension, name);
                    if (version.isEmpty() || Files.isRegularFile(downloads.kept("base/" + dimension + "/" + name, version))) continue;
                    String place = dimension + "/" + name;
                    open.merge(place, 1, Integer::sum);
                    base.add(new SharedDownloads.Wanted("base/" + dimension + "/" + name, version,
                            session.basis + "/" + dimension + "/" + name + ".bin?v=" + version, null, null, 0, 0, place));
                }
            }
            server(session.line.open, "built", "o", dimension, layer, all, covered);
            server(session.line.hidden, "hidden", "g", dimension, layer, all, covered);
        }
        for (int band = 0; band < Caves.BANDS; band++) {
            String dimension = session.prefix.isEmpty() ? Caves.dimension(band) : session.prefix + "_" + Caves.dimension(band);
            server(session.line.hidden, "hidden", "g", dimension, null, all, covered);
        }
        regions.addAll(covered);
        places = all.size();
        regionsAll = regions.size();
        files = base.size() + tiles.size();
    }

    /** Die eingebauten Kacheln einer Schicht; {@code layer == null}: Höhlen, sie zählen nicht als Gegend und werden beim Ansehen gebaut. */
    private void server(SharedLayer from, String folder, String kind, String dimension, String layer, Set<String> all, Set<Region> covered) {
        for (var tile : from.tiles(dimension).entrySet()) {
            String name = tile.getKey();
            if (tile.getValue() == 0) continue;
            if (layer != null) add(all, covered, layer, dimension, name);
            String version = from.epoch + "-" + tile.getValue();
            if (Files.isRegularFile(session.downloads.kept(folder + "/" + dimension + "/" + name, version))) continue;
            String place = layer == null ? null : dimension + "/" + name;
            if (place != null) open.merge(place, 1, Integer::sum);
            tiles.add(new SharedDownloads.Wanted(folder + "/" + dimension + "/" + name, version, null, kind, dimension + "/" + name,
                    from.epoch, tile.getValue(), place));
        }
    }

    private static void add(Set<String> all, Set<Region> covered, String layer, String dimension, String name) {
        all.add(dimension + "/" + name);
        covered.add(new Region(layer, dimension, x(name) >> 1, z(name) >> 1));
    }

    private static int x(String name) {
        return Integer.parseInt(name.substring(0, name.indexOf('_')));
    }

    private static int z(String name) {
        return Integer.parseInt(name.substring(name.indexOf('_') + 1));
    }

    /** Baut Kacheln, bis die Zeit dieses Schritts um ist. */
    private void build() throws IOException, InterruptedException {
        long begin = System.nanoTime();
        while (!regions.isEmpty() && session.current() && System.nanoTime() - begin < BUILD_NANOS) {
            Region r = regions.poll();
            if (session.tiles.build(r.layer(), r.dimension(), r.rx(), r.rz()) && ++built % SAVE_EVERY == 0) session.tiles.save();
        }
    }

    private void show(long now, boolean loading) {
        if (!first() || places == 0 || now - shownAt < 500) return;
        shownAt = now;
        int missing = open.size();
        Component line;
        if (missing > 0) {
            line = Component.translatable("milos_map.setup.chunks", number((places - missing) * 256L), number(places * 256L));
        } else if (loading) {
            line = Component.translatable("milos_map.setup.caves", percent(files - base.size() - tiles.size(), files));
        } else {
            line = Component.translatable("milos_map.setup.draw", percent(regionsAll - regions.size(), regionsAll));
        }
        SharedMap.setup = line;
    }

    private static int percent(int done, int all) {
        return all <= 0 ? 100 : (int) (done * 100L / all);
    }

    private static String number(long n) {
        return String.format(Locale.GERMANY, "%,d", n);
    }

    private void finish() {
        running = false;
        synced = true;
        session.tiles.save();
        SharedMap.setup = null;
        if (first() && places > 0) {
            try {
                SharedDownloads.write(done, new byte[0]);
            } catch (IOException e) {
                MilosMapClient.LOG.warn("Could not note the finished setup", e);
            }
            Hud.notice(Component.translatable("milos_map.setup.done", number(places * 256L)));
        }
    }
}
