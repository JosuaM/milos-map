package io.github.josuam.milosmap.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import io.github.josuam.milosmap.drawing.LocalStrokes;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Gebiete ohne Verbindung: mit dem Zauberstab eine Fläche markieren, eines von Hand zeichnen, eine Ecke ziehen. Aufruf:
 * {@code ./gradlew runClientGameTest -Pszene=Gebiete}.
 */
final class GebieteScene {
    private GebieteScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1280, 720);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("execute as @p at @s run fill ~-40 ~-1 ~-30 ~40 ~-1 ~30 minecraft:grass_block");
            server.runCommand("execute as @p at @s run fill ~-40 ~ ~-30 ~40 ~8 ~30 minecraft:air");
            server.runCommand("execute as @p at @s run fill ~6 ~-1 ~-4 ~14 ~-1 ~4 minecraft:oak_planks");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
                Settings.setOption("areasShown", null);
                Settings.setOption("areasWandLevel", null);
                Settings.setOption("areasVisibility", null);
            });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() >= 20, 2400);
            ctx.waitTicks(100);
            int[] pos = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockZ()});
            ctx.runOnClient(mc -> MapScreen.lookAt(pos[0], pos[1], 4));
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(30);

            // Die Zeichenwerkzeuge öffnen, daneben das Gebiet-Werkzeug, darüber der Zauberstab.
            int[] rail = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).rail("draw"));
            click(ctx, rail[0] + 10, rail[1] + 10);
            int[] tool = ctx.computeOnClient(mc -> DrawingFeature.extraButton((MapScreen) mc.gui.screen()));
            need(tool != null, "no place for the area tool");
            click(ctx, tool[0] + 10, tool[1] + 10);
            click(ctx, tool[0] + 10, tool[1] - 13);
            // Unterhalb der Werkzeugleiste klicken: sie liegt mit dem Zahnrad in der Spalte auf halber Höhe.
            clickBlock(ctx, pos[0] + 10.5, pos[1] + 3.5);
            ctx.waitTicks(60);
            ctx.takeScreenshot("gebiete-1-zauberstab");
            List<JsonObject> areas = saved(ctx);
            need(areas.size() == 1, "wand: " + areas.size() + " areas");
            String ring = ring(areas.getFirst());
            String square = "[[[" + (pos[0] + 6) + "," + (pos[1] - 4) + "],[" + (pos[0] + 15) + "," + (pos[1] - 4) + "],[" + (pos[0] + 15) + "," + (pos[1] + 5) + "],["
                    + (pos[0] + 6) + "," + (pos[1] + 5) + "]]]";
            need(ring.equals(square), "wand corners " + ring + ", expected " + square);

            // Eine Ecke ziehen (das Gebiet ist nach dem Anlegen gewählt).
            drag(ctx, pos[0] + 15, pos[1] + 5, pos[0] + 20, pos[1] + 9);
            need(ring(saved(ctx).getFirst()).contains("[" + (pos[0] + 20) + "," + (pos[1] + 9) + "]"), "corner not dragged: " + ring(saved(ctx).getFirst()));

            // Von Hand: Zauberstab aus, Klick daneben wählt ab, drei Ecken und Enter.
            click(ctx, tool[0] + 10, tool[1] - 13);
            clickBlock(ctx, pos[0] - 4, pos[1] - 12);
            clickBlock(ctx, pos[0] - 24, pos[1] - 12);
            clickBlock(ctx, pos[0] - 4, pos[1] - 12);
            clickBlock(ctx, pos[0] - 14, pos[1] + 8);
            ctx.getInput().pressKey(InputConstants.KEY_RETURN);
            ctx.waitTicks(40);
            ctx.takeScreenshot("gebiete-2-von-hand");
            need(saved(ctx).size() == 2, "drawn by hand: " + saved(ctx).size() + " areas");
            ctx.setScreen(() -> null);
        }
        System.out.println("[MapTest] Areas work");
    }

    private static List<JsonObject> saved(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> List.copyOf(new LocalStrokes(MilosMapClient.store().root().resolve("areas.json"), "area").all()));
    }

    private static String ring(JsonObject area) {
        JsonArray rings = area.getAsJsonObject("daten").getAsJsonArray("ringe");
        return rings.toString();
    }

    private static double[] screen(ClientGameTestContext ctx, double x, double z) {
        return ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).place(x, z));
    }

    private static void clickBlock(ClientGameTestContext ctx, double x, double z) {
        double[] at = screen(ctx, x, z);
        click(ctx, at[0], at[1]);
    }

    private static void cursor(ClientGameTestContext ctx, double x, double y) {
        double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(x * scale, y * scale);
        ctx.waitTicks(3);
    }

    private static void click(ClientGameTestContext ctx, double x, double y) {
        cursor(ctx, x, y);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(10);
    }

    private static void drag(ClientGameTestContext ctx, double fromX, double fromZ, double toX, double toZ) {
        double[] from = screen(ctx, fromX, fromZ);
        cursor(ctx, from[0], from[1]);
        ctx.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(3);
        double[] to = screen(ctx, toX, toZ);
        cursor(ctx, to[0], to[1]);
        ctx.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(15);
    }

    private static void need(boolean right, String what) {
        if (!right) throw new AssertionError("Areas scene: " + what);
    }
}
