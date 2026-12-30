package io.github.josuam.milosmap.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Trifft ein Klick den Block, den man sieht? Ein einzelner auffälliger Block bei negativen Koordinaten wird im Bild gesucht und auf
 * seinen eigenen Bildpunkten angeklickt: flach, nah, räumlich und auf einem Turm, bei Fenstergrößen, die nicht durch die Oberflächengröße
 * teilbar sind. Geprüft wird die Koordinatenzeile des Rechtsklick-Menüs.
 */
final class KlickScene {
    private KlickScene() {}

    private static final int X = -17256, Z = -293;
    /** Bildschirmpunkte je Block. */
    private static final double[] ZOOMS = {2, 3, 5, 8, 16, 32};

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1282, 719);
        List<String> wrong = new ArrayList<>();
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
                mc.options.guiScale().set(3);
                mc.resizeGui();
            });
            int y = ctx.computeOnClient(mc -> mc.player.getBlockY());
            server.runCommand("tp @a " + (X + 6) + " " + y + " " + (Z + 3) + " 180 30");
            ctx.waitTicks(40);
            server.runCommand("fill " + (X - 60) + " " + (y - 1) + " " + (Z - 60) + " " + (X + 60) + " " + (y - 1) + " " + (Z + 60) + " minecraft:grass_block");
            server.runCommand("setblock " + X + " " + (y - 1) + " " + Z + " minecraft:magenta_concrete");
            ctx.waitTicks(300);
            for (double pixels : ZOOMS) check(ctx, pixels, X, Z, "boden", 0.28, wrong);
            neighbour(ctx, y, wrong);
            // Derselbe Versuch auf einem Turm: nah herangezoomt neigt er sich über seine Nachbarn.
            server.runCommand("setblock " + X + " " + (y - 1) + " " + Z + " minecraft:grass_block");
            server.runCommand("fill " + X + " " + y + " " + Z + " " + X + " " + (y + 11) + " " + Z + " minecraft:stone");
            server.runCommand("setblock " + X + " " + (y + 12) + " " + Z + " minecraft:magenta_concrete");
            ctx.waitTicks(300);
            for (double pixels : ZOOMS) check(ctx, pixels, X, Z, "turm", 0.14, wrong);
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                mc.options.guiScale().set(0);
                mc.resizeGui();
            });
        }
        if (!wrong.isEmpty()) throw new AssertionError("Klick daneben: " + String.join("; ", wrong));
        System.out.println("[Klick] jeder Klick trifft den sichtbaren Block");
    }

    /** Rechtsklick auf den Block neben dir: Der Wegpunkt gehört dorthin, nicht auf deinen Standort. */
    private static void neighbour(ClientGameTestContext ctx, int y, List<String> wrong) {
        ctx.runOnClient(mc -> MapScreen.lookAt(X + 0.5, Z + 0.5, 8.0 / mc.getWindow().getGuiScale()));
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
        String label = ctx.computeOnClient(mc -> {
            MapScreen map = (MapScreen) mc.gui.screen();
            double x = map.screenX(mc.player.getBlockX() + 1.5), z = map.screenZ(mc.player.getBlockZ() + 0.5);
            map.openMenu(x, z, false);
            return map.menuLabel("wp_here") + " / " + net.minecraft.client.resources.language.I18n.get("milosmap_waypoints.menu.here");
        });
        String[] both = label.split(" / ");
        if (!both[0].equals(both[1])) wrong.add("Block neben dir: " + label);
        ctx.setScreen(() -> null);
    }

    private static void check(ClientGameTestContext ctx, double pixels, int x, int z, String what, double part, List<String> wrong) {
        int[] window = ctx.computeOnClient(mc -> new int[] {mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.getWindow().getScreenWidth(),
                mc.getWindow().getScreenHeight(), mc.getWindow().getGuiScale()});
        // Der Block liegt rechts unten im Bild, die Mitte auf krummen Nachkommastellen.
        ctx.runOnClient(mc -> MapScreen.lookAt(x + 0.5 - part * window[0] / pixels + 0.137, z + 0.5 - part * window[1] / pixels + 0.291, pixels / window[4]));
        ctx.setScreen(MapScreen::new);
        ctx.getInput().setCursorPos(window[2] / 2.0, window[3] - 2);
        ctx.waitTicks(60);
        BufferedImage image;
        try {
            image = ImageIO.read(ctx.takeScreenshot("klick-" + what + "-" + (int) pixels).toFile());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        int left = Integer.MAX_VALUE, right = -1, top = Integer.MAX_VALUE, bottom = -1;
        for (int py = 0; py < image.getHeight(); py++) {
            for (int px = 0; px < image.getWidth(); px++) {
                int c = image.getRGB(px, py), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                if (r < 90 || b < 80 || g * 2 > Math.min(r, b)) continue;
                left = Math.min(left, px);
                right = Math.max(right, px);
                top = Math.min(top, py);
                bottom = Math.max(bottom, py);
            }
        }
        if (right < 0) {
            wrong.add(what + " " + pixels + ": Block nicht im Bild");
            return;
        }
        System.out.println("[Klick] " + what + " " + pixels + " px: Block im Bild x " + left + ".." + right + ", y " + top + ".." + bottom);
        int midX = (left + right) / 2, midY = (top + bottom) / 2;
        for (int[] p : new int[][] {{midX, midY}, {left, midY}, {right, midY}, {midX, top}, {midX, bottom}}) {
            ctx.getInput().setCursorPos(p[0] * (double) window[2] / window[0], p[1] * (double) window[3] / window[1]);
            ctx.waitTick();
            ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(3);
            String words = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).menuWords());
            if (!(x + " " + z).equals(words)) wrong.add(what + " " + pixels + " bei " + p[0] + "," + p[1] + ": " + words);
            ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitTicks(3);
            if (ctx.computeOnClient(mc -> !(mc.gui.screen() instanceof MapScreen))) {
                ctx.runOnClient(mc -> MapScreen.lookAt(x + 0.5 - part * window[0] / pixels + 0.137, z + 0.5 - part * window[1] / pixels + 0.291, pixels / window[4]));
                ctx.setScreen(MapScreen::new);
                ctx.waitTicks(5);
            }
        }
        ctx.setScreen(() -> null);
    }
}
