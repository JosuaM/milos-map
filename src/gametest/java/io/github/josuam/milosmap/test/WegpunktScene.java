package io.github.josuam.milosmap.test;

import com.mojang.blaze3d.platform.InputConstants;
import com.sun.net.httpserver.HttpServer;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.waypoints.Symbols;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Wegpunkte ganz ohne Kartenserver: setzen, Symbol von einer Webseite auf diesem Rechner holen, kopieren, Menü,
 * Entfernen-Taste, Verlauf, Sets mit Laufzeit und die Marker in der Welt.
 */
final class WegpunktScene {
    private WegpunktScene() {}

    static void run(ClientGameTestContext ctx) {
        HttpServer web = web();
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
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() >= 20, 1200);
            ctx.runOnClient(mc -> {
                try {
                    Files.deleteIfExists(MilosMapClient.store().root().resolve("own-points.json"));
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
                Symbols.useForTest("http://127.0.0.1:" + web.getAddress().getPort() + "/icons/symbole.json");
            });
            ctx.waitFor(mc -> Symbols.has("dorf"), 600);
            steps(ctx);
            ctx.runOnClient(mc -> Symbols.useForTest(null));
        } finally {
            web.stop(0);
        }
        System.out.println("[WaypointTest] Private waypoints, symbols, copy, delete key and history work");
    }

    private static void steps(ClientGameTestContext ctx) {
        int[] pos = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockZ()});
        ctx.runOnClient(mc -> MapScreen.lookAt(pos[0], pos[1], 4));
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
        double width = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth());
        double height = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());

        // Ein Punkt in der Mitte der Karte, mit Kategorie und Symbol.
        click(ctx, InputConstants.MOUSE_BUTTON_RIGHT, width / 2 - 60, height / 2 - 30);
        press(ctx, "wp_here");
        press(ctx, "wp_form_category");
        press(ctx, "wp_form_icon");
        ctx.takeScreenshot("punkt-1-formular");
        press(ctx, "wp_save");
        press(ctx, "panel_close");
        ctx.waitTicks(10);
        // Erst der Doppelklick kopiert die Koordinaten.
        click(ctx, InputConstants.MOUSE_BUTTON_LEFT, width / 2 - 60, height / 2 - 30);
        click(ctx, InputConstants.MOUSE_BUTTON_LEFT, width / 2 - 60, height / 2 - 30);
        String toast = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).toasted());
        need(toast != null && toast.contains(":"), "no confirmation after copying: " + toast);
        ctx.takeScreenshot("punkt-2-kopiert");
        click(ctx, InputConstants.MOUSE_BUTTON_RIGHT, width / 2 - 60, height / 2 - 30);
        List<String> menu = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).menu());
        need(menu.equals(List.of("copy", "wp_edit", "wp_move", "wp_delete")), "menu on a private point: " + menu);
        ctx.takeScreenshot("punkt-3-menue");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);

        // Ein zweiter ohne Symbol; die Entfernen-Taste löscht ihn sofort.
        click(ctx, InputConstants.MOUSE_BUTTON_RIGHT, width / 2 + 60, height / 2 + 30);
        press(ctx, "wp_here");
        press(ctx, "wp_save");
        press(ctx, "panel_close");
        cursor(ctx, width / 2 + 60, height / 2 + 30);
        ctx.waitTicks(2);
        ctx.getInput().pressKey(InputConstants.KEY_DELETE);
        ctx.waitTicks(5);

        // Die Liste: aufgeklapptes privates Set, ein Set mit Laufzeit, der Verlauf.
        ctx.runOnClient(mc -> ((MapScreen) mc.gui.screen()).open("waypoints"));
        ctx.waitTicks(10);
        press(ctx, "wp_set_Private");
        press(ctx, "wp_new_set");
        ctx.runOnClient(mc -> {
            var box = mc.gui.screen().children().stream().filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                    .map(net.minecraft.client.gui.components.EditBox.class::cast)
                    .filter(b -> b.getMessage().getString().equals(net.minecraft.client.resources.language.I18n.get("milosmap_waypoints.new_set")))
                    .findFirst().orElseThrow();
            box.setValue("Tour");
        });
        press(ctx, "wp_add_local");
        press(ctx, "wp_lifetime");
        ctx.takeScreenshot("punkt-4-liste");
        press(ctx, "wp_history");
        ctx.takeScreenshot("punkt-5-verlauf");
        press(ctx, "wp_restore_0");
        press(ctx, "wp_history_back");
        ctx.takeScreenshot("punkt-6-zurueck");

        // In der Welt: Kreis oder Symbol, Name und graue Koordinaten.
        ctx.setScreen(() -> null);
        double[] at = ctx.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getZ()});
        // Zum Punkt mit dem Symbol schauen (er wurde links oberhalb der Mitte gesetzt).
        float yaw = (float) Math.toDegrees(Math.atan2(-(pos[0] - 15 + 0.5 - at[0]), pos[1] - 8 + 0.5 - at[1]));
        ctx.runOnClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.setXRot(8);
        });
        ctx.waitTicks(20);
        ctx.takeScreenshot("punkt-7-welt");
    }

    /** Eine kleine Webseite mit Symbol-Liste auf diesem Rechner. */
    private static HttpServer web() {
        try {
            BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            var g = image.createGraphics();
            g.setColor(Color.ORANGE);
            g.fillRect(2, 7, 12, 8);
            g.setColor(Color.RED);
            g.fillPolygon(new int[] {0, 8, 16}, new int[] {8, 0, 8}, 3);
            g.dispose();
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            HttpServer web = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            web.createContext("/icons/", exchange -> {
                byte[] answer = exchange.getRequestURI().getPath().endsWith(".png") ? png.toByteArray()
                        : "{\"symbole\":{\"dorf\":{\"bild\":\"dorf.png\"}}}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, answer.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(answer);
                }
            });
            web.start();
            return web;
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void press(ClientGameTestContext ctx, String id) {
        ctx.runOnClient(mc -> need(((MapScreen) mc.gui.screen()).press(id, 0.5), "nothing to press: " + id));
        ctx.waitTicks(8);
    }

    private static void cursor(ClientGameTestContext ctx, double x, double y) {
        double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(x * scale, y * scale);
        ctx.waitTick();
    }

    private static void click(ClientGameTestContext ctx, int button, double x, double y) {
        cursor(ctx, x, y);
        ctx.getInput().pressMouse(button);
        ctx.waitTicks(5);
    }

    private static void need(boolean right, String what) {
        if (!right) throw new AssertionError("Waypoint scene: " + what);
    }
}
