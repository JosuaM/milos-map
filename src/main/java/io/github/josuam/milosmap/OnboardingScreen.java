package io.github.josuam.milosmap;

import io.github.josuam.milosmap.minimap.MinimapSettings;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;

/**
 * Einmal beim ersten Öffnen der Karte: Ob die Mini-Map gewünscht ist, welche Tasten die Mod belegt
 * (und welche davon schon anderweitig vergeben sind) und die Wahl, Xaero gleich zu importieren.
 */
public final class OnboardingScreen extends CompatScreen {
    private static final int BAD = 0xFFE0A0A0, MUTED = 0xFF9FB0C0, WHITE = 0xFFFFFFFF;

    public OnboardingScreen() {
        super(Component.translatable("milos_map.onboarding.title"));
    }

    @Override
    protected void init() {
        int w = Math.min(240, width - 20), x = (width - w) / 2, y = height / 2 + 40;
        addRenderableWidget(Button.builder(minimapLabel(), b -> {
            MinimapSettings.on(!MinimapSettings.on());
            b.setMessage(minimapLabel());
        }).bounds(x, y - 58, w, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("milos_map.xaero.button"), b -> MilosMapClient.startXaeroImport())
                .bounds(x, y - 34, w, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("milos_map.onboarding.keys"), b ->
                minecraft.setScreenAndShow(new KeyBindsScreen(this, minecraft.options))).bounds(x, y - 10, w, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("milos_map.onboarding.done"), b -> onClose())
                .bounds(x, y + 14, w, 20).build());
    }

    private static Component minimapLabel() {
        return Component.translatable("milos_map.share.opt.mini",
                Component.translatable(MinimapSettings.on() ? "milos_map.share.opt.on" : "milos_map.share.opt.off"));
    }

    /** Die Tasten der Mod mit ihrer Belegung; rot markiert, wenn dieselbe Taste schon anders vergeben ist. */
    private static List<String> keyLines() {
        List<String> lines = new ArrayList<>();
        KeyMapping[] all = Minecraft.getInstance().options.keyMappings;
        for (KeyMapping key : all) {
            String name = key.getName();
            if (!name.startsWith("key.milosmap_") && !name.startsWith("key.milos_map")) continue;
            if (key.isUnbound()) continue;
            boolean taken = false;
            for (KeyMapping other : all) {
                if (other != key && other.same(key)) { taken = true; break; }
            }
            lines.add(Component.translatable(name).getString() + ": " + key.getTranslatedKeyMessage().getString()
                    + (taken ? " ⚠" : ""));
        }
        if (lines.isEmpty()) lines.add(Component.translatable("milos_map.onboarding.keys_none").getString());
        return lines;
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(0, 0, width, height, 0xC00E1216);
        g.centeredText(font, title.getString(), width / 2, height / 2 - 90, WHITE);
        g.centeredText(font, Component.translatable("milos_map.onboarding.minimap").getString(), width / 2, height / 2 - 28, MUTED);
        g.centeredText(font, Component.translatable("milos_map.onboarding.keys_hint").getString(), width / 2, height / 2 - 70, MUTED);
        List<String> keys = keyLines();
        int y = height / 2 - 60;
        for (String line : keys.subList(0, Math.min(keys.size(), 6))) {
            g.centeredText(font, line, width / 2, y, line.endsWith("⚠") ? BAD : MUTED);
            y += 10;
        }
        drawWidgets(g);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(null);
        MilosMapClient.requestMap("menu");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
