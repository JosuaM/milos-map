package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Zum Ansehen: Alter in Farben, die Spur mit sehr vielen Blöcken, Wegpunkt-Formular, Geister-Wegpunkt und die Marke in der Welt. */
final class BedienungsFehlerScene {
    private BedienungsFehlerScene() {}

    static void run(ClientGameTestContext ctx) {
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("execute as @p at @s run fill ~-30 ~-1 ~-30 ~30 ~-1 ~30 minecraft:grass_block");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 180 10");
            ctx.runOnClient(mc -> {
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
            });
            ctx.waitFor(mc -> MilosMapClient.scannedChunks() >= 20, 1200);
            ctx.waitTicks(40);
            int[] pos = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            ctx.runOnClient(mc -> {
                Settings.ageView = true;
                trail(entries(pos));
                MapScreen.lookAt(pos[0], pos[2], 8);
            });
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(30);
            ctx.takeScreenshot("bedienung-1-alter-spur-nah");
            ctx.runOnClient(mc -> MapScreen.lookAt(pos[0], pos[2], 0.5));
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(20);
            ctx.takeScreenshot("bedienung-2-alter-spur-weit");
            ctx.runOnClient(mc -> {
                Settings.ageView = false;
                trail(null);
                MapScreen.lookAt(pos[0], pos[2], 4);
                Settings.enabled = true;
            });
            // Ein Wegpunkt an deiner Stelle, ein paar Blöcke vor dir.
            ctx.setScreen(() -> new MapScreen("waypoints"));
            ctx.waitTicks(10);
            ctx.takeScreenshot("bedienung-3-wegpunkte");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("map point " + pos[0] + " " + pos[1] + " " + (pos[2] - 8) + " Testpunkt"));
            ctx.waitTicks(30);
            ctx.takeScreenshot("bedienung-4-marke-in-der-welt");
        }
    }

    private static List<Object> entries(int[] pos) {
        try {
            Class<?> type = Class.forName("io.github.josuam.milosmap.trail.History$Entry");
            Constructor<?> make = type.getDeclaredConstructors()[0];
            make.setAccessible(true);
            List<Object> all = new ArrayList<>();
            for (int x = -50; x < 50; x++) {
                for (int z = -50; z < 50; z++) {
                    all.add(make.newInstance("block_setzen", System.currentTimeMillis(), false, null, "overworld",
                            pos[0] + x, pos[1], pos[2] + z, "minecraft:oak_planks", ""));
                }
            }
            return all;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void trail(List<Object> entries) {
        try {
            Method show = Class.forName("io.github.josuam.milosmap.trail.TrailFeature").getDeclaredMethod("show", List.class);
            show.setAccessible(true);
            show.invoke(null, entries);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
