package io.github.josuam.milosmap.xaero;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.capture.XaeroTransfer;
import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Die Quelle eines Xaero-Imports wählen, ohne Verzeichnisse im Spielthread zu lesen. */
public final class XaeroChoice extends CompatScreen {
    public record Sources(boolean current, boolean all) {}
    private final Screen parent;
    private final Sources sources;

    private XaeroChoice(Screen parent, Sources sources) {
        super(Component.translatable("milos_map.xaero.button"));
        this.parent = parent;
        this.sources = sources;
    }

    public static CompletableFuture<Sources> sources() {
        return CompletableFuture.supplyAsync(() -> new Sources(XaeroTransfer.hasMaps(false), XaeroTransfer.hasMaps(true)));
    }

    public static void ask(Screen parent, Sources sources) {
        if (sources.all() && !XaeroTransfer.running())
            net.minecraft.client.Minecraft.getInstance().setScreenAndShow(new XaeroChoice(parent, sources));
    }

    @Override protected void init() {
        int w = Math.min(232, width - 16), x = (width - w) / 2, y = height / 2 - 15;
        Button current = button("current", x, y, w, () -> start(false));
        current.active = sources.current();
        button("all", x, y + 24, w, () -> start(true));
        button("back", x, y + 48, w, this::onClose);
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Component.translatable("milos_map.xaero.scope." + key), b -> click.run())
                .bounds(x, y, w, 20).build());
    }

    private void start(boolean all) {
        if (!XaeroTransfer.running()) XaeroTransfer.startImport(all);
        onClose();
    }

    @Override protected void drawScreen(GuiGraphicsExtractor g, int x, int y) {
        g.fill(0, 0, width, height, 0xD02F3338);
        g.centeredText(font, title.getString(), width / 2, height / 2 - 44, GuiStyle.WHITE);
        g.centeredText(font, Component.translatable("milos_map.xaero.keep_playing").getString(), width / 2, height / 2 - 30, GuiStyle.MUTED);
        drawWidgets(g);
    }

    @Override public void onClose() { minecraft.setScreenAndShow(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
