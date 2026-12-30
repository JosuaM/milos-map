package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import io.github.josuam.milosmap.radar.Radar;
import io.github.josuam.milosmap.minimap.MinimapScreen;
import io.github.josuam.milosmap.radar.RadarSettings;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Kreaturen auf Minimap und Karte, ihre Einstellungen, und was ein Server davon verbietet. */
final class RadarScene {
    private RadarScene() {}

    private static final String[] MOBS = {"cow", "pig", "sheep", "chicken", "villager", "wolf", "cat", "horse", "zombie", "skeleton",
            "creeper", "spider", "enderman", "slime", "iron_golem", "bee", "squid", "piglin"};

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1600, 900);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("execute as @p at @s run fill ~-30 ~-1 ~-30 ~30 ~-1 ~30 minecraft:grass_block");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 180 8");
            for (int i = 0; i < MOBS.length; i++) {
                server.runCommand("execute at @p run summon minecraft:" + MOBS[i] + " ~" + (i % 6 * 5 - 12) + " ~ ~" + (i / 6 * 5 - 14)
                        + " {NoAI:1b,PersistenceRequired:1b,Silent:1b,Rotation:[0f,0f]}");
            }
            server.runCommand("execute at @p run summon minecraft:item ~4 ~ ~6 {Item:{id:\"minecraft:diamond\",count:1}}");
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
                MinimapSettings.reset();
                MinimapSettings.size(200);
                MinimapSettings.zoomStep(8);
                RadarSettings.on(true);
                for (RadarSettings.Kind kind : RadarSettings.Kind.values()) RadarSettings.shows(kind, true);
            });
            ctx.waitFor(mc -> MilosMapClient.scannedChunks() >= 20, 1200);
            ctx.waitTicks(100);
            expect(ctx, MOBS.length + 1);
            ctx.takeScreenshot("kreaturen-minimap");
            ctx.setScreen(() -> new MapScreen());
            ctx.waitTicks(60);
            ctx.takeScreenshot("kreaturen-karte");
            ctx.setScreen(() -> new MinimapScreen(null, "creatures"));
            ctx.waitTicks(10);
            ctx.takeScreenshot("kreaturen-einstellungen");
            ctx.setScreen(() -> null);

            say(world, ServerRules.code("milonomonsters"));
            ctx.waitTicks(10);
            if (ctx.computeOnClient(mc -> Radar.around().stream().anyMatch(s -> s.kind() == RadarSettings.Kind.MONSTERS)))
                throw new AssertionError("Monsters although the server forbids them");
            say(world, ServerRules.code("fairxaero"));
            ctx.waitTicks(10);
            expect(ctx, 0);
            ctx.setScreen(() -> new MinimapScreen(null, "creatures"));
            ctx.waitTicks(10);
            ctx.takeScreenshot("kreaturen-gesperrt");
            ctx.setScreen(() -> null);
            say(world, ServerRules.code("miloreset") + ServerRules.code("milonominimap"));
            ctx.waitTicks(20);
            expect(ctx, MOBS.length + 1);
            ctx.takeScreenshot("kreaturen-ohne-minimap");
            say(world, ServerRules.code("miloreset"));
            ctx.waitTicks(10);
            heads(ctx, world);
            ctx.runOnClient(mc -> MinimapSettings.reset());
        }
    }

    /**
     * Die Köpfe groß zum Ansehen: die Spielarten von Kuh, Schwein und Huhn (eigene Modelle), Schaf mit beiden Augen gleich
     * breit, dazu die übrigen. Auf der gedrehten Minimap und auf der Karte.
     */
    private static void heads(ClientGameTestContext ctx, TestSingleplayerContext world) {
        var server = world.getServer();
        server.runCommand("kill @e[type=!player]");
        String[] shown = {"cow", "cow {warm}", "cow {cold}", "sheep", "pig", "pig {warm}", "pig {cold}", "chicken", "chicken {warm}",
                "chicken {cold}", "mooshroom", "wolf", "cat", "horse", "rabbit", "fox", "goat", "llama", "villager", "zombie", "creeper",
                "axolotl", "frog", "panda", "salmon", "tropical_fish", "pufferfish", "zombie_nautilus"};
        ctx.waitTicks(30);
        for (int i = 0; i < shown.length; i++) {
            String[] mob = shown[i].split(" ");
            String variant = mob.length > 1 ? "variant:\"minecraft:" + mob[1].substring(1, mob[1].length() - 1) + "\"," : "";
            server.runCommand("execute at @p run summon minecraft:" + mob[0] + " ~" + (i % 7 * 3 - 9) + " ~ ~" + (i / 7 * 3 - 5)
                    + " {" + variant + "NoAI:1b,PersistenceRequired:1b,Silent:1b}");
        }
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            MinimapSettings.size(300);
            MinimapSettings.zoomStep(10);
            RadarSettings.size(RadarSettings.SIZE_MOST);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("kreaturen-koepfe-minimap");
        ctx.setScreen(() -> new MapScreen());
        ctx.getInput().scroll(20);
        ctx.waitTicks(40);
        ctx.takeScreenshot("kreaturen-koepfe-karte");
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> RadarSettings.size(RadarSettings.SIZE_MOST));
    }

    private static void say(TestSingleplayerContext world, String codes) {
        world.getServer().runCommand("tellraw @a {text:\"" + codes + "\"}");
    }

    private static void expect(ClientGameTestContext ctx, int count) {
        int found = ctx.computeOnClient(mc -> Radar.around().size());
        if (found != count) throw new AssertionError("Creatures: " + found + " instead of " + count);
    }
}
