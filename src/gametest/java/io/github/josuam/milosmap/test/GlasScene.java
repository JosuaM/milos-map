package io.github.josuam.milosmap.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Was unter Glas liegt: je ein Feld aus Glas, gefärbtem und getöntem Glas, Scheiben und Eis über Truhen, Treppen, Stufen, Teppich,
 * Fackel, Wasser und Blumen. Je einmal von oben in der Welt und auf der nahen Karte, zum Nebeneinanderlegen.
 * Aufruf: {@code ./gradlew runClientGameTest -Pglas}.
 */
final class GlasScene {
    private static final String[] ROOFS = {"glass", "red_stained_glass", "tinted_glass", "glass_pane", "ice"};
    private static final String[] BELOW = {"chest", "oak_stairs", "stone_slab", "red_carpet", "torch", "water", "poppy", "cobblestone_wall"};

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1920, 1080);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.setScreen(() -> null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> { Settings.enabled = true; Settings.view = true; Settings.save(); });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() > 50, 2400);
            for (String command : new String[] {"time set noon", "weather clear", "gamemode spectator @a"}) world.getServer().runCommand(command);
            int[] p = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            int x0 = p[0] - 10, y = p[1], z0 = p[2] - 8;
            world.getServer().runCommand("tp @a " + p[0] + " " + (y + 12) + " " + p[2] + " 180 90");
            ctx.waitTicks(20);
            world.getServer().runCommand("tick freeze");
            for (int roof = 0; roof < ROOFS.length; roof++) {
                int z = z0 + roof * 4;
                for (int b = 0; b < BELOW.length; b++) {
                    int x = x0 + b * 3;
                    if (BELOW[b].equals("water")) world.getServer().runCommand("setblock " + x + " " + (y - 1) + " " + z + " water");
                    else world.getServer().runCommand("setblock " + x + " " + y + " " + z + " " + BELOW[b]);
                    world.getServer().runCommand("fill " + x + " " + (y + 3) + " " + (z - 1) + " " + (x + 1) + " " + (y + 3) + " " + (z + 1) + " " + ROOFS[roof]);
                }
            }
            ctx.waitTicks(400);
            double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
            double near = ctx.computeOnClient(mc -> (double) mc.getWindow().getHeight()) / 22;
            double mx = p[0] + 0.5, mz = p[2] + 0.5;
            ctx.getInput().pressKey(InputConstants.KEY_F1);
            world.getServer().runCommand("tp @a " + mx + " " + (y + 3 + 13 - 1.62) + " " + mz + " 180 90");
            ctx.waitTicks(60);
            ctx.takeScreenshot("glas-echt");
            ctx.getInput().pressKey(InputConstants.KEY_F1);
            ctx.setScreen(MapScreen::new);
            ctx.runOnClient(mc -> MapScreen.lookAt(mx, mz, near / scale));
            ctx.waitTicks(200);
            ctx.takeScreenshot("glas-karte");
        }
    }
}
