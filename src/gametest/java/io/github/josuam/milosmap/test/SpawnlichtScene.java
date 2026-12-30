package io.github.josuam.milosmap.test;

import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.core.Glow;
import io.github.josuam.milosmap.core.Region;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Spawn-Licht auf Stufen und Treppen: rot auf voller Oberseite (obere und doppelte Stufe, umgedrehte Treppe, Stein), nicht auf
 * unterer Stufe und aufrechter Treppe. Aufruf: {@code ./gradlew runClientGameTest -Pszene=Spawnlicht}.
 */
final class SpawnlichtScene {
    private static final String[] BLOCKS = {"oak_slab[type=bottom]", "oak_slab[type=top]", "oak_slab[type=double]",
            "oak_stairs[half=top]", "oak_stairs[half=bottom]", "stone"};
    private static final boolean[] RED = {false, true, true, true, false, true};

    private SpawnlichtScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1280, 720);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.save();
            });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() > 50, 2400);
            int[] p = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            for (int i = 0; i < BLOCKS.length; i++) {
                int x = p[0] - 12 + i * 4;
                server.runCommand("fill " + x + " " + p[1] + " " + (p[2] + 3) + " " + (x + 2) + " " + p[1] + " " + (p[2] + 5) + " " + BLOCKS[i]);
            }
            // Bis die Aufzeichnung samt Blockformen nachgekommen ist.
            try {
                ctx.waitFor(mc -> marked(p) == null, 1200);
            } catch (AssertionError e) {
                System.out.println("[Spawnlicht] falsch bei " + ctx.computeOnClient(mc -> describe(p)));
                throw e;
            }
            ctx.runOnClient(mc -> {
                Settings.spawnLight(true);
                MapScreen.lookAt(p[0], p[2] + 4, 16);
            });
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(100);
            ctx.takeScreenshot("spawnlicht-stufen");
            ctx.runOnClient(mc -> Settings.spawnLight(false));
            ctx.setScreen(() -> null);
        }
        System.out.println("[Spawnlicht] volle Oberseiten rot, untere Stufen und Treppen nicht");
    }

    private static String describe(int[] p) {
        StringBuilder out = new StringBuilder("Ebene " + MilosMapClient.currentLayer());
        for (int i = 0; i < BLOCKS.length; i++) {
            int x = p[0] - 11 + i * 4, z = p[2] + 4, rx = Math.floorDiv(x, Region.SIZE), rz = Math.floorDiv(z, Region.SIZE);
            Region region = MilosMapClient.store().viewRegion(MilosMapClient.currentLayer(), rx, rz);
            int[] red = Glow.spawn(MilosMapClient.store(), MilosMapClient.currentLayer(), rx, rz);
            int c = Region.index(x, z), ground = Region.LAYERS - 1;
            out.append("; ").append(BLOCKS[i]).append(" rot=").append(red == null ? "keins" : red[c] != 0);
            if (region != null && region.isKnown(c)) {
                var entry = MilosMapClient.store().palette.get(region.paletteId[ground][c] & 0xFFFF);
                out.append(" oben=").append(entry == null ? "?" : entry.blockName()).append(" y=").append(region.height[ground][c]);
            }
        }
        return out.append(" (Spieler y=").append(p[1]).append(')').toString();
    }

    /** {@code null}: alles richtig, sonst der erste Block, der noch nicht stimmt. */
    private static String marked(int[] p) {
        for (int i = 0; i < BLOCKS.length; i++) {
            int x = p[0] - 11 + i * 4, z = p[2] + 4, rx = Math.floorDiv(x, Region.SIZE), rz = Math.floorDiv(z, Region.SIZE);
            int[] red = Glow.spawn(MilosMapClient.store(), MilosMapClient.currentLayer(), rx, rz);
            if (red == null || (red[Region.index(x, z)] != 0) != RED[i]) return BLOCKS[i];
        }
        return null;
    }
}
