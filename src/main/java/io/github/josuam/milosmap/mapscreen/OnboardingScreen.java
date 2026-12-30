package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.minimap.MinimapSettings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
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
        if (!MilosMapClient.xaeroMaps().isEmpty()) {
            addRenderableWidget(Button.builder(Component.translatable("milos_map.xaero.button"), b -> MilosMapClient.startXaeroImport())
                    .bounds(x, y - 34, w, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("milos_map.onboarding.keys"), b -> openKeys()).bounds(x, y - 10, w, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("milos_map.onboarding.done"), b -> done())
                .bounds(x, y + 14, w, 20).build());
    }

    private static Component minimapLabel() {
        return Component.translatable("milosmap_minimap.on",
                Component.translatable(MinimapSettings.on() ? "options.on" : "options.off"));
    }

    /** Die Tastenbelegung des Spiels, gleich bei den Tasten dieser Mod. */
    private void openKeys() {
        KeyBindsScreen screen = new KeyBindsScreen(this, minecraft.options);
        minecraft.setScreenAndShow(screen);
        KeyMapping[] sorted = minecraft.options.keyMappings.clone();
        Arrays.sort(sorted);
        int row = 0;
        KeyMapping.Category last = null;
        for (KeyMapping key : sorted) {
            if (key.getCategory() != last) {
                last = key.getCategory();
                if (last == MilosMapClient.keyCategory) break;
                row++;
            }
            row++;
        }
        for (var child : screen.children()) {
            if (child instanceof AbstractSelectionList<?> list) list.setScrollAmount(row * 20);
        }
    }

    private static boolean ours(KeyMapping key) {
        return key.getName().startsWith("key.milosmap_") || key.getName().startsWith("key.milos_map");
    }

    /** Die Tasten der Mod mit ihrer Belegung; rot markiert mit dem Namen, wenn etwas anderes dieselbe Taste hat. */
    private static List<String> keyLines() {
        List<String> lines = new ArrayList<>();
        KeyMapping[] all = Minecraft.getInstance().options.keyMappings;
        for (KeyMapping key : all) {
            String name = key.getName();
            if (!ours(key) || key.isUnbound()) continue;
            String taken = null;
            for (KeyMapping other : all) {
                if (!ours(other) && other.same(key)) { taken = Component.translatable(other.getName()).getString(); break; }
            }
            lines.add(Component.translatable(name).getString() + ": " + key.getTranslatedKeyMessage().getString()
                    + (taken == null ? "" : " · " + Component.translatable("milos_map.onboarding.also", taken).getString() + " ⚠"));
        }
        if (lines.isEmpty()) lines.add(Component.translatable("milos_map.onboarding.keys_none").getString());
        return lines;
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(0, 0, width, height, 0xC00E1216);
        List<String> keys = keyLines();
        int shown = Math.min(keys.size(), 6);
        // Mehr als drei Tastenzeilen rücken nach oben, statt in den Hinweis zur Mini-Map zu laufen.
        int y = height / 2 - 30 - Math.max(3, shown) * 10;
        g.centeredText(font, title.getString(), width / 2, y - 30, WHITE);
        g.centeredText(font, Component.translatable("milos_map.onboarding.minimap").getString(), width / 2, height / 2 - 28, MUTED);
        g.centeredText(font, Component.translatable("milos_map.onboarding.keys_hint").getString(), width / 2, y - 10, MUTED);
        for (String line : keys.subList(0, shown)) {
            g.centeredText(font, line, width / 2, y, line.endsWith("⚠") ? BAD : MUTED);
            y += 10;
        }
        // Der Stand eines Imports steht hier: der Chat liegt hinter diesem Fenster.
        g.centeredText(font, MilosMapClient.renderLine().getString(), width / 2, height / 2 + 80, WHITE);
        drawWidgets(g);
    }

    private void done() {
        onClose();
        MilosMapClient.requestMap("menu");
    }

    /** Esc schließt nur; die Karte öffnet erst „Los geht’s“. */
    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
