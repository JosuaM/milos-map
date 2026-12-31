package io.github.josuam.milosmap.capture;

import io.github.josuam.milosmap.Hud;
import static io.github.josuam.milosmap.MilosMapClient.LOG;
import static io.github.josuam.milosmap.MilosMapClient.chat;
import static io.github.josuam.milosmap.MilosMapClient.rendering;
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
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.core.XaeroBelow;
import io.github.josuam.milosmap.core.XaeroCaves;
import io.github.josuam.milosmap.core.XaeroCleanup;
import io.github.josuam.milosmap.core.XaeroDimension;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.core.XaeroSteps;
import io.github.josuam.milosmap.core.XaeroSteps.Step;
import io.github.josuam.milosmap.share.XaeroUpload;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Was aus den Dateien von Xaero’s World Map in die eigene Karte übernommen wird, Schritt für Schritt. */
public final class XaeroTransfer {
    private XaeroTransfer() {}

    private static final String NETHER = "minecraft:the_nether";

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

    /**
     * Wer früher importiert hat, bekommt einmal nachgereicht, was es damals nicht oder nicht ganz gab: Nether, End, Höhenschichten, Biome.
     * Die Oberwelt wird dabei nicht neu gelesen, und vorhandene Kartendaten bleiben.
     */
    public static void catchUpXaero(MapStore s) {
        if (s != MilosMapClient.store() || rendering || XaeroTables.preparing()) return;
        // Ohne Xaeros Dateien lässt sich nichts prüfen (und nichts neu übernehmen).
        boolean cleanup = XaeroCleanup.needed(s, Settings.xaeroMap) && !xaeroMaps().isEmpty();
        if (cleanup || XaeroImport.repairNeeded(s) || XaeroImport.reimportNeeded(s)) {
            Hud.notice(Component.translatable(cleanup ? "milos_map.xaero.cleanup" : "milos_map.xaero.repair"));
            startXaeroImport();
            return;
        }
        Set<Step> missing = missing(s);
        if (missing.isEmpty() || xaeroMaps().isEmpty()) return;
        Hud.notice(Component.translatable("milos_map.xaero.catch_up"));
        // Nur neue Oberflächen gehen auch zum Kartenserver; wer das Hochladen abgebrochen hat, bleibt davon verschont.
        boolean upload = (missing.contains(Step.NETHER) || missing.contains(Step.END)) && !XaeroUpload.paused(s);
        start(s, plan(s, missing, false, upload), false);
    }

    /** Die Schritte, die aus einem früheren Import noch fehlen. */
    private static Set<Step> missing(MapStore s) {
        Set<Step> missing = EnumSet.noneOf(Step.class);
        if (XaeroImport.biomesMissing(s) || XaeroImport.biomesMissing(s, XaeroDimension.NETHER) || XaeroImport.biomesMissing(s, XaeroDimension.END)) {
            missing.add(Step.BIOMES);
        }
        // Ohne die Tabellen eines früheren Imports wüsste niemand, wie ein Block aussieht.
        if (!XaeroTables.exists(s)) return missing;
        if (allowed(Step.OVERWORLD_CAVES) && XaeroCaves.missing(s)) missing.add(Step.OVERWORLD_CAVES);
        // Wovon Xaero nichts hat, das fehlt auch nicht.
        if (has(s, XaeroDimension.NETHER)) {
            if (XaeroImport.missing(s, XaeroDimension.NETHER)) missing.add(Step.NETHER);
            if (allowed(Step.NETHER_CAVES) && (XaeroCaves.missing(s, XaeroDimension.NETHER) || XaeroBelow.missing(s))) missing.add(Step.NETHER_CAVES);
        }
        if (has(s, XaeroDimension.END)) {
            if (XaeroImport.missing(s, XaeroDimension.END)) missing.add(Step.END);
            if (allowed(Step.END_CAVES) && XaeroCaves.missing(s, XaeroDimension.END)) missing.add(Step.END_CAVES);
        }
        if (missing.contains(Step.NETHER) || missing.contains(Step.END)) missing.add(Step.BIOMES);
        if (!missing.isEmpty()) missing.add(Step.COMPARE);
        return missing;
    }

    private static boolean has(MapStore s, XaeroDimension dim) {
        return XaeroImport.has(xaeroProfiles(), s.root().getFileName().toString(), dim);
    }

    private static boolean allowed(Step step) {
        return switch (step) {
            case OVERWORLD_CAVES, END_CAVES -> !ServerRules.caveBlocked(false);
            case NETHER_CAVES -> !ServerRules.caveBlocked(true);
            case UPLOAD -> ShareConfig.enabled;
            default -> true;
        };
    }

