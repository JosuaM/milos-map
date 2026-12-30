package io.github.josuam.milosmap.radar;

import static io.github.josuam.milosmap.commands.Cmd.literal;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.SidePanel;
import io.github.josuam.milosmap.feature.Feature;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import io.github.josuam.milosmap.minimap.MinimapScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Kreaturen auf Karte und Minimap: ihre Taste (von Haus aus unbelegt) und der Weg zu den Einstellungen. */
public final class RadarFeature implements Feature {
    private KeyMapping toggle;
    /** Ein Befehl öffnet erst im nächsten Tick: der Chat schließt sich sonst gleich darüber. */
    private boolean openSettings;
    private Object level;

    @Override
    public void init() {
        toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.milosmap_radar.toggle", InputConstants.UNKNOWN.getValue(),
                MilosMapClient.keyCategory));
    }

    @Override
    public void tick(Minecraft mc) {
        while (toggle.consumeClick()) RadarSettings.on(!RadarSettings.on());
        if (mc.level != level) {
            level = mc.level;
            MobIcons.clear();
        }
        if (openSettings) {
            openSettings = false;
            mc.setScreenAndShow(new MinimapScreen(null, "creatures"));
        }
    }

    @Override
    public String settingsSection() { return "game"; }

    @Override
    public void settings(SidePanel panel) {
        panel.button("radar", "target", "milosmap_radar.settings",
                () -> Minecraft.getInstance().setScreenAndShow(new MinimapScreen(panel.screen(), "creatures")));
    }

    @Override
    public void commands(LiteralArgumentBuilder<FabricClientCommandSource> map) {
        map.then(io.github.josuam.milosmap.commands.Cmd.quiet("creatures").executes(ctx -> {
            openSettings = true;
            return 1;
        }));
    }
}
