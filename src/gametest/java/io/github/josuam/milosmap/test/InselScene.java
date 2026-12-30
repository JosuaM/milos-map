package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Names;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Die Vergleichsstellen der Webseite in der Mod: eine Kopie einer Karte des Servers ({@code <Ordner>} mit {@code palette.*},
 * {@code minecraft_overworld} und {@code saeulen/eigene}) wird zur Karte der Testwelt. Aufruf: {@code ./gradlew runClientGameTest -Pinsel=<Ordner>}.
 */
final class InselScene {
    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1920, 1080);
        Path from = Path.of(System.getProperty("milosmap.insel")), to = FabricLoader.getInstance().getGameDir().resolve("milos-map/world_New_World");
        try (var files = Files.walk(from)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                Path target = to.resolve(from.relativize(file).toString());
                if (Files.isDirectory(file)) Files.createDirectories(target);
                else Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> { Settings.enabled = true; Settings.view = true; Settings.save(); });
            ctx.waitFor(mc -> MilosMapClient.store() != null, 2400);
            ctx.waitTicks(100);
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(5);
            double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
            shot(ctx, "insel-klippe", 14 / scale, 7740, -18534);
            shot(ctx, "insel-klippe-nah", 32 / scale, 7740, -18534);
            shot(ctx, "insel-see", 28 / scale, 7700, -18536);
            shot(ctx, "insel-loch", 14 / scale, 6565, -18295);
            shot(ctx, "insel-karotten", 40 / scale, 7485, -18485);
            shot(ctx, "insel-karotten-weit", 11 / scale, 7485, -18485);
            shot(ctx, "insel-weizen", 13 / scale, 5311, -17216);
            shot(ctx, "insel-weizen-nah", 30 / scale, 5311, -17216);
            world.getServer().runCommand("time set 18000");
            shot(ctx, "insel-nacht", 16 / scale, 7485, -18485);
            shot(ctx, "insel-nacht-weit", 5 / scale, 7485, -18485);
            world.getServer().runCommand("time set 6000");
            ctx.runOnClient(mc -> { MapStore.cutY(66); MilosMapClient.pickLayer(Names.CUT); });
            shot(ctx, "insel-schnitt", 16 / scale, 7485, -18485);
            ctx.runOnClient(mc -> MilosMapClient.pickLayer(null));
            ctx.setScreen(() -> null);
            world.getServer().runCommand("execute in minecraft:the_nether run tp @p 0 200 0");
            ctx.waitTicks(100);
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(5);
            shot(ctx, "insel-nether", 8 / scale, 800, -2536);
            shot(ctx, "insel-nether-nah", 20 / scale, 800, -2536);
        }
    }

    private static void shot(ClientGameTestContext ctx, String name, double zoom, double x, double z) {
        ctx.runOnClient(mc -> MapScreen.lookAt(x, z, zoom));
        ctx.waitTicks(120);
        ctx.takeScreenshot(name);
    }
}
