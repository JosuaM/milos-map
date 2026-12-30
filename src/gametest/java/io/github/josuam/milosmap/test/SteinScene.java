package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.Settings;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Bilder zum Ansehen der Beleuchtung: Stein in Stufen, mit Wänden nach allen Seiten, einer Grube und einem Unterstand. */
final class SteinScene {
    private SteinScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1280, 720);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
            });
            int y = ctx.computeOnClient(mc -> mc.player.getBlockY());
            server.runCommand("tp @a -30 " + y + " 0 180 30");
            ctx.waitTicks(40);
            server.runCommand("fill -24 " + (y - 1) + " -16 24 " + (y - 1) + " 16 minecraft:stone");
            // Stufen nach Osten ansteigend, dann ein Klotz, eine Grube und ein Dach auf Stützen.
            for (int i = 0; i < 6; i++) server.runCommand("fill " + (-20 + i * 3) + " " + y + " -12 " + (-18 + i * 3) + " " + (y + i) + " -6 minecraft:stone");
            server.runCommand("fill 4 " + y + " -10 10 " + (y + 5) + " -4 minecraft:stone");
            server.runCommand("fill -14 " + (y - 1) + " 2 -8 " + (y - 1) + " 8 minecraft:air");
            server.runCommand("fill -14 " + (y - 4) + " 2 -8 " + (y - 4) + " 8 minecraft:stone");
            server.runCommand("fill 2 " + (y + 3) + " 3 10 " + (y + 3) + " 9 minecraft:stone");
            server.runCommand("fill 2 " + y + " 3 2 " + (y + 2) + " 3 minecraft:stone");
            server.runCommand("fill 10 " + y + " 9 10 " + (y + 2) + " 9 minecraft:stone");
            ctx.waitTicks(300);
            for (int pixels : new int[] {4, 10, 24}) {
                ctx.runOnClient(mc -> MapScreen.lookAt(-2, 0, (double) pixels / mc.getWindow().getGuiScale()));
                ctx.setScreen(MapScreen::new);
                ctx.waitTicks(100);
                ctx.takeScreenshot("stein-" + pixels);
                ctx.setScreen(() -> null);
            }
        }
    }
}