    /** Von den gewünschten Schritten die, für die Xaero etwas hat und die erlaubt sind, in ihrer Reihenfolge. */
    private static XaeroSteps plan(MapStore s, Set<Step> wanted, boolean tables, boolean upload) {
        boolean nether = has(s, XaeroDimension.NETHER), end = has(s, XaeroDimension.END);
        List<Step> steps = new ArrayList<>();
        if (tables) steps.add(Step.TABLES);
        for (Step step : wanted) {
            boolean there = switch (step) {
                case NETHER, NETHER_CAVES -> nether;
                case END, END_CAVES -> end;
                default -> true;
            };
            if (step != Step.TABLES && there && allowed(step)) steps.add(step);
        }
        if (upload && allowed(Step.UPLOAD)) steps.add(Step.UPLOAD);
        if (steps.isEmpty()) steps.add(Step.BIOMES);
        return new XaeroSteps(steps);
    }

    /** The button: fills what the map has never seen from the files of Xaero's World Map. */
    public static void startXaeroImport() { startXaeroImport(false); }

    /** {@code prepared}: Die Tabellen sind eben erst für diesen Lauf entstanden; das war sein erster Schritt. */
    private static void startXaeroImport(boolean prepared) {
        MapStore s = MilosMapClient.store();
        if (s == null || MilosMapClient.times() == null) { chat(Component.translatable("milos_map.msg.no_world")); return; }
        // Selbst angestoßen zählt wie angeboten: danach startet nichts mehr „von selbst“.
        Settings.setOption("xaero.offered." + s.root().getFileName(), "started");
        if (rendering) { chat(Component.translatable("milos_map.msg.already_rendering")); return; }
        if (MilosMapClient.worldKey().startsWith(Worlds.OTHER)) {
            renderStatus = Component.translatable("milos_map.xaero.other_world");
            renderFailed = true;
            chat(Component.translatable("milos_map.msg.prefixed", renderStatus));
            return;
        }
        boolean ready = XaeroTables.ready(s);
        XaeroSteps steps = plan(s, EnumSet.range(Step.COMPARE, Step.BIOMES), prepared || !ready, true);
        if (!ready) {
            // Only now, because you asked for it: the import starts by itself as soon as this is done.
            renderFailed = false;
            XaeroTables.prepare(s, steps, () -> startXaeroImport(true));
            return;
        }
        start(s, steps, true);
    }

