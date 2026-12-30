package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.minimap.MinimapScreen;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Wünsche der Abnahme: Uhrzeit, Himmelsrichtungen, höher/tiefer, Biom an der Maus, die Fragen von {@code /map reset}. */
final class WunschScene {
    private WunschScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1600, 900);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("execute as @p at @s run fill ~-30 ~-1 ~-30 ~30 ~-1 ~30 minecraft:grass_block");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 180 20");
            server.runCommand("execute as @p at @s run summon minecraft:cow ~6 ~ ~-4 {NoAI:1b}");
            server.runCommand("execute as @p at @s run summon minecraft:pig ~-6 ~8 ~-4 {NoAI:1b,NoGravity:1b}");
            server.runCommand("execute as @p at @s run fill ~-2 ~-8 ~6 ~2 ~-6 ~10 minecraft:air");
            server.runCommand("execute as @p at @s run summon minecraft:sheep ~ ~-8 ~8 {NoAI:1b}");
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
                MinimapSettings.reset();
                MinimapSettings.size(200);
                MinimapSettings.compass(true);
                MinimapSettings.realTime(true);
                MinimapSettings.coords(true);
                String[] desert = new String[16];
                java.util.Arrays.fill(desert, "minecraft:desert");
                for (int cx = -1; cx < 1; cx++) for (int cz = -2; cz < 2; cz++) {
                    Biomes.record("overworld", (mc.player.getBlockX() >> 4) + cx, (mc.player.getBlockZ() >> 4) + cz, desert);
                }
            });
            ctx.waitTicks(200);
            ctx.takeScreenshot("wunsch-1-minimap");
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("map reset"));
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("map reset all"));
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("map auto-update on"));
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("map auto-update off"));
            ctx.waitTicks(10);
            ctx.takeScreenshot("wunsch-2-chat");
            for (String tab : new String[] {"form", "show", "creatures", "lines"}) {
                ctx.setScreen(() -> new MinimapScreen(null, tab));
                ctx.waitTicks(5);
                ctx.takeScreenshot("wunsch-3-" + tab);
            }
            ctx.runOnClient(mc -> Settings.setOption("biome_borders", "on"));
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(40);
            ctx.getInput().setCursorPos(ctx.computeOnClient(mc -> mc.getWindow().getScreenWidth() / 2 - 40), ctx.computeOnClient(mc -> mc.getWindow().getScreenHeight() / 2 - 40));
            ctx.waitTicks(20);
            ctx.takeScreenshot("wunsch-4-biom");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.setOption("biome_borders", null);
                MinimapSettings.reset();
                MinimapSettings.on(false);
            });
        }
    }
}
