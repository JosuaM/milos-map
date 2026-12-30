package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.share.core.Edition;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.share.core.Identity;
import io.github.josuam.milosmap.share.core.Line;
import io.github.josuam.milosmap.share.core.Maps;
import io.github.josuam.milosmap.share.core.Original;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.share.core.Worlds;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.update.Updater;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Sharing: blocks that change on the surface go live to a shared web map. Off until a line of a map server is pasted.
 *
 * <p>Der Zugang für den Rest der Mod und der Takt. Die Arbeit liegt dahinter: {@link Whereabouts} (wo du bist),
 * {@link MapDirectory} (Karten und Welten des Kartenservers), {@link ShareConnection} (die Verbindung),
 * {@link KeptWaiting} (Wartendes über Spielstarts), {@link PlaceReporter}, {@link ShareStatus}, {@link ShareRights},
 * {@link VersionNotice} und {@link PlayerIdentity}.
 */
public final class ShareClient {
    /** Set by {@code /map connect}. The screen opens on the next tick: the chat closes itself after sending and would close it again. */
    private static boolean openScreen;
    /** Comparing the surroundings with the map. Only the game test switches this off, to count single blocks. */
    private static boolean comparing = true;

    public static void comparing(boolean on) {
        comparing = on;
    }

    public static void keeping(boolean on) {
        KeptWaiting.keeping(on);
    }

    /** Only the game test: how many columns a second the background lane lets through. */
    public static void backgroundPace(int columnsPerSecond) {
        ShareConnection.outbox().backgroundPerSecond(columnsPerSecond);
    }