    /** {@code full}: alles, mit der Oberwelt; sonst nur das Nachholen. */
    private static void start(MapStore s, XaeroSteps steps, boolean full) {
        ChunkTimes t = MilosMapClient.times();
        if (t == null) return;
        Path game = FabricLoader.getInstance().getGameDir().toAbsolutePath();
        Path profiles = xaeroProfiles();
        // Die Ebene unter der Netherdecke mit den Höhen, die gerade eingestellt sind.
        String below = MilosMapClient.netherLayer(NETHER);
        int to = Settings.netherY, from = Math.max(0, Math.min(Settings.netherFrom, to - 1));
        renderStarted = System.currentTimeMillis();
        rendering = true;
        renderCancelled = false;
        renderFailed = false;
        XaeroStatus.begin(steps, steps.step());
        Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("milosmap-xaero").start(() -> {
            // Also ends when you leave the world: after joining again the game has its own copy of the map.
            BooleanSupplier stop = () -> renderCancelled || MilosMapClient.store() != s;
            boolean finished = false;
            try {
                s.saveAll();
                int chunks = 0, caves = 0;
                XaeroStatus.begin(steps, Step.COMPARE);
                if (full && XaeroImport.repairNeeded(s)) {
                    int gone = XaeroImport.repair(s, t);
                    LOG.info("Xaero import repaired: {} chunks taken out again", gone);
                    MapTextures.discardAll();
                }
                XaeroDimension[] dims = XaeroDimension.values();
                if (full && XaeroCleanup.needed(s, Settings.xaeroMap)) {
                    List<Long> gone = XaeroCleanup.run(s, t, profiles, false, XaeroStatus.listener(steps, stop, 0, dims.length + 1));
                    for (long key : gone) Biomes.forget("overworld", (int) (key >> 32), (int) key);
                    Biomes.save();
                    LOG.info("Xaero cleanup: {} chunks from other worlds taken out", gone.size());
                    MapTextures.discardAll();
                }
                // Welche Karte wo zählt, gleich für alle Dimensionen: So hat jeder folgende Schritt seine eigene Restzeit.
                for (int i = 0; i < dims.length && !stop.getAsBoolean(); i++) {
                    if (!has(s, dims[i])) continue;
                    XaeroImport.pick(s, dims[i], s.root().getFileName().toString(), profiles, Settings.xaeroMap,
                            XaeroStatus.listener(steps, stop, i + 1, dims.length + 1));
                }
                for (Step step : steps.all()) {
                    if (stop.getAsBoolean()) break;
                    if (step == Step.TABLES || step == Step.COMPARE || step == Step.UPLOAD) continue;
                    XaeroStatus.begin(steps, step);
                    BooleanSupplier blocked = () -> stop.getAsBoolean() || !allowed(step);
                    switch (step) {
                        case OVERWORLD -> chunks += XaeroImport.run(game, profiles, s, t, XaeroStatus.listener(steps, stop)).chunks();
                        case NETHER -> chunks += XaeroImport.surfaces(s, t, profiles, XaeroDimension.NETHER, Settings.xaeroMap, XaeroStatus.listener(steps, stop));
                        case END -> chunks += XaeroImport.surfaces(s, t, profiles, XaeroDimension.END, Settings.xaeroMap, XaeroStatus.listener(steps, stop));
                        case OVERWORLD_CAVES -> caves += caves(s, XaeroDimension.OVERWORLD, profiles, XaeroStatus.listener(steps, blocked));
                        case END_CAVES -> caves += caves(s, XaeroDimension.END, profiles, XaeroStatus.listener(steps, blocked));
                        case NETHER_CAVES -> {
                            // Erst die Blocksäulen (alle Böden), dann die flache Ebene unter der Decke.
                            caves += caves(s, XaeroDimension.NETHER, profiles, XaeroStatus.listener(steps, blocked, 0, 2));
                            chunks += XaeroBelow.run(s, t, profiles, below, from, to, XaeroStatus.listener(steps, blocked, 1, 2));
                        }
                        case BIOMES -> biomes(s, profiles, steps, stop);
                        default -> {}
                    }
                }
                finished = !stop.getAsBoolean();
                renderStatus = caves > 0 ? Component.translatable("milos_map.xaero.done_caves", chunks, caves)
                        : chunks > 0 ? Component.translatable("milos_map.xaero.done", chunks)
                        : Component.translatable("milos_map.xaero.done_nothing");
                if (!finished) renderStatus = Component.translatable("milos_map.xaero.interrupted");
                else if (full) XaeroImport.finished(s);
                MapTextures.discardAll();
            } catch (Exception | OutOfMemoryError ex) {
                renderFailed = true;
                renderStatus = Component.translatable("milos_map.xaero.failed", String.valueOf(ex.getMessage()));
                LOG.warn("Xaero import failed", ex);
            } finally {
                rendering = false;
                if (renderFailed) chat(Component.translatable("milos_map.msg.prefixed", renderStatus));
                // Beim Nachholen nur, wenn es als Schritt dazugehört.
                boolean upload = finished && (full || steps.all().contains(Step.UPLOAD));
                // Server gewechselt: auf der neuen Karte gleich weiter (von Hand Abgebrochenes bleibt abgebrochen).
                if (!renderCancelled && !renderFailed) Minecraft.getInstance().execute(() -> {
                    MapStore now = MilosMapClient.store();
                    if (now != null && now != s) catchUpXaero(now);
                    // Verbunden: was aus Xaero stammt und auf der gemeinsamen Karte fehlt, geht auch dorthin.
                    else if (upload) XaeroUpload.afterImport(s, profiles, steps);
                });
            }
        });
    }

    private static int caves(MapStore s, XaeroDimension dim, Path profiles, XaeroImport.Listener listener) throws IOException {
        if (listener.cancelled()) return 0;
        int added = XaeroCaves.run(s, dim, profiles, Settings.xaeroMap, PillarCells::cells, listener);
        if (added > 0) Minecraft.getInstance().execute(PillarWatcher::imported);
        return added;
    }

    /** Die Biome aus Xaero in die Karte und von dort zum Kartenserver, je Dimension. Nicht auf dem Spielthread. */
    private static void biomes(MapStore s, Path profiles, XaeroSteps steps, BooleanSupplier stop) throws IOException {
        XaeroDimension[] dims = XaeroDimension.values();
        for (int i = 0; i < dims.length; i++) {
            XaeroDimension dim = dims[i];
            // Nether und End erst, wenn ihre Oberfläche übernommen ist.
            if (dim != XaeroDimension.OVERWORLD && XaeroImport.missing(s, dim)) continue;
            XaeroImport.biomes(s, dim, profiles, Settings.xaeroMap, (cx, cz, names) -> Biomes.recordMissing(dim.server, cx, cz, names),
                    XaeroStatus.listener(steps, stop, i, dims.length));
            Biomes.save();
        }
    }
}
