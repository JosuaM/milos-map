package io.github.josuam.milosmap.minimap;

import static io.github.josuam.milosmap.commands.Cmd.literal;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.josuam.milosmap.feature.MapView;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.Hud;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.Feature;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.mapimage.Quads;
import io.github.josuam.milosmap.drawing.DrawingFeature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Die Minimap: im Spiel zeigen, ihre Tasten (an/aus, näher, weiter) und der Weg zu ihren Einstellungen. */
public final class MinimapFeature implements Feature {
    private KeyMapping toggle, closer, farther, enlarge, settings;
    /** Ein Befehl öffnet erst im nächsten Tick: der Chat schließt sich sonst gleich darüber. */
    private boolean openSettings;

    @Override
    public void init() {
        toggle = key("toggle");
        closer = key("zoom_in");
        farther = key("zoom_out");
        enlarge = key("enlarge");
        settings = key("settings");
    }

    private static KeyMapping key(String name) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.milosmap_minimap." + name, InputConstants.UNKNOWN.getValue(),
                MilosMapClient.keyCategory));
    }

    @Override
    public void tick(Minecraft mc) {
        while (toggle.consumeClick()) MinimapSettings.on(!MinimapSettings.on());
        while (closer.consumeClick()) MinimapSettings.zoomKey(1);
        while (farther.consumeClick()) MinimapSettings.zoomKey(-1);
        while (settings.consumeClick()) openSettings |= mc.gui.screen() == null;
        MinimapRenderer.enlarged = mc.gui.screen() == null && enlarge.isDown();
        if (openSettings) {
            openSettings = false;
            mc.setScreenAndShow(new MinimapScreen(null));
        }
        if (!MinimapSettings.on() || !MinimapRenderer.available()) {
            if (!(mc.gui.screen() instanceof MinimapScreen)) MinimapRenderer.hidden();
        }
    }

    @Override
    public void hud(GuiGraphicsExtractor g) {
        // Unter der offenen Karte sähe sie niemand.
        if (MinimapRenderer.visible() && !(Minecraft.getInstance().gui.screen() instanceof MapScreen)) MinimapRenderer.draw(g);
    }

    @Override
    public void draw(GuiGraphicsExtractor g, MapView view, int mouseX, int mouseY) {
        boolean grid = MinimapSettings.grid() && view.zoom() * 16 >= 8;
        Long seed = MinimapSettings.slime() && view.zoom() * 16 >= 6 ? Chunks.slimeSeed(view.layer()) : null;
        if (!grid && seed == null) return;
        int fromX = Math.floorDiv((int) Math.floor(view.blockX(0)), 16), toX = Math.floorDiv((int) Math.floor(view.blockX(view.width())), 16);
        int fromZ = Math.floorDiv((int) Math.floor(view.blockZ(0)), 16), toZ = Math.floorDiv((int) Math.floor(view.blockZ(view.height())), 16);
        Quads quads = new Quads(g);
        for (int cx = fromX; cx <= toX && seed != null; cx++) {
            for (int cz = fromZ; cz <= toZ; cz++) {
                if (Chunks.slime(seed, cx, cz)) {
                    quads.area(view.place(cx * 16, cz * 16), view.place(cx * 16, cz * 16 + 16), view.place(cx * 16 + 16, cz * 16 + 16), view.place(cx * 16 + 16, cz * 16), Chunks.SLIME);
                }
            }
        }
        // Von Ecke zu Ecke: Auf der räumlichen Karte liegen die Linien auf dem Boden.
        for (int cz = fromZ; cz <= toZ + 1 && grid; cz++) {
            for (int cx = fromX; cx <= toX + 1; cx++) {
                double[] corner = whole(view.place(cx * 16, cz * 16));
                DrawingFeature.segment(quads, view, corner, whole(view.place(cx * 16 + 16, cz * 16)), 1, Chunks.GRID);
                DrawingFeature.segment(quads, view, corner, whole(view.place(cx * 16, cz * 16 + 16)), 1, Chunks.GRID);
            }
        }
        quads.draw(g);
    }

    private static double[] whole(double[] at) { return new double[] {Math.floor(at[0]), Math.floor(at[1])}; }

    @Override
    public String settingsSection() { return "minimap"; }

    @Override
    public void settings(SidePanel panel) {
        panel.button("minimap", "target", "milosmap_minimap.settings",
                () -> Minecraft.getInstance().setScreenAndShow(new MinimapScreen(panel.screen())));
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(literal("minimap").executes(ctx -> {
            openSettings = true;
            return 1;
        }));
        map.then(io.github.josuam.milosmap.commands.Cmd.quiet("seed").executes(ctx -> seed("")).then(ClientCommands.argument("seed", StringArgumentType.greedyString())
                .executes(ctx -> seed(StringArgumentType.getString(ctx, "seed").strip()))));
    }

    /** Den Startwert dieser Welt eintragen ({@code off}: vergessen); er zählt nur für die Schleim-Chunks. */
    private static int seed(String words) {
        Long seed = null;
        boolean off = words.equalsIgnoreCase("off");
        try {
            if (!off) seed = Long.parseLong(words);
        } catch (NumberFormatException e) {
            MilosMapClient.chat(MilosMapClient.prefixed(Component.translatable("milosmap_minimap.seed.usage")));
            return 0;
        }
        if (Chunks.keepSeed(seed)) Hud.notice(Component.translatable(off ? "milosmap_minimap.seed.off" : "milosmap_minimap.seed.saved"));
        if (!off) MinimapSettings.slime(true);
        return 1;
    }
}
