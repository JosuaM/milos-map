package io.github.josuam.milosmap.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.finder.FinderFeature;
import io.github.josuam.milosmap.finder.FindStore;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Der Finder: eine benannte Shulker mit Inhalt hinstellen, öffnen, im Reiter sehen und wieder abbauen. Aufruf:
 * {@code ./gradlew runClientGameTest -Pszene=Finder}.
 */
final class FinderScene {
    private FinderScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1280, 720);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.save();
                Settings.setOption("finder", null);
            });
            server.runCommand("gamemode survival @a");
            server.runCommand("difficulty peaceful");
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() > 50, 2400);
            ctx.waitTicks(40);
            BlockPos at = ctx.computeOnClient(mc -> mc.player.blockPosition());
            BlockPos ground = at.offset(2, -1, 0), box = ground.above();
            server.runCommand("setblock " + ground.getX() + " " + ground.getY() + " " + ground.getZ() + " stone");
            server.runCommand("setblock " + box.getX() + " " + box.getY() + " " + box.getZ() + " air");
            server.runCommand("clear @a");
            server.runCommand("give @a shulker_box[custom_name=\"Erze\",container=[{slot:0,item:{id:\"minecraft:diamond\",count:5}}]]");
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit(ground)));
            ctx.waitTicks(30);
            FindStore.Find placed = ctx.computeOnClient(mc -> FinderFeature.at(mc.level, box));
            need(placed != null && placed.name().equals("Erze") && placed.content().equals(Map.of("diamond", 5)), "placed: " + placed);

            ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit(box)));
            ctx.waitFor(mc -> mc.gui.screen() instanceof AbstractContainerScreen<?>, 200);
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> mc.player.closeContainer());
            ctx.waitTicks(20);
            need(ctx.computeOnClient(mc -> FinderFeature.at(mc.level, box).content().equals(Map.of("diamond", 5))), "content after opening");

            ctx.runOnClient(mc -> FinderFeature.show(true));
            ctx.setScreen(() -> new MapScreen("finder"));
            ctx.waitTicks(60);
            ctx.takeScreenshot("finder-fenster");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> FinderFeature.show(false));

            // Mit der Maus wie beim Spielen: der Knopf unten links muss das Fenster öffnen und wieder schließen.
            ctx.setScreen(() -> new MapScreen());
            ctx.waitTicks(40);
            clickKnob(ctx);
            ctx.takeScreenshot("finder-geklickt");
            need(ctx.computeOnClient(mc -> "on".equals(Settings.option("finderOpen", "off"))), "knob does not open the window");
            clickKnob(ctx);
            need(ctx.computeOnClient(mc -> !"on".equals(Settings.option("finderOpen", "off"))), "knob does not close the window");
            ctx.setScreen(() -> null);


            server.runCommand("gamemode creative @a");
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> mc.gameMode.startDestroyBlock(box, Direction.UP));
            ctx.waitTicks(30);
            need(ctx.computeOnClient(mc -> FinderFeature.at(mc.level, box) == null), "broken box is still known");
        }
        System.out.println("[MapTest] Finder works");
    }

    private static void clickKnob(ClientGameTestContext ctx) {
        double[] at = ctx.computeOnClient(mc -> new double[] {16.0 * mc.getWindow().getGuiScale(),
                (mc.getWindow().getGuiScaledHeight() - 16.0) * mc.getWindow().getGuiScale()});
        ctx.getInput().setCursorPos(at[0], at[1]);
        ctx.waitTicks(5);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(20);
    }

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false);
    }

    private static void need(boolean right, String what) {
        if (!right) throw new AssertionError("Finder: " + what);
    }
}
