package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.capture.XaeroTransfer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

/** Laufender Xaero-Import auf der Karte. Außerhalb der Zeile bleibt die Karte bedienbar. */
final class ImportBadge {
    private static final int X = 32, Y = 52, H = 16;
    private final MapScreen screen;
    private int width;

    ImportBadge(MapScreen screen) { this.screen = screen; }

    void draw(GuiGraphicsExtractor g, int mx, int my) {
        width = 0;
        if (!XaeroTransfer.running()) return;
        String text = screen.font().plainSubstrByWidth(MilosMapClient.renderLine().getString(), Math.max(12, screen.width - X - 40));
        width = screen.font().width(text) + 10;
        GuiStyle.panel(g, X, Y, width, H);
        g.text(screen.font(), text, X + 5, Y + 4, GuiStyle.WHITE);
        if (mx >= X && mx < X + width && my >= Y && my < Y + H)
            GuiStyle.tooltip(g, screen.font(), Component.translatable("milos_map.xaero.cancel_question").getString(),
                    mx + 8, my + 8, screen.width, screen.height);
    }

    boolean click(double x, double y) {
        if (!XaeroTransfer.running() || width == 0 || x < X || x >= X + width || y < Y || y >= Y + H) return false;
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new ConfirmScreen(yes -> {
            if (yes) XaeroTransfer.cancel();
            mc.setScreenAndShow(screen);
        }, Component.translatable("milos_map.xaero.cancel_question"), Component.empty()));
        return true;
    }
}
