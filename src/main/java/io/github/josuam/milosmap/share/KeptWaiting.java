package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.share.core.Backlog;
import io.github.josuam.milosmap.share.core.Outbox;
import io.github.josuam.milosmap.share.core.Reconciler;
import io.github.josuam.milosmap.share.core.Stock;
import io.github.josuam.milosmap.share.core.Worlds;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Was noch auf das Senden wartet, über Spielstarts hinweg in Dateien: eine je Welt der Karte. Aufgerufen auf dem
 * Spielfaden; geschrieben und gelöscht wird auf einem eigenen Faden.
 */
final class KeptWaiting {
    /** What waits in the outbox is kept in a file between game starts. Only the game test switches this off. */
    private static boolean keeping = true;
    /** What came out of the file of the last game and may still wait in the outbox. */
    private static final Set<Outbox.Item> restored = new HashSet<>();
    private static final ExecutorService keeper = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "milosmap-share-keep");
        thread.setDaemon(true);
        return thread;
    });

    private static final String BACKLOG_FILE = "milos-map-share-backlog";
    private static final String STOCK_FILE = "milos-map-share-stock-";

    private KeptWaiting() {}

    static void keeping(boolean on) {
        keeping = on;
    }

    /** One file per world of the map, like {@link #stockFile}: in another world there is often nothing waiting, which removes the file. */
    private static Path backlogFile(String world) {
        return FabricLoader.getInstance().getConfigDir().resolve(BACKLOG_FILE + "-" + String.format("%08x", world.hashCode()) + ".bin");
    }

    /** One file per world of the map, so a visit to an event world does not replace what waits for the other one. */
    private static Path stockFile(String world) {
        return FabricLoader.getInstance().getConfigDir().resolve(STOCK_FILE + String.format("%08x", world.hashCode()) + ".bin");
    }

    private static String backlogWorld(String map, Worlds.World here) {
        return map + "|" + here.name() + "|" + here.id();
    }

    /**
     * Puts what waits aside, right now ({@code later}: in the background, for a game that goes on). One thread writes, in the
     * order asked, so an older state never ends up over a newer one. Without a world ({@code sharing} {@code null}) nothing.
     */
    static void keep(boolean later, Outbox outbox, String sharingMap, Worlds.World sharing) {
        if (!keeping || sharing == null) return;
        // The surroundings are not put aside column by column: their chunks are kept packed until the map has them.
        // What the last game left behind travels in the same lane but is no part of them: it is kept until it has gone out.
        List<Outbox.Item> all = outbox.snapshot();
        if (!restored.isEmpty()) restored.retainAll(new HashSet<>(all));
        List<Outbox.Item> items = all.stream().filter(item -> !item.background() || restored.contains(item)).toList();
        Map<String, List<Reconciler.Kept>> chunks = MapSync.kept();
        String key = backlogWorld(sharingMap, sharing);
        Path file = backlogFile(key), stock = stockFile(key);
        Runnable write = () -> {
            try {
                Backlog.save(file, key, items, System.currentTimeMillis());
                Stock.save(stock, key, chunks);
            } catch (IOException | RuntimeException e) {
                MilosMapClient.LOG.warn("Could not put the waiting columns aside", e);
            }
        };
        Future<?> done = keeper.submit(write);
        if (later) return;
        try {
            done.get(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            MilosMapClient.LOG.warn("Could not put the waiting columns aside", e);
        }
    }

    /** What the last game left behind for this world of this map goes back into the outbox, as far as it lies in the areas. */
    static void restore(Outbox outbox, String map, Worlds.World here) {
        if (!keeping) return;
        long now = System.currentTimeMillis();
        String key = backlogWorld(map, here);
        restored.clear();
        int n = 0;
        Path file = backlogFile(key);
        Backlog.takeOver(file.resolveSibling(BACKLOG_FILE + ".bin"), file, key, now);
        for (Outbox.Item item : Backlog.load(file, key, now)) {
            // Also outside the areas: a map server that does not keep that drops it.
            if (here.widened(true, List.of()).areaAt(item.dimension(), item.x(), item.z()) == null) continue;
            outbox.offer(item);
            restored.add(item);
            n++;
        }
        if (n > 0) MilosMapClient.LOG.info("{} column(s) from the last game are still to be sent", n);
        MapSync.restore(Stock.load(stockFile(key), key, now));
        if (MapSync.waiting() > 0) MilosMapClient.LOG.info("{} chunk(s) seen earlier are still to be compared with the map", MapSync.waiting());
    }

    /** Removes the files of all worlds ({@code /map reset}). */
    static void deleteAll() {
        keeper.execute(() -> {
            String waiting = "{" + BACKLOG_FILE + "," + STOCK_FILE + "}*";
            try (var files = Files.newDirectoryStream(FabricLoader.getInstance().getConfigDir(), waiting)) {
                for (Path file : files) Files.delete(file);
            } catch (IOException e) {
                MilosMapClient.LOG.warn("Could not remove the waiting columns", e);
            }
        });
    }
}
