package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.update.Updater;
import io.github.josuam.milosmap.xaero.XaeroChoice;
import java.util.concurrent.CompletableFuture;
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

    private final CompletableFuture<XaeroChoice.Sources> scan = XaeroChoice.sources();
    private XaeroChoice.Sources sources;
    private int step;

    public OnboardingScreen() { super(Component.literal("Milo’s Map")); }

    @Override
    public void tick() {
        if (sources == null && scan.isDone()) {
            sources = scan.isCompletedExceptionally() ? new XaeroChoice.Sources(false, false) : scan.join();
            rebuildWidgets();
        }
    }

    private boolean xaero() { return sources != null && sources.all(); }
    private int steps() { return 1 + (Updater.available() ? 1 : 0) + (xaero() ? 1 : 0); }

    @Override
    protected void init() {
        int w = Math.min(232, width - 18), x = (width - w) / 2, y = height / 2 + 5;
        if (step == 0) {
            button(minimapLabel(), x, y, w, () -> {
                MinimapSettings.on(!MinimapSettings.on());
                rebuildWidgets();
            });
            button(words("keys"), x, y + 24, w, this::openKeys);
            next(x, y + 51, w);
        } else if (step == 1 && Updater.available()) {
            button(words("auto_yes"), x, y, w, () -> { Updater.auto(true, false); advance(); });
            button(words("auto_no"), x, y + 24, w, () -> { Updater.auto(false, false); advance(); });
        } else if (xaero()) {
            var current = button(Component.translatable("milos_map.xaero.scope.current"), x, y, w, () -> start(false));
            current.active = sources.current();
            button(Component.translatable("milos_map.xaero.scope.all"), x, y + 24, w, () -> start(true));
            button(words("skip"), x, y + 51, w, this::done);
        }
    }

    private void start(boolean all) {
        io.github.josuam.milosmap.capture.XaeroTransfer.startImport(all);
        done();
    }

    private void next(int x, int y, int w) {
        var next = button(words(step + 1 < steps() ? "next" : "done"), x, y, w, this::advance);
        next.active = sources != null;
    }

    private void advance() {
        if (step + 1 >= steps()) { done(); return; }
        step++;
        rebuildWidgets();
    }

    private Button button(Component text, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(text, b -> click.run()).bounds(x, y, w, 20).build());
    }

    private static Component words(String key) { return Component.translatable("milos_map.onboarding." + key); }

    private static Component minimapLabel() {
        return words(MinimapSettings.on() ? "minimap_on" : "minimap_off");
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
        g.fill(0, 0, width, height, 0xD02F3338);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(width / 2f, Math.max(12, height / 2 - 85));
        pose.scale(2, 2);
        g.centeredText(font, title.getString(), 0, 0, WHITE);
        pose.popMatrix();
        g.centeredText(font, (step + 1) + " / " + steps(), width / 2, height / 2 - 59, MUTED);
        if (step == 0) {
            int y = height / 2 - 45;
            for (String line : keyLines().stream().limit(4).toList()) {
                g.centeredText(font, font.plainSubstrByWidth(line, width - 20), width / 2, y, line.endsWith("⚠") ? BAD : MUTED);
                y += 10;
            }
        } else if (step == 1 && Updater.available()) {
            g.centeredText(font, words("auto_question").getString(), width / 2, height / 2 - 22, WHITE);
        } else {
            g.centeredText(font, Component.translatable("milos_map.xaero.button").getString(), width / 2, height / 2 - 24, WHITE);
            g.centeredText(font, Component.translatable("milos_map.xaero.keep_playing").getString(), width / 2, height / 2 - 10, MUTED);
        }
        drawWidgets(g);
    }

    private void done() {
        Settings.setOption("welcome", "done");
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
