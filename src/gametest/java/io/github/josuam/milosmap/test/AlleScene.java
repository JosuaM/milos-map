package io.github.josuam.milosmap.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.share.PictureExport;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Alle Blöcke des Spiels samt Wuchsstufen in einem Raster, je Ausschnitt einmal von oben in der Spielwelt und einmal auf der nahen Karte,
 * zum Nebeneinanderlegen. Aufruf: {@code ./gradlew runClientGameTest -Palle}. {@code alle.txt} nennt zu jedem Feld den Block.
 */
final class AlleScene {
    private static final int SPALTEN = 48, ABSTAND = 2, FELD_X = 12, FELD_Z = 7;

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1920, 1080);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            ctx.setScreen(() -> null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> { Settings.enabled = true; Settings.view = true; Settings.save(); });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() > 50, 2400);
            for (String command : new String[] {"gamerule randomTickSpeed 0", "gamerule random_tick_speed 0", "time set noon", "weather clear", "gamemode spectator @a"}) {
                world.getServer().runCommand(command);
            }
            int[] p = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()});
            int y = p[1];
            List<BlockState> states = states();
            int zeilen = (states.size() + SPALTEN - 1) / SPALTEN;
            int x0 = p[0] - SPALTEN * ABSTAND / 2, z0 = p[2] - zeilen * ABSTAND / 2;
            // Sonst fließen die gesetzten Wasser- und Lavastände sofort weg.
            world.getServer().runCommand("tick freeze");
            world.getServer().runOnServer(server -> place(server.overworld(), states, x0, y, z0));
            StringBuilder liste = ctx.computeOnClient(mc -> {
                StringBuilder out = new StringBuilder();
                for (int i = 0; i < states.size(); i++) {
                    out.append(i / SPALTEN).append(' ').append(i % SPALTEN).append(' ').append(states.get(i)).append(' ')
                            .append(PictureExport.seenAs(mc, states.get(i))).append(' ').append(states.get(i).getRenderShape()).append('\n');
                }
                return out;
            });
            // Über jedes Feld fliegen, damit alles geladen und von der Karte erfasst ist.
            for (int z = 0; z < zeilen; z += FELD_Z) {
                for (int x = 0; x < SPALTEN; x += FELD_X) {
                    world.getServer().runCommand("tp @a " + (x0 + (x + FELD_X / 2) * ABSTAND) + " " + (y + 12) + " " + (z0 + (z + FELD_Z / 2) * ABSTAND) + " 180 90");
                    ctx.waitTicks(60);
                }
            }
            ctx.waitTicks(200);
            double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
            // Aus 10 Blöcken Höhe zeigt die Bildhöhe beim Fliegen etwa 17 Blöcke: derselbe Ausschnitt auf der Karte.
            double nah = ctx.computeOnClient(mc -> (double) mc.getWindow().getHeight()) / 17;
            // Einmal alles ansehen: Die Bilder der Blöcke liest die Karte erst, wenn sie sie braucht.
            for (int z = 0; z < zeilen; z += FELD_Z) {
                for (int x = 0; x < SPALTEN; x += FELD_X) {
                    double vx = x0 + (x + FELD_X / 2) * ABSTAND, vz = z0 + (z + FELD_Z / 2) * ABSTAND;
                    ctx.setScreen(MapScreen::new);
                    ctx.runOnClient(mc -> MapScreen.lookAt(vx, vz, nah / scale));
                    ctx.waitTicks(30);
                }
            }
            int n = 0;
            for (int z = 0; z < zeilen; z += FELD_Z) {
                for (int x = 0; x < SPALTEN; x += FELD_X, n++) {
                    double mx = x0 + (x + FELD_X / 2) * ABSTAND - 0.5, mz = z0 + (z + FELD_Z / 2) * ABSTAND - 0.5;
                    ctx.setScreen(() -> null);
                    ctx.getInput().pressKey(InputConstants.KEY_F1);
                    world.getServer().runCommand("tp @a " + mx + " " + (y + 1 + 10 - 1.62) + " " + mz + " 180 90");
                    ctx.waitTicks(40);
                    ctx.takeScreenshot(String.format("alle-%02d-echt", n));
                    ctx.getInput().pressKey(InputConstants.KEY_F1);
                    ctx.setScreen(MapScreen::new);
                    ctx.waitTicks(5);
                    ctx.runOnClient(mc -> MapScreen.lookAt(mx, mz, nah / scale));
                    ctx.waitTicks(60);
                    ctx.takeScreenshot(String.format("alle-%02d-karte", n));
                }
            }
            for (int weit : new int[] {16, 6}) {
                ctx.runOnClient(mc -> MapScreen.lookAt(p[0], p[2], weit / scale));
                ctx.waitTicks(100);
                ctx.takeScreenshot("alle-weit-" + weit);
            }
            // Sperrt der Server Blockgruppen, verschwinden sie aus dem Bild; hebt er es auf, sind sie wieder da.
            double mx = x0 + FELD_X / 2 * ABSTAND - 0.5, mz = z0 + (FELD_Z + FELD_Z / 2) * ABSTAND - 0.5;
            ctx.runOnClient(mc -> MapScreen.lookAt(mx, mz, 40 / scale));
            for (String[] schritt : new String[][] {{"gesperrt", "milonochests", "milonosigns", "milonobanners", "milonoheads", "milonoswitches"}, {"wieder", "miloreset"}}) {
                StringBuilder codes = new StringBuilder();
                for (int i = 1; i < schritt.length; i++) codes.append(ServerRules.code(schritt[i]));
                world.getServer().runOnServer(server -> server.getPlayerList().broadcastSystemMessage(Component.literal(codes.toString()), false));
                ctx.waitTicks(200);
                ctx.takeScreenshot("alle-" + schritt[0]);
            }
            try {
                Files.writeString(ctx.computeOnClient(mc -> mc.gameDirectory.toPath()).resolve("alle.txt"), liste.toString());
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
    }

    /** Jeder Block einmal, dazu jede Stufe von Wachstum, Schichten und Stücken. */
    private static List<BlockState> states() {
        List<BlockState> out = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            if (state.isAir() || block == Blocks.MOVING_PISTON || block == Blocks.END_PORTAL || block == Blocks.END_GATEWAY || block == Blocks.NETHER_PORTAL
                    || block == Blocks.FIRE || block == Blocks.SOUL_FIRE) continue;
            IntegerProperty stufe = null;
            for (Property<?> property : state.getProperties()) {
                if (property instanceof IntegerProperty ganz && List.of("age", "layers", "bites", "flower_amount", "segment_amount", "pickles", "eggs", "candles", "honey_level")
                        .contains(property.getName()) && ganz.getPossibleValues().size() <= 8) stufe = ganz;
                // Fließende Stände von Wasser und Lava.
                if (property instanceof IntegerProperty ganz && block instanceof LiquidBlock && property.getName().equals("level")) stufe = ganz;
            }
            if (stufe == null) out.add(state);
            else for (int value : stufe.getPossibleValues()) out.add(state.setValue(stufe, value));
        }
        // Hinten angehängt (die Plätze davor bleiben): Blöcke voll Wasser.
        for (Block block : new Block[] {Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.CHEST, Blocks.LADDER, Blocks.GLASS_PANE, Blocks.IRON_BARS,
                Blocks.OAK_LEAVES, Blocks.LANTERN, Blocks.OAK_TRAPDOOR, Blocks.OAK_SIGN, Blocks.COBBLESTONE_WALL}) {
            out.add(block.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        }
        return out;
    }

    private static void place(ServerLevel level, List<BlockState> states, int x0, int y, int z0) {
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (int i = 0; i < states.size(); i++) {
            BlockPos pos = new BlockPos(x0 + i % SPALTEN * ABSTAND, y, z0 + i / SPALTEN * ABSTAND);
            BlockState state = states.get(i);
            if (state.getBlock() instanceof CropBlock || state.getBlock() instanceof StemBlock) { // Karotten und Rote Bete auf feuchtem Boden, der Rest auf trockenem.
                boolean wet = state.getBlock() == Blocks.CARROTS || state.getBlock() == Blocks.BEETROOTS;
                level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState().setValue(BlockStateProperties.MOISTURE, wet ? 7 : 0), flags);
            }
            level.setBlock(pos, state, flags);
            if (state.getBlock() instanceof DoublePlantBlock) level.setBlock(pos.above(), state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), flags);
        }
    }
}
