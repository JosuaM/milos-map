package io.github.josuam.milosmap.test;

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
 * Keine dunklen Streifen beim langsamen Schieben: eine helle Fläche, die Karte in kleinsten Schritten bewegt, flach und räumlich. Kein
 * Bildpunkt in der Bildmitte darf dabei dunkel werden.
 */
final class StreifenScene {
    private StreifenScene() {}

    private static final double[] ZOOMS = {2.3, 3.7, 6.3, 9.1, 13.7, 23.3};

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
            server.runCommand("tp @a 0 " + y + " 0 180 30");
            ctx.waitTicks(40);
            for (int x = -96; x < 96; x += 32) server.runCommand("fill " + x + " " + (y - 1) + " -64 " + (x + 31) + " " + (y - 1) + " 63 minecraft:smooth_quartz");
            // Zerklüftetes Gelände, damit auch Wände und Stufen an den Grenzen stehen.
            java.util.Random random = new java.util.Random(7);
            for (int i = 0; i < 500; i++) {
                int x = random.nextInt(180) - 90, z = random.nextInt(116) - 60;
                server.runCommand("fill " + x + " " + y + " " + z + " " + (x + random.nextInt(5)) + " " + (y + random.nextInt(5)) + " " + (z + random.nextInt(5)) + " minecraft:smooth_quartz");
            }
            ctx.waitTicks(300);
            for (double pixels : ZOOMS) {
                double[] zoom = {pixels};
                int worst = 0, at = 0;
                for (int step = 0; step < 12; step++) {
                    double cx = 0.5 + step * 0.0837, cz = 8.5 + step * 0.0519;
                    ctx.runOnClient(mc -> MapScreen.lookAt(cx, cz, zoom[0] / mc.getWindow().getGuiScale()));
                    if (step == 0) {
                        ctx.setScreen(MapScreen::new);
                        ctx.waitTicks(100);
                    } else {
                        ctx.setScreen(MapScreen::new);
                        ctx.waitTicks(3);
                    }
                    BufferedImage image;
                    try {
                        image = ImageIO.read(ctx.takeScreenshot("streifen-" + (int) pixels + "-" + step).toFile());
                    } catch (IOException e) {
                        throw new AssertionError(e);
                    }
                    int dark = dark(image, pixels);
                    if (step > 0 && dark > worst) {
                        worst = dark;
                        at = step;
                    }
                }
                System.out.println("[Streifen] " + pixels + " px: höchstens " + worst + " dunkle Bildpunkte (Schritt " + at + ")");
                if (worst > 0) wrong.add(pixels + " px: " + worst + " (Schritt " + at + ")");
                ctx.setScreen(() -> null);
            }
            ctx.runOnClient(mc -> {
                mc.options.guiScale().set(0);
                mc.resizeGui();
            });
        }
        if (!wrong.isEmpty()) throw new AssertionError("Dunkle Streifen: " + String.join("; ", wrong));
    }

    /** Dunkle Bildpunkte im Ausschnitt rechts der Mitte, wo weder Knöpfe noch Spieler liegen und die Fläche ganz hell ist. */
    private static int dark(BufferedImage image, double pixels) {
        int dark = 0, half = (int) Math.min(150, 40 * pixels);
        int midX = image.getWidth() / 2, midY = image.getHeight() / 2;
        for (int y = midY - half; y < midY + half; y++) {
            for (int x = midX + 30; x < midX + 30 + half; x++) {
                int c = image.getRGB(x, y);
                if ((c >> 16 & 255) + (c >> 8 & 255) + (c & 255) < 180) dark++;
            }
        }
        return dark;
    }
}
