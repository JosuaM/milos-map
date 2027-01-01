package io.github.josuam.milosmap;

import io.github.josuam.milosmap.core.FreshStart;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.EnableScreen;
import io.github.josuam.milosmap.mapscreen.MapLayers;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.mapscreen.MapTerrain;
import io.github.josuam.milosmap.mapscreen.OnboardingScreen;
import io.github.josuam.milosmap.mapimage.MapTextures;
import io.github.josuam.milosmap.mapimage.PackLooks;
import io.github.josuam.milosmap.mapimage.PillarLooks;
import io.github.josuam.milosmap.capture.ChunkScanner;
import io.github.josuam.milosmap.capture.PaletteBuilder;
import io.github.josuam.milosmap.capture.WorldFolder;
import io.github.josuam.milosmap.capture.WorldGuard;
import io.github.josuam.milosmap.capture.XaeroTables;
import io.github.josuam.milosmap.capture.XaeroTransfer;
import io.github.josuam.milosmap.gallery.GalleryScreen;
import io.github.josuam.milosmap.gallery.ImageExport;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.Migration;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import io.github.josuam.milosmap.core.ChunkTimes;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Region;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.share.PillarWatcher;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.commands.Commands;
import io.github.josuam.milosmap.feature.Feature;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.share.Activity;
import io.github.josuam.milosmap.share.Diagnostics;
import io.github.josuam.milosmap.search.SearchScreen;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.update.Updater;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Milo’s Map: remembers what you see from above while you play, shows it as an overview (key K) and renders selected
 * rectangles as high-resolution images. Changes of the surface can be shared live to a web map ({@code share}).
 */
