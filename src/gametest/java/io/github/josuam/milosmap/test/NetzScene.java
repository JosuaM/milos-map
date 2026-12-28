package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.MapScreen;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.SharedMap;
import io.github.josuam.milosmap.share.CaveWatcher;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.NetStats;
import io.github.josuam.milosmap.share.core.Sender;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.IntConsumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * -Pe2e -Pnetz mit -PmapShareLine (daneben {@code <Datei>.owner}): was ein Spieler sendet und empfängt, wenn er steht, baut, läuft, durch
 * neues Land fliegt und die Karte ansieht. Gegen einen Kartenserver auf diesem Rechner; echte Landschaft, echte Uhrzeit.
 */
final class NetzScene {
    private static final int X = 8512, Z = -18240;

    private NetzScene() {}

    static void run(ClientGameTestContext ctx, Path lineFile) {
        String line, owner;
        try {
            line = Files.readString(lineFile).trim();
            owner = Files.readString(lineFile.resolveSibling(lineFile.getFileName() + ".owner")).trim();
        } catch (IOException e) {
            throw new AssertionError("Cannot read the line file");
        }
        URI map = URI.create(line.substring(0, line.indexOf('#')).replaceAll("/$", ""));
        ctx.getInput().resizeWindow(1920, 1080);
        ShareClient.keeping(false);
        try (TestSingleplayerContext world = ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> s.setSeed("20261227")).create()) {
            var server = world.getServer();
            server.runCommand("gamemode spectator @a");
            server.runCommand("tp @a " + X + " 140 " + Z + " -90 40");
            ctx.waitTicks(200);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.save();
                ShareConfig.caves = true;
            });
            // Als Mitglied: Nur dann gehen auch Räume und Höhlen mit, also das meiste.
            ctx.runOnClient(mc -> ShareClient.share(true, line));
            ctx.waitFor(mc -> ShareClient.state() == Sender.State.CONNECTED && Members.role() != null, 1200);
            String me = ctx.computeOnClient(mc -> mc.getUser().getProfileId().toString().replace("-", ""));
            CaveScene.manage(map, owner, "{\"was\":\"besitzer\",\"uuid\":\"" + me + "\"}");
            ctx.runOnClient(mc -> ShareClient.stop());
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> ShareClient.share(true, line));
            ctx.waitFor(mc -> CaveWatcher.available(), 1200);
            phase(ctx, "ankommen", 60, 20, i -> {});
            phase(ctx, "stehen", 120, 20, i -> {});
            phase(ctx, "bauen (4 Blöcke je Sekunde)", 40, 5, i -> server.runCommand("setblock " + (X + i % 12) + " " + (120 + i / 144) + " " + (Z + i / 12 % 12) + " minecraft:" + (i % 3 == 0 ? "oak_planks" : "stone_bricks")));
            phase(ctx, "laufen (4,3 Blöcke je Sekunde)", 40, 5, i -> server.runCommand("tp @a " + (X + i * 1.08) + " 90 " + Z + " -90 20"));
            phase(ctx, "fliegen (33 Blöcke je Sekunde)", 40, 2, i -> server.runCommand("tp @a " + (X + 200 + i * 3.3) + " 140 " + Z + " -90 40"));
            phase(ctx, "danach stehen", 60, 20, i -> {});
            ctx.setScreen(MapScreen::new);
            ctx.waitFor(mc -> SharedMap.live(), 900);
            phase(ctx, "Karte zum ersten Mal offen", 40, 20, i -> {});
            phase(ctx, "Karte offen, nichts tun", 60, 20, i -> {});
            double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
            ctx.runOnClient(mc -> MapScreen.lookAt(X + 700, Z, 16 / scale));
            phase(ctx, "Karte nah", 40, 20, i -> {});
            ctx.runOnClient(mc -> MapScreen.lookAt(X, Z, 0.25 / scale));
            phase(ctx, "Karte weit draußen", 40, 20, i -> {});
            ctx.takeScreenshot("netz-weit");
        } finally {
            ShareConfig.line = "";
            ShareConfig.enabled = false;
            ShareConfig.save();
        }
    }

    /** Alle {@code ticks} einmal {@code step}; gemessen wird nach der Uhr. */
    private static void phase(ClientGameTestContext ctx, String name, int seconds, int ticks, IntConsumer step) {
        long[] before = NetStats.total();
        long start = System.currentTimeMillis();
        System.out.println("[Netz] >" + start + " " + name);
        for (int i = 0; System.currentTimeMillis() - start < seconds * 1000L; i++) {
            step.accept(i);
            ctx.waitTicks(ticks);
        }
        long[] after = NetStats.total();
        double time = (System.currentTimeMillis() - start) / 1000.0;
        System.out.printf("[Netz] %s: %.0f s, gesendet %.1f KB (%.2f KB/s), empfangen %.1f KB (%.2f KB/s)%n", name, time, (after[0] - before[0]) / 1000.0,
                (after[0] - before[0]) / 1000.0 / time, (after[1] - before[1]) / 1000.0, (after[1] - before[1]) / 1000.0 / time);
    }
}
