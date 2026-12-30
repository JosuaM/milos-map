package io.github.josuam.milosmap.test;

import com.google.gson.JsonParser;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import io.github.josuam.milosmap.waypoints.OwnPoints;
import io.github.josuam.milosmap.waypoints.OwnPointsFeature;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.PillarsSelfTest;
import io.github.josuam.milosmap.core.XaeroCaves;
import io.github.josuam.milosmap.core.XaeroImport;
import io.github.josuam.milosmap.share.PillarCells;
import io.github.josuam.milosmap.share.PillarWatcher;
import io.github.josuam.milosmap.share.CaveWatcher;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Sender;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Die echten Blöcke auf der nahen Karte: Häuser mit Fenstern und Dächern aus Treppen und Stufen, ein Glashaus, Zäune, ein Teich, Bäume, ein
 * Keller und eine Höhle; ganz und aufgeschnitten. Aufruf: {@code ./gradlew runClientGameTest -Psaeulen}.
 */
final class SaeulenScene {
    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1920, 1080);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.setScreen(() -> null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> { Settings.enabled = true; Settings.view = true; Settings.save(); });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() > 50, 2400);
            ctx.waitTicks(60);
            int[] p = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            Consumer<String> run = command -> world.getServer().runCommand("execute as @p at @s run " + command);
            dorf(run);
            ctx.waitTicks(60);
            int x = p[0], y = p[1], z = p[2];
            rundgang(ctx, world, x, y, z);
            ctx.waitTicks(200);
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(5);
            double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
            shot(ctx, "saeulen-dorf", 16 / scale, x, z);
            shot(ctx, "saeulen-haus", 40 / scale, x - 14, z + 6);
            shot(ctx, "saeulen-turm", 32 / scale, x + 14, z + 4);
            shot(ctx, "saeulen-beet", 40 / scale, x + 4, z - 22);
            shot(ctx, "saeulen-beet-nah", 72 / scale, x + 1, z - 23);
            shot(ctx, "saeulen-stufen", 48 / scale, x - 4, z - 16);
            shot(ctx, "saeulen-stufen-osten", 96 / scale, x + 2, z - 17);
            shot(ctx, "saeulen-beet-schraeg", 96 / scale, x + 6, z - 21);
            shot(ctx, "saeulen-fackeln-schraeg", 64 / scale, x - 2, z - 18);
            marken(ctx, world, x, y, z, scale);
            for (int cut : new int[] {30, 26, 20, 8}) {
                ctx.runOnClient(mc -> { MapStore.cutY(y + cut); MilosMapClient.pickLayer(Names.CUT); });
                shot(ctx, "saeulen-schnitt-" + cut, 20 / scale, x, z);
            }
            // Was eine Stufe des Reglers je Kachel (512 x 512 Blöcke) kostet: auf einem Hintergrundfaden, nie im Bild.
            ctx.runOnClient(mc -> {
                long[] took = new long[30];
                for (int i = 0; i < took.length; i++) {
                    MapStore.cutY(y + 38 - i);
                    long start = System.nanoTime();
                    MilosMapClient.store().viewRegion(Names.CUT, x >> 9, z >> 9);
                    took[i] = System.nanoTime() - start;
                }
                Arrays.sort(took);
                System.out.println("[SaeulenScene] cutting one tile: median " + took[15] / 100_000 / 10.0 + " ms, longest " + took[29] / 100_000 / 10.0 + " ms");
            });
            ctx.runOnClient(mc -> MilosMapClient.pickLayer(null));
            wieder(ctx, world, x, y, z);
        }
    }

    /** Alles, was auf der Karte liegt, rückt mit ihr mit: Köpfe, Wegpunkte, Auswahl, Gitter. Dazu die Nacht mit Lichtern und die Minimap. */
    private static void marken(ClientGameTestContext ctx, TestSingleplayerContext world, int x, int y, int z, double scale) {
        world.getServer().runCommand("tp @p " + (x + 9) + " " + (y + 42) + " " + (z - 9));
        ctx.runOnClient(mc -> {
            try {
                var own = OwnPointsFeature.class.getDeclaredMethod("points");
                own.setAccessible(true);
                OwnPoints points = (OwnPoints) own.invoke(null);
                points.add("Turmecke", null, "overworld", x + 13, y + 42, z - 5);
                points.add("First", null, "overworld", x - 14, y + 38, z - 5);
                points.add("Teichrand", null, "overworld", x + 1, y + 24, z + 8);
            } catch (IOException | ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            MinimapSettings.grid(true);
            Settings.selection = new int[] {x + 5, z - 13, x + 13, z - 5};
        });
        shot(ctx, "saeulen-marken", 20 / scale, x, z);
        ctx.runOnClient(mc -> { Settings.selection = null; MinimapSettings.grid(false); });
        world.getServer().runCommand("time set 18000");
        shot(ctx, "saeulen-nacht", 16 / scale, x + 4, z - 12);
        // Verschoben: Der Schein der Lichter muss an seinem Block bleiben.
        shot(ctx, "saeulen-nacht-links", 16 / scale, x - 2, z - 15);
        shot(ctx, "saeulen-nacht-rechts", 16 / scale, x + 14, z - 15);
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> {
            MinimapSettings.reset();
            MinimapSettings.on(true);
            MinimapSettings.size(200);
            MinimapSettings.roundness(100);
            MinimapSettings.zoomStep(MinimapSettings.ZOOMS.length - 1);
        });
        ctx.waitTicks(120);
        ctx.takeScreenshot("saeulen-minimap");
        ctx.runOnClient(mc -> MinimapSettings.rotate(true));
        world.getServer().runCommand("tp @p " + (x - 3) + " " + (y + 24) + " " + (z - 5) + " 30 0");
        ctx.waitTicks(120);
        ctx.takeScreenshot("saeulen-minimap-gedreht");
        ctx.runOnClient(mc -> { MinimapSettings.reset(); MinimapSettings.on(false); });
        world.getServer().runCommand("time set 0");
        world.getServer().runCommand("tp @p " + (x - 60) + " " + (y + 30) + " " + (z + 40));
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
    }

    /** Karte aus und wieder an, ohne dass ein Chunk neu geladen wird: Was derweil gebaut wurde, kommt trotzdem dazu, das Bekannte bleibt. */
    private static void wieder(ClientGameTestContext ctx, TestSingleplayerContext world, int x, int y, int z) {
        int cx = x - 14 >> 4, cz = z - 5 >> 4;
        byte[][] before = ctx.computeOnClient(mc -> new byte[][] {own(cx, cz, false), own(cx, cz, true)});
        if (before[0] == null || before[1] == null) throw new AssertionError("The house is not recorded");
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> MilosMapClient.setView(false, false));
        ctx.waitTicks(5);
        world.getServer().runCommand("setblock " + (x - 14) + " " + (y + 39) + " " + (z - 5) + " minecraft:gold_block");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> MilosMapClient.setView(true, false));
        ctx.waitFor(mc -> MilosMapClient.store() != null && own(cx, cz, false) != null && !Arrays.equals(before[0], own(cx, cz, false)), 1200);
        if (!Arrays.equals(before[1], ctx.computeOnClient(mc -> own(cx, cz, true)))) throw new AssertionError("Rooms changed by switching the map off and on");
    }

    private static byte[] own(int cx, int cz, boolean inside) { return MilosMapClient.store().pillars.packed(true, "overworld", cx, cz, inside); }

    private static void dorf(Consumer<String> run) {
        // Boden: Erde und Stein, damit es unter dem Gras etwas gibt.
        run.accept("gamemode spectator @s");
        fill(run, -40, 0, -30, 40, 19, 30, "stone");
        fill(run, -40, 20, -30, 40, 22, 30, "dirt");
        fill(run, -40, 23, -30, 40, 23, 30, "grass_block");
        fill(run, -20, 23, -10, -8, 23, 0, "dirt"); // unter dem Haus würde Gras von selbst zu Erde, mitten in der Prüfung
        // Haus: Steinziegel, Fachwerk, Glasfenster, Satteldach aus Treppen, Keller.
        fill(run, -20, 24, -10, -8, 27, 0, "stone_bricks hollow");
        fill(run, -20, 28, -10, -8, 31, 0, "spruce_planks hollow");
        fill(run, -17, 25, 0, -15, 26, 0, "glass");
        fill(run, -13, 29, 0, -11, 30, 0, "glass");
        fill(run, -8, 25, -7, -8, 26, -4, "glass_pane");
        fill(run, -11, 24, 0, -11, 25, 0, "air");
        fill(run, -19, 24, -9, -9, 24, -1, "oak_planks");
        fill(run, -18, 25, -8, -15, 25, -5, "red_carpet");
        fill(run, -10, 25, -9, -10, 26, -9, "bookshelf");
        run.accept("setblock ~-11 ~24 ~0 minecraft:oak_door[half=lower,facing=south] strict");
        run.accept("setblock ~-11 ~25 ~0 minecraft:oak_door[half=upper,facing=south] strict");
        for (int i = 0; i <= 5; i++) {
            fill(run, -21, 32 + i, -11 + i, -7, 32 + i, -11 + i, "dark_oak_stairs[facing=south]");
            fill(run, -21, 32 + i, 1 - i, -7, 32 + i, 1 - i, "dark_oak_stairs[facing=north]");
            if (i < 5) { fill(run, -20, 32 + i, -10 + i, -20, 32 + i, -i, "spruce_planks"); fill(run, -8, 32 + i, -10 + i, -8, 32 + i, -i, "spruce_planks"); }
        }
        fill(run, -21, 38, -5, -7, 38, -5, "dark_oak_slab");
        fill(run, -18, 17, -8, -10, 21, -2, "air");
        fill(run, -18, 16, -8, -10, 16, -2, "cobblestone");
        fill(run, -12, 17, -6, -12, 24, -6, "air");
        // Turm mit flachem Stufendach und Zaun oben.
        fill(run, 6, 24, -12, 12, 40, -6, "bricks hollow");
        fill(run, 5, 41, -13, 13, 41, -5, "smooth_stone_slab");
        fill(run, 6, 42, -12, 12, 42, -12, "oak_fence");
        fill(run, 6, 42, -6, 12, 42, -6, "oak_fence");
        fill(run, 9, 30, -6, 9, 34, -6, "glass");
        // Glashaus mit Beeten.
        fill(run, 18, 24, -10, 28, 28, -2, "glass hollow");
        fill(run, 19, 23, -9, 27, 23, -3, "farmland");
        fill(run, 19, 24, -9, 27, 24, -3, "wheat[age=7]");
        // Teich, Klippe, Zaun, Bäume.
        fill(run, 2, 20, 8, 14, 23, 18, "water");
        fill(run, 22, 24, 8, 34, 33, 22, "stone");
        fill(run, 24, 34, 10, 34, 34, 22, "grass_block");
        fill(run, -6, 24, 4, -6, 24, 18, "oak_fence");
        for (int[] t : new int[][] {{-30, -20}, {-32, 8}, {-22, 14}, {-12, 18}, {-28, -8}, {34, -20}, {30, 2}}) {
            run.accept("place feature minecraft:" + (t[0] % 3 == 0 ? "birch" : "oak") + " ~" + t[0] + " ~24 ~" + t[1]);
        }
        beet(run);
        // Eine Höhle mit Lava unter der Klippe.
        fill(run, 18, 4, 6, 32, 10, 20, "air");
        fill(run, 20, 3, 8, 26, 3, 14, "lava");
        fill(run, 28, 4, 10, 29, 9, 11, "stone");
    }

    /** Kleinzeug ohne feste Form: Blumen, Felder, Fackeln, Laternen, Lagerfeuer, Zäune, Scheiben und Grasstufen. */
    private static void beet(Consumer<String> run) {
        String[] blumen = {"poppy", "dandelion", "cornflower", "allium", "oxeye_daisy", "short_grass", "fern", "oak_sapling", "dead_bush"};
        for (int i = 0; i < blumen.length - 1; i++) fill(run, -4 + 2 * i, 24, -28, -4 + 2 * i, 24, -27, blumen[i]);
        for (int i = 0; i < 3; i++) {
            run.accept("setblock ~" + (13 + 2 * i) + " ~24 ~-27 minecraft:sunflower[half=lower] strict");
            run.accept("setblock ~" + (13 + 2 * i) + " ~25 ~-27 minecraft:sunflower[half=upper] strict");
        }
        fill(run, -4, 23, -25, 4, 23, -23, "farmland[moisture=7]");
        for (int age = 0; age <= 7; age++) fill(run, -4 + age, 24, -25, -4 + age, 24, -24, "wheat[age=" + age + "]");
        for (int age = 0; age <= 4; age++) run.accept("setblock ~" + (-4 + 2 * age) + " ~24 ~-23 minecraft:pumpkin_stem[age=" + (age + 3) + "] strict");
        for (int i = 0; i < 4; i++) run.accept("setblock ~" + (7 + 2 * i) + " ~24 ~-24 minecraft:torch");
        run.accept("setblock ~15 ~24 ~-24 minecraft:soul_torch");
        run.accept("setblock ~17 ~24 ~-24 minecraft:lantern");
        run.accept("setblock ~7 ~24 ~-21 minecraft:campfire");
        run.accept("setblock ~10 ~24 ~-21 minecraft:soul_campfire");
        run.accept("setblock ~13 ~24 ~-21 minecraft:campfire[lit=false]");
        // Zaun mit Ecke und eine sehr hohe Scheibenwand.
        fill(run, -4, 24, -19, 4, 24, -19, "oak_fence");
        fill(run, 4, 24, -19, 4, 24, -16, "oak_fence");
        fill(run, 7, 24, -18, 11, 45, -18, "glass_pane");
        fill(run, 13, 24, -18, 17, 30, -18, "white_stained_glass_pane");
        // Grasstufen: die Seiten der Grasblöcke.
        for (int i = 1; i <= 4; i++) fill(run, -16 + 2 * i, 24, -20, -15 + 2 * i, 23 + i, -15, "grass_block");
    }

    private static void rundgang(ClientGameTestContext ctx, TestSingleplayerContext world, int x, int y, int z) {
        // Einmal durch Haus, Keller und Höhle gehen: nur was jemand gesehen hat, steht im Schnitt.
        for (int[] at : new int[][] {{-14, 26, -5}, {-14, 18, -5}, {24, 6, 12}, {9, 26, -9}, {-60, 30, 40}}) {
            world.getServer().runCommand("tp @p " + (x + at[0]) + " " + (y + at[1]) + " " + (z + at[2]));
            ctx.waitTicks(150);
        }
    }

    /**
     * -Pe2e -Psaeulen mit -PmapShareLine (daneben {@code <Datei>.owner}): dasselbe Dorf über einen Kartenserver auf diesem Rechner.
     * Ohne Ausweis gibt es nur außen, Mitglieder bekommen auch innen; ein neuer Block kommt live zurück.
     */
    static void server(ClientGameTestContext ctx, Path lineFile) {
        int x = 8512, z = -18240;
        String line, owner;
        try {
            line = Files.readString(lineFile).trim();
            owner = Files.readString(lineFile.resolveSibling(lineFile.getFileName() + ".owner")).trim();
        } catch (IOException e) {
            throw new AssertionError("Cannot read the line file");
        }
        URI map = URI.create(line.substring(0, line.indexOf('#')).replaceAll("/$", ""));
        Fenster.size(ctx, 1920, 1080);
        ShareClient.keeping(false);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            Consumer<String> run = command -> world.getServer().runCommand("execute as @p at @s run " + command);
            run.accept("gamemode spectator @s");
            world.getServer().runCommand("tp @p " + x + " -60 " + z);
            ctx.waitTicks(100);
            int y = ctx.computeOnClient(mc -> mc.player.getBlockY());
            dorf(run);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.save();
                ShareClient.share(true, line);
            });
            ctx.waitFor(mc -> ShareClient.state() == Sender.State.CONNECTED && Members.role() != null, 1200);
            String me = ctx.computeOnClient(mc -> mc.getUser().getProfileId().toString().replace("-", ""));
            CaveScene.manage(map, owner, "{\"was\":\"besitzer\",\"uuid\":\"" + me + "\"}");
            ctx.runOnClient(mc -> ShareClient.stop());
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> ShareClient.share(true, line));
            ctx.waitFor(mc -> CaveWatcher.available(), 1200);
            rundgang(ctx, world, x, y, z);
            // Das Haus steht im Chunk 531/-1141.
            int cx = x - 14 >> 4, cz = z - 5 >> 4;
            world.getServer().runCommand("tp @p " + x + " " + (y + 60) + " " + z);
            ctx.setScreen(MapScreen::new);
            ctx.waitFor(mc -> SharedMap.live(), 900);
            ctx.waitTicks(5);
            double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
            ctx.runOnClient(mc -> MapScreen.lookAt(x, z, 20 / scale));
            ctx.waitFor(mc -> net(cx, cz, false) != null, 1200);
            String open = get(map + "/saeulen", null), member = get(map + "/saeulen", ctx.computeOnClient(mc -> Members.access().token()));
            System.out.println("[SaeulenScene] public " + open + "\n[SaeulenScene] member " + member);
            if (inside(open) != 0) throw new AssertionError("Without a member's token the map server names rooms and caves");
            if (inside(member) == 0) throw new AssertionError("Rooms and caves did not reach the map server");
            ctx.waitFor(mc -> net(cx, cz, true) != null, 1200);
            ctx.runOnClient(mc -> { MapStore.cutY(y + 26); MilosMapClient.pickLayer(Names.CUT); });
            shot(ctx, "saeulen-server-schnitt", 20 / scale, x, z);
            byte[] before = ctx.computeOnClient(mc -> net(cx, cz, false));
            world.getServer().runCommand("setblock " + (x - 14) + " " + (y + 39) + " " + (z - 5) + " minecraft:gold_block");
            long start = System.currentTimeMillis();
            ctx.waitFor(mc -> !Arrays.equals(before, net(cx, cz, false)), 2400);
            System.out.println("[SaeulenScene] a new block came back after " + (System.currentTimeMillis() - start) + " ms");
            ctx.runOnClient(mc -> MilosMapClient.pickLayer(null));
            ctx.waitTicks(200);
            shot(ctx, "saeulen-server-oben", 20 / scale, x, z);
            // Nah heran: dieselben Stellen zeigt die Webseite zum Vergleich.
            shot(ctx, "saeulen-server-haus", 40 / scale, x - 14, z + 6);
            shot(ctx, "saeulen-server-turm", 32 / scale, x + 14, z + 4);
            shot(ctx, "saeulen-server-beet", 72 / scale, x + 1, z - 23);
            shot(ctx, "saeulen-server-stufen", 96 / scale, x + 2, z - 17);
            shot(ctx, "saeulen-server-insel", 20 / scale, 8200, -18100);
            xaero(ctx, world, x, y, z, scale);
        } finally {
            ShareConfig.line = "";
            ShareConfig.enabled = false;
            ShareConfig.save();
        }
    }

    /** Eine Höhle, die nur Xaero kennt: Der Import bringt sie auf die eigene Karte und zum Kartenserver, das Gesehene bleibt. */
    private static void xaero(ClientGameTestContext ctx, TestSingleplayerContext world, int x, int y, int z, double scale) {
        int cx = x >> 4, cz = z >> 4, floor = y + 8;
        // Verschlossen und nie gesehen, aber wirklich da: Einen Boden mitten im Fels nimmt die Mod beim nächsten Blick wieder heraus.
        world.getServer().runCommand("fill " + (x + 3) + " " + (floor + 1) + " " + (z + 2) + " " + (x + 12) + " " + (floor + 4) + " " + (z + 13) + " minecraft:air");
        world.getServer().runCommand("fill " + (x + 10) + " " + floor + " " + (z + 2) + " " + (x + 12) + " " + floor + " " + (z + 13) + " minecraft:air");
        ctx.waitTicks(300);
        if (ctx.computeOnClient(mc -> xaeroFloor(own(cx, cz, true), floor))) throw new AssertionError("The closed cave is known without Xaero");
        byte[] house = ctx.computeOnClient(mc -> own(x - 14 >> 4, z - 5 >> 4, true));
        MapStore store = ctx.computeOnClient(mc -> MilosMapClient.store());
        try {
            Path profiles = Files.createTempDirectory("milosmap-xaero");
            String server = store.root().getFileName().toString().substring("server_".length());
            Path layer = profiles.resolve("eins/xaero/world-map/Multiplayer_" + server + "/null/mw$1/caves/" + (floor >> 4) + "/" + (x >> 9) + "_" + (z >> 9) + ".zip");
            int[] floors = new int[10 * 12 * 3];
            for (int i = 0; i < 120; i++) { floors[i * 3] = 3 + i % 10; floors[i * 3 + 1] = 2 + i / 10; floors[i * 3 + 2] = floor - (i % 10 > 6 ? 1 : 0); }
            PillarsSelfTest.layer(layer, (x & 511) / 64 << 4 | (z & 511) / 64, floors);
            if (!Files.exists(store.root().resolve(XaeroImport.TINTS))) Files.write(store.root().resolve(XaeroImport.TINTS), java.util.List.of());
            var run = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return XaeroCaves.run(store, profiles, "mw$1", PillarCells::cells, (done, total, text) -> { });
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            ctx.waitFor(mc -> run.isDone(), 1200);
            if (run.join() != 1) throw new AssertionError("Xaero's cave was not taken: " + run.join());
        } catch (Exception e) {
            throw new AssertionError("Xaero's cave", e);
        }
        ctx.runOnClient(mc -> { PillarWatcher.imported(); MapScreen.lookAt(x + 8, z + 8, 40 / scale); });
        ctx.waitFor(mc -> xaeroFloor(net(cx, cz, true), floor), 2400);
        if (!ctx.computeOnClient(mc -> xaeroFloor(own(cx, cz, true), floor))) throw new AssertionError("Xaero's cave is not on the own map");
        if (!Arrays.equals(house, ctx.computeOnClient(mc -> own(x - 14 >> 4, z - 5 >> 4, true)))) throw new AssertionError("The import changed a room the mod had seen");
        ctx.runOnClient(mc -> { MapStore.cutY(floor + 3); MilosMapClient.pickLayer(Names.CUT); });
        shot(ctx, "saeulen-server-xaero", 40 / scale, x + 8, z + 8);
        System.out.println("[SaeulenScene] Xaero's cave floor reached the map server and is shown");
    }

    private static boolean xaeroFloor(byte[] packed, int floor) {
        try {
            if (packed != null) for (var r : io.github.josuam.milosmap.core.Pillars.decode(packed).columns()[5 << 4 | 5]) if (r.top() == floor) return true;
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return false;
    }

    private static byte[] net(int cx, int cz, boolean inside) { return MilosMapClient.store().pillars.packed(false, "overworld", cx, cz, inside); }

    private static long inside(String index) {
        long sum = 0;
        for (var r : JsonParser.parseString(index).getAsJsonObject().getAsJsonObject("r").getAsJsonObject("overworld").entrySet()) sum += r.getValue().getAsJsonArray().get(1).getAsLong();
        return sum;
    }

    private static String get(String address, String token) {
        try (HttpClient http = HttpClient.newHttpClient()) {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address));
            if (token != null) request.header("Authorization", "Bearer " + token);
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString()).body();
        } catch (IOException | InterruptedException e) {
            throw new AssertionError("The test map server does not answer: " + e);
        }
    }

    private static void fill(Consumer<String> run, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
        boolean hollow = block.endsWith(" hollow");
        String name = hollow ? block.substring(0, block.length() - 7) : block;
        // Höchstens 32768 Blöcke je Befehl.
        for (int y = y1; y <= y2; y += hollow ? y2 - y1 + 1 : 4) {
            int to = hollow ? y2 : Math.min(y2, y + 3);
            run.accept("fill ~" + x1 + " ~" + y + " ~" + z1 + " ~" + x2 + " ~" + to + " ~" + z2 + " minecraft:" + name + (hollow ? " hollow" : ""));
        }
    }

    private static void shot(ClientGameTestContext ctx, String name, double zoom, double x, double z) {
        ctx.runOnClient(mc -> MapScreen.lookAt(x, z, zoom));
        ctx.waitTicks(100);
        ctx.takeScreenshot(name);
    }
}
