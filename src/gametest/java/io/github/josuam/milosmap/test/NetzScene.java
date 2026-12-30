package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.sharedmap.SharedMap;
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
        Fenster.size(ctx, 1920, 1080);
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
            });
            // Als Mitglied wie im Alltag, mit Räumen und Höhlen.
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
            java.util.List<int[]> way = cave(ctx, world);
            phase(ctx, "Höhle (4,3 Blöcke je Sekunde, " + way.size() + " Schritte)", 90, 5, i -> {
                int[] at = way.get(Math.min(way.size() - 1, (int) (i * 1.08)));
                server.runCommand("tp @a " + (at[0] + 0.5) + " " + at[1] + " " + (at[2] + 0.5));
            });
            phase(ctx, "nach der Höhle stehen", 40, 20, i -> {});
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

    /** Ein langer Weg durch eine natürliche Höhle: vom tiefsten Hohlraum hier Schritt für Schritt so weit, wie die Luft reicht. */
    private static java.util.List<int[]> cave(ClientGameTestContext ctx, TestSingleplayerContext world) {
        for (int tries = 0; tries < 12; tries++) {
            int cx = X + 200 + tries * 160;
            world.getServer().runCommand("tp @a " + cx + " 100 " + Z);
            ctx.waitTicks(120);
            java.util.List<int[]> way = ctx.computeOnClient(mc -> {
                java.util.List<int[]> best = java.util.List.of();
                java.util.Map<Long, Long> from = new java.util.HashMap<>();
                for (int x = cx - 64; x <= cx + 64; x += 8) for (int z = Z - 64; z <= Z + 64; z += 8) for (int y = -50; y < 40; y += 6) {
                    var start = new net.minecraft.core.BlockPos(x, y, z);
                    if (from.containsKey(start.asLong()) || !dark(mc, start)) continue;
                    java.util.ArrayDeque<net.minecraft.core.BlockPos> open = new java.util.ArrayDeque<>(java.util.List.of(start));
                    from.put(start.asLong(), start.asLong());
                    net.minecraft.core.BlockPos last = start;
                    for (int n = 0; !open.isEmpty() && n < 60_000; n++) {
                        last = open.poll();
                        for (var side : net.minecraft.core.Direction.values()) {
                            var next = last.relative(side);
                            if (from.containsKey(next.asLong()) || !dark(mc, next)) continue;
                            from.put(next.asLong(), last.asLong());
                            open.add(next);
                        }
                    }
                    java.util.LinkedList<int[]> path = new java.util.LinkedList<>();
                    for (long p = last.asLong(); ; p = from.get(p)) {
                        var at = net.minecraft.core.BlockPos.of(p);
                        path.addFirst(new int[] {at.getX(), at.getY(), at.getZ()});
                        if (from.get(p) == p) break;
                    }
                    if (path.size() > best.size()) best = path;
                }
                return best;
            });
            System.out.println("[Netz] cave of " + way.size() + " steps at " + cx);
            if (way.size() > 150) return way;
        }
        throw new AssertionError("No long cave found");
    }

    private static boolean dark(net.minecraft.client.Minecraft mc, net.minecraft.core.BlockPos at) {
        return mc.level.getChunkSource().hasChunk(at.getX() >> 4, at.getZ() >> 4) && mc.level.getBlockState(at).isAir()
                && mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, at) == 0;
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