    public static void init() {
        FabricLoader.getInstance().getModContainer(MilosMapClient.MOD_ID).ifPresent(mod -> {
            var files = mod.getOrigin().getKind() == ModOrigin.Kind.PATH ? mod.getOrigin().getPaths() : java.util.List.<Path>of();
            Original.use(files.size() == 1 ? files.get(0) : null, mod.getMetadata().getVersion().getFriendlyString());
        });
        ShareConfig.load();
        MapDirectory.load();
        MapSync.register();
        ClientTickEvents.END_CLIENT_TICK.register(ShareClient::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            try {
                stop();
            } catch (RuntimeException e) {
                MilosMapClient.LOG.warn("Could not put the waiting columns aside", e);
            }
        });
        // A proxy can move you to another server without you leaving: what was recognised before says nothing about it.
        ClientPlayConnectionEvents.JOIN.register((handler, packets, client) -> client.execute(() -> {
            forgetWorld();
            Discovery.reset();
            if (!Whereabouts.join(handler.getConnection())) return;
            Updater.joined();
            VersionNotice.announced(null);
            MapDirectory.joined();
            ShareStatus.awaitJoin();
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            forgetWorld();
            Discovery.reset();
            Whereabouts.disconnected();
            ShareStatus.forgetJoin();
            MapDirectory.disconnected();
        }));
    }

    /** Opens the window with the line of the map server, on the next tick. */
    public static void openScreen() {
        openScreen = true;
    }

    /**
     * Connects with a line of a map server, or switches sharing with the stored line on or off ({@code line} {@code null}).
     * Returns what is wrong, or {@code null}.
     */
    public static Component share(boolean on, String line) {
        if (on) {
            String use = line == null || line.isBlank() ? ShareConfig.line : line.trim();
            if (Line.parse(use) == null) {
                return Component.translatable(line == null || line.isBlank()
                        ? "milos_map.share.problem.no_line" : "milos_map.share.problem.bad_line");
            }
            if (!Edition.allowed(Line.parse(use).socket())) return Component.translatable("milos_map.share.problem.other_server");
            // What another map server said about its maps, worlds and areas does not apply to this one.
            if (!use.equals(ShareConfig.line)) ShareConfig.clearRemote();
            ShareConfig.line = use;
        }
        ShareConfig.enabled = on;
        ShareConfig.save();
        restart();
        return null;
    }

    public static void forgetWorld() {
        stop();
        Whereabouts.forget();
        ShareConnection.allowAgain();
    }

    /** Part of {@code /map reset}: forgets line, maps, areas and what waits to be sent. */
    public static void reset() {
        ShareConfig.line = "";
        ShareConfig.enabled = false;
        ShareConfig.clearRemote();
        ShareConfig.lastWorld = "";
        ShareConfig.position = true;
        ShareConfig.positionTold = false;
        ShareConfig.save();
        MapDirectory.clear();
        // Sonst gilt der Vorschlag zum Verbinden als schon gemacht und kommt nie wieder.
        Discovery.reset();
        restart();
        KeptWaiting.deleteAll();
    }

    /** {@code /map world}: what the owner of a map needs to add this world to it. */
    public static void tellWorld() {
        String address = currentServer(), id = currentWorld();
        if (address == null || id == null) {
            say(Component.translatable("milos_map.share.problem.no_world"));
            return;
        }
        String both = address + "  " + id;
        MutableComponent copy = Component.translatable("milos_map.share.chat.copy")
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent.CopyToClipboard(both)));
        say(Component.translatable("milos_map.share.chat.world", address, id, copy));
    }

    /** Ends the connection and asks the map server again. Called when the player connects or disconnects. */
    public static void restart() {
        stop();
        MapDirectory.restart();
        ShareConnection.allowAgain();
    }

    /** Takes worlds and areas as if the map server had said them, for the map of the line (for the game test). */
    public static void useWorlds(String answer) {
        MapDirectory.useWorlds(answer);
    }

    /** The Minecraft server you are on; {@code null} in singleplayer and in the menu. */
    public static String currentServer() {
        return Whereabouts.server();
    }

    /** The numeric address the game is really connected to, see {@link Whereabouts#serverIp}. */
    public static String currentServerIp() {
        return Whereabouts.serverIp();
    }

    /** What the world behind the server address is recognised by, see {@link Whereabouts#world}. */
    public static String currentWorld() {
        return Whereabouts.world();
    }

    /** What the connection is doing, {@code null} while there is none (also used by tests). */
    public static Sender.State state() {
        Sender.State state = ShareConnection.state();
        if (state == null && ShareConfig.enabled && MapDirectory.relevantProblem() == Sender.State.WRONG_KEY) return Sender.State.WRONG_KEY;
        return state;
    }

    /**
     * Sends an object request ({@code aktion}, {@code typ}, {@code daten} and so on) to the map server. {@code null} while
     * there is no connection of protocol 4. The answer arrives on the connection thread.
     */
    public static CompletableFuture<JsonObject> object(JsonObject request) {
        Sender s = ShareConnection.sender();
        return s == null || !Members.extended() ? null : s.object(request);
    }

    /** How many columns the map server has taken since sharing started (also used by tests). */
    public static int sentColumns() {
        return ShareConnection.sentColumns();
    }

    /** From noticing the last sent change to the map server's answer (also used by tests). */
    public static long lastMillis() {
        return ShareConnection.lastMillis();
    }

    /** How many changed columns wait to be sent (also used by tests). */
    public static int waiting() {
        return ShareConnection.outbox().size();
    }

    /** How many chunks seen earlier still wait to be compared with the map or sent (also used by tests). */
    public static int chunksWaiting() {
        return MapSync.waiting();
    }

    private static void tick(Minecraft mc) {
        try {
            if (openScreen) {
                openScreen = false;
                mc.setScreenAndShow(new ShareScreen());
            }
            // The mod is switched off: nothing is sent and the map server is not asked either.
            if (!Settings.enabled) {
                if (ShareConnection.sender() != null) stop();
                return;
            }
            if (Whereabouts.recognise(mc)) {
                ShareConnection.allowAgain();
                if (Whereabouts.world() != null) MapDirectory.worldRecognised();
            }
            MapDirectory.updateProblem();
            Line line = ShareConfig.enabled ? Line.parse(ShareConfig.line) : null;
            String address = mc.player == null ? null : currentServer();
            if (address != null && ShareConfig.line.isBlank()) Discovery.tick(address);
            // The map in the game needs the answer of the map server too, even while you do not share yourself.
            Line known = line == null && Settings.view && !Settings.mini ? Line.parse(ShareConfig.line) : line;
            if (known != null && address != null) MapDirectory.askLists(known);
            if (line == null || address == null) {
                if (line == null) ShareStatus.forgetJoin();
                if (ShareConnection.sender() != null) stop();
                return;
            }
            ShareStatus.joinStatus(address);
            // Just arrived in another level (back from the Nether, for example) and not recognised yet: the connection stays,
            // only nothing new is noticed until it is clear that this is still the same world.
            if (ShareConnection.sender() != null && Whereabouts.recognising()) {
                ChangeWatcher.pause();
                return;
            }
            Maps.Found found = ShareConnection.refusedHere() ? null : MapDirectory.resolve(address);
            Worlds.World here = found == null ? null : found.world();
            if (here == null) {
                if (ShareConnection.sender() != null) stop();
                return;
            }
            if (ShareConnection.sender() != null && ShareConnection.elsewhere(here, found.map())) stop();
            if (ShareConnection.sender() == null) ShareConnection.start(line.forMap(found.map()), address, here, found.map());
            Whereabouts.remember(mc, address);
            Sender sender = ShareConnection.sender();
            String sharingMap = ShareConnection.sharingMap();
            // Read before the scope: once comparing may start, what the map server added in its welcome is known.
            int syncing = sender.syncing();
            Worlds.World scope = Members.scope(here);
            ChangeWatcher.resume();
            ChangeWatcher.scope(scope);
            ChangeWatcher.tick(mc);
            Members.tick(mc, sender, scope, sharingMap);
            PlaceReporter.tick(mc, sender, scope);
            // Also while the map server cannot be reached: what is seen now is sent later.
            if (comparing && !Settings.mini) MapSync.tick(mc, sender, ShareConnection.outbox(), scope, syncing);
            if (!Settings.mini) PillarWatcher.share(sender, scope);
            if (!Settings.mini && mc.level != null) Biomes.share(sender, sharingMap, scope, ChangeWatcher.dimension(mc.level));
            ShareConnection.keepNowAndThen();
        } catch (RuntimeException e) {
            MilosMapClient.LOG.error("Map sharing stopped", e);
            Diagnostics.note("SHARE_STOPPED");
            ShareStatus.joinStatus(false);
            stop();
            ShareConfig.enabled = false;
        }
    }

    /** Ob eine verbundene Karte die Welt, in der du stehst, als Lobby kennt (das Team trägt sie ein). */
    public static boolean inLobby() {
        String address = currentServer();
        return ShareConfig.enabled && currentWorld() != null && address != null && MapDirectory.anyLobby(address);
    }

    /** The panel: the next tempo of the surroundings. */
    public static void cycleTempo() {
        ShareConfig.tempo = (ShareConfig.tempo + 1) % ShareConnection.TEMPO.length;
        ShareConfig.save();
        ShareConnection.tempo();
    }

    /** {@code /map position on|off}: takes effect at once. */
    public static void showPosition(boolean on) {
        ShareConfig.position = on;
        ShareConfig.positionTold = true;
        ShareConfig.save();
        PlaceReporter.soon();
        Sender s = ShareConnection.sender();
        if (s != null) s.positions(on);
    }

    /**
     * The line of the map if the shared map may be shown here: a line is set up, the map has said which worlds it takes, and
     * you are in one of them. It does not matter whether you share yourself. {@code null} otherwise.
     */
    public static Line mapHere() {
        Line line = Line.parse(ShareConfig.line);
        String address = currentServer();
        if (line == null || !MapDirectory.knowsWorlds() || address == null) return null;
        String id = MapDirectory.shownMap(address);
        return id == null ? null : line.forMap(id);
    }

    /** The connection that could take an old map now: protocol 4 and a map server that keeps what is outside the areas. */
    static Sender oldMapSender() {
        Sender s = ShareConnection.sender();
        return s != null && ShareConnection.state() == Sender.State.CONNECTED && Members.everywhere() ? s : null;
    }

    /** Whether this is still the connection of the game, also while it is interrupted for a moment. */
    static boolean current(Sender other) {
        return ShareConnection.sender() == other && !other.ended();
    }

    /** What the map server last said about the map that is shown here, as it came. */
    public static String mapAbout() {
        String address = currentServer();
        if (address == null) return "";
        String id = MapDirectory.shownMap(address);
        return id == null ? "" : ShareConfig.worldsFor(id);
    }

    /** {@code /map maps refresh}: fetches the list of maps and the worlds of every map again, then says how it went. */
    public static void refreshCommand() {
        MapDirectory.refreshCommand();
    }

    static void reloadMaps() {
        MapDirectory.refreshLists(Line.parse(ShareConfig.line), true);
    }

    public static void mapsCommand() {
        MapDirectory.mapsCommand();
    }

    /** The maps for the panel's picker. */
    public static List<Maps.Entry> maps() {
        return MapDirectory.mapList();
    }

    /** The map that is active here, for the panel; {@code null} while none applies. */
    public static Maps.Entry activeMap() {
        String address = currentServer();
        if (address == null) return null;
        String id = MapDirectory.shownMap(address);
        if (id == null) return null;
        Maps.Entry e = MapDirectory.entry(id);
        return e != null ? e : new Maps.Entry(id, id);
    }

    /** The world of the map server you are in, with the areas it takes blocks from; {@code null} while it is not known. */
    public static Worlds.World currentMapWorld() {
        String address = currentServer();
        if (address == null || currentWorld() == null) return null;
        Maps.Found found = MapDirectory.resolve(address);
        return found == null ? null : found.world();
    }

    /** The panel's picker: which map the shared map shows; empty means the world decides. */
    public static void pickMap(String id) {
        ShareConfig.mapPick = id;
        ShareConfig.save();
        MapDirectory.askSoon(); // its worlds may not have been asked for yet
    }

    /** Ends the connection, see {@link ShareConnection#stop}. */
    public static void stop() {
        ShareConnection.stop();
    }

    /** The people of the map, for members (see {@link Sender#people}); {@code null} while there is no connection. */
    public static CompletableFuture<JsonObject> people() {
        Sender s = ShareConnection.sender();
        return s == null ? null : s.people();
    }

    public static JsonObject playerSource() {
        Sender s = ShareConnection.sender();
        return s == null ? null : s.playerSource();
    }

    /** Nur für den Spieltest: Recht und Antworten der Verwaltung ohne Verbindung. */
    public static String rightsForTest;
    public static java.util.function.Function<JsonObject, CompletableFuture<JsonObject>> manageForTest;

    /** The right this player has on the shared map: "besitzer", "team" or {@code null}. */
    public static String rights() {
        return rightsForTest != null ? rightsForTest : ShareRights.live();
    }

    /**
     * The right for showing team commands: the live one of the connection, or the last one the map server confirmed for
     * the map of the line. Only ever a display hint: what may really be done is always decided by the map server itself.
     */
    public static String displayRights() {
        String live = rights();
        return live != null ? live : ShareRights.remembered();
    }

    /**
     * A management command for the map server, over the share connection ({@code was} as the server documents it).
     * {@code null} while there is no connection or this player may not manage the map.
     */
    public static CompletableFuture<JsonObject> manage(JsonObject command) {
        if (manageForTest != null) return manageForTest.apply(command);
        Sender s = ShareConnection.sender();
        return s == null || s.rights() == null ? null : s.manage(command);
    }

    /** Die neueste Version, die der Besitzer der Karte nennt, falls sie neuer ist als diese; sonst {@code null}. */
    public static String announcedVersion() {
        return VersionNotice.newerVersion();
    }

    public static void versionCommand() {
        VersionNotice.command();
    }

    /** What the settings screen says about the connection. */
    public static Component status() {
        return ShareStatus.status();
    }

    public static boolean working() {
        return ShareStatus.working();
    }

    /** Called on a background thread when a connection or the automatic join asks who you are. */
    public static Identity identity() {
        return PlayerIdentity.now();
    }

    static void say(Component message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.translatable("milos_map.share.chat", message));
    }
}
