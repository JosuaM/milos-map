package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * „Folgt deiner Höhe“: Haus mit 5 hoher Halle, 2 hohem Zimmer und 1 hohem Gang, dazu eine Höhle mit verschieden hohen Decken.
 * Jede Decke hat ihre eigene Farbe (Wolle): Sie darf auf keinem Bild im Raum zu sehen sein, in dem man steht.
 */
final class RaumScene {
    private static final int X = 2008, Y = 0, Z = 2008, CAVE = 2408;

    private RaumScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1600, 900);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("difficulty peaceful");
            server.runCommand("forceload add " + (X - 40) + " " + (Z - 40) + " " + (X + 40) + " " + (Z + 40));
            server.runCommand("forceload add " + (CAVE - 40) + " " + (Z - 40) + " " + (CAVE + 40) + " " + (Z + 40));
            server.runCommand("tp @a " + X + " 40 " + Z);
            ctx.waitTicks(100);
            house(server::runCommand);
            cave(server::runCommand);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.mini = false;
                Settings.followHeight(true);
                Settings.save();
                MinimapSettings.reset();
                MinimapSettings.size(300);
                MinimapSettings.zoomStep(10);
                MinimapSettings.caves(true);
            });
            stand(ctx, server::runCommand, X - 5, Y, Z, "raum-1-halle");
            stand(ctx, server::runCommand, X + 5, Y, Z, "raum-2-niedrig");
            stand(ctx, server::runCommand, X + 1, Y, Z, "raum-3-tuer");
            stand(ctx, server::runCommand, X - 4, Y, Z + 8, "raum-4-gang");
            stand(ctx, server::runCommand, X - 5, Y, Z, "raum-5-halle-wieder");
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(20);
            ctx.getInput().setCursorPos(ctx.computeOnClient(mc -> mc.getWindow().getScreenWidth() / 2), ctx.computeOnClient(mc -> mc.getWindow().getScreenHeight() / 2));
            ctx.getInput().scroll(9);
            ctx.waitTicks(200);
            ctx.takeScreenshot("raum-6-karte");
            ctx.setScreen(() -> null);
            stand(ctx, server::runCommand, CAVE, Y, Z, "raum-7-hoehle");
            stand(ctx, server::runCommand, CAVE + 14, Y, Z, "raum-8-stollen");
            stand(ctx, server::runCommand, CAVE - 14, Y, Z, "raum-9-grotte");
            ctx.runOnClient(mc -> {
                MinimapSettings.reset();
                MilosMapClient.pickLayer(null);
            });
        }
    }

    private static void stand(ClientGameTestContext ctx, java.util.function.Consumer<String> run, int x, int y, int z, String name) {
        run.accept("tp @a " + x + ".5 " + y + " " + z + ".5 180 40");
        // Die Säulen rechnet ein eigener Faden, ein paar Chunks nach dem anderen.
        ctx.waitTicks(240);
        ctx.takeScreenshot(name);
    }

    private static void house(java.util.function.Consumer<String> run) {
        run.accept(fill(X, -9, -1, -7, 9, 6, 11, "stone_bricks"));
        run.accept(fill(X, -8, -1, -6, 8, -1, 6, "oak_planks"));
        // Halle: 5 hoch, Decke rot.
        run.accept(fill(X, -8, 0, -6, 0, 4, 6, "air"));
        run.accept(fill(X, -8, 5, -6, 0, 5, 6, "red_wool"));
        // Zimmer: 2 hoch, Decke gelb, darüber ein Boden aus blauer Wolle unter dem Dach.
        run.accept(fill(X, 2, 0, -6, 8, 1, 6, "air"));
        run.accept(fill(X, 2, 2, -6, 8, 2, 6, "yellow_wool"));
        run.accept(fill(X, 2, 3, -6, 8, 4, 6, "air"));
        run.accept(fill(X, 2, 5, -6, 8, 5, 6, "blue_wool"));
        // Türöffnung zwischen beiden.
        run.accept(fill(X, 1, 0, 0, 1, 1, 0, "air"));
        // Einrichtung.
        run.accept(fill(X, -7, 0, -5, -6, 0, -5, "crafting_table"));
        run.accept(fill(X, -3, 0, 4, -2, 0, 4, "chest"));
        run.accept(fill(X, 6, 0, -5, 7, 0, -4, "red_bed"));
        run.accept(fill(X, -2, 0, -3, -2, 4, -3, "oak_log"));
        // 1 hoher Gang südlich, Decke hellgrün.
        run.accept(fill(X, -7, 0, 7, -7, 0, 8, "air"));
        run.accept(fill(X, -7, 0, 8, 3, 0, 8, "air"));
        run.accept(fill(X, -8, 1, 7, 4, 1, 9, "lime_wool"));
    }

    private static void cave(java.util.function.Consumer<String> run) {
        for (int y = -4; y <= 16; y++) run.accept(fill(CAVE, -32, y, -24, 31, y, 23, "stone"));
        // Große Höhle 5 hoch mit höherer Kuppel, ein 2 hoher Stollen nach Osten, eine 3 hohe Grotte im Westen.
        run.accept(fill(CAVE, -6, 0, -7, 6, 4, 7, "air"));
        run.accept(fill(CAVE, -3, 5, -4, 3, 8, 4, "air"));
        run.accept(fill(CAVE, 7, 0, 0, 22, 1, 0, "air"));
        run.accept(fill(CAVE, 18, 0, -5, 24, 2, 5, "air"));
        run.accept(fill(CAVE, -10, 0, 0, -7, 1, 0, "air"));
        run.accept(fill(CAVE, -18, 0, -5, -11, 2, 5, "air"));
        run.accept(fill(CAVE, -4, -1, -5, -1, -1, -2, "water"));
        run.accept(fill(CAVE, 2, -1, 2, 4, -1, 4, "diamond_ore"));
        run.accept(fill(CAVE, -15, -1, -3, -13, -1, -1, "lava"));
        run.accept(fill(CAVE, 20, -1, -3, 22, -1, -1, "gold_ore"));
    }

    private static String fill(int at, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
        return "fill " + (at + x1) + " " + (Y + y1) + " " + (Z + z1) + " " + (at + x2) + " " + (Y + y2) + " " + (Z + z2) + " minecraft:" + block;
    }
}
