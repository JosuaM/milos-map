package io.github.josuam.milosmap.capture;

import static io.github.josuam.milosmap.MilosMapClient.LOG;
import static io.github.josuam.milosmap.MilosMapClient.chat;
import static io.github.josuam.milosmap.MilosMapClient.rendering;
import static io.github.josuam.milosmap.MilosMapClient.renderProgress;
import static io.github.josuam.milosmap.MilosMapClient.renderStarted;
import static io.github.josuam.milosmap.MilosMapClient.renderStatus;
import static io.github.josuam.milosmap.MilosMapClient.renderFailed;
import static io.github.josuam.milosmap.MilosMapClient.renderCancelled;
import io.github.josuam.milosmap.mapimage.MapTextures;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.ChunkTimes;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Worlds;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.share.PillarCells;
import io.github.josuam.milosmap.share.PillarWatcher;
import io.github.josuam.milosmap.core.XaeroCaves;
import io.github.josuam.milosmap.core.XaeroCleanup;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.share.XaeroUpload;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Was aus den Dateien von Xaero’s World Map in die eigene Karte übernommen wird. */
public final class XaeroTransfer {
    private XaeroTransfer() {}

    /** Where Xaero maps are looked for: with a launcher that keeps one folder per profile, in all of them. */
    public static Path xaeroProfiles() {
        Path game = FabricLoader.getInstance().getGameDir().toAbsolutePath();
        Path parent = game.getParent();
        return parent != null && parent.getFileName() != null && parent.getFileName().toString().matches("(?i)profiles|instances") ? parent : game;
    }

    /** Xaero's maps of the world that is open, to choose from. */
    public static List<XaeroImport.XaeroMap> xaeroMaps() {
        MapStore store = MilosMapClient.store();
        return store == null ? List.of() : XaeroImport.maps(xaeroProfiles(), store.root().getFileName().toString());
    }

    /** Die Biome aus Xaero in die Karte und von dort zum Kartenserver. Nicht auf dem Spielthread. */
    private static void takeXaeroBiomes(MapStore s, Path profiles, java.util.function.BooleanSupplier stop) throws IOException {
        XaeroImport.biomes(s, profiles, Settings.xaeroMap, (cx, cz, names) -> Biomes.recordMissing("overworld", cx, cz, names),
                new XaeroImport.Listener() {
                    @Override public void report(int done, int total, String text) {}
                    @Override public boolean cancelled() { return stop.getAsBoolean(); }
                });
        Biomes.save();
    }

    /** Wer früher importiert hat, bekommt still nachgereicht, was es damals nicht oder nicht ganz gab: Biome und Höhenschichten. */
    public static void catchUpXaero(MapStore s) {
        if (s != MilosMapClient.store()) return;
        // Ohne Xaeros Dateien lässt sich nichts prüfen (und nichts neu übernehmen).
        boolean cleanup = XaeroCleanup.needed(s, Settings.xaeroMap) && !xaeroMaps().isEmpty();
        if (cleanup || XaeroImport.repairNeeded(s) || XaeroImport.reimportNeeded(s)) {
            if (rendering) return;
            chat(MilosMapClient.prefixed(Component.translatable(cleanup ? "milos_map.xaero.cleanup" : "milos_map.xaero.repair")));
            startXaeroImport();
            return;
        }
        boolean biomes = XaeroImport.biomesMissing(s);
        boolean heights = XaeroCaves.missing(s) && XaeroTables.ready(s) && !ServerRules.caveBlocked(false);
        if (!biomes && !heights) return;
        Path profiles = xaeroProfiles();
        Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("milosmap-xaero-nachholen").start(() -> {
            try {
                if (biomes) takeXaeroBiomes(s, profiles, () -> MilosMapClient.store() != s);
                if (heights && XaeroCaves.run(s, profiles, Settings.xaeroMap, PillarCells::cells, new XaeroImport.Listener() {
                    @Override public void report(int done, int total, String text) {}
                    @Override public boolean cancelled() { return MilosMapClient.store() != s || ServerRules.caveBlocked(false); }
                }) > 0) Minecraft.getInstance().execute(PillarWatcher::imported);
            } catch (IOException | RuntimeException e) {
                LOG.warn("Could not take the rest from Xaero", e);
            }
        });
    }

