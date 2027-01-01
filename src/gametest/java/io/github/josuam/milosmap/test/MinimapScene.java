package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import io.github.josuam.milosmap.waypoints.Marks;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Die Minimap in drei Formen, ihre Einstellungen und die Markierungen in der Welt. */
final class MinimapScene {
    private MinimapScene() {}

    static void run(ClientGameTestContext ctx) {
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("execute as @p at @s run fill ~-30 ~-1 ~-30 ~30 ~-1 ~30 minecraft:grass_block");
            server.runCommand("execute as @p at @s run fill ~-22 ~-1 ~5 ~-6 ~-1 ~20 minecraft:water");
            server.runCommand("execute as @p at @s run fill ~6 ~ ~-18 ~14 ~4 ~-10 minecraft:bricks");
            server.runCommand("execute as @p at @s run fill ~10 ~-1 ~8 ~24 ~-1 ~12 minecraft:sand");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 180 8");
            ctx.runOnClient(mc -> {
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
                MinimapSettings.reset();
            });
            ctx.waitFor(mc -> MilosMapClient.scannedChunks() >= 20, 1200);
            ctx.waitTicks(80);
            int[] pos = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            ctx.runOnClient(mc -> {
                SharedMap.playersForTest(List.of(new SharedMap.Player("Ava", "overworld", pos[0] + 12, pos[2] + 6, false),
                        new SharedMap.Player("Ben", "overworld", pos[0] - 900, pos[2] + 30, false)));
                Marks.useForTest(List.of(new Marks.Mark(pos[0] - 6, pos[1], pos[2] - 24, "Bahnhof", 0xFF55FF55, false, "a"),
                        new Marks.Mark(pos[0] + 10, pos[1] + 5, pos[2] - 14, "Ziegelhaus", 0xFFFFAA00, false, "a"),
                        new Marks.Mark(pos[0] + 700, null, pos[2] + 300, "Fern", 0xFF5555FF, false, "a"),
                        new Marks.Mark(pos[0] + 2, pos[1], pos[2] - 9, "Josua", 0xFFB03030, true, "")));
            });
            ctx.waitTicks(40);
            ctx.takeScreenshot("minimap-default");
            ctx.runOnClient(mc -> {
                MinimapSettings.roundness(100);
                MinimapSettings.thickness(6);
                MinimapSettings.size(120);
                MinimapSettings.zoomStep(6);
            });
            ctx.waitTicks(40);
            ctx.takeScreenshot("minimap-round");
            ctx.runOnClient(mc -> {
                MinimapSettings.roundness(0);
                MinimapSettings.thickness(2);
                MinimapSettings.zoomStep(1);
                MinimapSettings.place(0, 1);
            });
            ctx.waitTicks(40);
            ctx.takeScreenshot("minimap-square");
            ctx.runOnClient(mc -> {
                MinimapSettings.reset();
                mc.player.connection.sendCommand("map minimap");
            });
            ctx.waitTicks(20);
            ctx.takeScreenshot("minimap-settings");
            for (String tab : new String[] {"show", "lines", "keys"}) {
                ctx.setScreen(() -> new io.github.josuam.milosmap.minimap.MinimapScreen(null, tab));
                ctx.waitTicks(5);
                ctx.takeScreenshot("minimap-settings-" + tab);
            }
            ctx.setScreen(() -> new MapScreen("settings"));
            ctx.waitTicks(10);
            ctx.takeScreenshot("minimap-panel");
            ctx.setScreen(() -> null);
            rooms(ctx, server);
            ctx.runOnClient(mc -> {
                Marks.useForTest(null);
                SharedMap.playersForTest(List.of());
                MinimapSettings.on(false);
            });
        }
        System.out.println("[MinimapTest] Minimap and world markers drawn");
    }

    /** Ein Haus um dich: räumliche Minimap, eingerasteter Höhenregler, der den Raum aufschneidet, Erze und Kisten verboten. */
    private static void rooms(ClientGameTestContext ctx, net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
        server.runCommand("execute as @p at @s run fill ~-6 ~ ~-6 ~6 ~4 ~6 minecraft:oak_planks hollow");
        server.runCommand("execute as @p at @s run fill ~-5 ~ ~-6 ~5 ~3 ~-6 minecraft:oak_planks");
        server.runCommand("execute as @p at @s run fill ~-6 ~-1 ~-6 ~6 ~-1 ~6 minecraft:smooth_stone");
        server.runCommand("execute as @p at @s run fill ~-5 ~ ~-5 ~-2 ~ ~-5 minecraft:chest");
        server.runCommand("execute as @p at @s run fill ~2 ~ ~-5 ~5 ~ ~-5 minecraft:bookshelf");
        server.runCommand("execute as @p at @s run fill ~3 ~-1 ~8 ~6 ~-1 ~10 minecraft:diamond_ore");
        server.runCommand("execute as @p at @s run fill ~-6 ~ ~8 ~-3 ~ ~8 minecraft:chest");
        ctx.runOnClient(mc -> {
            Marks.useForTest(null);
            SharedMap.playersForTest(List.of());
            MinimapSettings.reset();
            MinimapSettings.size(140);
            MinimapSettings.zoomStep(MinimapSettings.ZOOMS.length - 1);
        });
        ctx.waitTicks(100);
        ctx.takeScreenshot("raum-1-minimap-3d");
        ctx.runOnClient(mc -> {
            MinimapSettings.roundness(100);
            MinimapSettings.rotate(true);
        });
        ctx.waitTicks(40);
        ctx.takeScreenshot("raum-2-minimap-rund");
        ctx.runOnClient(mc -> {
            MinimapSettings.on(false);
            MapScreen.lookAt(mc.player.getBlockX(), mc.player.getBlockZ(), 6);
        });
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(60);
        ctx.takeScreenshot("raum-3-karte-dach");
        double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        // Höhenfeld oben links öffnen, dann den Kopf neben dem Regler anklicken.
        int height = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        int width = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        int eye = ctx.computeOnClient(mc -> (int) Math.floor(mc.player.getEyeY()));
        click(ctx, 16 * scale, 38 * scale);
        ctx.waitTicks(5);
        ctx.takeScreenshot("raum-4-regler");
        int track = Math.max(120, Math.min(220, height - 96));
        int knob = (height - track) / 2 + 20 + (319 - Math.max(-64, Math.min(319, eye))) * (track - 26) / 383;
        click(ctx, (Math.max(66, width / 2 - 10) + 27) * scale, knob * scale);
        ctx.waitTicks(3);
        if (!ctx.computeOnClient(mc -> Settings.followHeight())) throw new AssertionError("Der Kopf neben dem Regler rastet nicht ein");
        ctx.waitTicks(100);
        ctx.takeScreenshot("raum-5-eingerastet");
        int cut = ctx.computeOnClient(mc -> io.github.josuam.milosmap.core.MapStore.cutY() - mc.player.getBlockY());
        System.out.println("[MinimapTest] room is cut " + cut + " above the feet");
        if (cut != 3) throw new AssertionError("Die Höhe folgt nicht knapp unter die Decke: " + cut);
        server.runCommand("tellraw @a {\"text\":\"" + rule("milonoores") + rule("milonochests") + "\"}");
        ctx.waitTicks(80);
        ctx.takeScreenshot("raum-6-ohne-erze-kisten");
        ctx.runOnClient(mc -> Settings.followHeight(false));
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("map"));
        ctx.waitTicks(60);
        ctx.takeScreenshot("raum-7-oberflaeche-ohne");
        server.runCommand("tellraw @a {\"text\":\"" + rule("miloreset") + "\"}");
        ctx.setScreen(() -> null);
        ctx.waitTicks(20);
    }

    private static String rule(String word) {
        StringBuilder code = new StringBuilder();
        for (char c : word.toCharArray()) code.append("\\u00a7").append(c);
        return code.toString();
    }

    private static void click(ClientGameTestContext ctx, double x, double y) {
        ctx.getInput().setCursorPos(x, y);
        ctx.waitTicks(2);
        ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
    }
}
