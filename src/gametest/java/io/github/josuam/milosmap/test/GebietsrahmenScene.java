package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.share.core.Worlds;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Der Rahmen eines Gebiets liegt genau um seine Blöcke: Rote Wolle steht an zwei Ecken, der grüne Rahmen läuft außen daran
 * entlang (bei zwei Zoomstufen, auch um einen Bruchteil verschoben). Aufruf: {@code ./gradlew runClientGameTest -Pszene=Gebietsrahmen}.
 */
final class GebietsrahmenScene {
    private GebietsrahmenScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1280, 720);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.save();
            });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() > 50, 2400);
            int[] p = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            int x1 = p[0] - 20, z1 = p[2] - 14, x2 = p[0] + 19, z2 = p[2] + 13;
            server.runCommand("setblock " + x1 + " " + (p[1] - 1) + " " + z1 + " red_wool");
            server.runCommand("setblock " + x2 + " " + (p[1] - 1) + " " + z2 + " red_wool");
            ctx.waitTicks(100);
            ctx.runOnClient(mc -> {
                Settings.setOption("areas.frames", "on");
                MapScreen.areasForTest = new Worlds.World("Test", "test", List.of(),
                        List.of(new Worlds.Area("Testgebiet", "overworld", x1, z1, x2, z2, null, null)));
            });
            try {
                int step = 0;
                for (double[] view : new double[][] {{0, 8}, {0.37, 8}, {0.13, 2.317}}) {
                    ctx.runOnClient(mc -> MapScreen.lookAt(p[0] + view[0], p[2] + view[0], view[1]));
                    ctx.setScreen(MapScreen::new);
                    ctx.waitTicks(80);
                    ctx.takeScreenshot("gebietsrahmen-" + step++);
                    ctx.setScreen(() -> null);
                }
            } finally {
                ctx.runOnClient(mc -> {
                    MapScreen.areasForTest = null;
                    Settings.setOption("areas.frames", null);
                });
            }
        }
    }
}
