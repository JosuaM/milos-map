package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * -Pe2e -Psetup mit -PmapShareLine: Ein frisches Spiel verbindet sich mit einem Kartenserver auf diesem PC, auf dem schon
 * Gelände außerhalb der öffentlichen Gebiete liegt. Bei geschlossener Karte muss alles geladen werden und dann auch weit
 * herausgezoomt zu sehen sein.
 */
final class SetupScene {
    private SetupScene() {}

    static void run(ClientGameTestContext ctx, Path lineFile) {
        String line;
        try {
            line = Files.readString(lineFile).trim();
        } catch (IOException e) {
            throw new AssertionError("Cannot read the line file");
        }
        ShareClient.keeping(false);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.waitTicks(100);
            if (!ctx.computeOnClient(mc -> SharedMap.neverSetUp())) throw new AssertionError("Setup: this game is not fresh");
            ctx.runOnClient(mc -> {
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
                ShareClient.share(true, line);
            });
            // Bei geschlossener Karte: Das Setup läuft von selbst bis zum Ende.
            ctx.waitFor(mc -> SharedMap.setupLine() != null || !SharedMap.neverSetUp(), 2400);
            ctx.takeScreenshot("setup-1-laeuft");
            ctx.waitFor(mc -> !SharedMap.neverSetUp(), 2400);
            ctx.waitTicks(10);
            ctx.takeScreenshot("setup-2-fertig");
            // Alle vier Flecken gleichzeitig (Oberflächen-Maßstab 2: 0,05 sind 0,1 Bildpunkte je Block).
            ctx.runOnClient(mc -> MapScreen.lookAt(4864, -1000, 0.05));
            ctx.setScreen(MapScreen::new);
            ctx.runOnClient(mc -> MapScreen.lookAt(4864, -1000, 0.05));
            ctx.waitTicks(200);
            ctx.takeScreenshot("setup-3-weit");
            ctx.setScreen(() -> null);
            System.out.println("[SetupScene] done");
        } finally {
            ShareConfig.line = "";
            ShareConfig.enabled = false;
            ShareConfig.save();
        }
    }
}