public final class MilosMapClient implements ClientModInitializer {
    public static final String MOD_ID = "milos_map";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);
    public static KeyMapping openKey;
    /** Die Gruppe in der Tastenbelegung, für alle Tasten der Mod. */
    public static KeyMapping.Category keyCategory;
    /** Öffnet die Karte mit fokussiertem Suchfeld; von Haus aus J. */
    public static KeyMapping searchKey;
    /** Set by a command: the map opens on the next tick with this section of the panel ({@code gallery}: the gallery). */
    private static String openRequested;
    /** Just switched on in the question screen: the map opens as soon as the world is recognised. */
    private static int openWhenReady;
    private static final int WAIT_FOR_MAP_TICKS = 200;

    /** One tick = 1/20 s; the map is saved in the background every 30 seconds. */
    private static final int SAVE_INTERVAL_TICKS = 600;
    private static final int MAX_TILES_IN_MEMORY = 12;

    private static volatile MapStore store;
    public static volatile ChunkScanner scanner;
    private static volatile ChunkTimes times;
    private static volatile Thread lastSaver;
    private static String worldKey = "";
    private static int ticks;
    /** The world whose map folder could not be opened last, and when: the error is logged and tried again only every 10 seconds. */
    private static String failedKey = "";
    private static long failedAt;
    private static final long RETRY_MILLIS = 10_000;

    // State of the running or last finished image job (shown in the map screen).
    public static volatile boolean rendering;
    public static volatile double renderProgress;
    /** When the running job started (milliseconds), for the remaining time. */
    public static volatile long renderStarted;
    public static volatile Component renderStatus = Component.empty();
    public static volatile boolean renderFailed;
    public static volatile Path lastExport;
    public static volatile boolean renderCancelled;
    @Override
    public void onInitializeClient() {
        // Zuerst: alles aus der Zeit als „High Resolution Map Picture“ an seinen neuen Platz.
        for (String problem : Migration.run(FabricLoader.getInstance().getGameDir(), FabricLoader.getInstance().getConfigDir()))
            LOG.warn("Could not move old data: {}", problem);
        try {
            var aside = FreshStart.run(FabricLoader.getInstance().getGameDir(), FabricLoader.getInstance().getConfigDir());
            if (aside != null) LOG.info("Reset: the old map and settings are in {}", aside);
        } catch (IOException e) {
            LOG.warn("Could not reset to a fresh start", e);
        }
        PaletteBuilder.warmUp();
        Settings.load();
        Updater.started();
        MapTextures.registerImageReaders();
        ShareClient.init();
        ServerRules.init();
        KeyMapping.Category category = keyCategory = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "map"));
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.milos_map.open", InputConstants.KEY_K, category));
        searchKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.milos_map.search", InputConstants.UNKNOWN.getValue(), category));

        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            if (!prepare(Minecraft.getInstance(), level) || Settings.mini) return;
            scanner.chunkLoaded(level, chunk.getPos());
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            if (scanner != null && level == Minecraft.getInstance().level) scanner.chunkUnloaded(chunk.getPos());
        });
        Biomes.init();
        PillarWatcher.init();
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> {
            KeyMemory.restore(mc, openKey);
            KeyMemory.unbindOldDefaults(mc);
        });
        ClientTickEvents.END_CLIENT_TICK.register(MilosMapClient::tick);
        // Das Trennen meldet sich auch vom Netzfaden: abräumen darf nur der Spielfaden, der gerade noch damit arbeiten kann.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> { leaveWorld(); io.github.josuam.milosmap.mapscreen.Follow.clear(); WorldGuard.reset(); }));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (store != null) store.saveAll();
            if (times != null) times.save();
            Biomes.save();
            awaitPendingSave(); // die gerade verlassene Welt schreibt vielleicht noch
        }, "milosmap-save"));

        Compat.addHud(Identifier.fromNamespaceAndPath(MOD_ID, "status"), Hud::draw);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(Commands.map()));
        for (Feature feature : Features.all()) {
            try {
                feature.init();
            } catch (RuntimeException e) {
                Features.failed(feature, e);
            }
        }
    }

    public static MapStore store() { return store; }

    /** The map folder of exactly this level; {@code null} while the world behind the address is not recognised yet. */
    public static MapStore store(ClientLevel level) { return level != null && level == storeLevel.get() ? store : null; }

    private static java.lang.ref.WeakReference<ClientLevel> storeLevel = new java.lang.ref.WeakReference<>(null);

    public static ChunkTimes times() { return times; }

    public static String worldKey() { return worldKey; }

    /** {@code /map world main|own}: for when the mod took the lobby for your world, or your world for a lobby. */
    public static int chooseWorld(boolean own) {
        if (!WorldGuard.choose(own)) {
            chat(Component.translatable("milos_map.msg.only_on_servers"));
            return 0;
        }
        leaveWorld();
        Hud.notice(Component.translatable(own ? "milos_map.msg.world_own" : "milos_map.msg.world_main"));
        return 1;
    }

    /** {@code /map on|off}: the whole mod. Off records nothing, shows nothing and sends nothing. */
    public static void setEnabled(boolean on) { setEnabled(on, true); }

    public static void setEnabled(boolean on, boolean announce) {
        Settings.enabled = on;
        Settings.save();
        if (!on) {
            renderCancelled = true;
            leaveWorld();
            WorldGuard.reset();
        }
        ShareClient.restart();
        if (announce) Hud.notice(Component.translatable(on ? "milos_map.msg.on" : "milos_map.msg.off"));
    }

    /** {@code /map reset}: forgets the connection and starts the mod afresh, as after joining the world. */
    public static void reset() {
        ShareClient.reset();
        ShareClient.forgetWorld();
        leaveWorld();
        WorldGuard.reset();
        Settings.enabled = true;
        Settings.save();
        Settings.load();
        // Auch die Liste neben dem Inventar ist wieder aus: Nach einem Zurücksetzen stand sie sonst wie bei einem Event da.
        Settings.setOption("taskInventory", null);
        Settings.setOption("tasksPinned", null);
        MinimapSettings.on(false);
        // Wie beim ersten Start: Die Karte begrüßt beim nächsten Öffnen wieder und fragt nach der Minimap.
        Settings.setOption("welcome", null);
        Hud.notice(Component.translatable("milos_map.msg.restarted"));
    }

    /**
     * {@code /map mini}: for weak computers. Off are your own map recording, getting tiles ready ahead, loading the shared map,
     * comparing the surroundings in the background and the lighting. Position, changed blocks and chat notices stay.
     */
    public static void setMini(boolean on) {
        if (Settings.mini == on) return;
        Settings.mini = on;
        Settings.save();
        MapTextures.discardAll();
    }

    /** "Rendering: 40 % · about 2 min left" or the result of the last job. */
    public static Component renderLine() { return ImageExport.renderLine(); }

    /** How many chunks have been read so far (used by tests). */
    public static long scannedChunks() { return scanner == null ? 0 : scanner.scannedChunks(); }

    /** The layer of the map that belongs to where you are, see {@link MapLayers}. */
    public static String currentLayer() { return MapLayers.currentLayer(); }

    public static String netherLayer(String dim) { return MapLayers.netherLayer(dim); }

    public static String sliceLayer(String dim) { return MapLayers.sliceLayer(dim); }

    private static String lastDimension = "";
    private static PillarLooks pillarLooks;

    /** The layer you picked in the map screen; {@code null} follows you. */
    public static volatile String pickedLayer;

    public static String viewedLayer() { return MapLayers.viewedLayer(); }

    static String nearLayer() { return MapLayers.nearLayer(); }

    public static boolean cutAllowed() { return MapLayers.cutAllowed(); }

    public static List<String> layers(List<String> recorded) { return MapLayers.layers(recorded); }

    public static Path dataRoot() { return FabricLoader.getInstance().getGameDir().resolve("milos-map"); }

    public static Path exportFolder() { return dataRoot().resolve("exports"); }

    /** Switches the map in the game on or off; {@code open}: show it as soon as it is there. */
    public static void setView(boolean on, boolean open) { setView(on, open, true); }

    public static void setView(boolean on, boolean open, boolean announce) {
        Settings.view = on;
        Settings.save();
        if (!on) {
            leaveWorld();
            WorldGuard.reset();
        }
        Minecraft mc = Minecraft.getInstance();
        if (open) {
            openWhenReady = WAIT_FOR_MAP_TICKS;
            mc.setScreenAndShow(null);
        }
        if (announce) Hud.notice(Component.translatable(on ? "milos_map.msg.view_on" : "milos_map.msg.view_off"));
    }

    /** Opens the map folder of the current world if needed. Returns {@code false} when no world is open. */
    private static boolean prepare(Minecraft mc, ClientLevel level) {
        if (!Settings.enabled || !Settings.view) return false;
        String address = WorldFolder.worldKeyOf(mc);
        if (address.isEmpty()) return false;
        String key = WorldGuard.resolve(level, address);
        // Just entered a world behind this address and not recognised it yet: nothing of it may reach a map.
        if (key == null) return false;
        if (store == null || !key.equals(worldKey)) {
            // A folder that cannot be used is tried again only every few seconds (this runs on every tick and chunk).
            if (key.equals(failedKey) && System.currentTimeMillis() - failedAt < RETRY_MILLIS) return false;
            // In eine andere Welt gewechselt, ohne die Verbindung zu trennen: Die alte Karte wird nebenbei gesichert, das Spiel wartet
            // nie darauf. Solange noch geschrieben wird, bleibt die neue zu, sonst läse sie veraltete Dateien; was derweil geladen
            // wurde, holt die Aufnahme danach selbst nach.
            if (store != null) leaveWorld();
            if (saving()) return false;
            try {
                store = new MapStore(dataRoot().resolve(key), MAX_TILES_IN_MEMORY);
                store.skins = pillarLooks = new PillarLooks(store);
            } catch (IOException e) {
                LOG.error("Map folder is not usable", e);
                Diagnostics.note("MAP_STORAGE");
                // Nichts von der vorigen Welt behalten: sonst gälte ihre Karte weiter als in Benutzung (Import von außen).
                store = null;
                scanner = null;
                times = null;
                worldKey = "";
                lockMap(null);
                MapTextures.discardAll();
                failedKey = key;
                failedAt = System.currentTimeMillis();
                return false;
            }
            failedKey = "";
            worldKey = key;
            lockMap(store.root());
            times = new ChunkTimes(store);
            scanner = new ChunkScanner(store, times);
            MapTextures.discardAll();
        }
        scanner.dimensionChanged(level);
        storeLevel = new java.lang.ref.WeakReference<>(level);
        return true;
    }

    /** Ob die Aufnahme im letzten Tick lief. Sonst sind ihr vielleicht Änderungen entgangen. */
    private static boolean recording;

    /** Vom Mixin, kurz bevor sich ein Block in einem Chunk der Spielwelt ändert. */
    public static void blockChanging(LevelChunk chunk, BlockPos pos) {
        ChunkScanner s = scanner;
        if (s == null || !recording) return;
        Minecraft mc = Minecraft.getInstance();
        if (chunk.getLevel() == mc.level && mc.isSameThread()) {
            s.changed(pos.getX(), pos.getZ());
            PillarWatcher.changed(pos.getX(), pos.getZ());
        }
    }

    /** Die echten Blöcke für 3D und Schnitt wurden im letzten Tick gesammelt. */
    private static boolean collected = true;

    private static void tick(Minecraft mc) {
        boolean recorded = recording;
        recording = false; // erst wieder, wenn dieser Tick bis zur Aufnahme kommt
        ServerRules.tick(mc);
        AutoJoin.tick(mc);
        if (mc.level != null) Updater.tick();
        Features.each(feature -> feature.tick(mc));
        Activity.tick(mc);
        KeyMemory.watch(openKey);
        while (openKey.consumeClick()) {
            if (mc.level != null && mc.gui.screen() == null) openMap("menu");
        }
        while (searchKey.consumeClick()) {
            if (mc.level != null && mc.gui.screen() == null && Settings.enabled) mc.setScreenAndShow(new SearchScreen());
        }
        // The chat closes itself after sending a command and would close a screen opened right away.
        if (openRequested != null) {
            String section = openRequested;
            openRequested = null;
            openMap(section);
        }
        if (openWhenReady > 0 && --openWhenReady >= 0 && store != null && mc.gui.screen() == null) {
            openWhenReady = 0;
            openMap("menu");
        }
        ClientLevel level = mc.level;
        // Zwischen Trennen und Abbau der Welt konnte ein Tick die Karte wieder öffnen: ohne Welt bleibt keine offen.
        if (level == null && store != null) leaveWorld();
        // Ein Dimensionswechsel folgt wieder dir: sonst bliebe die vorher angesehene Ebene stehen.
        if (level != null && !level.dimension().identifier().toString().equals(lastDimension)) {
            lastDimension = level.dimension().identifier().toString();
            pickedLayer = null;
        }
        Hud.tickProgress();
        boolean leaves = mc.options.cutoutLeaves().get();
        if (leaves != io.github.josuam.milosmap.core.LeafGraphics.cutout()) {
            io.github.josuam.milosmap.core.LeafGraphics.cutout(leaves);
            MapTextures.discardAll();
        }
        boolean shared = level != null && mc.player != null && Settings.enabled && Settings.view && !Settings.mini;
        Biomes.tick(Settings.mini ? null : level, Settings.enabled && level != null ? store(level) : null);
        SharedMap.tick(shared ? store : null, shared ? ShareClient.mapHere() : null, ShareClient.mapAbout());
        if (shared && !(mc.gui.screen() instanceof MapScreen)) {
            // The shared map keeps itself up to date around you while the map is closed: the line stays open, changes
            // arrive live, and the tiles around you are already built when the map opens. While the map is open it says
            // itself what it is looking at.
            int rx = Math.floorDiv((int) Math.floor(mc.player.getX()), Region.SIZE);
            int rz = Math.floorDiv((int) Math.floor(mc.player.getZ()), Region.SIZE);
            SharedMap.look(pickedLayer == null ? nearLayer() : viewedLayer(), rx - 1, rx + 1, rz - 1, rz + 1, false);
        }
        if (level == null || mc.player == null || !Settings.enabled || !Settings.view) return;
        WorldGuard.tick(mc, level);
        if (!prepare(mc, level)) return;
        XaeroTables.tick(mc, level, store);
        if (pillarLooks != null) pillarLooks.tick(mc);
        PackLooks.tick(mc, store);
        // Mini: die Karte bleibt offen zum Ansehen, aufgezeichnet und vorbereitet wird nichts.
        if (Settings.mini) {
            store.live.clear(); // ohne Aufnahme ist der eigene Stand bald alt: wieder gilt der Server
            return;
        }
        if (!recorded) {
            scanner.missedSome();
            PillarWatcher.missedSome(mc);
        }
        recording = true;
        scanner.tick(mc, level);
        // Ohne 3D-Optik wird nichts gesammelt; wieder an, wird alles Geladene nachgeholt.
        if (!Settings.relief()) collected = false;
        else {
            if (!collected) PillarWatcher.missedSome(mc);
            collected = true;
            PillarWatcher.tick(mc, level, store);
        }
        if (++ticks % SAVE_INTERVAL_TICKS == 0) {
            MapStore s = store;
            ChunkTimes t = times;
            Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("milosmap-save").start(() -> {
                s.saveAll();
                s.forgetIdle();
                t.save();
                IOException failed = s.takeSaveError();
                if (failed != null) {
                    LOG.warn("Cannot save the map: {}", failed.toString());
                    Diagnostics.note("MAP_STORAGE");
                }
            });
        }
        MapTextures.pump(200_000L);
        if (ticks % 40 == 0) warmAround(mc);
        // Aufgeschnittenes wird nie abgelegt, also auch nicht vorgezeichnet.
        String around = pickedLayer == null ? nearLayer() : viewedLayer();
        if (ticks % 5 == 0 && !Names.isCut(around)) MapTextures.prebuild(store, SharedMap.shown(around));
        Guide.tick(mc);
    }

    /** Keeps the images of the map tiles around you ready, so the open map is fully drawn right away. Game thread. */
    private static void warmAround(Minecraft mc) {
        if (store == null || mc.player == null) return;
        String layer = SharedMap.shown(viewedLayer());
        int rx = Math.floorDiv((int) Math.floor(mc.player.getX()), Region.SIZE);
        int rz = Math.floorDiv((int) Math.floor(mc.player.getZ()), Region.SIZE);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) MapTextures.warm(store, layer, rx + dx, rz + dz, 1);
        }
        // Nur auf der Ebene, auf der du stehst: sonst gehören deine Koordinaten nicht zur gezeigten Karte.
        if (Names.dimensionOf(layer).equals(Names.dimensionOf(currentLayer()))) {
            MapTerrain.warmPieces(store, layer, mc.player.getX(), mc.player.getZ());
        }
        MapTextures.warmTextures(store);
    }

    private static FileChannel mapLock;

    /** Tells an import from outside that this map is in use. {@code null}: no map is open any more. */
    private static void lockMap(Path world) {
        try {
            if (mapLock != null) mapLock.close();
            mapLock = null;
            if (world == null) return;
            mapLock = FileChannel.open(world.resolve(XaeroImport.LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            mapLock.tryLock();
        } catch (IOException | RuntimeException e) {
            LOG.warn("Could not mark the map as in use", e);
        }
    }

    /** Beim Beenden des Spiels: die Sicherung der zuletzt verlassenen Welt abwarten. */
    private static void awaitPendingSave() {
        Thread t = lastSaver;
        if (t == null) return;
        try { t.join(10_000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    /** Whether the map of the world that was left is still being written. */
    public static boolean saving() {
        Thread t = lastSaver;
        return t != null && t.isAlive();
    }

    private static void leaveWorld() {
        Hud.clear();
        MapStore s = store;
        ChunkTimes t = times;
        PillarWatcher.leave(s);
        pillarLooks = null;
        if (s != null) lastSaver = Thread.ofPlatform().name("milosmap-save").start(() -> { s.saveAll(); if (t != null) t.save(); });
        times = null;
        Guide.reset();
        PackLooks.forget();
        store = null;
        scanner = null;
        worldKey = "";
        lockMap(null);
        pickedLayer = null;
        MapTextures.discardAll();
    }

    /** The layer you want to see; {@code null} follows you. */
    public static void pickLayer(String layer) {
        pickedLayer = layer;
    }

    /**
     * What Mod Menu opens ("Configure"): the settings of the mod (with the question first if the map is off). {@code parent}: where closing it leads back to.
     */
    public static Screen homeScreen(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        // Wo der Server die Karte verbietet, bleiben die Einstellungen.
        MapScreen screen = new MapScreen("settings");
        screen.parent(parent);
        return screen;
    }

    /** Opens the map with this section of the panel on the next tick. */
    public static void requestMap(String section) {
        openRequested = section;
    }

    private static void openMap(String section) {
        if ("settings".equals(section)) {
            Minecraft.getInstance().setScreenAndShow(homeScreen(null));
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!Settings.enabled) {
            // In den Einstellungen steht „Mod einschalten“: Ausgeschaltet käme man sonst nicht mehr dorthin.
            chat(prefixed(Component.translatable("milos_map.msg.is_off")));
            mc.setScreenAndShow(new MapScreen("settings"));
            return;
        }
        if (mc.level != null && !Settings.view) {
            mc.setScreenAndShow(new EnableScreen());
            return;
        }
        if (ServerRules.blocked(ServerRules.Block.MAP)) {
            chat(prefixed(Component.translatable("milos_map.rules.no_map")));
            return;
        }
        if (store == null || mc.level == null) {
            // Kurz warten ist eine Meldung oben links, „keine Welt“ ein Fehler im Chat.
            if (WorldGuard.looking()) Hud.notice(Component.translatable(SharedMap.neverSetUp() ? "milos_map.setup.world" : "milos_map.msg.checking_world"));
            else chat(Component.translatable("milos_map.msg.no_world"));
            return;
        }
        if (!"done".equals(Settings.option("welcome", null)) && !Boolean.getBoolean("milosmap.test")) {
            mc.setScreenAndShow(new OnboardingScreen());
            return;
        }
        mc.setScreenAndShow(section.equals("gallery") ? new GalleryScreen(null) : new MapScreen(section));
    }

    /** A time as "19.12. 14:05". */
    public static String clock(long seconds) {
        return DateTimeFormatter.ofPattern("dd.MM. HH:mm").format(Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()));
    }

    public static Component prefixed(Component text) {
        return Component.translatable("milos_map.msg.prefixed", text);
    }

    /** {@code /map connect <line>}: connects with the pasted line of a map server. */
    public static int shareCommand(String line) {
        Component problem = ShareClient.share(true, line);
        if (problem != null) chat(prefixed(problem));
        else Hud.notice(Component.translatable("milos_map.msg.share_on"));
        return problem == null ? 1 : 0;
    }

    public static int positionCommand(boolean on) {
        ShareClient.showPosition(on);
        Hud.notice(Component.translatable(on ? "milos_map.msg.position_on" : "milos_map.msg.position_off"));
        return 1;
    }

    public static void openExportFolder() { openFolder(exportFolder()); }

    public static void openFolder(Path folder) {
        try {
            Files.createDirectories(folder);
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String[] command = os.contains("win") ? new String[] {"explorer.exe", folder.toString()}
                    : os.contains("mac") ? new String[] {"open", folder.toString()}
                    : new String[] {"xdg-open", folder.toString()};
            new ProcessBuilder(command).start();
        } catch (IOException e) {
            chat(Component.translatable("milos_map.msg.folder_failed", String.valueOf(e.getMessage())));
        }
    }

    public static void chat(Component message) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            Component line = message.getContents() instanceof TranslatableContents translated
                    && ("milos_map.msg.prefixed".equals(translated.getKey()) || message.getString().startsWith("Milo’s Map:")) ? message : prefixed(message);
            mc.player.sendSystemMessage(line);
            Hud.remember(line);
        });
    }

    /** Where Xaero maps are looked for, see {@link XaeroTransfer}. */
    public static Path xaeroProfiles() { return XaeroTransfer.xaeroProfiles(); }

    /** Xaero's maps of the world that is open, to choose from. */
    public static List<XaeroImport.XaeroMap> xaeroMaps() { return XaeroTransfer.xaeroMaps(); }

    public static void catchUpXaero(MapStore s) { XaeroTransfer.catchUpXaero(s); }

    /** The button: fills what the map has never seen from the files of Xaero's World Map. */
    public static void startXaeroImport() { XaeroTransfer.startXaeroImport(); }

    /** Starts the image job in the background, see {@link ImageExport}. */
    public static void startRender(ImageRenderer.Request request) { ImageExport.start(request); }
}