    /** The button: fills what the map has never seen from the files of Xaero's World Map. */
    public static void startXaeroImport() {
        MapStore s = MilosMapClient.store();
        ChunkTimes t = MilosMapClient.times();
        if (s == null || t == null) { chat(Component.translatable("milos_map.msg.no_world")); return; }
        // Selbst angestoßen zählt wie angeboten: danach startet nichts mehr „von selbst“.
        Settings.setOption("xaero.offered." + s.root().getFileName(), "started");
        if (rendering) { chat(Component.translatable("milos_map.msg.already_rendering")); return; }
        if (MilosMapClient.worldKey().startsWith(Worlds.OTHER)) {
            renderStatus = Component.translatable("milos_map.xaero.other_world");
            renderFailed = true;
            chat(Component.translatable("milos_map.msg.prefixed", renderStatus));
            return;
        }
        if (!XaeroTables.ready(s)) {
            // Only now, because you asked for it: the import starts by itself as soon as this is done.
            XaeroTables.prepare(s, XaeroTransfer::startXaeroImport);
            renderStatus = Component.translatable("milos_map.xaero.preparing");
            renderFailed = false;
            chat(Component.translatable("milos_map.msg.prefixed", renderStatus));
            return;
        }
        Path game = FabricLoader.getInstance().getGameDir().toAbsolutePath();
        Path profiles = xaeroProfiles();
        renderStarted = System.currentTimeMillis();
        rendering = true;
        renderCancelled = false;
        renderFailed = false;
        renderProgress = 0;
        renderStatus = Component.translatable("milos_map.xaero.starting");
        Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("milosmap-xaero").start(() -> {
            try {
                s.saveAll();
                if (XaeroImport.repairNeeded(s)) {
                    int gone = XaeroImport.repair(s, t);
                    LOG.info("Xaero import repaired: {} chunks taken out again", gone);
                    MapTextures.discardAll();
                }
                if (XaeroCleanup.needed(s, Settings.xaeroMap)) {
                    List<Long> gone = XaeroCleanup.run(s, t, profiles, false, new XaeroImport.Listener() {
                        @Override public void report(int done, int total, String text) {
                            renderProgress = total == 0 ? 0 : done / (double) total;
                            renderStatus = Component.translatable("milos_map.xaero.comparing", done, total);
                        }
                        @Override public boolean cancelled() { return renderCancelled || MilosMapClient.store() != s; }
                    });
                    for (long key : gone) Biomes.forget("overworld", (int) (key >> 32), (int) key);
                    Biomes.save();
                    LOG.info("Xaero cleanup: {} chunks from other worlds taken out", gone.size());
                    MapTextures.discardAll();
                }
                XaeroImport.Result result = XaeroImport.run(game, profiles, s, t, new XaeroImport.Listener() {
                        @Override public void report(int done, int total, String text) {
                            renderProgress = total == 0 ? 0 : done / (double) total;
                            renderStatus = Component.translatable("milos_map.xaero.running", done, total);
                        }
                        // Also ends when you leave the world: after joining again the game has its own copy of the map.
                        @Override public boolean cancelled() { return renderCancelled || MilosMapClient.store() != s; }
                });
                int caves = 0;
                if (!renderCancelled && MilosMapClient.store() == s && !ServerRules.caveBlocked(false)) {
                    caves = XaeroCaves.run(s, profiles, Settings.xaeroMap, PillarCells::cells, new XaeroImport.Listener() {
                        @Override public void report(int done, int total, String text) {
                            renderProgress = total == 0 ? 0 : done / (double) total;
                            renderStatus = Component.translatable("milos_map.xaero.caves", done, total);
                        }
                        @Override public boolean cancelled() { return renderCancelled || MilosMapClient.store() != s || ServerRules.caveBlocked(false); }
                    });
                    Minecraft.getInstance().execute(PillarWatcher::imported);
                }
                if (!renderCancelled && MilosMapClient.store() == s) takeXaeroBiomes(s, profiles, () -> renderCancelled || MilosMapClient.store() != s);
                renderStatus = caves > 0 ? Component.translatable("milos_map.xaero.done_caves", result.chunks(), caves)
                        : result.chunks() > 0 ? Component.translatable("milos_map.xaero.done", result.chunks())
                        : Component.translatable("milos_map.xaero.done_nothing");
                if (renderCancelled || MilosMapClient.store() != s) renderStatus = Component.translatable("milos_map.xaero.interrupted");
                else XaeroImport.finished(s);
                MapTextures.discardAll();
                // Verbunden: was aus Xaero stammt und auf der gemeinsamen Karte fehlt, geht auch dorthin.
                if (!renderCancelled && MilosMapClient.store() == s) Minecraft.getInstance().execute(() -> XaeroUpload.afterImport(s, profiles));
            } catch (Exception | OutOfMemoryError ex) {
                renderFailed = true;
                renderStatus = Component.translatable("milos_map.status.failed", String.valueOf(ex.getMessage()));
                LOG.warn("Xaero import failed", ex);
            } finally {
                rendering = false;
                chat(Component.translatable("milos_map.msg.prefixed", renderStatus));
                // Server gewechselt: auf der neuen Karte gleich weiter (von Hand Abgebrochenes bleibt abgebrochen).
                if (!renderCancelled && !renderFailed) Minecraft.getInstance().execute(() -> {
                    MapStore now = MilosMapClient.store();
                    if (now != null && now != s) catchUpXaero(now);
                });
            }
        });
    }
}
