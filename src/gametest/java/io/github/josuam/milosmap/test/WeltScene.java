package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Eine ganz normale Welt für die Arbeit an der Optik: Gebirge und ein Dorf werden abgeflogen und aufgezeichnet, dazu kommen
 * Lichtquellen. Von oben fotografiert (Tag und Nacht) dienen sie als Vergleich; die Karte daneben in jeder Zoomstufe.
 * Die Aufzeichnung wird nach {@code build/optik/welt} kopiert: Daraus zeichnet {@code ./gradlew optik} ohne Spiel.
 * Aufruf: {@code ./gradlew runClientGameTest -Pwelt}.
 */
final class WeltScene {
    private WeltScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1920, 1080);
        try (TestSingleplayerContext world = ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> s.setSeed("8091867987493326313")).create()) {
            var server = world.getServer();
            server.runCommand("gamemode spectator @a");
            server.runCommand("difficulty peaceful");
            server.runCommand("weather clear");
            server.runCommand("time set 6000");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(16);
                Settings.enabled = true;
                Settings.view = true;
                Settings.lighting = true;
                Settings.save();
            });
            ctx.waitFor(mc -> MilosMapClient.store() != null, 2400);
            int[] start = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockZ()});
            int[] peak = server.computeOnServer(s -> {
                var found = s.overworld().findClosestBiome3d(b -> b.is(net.minecraft.world.level.biome.Biomes.JAGGED_PEAKS)
                        || b.is(net.minecraft.world.level.biome.Biomes.STONY_PEAKS) || b.is(net.minecraft.world.level.biome.Biomes.FROZEN_PEAKS),
                        new BlockPos(start[0], 100, start[1]), 6400, 64, 64);
                return found == null ? start : new int[] {found.getFirst().getX(), found.getFirst().getZ()};
            });
            int[] village = server.computeOnServer(s -> {
                BlockPos found = s.overworld().findNearestMapStructure(StructureTags.VILLAGE, new BlockPos(peak[0], 100, peak[1]), 100, false);
                return found == null ? start : new int[] {found.getX(), found.getZ()};
            });
            System.out.println("[Welt] Start " + start[0] + " " + start[1] + ", Gebirge " + peak[0] + " " + peak[1] + ", Dorf " + village[0] + " " + village[1]);
            fly(ctx, world, peak, 3);
            fly(ctx, world, village, 2);
            // Lichter im Dorf: verschiedene Quellen in einer Reihe und ein paar Fackeln verstreut.
            String[] lights = {"torch", "lantern", "glowstone", "campfire", "sea_lantern", "shroomlight", "jack_o_lantern", "soul_torch", "redstone_torch", "lava"};
            for (int i = 0; i < lights.length; i++) place(world, village[0] - 36 + i * 8, village[1] + 30, lights[i]);
            for (int i = 0; i < 14; i++) place(world, village[0] + (i * 37) % 60 - 30, village[1] + (i * 53) % 50 - 40, "torch");
            // Und am Berg ein Lager.
            for (int i = 0; i < 6; i++) place(world, peak[0] + (i * 29) % 40 - 20, peak[1] + (i * 17) % 40 - 20, i % 2 == 0 ? "torch" : "lantern");
            fly(ctx, world, village, 0);
            fly(ctx, world, peak, 0);

            for (Object[] place : new Object[][] {{"berg", peak}, {"dorf", village}}) {
                int[] at = (int[]) place[1];
                int ground = server.computeOnServer(s -> {
                    int top = 64;
                    for (int dz = -16; dz <= 16; dz += 8) for (int dx = -16; dx <= 16; dx += 8)
                        top = Math.max(top, s.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, at[0] + dx, at[1] + dz));
                    return top;
                });
                System.out.println("[Welt] " + place[0] + " Boden " + ground);
                ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F1);
                for (int up : new int[] {40, 110}) {
                    server.runCommand("tp @a " + at[0] + ".5 " + (ground + up) + " " + at[1] + ".5 180 90");
                    for (String time : new String[] {"tag", "nacht"}) {
                        server.runCommand("time set " + (time.equals("tag") ? 6000 : 18000));
                        ctx.waitTicks(100);
                        ctx.takeScreenshot("welt-" + place[0] + "-echt-" + up + "-" + time);
                    }
                }
                server.runCommand("time set 6000");
                ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_F1);
                ctx.waitTicks(20);
                ctx.setScreen(MapScreen::new);
                ctx.waitTicks(5);
                double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
                // Bildschirmpunkte je Block; 19 und 7 entsprechen den beiden Flughöhen der Fotos.
                for (double pixels : new double[] {64, 19, 7, 3, 1.5, 0.75, 0.375, 0.19}) {
                    ctx.runOnClient(mc -> MapScreen.lookAt(at[0], at[1], pixels / scale));
                    ctx.waitTicks(pixels < 2 ? 160 : 100);
                    ctx.takeScreenshot("welt-" + place[0] + "-karte-" + pixels);
                }
                for (String time : new String[] {"18000", "6000"}) {
                    server.runCommand("time set " + time);
                    ctx.runOnClient(mc -> MapScreen.lookAt(at[0], at[1], 7 / scale));
                    ctx.waitTicks(100);
                    if (time.equals("18000")) ctx.takeScreenshot("welt-" + place[0] + "-karte-nacht");
                }
                ctx.setScreen(() -> null);
            }
            Path root = ctx.computeOnClient(mc -> {
                MilosMapClient.store().saveAll();
                return MilosMapClient.store().root();
            });
            Path target = Path.of(System.getProperty("milosmap.welt"));
            try (var files = Files.walk(root)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    Path to = target.resolve(root.relativize(file).toString());
                    if (Files.isDirectory(file)) Files.createDirectories(to);
                    else if (!file.getFileName().toString().endsWith(".lock")) Files.copy(file, to, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.writeString(target.resolve("orte.txt"), "berg " + peak[0] + " " + peak[1] + "\ndorf " + village[0] + " " + village[1] + "\n");
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
    }

    /** Fliegt ein Quadrat ab ({@code rings} Schritte in jede Richtung) und wartet, bis alles aufgezeichnet ist. */
    private static void fly(ClientGameTestContext ctx, TestSingleplayerContext world, int[] at, int rings) {
        for (int dz = -rings; dz <= rings; dz++) {
            for (int dx = -rings; dx <= rings; dx++) {
                world.getServer().runCommand("tp @a " + (at[0] + dx * 160) + " 260 " + (at[1] + dz * 160) + " 180 90");
                long before = -1; int same = 0, waited = 0;
                while (same < 40 && waited < 1600) {
                    ctx.waitTicks(5);
                    waited += 5;
                    long now = MilosMapClient.scannedChunks();
                    same = now == before ? same + 5 : 0;
                    before = now;
                }
                System.out.println("[Welt] " + dx + "/" + dz + ": " + before + " Chunks nach " + waited + " Ticks");
            }
        }
    }

    private static void place(TestSingleplayerContext world, int x, int z, String block) {
        int y = world.getServer().computeOnServer(s -> s.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z));
        if (block.equals("lava")) world.getServer().runCommand("fill " + (x - 1) + " " + (y - 1) + " " + (z - 1) + " " + (x + 1) + " " + (y - 1) + " " + (z + 1) + " minecraft:lava");
        else world.getServer().runCommand("setblock " + x + " " + y + " " + z + " minecraft:" + block);
    }
}
