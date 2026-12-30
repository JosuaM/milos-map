package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Pillars;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Höhlen unter dir, in denen du nie warst: Du stehst nur oben. Die eigene Karte muss sie trotzdem kennen und im Schnitt zeigen; in das,
 * was der Kartenserver bekäme, gehören sie nicht.
 */
final class TiefScene {
    private TiefScene() {}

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
            server.runCommand("fill -32 " + y + " -32 31 " + (y + 7) + " 31 minecraft:stone");
            server.runCommand("fill -32 " + (y + 8) + " -32 31 " + (y + 15) + " 31 minecraft:stone");
            server.runCommand("fill -32 " + (y + 16) + " -32 31 " + (y + 19) + " 31 minecraft:stone");
            // Ein Gang und eine Halle ganz ohne Zugang, weit unter den Füßen.
            server.runCommand("fill -24 " + (y + 4) + " -2 20 " + (y + 7) + " 1 minecraft:air");
            server.runCommand("fill 4 " + (y + 4) + " -20 18 " + (y + 9) + " -8 minecraft:air");
            server.runCommand("fill 10 " + (y + 4) + " -14 11 " + (y + 4) + " -13 minecraft:diamond_block");
            server.runCommand("tp @a 0 " + (y + 20) + " 0 180 30");
            // Das Aufzeichnen läuft im Hintergrund nach, bis alles Geladene da ist.
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.store().pillars.all("overworld", 0, -1) != null
                    && MilosMapClient.store().pillars.all("overworld", -2, 0) != null, 2400);
            ctx.runOnClient(mc -> {
                var pillars = MilosMapClient.store().pillars;
                Pillars.Run[] hall = pillars.view(Names.CUT + (y + 8)).all(12, -12);
                if (hall == null || java.util.Arrays.stream(hall).noneMatch(r -> r.top() == y + 3)) throw new AssertionError("Halle unter dir fehlt");
                if (pillars.unsent("overworld", 0, -1, true) != null) throw new AssertionError("Unbesuchte Höhle ginge an den Kartenserver");
            });
            // Auch was sich danach ändert, kommt nach: ein weiterer Raum, erst jetzt ausgehoben.
            ctx.waitTicks(100);
            server.runCommand("fill 2 " + (y + 4) + " 6 9 " + (y + 7) + " 12 minecraft:air");
            ctx.waitFor(mc -> {
                Pillars.Run[] room = MilosMapClient.store().pillars.view(Names.CUT + (y + 8)).all(5, 9);
                return room != null && java.util.Arrays.stream(room).anyMatch(r -> r.top() == y + 3);
            }, 2400);
            ctx.runOnClient(mc -> {
                MapStore.cutY(y + 8);
                MilosMapClient.pickLayer(Names.CUT);
                MapScreen.lookAt(0, -6, 6.0 / mc.getWindow().getGuiScale());
            });
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(150);
            ctx.takeScreenshot("tief-schnitt");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> MilosMapClient.pickLayer(null));
        }
        System.out.println("[Tief] Höhlen unter dir stehen auf der eigenen Karte, ohne hinauszugehen");
    }
}
